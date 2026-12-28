package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * SubscriptionDecoder 的 JVM 单测（通过 decodeWith 注入 java.util.Base64，
 * 避免依赖 android.util.Base64，纯 JVM 可直接运行）。
 *
 * 覆盖：base64 壳分支、JSON 明文直通、错误路径；AES/CBC（2423）壳因涉及
 * android.util.Base64 之外的完整解密链路，此处仅验证壳识别与解码，不覆盖密文。
 */
class SubscriptionDecoderTest {

    private fun decoder(decoder: (String) -> ByteArray): (String, String) -> String =
        { url, raw -> SubscriptionDecoder.decodeWith(url, raw, decoder) }

    private val jvmBase64: (String) -> ByteArray = { Base64.getDecoder().decode(it) }

    @Test
    fun jsonPlainTextPassesThrough() {
        val json = """{"sites":[{"name":"源A"}]}"""
        assertEquals(json, decoder(jvmBase64)("https://x.example", json))
    }

    @Test
    fun base64ShellIsDecoded() {
        // "XXXXXXXX**" 前缀 Base64 壳；壳内为 JSON。
        val payload = "{\"sites\":[{\"name\":\"源A\"}]}"
        val encoded = Base64.getEncoder().encodeToString(payload.toByteArray())
        val raw = "XXXXXXXX**$encoded"
        assertEquals(payload, decoder(jvmBase64)("https://x.example", raw))
    }

    @Test
    fun pseudoImageWithBraceByteStillDecodes() {
        // 伪图片（JPEG）二进制里恰好含 '{' 字节，且位于 ** 之前：
        // 不能被误判成 JSON，必须走 ** 抽取分支。
        val payload = "{\"sites\":[{\"name\":\"源A\"}]}"
        val encoded = Base64.getEncoder().encodeToString(payload.toByteArray())
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x7B) +
            "**".toByteArray() + encoded.toByteArray()
        val raw = String(bytes, Charsets.UTF_8)
        assertEquals(payload, decoder(jvmBase64)("https://x.example/tv", raw))
    }

    @Test
    fun inlineCommentLinesInsideArrayAreStripped() {
        // sites 数组中间用 // 注释掉站点：kotlinx 不认注释，必须逐行剥离。
        val raw = """
            {"sites":[
            {"key":"a"},
            //{"key":"b"},
            {"key":"c"}]}
        """.trimIndent()
        val out = decoder(jvmBase64)("https://x.example", raw)
        assertTrue(out.contains("\"key\":\"c\""))
        assertFalse(out.contains("\"key\":\"b\""))
    }

    @Test
    fun base64ShellEmptyAfterPrefixThrowsFixedError() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            decoder(jvmBase64)("https://x.example", "XXXXXXXX**   ")
        }
        assertEquals("订阅 Base64 解码失败", error.message)
    }

    @Test
    fun invalidBase64PayloadThrowsFixedError() {
        // 非合法 base64 输入应抛固定文案，不把底层异常原文透传给调用方。
        val error = assertThrows(IllegalArgumentException::class.java) {
            decoder(jvmBase64)("https://x.example", "XXXXXXXX**!!!not-base64!!!")
        }
        assertEquals("订阅 Base64 解码失败", error.message)
    }

    @Test
    fun emptyInputThrowsFixedError() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            decoder(jvmBase64)("https://x.example", "   ")
        }
        assertEquals("订阅内容为空", error.message)
    }

    // ---- 2423 Hex-AES-CBC 壳：往返 + 错误路径 ----

    /** 构造与解码器格式互逆的密文：hex("$#" + key + "#$") + hex(cipher) + hex(iv13)。 */
    private fun encryptForTest(key: String, iv13: String, plain: String): String {
        val keyBytes = key.take(16).padEnd(16, '0').toByteArray(Charsets.UTF_8)
        val ivBytes = iv13.take(16).padEnd(16, '0').toByteArray(Charsets.UTF_8)
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(keyBytes, "AES"),
            javax.crypto.spec.IvParameterSpec(ivBytes),
        )
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
        return hex("\$#$key#\$".toByteArray(Charsets.UTF_8)) + hex(encrypted) + hex(iv13.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun cbcShellRoundTrips() {
        val json = """{"sites":[{"key":"A","name":"源A","type":1,"api":"https://api.example/vod"}]}"""
        val payload = encryptForTest(key = "2423test", iv13 = "0123456789012", plain = json)
        // 往返：解码器应还原出原始 JSON 明文。
        assertEquals(json, decoder(jvmBase64)("https://x.example", payload))
    }

    @Test
    fun cbcShellWithWhitespaceStillDecodes() {
        val json = """{"sites":[{"name":"源B"}]}"""
        // iv13 必须恰好 13 个字符：壳格式约定 iv 取密文末尾 13 字符（不足 16 位补 0），
        // 此前用 14 字符的 "iv-12345678901" 导致加密/解密两侧 IV 永远错位，与空白无关。
        val payload = encryptForTest(key = "k2", iv13 = "iv12345678901", plain = json)
        // 部分发布者会在 hex 中夹空白/换行：解码前统一剔除。按字节对插入换行。
        assertEquals(json, decoder(jvmBase64)("https://x.example", payload.windowed(2, 2).joinToString("\n")))
    }

    @Test
    fun cbcShellBadHexThrowsFixedError() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            decoder(jvmBase64)("https://x.example", "2423zz-not-hex-at-all!")
        }
        assertEquals("订阅 Hex 解码失败", error.message)
    }

    @Test
    fun cbcShellMissingKeyMarkersThrowsFixedError() {
        // hex 解码成功但没有完整的 $#/#$ 密钥标记 → 格式错误文案。
        val error = assertThrows(IllegalArgumentException::class.java) {
            decoder(jvmBase64)("https://x.example", "242341424344")
        }
        assertEquals("订阅密文格式不合法", error.message)
    }

    @Test
    fun cbcShellWrongKeyThrowsFixedError() {
        val json = """{"sites":[{"name":"源C"}]}"""
        val payload = encryptForTest(key = "2423test", iv13 = "0123456789012", plain = json)
        // 把密文段破坏（截断 payload 尾部 13 字节 iv 区域的一半），PKCS5 校验必然失败。
        val corrupted = payload.dropLast(14)
        val error = assertThrows(IllegalArgumentException::class.java) {
            decoder(jvmBase64)("https://x.example", corrupted)
        }
        assertTrue(error.message!!.contains("解密失败"))
    }

    // ---- JSON 包络剥离：线上常见配置在明文前后带 // 免责声明注释行 ----

    /** 明文 JSON 前置 // 注释行（含 `[` 字符，考验按行剥离而非按字符定位）。 */
    @Test
    fun leadingCommentLinesAreStrippedFromPlainText() {
        val json = """{"sites":[{"name":"源D"}]}"""
        val raw = "//本人无公众号、无盈利\n//[所有内容仅供学习使用]\n\n$json"
        assertEquals(json, decoder(jvmBase64)("https://x.example", raw))
    }

    /** 2423 解密结果前置 // 注释行：XC.json 实测形态（解密成功但 JSON 不在开头导致导入失败）。 */
    @Test
    fun leadingCommentLinesAreStrippedAfterCbcDecrypt() {
        val json = """{"sites":[{"key":"A","name":"源E","type":3,"api":"csp_A"}]}"""
        val payload = encryptForTest(
            key = "2423test",
            iv13 = "1797162978263",
            plain = "//免责声明：本接口免费\n\n$json",
        )
        assertEquals(json, decoder(jvmBase64)("https://x.example", payload))
    }

    /** 非 // 开头的前置文字：按首个 { 定位兜底截取。 */
    @Test
    fun leadingProseIsExtractedByBraceFallback() {
        val json = """{"sites":[{"name":"源F"}]}"""
        val raw = "本配置免费分享 $json 请勿商用"
        assertEquals(json, decoder(jvmBase64)("https://x.example", raw))
    }

    /** 完全没有 JSON 边界的文本原样返回（上层报配置格式错误），不得误截。 */
    @Test
    fun textWithoutJsonBoundsIsReturnedAsIs() {
        val raw = "这不是一份配置，只是普通说明文字"
        assertEquals(raw, decoder(jvmBase64)("https://x.example", raw))
    }

    @Test
    fun doubleBase64ShellIsDecoded() {
        // 外层 Base64 包内层 Base64：必须剥两层才能得到 JSON（对齐 PHP tvboxVerify 多层壳）。
        val payload = "{\"sites\":[{\"name\":\"源A\"}]}"
        val inner = "**" + Base64.getEncoder().encodeToString(payload.toByteArray())
        val outer = "XXXXXXXX**" + Base64.getEncoder().encodeToString(inner.toByteArray())
        assertEquals(payload, decoder(jvmBase64)("https://x.example", outer))
    }

    @Test
    fun urlSafeBase64ShellIsDecoded() {
        // URL-Safe Base64 变体（- / _ / 缺省填充）：decode 前需还原为标准字符（对齐 PHP b64Decode）。
        val payload = "{\"sites\":[{\"name\":\"源A\"}]}"
        val std = Base64.getEncoder().encodeToString(payload.toByteArray())
        val urlSafe = std.replace('+', '-').replace('/', '_')
        val raw = "XXXXXXXX**$urlSafe"
        assertEquals(payload, decoder(jvmBase64)("https://x.example", raw))
    }

    /** 明文 JSON 末尾带控制字符（AES 填充残留 0x0e）：必须截到 JSON 边界，否则解析报 Extra data。 */
    @Test
    fun trailingControlBytesAfterJsonAreStripped() {
        val json = """{"sites":[{"name":"源G"}]}"""
        val raw = json + "\u000E".repeat(14)
        assertEquals(json, decoder(jvmBase64)("https://x.example", raw))
    }

    /** 2423 解密结果末尾带 0x0e 填充残留（cnliux.github.io/1 实测形态）。 */
    @Test
    fun trailingControlBytesAfterCbcDecryptAreStripped() {
        val json = """{"sites":[{"key":"A","name":"源H","type":1,"api":"https://api.example/vod"}]}"""
        val payload = encryptForTest(
            key = "123456",
            iv13 = "1794290634541",
            plain = json + "\u000E".repeat(14),
        )
        assertEquals(json, decoder(jvmBase64)("https://x.example", payload))
    }

    @Test
    fun embeddedImageBase64IsExtracted() {
        // 伪图片解密：JPEG/PNG/BMP 二进制内嵌 "**" Base64 配置，需先抽出密文段再解壳。
        val payload = "{\"sites\":[{\"name\":\"源A\"}]}"
        val encoded = Base64.getEncoder().encodeToString(payload.toByteArray())
        // 用非 Base64 二进制字节模拟图片头，随后内嵌 "**" Base64。
        val fakeJpeg = "\u0000\u0001\u0002\u00FF\u00D8\u00FF\u00E0\u0000\u0010" + "**$encoded"
        assertEquals(payload, decoder(jvmBase64)("https://x.example", fakeJpeg))
    }
}
