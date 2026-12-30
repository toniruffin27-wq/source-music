package com.sourcemusic.app.playback

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioFocusPolicyTest {
    @Test fun focusLossPausesAndRegainResumes() {
        assertEquals(AudioFocusAction.PAUSE, AudioFocusPolicy.decide(AudioManager.AUDIOFOCUS_LOSS))
        assertEquals(AudioFocusAction.PAUSE_AND_RESUME, AudioFocusPolicy.decide(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        assertEquals(AudioFocusAction.RESUME, AudioFocusPolicy.decide(AudioManager.AUDIOFOCUS_GAIN))
    }

    @Test fun transientLossCanDuck() {
        assertEquals(AudioFocusAction.DUCK, AudioFocusPolicy.decide(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        assertEquals(AudioFocusAction.NONE, AudioFocusPolicy.decide(9999))
    }
}
