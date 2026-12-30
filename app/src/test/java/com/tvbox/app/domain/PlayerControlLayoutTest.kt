package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 三类播放器按钮分场景配置的契约测试。 */
class PlayerControlLayoutTest {

    @Test
    fun `vod defaults keep primary buttons and hide secondary buttons`() {
        val keys = PlayerControlLayout.visibleKeys(PlayerSurface.Vod)
        assertTrue(PlayerControlButton.Cast.storageKey in keys)
        assertTrue(PlayerControlButton.Episodes.storageKey in keys)
        assertTrue(PlayerControlButton.Sources.storageKey in keys)
        assertTrue(PlayerControlButton.Speed.storageKey in keys)
        assertTrue(PlayerControlButton.Quality.storageKey in keys)
        // 次要/诊断入口默认隐藏，避免底栏堆满低频按钮。
        assertFalse(PlayerControlButton.AudioTracks.storageKey in keys)
        assertFalse(PlayerControlButton.SubtitleTracks.storageKey in keys)
        assertFalse(PlayerControlButton.Resize.storageKey in keys)
        assertFalse(PlayerControlButton.Skip.storageKey in keys)
        assertFalse(PlayerControlButton.Info.storageKey in keys)
        assertTrue(PlayerControlButton.Url.storageKey in keys)
        // 点播不该出现「线路(平台)」按钮，那是直播页的能力。
        assertFalse(PlayerControlButton.Lines.storageKey in keys)
    }

    @Test
    fun `live tv drops speed episodes and tracks but keeps lines and favorite`() {
        val keys = PlayerControlLayout.visibleKeys(PlayerSurface.LiveTv)
        assertTrue(PlayerControlButton.Cast.storageKey in keys)
        assertTrue(PlayerControlButton.Lines.storageKey in keys)
        assertTrue(PlayerControlButton.Favorite.storageKey in keys)
        assertFalse(PlayerControlButton.Speed.storageKey in keys)
        assertFalse(PlayerControlButton.Episodes.storageKey in keys)
        assertFalse(PlayerControlButton.AudioTracks.storageKey in keys)
        assertFalse(PlayerControlButton.SubtitleTracks.storageKey in keys)
        assertFalse(PlayerControlButton.Quality.storageKey in keys)
        assertFalse(PlayerControlButton.Resize.storageKey in keys)
        assertFalse(PlayerControlButton.Info.storageKey in keys)
        assertTrue(PlayerControlButton.Url.storageKey in keys)
    }

    @Test
    fun `platform live keeps cast and lines but not episodes`() {
        val keys = PlayerControlLayout.visibleKeys(PlayerSurface.PlatformLive)
        assertTrue(PlayerControlButton.Cast.storageKey in keys)
        assertTrue(PlayerControlButton.Favorite.storageKey in keys)
        assertTrue(PlayerControlButton.Lines.storageKey in keys)
        assertFalse(PlayerControlButton.Episodes.storageKey in keys)
        assertFalse(PlayerControlButton.Resize.storageKey in keys)
        assertFalse(PlayerControlButton.Info.storageKey in keys)
        assertTrue(PlayerControlButton.Url.storageKey in keys)
    }

    @Test
    fun `default hidden buttons can be enabled and disabled per surface`() {
        var map = emptyMap<String, Set<String>>()
        assertFalse(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.AudioTracks))

        map = PlayerControlLayout.setVisible(map, PlayerSurface.Vod, PlayerControlButton.AudioTracks, true)
        assertTrue(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.AudioTracks))
        assertTrue(PlayerControlButton.AudioTracks.storageKey in PlayerControlLayout.visibleKeys(PlayerSurface.Vod, hiddenForSurface = map[PlayerSurface.Vod.storageKey].orEmpty()))
        // 其它默认隐藏按钮不受影响。
        assertFalse(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.Info))

        map = PlayerControlLayout.setVisible(map, PlayerSurface.Vod, PlayerControlButton.AudioTracks, false)
        assertFalse(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.AudioTracks))
        assertFalse(map.containsKey(PlayerSurface.Vod.storageKey))
    }

    @Test
    fun `per surface hiding does not leak into other surfaces`() {
        var map = emptyMap<String, Set<String>>()
        map = PlayerControlLayout.setVisible(map, PlayerSurface.Vod, PlayerControlButton.Speed, false)
        assertFalse(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.Speed))
        // 电视直播从不显示倍速；点播的隐藏不应污染其它场景的清单。
        assertEquals(
            PlayerControlLayout.visibleKeys(PlayerSurface.LiveTv),
            PlayerControlLayout.visibleKeys(PlayerSurface.LiveTv, hiddenForSurface = map[PlayerSurface.LiveTv.storageKey].orEmpty()),
        )
        // 同一按钮在平台直播里若存在也不受影响（这里用 Cast 验证跨场景独立）。
        map = PlayerControlLayout.setVisible(map, PlayerSurface.Vod, PlayerControlButton.Cast, false)
        assertTrue(PlayerControlLayout.isVisible(map, PlayerSurface.PlatformLive, PlayerControlButton.Cast))
        assertFalse(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.Cast))
    }

    @Test
    fun `legacy global hidden still applies on top of per surface settings`() {
        val keys = PlayerControlLayout.visibleKeys(
            PlayerSurface.Vod,
            hiddenGlobal = setOf(PlayerControlButton.Episodes.storageKey),
        )
        assertFalse(PlayerControlButton.Episodes.storageKey in keys)
        assertTrue(PlayerControlButton.Url.storageKey in keys)
    }

    @Test
    fun `url button can still be hidden per surface`() {
        val map = PlayerControlLayout.setVisible(emptyMap(), PlayerSurface.Vod, PlayerControlButton.Url, false)
        assertFalse(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.Url))
        assertTrue(PlayerControlLayout.isVisible(emptyMap(), PlayerSurface.Vod, PlayerControlButton.Url))
    }

    @Test
    fun `setVisible true removes tombstone and empty entry disappears`() {
        var map = PlayerControlLayout.setVisible(
            emptyMap(), PlayerSurface.Vod, PlayerControlButton.Speed, false,
        )
        assertTrue(map.containsKey(PlayerSurface.Vod.storageKey))
        map = PlayerControlLayout.setVisible(map, PlayerSurface.Vod, PlayerControlButton.Speed, true)
        assertFalse(map.containsKey(PlayerSurface.Vod.storageKey))
        assertTrue(PlayerControlLayout.isVisible(map, PlayerSurface.Vod, PlayerControlButton.Speed))
    }
}
