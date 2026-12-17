package com.tvbox.app.domain

/**
 * OTA 下载可靠性工具（纯 Kotlin，不依赖 Android，可直接 JVM 单测）。
 *
 * 设计约束：
 * - 更新清单与安装包统一走 GitHub 官方源（清单 `raw.githubusercontent.com`、
 *   安装包 `apkUrl`），已取消多 CDN 镜像、探活测速与健康度排序：
 *   镜像可用性不可控且残缺坏包会污染断点续传，单线路链路确定、易排查；
 * - 下载保留断点续传（`.part` + ETag 门禁）、停滞检测与进度单调闸门。
 */

/** 下载进度停滞判定阈值：已收字节持续无变化超过该时长视为线路假死，快速失败。 */
const val DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS = 90_000L

/**
 * 下载假死判定（纯函数）：本轮采样 [received] 与上次采样 [lastReceived] 相同，
 * 且距上次字节变化（[lastChangeMs]）已超过 [timeoutMs]。
 * 任务刚开始（尚未收到字节）时 lastReceived 传 0、lastChangeMs 传任务开始时间即可，
 * 让长期停在 0 字节的 PENDING/RUNNING 任务也能被快速判定，而不是等整体截止时间。
 */
fun isOtaDownloadStalled(
    received: Long,
    lastReceived: Long,
    lastChangeMs: Long,
    nowMs: Long,
    timeoutMs: Long = DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS,
): Boolean = received == lastReceived && nowMs - lastChangeMs >= timeoutMs

/**
 * 下载进度闸门：未知进度（-1）不上报；只向 UI 上报严格递增的值；
 * 100% 只上报一次，完成后忽略后续回调，避免系统下载器与应用内下载器
 * 对同一任务重复触发安装态。
 */
class OtaDownloadProgressGate(private val emit: (Int) -> Unit) {
    private var lastReported = -1
    private var completed = false

    fun onProgress(value: Int) {
        if (completed) return
        val safe = value.coerceIn(-1, 100)
        if (safe == 100) {
            completed = true
            lastReported = 100
            emit(100)
            return
        }
        if (safe > lastReported) {
            lastReported = safe
            emit(safe)
        }
    }
}

/**
 * #321：把底层错误文案归一成用户可读的具体原因，优先给出签名冲突 / 存储空间不足的明确提示。
 * 返回 null 表示没有可明确归因的原因。下载失败与安装失败上报共用，避免两处文案不一致。
 */
fun otaFailureReason(message: String?): String? {
    val text = message.orEmpty()
    return when {
        text.contains("签名冲突", ignoreCase = true) ||
            text.contains("签名不一致", ignoreCase = true) ||
            text.contains("SIGNATURE", ignoreCase = true) ||
            text.contains("INSTALL_FAILED_SIGNATURE", ignoreCase = true) ||
            text.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE", ignoreCase = true) ||
            text.contains("INSTALL_PARSE_FAILED", ignoreCase = true) ->
            "安装包签名冲突或解析失败（与已安装版本不一致，请先卸载旧版再安装）"
        text.contains("空间不足", ignoreCase = true) ||
            text.contains("INSUFFICIENT_SPACE", ignoreCase = true) ||
            text.contains("INSUFFICIENT_STORAGE", ignoreCase = true) ->
            "存储空间不足，请清理设备空间后重试"
        text.contains("校验失败", ignoreCase = true) -> "安装包校验未通过，请重新下载"
        text.contains("无进展", ignoreCase = true) -> "下载长时间无进展"
        text.contains("超时", ignoreCase = true) || text.contains("TIMEOUT", ignoreCase = true) ->
            "下载超时，请检查网络后重试"
        else -> null
    }
}
