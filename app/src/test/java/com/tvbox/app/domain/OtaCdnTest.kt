package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OTA 下载可靠性纯函数测试：停滞判定、进度单调闸门、失败原因归一。
 * 多 CDN 镜像/测速/健康度机制已取消（单线路官方源），对应测试随之移除。
 */
class OtaCdnTest {

    @Test
    fun stalledDetectionCoversZeroProgressAndFrozenBytes() {
        // 刚开始下载（0 字节）也受停滞阈值约束：PENDING/RUNNING 假死不再等 15 分钟整体截止。
        assertTrue(isOtaDownloadStalled(0L, 0L, 0L, DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS))
        assertFalse(isOtaDownloadStalled(0L, 0L, 0L, DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS - 1))
        // 字节有推进：即使超过阈值也不算停滞。
        assertFalse(isOtaDownloadStalled(1_024L, 0L, 0L, DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS * 10))
        // 中途冻结：字节数不再变化且超过阈值。
        assertTrue(isOtaDownloadStalled(
            4_096L,
            4_096L,
            1_000L,
            1_000L + DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS,
        ))
        assertFalse(isOtaDownloadStalled(
            4_096L,
            4_096L,
            1_000L,
            1_000L + DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS - 1,
        ))
    }

    @Test
    fun progressGateSuppressesRegressionAndUnknown() {
        val reported = mutableListOf<Int>()
        val gate = OtaDownloadProgressGate { reported += it }
        gate.onProgress(-1) // 未知进度不上报
        gate.onProgress(0)
        gate.onProgress(50)
        gate.onProgress(0)  // 低于已上报值不上报（单调闸门）
        gate.onProgress(20)
        gate.onProgress(60)
        assertEquals(listOf(0, 50, 60), reported)
    }

    @Test
    fun progressGateEmitsCompletionOnlyOnce() {
        val reported = mutableListOf<Int>()
        val gate = OtaDownloadProgressGate { reported += it }
        gate.onProgress(100)
        gate.onProgress(100)
        gate.onProgress(80)
        gate.onProgress(-1)
        assertEquals(listOf(100), reported)
    }

    @Test
    fun progressGateClampsOutOfRangeValues() {
        val reported = mutableListOf<Int>()
        val gate = OtaDownloadProgressGate { reported += it }
        gate.onProgress(Int.MIN_VALUE)
        gate.onProgress(30)
        gate.onProgress(150)
        assertEquals(listOf(30, 100), reported)
    }

    @Test
    fun failureReasonMapsSignatureConflictAndStorageShortage() {
        // #321：签名冲突/存储不足等底层文案归一成用户可读的具体原因，下载与安装共用。
        assertEquals(
            "安装包签名冲突或解析失败（与已安装版本不一致，请先卸载旧版再安装）",
            otaFailureReason("签名冲突，请先卸载旧版本"),
        )
        assertEquals(
            "存储空间不足，请清理设备空间后重试",
            otaFailureReason("INSUFFICIENT_STORAGE"),
        )
        assertNull(otaFailureReason("HTTP 404 not found"))
        assertNull(otaFailureReason(null))
    }

    @Test
    fun failureReasonMapsVerificationAndStallText() {
        // 坏包（长度对但 SHA-256 错）与停滞的归因文案锁定，避免两处不一致。
        assertEquals("安装包校验未通过，请重新下载", otaFailureReason("安装包校验失败，请重新下载"))
        assertEquals("下载长时间无进展", otaFailureReason("更新下载长时间无进展"))
        assertEquals("下载超时，请检查网络后重试", otaFailureReason("TIMEOUT waiting for download"))
    }
}
