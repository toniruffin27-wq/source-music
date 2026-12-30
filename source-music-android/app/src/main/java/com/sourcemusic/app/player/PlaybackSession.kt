package com.sourcemusic.app.player

/** Bridge from the pure controller to Android's playback service. Tests pass no session. */
fun interface PlaybackSession {
    fun update(state: NowPlayingState)
}
