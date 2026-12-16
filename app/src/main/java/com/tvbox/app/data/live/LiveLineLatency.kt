package com.tvbox.app.data.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

/**
 * 直播线路响应速度测量。
 *
 * 目的：线路列表要显示「AL · 220ms」这样的延迟副标题，让用户在切换前就能判断
 * 哪条线路快，而不是切过去卡了才知道。
 *
 * 测量口径选「**持续读满 [PROBE_MIN_BYTES]（默认 32KB）的耗时**」而不是读完整流：
 *  - 直播流是无限的，不可能下载完；
 *  - 读满即断开，对 CDN 友好、对用户流量几乎无成本；
 *  - 读满 32KB 比只看首字节更能反映持续拉流耗时。
 * 测量结果仅用于线路延迟展示/参考，**不作为候选硬过滤**（与 pure_live 一致保留全部候选）。
 *
 * 注意：探测会真实请求一次该播放地址。斗鱼等站点的签名流地址近似「一次性」，被探测读过
 * 之后播放器再连同一地址会拿到 403 或仅约 4 秒的残流（READY 后 ENDED），因此这类站点
 * 必须关闭探测（见 `PlSite.probeBeforePlay`），调用方直接跳过本对象。
 */
object LiveLineLatency {

    /** 单条线路的测速上限；超过即视为慢线并记为该值（避免个别线路拖慢整个列表）。 */
    private const val PROBE_TIMEOUT_MS = 3_000

    /**
     * 判定测速成功的持续读字节数。读满 32KB 能较真实地反映持续拉流耗时（只看首字节容易
     * 把「开头正常、随后卡死/断流」的线测得很快）；3s 内读不满则记为 -1（不显示延迟）。
     */
    private const val PROBE_MIN_BYTES = 32 * 1024

    /** 单次 read 的缓冲大小，避免整块 32KB 一次性分配。 */
    private const val PROBE_READ_CHUNK = 16 * 1024

    /** 并发上限：线路通常 2~5 条，全部并发也不会打爆网络。 */
    private const val MAX_PARALLEL = 6

    /**
     * 并发测量多条线路，返回与输入**同序**的延迟（毫秒）；失败为 -1。
     *
     * 同序很重要：调用方按「平台优先级」排列候选，测量结果不能打乱这个顺序
     * （虎牙 AL/TX/HS 的优先级来自平台，不是速度决定的）。
     *
     * [onResult] 可选：每条线路测完立即回调 `(索引, 延迟毫秒)`，供 UI 逐条实时刷新，
     * 而不必等全部线路测完才出结果。回调在 IO 上下文触发，调用方需自行切回主线程。
     */
    suspend fun measure(
        lines: List<Pair<String, Map<String, String>>>,
        onResult: ((index: Int, latencyMs: Int) -> Unit)? = null,
    ): List<Int> = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext emptyList()
        val results = arrayOfNulls<Int>(lines.size)
        val semaphore = Semaphore(MAX_PARALLEL)
        coroutineScope {
            lines.mapIndexed { index, (url, headers) ->
                async {
                    // 信号量保证原子并发上限；检查+自增不再是分离操作。
                    semaphore.withPermit {
                        val latency = probe(url, headers)
                        results[index] = latency
                        onResult?.invoke(index, latency)
                    }
                }
            }.awaitAll()
        }
        results.map { it ?: -1 }
    }

    /** 单条线路「持续读满 [PROBE_MIN_BYTES]」的耗时毫秒数；读不满 / 失败返回 -1。 */
    private fun probe(url: String, headers: Map<String, String>): Int {
        var connection: HttpURLConnection? = null
        val startedAt = System.nanoTime()
        return try {
            // R3：用户导入的源可能含非法/非 http(s) URL；openConnection 也可能返回
            // 非 HttpURLConnection。两者都按「测速失败」处理，绝不让异常冒泡到调用方。
            val opened = try {
                URL(url).openConnection()
            } catch (_: Exception) {
                return -1
            }
            connection = opened as? HttpURLConnection ?: return -1
            connection.connectTimeout = PROBE_TIMEOUT_MS
            connection.readTimeout = PROBE_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            // Range 只取首段；直播流通常忽略 Range 直接返回 200 全量，退化为普通 GET，
            // 由下方「读满 PROBE_MIN_BYTES 即断开」兜底，绝不读完整条流。
            connection.setRequestProperty("Range", "bytes=0-${PROBE_MIN_BYTES - 1}")
            connection.setRequestProperty("Accept", "*/*")
            for ((key, value) in headers) {
                if (key.equals("host", true) || key.equals("range", true)) continue
                connection.setRequestProperty(key, value)
            }
            val code = connection.responseCode
            if (code !in 200..299) return -1
            // 持续读满 [PROBE_MIN_BYTES] 才返回延迟：读不满 32KB（EOF 或 3s 卡住）记 -1；
            // 该结果仅用于展示/参考，不用于过滤候选。
            val total = connection.inputStream.use { input ->
                val buffer = ByteArray(PROBE_READ_CHUNK)
                var got = 0
                while (got < PROBE_MIN_BYTES) {
                    val read = input.read(buffer, 0, minOf(buffer.size, PROBE_MIN_BYTES - got))
                    if (read <= 0) break
                    got += read
                    if ((System.nanoTime() - startedAt) / 1_000_000L >= PROBE_TIMEOUT_MS) break
                }
                got
            }
            if (total < PROBE_MIN_BYTES) return -1
            val elapsed = ((System.nanoTime() - startedAt) / 1_000_000L).toInt()
            max(elapsed, 1)
        } catch (error: Throwable) {
            -1
        } finally {
            runCatching { connection?.disconnect() }
        }
    }
}
