package com.tvbox.app.data.network

import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.OkHttpClient

/**
 * T1-01：连接池默认值唯一口径（5 空余 / keepAlive 300 秒）。
 * 主链路 [HttpClients] 与本策略类共用同一对常量，避免两套数值各自漂移；
 * 超时档位仍是两套体系：主链路走 Timeouts/applyBudget，独立 client 走本策略数值。
 */
internal const val DEFAULT_MAX_IDLE_CONNECTIONS = 5
internal const val DEFAULT_KEEP_ALIVE_SECONDS = 300L

/**
 * 网络出口统一口径（对应《聚合视频TVBox全项目优化方案》P36）：
 * 集中收敛 connect/read/write/call 超时、连接池空闲连接数与 keepAlive、
 * 响应体大小上限以及 DNS 缓存 TTL。各仓库通过 [applyPolicy] 套用，
 * 避免各处再手写一套 OkHttpClient.Builder 超时。
 *
 * 说明：body cap 与 DNS 缓存需在拦截器/Dns 层消费，本类只承载口径数值；
 * [PolicyEventListener] 提供调用次数/失败/平均耗时的运行时观测。
 */
data class NetworkPolicy(
    val connectTimeoutMs: Long = 10_000,
    val readTimeoutMs: Long = 15_000,
    val writeTimeoutMs: Long = 15_000,
    val callTimeoutMs: Long = 30_000,
    val maxIdleConnections: Int = DEFAULT_MAX_IDLE_CONNECTIONS,
    val keepAliveSeconds: Long = DEFAULT_KEEP_ALIVE_SECONDS,
    /** 响应体大小上限，默认 20 MiB；超过应由调用方按流式/分片策略处理。 */
    val maxBodyBytes: Long = 20L * 1024 * 1024,
    /** DNS 解析结果缓存 TTL，供 Dns 实现参考。 */
    val dnsCacheTtlMs: Long = 60_000,
    /** T1-05：DoH 模式，默认关闭：绝不把用户源域名悄悄发给第三方解析器。 */
    val dohMode: DohMode = DohMode.OFF,
    /** T1-05：DoH JSON API 模板，主模板失败自动切备用。 */
    val dohTemplates: List<String> = ParallelDnsDefaults.DOH_TEMPLATES,
    /** T1-05：静态 hosts 覆盖（小写主机名 → IP 列表），作为 L2 备用解析。 */
    val dohHosts: Map<String, List<String>> = emptyMap(),
    /** T1-06：简化版 Happy Eyeballs 开关，默认关闭以保持与系统 DNS 行为一致。 */
    val dnsHappyEyeballs: Boolean = false,
    /** IPv6/IPv4 竞速窗口；窗口内先连通者排到列表首位。 */
    val dnsRaceDelayMs: Long = ParallelDnsDefaults.RACE_DELAY_MS,
    /** L0 系统 DNS 的短超时。 */
    val dnsSystemTimeoutMs: Long = ParallelDnsDefaults.SYSTEM_TIMEOUT_MS,
    /** L1/L2 DoH 单次查询超时。 */
    val dohTimeoutMs: Long = ParallelDnsDefaults.DOH_TIMEOUT_MS,
    /** Happy Eyeballs 连通性探测端口。 */
    val dnsConnectPort: Int = ParallelDnsDefaults.CONNECT_PORT,
) {
    init {
        require(connectTimeoutMs > 0) { "connectTimeoutMs 必须为正" }
        require(readTimeoutMs > 0) { "readTimeoutMs 必须为正" }
        require(writeTimeoutMs > 0) { "writeTimeoutMs 必须为正" }
        require(callTimeoutMs > 0) { "callTimeoutMs 必须为正" }
        require(maxIdleConnections >= 0) { "maxIdleConnections 不能为负" }
        require(keepAliveSeconds >= 0) { "keepAliveSeconds 不能为负" }
        require(maxBodyBytes > 0) { "maxBodyBytes 必须为正" }
        require(dnsCacheTtlMs >= 0) { "dnsCacheTtlMs 不能为负" }
        require(dnsRaceDelayMs >= 0L) { "dnsRaceDelayMs 不能为负" }
        require(dnsSystemTimeoutMs > 0L) { "dnsSystemTimeoutMs 必须为正" }
        require(dohTimeoutMs > 0L) { "dohTimeoutMs 必须为正" }
        require(dnsConnectPort in 1..65535) { "dnsConnectPort 必须在 1..65535" }
        require(dohMode == DohMode.OFF || dohTemplates.isNotEmpty()) { "启用 DoH 时必须配置至少一个模板" }
    }
}

/** 项目内预设口径：默认业务、直播探测（短超时）、大文件下载（长读 + 大 body cap）。 */
object NetworkPolicies {
    val default = NetworkPolicy()
    val probe = NetworkPolicy(
        connectTimeoutMs = Timeouts.PROBE.connectMs,
        readTimeoutMs = Timeouts.PROBE.readMs,
        callTimeoutMs = Timeouts.PROBE.totalMs,
        maxBodyBytes = 1L * 1024 * 1024,
    )
    val largeDownload = NetworkPolicy(readTimeoutMs = 60_000, maxBodyBytes = 200L * 1024 * 1024)

    /** T1-05/06：用户显式开启后的推荐档——系统失败才问 DoH，并启用缓存与 IPv6/IPv4 竞速。 */
    val parallelDns = NetworkPolicy(
        dohMode = DohMode.FALLBACK,
        dnsHappyEyeballs = true,
    )
}

/**
 * 将 [NetworkPolicy] 统一套用到 OkHttpClient.Builder：覆盖连接/读/写/整次调用
 * 超时，并替换为按 policy 构建的 [ConnectionPool]，保证全项目连接复用口径一致。
 *
 * 分工：主链路一律经 [HttpClients] + [Timeouts]（applyBudget）出口，不走本函数；
 * 本函数仅供不经 [HttpClients] 派生的独立 client（如 ParallelDns 的 DoH client 这类
 * 自建 OkHttpClient.Builder 的场景）套用统一连接池/超时口径。
 */
fun OkHttpClient.Builder.applyPolicy(policy: NetworkPolicy): OkHttpClient.Builder =
    connectTimeout(policy.connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(policy.readTimeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(policy.writeTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(policy.callTimeoutMs, TimeUnit.MILLISECONDS)
        .connectionPool(
            ConnectionPool(policy.maxIdleConnections, policy.keepAliveSeconds, TimeUnit.SECONDS)
        )

/** 调用统计快照：总调用数、失败数、平均耗时（毫秒）。 */
data class PolicyStats(
    val totalCalls: Int,
    val failedCalls: Int,
    val avgDurationMs: Long,
)

/**
 * 基于策略口径的 [EventListener]：在 callEnd/callFailed 记录耗时与失败，
 * 通过 [snapshot] 输出可观测指标，供验证连接复用、慢速攻击与取消场景。
 */
class PolicyEventListener(private val policy: NetworkPolicy) : EventListener() {
    private val totalCalls = AtomicInteger(0)
    private val failedCalls = AtomicInteger(0)
    private val durationSumMs = AtomicLong(0L)
    private val startNanosByCall = java.util.concurrent.ConcurrentHashMap<okhttp3.Call, Long>()

    override fun callStart(call: okhttp3.Call) {
        startNanosByCall[call] = System.nanoTime()
    }

    override fun callEnd(call: okhttp3.Call) {
        val elapsedMs = elapsedSinceStartMs(call)
        totalCalls.incrementAndGet()
        durationSumMs.addAndGet(elapsedMs)
    }

    override fun callFailed(call: okhttp3.Call, ioe: java.io.IOException) {
        val elapsedMs = elapsedSinceStartMs(call)
        totalCalls.incrementAndGet()
        failedCalls.incrementAndGet()
        durationSumMs.addAndGet(elapsedMs)
    }

    /** 当前累计统计；无成功耗时样本时 avgDurationMs 为 0。 */
    fun snapshot(): PolicyStats {
        val total = totalCalls.get()
        val avg = if (total == 0) 0L else durationSumMs.get() / total
        return PolicyStats(
            totalCalls = total,
            failedCalls = failedCalls.get(),
            avgDurationMs = avg,
        )
    }

    private fun elapsedSinceStartMs(call: okhttp3.Call): Long {
        val start = startNanosByCall.remove(call) ?: return 0L
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
    }
}
