package com.tvbox.app.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.tvbox.app.domain.LiveRemoteDirectionMapping
import com.tvbox.app.domain.RemoteKeyAction
import com.tvbox.app.domain.RemoteKeyBindings
import com.tvbox.app.domain.learnKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁定直播遥控状态机的四条关键语义：
 * 确认键两段式、面板状态隔离、数字输入拦截、BACK 逐级弹栈。
 */
class LiveRemoteKeyRouterTest {

    private val router = LiveRemoteKeyRouter()

    @Test
    fun confirmKeyDoesNothingUntilKeyUp() {
        val start = LiveRemoteState()

        val down = router.handle(AndroidKeyEvent.KEYCODE_DPAD_CENTER, KeyEventType.KeyDown, start)
        assertEquals(start, down?.state)
        assertTrue(down?.effects.isNullOrEmpty())

        val up = router.handle(AndroidKeyEvent.KEYCODE_DPAD_CENTER, KeyEventType.KeyUp, start)
        assertEquals(UIState.CHANNEL_LIST, up?.state?.uiState)
        assertEquals(listOf(LiveRemoteEffect.OpenChannelList), up?.effects)
    }

    @Test
    fun panelStatePassesEverythingExceptBackToChildren() {
        val panel = LiveRemoteState(uiState = UIState.CHANNEL_LIST)

        assertNull(router.handle(AndroidKeyEvent.KEYCODE_DPAD_UP, KeyEventType.KeyDown, panel))
        assertNull(router.handle(AndroidKeyEvent.KEYCODE_DPAD_CENTER, KeyEventType.KeyUp, panel))
        assertNull(router.handle(AndroidKeyEvent.KEYCODE_DPAD_LEFT, KeyEventType.KeyUp, panel))

        val backDown = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyDown, panel)
        assertEquals(panel, backDown?.state)

        val backUp = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, panel)
        assertEquals(UIState.FULLSCREEN, backUp?.state?.uiState)
        assertEquals(listOf(LiveRemoteEffect.ClosePanel), backUp?.effects)
    }

    @Test
    fun numberEntryBlocksChannelSwitching() {
        val digit = router.handle(AndroidKeyEvent.KEYCODE_1, KeyEventType.KeyDown, LiveRemoteState())
        assertEquals("1", digit?.state?.numberInput)
        assertEquals(listOf(LiveRemoteEffect.NumberChanged("1")), digit?.effects)

        val blocked = router.handle(AndroidKeyEvent.KEYCODE_DPAD_DOWN, KeyEventType.KeyDown, digit!!.state)
        assertEquals(digit.state, blocked?.state)
        assertTrue(blocked?.effects.isNullOrEmpty())

        val commit = router.handle(AndroidKeyEvent.KEYCODE_ENTER, KeyEventType.KeyUp, digit.state)
        assertEquals(listOf(LiveRemoteEffect.CommitNumber), commit?.effects)
    }

    @Test
    fun backUnwindsOneLayerAtATime() {
        val typing = LiveRemoteState(numberInput = "12", numberInputNonce = 2)
        val cleared = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, typing)
        assertEquals("", cleared?.state?.numberInput)
        assertEquals(listOf(LiveRemoteEffect.NumberChanged("")), cleared?.effects)

        val controller = LiveRemoteState(uiState = UIState.CONTROLLER)
        val closed = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, controller)
        assertEquals(UIState.FULLSCREEN, closed?.state?.uiState)

        val exit = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, LiveRemoteState())
        assertEquals(listOf(LiveRemoteEffect.ExitLive), exit?.effects)
    }

    // PB-4：频道浮层两级结构——L2 的 BACK 先退回 L1，L1 才整体关闭。
    @Test
    fun backFromChannelPanelL2ReturnsToGroupListFirst() {
        val l2 = LiveRemoteState(uiState = UIState.CHANNEL_LIST, channelPanelAtL2 = true)

        // DOWN 只消费不执行（与其余 BACK 弹栈语义一致）。
        val down = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyDown, l2)
        assertEquals(l2, down?.state)
        assertTrue(down?.effects.isNullOrEmpty())

        val up = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, l2)
        assertEquals(listOf(LiveRemoteEffect.BackToGroupList), up?.effects)
        assertEquals(false, up?.state?.channelPanelAtL2)
        // 退回 L1 后浮层仍在 CHANNEL_LIST 态，不是整体关闭。
        assertEquals(UIState.CHANNEL_LIST, up?.state?.uiState)

        // 回到 L1 后再按 BACK 才收起整个面板。
        val l1 = up?.state ?: LiveRemoteState(uiState = UIState.CHANNEL_LIST)
        val close = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, l1)
        assertEquals(listOf(LiveRemoteEffect.ClosePanel), close?.effects)
        assertEquals(UIState.FULLSCREEN, close?.state?.uiState)
    }

    // PB-4：L1 态（channelPanelAtL2=false）的 BACK 行为保持不变，仍一步关闭。
    @Test
    fun backFromChannelPanelL1StillClosesPanel() {
        val l1 = LiveRemoteState(uiState = UIState.CHANNEL_LIST, channelPanelAtL2 = false)
        val up = router.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, l1)
        assertEquals(listOf(LiveRemoteEffect.ClosePanel), up?.effects)
    }

    @Test
    fun sourceSwitchCarriesContinuityHintForHuyaDouyu() {
        val huya = LiveRemoteKeyRouter(isContinuitySource = { true })
            .handle(AndroidKeyEvent.KEYCODE_DPAD_RIGHT, KeyEventType.KeyDown, LiveRemoteState())
        assertTrue(
            huya?.effects?.contains(LiveRemoteEffect.SourceSwitched(true)) == true,
        )
        assertTrue(huya?.effects?.contains(LiveRemoteEffect.NextSource) == true)

        val other = LiveRemoteKeyRouter(isContinuitySource = { false })
            .handle(AndroidKeyEvent.KEYCODE_DPAD_LEFT, KeyEventType.KeyDown, LiveRemoteState())
        assertTrue(
            other?.effects?.contains(LiveRemoteEffect.SourceSwitched(false)) == true,
        )
    }

    @Test
    fun repeatedKeyIsSwallowedWithoutEffect() {
        val result = router.handle(
            AndroidKeyEvent.KEYCODE_DPAD_DOWN,
            KeyEventType.KeyDown,
            LiveRemoteState(),
            repeatCount = 3,
        )
        assertTrue(result?.effects.isNullOrEmpty())
    }

    @Test
    fun backCanBeDelegatedWhenNoOverlayIsOpen() {
        val delegating = LiveRemoteKeyRouter(exitLiveOnBackInFullscreen = false)
        // 全屏无遮挡且交由外部 BackHandler 退出时，DOWN 也必须放行——
        // 否则 onPreviewKeyEvent 在 DOWN 消费掉 BACK，OnBackPressedDispatcher 收不到该键，
        // 直播页按返回无法退出到上一页。
        assertNull(
            delegating.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyDown, LiveRemoteState()),
        )
        assertNull(
            delegating.handle(AndroidKeyEvent.KEYCODE_BACK, KeyEventType.KeyUp, LiveRemoteState()),
        )
    }

    @Test
    fun failureCardKeepsConfirmForFocusedButton() {
        val withFailureCard = LiveRemoteKeyRouter(hasBlockingFailureCard = { true })
        assertNull(
            withFailureCard.handle(
                AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                KeyEventType.KeyUp,
                LiveRemoteState(),
            ),
        )
    }

    @Test
    fun numberEntryArrowMovesCandidateHighlightWithoutSwitchingChannel() {
        val typing = LiveRemoteState(numberInput = "1")
        val result = router.handle(AndroidKeyEvent.KEYCODE_DPAD_DOWN, KeyEventType.KeyUp, typing)
        assertEquals(listOf(LiveRemoteEffect.NumberMove(1)), result?.effects)
    }

    @Test
    fun menuKeyOpensChannelListOnlyOnKeyUp() {
        val start = LiveRemoteState()
        val down = router.handle(AndroidKeyEvent.KEYCODE_MENU, KeyEventType.KeyDown, start)
        assertTrue(down?.effects.isNullOrEmpty())
        assertEquals(start, down?.state)

        val up = router.handle(AndroidKeyEvent.KEYCODE_MENU, KeyEventType.KeyUp, start)
        assertEquals(UIState.CHANNEL_LIST, up?.state?.uiState)
        assertEquals(listOf(LiveRemoteEffect.OpenChannelList), up?.effects)
    }

    @Test
    fun deleteRemovesLastDigitAndBumpsNonce() {
        val typing = LiveRemoteState(numberInput = "123", numberInputNonce = 3)
        val result = router.handle(AndroidKeyEvent.KEYCODE_DEL, KeyEventType.KeyDown, typing)
        assertEquals("12", result?.state?.numberInput)
        assertEquals(4, result?.state?.numberInputNonce)
        assertEquals(listOf(LiveRemoteEffect.NumberChanged("12")), result?.effects)
    }

    @Test
    fun numberInputTruncatesToLastFourDigits() {
        var state = LiveRemoteState()
        repeat(6) { index ->
            state = router.handle(
                AndroidKeyEvent.KEYCODE_0 + index + 1,
                KeyEventType.KeyDown,
                state,
            )!!.state
        }
        assertEquals("3456", state.numberInput)
    }

    @Test
    fun repeatedKeyIsConsumedWithoutChangingState() {
        val start = LiveRemoteState(numberInput = "12")
        val result = router.handle(
            AndroidKeyEvent.KEYCODE_DPAD_DOWN,
            KeyEventType.KeyDown,
            start,
            repeatCount = 5,
        )
        // 非 null 表示事件被消费（不能穿透到背景换台），但状态与 effect 都不变。
        assertEquals(start, result?.state)
        assertTrue(result?.effects.isNullOrEmpty())
    }

    @Test
    fun enterKeySharesConfirmBranchWithDpadCenter() {
        val result = router.handle(AndroidKeyEvent.KEYCODE_ENTER, KeyEventType.KeyUp, LiveRemoteState())
        assertEquals(UIState.CHANNEL_LIST, result?.state?.uiState)
        assertEquals(listOf(LiveRemoteEffect.OpenChannelList), result?.effects)
    }

    @Test
    fun mediaRewindAndFastForwardEmitSeekByEffects() {
        val back = router.handle(AndroidKeyEvent.KEYCODE_MEDIA_REWIND, KeyEventType.KeyUp, LiveRemoteState())
        assertEquals(listOf(LiveRemoteEffect.SeekBy(-FAST_SEEK_STEP_MS)), back?.effects)
        val forward = router.handle(AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEventType.KeyUp, LiveRemoteState())
        assertEquals(listOf(LiveRemoteEffect.SeekBy(FAST_SEEK_STEP_MS)), forward?.effects)
        // KeyDown 只消费不执行，避免长按连发重复 seek。
        val down = router.handle(AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEventType.KeyDown, LiveRemoteState())
        assertTrue(down?.effects.isNullOrEmpty())
    }

    @Test
    fun defaultDirectionMappingUsesUpDownChannel() {
        assertEquals(LiveRemoteDirectionMapping.UP_DOWN_CHANNEL, LiveRemoteDirectionMapping.Default)
        assertEquals(
            listOf(LiveRemoteEffect.PreviousChannel),
            router.handle(AndroidKeyEvent.KEYCODE_DPAD_UP, KeyEventType.KeyDown, LiveRemoteState())?.effects,
        )
        assertEquals(
            listOf(LiveRemoteEffect.PreviousSource, LiveRemoteEffect.SourceSwitched(false)),
            router.handle(AndroidKeyEvent.KEYCODE_DPAD_LEFT, KeyEventType.KeyDown, LiveRemoteState())?.effects,
        )
    }

    @Test
    fun hardwareLearnedKeyOverridesLiveDirectionAndAction() {
        val bindings = RemoteKeyBindings.Default.learnKey(
            action = RemoteKeyAction.PlayPause,
            deviceId = "remote-a",
            keyCode = AndroidKeyEvent.KEYCODE_DPAD_UP,
            scanCode = 0x0A5,
        )
        val learned = LiveRemoteKeyRouter(bindings = bindings)
        val byScan = learned.handle(
            AndroidKeyEvent.KEYCODE_DPAD_UP,
            KeyEventType.KeyUp,
            LiveRemoteState(),
            deviceId = "remote-a",
            scanCode = 0x0A5,
        )
        assertEquals(listOf(LiveRemoteEffect.TogglePlayback), byScan?.effects)
        val byDevice = learned.handle(
            AndroidKeyEvent.KEYCODE_DPAD_UP,
            KeyEventType.KeyUp,
            LiveRemoteState(),
            deviceId = "remote-a",
            scanCode = 0,
        )
        assertEquals(listOf(LiveRemoteEffect.TogglePlayback), byDevice?.effects)
        val otherDevice = learned.handle(
            AndroidKeyEvent.KEYCODE_DPAD_UP,
            KeyEventType.KeyDown,
            LiveRemoteState(),
            deviceId = "remote-b",
            scanCode = 0,
        )
        assertEquals(listOf(LiveRemoteEffect.PreviousChannel), otherDevice?.effects)
    }

    @Test
    fun customDirectionBindingFollowsLiveDirectionMapping() {
        val bindings = RemoteKeyBindings.Default.copy(
            custom = mapOf(RemoteKeyAction.DirectionLeft.id to setOf(AndroidKeyEvent.KEYCODE_A)),
        )
        val custom = LiveRemoteKeyRouter(bindings = bindings)
        assertEquals(
            listOf(LiveRemoteEffect.PreviousSource, LiveRemoteEffect.SourceSwitched(false)),
            custom.handle(AndroidKeyEvent.KEYCODE_A, KeyEventType.KeyDown, LiveRemoteState())?.effects,
        )
        assertNull(custom.handle(AndroidKeyEvent.KEYCODE_DPAD_LEFT, KeyEventType.KeyDown, LiveRemoteState()))
    }

    @Test
    fun legacyDirectionMappingKeepsLeftRightChannelSwitching() {
        val legacy = LiveRemoteKeyRouter(
            directionMapping = LiveRemoteDirectionMapping.LEFT_RIGHT_CHANNEL,
        )
        assertEquals(
            listOf(LiveRemoteEffect.PreviousChannel),
            legacy.handle(AndroidKeyEvent.KEYCODE_DPAD_LEFT, KeyEventType.KeyDown, LiveRemoteState())?.effects,
        )
        assertEquals(
            listOf(LiveRemoteEffect.PreviousSource, LiveRemoteEffect.SourceSwitched(false)),
            legacy.handle(AndroidKeyEvent.KEYCODE_DPAD_UP, KeyEventType.KeyDown, LiveRemoteState())?.effects,
        )
    }
}
