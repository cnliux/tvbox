package com.tvbox.app.data

import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.util.TLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * EPG 解析结果的磁盘缓存（gzip JSON，按「地址 + 时区」分文件）。
 *
 * 目的：冷启动先渲染磁盘缓存（旧时间戳 → STALE「~」角标 + 后台静默重拉），
 * 避免旧盒子每次开机都重新拉取并解析几 MB～几十 MB 的 XMLTV。
 * 只存解析产物、不存原始 XML；文件损坏、地址/时区不匹配、超过最大时长都按无缓存处理。
 * 全程尽力而为：任何失败只丢缓存，不影响拉取与展示主流程。
 */
class EpgDiskCache(
    private val dirProvider: () -> File?,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    /** 磁盘快照：节目单表 + 当初成功拉取的毫秒时间戳 + 当初生效的地址。 */
    data class Snapshot(
        val programs: Map<String, List<EpgProgram>>,
        val fetchedAtMs: Long,
        val usedUrl: String,
    )

    fun save(
        url: String,
        timezoneId: String,
        programs: Map<String, List<EpgProgram>>,
        fetchedAtMs: Long,
    ) {
        // 空节目单不写盘：与内存缓存同口径，避免 HTML 错误页/DTD 拒绝的空白结果霸占缓存。
        if (programs.isEmpty()) return
        runCatching {
            val dir = dirProvider() ?: return
            dir.mkdirs()
            val payload = StoredEpg(
                url = url.trim(),
                timezoneId = timezoneId.trim(),
                fetchedAtMs = fetchedAtMs,
                programs = programs.mapValues { (_, list) ->
                    list.map { StoredProgram(it.title, it.startMs, it.stopMs) }
                },
            )
            val json = Json.encodeToString(payload)
            if (json.length > MAX_JSON_CHARS) return
            GZIPOutputStream(FileOutputStream(File(dir, fileName(url.trim(), timezoneId.trim()))))
                .use { it.write(json.toByteArray(Charsets.UTF_8)) }
            pruneOldFiles(dir)
        }.onFailure { TLog.w(TAG) { "EPG 磁盘缓存写入失败（忽略）：${it.message}" } }
    }

    fun load(url: String, timezoneId: String): Snapshot? = runCatching {
        val dir = dirProvider() ?: return null
        val normalized = url.trim()
        val tz = timezoneId.trim()
        val file = File(dir, fileName(normalized, tz))
        if (!file.isFile) return null
        val stored = GZIPInputStream(FileInputStream(file)).use { input ->
            Json.decodeFromString<StoredEpg>(String(readCapped(input), Charsets.UTF_8))
        }
        // 内容自带地址与时区：换地址、换时区或文件被拼接损坏时按无缓存处理。
        if (stored.url != normalized || stored.timezoneId != tz) return null
        val age = nowMs() - stored.fetchedAtMs
        if (age < 0 || age > MAX_AGE_MS) return null
        Snapshot(
            programs = stored.programs.mapValues { (_, list) -> list.map { EpgProgram(it.t, it.s, it.e) } },
            fetchedAtMs = stored.fetchedAtMs,
            usedUrl = stored.url,
        )
    }.onFailure { TLog.w(TAG) { "EPG 磁盘缓存读取失败，按无缓存处理：${it.message}" } }.getOrNull()

    private fun readCapped(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream(64 * 1024)
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            size += read
            if (size > MAX_FILE_BYTES) throw IOException("EPG 磁盘缓存文件超过体积上限")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun fileName(url: String, tz: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$url\u0000$tz".toByteArray(Charsets.UTF_8))
        return "epg_" + digest.joinToString("") { "%02x".format(it) } + ".json.gz"
    }

    /** 只保留最近 [MAX_FILES] 份缓存（换 EPG 地址会不断生成新文件），按修改时间淘汰。 */
    private fun pruneOldFiles(dir: File) {
        val files = dir.listFiles { f: File ->
            f.name.startsWith("epg_") && f.name.endsWith(".json.gz")
        } ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_FILES)
            .forEach { f -> runCatching { f.delete() } }
    }

    @Serializable
    private data class StoredEpg(
        val url: String,
        val timezoneId: String,
        val fetchedAtMs: Long,
        val programs: Map<String, List<StoredProgram>>,
    )

    @Serializable
    private data class StoredProgram(val t: String, val s: Long, val e: Long)

    companion object {
        /** 节目单按天滚动，超过一天再展示已无意义；冷启动预渲染只认 24 小时内的缓存。 */
        const val MAX_AGE_MS = 24L * 3_600_000L

        private const val MAX_FILES = 4
        private const val MAX_JSON_CHARS = 32 * 1024 * 1024
        private const val MAX_FILE_BYTES = 48L * 1024L * 1024L
        private const val TAG = "TVBoxEpgDiskCache"
    }
}
