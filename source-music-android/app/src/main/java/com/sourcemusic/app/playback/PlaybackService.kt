package com.sourcemusic.app.playback

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sourcemusic.app.EcoNotify
import com.sourcemusic.app.MainActivity
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.player.NowPlayingState
import java.net.URL

/**
 * Foreground playback service with a MediaSession. It keeps the process alive while a track is current,
 * posts lock-screen/notification controls, handles audio focus, and pauses on headphone unplug.
 * YouTube Music still decides whether background playback is allowed; this service does not bypass it.
 */
class PlaybackService : Service() {
    private lateinit var audioManager: AudioManager
    private lateinit var mediaSession: MediaSessionCompat
    private val main = Handler(Looper.getMainLooper())
    private var state = NowPlayingState()
    private var hasFocus = false
    private var focusRequest: Any? = null
    private var resumeOnFocusGain = false
    private var artworkUrl: String? = null
    private var artwork: Bitmap? = null
    private var noisyRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) controller()?.pause()
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post { handleFocus(change) }
    }

    override fun onCreate() {
        super.onCreate()
        EcoNotify.ensureChannels(this)
        audioManager = getSystemService(AudioManager::class.java)
        mediaSession = MediaSessionCompat(this, "SourceMusic").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { controller()?.resumeFromSystem() }
                override fun onPause() { controller()?.pause() }
                override fun onSkipToNext() { controller()?.next() }
                override fun onSkipToPrevious() { controller()?.previous() }
                override fun onSeekTo(pos: Long) { controller()?.seekTo(pos) }
                override fun onStop() { controller()?.pause() }
            })
            isActive = true
        }
        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        noisyRegistered = true
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { shutdown(); return START_NOT_STICKY }
            ACTION_TOGGLE -> { controller()?.togglePlayPause(); return START_STICKY }
            ACTION_PREVIOUS -> { controller()?.previous(); return START_STICKY }
            ACTION_NEXT -> { controller()?.next(); return START_STICKY }
            ACTION_UPDATE -> {
                val next = readState(intent) ?: run { shutdown(); return START_NOT_STICKY }
                state = next
                val track = state.track ?: run { shutdown(); return START_NOT_STICKY }
                if (state.isPlaying && !requestFocus()) {
                    state = state.copy(isPlaying = false)
                    controller()?.pause()
                } else if (!state.isPlaying) {
                    abandonFocus()
                }
                publish()
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    buildNotification(track),
                    if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
                )
                loadArtworkIfNeeded(track.artworkUrl)
                return START_STICKY
            }
            else -> return START_STICKY
        }
    }

    private fun controller(): MusicController? = try { controllerProvider?.invoke() } catch (_: Exception) { null }

    private fun requestFocus(): Boolean {
        if (hasFocus) return true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val result = if (Build.VERSION.SDK_INT >= 26) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(focusListener, main)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        if (Build.VERSION.SDK_INT >= 26) {
            (focusRequest as? AudioFocusRequest)?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
        hasFocus = false
    }

    private fun handleFocus(change: Int) {
        when (AudioFocusPolicy.decide(change)) {
            AudioFocusAction.PAUSE -> controller()?.pause()
            AudioFocusAction.PAUSE_AND_RESUME -> { resumeOnFocusGain = true; controller()?.pause() }
            AudioFocusAction.DUCK -> controller()?.setDucked(true)
            AudioFocusAction.RESUME -> {
                controller()?.setDucked(false)
                if (resumeOnFocusGain) { resumeOnFocusGain = false; controller()?.resumeFromSystem() }
            }
            AudioFocusAction.NONE -> Unit
        }
    }

    private fun publish() {
        val t = state.track ?: return
        val meta = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, t.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, t.artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "YouTube Music")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, state.durationMs)
        artwork?.let { meta.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, it) }
        mediaSession.setMetadata(meta.build())
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (state.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    state.positionMs.coerceAtLeast(0L),
                    if (state.isPlaying) 1f else 0f,
                )
                .build(),
        )
    }

    private fun servicePending(action: String, code: Int): PendingIntent {
        val i = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildNotification(t: Track): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleIcon = if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleLabel = if (state.isPlaying) "Pause" else "Play"
        val b = EcoNotify.builder(this, EcoNotify.CHANNEL_PLAYBACK, t.title, t.artist.ifBlank { "YouTube Music" })
            .setAutoCancel(false)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLargeIcon(artwork)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", servicePending(ACTION_PREVIOUS, 1))
            .addAction(toggleIcon, toggleLabel, servicePending(ACTION_TOGGLE, 2))
            .addAction(android.R.drawable.ic_media_next, "Next", servicePending(ACTION_NEXT, 3))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
        if (state.durationMs > 0L) {
            val max = state.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val pos = state.positionMs.coerceIn(0L, state.durationMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            b.setProgress(max, pos, false)
        }
        return b.build()
    }

    @SuppressLint("MissingPermission")
    private fun loadArtworkIfNeeded(url: String?) {
        if (url.isNullOrBlank()) { artworkUrl = null; artwork = null; return }
        if (url == artworkUrl && artwork != null) return
        artworkUrl = url
        artwork = null
        Thread {
            val bitmap = try {
                URL(url).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) main.post {
                if (artworkUrl == url) {
                    artwork = bitmap
                    state.track?.let { publish() }
                    if (state.track != null && EcoNotify.canPost(this)) {
                        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(state.track!!))
                    }
                }
            }
        }.start()
    }

    private fun shutdown() {
        abandonFocus()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (noisyRegistered) {
            try { unregisterReceiver(noisyReceiver) } catch (_: Exception) { /* already gone */ }
            noisyRegistered = false
        }
        abandonFocus()
        mediaSession.release()
        super.onDestroy()
    }

    companion object {
        const val ACTION_UPDATE = "com.sourcemusic.app.action.UPDATE"
        const val ACTION_STOP = "com.sourcemusic.app.action.STOP"
        const val ACTION_TOGGLE = "com.sourcemusic.app.action.TOGGLE"
        const val ACTION_PREVIOUS = "com.sourcemusic.app.action.PREVIOUS"
        const val ACTION_NEXT = "com.sourcemusic.app.action.NEXT"
        const val NOTIFICATION_ID = 4201

        private const val EXTRA_ID = "id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ARTIST = "artist"
        private const val EXTRA_ARTWORK = "artwork"
        private const val EXTRA_VIDEO_ID = "video_id"
        private const val EXTRA_LOCAL_PATH = "local_path"
        private const val EXTRA_DURATION = "duration_ms"
        private const val EXTRA_POSITION = "position_ms"
        private const val EXTRA_PLAYING = "is_playing"

        /** Set once by SourceMusicApplication. The service never owns or leaks an Activity. */
        var controllerProvider: (() -> MusicController?)? = null

        fun update(context: Context, state: NowPlayingState) {
            val track = state.track
            if (track == null) { context.stopService(Intent(context, PlaybackService::class.java)); return }
            val i = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_ID, track.id)
                putExtra(EXTRA_TITLE, track.title)
                putExtra(EXTRA_ARTIST, track.artist)
                putExtra(EXTRA_ARTWORK, track.artworkUrl)
                putExtra(EXTRA_VIDEO_ID, track.youtubeVideoId)
                putExtra(EXTRA_LOCAL_PATH, track.localPath)
                putExtra(EXTRA_DURATION, state.durationMs)
                putExtra(EXTRA_POSITION, state.positionMs)
                putExtra(EXTRA_PLAYING, state.isPlaying)
            }
            ContextCompat.startForegroundService(context, i)
        }

        private fun readState(intent: Intent): NowPlayingState? {
            val id = intent.getStringExtra(EXTRA_ID) ?: return null
            val track = Track(
                id = id,
                source = MusicSource.YOUTUBE,
                title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
                artist = intent.getStringExtra(EXTRA_ARTIST).orEmpty(),
                artworkUrl = intent.getStringExtra(EXTRA_ARTWORK),
                durationSec = (intent.getLongExtra(EXTRA_DURATION, 0L) / 1000L).toInt(),
                youtubeVideoId = intent.getStringExtra(EXTRA_VIDEO_ID),
                localPath = intent.getStringExtra(EXTRA_LOCAL_PATH),
            )
            return NowPlayingState(
                track = track,
                isPlaying = intent.getBooleanExtra(EXTRA_PLAYING, false),
                positionMs = intent.getLongExtra(EXTRA_POSITION, 0L),
                durationMs = intent.getLongExtra(EXTRA_DURATION, 0L),
            )
        }
    }
}
