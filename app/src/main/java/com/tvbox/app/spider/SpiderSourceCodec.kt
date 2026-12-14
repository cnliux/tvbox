package com.tvbox.app.spider

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * 把 [SpiderSource] 编解码进 ApiLine.baseUrls 的伪 URL。
 * 这样做的好处：源管理 UI、持久化、屏蔽、镜像选择等既有链路均按 String 处理 baseUrls，
 * 无需为每个环节新增 spider 字段。
 */
@Serializable
private data class SpiderPayload(
    val k: String,
    val e: String,
    val j: String,
    val n: String = "",
    val s: Int = 1,
    val q: Int = 0,
)

object SpiderSourceCodec {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun encode(source: SpiderSource): String {
        val payload = SpiderPayload(
            k = source.siteKey,
            e = source.ext,
            j = source.jar,
            n = source.name,
            s = if (source.searchable) 1 else 0,
            q = if (source.quickSearch) 1 else 0,
        )
        val raw = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val encoded = encoder.encodeToString(raw)
        return SpiderSource.SCHEME + source.api + "|" + encoded
    }

    fun decode(url: String): SpiderSource? {
        if (!url.startsWith(SpiderSource.SCHEME)) return null
        return runCatching {
            val rest = url.removePrefix(SpiderSource.SCHEME)
            val sep = rest.indexOf('|')
            if (sep <= 0) return null
            val api = rest.substring(0, sep)
            val encoded = rest.substring(sep + 1)
            val raw = decoder.decode(encoded)
            val payload = json.decodeFromString<SpiderPayload>(String(raw, Charsets.UTF_8))
            SpiderSource(
                api = api,
                siteKey = payload.k,
                ext = payload.e,
                jar = payload.j,
                name = payload.n,
                searchable = payload.s != 0,
                quickSearch = payload.q != 0,
            )
        }.getOrNull()
    }

    fun isSpiderUrl(url: String): Boolean = url.startsWith(SpiderSource.SCHEME)
}
