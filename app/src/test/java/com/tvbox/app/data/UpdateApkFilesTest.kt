package com.tvbox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 安装链路恢复 SHA-256 阻断校验：锁定哈希计算与 verifyUpdateApk 的拒绝/放行行为。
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

    @Test
    fun verifyUpdateApkRequiresMatchingHashAndSize() {
        val apk = tempApk("apk-bytes".toByteArray())
        try {
            val sha = updateApkSha256(apk)
            assertTrue(verifyUpdateApk(apk, sha, apk.length()))
            assertFalse(verifyUpdateApk(apk, sha, apk.length() + 1))
            assertFalse(verifyUpdateApk(apk, "0".repeat(64), apk.length()))
            assertFalse(verifyUpdateApk(apk, "", apk.length()))
            assertFalse(verifyUpdateApk(apk, "not-a-sha", apk.length()))
        } finally {
            apk.delete()
        }
    }
}
