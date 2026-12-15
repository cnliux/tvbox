package com.tvbox.app.data

import com.tvbox.app.data.live.LiveProxyHandle

/**
 * 平台直播「连续 FLV 代理」的遗留兼容层。
 *
 * 历史实现是 Go（`platform_live_go`）+ gomobile：预建双连接续流。用户已明确
 * 指出该代理本身有卡顿/重连问题，要求放弃，因此随 Go 目录整体删除。
 *
 * 现行口径（与 pure_live 一致）：官方流地址**直连** ExoPlayer；断流恢复靠
 * `resolve(forceRefresh = true)` 重新解析签名 + 播放器自动重连，不再有本机中继。
 *
 * 保留本对象只为让既有播放页分支继续编译：`shouldWrap` 恒 false、`start` 恒 null，
 * 播放页因此始终走直连。后续清理 UI 分支时可整体删除本文件。
 */
object FlvContinuityProxy {

    fun shouldWrap(site: String, protocol: String, url: String = ""): Boolean = false

    fun start(
        site: String,
        roomId: String,
        candidateIndex: Int,
        url: String,
        headers: Map<String, String>,
    ): LiveProxyHandle? = null
}
