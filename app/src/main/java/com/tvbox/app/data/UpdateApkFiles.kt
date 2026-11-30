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

// v1.0.66：SHA-256 阻断校验已彻底移除。updateApkSha256 仅用于清单记录、日志与导出复制自检，
// 不再对安装链路做「缺 sha/哈希不符即拒绝」门禁；坏包由系统安装器兜底暴露。
