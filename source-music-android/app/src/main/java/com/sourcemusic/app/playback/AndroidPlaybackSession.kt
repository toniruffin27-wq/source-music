package com.sourcemusic.app.playback

import android.content.Context
import com.sourcemusic.app.player.NowPlayingState
import com.sourcemusic.app.player.PlaybackSession
import kotlin.math.abs

/** Throttles service updates so a 500 ms WebView progress tick does not restart the service twice a second. */
class AndroidPlaybackSession(context: Context) : PlaybackSession {
    private val appContext = context.applicationContext
    private var lastKey: String? = null
    private var lastPlaying = false
    private var lastLocal: String? = null
    private var lastPositionMs = Long.MIN_VALUE

    override fun update(state: NowPlayingState) {
        val track = state.track
        if (track == null) {
            lastKey = null
            lastPlaying = false
            lastLocal = null
            lastPositionMs = Long.MIN_VALUE
            PlaybackService.update(appContext, state)
            return
        }
        val changed = track.key != lastKey ||
            state.isPlaying != lastPlaying ||
            track.localPath != lastLocal ||
            abs(state.positionMs - lastPositionMs) >= 1_000L
        if (!changed) return
        lastKey = track.key
        lastPlaying = state.isPlaying
        lastLocal = track.localPath
        lastPositionMs = state.positionMs
        PlaybackService.update(appContext, state)
    }
}
