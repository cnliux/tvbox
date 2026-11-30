package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/**
 * v1.0.66：verifyUpdateApk 已删除，安装链路不再做 SHA-256 阻断。
 * 这里只锁定仍被清单记录/日志使用的 updateApkSha256 计算正确性。
 */
class UpdateApkFilesTest {

    private fun tempApk(bytes: ByteArray): File {
        val file = File(
            System.getProperty("java.io.tmpdir"),
            "update_apk_test_${System.nanoTime()}.apk",
        )
        file.writeBytes(bytes)
        return file
    }

    @Test
    fun sha256OfEmptyFileIsStable() {
        val apk = tempApk(ByteArray(0))
        try {
            assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                updateApkSha256(apk),
            )
        } finally {
            apk.delete()
        }
    }

    @Test
    fun differentBytesProduceDifferentSha256() {
        val a = tempApk(ByteArray(1024) { (it % 251).toByte() })
        val b = tempApk(ByteArray(1024) { (it % 251).toByte() } + byteArrayOf(1))
        try {
            assertNotEquals(updateApkSha256(a), updateApkSha256(b))
        } finally {
            a.delete()
            b.delete()
        }
    }
}
