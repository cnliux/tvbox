package com.tvbox.app.spider

import com.tvbox.app.util.TLog

/**
 * JarLoader（Java）的日志桥：TLog 的方法是 inline，Java 侧无法调用，
 * 这里提供非 inline 的薄封装，让「jar 下载/校验/信任/加载」失败原因能进 logcat 与崩溃日志。
 *
 * 只记原因与体积，不记完整 URL（URL 属于用户导入内容，按 LogRedaction 口径脱敏）。
 */
object SpiderJarLog {

    fun info(message: String) {
        TLog.w("JarLoader") { message }
    }

    fun failure(message: String) {
        TLog.w("JarLoader") { message }
    }
}
