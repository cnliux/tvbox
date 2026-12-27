package com.tvbox.app.domain

/** Playback intent survives media replacement, but never an interruption. */
class PlaybackInterruptionPolicy {
    var foreground: Boolean = true
        private set
    var playRequested: Boolean = true
        private set
    var interrupted: Boolean = false
        private set

    /** 进入后台前是否处于播放意图：回前台时据此恢复，用户主动暂停/音频焦点打断不恢复。 */
    private var resumeOnForeground: Boolean = false

    val playbackAllowed: Boolean get() = foreground && playRequested

    fun enterForeground() {
        foreground = true
        if (resumeOnForeground) {
            resumeOnForeground = false
            playRequested = true
            interrupted = false
        }
    }

    fun leaveForeground() {
        if (!foreground) return
        val shouldResume = playRequested && !interrupted
        foreground = false
        playRequested = false
        interrupted = true
        resumeOnForeground = shouldResume
    }

    fun interrupt() {
        playRequested = false
        interrupted = true
        resumeOnForeground = false
    }

    fun pause() {
        playRequested = false
        resumeOnForeground = false
    }

    fun requestPlay(): Boolean {
        if (!foreground) return false
        playRequested = true
        interrupted = false
        resumeOnForeground = false
        return true
    }
}
