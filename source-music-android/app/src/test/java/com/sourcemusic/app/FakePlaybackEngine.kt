package com.sourcemusic.app

import com.sourcemusic.app.playback.PlaybackEngine
import com.sourcemusic.app.playback.PlayerUiState
import com.sourcemusic.app.playback.QueueEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** JVM stand-in for ExoPlayer in Robolectric tests; records the queue it was given. */
class FakePlaybackEngine : PlaybackEngine {
    private val _state = MutableStateFlow(PlayerUiState())
    override val state: StateFlow<PlayerUiState> = _state
    override var crossfadeEnabled: Boolean = true
    var queue: List<QueueEntry> = emptyList()
        private set
    private var index = 0

    override fun playQueue(entries: List<QueueEntry>, startIndex: Int) {
        queue = entries
        index = startIndex
        publish(true)
    }
    override fun pause() = publish(false)
    override fun resume() = publish(true)
    override fun skipNext() { if (index < queue.lastIndex) index++; publish(true) }
    override fun release() { queue = emptyList() }
    private fun publish(playing: Boolean) {
        val e = queue.getOrNull(index)
        _state.value = PlayerUiState(e?.track, playing, e?.grant?.isPreview == true, queue.size, index)
    }
}
