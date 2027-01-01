package com.tvbox.app.data.network

import java.io.IOException
import java.io.InterruptedIOException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okio.buffer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 全局自定义 User-Agent 持有点：由 ViewModel 在设置加载/变更时推入（已按
 * [com.tvbox.app.domain.UserAgentSetting.resolve] 收敛为非空默认值），
 * 视频接口请求、订阅拉取等各网络出口按需读取；直播播放的线路级 UA 仍优先生效。
 */
object GlobalUserAgent {
    @Volatile
    var value: String = ""

    /**
     * 用户**显式配置**的 UA（未配置为空白，不含内置默认值）。
     *
     * [value] 是收敛后的生效值（未配置时已回退内置浏览器 UA），无法区分「用户真的选了这个 UA」和
     * 「用户没设置」。订阅拉取需要这个区别：对齐 FongMi `Decoder.load`，用户没配置时不主动声明 UA，
     * 交给 OkHttp 自带 `okhttp/x`——饭太硬等发布页按 UA 分流，浏览器 UA 只会拿到导航页。
     */
    @Volatile
    var configured: String = ""

    /**
     * S2-11：按目标域取 UA。GitHub / OTA 等保留域强制用内置 UA，
     * 防止自定义 UA 把唯一的更新通道弄断（即使全局值已设坏）。
     */
    fun valueForHost(host: String): String =
        com.tvbox.app.domain.UaScope.recomputeHeaderForHost(host, value)

    /**
     * 播放作用域 UA（uaScopeMode=scoped 时取 uaForPlayback），由 ViewModel 在设置加载/变更时推入。
     * 播放器数据源与封面图加载的兜底 UA 都走这里，让「播放请求 UA」设置真正生效。
     */
    @Volatile
    var playbackValue: String = ""

    /** 播放请求兜底 UA：播放作用域 UA 优先，其次全局自定义 UA，最后内置默认；保留域强制内置 UA。 */
    fun playbackForHost(host: String): String {
        val scoped = com.tvbox.app.domain.UaScope.recomputeHeaderForHost(host, playbackValue)
        if (scoped.isNotBlank()) return scoped
        return valueForHost(host).ifBlank { com.tvbox.app.domain.UserAgentSetting.Default }
    }
}

/**
 * 全局 OkHttpClient 出口：统一连接/读/写/整次调用超时口径，避免各仓库各写一套。
 * 需要特殊口径时用 [default.newBuilder] 派生；独立引导 client（如 DoH）用 [newBuilder]。
 *
 * 分工：本对象 + [Timeouts]（applyBudget）是主链路的唯一网络出口；
 * [NetworkPolicy.applyPolicy] 只服务不经本对象构建的独立 client（如 ParallelDns.dohClient），
 * 两者仅共用连接池默认常量（[DEFAULT_MAX_IDLE_CONNECTIONS] / [DEFAULT_KEEP_ALIVE_SECONDS]），超时数值体系各自独立。
 */
object HttpClients {
    /**
     * T1-07：全仓唯一重试仲裁器。所有经 [executeCancellable] 的重试都需向它申请预算，
     * 避免 OkHttp 盲重 × 源探测 × 播放换源 × OTA 叠加成一次点击 6~11 倍流量。
     */
    val retryArbiter: RetryArbiter = RetryArbiter()

    /** T1-02：明文守卫单例，default / probe 共用同一份会话计数。 */
    private val cleartextGuard = CleartextGuard()

    /** T1-03：跳转追踪单例，default / probe 共用同一份会话计数。 */
    private val redirectTracker = RedirectTracker()

    /** 本次会话明文/TLS/拦截计数，供设置页展示。 */
    fun cleartextStats(): CleartextStats = cleartextGuard.snapshot()

    /** T1-03：本次会话所有 3xx 跳转统计（降级/跨站计数），供设置页展示。 */
    fun redirectStats(): RedirectStats = redirectTracker.snapshot()

    /**
     * 业务接口默认口径：T1-09 起统一取 [Timeouts.Scenario.DETAIL] 档位，
     * 不再手写连接 10s / 读 20s / 调用 60s 这类魔法数字。
     */
    /** 全仓唯一的原始 OkHttpClient.Builder 出口（T-Q22）；独立 client 不得自行 new Builder。 */
    fun newBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()

    val default: OkHttpClient by lazy {
        newBuilder()
            // T1-03：手动跟进所有跳转，拦截每一跳以便 classify / mustWarn / mustRecomputeUa。
            // PE-6：必须先于 cleartextGuard 注册——应用拦截器按注册顺序入链，跳转拦截器
            // 跟进每一跳都经 chain.proceed 重新走后续链；若 guard 在前，只有首跳经过计数/
            // 拦截，HTTPS→HTTP 降级后的明文请求会绕过守卫（含内置域明文拦截与统计）。
            .addInterceptor(RedirectTrackingInterceptor(onRedirect = redirectTracker::recordHop))
            .addInterceptor(cleartextGuard)
            .addInterceptor(SubscriptionNetworkOverrides.RequestInterceptor)
            .followRedirects(false)          // 禁止 OkHttp 自动跟随，交给上方拦截器手工跟进。
            .followSslRedirects(false)
            // T1-05/06：分层 DNS。默认 NetworkPolicy 三档全关，直接委托 Dns.SYSTEM，
            // 订阅 doh/hosts 生效时由 SubscriptionNetworkOverrides 动态替换 delegate。
            .dns(SubscriptionNetworkOverrides.DnsBridge)
            // FongMi 订阅 proxy[]：按 host 选代理，未命中回落系统 ProxySelector。
            .proxySelector(SubscriptionNetworkOverrides.ProxyBridge)
            // T1-01：显式限定连接池（5 空余 / 5 分钟），避免多 client 各自建池把弱盒 FD/内存吃满。
            // 常量与 NetworkPolicy 共用同一来源（见 NetworkPolicy.kt），防止两套口径漂移。
            .connectionPool(okhttp3.ConnectionPool(DEFAULT_MAX_IDLE_CONNECTIONS, DEFAULT_KEEP_ALIVE_SECONDS, TimeUnit.SECONDS))
            .applyBudget(Timeouts.forScenario(Timeouts.Scenario.DETAIL))
            .build()
    }

    /** 直播可用性探测/测速：T1-09 PROBE 档位，快速失败。 */
    val probe: OkHttpClient by lazy {
        default.newBuilder()
            .applyBudget(Timeouts.forScenario(Timeouts.Scenario.PROBE))
            .build()
    }

    /**
     * PE-4：内容接口专用（不可信源 JSON：搜索/详情/列表）——在 default 之上接线
     * [NetworkPolicy.maxBodyBytes] 响应体上限。不能直接挂在 default 上：OTA 下载
     * （AppUpdateRepository）基于 default 构建，27MB APK 会超过 20MiB 上限被误杀。
     */
    val content: OkHttpClient by lazy {
        default.newBuilder()
            .addNetworkInterceptor(BodySizeCapInterceptor(NetworkPolicies.default.maxBodyBytes))
            .build()
    }

    /** T1-09：海报请求的短预算，失败走占位图而不是让 UI 转圈。 */
    val poster: OkHttpClient by lazy {
        default.newBuilder()
            .applyBudget(Timeouts.forScenario(Timeouts.Scenario.POSTER))
            .build()
    }

    /**
     * T1-08：播放层专用 client，取 [Timeouts.Scenario.FIRST_FRAME] 档位。
     * 与主 agent 约定：在 PlayerDataSourceFactory 中用 [forPlayback] 注入 OkHttpDataSource。
     */
    val playback: OkHttpClient by lazy {
        default.newBuilder()
            .applyBudget(Timeouts.forScenario(Timeouts.Scenario.FIRST_FRAME))
            .build()
    }

    /** T1-08：可被播放层取用的 OkHttp client getter。 */
    fun forPlayback(): OkHttpClient = playback

    /** T1-09：OTA / 大文件下载走 OTA 档位，避免把整包下载按详情的 5s 读超时砍掉。 */
    val download: OkHttpClient by lazy {
        default.newBuilder()
            .applyBudget(Timeouts.forScenario(Timeouts.Scenario.OTA))
            .build()
    }

    /**
     * 点播离线缓存：流式下载可能持续数分钟，connect/read/write 取 OTA 档位，
     * 整次调用不设上限（取消由下载任务协程与 OkHttp Call.cancel 负责）。
     */
    val vodDownload: OkHttpClient by lazy {
        val budget = Timeouts.forScenario(Timeouts.Scenario.OTA)
        default.newBuilder()
            .connectTimeout(budget.connectMs, TimeUnit.MILLISECONDS)
            .readTimeout(budget.readMs, TimeUnit.MILLISECONDS)
            .writeTimeout(budget.readMs, TimeUnit.MILLISECONDS)
            .callTimeout(Timeouts.OFFLINE_DOWNLOAD_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    /**
     * Timeouts 档位只定义 connect / read 两段预算；写超时没有独立语义，按同一档的读预算处理。
     * 整次调用预算取两段之和，保证「探活超时」不会被误记成「源慢」。
     */
    private fun OkHttpClient.Builder.applyBudget(budget: Timeouts.Budget): OkHttpClient.Builder =
        connectTimeout(budget.connectMs, TimeUnit.MILLISECONDS)
            .readTimeout(budget.readMs, TimeUnit.MILLISECONDS)
            .writeTimeout(budget.readMs, TimeUnit.MILLISECONDS)
            .callTimeout(budget.totalMs, TimeUnit.MILLISECONDS)
}

/** 网络错误分类；均继承 [IOException]，兼容既有的 catch/runCatching 逻辑。 */
sealed class NetworkException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class Http(val statusCode: Int, val url: String) : NetworkException("HTTP $statusCode：$url")

    class Timeout(message: String, cause: Throwable) : NetworkException(message, cause)

    class Parse(message: String, cause: Throwable) : NetworkException(message, cause)

    /** #389：HTTPS 证书校验失败，需给出明确提示而非笼统"网络失败"。 */
    class Certificate(message: String, cause: Throwable) : NetworkException(message, cause)

    class Io(message: String, cause: Throwable) : NetworkException(message, cause)
}

/** 仅幂等 GET 允许重试；间隔按 baseDelayMs 指数退避，协程取消会立即中断等待。 */
data class NetworkRetryPolicy(
    val maxRetries: Int,
    val baseDelayMs: Long,
    /** T1-07：重试预算的种类，交给 [RetryArbiter] 统一仲裁。 */
    val kind: RetryKind = RetryKind.PROBE,
) {
    init {
        require(maxRetries >= 0) { "maxRetries 不能为负" }
        require(baseDelayMs >= 0L) { "baseDelayMs 不能为负" }
    }

    companion object {
        val None = NetworkRetryPolicy(maxRetries = 0, baseDelayMs = 0L)

        /** 内容接口：最多重试 2 次（400ms、800ms）。kind 必须显式指定 CONTENT：
         *  默认 PROBE 会与源探活共用每 host 每 60s 2 次的重试预算——探活先耗尽预算时，
         *  同 host 的搜索/详情失败直接抛「重试预算已用尽」，弱网容错被静默归零（PE-3）。 */
        val IdempotentGet = NetworkRetryPolicy(maxRetries = 2, baseDelayMs = 400L, kind = RetryKind.CONTENT)

        /** OTA：预算最严，见 P2-17。 */
        val OtaDownload = NetworkRetryPolicy(maxRetries = 2, baseDelayMs = 800L, kind = RetryKind.OTA)
    }
}

/**
 * 可取消的 OkHttp 执行器：协程取消时立即 cancel Call，避免阻塞到 readTimeout。
 * 非 2xx 抛 [NetworkException.Http]；超时抛 [NetworkException.Timeout]；其余 IO 抛 [NetworkException.Io]。
 * 取消不包装，统一以 [CancellationException] 透传。
 */
suspend fun OkHttpClient.executeCancellable(
    request: Request,
    retryPolicy: NetworkRetryPolicy = NetworkRetryPolicy.None,
    /**
     * T1-07：重试仲裁器。传 null 可显式关闭仲裁（仅供需要自管预算的特殊调用方/单测使用），
     * 默认走 [HttpClients.retryArbiter] 这一个唯一决策点。
     */
    arbiter: RetryArbiter? = HttpClients.retryArbiter,
): Response {
    require(request.method == "GET" || retryPolicy.maxRetries == 0) {
        "只有幂等 GET 允许重试：${request.method} ${request.url}"
    }
    var attempt = 0
    while (true) {
        try {
            return executeOnce(request)
        } catch (error: CancellationException) {
            throw error
        } catch (error: NetworkException.Http) {
            val retryable = error.statusCode == 429 || error.statusCode in 500..599
            if (!retryable || attempt >= retryPolicy.maxRetries) throw error
        } catch (error: IOException) {
            // T1-02：策略拒绝（如内置域名明文 HTTP）重试不会改变结论——立即抛出，
            // 既不白烧 retryPolicy 次数，也不占用 RetryArbiter 全局预算。
            // executeOnce 已把原始异常包进 NetworkException.Io 的 cause 链，这里沿链识别。
            if (error.hasPolicyRejection()) throw error.toNetworkException(request.url.toString())
            if (attempt >= retryPolicy.maxRetries) throw error.toNetworkException(request.url.toString())
        }
        // 单次重试次数上限由 retryPolicy 控制；跨调用、跨模块的全局预算由 arbiter 控制。
        // 预算用尽时直接抛出最后一次错误，绝不在这里自行 repeat。
        if (arbiter != null && !arbiter.permit(request.url.host, retryPolicy.kind)) {
            throw NetworkException.Io(
                "重试预算已用尽：${request.url.host} / ${retryPolicy.kind}",
                IOException("RetryArbiter denied"),
            )
        }
        attempt++
        delay(retryPolicy.baseDelayMs * (1L shl (attempt - 1)))
    }
}

private suspend fun OkHttpClient.executeOnce(request: Request): Response =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        // PE-7：原子登记已交给续体的响应。协程恰在「isActive 检查通过」与「resume 交付」
        // 之间取消时，resume 静默失败、Response 永不关闭（连接泄漏）；这里让取消回调与
        // onResponse 二者之一负责关闭，堵住竞态窗口。close 幂等，双保险无副作用。
        val handedOffResponse = AtomicReference<Response?>(null)
        continuation.invokeOnCancellation {
            runCatching { call.cancel() }
            runCatching { handedOffResponse.getAndSet(null)?.close() }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e.toNetworkException(request.url.toString()))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!continuation.isActive) {
                    response.close()
                    return
                }
                if (response.isSuccessful) {
                    // 先登记再交付：协程恰在「isActive 检查」与「resume 交付」之间取消时，
                    // resume 不生效并回调 onCancellation，这里补关 Response；交付成功则解除
                    // 登记，关闭责任移交给调用方（invokeOnCancellation 不会再触发）。
                    handedOffResponse.set(response)
                    continuation.resume(response) {
                        runCatching { handedOffResponse.getAndSet(null)?.close() }
                    }
                    handedOffResponse.compareAndSet(response, null)
                } else {
                    val code = response.code
                    response.close()
                    continuation.resumeWithException(NetworkException.Http(code, request.url.toString()))
                }
            }
        })
    }

private fun IOException.toNetworkException(url: String): NetworkException = when (this) {
    is NetworkException -> this
    is InterruptedIOException -> NetworkException.Timeout(message ?: "请求超时：$url", this)
    // #389：证书错误单独分类。沿 cause 链找证书相关异常，命中即给明确文案。
    is SSLException -> if (isCertificateError(this)) {
        NetworkException.Certificate("HTTPS 证书校验失败，请检查设备时间或网站证书：$url", this)
    } else {
        NetworkException.Io(message ?: "网络请求失败：$url", this)
    }
    else -> NetworkException.Io(message ?: "网络请求失败：$url", this)
}

/** 异常自身或 cause 链上是否带 [PolicyRejectException]（策略拒绝一律不可重试）。 */
private fun Throwable.hasPolicyRejection(): Boolean {
    var current: Throwable? = this
    while (current != null) {
        if (current is PolicyRejectException) return true
        current = current.cause
    }
    return false
}

private fun isCertificateError(error: Throwable): Boolean {
    var current: Throwable? = error
    while (current != null) {
        if (current is SSLHandshakeException ||
            current is CertPathValidatorException ||
            current is CertificateExpiredException ||
            current is CertificateNotYetValidException ||
            current.message?.contains("certificate", ignoreCase = true) == true ||
            current.message?.contains("trust anchor", ignoreCase = true) == true
        ) {
            return true
        }
        current = current.cause
    }
    return false
}

/** 包装响应解析异常，统一归类为 [NetworkException.Parse]；取消照常透传。 */
inline fun <T> parseNetworkPayload(block: () -> T): T =
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        throw NetworkException.Parse(error.message ?: "响应解析失败", error)
    }

/** T1-03：本次会话跳转统计快照。 */
data class RedirectStats(
    val totalHops: Int = 0,
    /** HTTPS → HTTP 降级跳数（隐私风险最高）。 */
    val downgradeHops: Int = 0,
    /** 跨站跳数（eTLD+1 变化）。 */
    val crossSiteHops: Int = 0,
    /** 命中 [RedirectPolicy.mustWarn] 的跳数（降级 + 跨站），设置页据此提示用户。 */
    val warningCount: Int = 0,
    /** 命中 [RedirectPolicy.mustRecomputeUa] 的跳数（跨子域/跨站/降级）。 */
    val recomputeUaCount: Int = 0,
)

/**
 * T1-03：跳转追踪单例，持有累计计数并在 [RedirectTrackingInterceptor] 每一跳回调时累加。
 */
class RedirectTracker {
    private val totalHops = AtomicInteger(0)
    private val downgradeHops = AtomicInteger(0)
    private val crossSiteHops = AtomicInteger(0)
    private val warningCount = AtomicInteger(0)
    private val recomputeUaCount = AtomicInteger(0)

    /**
     * 每发现一个 3xx 跳转调用一次：按 [RedirectPolicy.classify] 分类计数，
     * 并真正调用 [RedirectPolicy.mustWarn] / [RedirectPolicy.mustRecomputeUa] 累计可观察状态，
     * 供设置页读取（「本次会话已放行 N 次风险跳转」）。
     */
    fun recordHop(hop: RedirectPolicy.Hop) {
        when (RedirectPolicy.classify(hop)) {
            RedirectPolicy.Risk.DOWNGRADE -> {
                totalHops.incrementAndGet()
                downgradeHops.incrementAndGet()
            }
            RedirectPolicy.Risk.CROSS_SITE -> {
                totalHops.incrementAndGet()
                crossSiteHops.incrementAndGet()
            }
            else -> totalHops.incrementAndGet()
        }
        // T1-03：这两个策略函数此前只在单测中出现，这里才是生产调用点。
        if (RedirectPolicy.mustWarn(hop)) warningCount.incrementAndGet()
        if (RedirectPolicy.mustRecomputeUa(hop)) recomputeUaCount.incrementAndGet()
    }

    fun snapshot(): RedirectStats = RedirectStats(
        totalHops = totalHops.get(),
        downgradeHops = downgradeHops.get(),
        crossSiteHops = crossSiteHops.get(),
        warningCount = warningCount.get(),
        recomputeUaCount = recomputeUaCount.get(),
    )
}

/**
 * T1-03：手动跟进所有 3xx 跳转的应用层拦截器。
 *
 * 通过禁用 OkHttp 自动重定向（[OkHttpClient.Builder.followRedirects]/[followSslRedirects]），
 * 本拦截器在链中捕获每一次 3xx 响应，按 [RedirectPolicy.classify] 分类并调用 [onRedirect]；
 * 跨子域/跨站/降级时按目标 host 重算请求头 UA。循环跟进直到拿到非 3xx 响应，
 * 再把最终响应交还给后续链（包括 [cleartextGuard] 等）。
 *
 * 注意：由于禁用了自动重定向，[executeCancellable] 收到的将始终是最终目标响应
 * （非 3xx），不会因中间 3xx 抛出异常。
 */
class RedirectTrackingInterceptor(
    private val onRedirect: (RedirectPolicy.Hop) -> Unit = {},
    /**
     * T1-03：跨子域/跨站/降级时按目标 host 重算 UA，默认走 [GlobalUserAgent]（内部委托
     * [com.tvbox.app.domain.UaScope.recomputeHeaderForHost]）。注入假实现便于 JVM 单测。
     */
    private val uaForHost: (String) -> String = { host ->
        com.tvbox.app.domain.UaScope.recomputeHeaderForHost(host, GlobalUserAgent.value)
    },
) : okhttp3.Interceptor {
    private val maxHops = 8

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        // R3：显式记录已访问 URL，识别 A→B→A 这类重定向环（源站常见「假死」手法）。
        // 环内继续跟随只会白烧超时预算，命中即返回当前 3xx 响应交给上层判定。
        val visited = LinkedHashSet<String>().apply { add(request.url.toString()) }
        var lastResponse: Response? = null
        for (hopIndex in 0 until maxHops) {
            val response = chain.proceed(request)
            lastResponse = response
            if (response.code !in setOf(301, 302, 303, 307, 308)) return response
            val location = response.header("Location")
            if (location.isNullOrBlank()) return response
            // Location 允许是协议相对（`//host/path`）或相对引用（`/path`），必须先按当前请求
            // URL 解析成绝对地址。直接传给 Request.Builder.url() 时，无 scheme 的 `//host`
            // 会抛 IllegalArgumentException——且发生在 OkHttp Dispatcher 线程上，非 IOException
            // 兜不住，直接崩进程（v1.0.63/v1.0.69 平台直播虎牙/斗鱼跳转崩溃根因）。
            val resolved = request.url.resolve(location) ?: return response
            val target = resolved.toString()
            val hop = RedirectPolicy.Hop(request.url.toString(), target)
            onRedirect(hop)
            // 环检测/最后一跳都要返回未关闭的响应给上层判定，不能在 close 后返回。
            if (!visited.add(target) || hopIndex == maxHops - 1) return response
            val nextBuilder = request.newBuilder().url(resolved)
            // T1-03：跨子域/跨站/降级后按目标 host 重算 UA 并写回请求头，
            // 否则分域 UA 在跳转后失效，或把自定义 UA 带到保留域。
            if (RedirectPolicy.mustRecomputeUa(hop)) {
                nextBuilder.header("User-Agent", uaForHost(nextBuilder.build().url.host))
            }
            val nextRequest = if (response.code == 303) {
                nextBuilder.method("GET", null).build()
            } else {
                nextBuilder.build()
            }
            response.close()
            request = nextRequest
        }
        // maxHops<=0 时兜底；正常情况下循环内已 return。
        return lastResponse ?: chain.proceed(request)
    }
}

/**
 * PE-4：响应体大小上限。挂在 networkInterceptor 层（桥接解压之后的流），
 * Content-Length 与流式累计都按解压后字节数计；带 Content-Length 超限直接拒，
 * 无长度声明（chunked/gzip）时边读边计数超限中止——防恶意源超大响应体在弱盒 OOM。
 */
private class BodySizeCapInterceptor(private val maxBytes: Long) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val declared = response.header("Content-Length")?.toLongOrNull()
        if (declared != null && declared > maxBytes) {
            response.close()
            throw IOException("响应体超出上限（Content-Length=$declared > $maxBytes bytes）：${request.url.host}")
        }
        val body = response.body ?: return response
        val capped = object : okio.ForwardingSource(body.source()) {
            var total = 0L
            override fun read(sink: okio.Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0) {
                    total += read
                    if (total > maxBytes) {
                        throw IOException("响应体超出上限（已读 $total > $maxBytes bytes）：${request.url.host}")
                    }
                }
                return read
            }
        }
        return response.newBuilder()
            .body(okhttp3.ResponseBody.create(body.contentType(), body.contentLength(), capped.buffer()))
            .build()
    }
}
