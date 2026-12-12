package com.sourcemusic.app.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.sourcemusic.app.data.model.DrmScheme
import com.sourcemusic.app.offline.OfflineCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Media3 ExoPlayer engine.
 * - Gapless: the queue is handed to ExoPlayer as a playlist (gapless between items) when crossfade is off.
 * - Crossfade: two players; the next item starts on the idle player 5 s before the end and volumes follow [CrossfadeCurve].
 * - Previews are clipped to 30 s with ClippingConfiguration.
 * - DRM items carry Widevine/PlayReady config; offline items reuse their cached key set id and read from [OfflineCache].
 */
class ExoPlaybackEngine(context: Context) : PlaybackEngine {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val players = arrayOf(buildPlayer(), buildPlayer())
    private var active = 0
    private var queue: List<QueueEntry> = emptyList()
    private var index = 0
    private var fadeStartedAt = -1L

    private val _state = MutableStateFlow(PlayerUiState())
    override val state: StateFlow<PlayerUiState> = _state
    override var crossfadeEnabled: Boolean = true

    private fun buildPlayer(): ExoPlayer {
        val upstream = DefaultDataSource.Factory(appContext)
        val cacheFactory = CacheDataSource.Factory()
            .setCache(OfflineCache.get(appContext))
            .setUpstreamDataSourceFactory(upstream)
        return ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(cacheFactory))
            .build()
            .also { p ->
                p.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (p === players[active] && !crossfadeEnabled) {
                            index = p.currentMediaItemIndex
                            publish()
                        }
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) = publish()
                })
            }
    }

    private fun mediaItem(entry: QueueEntry): MediaItem {
        val builder = MediaItem.Builder().setUri(entry.grant.url).setMediaId(entry.track.id)
        if (entry.grant.url.contains(".m3u8")) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (entry.grant.url.contains(".mpd")) builder.setMimeType(MimeTypes.APPLICATION_MPD)
        entry.grant.maxDurationMs?.let {
            builder.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(it).build())
        }
        entry.grant.drm?.takeIf { it.scheme != DrmScheme.NONE }?.let { drm ->
            val uuid = if (drm.scheme == DrmScheme.PLAYREADY) C.PLAYREADY_UUID else C.WIDEVINE_UUID
            val drmConfig = MediaItem.DrmConfiguration.Builder(uuid).setLicenseUri(drm.licenseUrl)
            entry.offlineKeySetId?.let { drmConfig.setKeySetId(it) }
            builder.setDrmConfiguration(drmConfig.build())
        }
        return builder.build()
    }

    /** ExoPlayer must only be touched on its application (main) looper; callers may be on any thread. */
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    override fun playQueue(entries: List<QueueEntry>, startIndex: Int) = onMain { playQueueOnMain(entries, startIndex) }

    private fun playQueueOnMain(entries: List<QueueEntry>, startIndex: Int) {
        if (entries.isEmpty()) return
        queue = entries
        index = startIndex.coerceIn(0, entries.lastIndex)
        players.forEach { it.stop(); it.clearMediaItems(); it.volume = 1f }
        active = 0
        val p = players[active]
        if (crossfadeEnabled) {
            p.setMediaItem(mediaItem(queue[index]))
        } else {
            p.setMediaItems(queue.map(::mediaItem), index, 0L) // gapless playlist
        }
        p.prepare()
        p.play()
        publish()
        scheduleTick()
    }

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            if (queue.isNotEmpty()) handler.postDelayed(this, 250L)
        }
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun onTick() {
        if (!crossfadeEnabled || queue.isEmpty()) return
        val out = players[active]
        val incoming = players[1 - active]
        val duration = out.duration.takeIf { it != C.TIME_UNSET } ?: return
        if (fadeStartedAt < 0 && index < queue.lastIndex && CrossfadeCurve.shouldStart(out.currentPosition, duration)) {
            fadeStartedAt = System.currentTimeMillis()
            incoming.setMediaItem(mediaItem(queue[index + 1]))
            incoming.volume = 0f
            incoming.prepare()
            incoming.play()
        }
        if (fadeStartedAt >= 0) {
            val (vOut, vIn) = CrossfadeCurve.volumes(System.currentTimeMillis() - fadeStartedAt)
            out.volume = vOut
            incoming.volume = vIn
            if (vIn >= 0.999f) {
                out.stop()
                active = 1 - active
                index += 1
                fadeStartedAt = -1L
                publish()
            }
        } else if (out.playbackState == Player.STATE_ENDED && index < queue.lastIndex) {
            skipNext()
        }
    }

    override fun pause() = onMain { players.forEach { it.pause() }; publish() }
    override fun resume() = onMain { players[active].play(); publish() }

    override fun skipNext() = onMain { skipNextOnMain() }

    private fun skipNextOnMain() {
        if (index >= queue.lastIndex) return
        fadeStartedAt = -1L
        if (crossfadeEnabled) {
            players[1 - active].stop()
            index += 1
            val p = players[active]
            p.setMediaItem(mediaItem(queue[index]))
            p.volume = 1f
            p.prepare()
            p.play()
        } else {
            players[active].seekToNextMediaItem()
            index = players[active].currentMediaItemIndex
        }
        publish()
    }

    private fun publish() {
        val entry = queue.getOrNull(index)
        _state.value = PlayerUiState(
            current = entry?.track,
            isPlaying = players.any { it.isPlaying } || (entry != null && players[active].playWhenReady),
            isPreview = entry?.grant?.isPreview == true,
            queueSize = queue.size,
            index = index,
        )
    }

    override fun release() = onMain {
        handler.removeCallbacks(tick)
        queue = emptyList()
        players.forEach { it.release() }
    }
}
