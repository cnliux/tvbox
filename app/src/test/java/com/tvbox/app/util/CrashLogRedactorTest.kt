package com.tvbox.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S1-03 / S1-07：导出与日志脱敏的纯函数回归（语料含真实形式的签名参数）。 */
class CrashLogRedactorTest {

    @Test
    fun redactsEveryKnownSecretShape() {
        val raw = listOf(
            "https://cdn.example.com/live.flv?token=abc123DEF456&expire=1799999999",
            "https://api.example.com/vod?sign=9f8e7d6c5b4a3210&key=secret",
            "Authorization: Bearer sk-abcdefghijklmnopqrstuvwxyz",
            "api key AIzaSyA1234567890abcdefghijklmnopqrstuvw leaked",
            "nested?a=1&auth=tokenvalue&b=2",
        ).joinToString("\n")

        val redacted = CrashLogRedactor.redactAll(raw)
        assertFalse("导出的文件不得残留任何 token= 取值", redacted.contains("token=abc"))
        assertFalse(redacted.contains("sign=9f8e"))
        assertFalse(redacted.contains("expire=1799"))
        assertFalse(redacted.contains("Bearer sk-"))
        assertFalse(redacted.contains("AIzaSy"))
        assertFalse(redacted.contains("auth=tokenvalue"))

        assertTrue(redacted.contains("cdn.example.com/live.flv"))
        assertTrue(redacted.contains("token=***"))
        assertTrue(redacted.contains("&b=2"))
    }

    @Test
    fun redactsPlatformLiveSignatureParams() {
        val raw = "live https://example.com/flv?wsSecret=deadbeef&wsTime=1799999999&secret=cafebabe&session=s1&cookie=c1"
        val out = CrashLogRedactor.redact(raw)
        assertFalse(out.contains("deadbeef"))
        assertFalse(out.contains("1799999999"))
        assertFalse(out.contains("cafebabe"))
        assertFalse(out.contains("session=s1"))
        assertFalse(out.contains("cookie=c1"))
        assertTrue(out.contains("wsSecret=***"))
        assertTrue(out.contains("wsTime=***"))
        assertTrue(out.contains("secret=***"))
    }

    @Test
    fun keepsHostAndPathForTriage() {
        val line = "play https://source.example.com/api.php/provide/vod/?ac=videolist&token=huge-secret"
        val out = CrashLogRedactor.redact(line)
        assertEquals(
            "play https://source.example.com/api.php/provide/vod/?ac=videolist&token=***",
            out,
        )
    }

    @Test
    fun `PF-10 与 CrashHandler 对齐的键名同样被遮盖`() {
        val raw = "GET https://idp.example.com/cb?password=hunter2&passwd=p2&pwd=p3&id_token=eyJabc" +
            "&refresh_token=r3fresh&api_key=AKxyz&apikey=AK2&client_secret=cs1&x-amz-signature=sig1"
        val out = CrashLogRedactor.redact(raw)
        listOf(
            "hunter2", "p2", "p3", "eyJabc", "r3fresh", "AKxyz", "AK2", "cs1", "sig1",
        ).forEach { secret ->
            assertFalse("泄漏未脱敏的取值：$secret", out.contains(secret))
        }
        // 键名保留、值被遮盖，host/path 不受影响。
        assertTrue(out.contains("password=***"))
        assertTrue(out.contains("pwd=***"))
        assertTrue(out.contains("id_token=***"))
        assertTrue(out.contains("idp.example.com/cb"))
    }

    @Test
    fun idempotentAndSafeOnEmptyInput() {
        val once = CrashLogRedactor.redact("?token=abc&key=def")
        assertEquals(once, CrashLogRedactor.redact(once))
        assertEquals("", CrashLogRedactor.redact(""))
        assertEquals("\n", CrashLogRedactor.redactAll(""))
    }
}
