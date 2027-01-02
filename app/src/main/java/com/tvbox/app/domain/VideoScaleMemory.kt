package com.tvbox.app.domain

/**
 * 按内容记忆的画面比例。
 *
 * 优先取该内容上次手动选择的模式；没有记录时回退设置里的全局默认值 [AppSettings.videoScaleMode]。
 * 全局默认值变化不会清空已单独记忆的条目——用户在某部影片/频道里主动切过，就继续沿用那次选择。
 */
fun AppSettings.resolveVideoScaleMode(contentKey: String?): VideoScaleMode {
    val stored = contentKey?.let { contentVideoScaleModes[it] }
    return VideoScaleMode.entries.firstOrNull { it.storageKey == stored } ?: videoScaleMode
}

/**
 * 手机竖屏播放器的画面比例：未按内容单独记忆且全局仍为默认 Fit 时改用「裁剪铺满」，
 * 让点播竖屏全屏与电视直播上半屏画面铺满；用户手动选过比例或显式改了全局比例则尊重原值。
 */
fun AppSettings.resolvePortraitVideoScaleMode(contentKey: String?): VideoScaleMode {
    val stored = contentKey?.let { contentVideoScaleModes[it] }
    if (stored != null) {
        return VideoScaleMode.entries.firstOrNull { it.storageKey == stored } ?: videoScaleMode
    }
    return if (videoScaleMode == VideoScaleMode.Fit) VideoScaleMode.Zoom else videoScaleMode
}

/** 覆盖表上限：每集/每频道手动切一次比例都会新增一条，不加约束会让 SharedPreferences 无限膨胀。 */
private const val MAX_CONTENT_VIDEO_SCALE_ENTRIES = 200

/** 把某个内容的画面比例写进覆盖表；纯函数，便于单测锁定"全局默认与单条覆盖不互相覆盖"。 */
fun AppSettings.withContentVideoScaleMode(contentKey: String?, mode: VideoScaleMode): AppSettings {
    if (contentKey.isNullOrBlank()) return copy(videoScaleMode = mode)
    // 先删再插让「最近使用」落到末尾，再按上限淘汰最旧条目（近似 LRU）。
    val updated = (contentVideoScaleModes - contentKey).toMutableMap()
    updated[contentKey] = mode.storageKey
    val trimmed = if (updated.size > MAX_CONTENT_VIDEO_SCALE_ENTRIES) {
        updated.toList().takeLast(MAX_CONTENT_VIDEO_SCALE_ENTRIES).toMap()
    } else {
        updated
    }
    return copy(contentVideoScaleModes = trimmed)
}

/** 点播：按影片标识 + 集记忆（换源不改变影片标识，换集则各自记忆）。 */
fun vodVideoScaleKey(apiLineId: String, movieId: String, episodeIndex: Int): String =
    "vod|$apiLineId|$movieId|$episodeIndex"

/** 电视/手机直播：按频道记忆（同频道换线路仍沿用同一选择）。 */
fun liveVideoScaleKey(groupName: String, channelName: String): String =
    "live|$groupName|$channelName"

/** 平台直播：按站点 + 房间记忆。 */
fun roomVideoScaleKey(site: String, roomId: String): String = "room|$site|$roomId"

/** 按内容记忆的字幕轨道；没有记录时返回 null（沿用播放器默认/当前选择）。 */
fun AppSettings.resolveSubtitleTrack(contentKey: String?): String? =
    contentKey?.let { contentSubtitleTracks[it] }

/** 字幕记忆覆盖表上限：与画面比例一致，避免偏好无限膨胀。 */
private const val MAX_CONTENT_SUBTITLE_ENTRIES = 200

/** 记录某内容的字幕轨道选择；[trackId] 为空串表示关闭字幕。纯函数，便于单测。 */
fun AppSettings.withContentSubtitleTrack(contentKey: String?, trackId: String): AppSettings {
    if (contentKey.isNullOrBlank()) return this
    val updated = (contentSubtitleTracks - contentKey).toMutableMap()
    updated[contentKey] = trackId
    val trimmed = if (updated.size > MAX_CONTENT_SUBTITLE_ENTRIES) {
        updated.toList().takeLast(MAX_CONTENT_SUBTITLE_ENTRIES).toMap()
    } else {
        updated
    }
    return copy(contentSubtitleTracks = trimmed)
}
