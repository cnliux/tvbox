package com.tvbox.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportMessageTest {

    @Test
    fun `decode and parse failures are treated as failures`() {
        assertTrue(isImportFailureMessage("导入失败：timeout"))
        assertTrue(isImportFailureMessage("订阅解码失败：格式不合法"))
        assertTrue(isImportFailureMessage("配置解析失败：bad json"))
        assertTrue(isImportFailureMessage("JSON 解析失败：unexpected token"))
        assertTrue(isImportFailureMessage("配置格式不合法，请提供 TVBox JSON 或 sources.json"))
        assertTrue(isImportFailureMessage("配置缺少 sites / storeHouse / data 字段"))
        assertTrue(isImportFailureMessage("请粘贴配置内容或输入订阅地址"))
        assertTrue(isImportFailureMessage("正在导入上一份配置，请稍候再试。"))
        assertTrue(isImportFailureMessage("识别为 m3u 直播源文本（10 个频道），请改用其网络地址导入"))
    }

    @Test
    fun `successful import messages are not failures`() {
        assertFalse(isImportFailureMessage("新增 101 个视频源"))
        assertFalse(isImportFailureMessage("导入完成：没有可新增的源"))
        assertFalse(isImportFailureMessage("已识别为 m3u 直播订阅并追加到直播源列表：共 10 个频道"))
        assertFalse(isImportFailureMessage("该直播订阅地址已存在：共 10 个频道"))
    }
}
