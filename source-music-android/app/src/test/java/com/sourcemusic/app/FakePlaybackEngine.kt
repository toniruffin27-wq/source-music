package com.sourcemusic.app

import com.sourcemusic.app.playback.EngineState
import com.sourcemusic.app.playback.PlaybackEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** JVM stand-in for ExoPlayer; records every call so tests can prove playback behavior. */
class FakePlaybackEngine : PlaybackEngine {
    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state
    val played = mutableListOf<String>()
    var lastHeaders: Map<String, String> = emptyMap()
    var stopCount = 0
    var pauseCount = 0
    var lastVolume = 1f

    override fun play(uri: String, headers: Map<String, String>) {
        played += uri; lastHeaders = headers
        _state.value = EngineState(isPlaying = true, positionMs = 0, durationMs = 10_000, endedCount = _state.value.endedCount)
    }
    override fun pause() { pauseCount++; _state.value = _state.value.copy(isPlaying = false) }
    override fun resume() { _state.value = _state.value.copy(isPlaying = true) }
    override fun seekTo(positionMs: Long) { _state.value = _state.value.copy(positionMs = positionMs) }
    override fun setVolume(volume: Float) { lastVolume = volume }
    override fun stop() { stopCount++; _state.value = _state.value.copy(isPlaying = false) }
    override fun release() {}
    fun finishItem() { _state.value = _state.value.copy(isPlaying = false, endedCount = _state.value.endedCount + 1) }
}
