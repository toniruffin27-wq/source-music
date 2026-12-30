package com.sourcemusic.app.playback

import kotlinx.coroutines.flow.StateFlow

data class EngineState(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** Increments each time an item finishes. */
    val endedCount: Int = 0,
)

/** Native audio for legacy offline files. YouTube Music plays in the visible official IFrame Player. */
interface PlaybackEngine {
    val state: StateFlow<EngineState>
    fun play(uri: String, headers: Map<String, String>)
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun stop()
    fun setVolume(volume: Float) {}
    fun release()
}
