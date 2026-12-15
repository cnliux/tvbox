package com.tvbox.app.data

import android.util.Base64
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * TVBox 订阅内容解码（行为对齐 TVBox 宿主 Decoder / jar-dump 的 DecoderLite）：
 * 1. JSON 明文直通；
 * 2. "XXXXXXXX**" 前缀 Base64 壳；
 * 3. "2423..." Hex/AES-CBC 壳（key 在 `$#..#$` 之间、iv 取末尾 13 个字符，不足 16 位补 0）；
 * 4. `./ ../` 相对路径修正（jx/.ext 常见写法），`__JS1__/__JS2__` 还原为 `./ ../`。
 *
 * 容错约定：任何一步失败都只抛固定文案的 [IllegalArgumentException]，
 * 不把底层异常原文（可能含密文/密钥片段/URL）回传给 UI；
 * 相对路径修正逐行隔离，单行异常不会影响其余行。
 */
object SubscriptionDecoder {

    private const val BLOCK = 16
    private const val EMPTY_ERROR = "订阅内容为空"
    private const val BASE64_ERROR = "订阅 Base64 解码失败"
    private const val HEX_ERROR = "订阅 Hex 解码失败"
    private const val CIPHER_FORMAT_ERROR = "订阅密文格式不合法"
    private const val CIPHER_ERROR = "订阅解密失败，请检查密钥或内容格式"

    /** 先匹配 `../` 再匹配 `./`，一次 replace 不会把替换结果里的 `./` 再处理一遍。 */
    private val relativeRef = Regex("""\.\./|\./""")

    fun decode(url: String, raw: String): String {
        // 线上默认解码器仍走 android.util.Base64（行为不变）；JVM 单测可用 decodeWith 注入 java.util.Base64。
        return decodeWith(url, raw, ::androidBase64)
    }

    /**
     * 可注入 base64 解码器的解码入口，供 JVM 单测覆盖 [base64Shell] 的 Base64 分支，
     * 避免依赖 android.util.Base64（纯 JVM 无法直接调用）。线上 [decode] 行为与此等价。
     */
    internal fun decodeWith(url: String, raw: String, base64Decoder: (String) -> ByteArray): String {
        var text = raw.trim()
        if (text.isEmpty()) throw IllegalArgumentException(EMPTY_ERROR)
        if (text.startsWith("\uFEFF")) text = text.drop(1).trim()
        if (text.isEmpty()) throw IllegalArgumentException(EMPTY_ERROR)
        if (text.startsWith("{") || text.startsWith("[")) {
            return fix(url, text)
        }
        if (text.contains("**")) text = base64Shell(text, base64Decoder)
        // 2423 前缀判断必须在剔除空白之后：部分发布者按字节对在 hex 里插换行，
        // 原文开头是「24\n23」，先判前缀会漏掉整条密文壳。
        val compact = text.filterNot { it.isWhitespace() }
        if (compact.startsWith("2423")) text = cbcShell(compact)
        if (text.isBlank()) throw IllegalArgumentException(EMPTY_ERROR)
        return fix(url, extractJsonPayload(text))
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
        if (text.startsWith("{") || text.startsWith("[")) return text
        val stripped = text.lineSequence()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
            .trim()
        if (stripped.startsWith("{") || stripped.startsWith("[")) return stripped
        val objectStart = stripped.indexOf('{')
        val arrayStart = stripped.indexOf('[')
        val start = when {
            objectStart < 0 && arrayStart < 0 -> return stripped
            objectStart < 0 -> arrayStart
            arrayStart < 0 -> objectStart
            else -> minOf(objectStart, arrayStart)
        }
        val end = maxOf(stripped.lastIndexOf('}'), stripped.lastIndexOf(']'))
        if (end <= start) return stripped
        return stripped.substring(start, end + 1)
    }

    /** android.util.Base64 的适配实现；与既有 [base64Shell] 的 Base64.DEFAULT 解码一致。 */
    private fun androidBase64(encoded: String): ByteArray =
        Base64.decode(encoded, Base64.DEFAULT)

    private fun base64Shell(data: String, base64Decoder: (String) -> ByteArray): String {
        val index = data.indexOf("**")
        if (index < 8) return data
        val encoded = data.substring(index + 2).filterNot { it.isWhitespace() }
        if (encoded.isEmpty()) throw IllegalArgumentException(BASE64_ERROR)
        val bytes = runCatching { base64Decoder(encoded) }
            .getOrElse { throw IllegalArgumentException(BASE64_ERROR) }
        val decoded = runCatching { String(bytes, StandardCharsets.UTF_8) }
            .getOrElse { throw IllegalArgumentException(BASE64_ERROR) }
        if (decoded.isBlank()) throw IllegalArgumentException(BASE64_ERROR)
        return decoded
    }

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
