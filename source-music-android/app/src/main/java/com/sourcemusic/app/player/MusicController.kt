package com.sourcemusic.app.player

import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.data.YouTubeLink
import com.sourcemusic.app.issue.EcoIssueReporter
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.playback.PlaybackEngine
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import com.sourcemusic.app.settings.PlaybackSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What is playing right now. Owned by the controller. */
data class NowPlayingState(
    val track: Track? = null,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)

data class SearchState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<Track> = emptyList(),
    val message: String? = null,
)

/** Song request received from Great Source AI; stays pending until Source Music is unlocked. */
data class PendingSongRequest(
    val id: Long,
    val query: String,
    val title: String = "",
    val autoSave: Boolean = true,
)

/**
 * The single owner of playback. YouTube Music plays only in the visible official IFrame Player; legacy
 * offline files saved by older versions play through the native engine and may continue in the background.
 */
class MusicController(
    catalogs: Map<MusicSource, MusicCatalog>,
    private val engine: PlaybackEngine,
    val offline: OfflineLibrary,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val session: PlaybackSession? = null,
    private val reporter: EcoIssueReporter? = null,
    val settings: PlaybackSettings = InMemoryPlaybackSettings(),
) {
    private val catalog: MusicCatalog? = catalogs[MusicSource.YOUTUBE]

    private val _now = MutableStateFlow(NowPlayingState())
    val nowPlaying: StateFlow<NowPlayingState> = _now

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    private val _pendingSongRequest = MutableStateFlow<PendingSongRequest?>(null)
    val pendingSongRequest: StateFlow<PendingSongRequest?> = _pendingSongRequest

    /** Pending seek for the embedded YouTube player (ms), consumed by the player view. */
    private val _youTubeSeek = MutableStateFlow<Long?>(null)
    val youTubeSeek: StateFlow<Long?> = _youTubeSeek

    private var searchJob: Job? = null
    private var handoffJob: Job? = null
    private var lastEnded = 0
    private var ducked = false

    init {
        scope.launch {
            engine.state.collect { es ->
                val t = _now.value.track ?: return@collect
                if (!t.isLocalAudioFile) return@collect
                updateNow(
                    _now.value.copy(
                        isPlaying = es.isPlaying,
                        positionMs = es.positionMs,
                        durationMs = if (es.durationMs > 0L) es.durationMs else _now.value.durationMs,
                    ),
                )
                if (es.endedCount > lastEnded) { lastEnded = es.endedCount; next() }
            }
        }
    }

    private fun updateNow(next: NowPlayingState) {
        if (next == _now.value) return
        _now.value = next
        session?.update(next)
    }

    private fun mutateNow(block: (NowPlayingState) -> NowPlayingState) {
        updateNow(block(_now.value))
    }

    // ---- Search ----

    fun search(query: String) {
        val c = catalog
        if (c == null) {
            _search.value = SearchState(query = query, message = "Search is not available.")
            return
        }
        searchJob?.cancel()
        _search.value = SearchState(query = query, loading = true)
        searchJob = scope.launch {
            val next = try {
                val r = withContext(io) { c.search(query) }
                SearchState(
                    query = query,
                    loading = false,
                    results = r.tracks,
                    message = r.message ?: if (r.tracks.isEmpty()) "No results." else null,
                )
            } catch (e: Exception) {
                reporter?.report(
                    severity = "error",
                    category = "network",
                    code = "SEARCH_FAILED",
                    message = "Search request failed (" + e.javaClass.simpleName + ").",
                    screen = "search",
                    operation = "search",
                )
                SearchState(query = query, loading = false, message = "Search failed. Check the network and try again.")
            }
            _search.value = next
        }
    }

    // ---- Great Source AI handoff ----

    /** Queues a song request. The UI calls processPendingSongRequest after unlock. */
    fun receiveSongRequest(query: String, title: String, autoSave: Boolean) {
        val q = query.trim()
        if (q.isEmpty()) return
        _pendingSongRequest.value = PendingSongRequest(System.nanoTime(), q, title.trim(), autoSave)
        _notice.value = "Song request received from Great Source AI. Unlock Source Music to play it."
    }

    fun retryPendingSongRequest() {
        if (_pendingSongRequest.value != null) processPendingSongRequest()
    }

    /** Researches (search or link), plays, and saves to the library when saving is on. */
    fun processPendingSongRequest() {
        val req = _pendingSongRequest.value ?: return
        handoffJob?.cancel()
        handoffJob = scope.launch {
            val direct = YouTubeLink.track(req.query)
            if (direct != null) {
                _search.value = SearchState(query = req.query, loading = false, results = listOf(direct))
                playResolvedSong(listOf(direct), req)
                return@launch
            }
            val c = catalog
            if (c == null) {
                _notice.value = "Search is not available."
                return@launch
            }
            _search.value = SearchState(query = req.query, loading = true)
            try {
                val r = withContext(io) { c.search(req.query) }
                _search.value = SearchState(
                    query = req.query,
                    loading = false,
                    results = r.tracks,
                    message = r.message ?: if (r.tracks.isEmpty()) "No results." else null,
                )
                if (r.tracks.isEmpty()) {
                    val noKey = r.message != null && r.message!!.contains("YouTube Data API key")
                    _notice.value = if (noKey)
                        "Song request kept. Add a YouTube Data API key in Settings, or send a YouTube Music link from Great Source AI."
                    else "No YouTube Music results for: " + req.query
                    return@launch
                }
                playResolvedSong(r.tracks, req)
            } catch (e: Exception) {
                reporter?.report(
                    severity = "error",
                    category = "network",
                    code = "HANDOFF_SEARCH_FAILED",
                    message = "A song request from Great Source AI could not be searched (" + e.javaClass.simpleName + ").",
                    screen = "search",
                    operation = "handoff",
                )
                _notice.value = "Could not reach YouTube Music. The song request is kept; try again when online."
            }
        }
    }

    private suspend fun playResolvedSong(tracks: List<Track>, req: PendingSongRequest) {
        _pendingSongRequest.value = null
        play(tracks, 0)
        val chosen = offline.find(tracks[0].key) ?: tracks[0]
        var saved = false
        if (req.autoSave && settings.saveForOffline && Policy.canSaveToLibrary(chosen)) {
            try {
                withContext(io) { offline.save(chosen) }
                saved = true
            } catch (e: Exception) {
                reporter?.report(
                    severity = "warning", category = "runtime", code = "HANDOFF_SAVE_FAILED",
                    message = "A requested song could not be saved to the library (" + e.javaClass.simpleName + ").",
                    screen = "now_playing", operation = "handoff",
                )
            }
        }
        _notice.value = when {
            saved -> "Playing from Great Source AI: " + chosen.title + " · Saved in library (not downloadable)"
            req.autoSave && !settings.saveForOffline -> "Playing from Great Source AI: " + chosen.title + " · Save for offline is off in Settings."
            else -> "Playing from Great Source AI: " + chosen.title
        }
    }

    // ---- Playback (explicit user actions only) ----

    fun play(queue: List<Track>, index: Int) {
        if (queue.isEmpty()) return
        val i = index.coerceIn(0, queue.lastIndex)
        val pick = queue[i]
        val t = offline.find(pick.key) ?: pick
        lastEnded = 0
        updateNow(
            NowPlayingState(
                track = t,
                queue = queue,
                index = i,
                isPlaying = true,
                positionMs = 0L,
                durationMs = t.durationSec * 1000L,
            ),
        )
        start(t)
    }

    private fun start(t: Track) {
        if (!t.isLocalAudioFile) {
            // YouTube Music plays only in the visible official IFrame Player.
            engine.stop()
            if (t.youtubeVideoId.isNullOrBlank()) {
                _notice.value = "This track has no playable video id."
                reporter?.report(
                    severity = "warning", category = "logic", code = "TRACK_NO_VIDEO_ID",
                    message = "A selected track had no playable YouTube Music video id.",
                    screen = "now_playing", operation = "play",
                )
                mutateNow { it.copy(isPlaying = false) }
            }
            return
        }
        scope.launch {
            val file = File(t.localPath!!)
            if (!file.exists()) {
                reporter?.report(
                    severity = "warning", category = "runtime", code = "LEGACY_FILE_MISSING",
                    message = "A saved legacy offline file was missing. Falling back to the YouTube player.",
                    screen = "now_playing", operation = "play",
                )
                mutateNow { if (it.track?.key == t.key) it.copy(track = t.copy(localPath = null)) else it }
                engine.stop()
                return@launch
            }
            if (_now.value.track?.key != t.key) return@launch
            engine.setVolume(if (ducked) 0.25f else 1f)
            engine.play(file.toURI().toString(), emptyMap())
        }
    }

    fun togglePlayPause() {
        val now = _now.value
        if (now.track == null) return
        if (now.isPlaying) pause() else resumeFromSystem()
    }

    /** Pauses current playback. Used by UI, audio focus, headphone unplug and background policy. */
    fun pause() {
        val now = _now.value
        val t = now.track ?: return
        if (!now.isPlaying) return
        if (t.isLocalAudioFile) engine.pause()
        updateNow(now.copy(isPlaying = false))
    }

    /** Resumes current playback from notification, media button or audio-focus regain. */
    fun resumeFromSystem() {
        val now = _now.value
        val t = now.track ?: return
        if (now.isPlaying) return
        if (t.isLocalAudioFile) engine.resume()
        updateNow(now.copy(isPlaying = true))
    }

    fun next() {
        val now = _now.value
        if (now.index < now.queue.lastIndex) play(now.queue, now.index + 1)
        else mutateNow { it.copy(isPlaying = false) }
    }

    fun previous() {
        val now = _now.value
        if (now.track == null) return
        if (now.positionMs > 3_000L || now.index <= 0) seekTo(0L) else play(now.queue, now.index - 1)
    }

    fun seekTo(positionMs: Long) {
        val now = _now.value
        val t = now.track ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        if (!t.isLocalAudioFile) _youTubeSeek.value = clamped else engine.seekTo(clamped)
        updateNow(now.copy(positionMs = clamped))
    }

    fun consumeYouTubeSeek() { _youTubeSeek.value = null }

    /** Reports from the embedded YouTube player. */
    fun onYouTubeState(playing: Boolean?, ended: Boolean) {
        val now = _now.value
        if (now.track == null || now.track.isLocalAudioFile) return
        if (ended) { next(); return }
        if (playing != null && playing != now.isPlaying) updateNow(now.copy(isPlaying = playing))
    }

    fun onYouTubeProgress(positionMs: Long, durationMs: Long) {
        val now = _now.value
        val t = now.track ?: return
        if (t.isLocalAudioFile) return
        updateNow(now.copy(positionMs = positionMs.coerceAtLeast(0L), durationMs = durationMs.coerceAtLeast(0L)))
    }

    /** Audio-focus ducking for native legacy files. The WebView player controls its own volume. */
    fun setDucked(duck: Boolean) {
        ducked = duck
        engine.setVolume(if (duck) 0.25f else 1f)
    }

    /**
     * App left the foreground or locked. YouTube Music pauses only when Play in background is off;
     * legacy local audio continues under the foreground service. Returns true when playback was paused.
     */
    fun onAppBackgrounded(): Boolean {
        val now = _now.value
        val t = now.track
        if (!settings.playInBackground && Policy.YOUTUBE_PAUSE_IN_BACKGROUND && t != null && !t.isLocalAudioFile && now.isPlaying) {
            updateNow(now.copy(isPlaying = false))
            return true
        }
        return false
    }

    // ---- Saved library ----

    fun saveForOffline(track: Track) {
        if (!settings.saveForOffline) { _notice.value = Policy.SAVE_OFFLINE_OFF; return }
        if (!Policy.canSaveToLibrary(track)) { _notice.value = Policy.YOUTUBE_NOTICE; return }
        scope.launch {
            _notice.value = try {
                val saved = withContext(io) { offline.save(track) }
                "Saved in library (not downloadable): " + saved.title
            } catch (e: Exception) {
                reporter?.report(
                    severity = "error", category = "runtime", code = "LIBRARY_SAVE_FAILED",
                    message = "Could not save an item to the library (" + e.javaClass.simpleName + ").",
                    screen = "saved", operation = "save",
                )
                "Could not save to library. Try again."
            }
        }
    }

    fun removeOffline(track: Track) { offline.remove(track) }

    fun clearNotice() { _notice.value = null }
    fun showNotice(text: String) { _notice.value = text }

    fun release() {
        updateNow(NowPlayingState())
        engine.release()
    }
}
