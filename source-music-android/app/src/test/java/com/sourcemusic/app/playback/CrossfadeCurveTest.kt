package com.sourcemusic.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadeCurveTest {
    @Test
    fun fiveSecondEqualPowerCurve() {
        assertEquals(5_000L, CrossfadeCurve.DURATION_MS)
        val (o0, i0) = CrossfadeCurve.volumes(0)
        assertEquals(1f, o0, 1e-4f); assertEquals(0f, i0, 1e-4f)
        val (o1, i1) = CrossfadeCurve.volumes(5_000)
        assertEquals(0f, o1, 1e-4f); assertEquals(1f, i1, 1e-4f)
        for (t in 0L..5_000L step 250) {
            val (o, i) = CrossfadeCurve.volumes(t)
            assertEquals(1f, o * o + i * i, 1e-3f)
        }
    }

    @Test
    fun startsWithFiveSecondsLeft() {
        assertFalse(CrossfadeCurve.shouldStart(positionMs = 100_000, durationMs = 200_000))
        assertTrue(CrossfadeCurve.shouldStart(positionMs = 195_000, durationMs = 200_000))
        assertFalse(CrossfadeCurve.shouldStart(positionMs = 5_000, durationMs = 8_000)) // too short to fade
    }
}
