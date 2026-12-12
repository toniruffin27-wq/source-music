package com.sourcemusic.app.player

import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.playback.PlaybackEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What is playing right now. Owned by the controller and never touched by browse-source changes. */
data class NowPlayingState(
    val track: Track? = null,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)

data class SearchState(
    val source: MusicSource = MusicSource.DEFAULT,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<Track> = emptyList(),
    val isDemo: Boolean = false,
    val message: String? = null,
)

/**
 * The single owner of playback. activeBrowseSource only decides where Search looks; switching it never
 * stops, pauses or replaces the current track. Only play() (an explicit user pick) changes what plays.
 */
class MusicController(
    private val catalogs: Map<MusicSource, MusicCatalog>,
    private val engine: PlaybackEngine,
    val offline: OfflineLibrary,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _browse = MutableStateFlow(MusicSource.DEFAULT)
    val activeBrowseSource: StateFlow<MusicSource> = _browse

    private val _now = MutableStateFlow(NowPlayingState())
    val nowPlaying: StateFlow<NowPlayingState> = _now

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    /** Pending seek for the embedded YouTube player (ms), consumed by the player view. */
    private val _youTubeSeek = MutableStateFlow<Long?>(null)
    val youTubeSeek: StateFlow<Long?> = _youTubeSeek

    private var searchJob: Job? = null
    private var lastEnded = 0

    init {
        scope.launch {
            engine.state.collect { es ->
                val t = _now.value.track ?: return@collect
                if (t.source == MusicSource.YOUTUBE) return@collect
                _now.update {
                    it.copy(
                        isPlaying = es.isPlaying,
                        positionMs = es.positionMs,
                        durationMs = if (es.durationMs > 0) es.durationMs else it.durationMs,
                    )
                }
                if (es.endedCount > lastEnded) { lastEnded = es.endedCount; next() }
            }
        }
    }

    // ---- Browse source (never touches playback) ----

    fun selectBrowseSource(source: MusicSource) {
        if (_browse.value == source) return
        _browse.value = source
        searchJob?.cancel()
        _search.value = SearchState(source = source, query = _search.value.query)
        val q = _search.value.query
        if (q.isNotBlank()) search(q)
    }

    fun search(query: String) {
        val source = _browse.value
        val catalog = catalogs[source] ?: return
        searchJob?.cancel()
        _search.value = SearchState(source = source, query = query, loading = true)
        searchJob = scope.launch {
            val next = try {
                val r = withContext(io) { catalog.search(query) }
                SearchState(source, query, false, r.tracks, r.isDemo, r.message ?: if (r.tracks.isEmpty()) "No results." else null)
            } catch (e: Exception) {
                SearchState(source, query, false, emptyList(), false, "Search failed: " + (e.message ?: "network error"))
            }
            if (_browse.value == source) _search.value = next
        }
    }

    // ---- Playback (explicit user actions only) ----

    fun play(queue: List<Track>, index: Int) {
        if (queue.isEmpty()) return
        val i = index.coerceIn(0, queue.lastIndex)
        val pick = queue[i]
        val t = offline.find(pick.key) ?: pick
        _now.value = NowPlayingState(t, queue, i, isPlaying = true, positionMs = 0L, durationMs = t.durationSec * 1000L)
        start(t)
    }

    private fun start(t: Track) {
        if (t.source == MusicSource.YOUTUBE) {
            // YouTube plays only in the visible embedded IFrame Player.
            engine.stop()
            return
        }
        scope.launch {
            val resolved = if (t.localPath != null) t else withContext(io) { catalogs[t.source]?.resolve(t) ?: t }
            if (_now.value.track?.key != t.key) return@launch
            val uri = resolved.localPath?.let { File(it).toURI().toString() } ?: resolved.streamUrl
            if (uri == null) { _notice.value = "This track has no playable stream."; return@launch }
            val headers = if (resolved.localPath != null) emptyMap() else catalogs[t.source]?.streamHeaders() ?: emptyMap()
            engine.play(uri, headers)
        }
    }

    fun togglePlayPause() {
        val now = _now.value
        val t = now.track ?: return
        if (t.source == MusicSource.YOUTUBE) {
            _now.value = now.copy(isPlaying = !now.isPlaying)
            return
        }
        if (now.isPlaying) engine.pause() else engine.resume()
        _now.value = now.copy(isPlaying = !now.isPlaying)
    }

    fun next() {
        val now = _now.value
        if (now.index < now.queue.lastIndex) play(now.queue, now.index + 1)
        else _now.value = now.copy(isPlaying = false)
    }

    fun previous() {
        val now = _now.value
        if (now.track == null) return
        if (now.positionMs > 3_000L || now.index <= 0) seekTo(0L) else play(now.queue, now.index - 1)
    }

    fun seekTo(positionMs: Long) {
        val now = _now.value
        val t = now.track ?: return
        if (t.source == MusicSource.YOUTUBE) _youTubeSeek.value = positionMs else engine.seekTo(positionMs)
        _now.value = now.copy(positionMs = positionMs)
    }

    fun consumeYouTubeSeek() { _youTubeSeek.value = null }

    /** Reports from the embedded YouTube player. */
    fun onYouTubeState(playing: Boolean?, ended: Boolean) {
        val now = _now.value
        if (now.track?.source != MusicSource.YOUTUBE) return
        if (ended) { next(); return }
        if (playing != null && playing != now.isPlaying) _now.value = now.copy(isPlaying = playing)
    }

    fun onYouTubeProgress(positionMs: Long, durationMs: Long) {
        _now.update { if (it.track?.source == MusicSource.YOUTUBE) it.copy(positionMs = positionMs, durationMs = durationMs) else it }
    }

    /**
     * App left the foreground or locked. YouTube must not keep playing as background audio, so it is paused.
     * Returns true when a YouTube track was paused.
     */
    fun onAppBackgrounded(): Boolean {
        val now = _now.value
        if (Policy.YOUTUBE_PAUSE_IN_BACKGROUND && now.track?.source == MusicSource.YOUTUBE && now.isPlaying) {
            _now.value = now.copy(isPlaying = false)
            return true
        }
        return false
    }

    // ---- Offline ----

    fun saveForOffline(track: Track) {
        Policy.offlineRefusal(track)?.let { _notice.value = it; return }
        scope.launch {
            _notice.value = try {
                val saved = withContext(io) { offline.save(track) }
                _now.update { if (it.track?.key == saved.key) it.copy(track = saved) else it }
                "Saved for offline: " + saved.title + " — " + Policy.JAMENDO_BADGE
            } catch (e: Exception) {
                "Save for Offline failed: " + (e.message ?: "download error")
            }
        }
    }

    fun removeOffline(track: Track) { offline.remove(track) }

    fun clearNotice() { _notice.value = null }
    fun showNotice(text: String) { _notice.value = text }

    fun release() { engine.release() }
}
