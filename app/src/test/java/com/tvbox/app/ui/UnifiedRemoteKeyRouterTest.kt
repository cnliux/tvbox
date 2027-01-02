package com.tvbox.app.ui

import android.view.KeyEvent as AndroidKeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.tvbox.app.domain.RemoteKeyAction
import org.junit.Test

/**
 * 点播遥控方向键的预路由策略回归。
 *
 * 历史回归：handle() 先 chrome.bump() 再判断 chrome.visible，隐藏的控制栏被置为可见后
 * ←/→ 被交给焦点系统，变成在按钮栏里选按钮而不是快进/快退。
 */
class UnifiedRemoteKeyRouterTest {

    private val seek = UnifiedRemoteKeyRouter.PlayerMode.Seek
    private val room = UnifiedRemoteKeyRouter.PlayerMode.Room
    private val channel = UnifiedRemoteKeyRouter.PlayerMode.Channel

    @Test
    fun `hidden seek left right stay hidden for seek`() {
        listOf(AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT).forEach { key ->
            assertEquals(
                "隐藏控件时方向键 $key 应走快退/快进而不是交给焦点",
                RemoteSeekArrowAction.SeekKeepHidden,
                remoteSeekArrowAction(seek, chromeVisible = false, keyCode = key),
            )
        }
    }

    @Test
    fun `hidden seek up down wake controls without focus handoff`() {
        listOf(AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN).forEach { key ->
            assertEquals(
                RemoteSeekArrowAction.WakeAndConsume,
                remoteSeekArrowAction(seek, chromeVisible = false, keyCode = key),
            )
        }
    }

    @Test
    fun `visible seek arrows hand off to focus`() {
        listOf(
            AndroidKeyEvent.KEYCODE_DPAD_LEFT,
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
            AndroidKeyEvent.KEYCODE_DPAD_UP,
            AndroidKeyEvent.KEYCODE_DPAD_DOWN,
        ).forEach { key ->
            assertEquals(
                RemoteSeekArrowAction.HandOffToFocus,
                remoteSeekArrowAction(seek, chromeVisible = true, keyCode = key),
            )
        }
    }

    @Test
    fun `non seek modes and non arrow keys do not use seek arrow policy`() {
        listOf(room, channel).forEach { mode ->
            listOf(
                AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                AndroidKeyEvent.KEYCODE_DPAD_UP,
                AndroidKeyEvent.KEYCODE_DPAD_DOWN,
            ).forEach { key ->
                assertEquals(
                    RemoteSeekArrowAction.None,
                    remoteSeekArrowAction(mode, chromeVisible = false, keyCode = key),
                )
                assertEquals(
                    RemoteSeekArrowAction.None,
                    remoteSeekArrowAction(mode, chromeVisible = true, keyCode = key),
                )
            }
        }
        assertEquals(
            RemoteSeekArrowAction.None,
            remoteSeekArrowAction(seek, chromeVisible = false, keyCode = AndroidKeyEvent.KEYCODE_DPAD_CENTER),
        )
        assertTrue(isRemoteArrowKey(AndroidKeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse(isRemoteArrowKey(AndroidKeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test
    fun `hidden seek keeps chrome hidden for playback shortcuts`() {
        listOf(
            AndroidKeyEvent.KEYCODE_DPAD_LEFT,
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
            AndroidKeyEvent.KEYCODE_MEDIA_REWIND,
            AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS,
            AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
        ).forEach { key ->
            assertTrue(
                "隐藏控制栏时 $key 不应触发 post-bump 弹出控制栏",
                remoteChromeStaysHiddenWhileDispatching(seek, chromeVisible = false, keyCode = key),
            )
        }
        // 确认键保持隐藏由 dispatchSeek 在抬起时自行 bump，避免按下就唤回后误触按钮。
        assertTrue(remoteChromeStaysHiddenWhileDispatching(seek, chromeVisible = false, keyCode = AndroidKeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test
    fun `visible seek and other modes keep their existing wake policy`() {
        assertFalse(remoteChromeStaysHiddenWhileDispatching(seek, chromeVisible = true, keyCode = AndroidKeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(remoteChromeStaysHiddenWhileDispatching(channel, chromeVisible = false, keyCode = AndroidKeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse(remoteChromeStaysHiddenWhileDispatching(channel, chromeVisible = false, keyCode = AndroidKeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(remoteChromeStaysHiddenWhileDispatching(room, chromeVisible = false, keyCode = AndroidKeyEvent.KEYCODE_DPAD_LEFT))
    }

    @Test
    fun `platform live actions work regardless of chrome visibility`() {
        // 控制栏可见与否不应影响平台直播的遥控语义。
        val cases = mapOf(
            RemoteKeyAction.DirectionLeft to RemoteRoomKeyOutcome.PreviousCandidate,
            RemoteKeyAction.DirectionRight to RemoteRoomKeyOutcome.NextCandidate,
            RemoteKeyAction.DirectionUp to RemoteRoomKeyOutcome.PreviousRoom,
            RemoteKeyAction.DirectionDown to RemoteRoomKeyOutcome.NextRoom,
            RemoteKeyAction.Confirm to RemoteRoomKeyOutcome.OpenRoomList,
            RemoteKeyAction.PlayPause to RemoteRoomKeyOutcome.TogglePlayback,
            RemoteKeyAction.Menu to RemoteRoomKeyOutcome.Reconnect,
            RemoteKeyAction.Info to RemoteRoomKeyOutcome.OpenInfo,
            RemoteKeyAction.Settings to RemoteRoomKeyOutcome.OpenSettings,
            RemoteKeyAction.Stop to RemoteRoomKeyOutcome.Exit,
            RemoteKeyAction.Exit to RemoteRoomKeyOutcome.Exit,
        )
        cases.forEach { (action, expected) ->
            assertEquals(
                "平台直播 $action 应映射到 $expected",
                expected,
                remoteRoomKeyOutcome(
                    action = action,
                    overlayVisible = false,
                    candidateKeyAllowed = true,
                    blockingCardVisible = false,
                ),
            )
        }
    }

    @Test
    fun `platform live overlays keep focus navigation and candidate switching`() {
        // 功能面板打开：左右也交给焦点链。
        assertEquals(
            RemoteRoomKeyOutcome.Ignore,
            remoteRoomKeyOutcome(
                action = RemoteKeyAction.DirectionLeft,
                overlayVisible = true,
                candidateKeyAllowed = false,
                blockingCardVisible = false,
            ),
        )
        // 节目列表/线路浮层打开：左右仍切线路，上下/确认交给浮层。
        assertEquals(
            RemoteRoomKeyOutcome.PreviousCandidate,
            remoteRoomKeyOutcome(
                action = RemoteKeyAction.DirectionLeft,
                overlayVisible = true,
                candidateKeyAllowed = true,
                blockingCardVisible = false,
            ),
        )
        listOf(RemoteKeyAction.DirectionUp, RemoteKeyAction.Confirm, RemoteKeyAction.Settings).forEach { action ->
            assertEquals(
                RemoteRoomKeyOutcome.Ignore,
                remoteRoomKeyOutcome(
                    action = action,
                    overlayVisible = true,
                    candidateKeyAllowed = true,
                    blockingCardVisible = false,
                ),
            )
        }
        // 失败重试卡在场时确认键让给重试按钮。
        assertEquals(
            RemoteRoomKeyOutcome.Ignore,
            remoteRoomKeyOutcome(
                action = RemoteKeyAction.Confirm,
                overlayVisible = false,
                candidateKeyAllowed = true,
                blockingCardVisible = true,
            ),
        )
    }

    @Test
    fun `remote back consumes down and invokes handler once on up`() {
        var calls = 0
        assertTrue(handleRemoteBackKey(onBack = { calls++ }, isKeyUp = false))
        assertEquals(0, calls)
        assertTrue(handleRemoteBackKey(onBack = { calls++ }, isKeyUp = true))
        assertEquals(1, calls)
    }

    @Test
    fun `remote back without handler falls through to back handler`() {
        assertFalse(handleRemoteBackKey(onBack = null, isKeyUp = false))
        assertFalse(handleRemoteBackKey(onBack = null, isKeyUp = true))
    }
}
