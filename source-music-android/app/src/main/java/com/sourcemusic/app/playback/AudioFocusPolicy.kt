package com.sourcemusic.app.playback

import android.media.AudioManager

enum class AudioFocusAction { NONE, PAUSE, PAUSE_AND_RESUME, DUCK, RESUME }

/** Pure audio-focus decision table so loss/duck/regain behavior is unit-testable. */
object AudioFocusPolicy {
    fun decide(focusChange: Int): AudioFocusAction = when (focusChange) {
        AudioManager.AUDIOFOCUS_LOSS -> AudioFocusAction.PAUSE
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> AudioFocusAction.PAUSE_AND_RESUME
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> AudioFocusAction.DUCK
        AudioManager.AUDIOFOCUS_GAIN -> AudioFocusAction.RESUME
        else -> AudioFocusAction.NONE
    }
}
