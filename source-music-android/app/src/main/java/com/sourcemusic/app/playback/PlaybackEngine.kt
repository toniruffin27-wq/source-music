package com.sourcemusic.app.playback

import com.sourcemusic.app.data.model.StreamGrant
import com.sourcemusic.app.data.model.Track
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class QueueEntry(
    val track: Track,
    val grant: StreamGrant,
    /** Offline Widevine/PlayReady key set id, when the track was saved for offline. */
    val offlineKeySetId: ByteArray? = null,
)

data class PlayerUiState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val isPreview: Boolean = false,
    val queueSize: Int = 0,
    val index: Int = 0,
)

interface PlaybackEngine {
    val state: StateFlow<PlayerUiState>
    var crossfadeEnabled: Boolean
    fun playQueue(entries: List<QueueEntry>, startIndex: Int = 0)
    fun pause()
    fun resume()
    fun skipNext()
    fun release()
}

/** Equal-power 5 s crossfade curve. Returns (outgoingVolume, incomingVolume). */
object CrossfadeCurve {
    const val DURATION_MS = 5_000L

    fun volumes(elapsedMs: Long, durationMs: Long = DURATION_MS): Pair<Float, Float> {
        val t = (elapsedMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
        return cos(t * PI / 2).toFloat() to sin(t * PI / 2).toFloat()
    }

    /** Crossfade should begin when the outgoing item has <= 5 s left (and is long enough to fade). */
    fun shouldStart(positionMs: Long, durationMs: Long, durationFadeMs: Long = DURATION_MS): Boolean =
        durationMs > durationFadeMs * 2 && durationMs - positionMs <= durationFadeMs
}
