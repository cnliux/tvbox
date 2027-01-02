package com.tvbox.app.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import com.tvbox.app.domain.RemoteKeyAction
import com.tvbox.app.domain.RemoteKeyBindings
import com.tvbox.app.domain.resolveHardware
import com.tvbox.app.domain.FastSeekSetting

/**
 * 统一遥控键位路由器（对应「遥控器快捷键统一 + 支持自定义」需求）。
 *
 * 替代旧的 PlayerSeekKeyMap / PlayerChannelKeyMap / PlayerRoomKeyMap 三套 map：
 * - 三个播放页共用 [UnifiedRemoteKeyRouter]，各页只注入自己关心的 [Action] 处理器；
 * - 键码→语义动作的映射由 domain 层 [RemoteKeyBindings] 决定（用户可自定义），
 *   路由器只把「键码」翻译成「动作」，不判断「是点播还是直播」。
 * - 默认绑定 = 旧硬编码行为，用户改绑只**追加**新键、不改默认键，避免常用键丢失。
 *
 * 各页仍保留页面特有语义（电视直播数字选台、平台直播房间候选上下），通过 [onUnhandledKey]
 * 回传给页面自行处理，或由页面在 [PlayerMode.Channel] / [PlayerMode.Room] 特化处理。
 */
internal class UnifiedRemoteKeyRouter(
    val mode: PlayerMode,
    var callbacks: Callbacks,
    /** 用户自定义键位绑定（默认 [RemoteKeyBindings.Default]，从 AppSettings 注入）。 */
    var bindings: RemoteKeyBindings = RemoteKeyBindings.Default,
    /** 点播快进步长（秒）：由页面按 FastSeekSetting 注入。 */
    var seekStepSeconds: Int = FastSeekSetting.DefaultStepSeconds,
    /** 方向键在控制栏可见时交给焦点系统（点播），避免吃掉焦点移动。 */
    val onUnhandledKey: (KeyEvent) -> Boolean = { false },
) : PlayerKeyMap {
    /** 播放模式：点播 / 电视直播 / 平台直播。 */
    sealed interface PlayerMode {
        data object Seek : PlayerMode
        data object Channel : PlayerMode
        data object Room : PlayerMode
    }

    /** 统一语义动作：键码翻译结果，各页只处理自己关心的动作。 */
    sealed interface Action {
        data class SeekBy(val deltaMs: Long) : Action
        data object FinishSeek : Action
        data object TogglePlayback : Action
        data object Play : Action
        data object Pause : Action
        data class ChangeEpisode(val delta: Int) : Action
        data object CycleSpeed : Action
        data object OpenSettings : Action
        data object OpenInfo : Action
        data object OpenMenu : Action

        /** 通用退出：直播页 = 退出播放回到上级列表；点播 = 退出播放页。 */
        data object Exit : Action

        /** 通用停止：点播=暂停并保持控制栏，直播=停止并退出到列表语义。 */
        data object Stop : Action

        // 直播/平台直播专属动作
        data object PreviousChannel : Action
        data object NextChannel : Action
        data object PreviousLine : Action
        data object NextLine : Action
        data object OpenChannelList : Action
        data object Confirm : Action
        data object PreviousRoom : Action
        data object NextRoom : Action
        data object PreviousCandidate : Action
        data object NextCandidate : Action
        data object OpenRoomList : Action
        data object Reconnect : Action
    }

    data class Callbacks(
        // ── 通用动作 ──────────────────────────────────────────────────────
        val onAction: (Action) -> Boolean,
        /** BACK 键不在此消费：交给 PlayerChromeBackHandler 统一处理层级。 */
        val chrome: PlayerChromeState,
        /** 可选：方向键是否交给焦点系统（点播控制栏可见时用）。默认 null 表示路由器自己处理。 */
        val isOverlayVisible: () -> Boolean = { false },
        /**
         * 遥控返回键处理器：由播放页按 PlayerChromeBackHandler 同款层级裁决。
         * 必须挂在根节点 onPreviewKeyEvent 上：Android TV 的 Compose 焦点节点会先消费一次
         * BACK 清焦点，若只依赖 BackHandler，首次返回会表现为「面板没关、焦点丢了」。
         */
        val onBack: (() -> Unit)? = null,
        /** 直播/电视页特有：失败卡在场时 OK 不消费，让焦点按钮自己拿到。 */
        val isBlockingCardVisible: () -> Boolean = { false },
        /** 平台直播特有：左右键是否用于切换线路（节目列表/线路浮层打开时也要生效）。 */
        val isCandidateKeyAllowed: () -> Boolean = { false },
    )

    /** 长按连发状态（点播快进快退用）。 */
    private val remote = PlayerRemoteKeyState()

    /** 首次 DOWN 时间：UP 时据按住时长在「单击分段累加 / 长按加速」两种语义间裁决。 */
    private var firstDownTimeMs: Long = Long.MIN_VALUE

    /** P1-07：OK/PlayPause 跨键防抖。部分盒子把一次按压同时上报 DPAD_CENTER 与
     *  MEDIA_PLAY_PAUSE（不同 keyCode，同一次物理按压）；300ms 内只处理第一个。 */
    private var lastConfirmOrPlayEventTimeMs: Long = Long.MIN_VALUE
    private var lastConfirmOrPlayAction: RemoteKeyAction? = null

    override fun handle(event: KeyEvent, chrome: PlayerChromeState): Boolean {
        val native = event.nativeKeyEvent
        val isKeyDown = event.type == KeyEventType.KeyDown
        val isKeyUp = event.type == KeyEventType.KeyUp
        val keyCode = native.keyCode

        // BACK：在根预览层消费，避免 Compose 焦点节点先把首次 BACK 吃掉清焦点；
        // 真正的层级裁决（浮层 → 面板 → 控件 → 退出）在 KeyUp 执行一次。
        if (keyCode == AndroidKeyEvent.KEYCODE_BACK) {
            return handleRemoteBackKey(callbacks.onBack, isKeyUp)
        }

        // 先按「按键到达前的控件可见性」裁决方向键，再做任何状态写入。
        // 不能先 chrome.bump()：它会把隐藏的控件置为可见，导致点播 ←/→ 被误判为
        // 「控制栏可见 → 交给焦点系统」，从而变成选按钮而不是快进/快退。
        val chromeWasVisible = chrome.visible
        val seekArrowAction = remoteSeekArrowAction(mode, chromeWasVisible, keyCode)
        when (seekArrowAction) {
            RemoteSeekArrowAction.HandOffToFocus -> {
                chrome.bump()
                return false
            }
            RemoteSeekArrowAction.WakeAndConsume -> {
                chrome.bump()
                return true
            }
            RemoteSeekArrowAction.SeekKeepHidden, RemoteSeekArrowAction.None -> Unit
        }
        val keepChromeHidden = remoteChromeStaysHiddenWhileDispatching(mode, chromeWasVisible, keyCode)

        // P1-09：按键学习过的遥控器按 scanCode > deviceId+keyCode > keyCode 裁决；
        // 未学习时 resolveHardware 返回 null，行为与改动前完全一致。
        val preferred = bindings.resolveHardware(native.deviceId.toString(), keyCode, native.scanCode)
        val actions = preferred?.let(::listOf) ?: bindings.actionsFor(keyCode)
        if (actions.isEmpty()) {
            if (chromeWasVisible || !keepChromeHidden) chrome.bump()
            // 未绑定键：交给页面的 onUnhandledKey（数字选台等）。
            return onUnhandledKey(event)
        }

        val containsConfirm = actions.any { it == RemoteKeyAction.Confirm }
        // 按动作优先级执行；返回 true 表示已消费。dispatch 必须看到按键前的 chrome 状态，
        // 尤其点播隐藏控件时按 OK：Confirm 只唤回控制栏，不能误触刚出现的按钮。
        val handled = actions.any { action ->
            dispatch(action, event, chrome, isKeyDown, isKeyUp, native.eventTime, native.repeatCount)
        }
        if (chromeWasVisible) {
            chrome.bump()
        } else if (!keepChromeHidden && !(mode == PlayerMode.Seek && containsConfirm)) {
            chrome.bump()
        }
        return handled
    }

    private fun dispatch(
        action: RemoteKeyAction,
        event: KeyEvent,
        chrome: PlayerChromeState,
        isKeyDown: Boolean,
        isKeyUp: Boolean,
        eventTime: Long,
        repeatCount: Int,
    ): Boolean {
        // P1-07：OK/PlayPause 跨键防抖。仅对「确认/播放暂停」这对逻辑动作生效；
        // 若 300ms 内已处理过其中另一个，则本次抑制，避免一次按压双触发。
        if (isConfirmOrPlayPause(action) && suppressConfirmOrPlay(isKeyDown, action, eventTime)) {
            return true // 已消费但不重复触发
        }
        return when (mode) {
            PlayerMode.Seek -> dispatchSeek(action, isKeyDown, isKeyUp, eventTime, repeatCount, chrome)
            PlayerMode.Channel -> dispatchChannel(action, isKeyUp, chrome)
            PlayerMode.Room -> dispatchRoom(action, isKeyUp)
        }
    }

    /** 该动作是否属于「确认/播放暂停」防抖组。 */
    private fun isConfirmOrPlayPause(action: RemoteKeyAction): Boolean =
        action == RemoteKeyAction.Confirm || action == RemoteKeyAction.PlayPause

    /**
     * 跨键防抖裁决：同一物理按压若被上报成 Confirm 与 PlayPause 两个 keyCode，
     * 只处理先到的那一个；[DEBOUNCE_MS] 内的另一个被抑制。返回 true 表示应抑制。
     */
    private fun suppressConfirmOrPlay(isKeyDown: Boolean, action: RemoteKeyAction, eventTime: Long): Boolean {
        if (!isKeyDown) return false
        val now = eventTime
        val suppressed = lastConfirmOrPlayAction != null &&
            lastConfirmOrPlayAction != action &&
            now - lastConfirmOrPlayEventTimeMs in 0..CONFIRM_PLAY_DEBOUNCE_MS
        // 记录本次（无论是否被抑制，都刷新时间戳，防止连续三次同键互相穿透）。
        lastConfirmOrPlayAction = action
        lastConfirmOrPlayEventTimeMs = now
        return suppressed
    }

    /**
     * 点播 ←/→ 统一处理：自适应「有无长短按」。
     * - 按住 < LONG_PRESS_MS 视为单击：走单击分段累加（连点步长逐档升级），停点由 UI 提交。
     * - 按住 ≥ LONG_PRESS_MS 视为长按：走原有长按加速连发，UP 时提交。
     * 判定在 DOWN 记时、UP 时裁决，同一颗键两种语义自动切换，6 键遥控器与全键遥控器共用。
     */
    private fun handleSeekKey(
        direction: Int,
        isKeyDown: Boolean,
        isKeyUp: Boolean,
        eventTime: Long,
        repeatCount: Int,
        chrome: PlayerChromeState,
    ) {
        when {
            isKeyDown -> {
                if (repeatCount == 0) {
                    firstDownTimeMs = eventTime
                    remote.shouldHandleSeek(eventTime, repeatCount)
                } else {
                    // 系统连发（长按）：走长按加速语义。
                    remote.seekChanged = true
                    callbacks.onAction(Action.SeekBy(direction * remote.currentSeekStepMs(eventTime, seekStepSeconds)))
                }
            }

            isKeyUp -> {
                val held = if (firstDownTimeMs == Long.MIN_VALUE) 0L else (eventTime - firstDownTimeMs).coerceAtLeast(0L)
                if (held < PlayerRemoteKeyState.LONG_PRESS_MS) {
                    // 单击：分段累加。
                    val stepMs = remote.tapSeekStepMs(eventTime, seekStepSeconds)
                    callbacks.onAction(Action.SeekBy(direction * stepMs))
                } else {
                    // 长按结束：提交本轮累计跳转。
                    if (remote.seekChanged) callbacks.onAction(Action.FinishSeek)
                    remote.resetSeek()
                }
                firstDownTimeMs = Long.MIN_VALUE
            }
        }
    }

    private fun dispatchSeek(
        action: RemoteKeyAction,
        isKeyDown: Boolean,
        isKeyUp: Boolean,
        eventTime: Long,
        repeatCount: Int,
        chrome: PlayerChromeState,
    ): Boolean = when (action) {
        RemoteKeyAction.DirectionLeft, RemoteKeyAction.SeekBack -> {
            handleSeekKey(direction = -1, isKeyDown, isKeyUp, eventTime, repeatCount, chrome)
            true
        }

        RemoteKeyAction.DirectionRight, RemoteKeyAction.SeekForward -> {
            handleSeekKey(direction = +1, isKeyDown, isKeyUp, eventTime, repeatCount, chrome)
            true
        }

        RemoteKeyAction.Confirm -> {
            if (chrome.visible) {
                false
            } else {
                if (isKeyUp) chrome.bump()
                true
            }
        }

        RemoteKeyAction.PlayPause -> {
            if (isKeyUp) callbacks.onAction(Action.TogglePlayback)
            true
        }

        RemoteKeyAction.Play -> {
            // P2-12：定向播放键，执行前由页面比对 isPlaying，同态 no-op。
            if (isKeyUp) callbacks.onAction(Action.Play)
            true
        }

        RemoteKeyAction.Pause -> {
            // P2-12：定向暂停键，执行前由页面比对 isPlaying，同态 no-op。
            if (isKeyUp) callbacks.onAction(Action.Pause)
            true
        }

        RemoteKeyAction.Previous -> {
            if (isKeyUp) callbacks.onAction(Action.ChangeEpisode(-1))
            true
        }

        RemoteKeyAction.Next -> {
            if (isKeyUp) callbacks.onAction(Action.ChangeEpisode(1))
            true
        }

        RemoteKeyAction.Menu -> {
            // MENU 按 Android 标准语义 = 选项菜单（功能面板，倍速在面板内）；
            // 倍速切换保留给长按手势与面板按钮，不再占用 MENU 键。
            if (isKeyUp) callbacks.onAction(Action.OpenMenu)
            true
        }

        RemoteKeyAction.Settings -> {
            if (isKeyUp) callbacks.onAction(Action.OpenSettings)
            true
        }

        RemoteKeyAction.Exit -> {
            // ESC：与直播两页一致，直接退出播放页（此前点播不处理，属三页语义缺口）。
            if (isKeyUp) callbacks.onAction(Action.Exit)
            true
        }

        RemoteKeyAction.Info -> {
            if (isKeyUp) callbacks.onAction(Action.OpenInfo)
            true
        }

        RemoteKeyAction.Stop -> {
            // 点播：按停止 = 暂停并保持控制栏。
            if (isKeyUp) callbacks.onAction(Action.Stop)
            true
        }

        else -> false // 点播页不处理其他动作
    }

    private fun dispatchChannel(
        action: RemoteKeyAction,
        isKeyUp: Boolean,
        chrome: PlayerChromeState,
    ): Boolean {
        if (!isKeyUp) return false
        // 底部按钮面板可见时，方向键交给焦点系统在按钮间移动，不再吞掉去换台/换线路。
        if (chrome.visible) return false
        return when (action) {
            RemoteKeyAction.DirectionUp -> {
                // 与电视直播页（LiveRemoteKeyRouter 默认 UP_DOWN_CHANNEL）对齐：↑↓ 换台。
                callbacks.onAction(Action.PreviousChannel)
                true
            }

            RemoteKeyAction.DirectionDown -> {
                callbacks.onAction(Action.NextChannel)
                true
            }

            RemoteKeyAction.DirectionLeft -> {
                // ←→ 切线路（直播页惯例），不再与 ↑↓ 的换台语义冲突。
                callbacks.onAction(Action.PreviousLine)
                true
            }

            RemoteKeyAction.DirectionRight -> {
                callbacks.onAction(Action.NextLine)
                true
            }

            RemoteKeyAction.Confirm -> {
                if (callbacks.isBlockingCardVisible()) {
                    false // 失败卡在场，让焦点按钮拿到 OK。
                } else {
                    callbacks.onAction(Action.Confirm)
                    true
                }
            }

            RemoteKeyAction.PlayPause -> {
                // 媒体播放/暂停键 = 播放/暂停语义（与点播、平台直播一致），不再与 OK 同义。
                if (isKeyUp) callbacks.onAction(Action.TogglePlayback)
                true
            }

            RemoteKeyAction.Menu -> {
                callbacks.onAction(Action.OpenChannelList)
                true
            }

            RemoteKeyAction.Info -> {
                callbacks.onAction(Action.OpenInfo)
                true
            }

            RemoteKeyAction.Settings -> {
                // 电视直播：设置键 = 打开功能面板（线路入口收进面板内），与 MENU 的频道列表区分。
                callbacks.onAction(Action.OpenSettings)
                true
            }

            RemoteKeyAction.Stop -> {
                // 直播：按停止 = 停止并退出到列表语义。
                callbacks.onAction(Action.Exit)
                true
            }

            RemoteKeyAction.Exit -> {
                // ESC：直接退出直播页，不经过「先收控件」链路。
                callbacks.onAction(Action.Exit)
                true
            }

            else -> false
        }
    }

    private fun dispatchRoom(
        action: RemoteKeyAction,
        isKeyUp: Boolean,
    ): Boolean {
        val outcome = remoteRoomKeyOutcome(
            action = action,
            overlayVisible = callbacks.isOverlayVisible(),
            candidateKeyAllowed = callbacks.isCandidateKeyAllowed(),
            blockingCardVisible = callbacks.isBlockingCardVisible(),
        )
        if (outcome == RemoteRoomKeyOutcome.Ignore) return false
        // 方向键/确认等按下与抬起都消费，避免 DOWN 穿透到控制栏焦点导致焦点乱跳；
        // 真正的动作只在抬起时执行一次，保留「按下预览、抬起触发」的按键语义。
        if (!isKeyUp) return true
        val mapped = when (outcome) {
            RemoteRoomKeyOutcome.PreviousCandidate -> Action.PreviousCandidate
            RemoteRoomKeyOutcome.NextCandidate -> Action.NextCandidate
            RemoteRoomKeyOutcome.PreviousRoom -> Action.PreviousRoom
            RemoteRoomKeyOutcome.NextRoom -> Action.NextRoom
            RemoteRoomKeyOutcome.OpenRoomList -> Action.OpenRoomList
            RemoteRoomKeyOutcome.TogglePlayback -> Action.TogglePlayback
            RemoteRoomKeyOutcome.Reconnect -> Action.Reconnect
            RemoteRoomKeyOutcome.OpenInfo -> Action.OpenInfo
            RemoteRoomKeyOutcome.OpenSettings -> Action.OpenSettings
            RemoteRoomKeyOutcome.Exit -> Action.Exit
            RemoteRoomKeyOutcome.Ignore -> return false
        }
        callbacks.onAction(mapped)
        return true
    }
}

/**
 * 根预览层 BACK 裁决：Down/Up 都消费，仅在 Up 执行一次真实关闭动作；
 * 未提供 onBack 时返回 false，保留给系统返回键/BackHandler 兜底。
 */
internal fun handleRemoteBackKey(onBack: (() -> Unit)?, isKeyUp: Boolean): Boolean {
    val handler = onBack ?: return false
    if (isKeyUp) handler()
    return true
}

internal enum class RemoteSeekArrowAction {
    /** 非点播方向键，或点播模式下非方向键。 */
    None,
    /** 点播控制栏可见：方向键交给焦点系统在按钮间移动。 */
    HandOffToFocus,
    /** 点播控制栏隐藏：↑/↓ 唤回控制栏但不交给焦点系统。 */
    WakeAndConsume,
    /** 点播控制栏隐藏：←/→ 保持隐藏并执行快退/快进。 */
    SeekKeepHidden,
}

private val REMOTE_ARROW_KEY_CODES = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
    AndroidKeyEvent.KEYCODE_DPAD_UP,
    AndroidKeyEvent.KEYCODE_DPAD_DOWN,
)

private val REMOTE_HORIZONTAL_ARROW_KEY_CODES = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
)

internal fun isRemoteArrowKey(keyCode: Int): Boolean = keyCode in REMOTE_ARROW_KEY_CODES

/**
 * 点播方向键的预路由策略（纯函数，便于矩阵单测）。
 * 关键约束：只看按键到达前的 chrome 可见性，避免「先 bump 再判断」把隐藏态误判为可见态。
 */
internal fun remoteSeekArrowAction(
    mode: UnifiedRemoteKeyRouter.PlayerMode,
    chromeVisible: Boolean,
    keyCode: Int,
): RemoteSeekArrowAction = when {
    mode != UnifiedRemoteKeyRouter.PlayerMode.Seek || !isRemoteArrowKey(keyCode) ->
        RemoteSeekArrowAction.None
    chromeVisible -> RemoteSeekArrowAction.HandOffToFocus
    keyCode in REMOTE_HORIZONTAL_ARROW_KEY_CODES -> RemoteSeekArrowAction.SeekKeepHidden
    else -> RemoteSeekArrowAction.WakeAndConsume
}

/**
 * 分发后是否保持控制栏隐藏（纯函数）。
 *
 * 点播隐藏态只有 ↑/↓ 与确认键唤回控制栏；←/→、媒体快退/快进、播放/暂停、切集等纯播放键
 * 不应弹出控制栏。面板类动作（菜单/设置/信息）由 openPanel 自行显示，停止键由页面回调自行
 * 显示控制栏，因此这里统一保持隐藏，避免「先 bump 再判断」的回归。
 */
internal fun remoteChromeStaysHiddenWhileDispatching(
    mode: UnifiedRemoteKeyRouter.PlayerMode,
    chromeVisible: Boolean,
    keyCode: Int,
): Boolean = when {
    chromeVisible -> false
    mode == UnifiedRemoteKeyRouter.PlayerMode.Seek -> true
    mode == UnifiedRemoteKeyRouter.PlayerMode.Channel && isRemoteArrowKey(keyCode) -> true
    else -> false
}

internal enum class RemoteRoomKeyOutcome {
    /** 不消费，交给浮层/焦点链或忽略。 */
    Ignore,
    PreviousCandidate,
    NextCandidate,
    PreviousRoom,
    NextRoom,
    OpenRoomList,
    TogglePlayback,
    Reconnect,
    OpenInfo,
    OpenSettings,
    Exit,
}

/**
 * 平台直播遥控动作裁决（纯函数，便于矩阵单测）。
 *
 * 控制栏可见与否不能吞掉播放器语义：左右切线路、上下切房间、确认开节目列表、
 * 菜单重连、设置/信息开面板；只有功能面板/节目列表/线路浮层打开时，才把按键交回焦点链
 * （左右切线路在节目列表/线路浮层打开时仍保留，方便「弹了菜单还能换线」）。
 */
internal fun remoteRoomKeyOutcome(
    action: RemoteKeyAction,
    overlayVisible: Boolean,
    candidateKeyAllowed: Boolean,
    blockingCardVisible: Boolean,
): RemoteRoomKeyOutcome = when {
    (action == RemoteKeyAction.DirectionLeft || action == RemoteKeyAction.DirectionRight) &&
        candidateKeyAllowed ->
        if (action == RemoteKeyAction.DirectionLeft) RemoteRoomKeyOutcome.PreviousCandidate
        else RemoteRoomKeyOutcome.NextCandidate
    overlayVisible -> RemoteRoomKeyOutcome.Ignore
    action == RemoteKeyAction.Confirm ->
        if (blockingCardVisible) RemoteRoomKeyOutcome.Ignore else RemoteRoomKeyOutcome.OpenRoomList
    action == RemoteKeyAction.DirectionUp -> RemoteRoomKeyOutcome.PreviousRoom
    action == RemoteKeyAction.DirectionDown -> RemoteRoomKeyOutcome.NextRoom
    action == RemoteKeyAction.PlayPause -> RemoteRoomKeyOutcome.TogglePlayback
    action == RemoteKeyAction.Menu -> RemoteRoomKeyOutcome.Reconnect
    action == RemoteKeyAction.Info -> RemoteRoomKeyOutcome.OpenInfo
    action == RemoteKeyAction.Settings -> RemoteRoomKeyOutcome.OpenSettings
    action == RemoteKeyAction.Stop || action == RemoteKeyAction.Exit -> RemoteRoomKeyOutcome.Exit
    else -> RemoteRoomKeyOutcome.Ignore
}

/**
 * P1-07：OK 与 PlayPause 跨键防抖窗口。
 * 部分盒子（小米/天猫魔盒）把一次物理按压同时上报 DPAD_CENTER 与 MEDIA_PLAY_PAUSE
 * 两个不同 keyCode；300ms 内只处理先到的一个，避免「一次按压双触发」。
 */
private const val CONFIRM_PLAY_DEBOUNCE_MS: Long = 300L
