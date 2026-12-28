package com.tvbox.app.data

import android.util.Base64
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * TVBox 订阅内容解码（行为对齐 tvbox_decrypt.php 的 tvboxVerify）：
 * 1. JSON 明文直通；
 * 2. "XXXXXXXX**" Base64 壳（宽容 URL-Safe 变体），可多层嵌套；
 * 3. "2423..." Hex/AES-CBC 壳（key 在 `$#..#$` 之间、iv 取末尾 13 个字符，不足 16 位补 0）；
 * 4. JPEG/PNG/BMP 伪图片内嵌 "**" Base64 配置（从图片二进制中抽出密文再解壳）；
 * 5. 明文/解密结果前后带 // 注释、HTML 包裹时提取 JSON；`./ ../` 相对路径修正，`__JS1__/__JS2__` 还原。
 *
 * 解壳主流程最多剥 5 层壳（对齐 PHP tvboxVerify），支持 Base64 与 2423-AES 任意交替嵌套。
 *
 * 容错约定：任何一步失败都只抛固定文案的 [IllegalArgumentException]，
 * 不把底层异常原文（可能含密文/密钥片段/URL）回传给 UI；
 * 相对路径修正逐行隔离，单行异常不会影响其余行。
 */
object SubscriptionDecoder {

    private const val BLOCK = 16
    /** 解壳层数上限，与 tvbox_decrypt.php 一致：常规发布最多双层，5 层兜底防极端嵌套。 */
    private const val MAX_LAYERS = 5
    private const val EMPTY_ERROR = "订阅内容为空"
    private const val BASE64_ERROR = "订阅 Base64 解码失败"
    private const val HEX_ERROR = "订阅 Hex 解码失败"
    private const val CIPHER_FORMAT_ERROR = "订阅密文格式不合法"
    private const val CIPHER_ERROR = "订阅解密失败，请检查密钥或内容格式"

    /** 先匹配 `../` 再匹配 `./`，一次 replace 不会把替换结果里的 `./` 再处理一遍。 */
    private val relativeRef = Regex("""\.\./|\./""")

    /** 伪图片内嵌 Base64 配置：JPEG/PNG/BMP 图片里 `**` 之后的 Base64（含 = ），遇非 Base64 字符截止。 */
    private val embeddedBase64 = Regex("""\*\*([A-Za-z0-9+/=]{16,})""")

    fun decode(url: String, raw: String): String {
        // 线上默认解码器仍走 android.util.Base64（行为不变）；JVM 单测可用 decodeWith 注入 java.util.Base64。
        return decodeWith(url, raw, ::androidBase64)
    }

    /**
     * 可注入 base64 解码器的解码入口，供 JVM 单测覆盖 [peelLayer] 的 Base64 分支，
     * 避免依赖 android.util.Base64（纯 JVM 无法直接调用）。线上 [decode] 行为与此等价。
     */
    internal fun decodeWith(url: String, raw: String, base64Decoder: (String) -> ByteArray): String {
        var text = raw.trim()
        if (text.isEmpty()) throw IllegalArgumentException(EMPTY_ERROR)
        if (text.startsWith("\uFEFF")) text = text.drop(1).trim()
        if (text.isEmpty()) throw IllegalArgumentException(EMPTY_ERROR)
        if (startsJsonCandidate(text)) return fix(url, extractJsonPayload(text))
        // 伪图片格式接口（JPEG/PNG/BMP 内嵌 "**" Base64 配置）：先抽出密文段，避免把
        // 图片二进制喂给 Base64 解码器导致失败（对齐 PHP httpGet/tvboxVerify 的 extractFromImage）。
        if (text.contains("**")) {
            embeddedBase64.find(text)?.let { match ->
                text = "**" + match.groupValues[1]
            }
        }
        // 解壳主流程：最多剥 5 层 Base64 / 2423-AES 壳，每剥一层后判断是否已是 JSON。
        repeat(MAX_LAYERS) {
            val peeled = peelLayer(text, base64Decoder) ?: return@repeat
            text = peeled
            if (startsJsonCandidate(text)) return@repeat
        }
        if (text.isBlank()) throw IllegalArgumentException(EMPTY_ERROR)
        return fix(url, extractJsonPayload(text))
    }

    /** 判断文本是否已能提取出 JSON（对齐 PHP 的 extractJsonCandidate 开头判定）。 */
    private fun startsJsonCandidate(text: String): Boolean {
        val trimmed = text.trimStart()
        if (trimmed.isEmpty()) return false
        // 必须以 { 或 [ 开头：伪图片（JPEG/PNG/BMP）的二进制里常恰好含 '{' 字节，
        // 若按「全文搜索」判定，会把图片误当成 JSON，导致后面的 ** 伪图片抽取根本不执行。
        if (trimmed[0] != '{' && trimmed[0] != '[') return false
        return extractJsonPayload(trimmed).let { it.startsWith("{") || it.startsWith("[") }
    }

    /**
     * 剥一层壳：优先 "**" Base64（宽容 URL-Safe），再试 "2423" Hex-AES。
     * 返回剥出的明文，剥不动（既无 ** 也无 2423 前缀）返回 null。
     */
    private fun peelLayer(text: String, base64Decoder: (String) -> ByteArray): String? {
        val index = text.indexOf("**")
        if (index >= 0) {
            val encoded = text.substring(index + 2).filterNot { it.isWhitespace() }
            // URL-Safe 变体容错：- → +、_ → /（对齐 PHP b64Decode）。
            val sanitized = encoded.replace('-', '+').replace('_', '/')
            if (sanitized.isEmpty()) throw IllegalArgumentException(BASE64_ERROR)
            val bytes = runCatching { base64Decoder(sanitized) }
                .getOrElse { throw IllegalArgumentException(BASE64_ERROR) }
            val decoded = runCatching { String(bytes, StandardCharsets.UTF_8) }
                .getOrElse { throw IllegalArgumentException(BASE64_ERROR) }
            if (decoded.isBlank()) throw IllegalArgumentException(BASE64_ERROR)
            return decoded
        }
        // 2423 前缀判断必须在剔除空白之后：部分发布者按字节对在 hex 里插换行，
        // 原文开头是「24\n23」，先判前缀会漏掉整条密文壳。
        if (text.filterNot { it.isWhitespace() }.startsWith("2423")) {
            return cbcShell(text.filterNot { it.isWhitespace() })
        }
        return null
    }

    /**
     * 提取 JSON 包络：线上常见配置在明文/解密结果的前后带有 `//` 免责声明注释行
     * （如 XC.json 的「//本人无公众号…[所有内容仅供学习使用…]」），不剥离会让
     * JSON 解析直接失败。策略：
     * 1. 已是 JSON 开头则原样返回；
     * 2. 逐行剥离 `//` 注释行（注释里可能含 `[` `{` 字符，必须先按行剥再定位）；
     * 3. 仍非 JSON 开头时按首个 `{`/`[` 与最后一个 `}`/`]` 截取兜底；
     * 4. 完全找不到 JSON 边界则原样返回，让上层报配置格式错误。
     */
    private fun extractJsonPayload(text: String): String {
        // 先无条件按行剥离 `//` 注释行：线上配置（如饭太硬）会在 sites 数组中间用
        // `//{...},` 注释掉站点，kotlinx JSON 不认注释，不剥离会整份解析失败。
        val stripped = text.lineSequence()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
            .trim()
        // AES 解密结果末尾可能带 PKCS#7 填充字节（如 0x0e），String.trim() 不把它们当空白；
        // 先去掉尾部控制字符，再按 JSON 边界截断，避免 parseToJsonElement 报 Extra data。
        val cleaned = stripped.trimEnd { it <= ' ' || it == '\uFEFF' }
        if (cleaned.startsWith("{") || cleaned.startsWith("[")) {
            val end = maxOf(cleaned.lastIndexOf('}'), cleaned.lastIndexOf(']'))
            if (end == cleaned.lastIndex) return cleaned
            if (end > 0) return cleaned.substring(0, end + 1)
            return cleaned
        }
        val objectStart = cleaned.indexOf('{')
        val arrayStart = cleaned.indexOf('[')
        val start = when {
            objectStart < 0 && arrayStart < 0 -> return cleaned
            objectStart < 0 -> arrayStart
            arrayStart < 0 -> objectStart
            else -> minOf(objectStart, arrayStart)
        }
        val end = maxOf(cleaned.lastIndexOf('}'), cleaned.lastIndexOf(']'))
        if (end <= start) return cleaned
        return cleaned.substring(start, end + 1)
    }

    /** android.util.Base64 的适配实现；与既有 [peelLayer] 的 Base64.DEFAULT 解码一致。 */
    private fun androidBase64(encoded: String): ByteArray =
        Base64.decode(encoded, Base64.DEFAULT)

    private fun cbcShell(data: String): String {
        // decoded 保留原始大小写（key/iv 是 AES 字节，大小写敏感：A 与 a 是不同的
        // 字节值，lowercase() 会把含大写字母的 key 悄悄转小写导致解密失败）。
        val decoded = runCatching { String(hex2Byte(data), StandardCharsets.UTF_8) }
            .getOrElse { throw IllegalArgumentException(HEX_ERROR) }
        // 分隔符 $#/#$ 不含字母，lowercase 前后位置不变，故用 lower 只做定位。
        val lower = decoded.lowercase()
        val keyStart = lower.indexOf("\$#")
        if (keyStart < 0) throw IllegalArgumentException(CIPHER_FORMAT_ERROR)
        val keyEnd = lower.indexOf("#\$", startIndex = keyStart + 2)
        if (keyEnd < keyStart) throw IllegalArgumentException(CIPHER_FORMAT_ERROR)

        val key = padEnd(decoded.substring(keyStart + 2, keyEnd))
        val iv = padEnd(decoded.takeLast(13))
        val bodyStart = data.indexOf("2324")
        val bodyEnd = data.length - 26
        if (bodyStart < 0 || bodyEnd <= bodyStart + 4) throw IllegalArgumentException(CIPHER_FORMAT_ERROR)
        val body = runCatching { hex2Byte(data.substring(bodyStart + 4, bodyEnd)) }
            .getOrElse { throw IllegalArgumentException(HEX_ERROR) }

        val plain = runCatching {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"),
                IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)),
            )
            cipher.doFinal(body)
        }.getOrElse { throw IllegalArgumentException(CIPHER_ERROR) }
        return String(plain, StandardCharsets.UTF_8)
    }

    private fun padEnd(value: String): String = value.take(BLOCK).padEnd(BLOCK, '0')

    /** 严格逐字节解析；非法字符只抛固定文案，避免 toInt(16) 把原文带进异常消息。 */
    private fun hex2Byte(source: String): ByteArray {
        if (source.length % 2 != 0) throw IllegalArgumentException(HEX_ERROR)
        val bytes = ByteArray(source.length / 2)
        for (index in bytes.indices) {
            val high = Character.digit(source[index * 2], 16)
            val low = Character.digit(source[index * 2 + 1], 16)
            if (high < 0 || low < 0) throw IllegalArgumentException(HEX_ERROR)
            bytes[index] = ((high shl 4) or low).toByte()
        }
        return bytes
    }

    private fun fix(url: String, data: String): String {
        val tokens = data.replace("__JS1__", "./").replace("__JS2__", "../")
        // 逐行处理：某一行的相对地址非法或含特殊字符时保留该行原文，不影响其它配置。
        return tokens.lineSequence().joinToString("\n") { line ->
            runCatching { relativeRef.replace(line) { match -> resolve(url, match.value) } }
                .getOrDefault(line)
        }
    }

    private fun resolve(base: String, ref: String): String {
        if (base.isBlank()) return ref
        return runCatching { URL(URL(base), ref).toString() }.getOrDefault(ref)
    }
}
