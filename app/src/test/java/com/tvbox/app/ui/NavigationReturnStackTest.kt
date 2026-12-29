package com.tvbox.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationReturnStackTest {

    @Test
    fun nestedReturnTargetsRestoreStepByStep() {
        var screen = TvScreen.Home
        var returnScreen = TvScreen.Home
        var stack = emptyList<TvScreen>()

        fun navigateTo(target: TvScreen) {
            val (newReturn, newStack) = pushNavigationReturn(screen, returnScreen, stack)
            screen = target
            returnScreen = newReturn
            stack = newStack
        }

        fun back(fallback: TvScreen = TvScreen.Home): TvScreen {
            val target = returnScreen.takeIf { it != screen } ?: fallback
            val (restored, newStack) = popNavigationReturn(stack, fallback)
            screen = target
            returnScreen = restored
            stack = newStack
            return screen
        }

        // Home -> Settings -> VideoSourceManager（切换订阅后返回）
        navigateTo(TvScreen.Settings)
        navigateTo(TvScreen.VideoSourceManager)
        assertEquals(TvScreen.Settings, returnScreen)
        assertEquals(listOf(TvScreen.Home, TvScreen.Home), stack)

        // 返回 Settings：不能把返回目标覆盖成 Settings 自身
        assertEquals(TvScreen.Settings, back())
        assertEquals(TvScreen.Home, returnScreen)
        assertEquals(listOf(TvScreen.Home), stack)

        // 再返回 Home：不再卡在 Settings
        assertEquals(TvScreen.Home, back())
        assertEquals(TvScreen.Home, returnScreen)
        assertEquals(emptyList<TvScreen>(), stack)
    }

    @Test
    fun liveSourceManagerReturnsToSettingsThenHome() {
        var screen = TvScreen.Home
        var returnScreen = TvScreen.Home
        var stack = emptyList<TvScreen>()

        fun navigateTo(target: TvScreen) {
            val (newReturn, newStack) = pushNavigationReturn(screen, returnScreen, stack)
            screen = target
            returnScreen = newReturn
            stack = newStack
        }

        fun back(fallback: TvScreen = TvScreen.Home): TvScreen {
            val target = returnScreen.takeIf { it != screen } ?: fallback
            val (restored, newStack) = popNavigationReturn(stack, fallback)
            screen = target
            returnScreen = restored
            stack = newStack
            return screen
        }

        navigateTo(TvScreen.Settings)
        navigateTo(TvScreen.LiveSourceManager)
        assertEquals(TvScreen.Settings, back())
        assertEquals(TvScreen.Home, back())
    }

    @Test
    fun popOnEmptyStackFallsBackToHome() {
        val (restored, stack) = popNavigationReturn(emptyList())
        assertEquals(TvScreen.Home, restored)
        assertEquals(emptyList<TvScreen>(), stack)
    }
}
