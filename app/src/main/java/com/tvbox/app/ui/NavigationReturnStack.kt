package com.tvbox.app.ui

/**
 * 导航返回栈纯函数：进入子页时把当前页的返回目标压栈，返回时弹栈恢复。
 *
 * 旧实现只用单个 navigationReturnScreen 字段：从设置进入视频接口管理/直播源管理时，
 * 该字段被覆盖成 Settings，返回设置后再次返回仍指向 Settings，形成无法退出的死循环。
 * 改为栈后，每一层子页都保留进入前的返回目标，逐层返回即可回到首页。
 */
internal fun pushNavigationReturn(
    currentScreen: TvScreen,
    currentReturn: TvScreen,
    stack: List<TvScreen>,
): Pair<TvScreen, List<TvScreen>> = currentScreen to (stack + currentReturn)

internal fun popNavigationReturn(
    stack: List<TvScreen>,
    fallbackReturn: TvScreen = TvScreen.Home,
): Pair<TvScreen, List<TvScreen>> = (stack.lastOrNull() ?: fallbackReturn) to stack.dropLast(1)
