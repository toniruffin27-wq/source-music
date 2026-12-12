package com.sourcemusic.app.playback

import kotlinx.coroutines.flow.StateFlow

data class EngineState(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** Increments each time an item finishes. */
    val endedCount: Int = 0,
)

/** Native audio (SoundCloud / Jamendo / offline files). YouTube never goes through here. */
interface PlaybackEngine {
    val state: StateFlow<EngineState>
    fun play(uri: String, headers: Map<String, String>)
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun stop()
    fun release()
}
