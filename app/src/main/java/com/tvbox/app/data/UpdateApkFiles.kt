package com.tvbox.app.data

import java.io.File
import java.security.MessageDigest

internal fun updateApkSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private val SHA256_HEX = Regex("^[0-9a-f]{64}$")

/**
 * 安装/导出/复用前校验下载包：清单必须给出合法 SHA-256，且实际字节数与哈希均匹配。
 * 缺失或格式非法一律拒绝，避免把损坏/被替换的 APK 交给系统安装器。
 */
internal fun verifyUpdateApk(file: File, expectedSha256: String, expectedSize: Long = 0L): Boolean {
    if (!file.isFile || file.length() <= 0L) return false
    val expected = expectedSha256.trim().lowercase()
    if (!SHA256_HEX.matches(expected)) return false
    if (expectedSize > 0L && file.length() != expectedSize) return false
    return updateApkSha256(file).equals(expected, ignoreCase = true)
}
