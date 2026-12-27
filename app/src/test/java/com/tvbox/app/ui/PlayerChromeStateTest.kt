package com.tvbox.app.ui

import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁定四页控件状态归并后的显隐与返回层级，防止把点播/直播的旧分叉带回来。
 */
class PlayerChromeStateTest {

    // ── 问题 8：面板触发控件回焦（panelTriggerFocus）状态机 ──

    @Test
    fun openPanelWithTriggerStoresItForCloseTimeRestore() {
        val state = PlayerChromeState()
        val trigger = FocusRequester()
        state.openPanel(PlayerPanel.Episodes, trigger)
        assertEquals(PlayerPanel.Episodes, state.panel)
        assertSame(trigger, state.panelTriggerFocus)
    }

    @Test
    fun openPanelWithoutTriggerLeavesItNull() {
        val state = PlayerChromeState()
        state.openPanel(PlayerPanel.Info)
        assertNull(state.panelTriggerFocus)

        // 按键入口（LiveRemoteKeyRouter 等）不带触发件；关闭时回焦回落播放键/根节点。
        state.openPanel(PlayerPanel.Settings, null)
        assertNull(state.panelTriggerFocus)
    }

    @Test
    fun keyInitiatedOpenClearsStaleTriggerFromEarlierButtonOpen() {
        val state = PlayerChromeState()
        state.openPanel(PlayerPanel.Episodes, FocusRequester())
        state.openPanel(PlayerPanel.Audio) // 按键再开一个面板：旧触发件必须失效
        assertNull(state.panelTriggerFocus)
    }

    @Test
    fun closePanelKeepsTriggerPendingForDeclarativeRestore() {
        // 契约：closePanel() 只复位面板；触发件由组合层 LaunchedEffect 声明式消费，
        // 状态层不能提前清掉，否则关闭当帧读不到回焦目标。
        val state = PlayerChromeState()
        val trigger = FocusRequester()
        state.openPanel(PlayerPanel.Subtitle, trigger)
        state.closePanel()
        assertEquals(PlayerPanel.None, state.panel)
        assertSame(trigger, state.panelTriggerFocus)
    }

    @Test
    fun restoreFocusIsNoOpInTouchModeAndDoesNotConsumeTrigger() {
        val state = PlayerChromeState(touchMode = true)
        val trigger = FocusRequester()
        state.openPanel(PlayerPanel.Info, trigger)
        state.restoreFocus() // 手机端没有 D-pad：不抢焦、不清触发件
        assertSame(trigger, state.panelTriggerFocus)
    }

    @Test
    fun autoHideRestoresRootFocusInTvModeWithoutThrowing() {
        val state = PlayerChromeState(initialVisible = true)
        state.hide()
        assertFalse(state.visible)
        // 自动隐藏统一回根节点（JVM 无组合时 requestFocus 返回 false，runCatching 兜底不抛）。
        state.hide()
        assertFalse(state.visible)
    }

    @Test
    fun autoHideOnlyWhilePlayingWithoutOverlays() {
        assertTrue(
            playerChromeShouldAutoHide(
                visible = true,
                panel = PlayerPanel.None,
                locked = false,
                scrubbing = false,
                playing = true,
                holdVisible = false,
            ),
        )
    }

    @Test
    fun pausedControlsNeverAutoHide() {
        assertFalse(
            playerChromeShouldAutoHide(
                visible = true,
                panel = PlayerPanel.None,
                locked = false,
                scrubbing = false,
                playing = false,
                holdVisible = false,
            ),
        )
    }

    @Test
    fun panelLockScrubAndPageOverlayAllHoldControls() {
        assertFalse(
            playerChromeShouldAutoHide(
                visible = true,
                panel = PlayerPanel.Episodes,
                locked = false,
                scrubbing = false,
                playing = true,
                holdVisible = false,
            ),
        )
        assertFalse(
            playerChromeShouldAutoHide(
                visible = true,
                panel = PlayerPanel.None,
                locked = true,
                scrubbing = false,
                playing = true,
                holdVisible = false,
            ),
        )
        assertFalse(
            playerChromeShouldAutoHide(
                visible = true,
                panel = PlayerPanel.None,
                locked = false,
                scrubbing = true,
                playing = true,
                holdVisible = false,
            ),
        )
        assertFalse(
            playerChromeShouldAutoHide(
                visible = true,
                panel = PlayerPanel.None,
                locked = false,
                scrubbing = false,
                playing = true,
                holdVisible = true,
            ),
        )
    }

    @Test
    fun hiddenControlsStayHidden() {
        assertFalse(
            playerChromeShouldAutoHide(
                visible = false,
                panel = PlayerPanel.None,
                locked = false,
                scrubbing = false,
                playing = true,
                holdVisible = false,
            ),
        )
    }

    @Test
    fun backDismissesOneLayerAtATime() {
        assertEquals(
            PlayerChromeBackAction.DismissExtra,
            playerChromeBackAction(
                locked = false, panel = PlayerPanel.None, extraLayerOpen = true,
                visible = true, dismissControls = true,
            ),
        )
        assertEquals(
            PlayerChromeBackAction.LockedHint,
            playerChromeBackAction(
                locked = true, panel = PlayerPanel.None, extraLayerOpen = false,
                visible = true, dismissControls = true,
            ),
        )
        assertEquals(
            PlayerChromeBackAction.ClosePanel,
            playerChromeBackAction(
                locked = false, panel = PlayerPanel.Sources, extraLayerOpen = false,
                visible = true, dismissControls = true,
            ),
        )
        assertEquals(
            PlayerChromeBackAction.HideControls,
            playerChromeBackAction(
                locked = false, panel = PlayerPanel.None, extraLayerOpen = false,
                visible = true, dismissControls = true,
            ),
        )
        assertEquals(
            PlayerChromeBackAction.Exit,
            playerChromeBackAction(
                locked = false, panel = PlayerPanel.None, extraLayerOpen = false,
                visible = false, dismissControls = true,
            ),
        )
    }

    @Test
    fun livePagesDoNotAddAControlsHideLayerOnBack() {
        assertEquals(
            PlayerChromeBackAction.Exit,
            playerChromeBackAction(
                locked = false, panel = PlayerPanel.None, extraLayerOpen = false,
                visible = true, dismissControls = false,
            ),
        )
    }

    @Test
    fun portraitLiveKeepsFullscreenFavoriteAndLock() {
        val live = PlayerChromeCapabilities(
            seek = false,
            resize = true,
            favorite = true,
            orientation = true,
            lock = true,
            mute = true,
            settings = true,
            channel = true,
            info = true,
            url = true,
        )
        val portrait = live.forOrientation(portrait = true, surface = com.tvbox.app.domain.PlayerSurface.LiveTv)
        assertTrue(portrait.orientation)
        assertTrue(portrait.portraitMinimal)
        assertTrue(portrait.favorite)
        assertTrue(portrait.lock)
        assertFalse(portrait.seek)
        assertTrue(portrait.resize)
        assertTrue(portrait.mute)
        assertTrue(portrait.settings)
        assertTrue(portrait.channel)
        assertTrue(portrait.info)
        assertTrue(portrait.url)
    }

    /** 点播竖屏保留基础传输控件与全部功能入口，底部功能行可横向滚动。 */
    @Test
    fun portraitVodKeepsBasicControls() {
        val vod = PlayerChromeCapabilities(
            seek = true,
            episodes = true,
            sources = true,
            speed = true,
            orientation = true,
            cast = true,
        )
        val portrait = vod.forOrientation(portrait = true, surface = com.tvbox.app.domain.PlayerSurface.Vod)
        assertTrue(portrait.portraitMinimal)
        assertTrue(portrait.seek)
        assertTrue(portrait.cast)
        assertTrue(portrait.episodes)
        assertTrue(portrait.sources)
        assertTrue(portrait.speed)
    }

    @Test
    fun qualityCapabilityFollowsHiddenAndSurfaceRules() {
        val caps = PlayerChromeCapabilities(qualities = true, orientation = true)
        assertTrue(caps.forHiddenControls(emptySet()).qualities)
        assertFalse(caps.forHiddenControls(setOf("quality")).qualities)
        assertTrue(caps.forSurface(com.tvbox.app.domain.PlayerSurface.Vod).qualities)
        assertFalse(caps.forSurface(com.tvbox.app.domain.PlayerSurface.LiveTv).qualities)
        assertTrue(caps.forOrientation(portrait = true, surface = com.tvbox.app.domain.PlayerSurface.Vod).qualities)
        assertTrue(caps.forOrientation(portrait = false).qualities)
    }

    @Test
    fun landscapeAndPagesWithoutFullscreenKeepCapabilities() {
        val live = PlayerChromeCapabilities(seek = false, orientation = true, channel = true)
        assertEquals(live, live.forOrientation(portrait = false))

        // 竖版但本页没有全屏入口（如手机点播）不裁剪，避免只剩返回按钮。
        val vod = PlayerChromeCapabilities(seek = true, episodes = true, speed = true)
        val portrait = vod.forOrientation(portrait = true)
        assertFalse(portrait.portraitMinimal)
        assertTrue(portrait.seek)
        assertTrue(portrait.episodes)
        assertTrue(portrait.speed)
    }

    // ── 触摸端功能行：字幕 / 跳过改为点击循环 ──

    @Test
    fun subtitleCycleGoesOffThroughTracksAndWrapsBackToOff() {
        val tracks = listOf(
            PlayerChromeTrack(id = "0:0", label = "中文"),
            PlayerChromeTrack(id = "0:1", label = "English"),
        )
        // 关 → 轨1 → 轨2 → 关
        assertEquals("0:0", nextSubtitleTrackId(tracks, activeIndex = -1))
        assertEquals("0:1", nextSubtitleTrackId(tracks, activeIndex = 0))
        assertEquals("", nextSubtitleTrackId(tracks, activeIndex = 1))
    }

    @Test
    fun subtitleCycleWithNoTracksStaysOff() {
        assertEquals("", nextSubtitleTrackId(emptyList(), activeIndex = -1))
    }

    @Test
    fun introSkipCycleWalksFixedStepsAndWraps() {
        assertEquals(10, nextIntroSkipSeconds(0))
        assertEquals(20, nextIntroSkipSeconds(10))
        assertEquals(30, nextIntroSkipSeconds(20))
        assertEquals(60, nextIntroSkipSeconds(30))
        // 末档回到关闭；非档位值（旧数据）从第一档重新开始。
        assertEquals(0, nextIntroSkipSeconds(60))
        assertEquals(10, nextIntroSkipSeconds(45))
    }
}
