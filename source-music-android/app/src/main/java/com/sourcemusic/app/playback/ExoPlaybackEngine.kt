package com.sourcemusic.app.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Media3 ExoPlayer engine for legacy local files. All player calls are marshalled to the main looper. */
@androidx.annotation.OptIn(UnstableApi::class)
class ExoPlaybackEngine(context: Context) : PlaybackEngine {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val httpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
    private val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(appContext, httpFactory)))
        .build()
    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state
    private var ended = 0

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = publish()
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) ended++
                publish()
            }
        })
    }

    private val tick = object : Runnable {
        override fun run() {
            publish()
            handler.postDelayed(this, 500L)
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    override fun play(uri: String, headers: Map<String, String>) = onMain {
        httpFactory.setDefaultRequestProperties(headers)
        val b = MediaItem.Builder().setUri(uri)
        if (uri.contains(".m3u8") || uri.contains("/hls")) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        player.setMediaItem(b.build())
        player.prepare()
        player.play()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun pause() = onMain { player.pause(); publish() }
    override fun resume() = onMain { player.play(); publish() }
    override fun seekTo(positionMs: Long) = onMain { player.seekTo(positionMs); publish() }
    override fun setVolume(volume: Float) = onMain { player.volume = volume.coerceIn(0f, 1f) }
    override fun stop() = onMain { player.stop(); player.clearMediaItems(); publish() }

    private fun publish() {
        val d = player.duration
        _state.value = EngineState(
            isPlaying = player.isPlaying,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = if (d == C.TIME_UNSET) 0L else d,
            endedCount = ended,
        )
    }

    override fun release() = onMain {
        handler.removeCallbacks(tick)
        player.release()
    }
}
