package com.sourcemusic.app.player

import com.sourcemusic.app.assistant.AiSongOption
import com.sourcemusic.app.assistant.AiSuggestedPlaylist
import com.sourcemusic.app.assistant.PlaylistMatcher
import com.sourcemusic.app.audio.AudioExtractor
import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.data.YouTubeLink
import com.sourcemusic.app.issue.EcoIssueReporter
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchType
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.model.YouTubePlaylist
import com.sourcemusic.app.offline.HistoryStore
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.offline.PlaylistStore
import com.sourcemusic.app.offline.SavedSearch
import com.sourcemusic.app.playback.PlaybackEngine
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import com.sourcemusic.app.settings.PlaybackSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class PlaybackMode { NONE, PREPARING, NATIVE, IFRAME }

/** What is playing right now. Owned by the controller. */
data class NowPlayingState(
    val track: Track? = null,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val mode: PlaybackMode = PlaybackMode.NONE,
    val preparingProgress: Float = -1f,
    val radioFetching: Boolean = false,
)

data class PlaylistViewState(
    val playlist: YouTubePlaylist? = null,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = false,
    val nextPageToken: String? = null,
    val message: String? = null,
)

data class SearchState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<Track> = emptyList(),
    val message: String? = null,
    val type: SearchType = SearchType.VIDEOS,
    val nextPageToken: String? = null,
    val loadingMore: Boolean = false,
    val playlists: List<YouTubePlaylist> = emptyList(),
    val playlistView: PlaylistViewState? = null,
)

/** Song request received from Great Source AI; stays pending until Source Music is unlocked. */
data class PendingSongRequest(
    val id: Long,
    val query: String,
    val title: String = "",
    val autoSave: Boolean = true,
)

/**
 * The single owner of playback. Native audio plays through [PlaybackEngine] with a foreground
 * service; the visible official YouTube IFrame Player is the fallback and video mode. Search,
 * downloads, queueing, radio, history and AI helpers live here so every screen shares one state.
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
    private val extractor: AudioExtractor? = null,
    private val cacheDir: File? = null,
    val history: HistoryStore? = null,
    val playlists: PlaylistStore? = null,
) {
    private val catalog: MusicCatalog? = catalogs[MusicSource.YOUTUBE]

    private val _now = MutableStateFlow(NowPlayingState())
    val nowPlaying: StateFlow<NowPlayingState> = _now

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading

    private val _pendingSongRequest = MutableStateFlow<PendingSongRequest?>(null)
    val pendingSongRequest: StateFlow<PendingSongRequest?> = _pendingSongRequest

    /** Pending seek for the embedded YouTube player (ms), consumed by the player view. */
    private val _youTubeSeek = MutableStateFlow<Long?>(null)
    val youTubeSeek: StateFlow<Long?> = _youTubeSeek

    private var searchJob: Job? = null
    private var handoffJob: Job? = null
    private var playJob: Job? = null
    private var radioJob: Job? = null
    private var playToken = 0
    private var lastEnded = 0
    private var ducked = false

    init {
        lastEnded = engine.state.value.endedCount
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            engine.state.collect { es ->
                val current = _now.value
                if (current.mode != PlaybackMode.NATIVE || current.track == null) return@collect
                updateNow(
                    current.copy(
                        isPlaying = es.isPlaying,
                        positionMs = es.positionMs,
                        durationMs = if (es.durationMs > 0L) es.durationMs else current.durationMs,
                    ),
                )
                if (es.endedCount > lastEnded) {
                    lastEnded = es.endedCount
                    next()
                }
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

    private val streamDir: File
        get() = (cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: ".", "source-music-streams")).apply { mkdirs() }

    // ---- Search ----

    fun search(query: String, type: SearchType = SearchType.VIDEOS) {
        val c = catalog
        if (c == null) {
            _search.value = SearchState(query = query, message = "Search is not available.", type = type)
            return
        }
        searchJob?.cancel()
        _search.value = SearchState(query = query, loading = true, type = type)
        searchJob = scope.launch {
            val next = try {
                val r = withContext(io) { c.searchPage(query, null, type) }
                val empty = r.tracks.isEmpty() && r.playlists.isEmpty()
                SearchState(
                    query = query,
                    loading = false,
                    results = r.tracks,
                    message = r.message ?: if (empty) "No results." else null,
                    type = type,
                    nextPageToken = r.nextPageToken,
                    playlists = r.playlists,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("error", "network", "SEARCH_FAILED", "Search request failed (" + e.javaClass.simpleName + ").", "search", "search")
                SearchState(query = query, loading = false, type = type, message = "Search failed. Check the network and try again.")
            }
            if (_search.value.query == query && _search.value.type == type) _search.value = next
        }
    }

    fun searchMore() {
        val st = _search.value
        val token = st.nextPageToken ?: return
        val c = catalog ?: return
        if (st.loading || st.loadingMore) return
        _search.value = st.copy(loadingMore = true)
        searchJob?.cancel()
        searchJob = scope.launch {
            try {
                val r = withContext(io) { c.searchPage(st.query, token, st.type) }
                val cur = _search.value
                if (cur.query != st.query) return@launch
                _search.value = cur.copy(
                    loadingMore = false,
                    results = (cur.results + r.tracks).distinctBy { it.key },
                    playlists = (cur.playlists + r.playlists).distinctBy { it.id },
                    nextPageToken = r.nextPageToken,
                    message = r.message ?: cur.message,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val cur = _search.value
                if (cur.query == st.query) _search.value = cur.copy(loadingMore = false, message = "Could not load more results. Try again.")
            }
        }
    }

    fun openPlaylist(playlist: YouTubePlaylist) {
        val c = catalog
        if (c == null) {
            _notice.value = "Playlist browsing is not available."
            return
        }
        searchJob?.cancel()
        _search.value = _search.value.copy(playlistView = PlaylistViewState(playlist = playlist, loading = true))
        searchJob = scope.launch {
            try {
                val r = withContext(io) { c.playlistItems(playlist.id, null) }
                _search.value = _search.value.copy(
                    playlistView = PlaylistViewState(
                        playlist = playlist,
                        tracks = r.tracks,
                        loading = false,
                        nextPageToken = r.nextPageToken,
                        message = r.message ?: if (r.tracks.isEmpty()) "This playlist has no playable songs." else null,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _search.value = _search.value.copy(
                    playlistView = PlaylistViewState(playlist = playlist, loading = false, message = "Could not load the playlist. Check the network and try again."),
                )
            }
        }
    }

    fun loadMorePlaylist() {
        val view = _search.value.playlistView ?: return
        val p = view.playlist ?: return
        val token = view.nextPageToken ?: return
        val c = catalog ?: return
        if (view.loading) return
        _search.value = _search.value.copy(playlistView = view.copy(loading = true))
        searchJob?.cancel()
        searchJob = scope.launch {
            try {
                val r = withContext(io) { c.playlistItems(p.id, token) }
                val cur = _search.value.playlistView ?: return@launch
                if (cur.playlist?.id != p.id) return@launch
                _search.value = _search.value.copy(
                    playlistView = cur.copy(
                        tracks = (cur.tracks + r.tracks).distinctBy { it.key },
                        nextPageToken = r.nextPageToken,
                        loading = false,
                        message = r.message ?: cur.message,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val cur = _search.value.playlistView ?: return@launch
                _search.value = _search.value.copy(playlistView = cur.copy(loading = false, message = "Could not load more playlist songs."))
            }
        }
    }

    fun closePlaylist() {
        _search.value = _search.value.copy(playlistView = null)
    }

    fun openSavedSearch(saved: SavedSearch) {
        searchJob?.cancel()
        _search.value = SearchState(
            query = saved.query,
            loading = false,
            results = saved.tracks,
            message = if (saved.tracks.isEmpty() && saved.playlists.isEmpty()) "This saved search has no results." else null,
            type = SearchType.VIDEOS,
            playlists = saved.playlists,
        )
    }

    fun saveCurrentSearch() {
        val st = _search.value
        val store = history
        if (store == null) {
            _notice.value = "Saved searches are not available."
            return
        }
        if (st.query.isBlank() || (st.results.isEmpty() && st.playlists.isEmpty())) {
            _notice.value = "Nothing to save yet. Search first."
            return
        }
        val saved = store.saveSearch(st.query, st.results, st.playlists)
        _notice.value = "Saved search: " + saved.query
    }

    fun removeSavedSearch(id: String) {
        history?.removeSavedSearch(id)
    }

    // ---- Great Source AI handoff ----

    fun receiveSongRequest(query: String, title: String, autoSave: Boolean) {
        val q = query.trim()
        if (q.isEmpty()) return
        _pendingSongRequest.value = PendingSongRequest(System.nanoTime(), q, title.trim(), autoSave)
        _notice.value = "Song request received from Great Source AI. Unlock Source Music to play it."
    }

    fun retryPendingSongRequest() {
        if (_pendingSongRequest.value != null) processPendingSongRequest()
    }

    /** Researches (search or link), plays, and downloads to offline storage when saving is on. */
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("error", "network", "HANDOFF_SEARCH_FAILED", "A song request from Great Source AI could not be searched (" + e.javaClass.simpleName + ").", "search", "handoff")
                _notice.value = "Could not reach YouTube Music. The song request is kept; try again when online."
            }
        }
    }

    private fun playResolvedSong(tracks: List<Track>, req: PendingSongRequest) {
        _pendingSongRequest.value = null
        play(tracks, 0)
        val chosen = offline.find(tracks[0].key) ?: tracks[0]
        val willDownload = req.autoSave && settings.saveForOffline && extractor != null && !chosen.youtubeVideoId.isNullOrBlank()
        _notice.value = when {
            willDownload -> "Playing from Great Source AI: " + chosen.title + " · Downloading for offline use"
            req.autoSave && !settings.saveForOffline -> "Playing from Great Source AI: " + chosen.title + " · Save for offline is off in Settings."
            else -> "Playing from Great Source AI: " + chosen.title
        }
        if (willDownload) {
            scope.launch { downloadTrack(chosen, announce = true) }
        }
    }

    // ---- Playback (explicit user actions only) ----

    fun play(queue: List<Track>, index: Int) {
        if (queue.isEmpty()) return
        val i = index.coerceIn(0, queue.lastIndex)
        val pick = queue[i]
        val stored = offline.find(pick.key) ?: pick
        val t = stored.copy(
            localPath = stored.localPath?.takeIf { File(it).exists() },
            cloudBacked = stored.cloudBacked,
        )
        val token = ++playToken
        playJob?.cancel()
        if (_now.value.mode == PlaybackMode.NATIVE) engine.stop()
        lastEnded = engine.state.value.endedCount
        val mode = when {
            t.isLocalAudioFile -> PlaybackMode.NATIVE
            t.youtubeVideoId.isNullOrBlank() -> PlaybackMode.NONE
            else -> PlaybackMode.PREPARING
        }
        updateNow(
            NowPlayingState(
                track = t,
                queue = queue.toList(),
                index = i,
                isPlaying = mode != PlaybackMode.NONE,
                positionMs = 0L,
                durationMs = t.durationSec * 1000L,
                mode = mode,
                preparingProgress = -1f,
            ),
        )
        history?.addRecent(t)
        when (mode) {
            PlaybackMode.NATIVE -> {
                startLocalFile(t, token)
                prefetchQueue()
            }
            PlaybackMode.PREPARING -> startStreamOrFallback(t, token)
            PlaybackMode.NONE -> {
                _notice.value = "This track has no playable video id."
                report("warning", "logic", "TRACK_NO_VIDEO_ID", "A selected track had no playable YouTube Music video id.", "now_playing", "play")
            }
            PlaybackMode.IFRAME -> activateIframe(t, "Playing in the official YouTube player.")
        }
    }

    private fun startLocalFile(t: Track, token: Int) {
        val path = t.localPath ?: return
        scope.launch {
            if (token != playToken || _now.value.track?.key != t.key) return@launch
            val file = File(path)
            if (!file.exists()) {
                report("warning", "runtime", "LEGACY_FILE_MISSING", "A saved offline file was missing. Falling back to the audio engine.", "now_playing", "play")
                mutateNow { if (it.track?.key == t.key) it.copy(track = t.copy(localPath = null), mode = PlaybackMode.PREPARING) else it }
                startStreamOrFallback(t.copy(localPath = null), token)
                return@launch
            }
            engine.setVolume(if (ducked) 0.25f else 1f)
            engine.play(file.toURI().toString(), emptyMap())
            if (!_now.value.isPlaying) engine.pause()
        }
    }

    private fun startStreamOrFallback(t: Track, token: Int) {
        val videoId = t.youtubeVideoId
        if (videoId.isNullOrBlank()) {
            updateNow(_now.value.copy(mode = PlaybackMode.NONE, isPlaying = false))
            _notice.value = "This track has no playable video id."
            report("warning", "logic", "TRACK_NO_VIDEO_ID", "A selected track had no playable YouTube Music video id.", "now_playing", "play")
            return
        }
        val ex = extractor
        if (ex == null) {
            activateIframe(t, "Native audio engine is not available. Using the official YouTube player.")
            return
        }
        val cache = File(streamDir, "stream_" + videoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' } + ".m4a")
        if (cache.exists() && cache.length() > 0L) {
            scope.launch {
                if (token != playToken || _now.value.track?.key != t.key) return@launch
                updateNow(_now.value.copy(mode = PlaybackMode.NATIVE, preparingProgress = -1f))
                lastEnded = engine.state.value.endedCount
                engine.setVolume(if (ducked) 0.25f else 1f)
                engine.play(cache.toURI().toString(), emptyMap())
                if (!_now.value.isPlaying) engine.pause()
                prefetchQueue()
            }
            return
        }
        playJob = scope.launch {
            var ok = false
            try {
                withContext(io) {
                    ex.extract(videoId, cache) { p ->
                        scope.launch {
                            if (token == playToken && _now.value.track?.key == t.key && _now.value.mode == PlaybackMode.PREPARING) {
                                mutateNow { it.copy(preparingProgress = p) }
                            }
                        }
                    }
                }
                ok = cache.exists() && cache.length() > 0L
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("warning", "playback", "STREAM_EXTRACT_FAILED", "Native audio was unavailable (" + e.javaClass.simpleName + ").", "now_playing", "stream")
            }
            if (token != playToken || _now.value.track?.key != t.key) return@launch
            if (ok) {
                updateNow(_now.value.copy(mode = PlaybackMode.NATIVE, preparingProgress = -1f))
                lastEnded = engine.state.value.endedCount
                engine.setVolume(if (ducked) 0.25f else 1f)
                engine.play(cache.toURI().toString(), emptyMap())
                if (!_now.value.isPlaying) engine.pause()
                prefetchQueue()
            } else {
                activateIframe(t, "Native audio unavailable. Using the official YouTube player.")
            }
        }
    }

    private fun activateIframe(t: Track, notice: String) {
        val current = _now.value
        if (current.track?.key != t.key) return
        if (t.youtubeVideoId.isNullOrBlank()) {
            updateNow(current.copy(mode = PlaybackMode.NONE, isPlaying = false, preparingProgress = -1f))
            _notice.value = "This track has no playable video id."
            return
        }
        updateNow(current.copy(mode = PlaybackMode.IFRAME, isPlaying = true, preparingProgress = -1f))
        _notice.value = notice
    }

    /** Watches the official YouTube video instead of native audio playback. */
    fun playInIframe() {
        val now = _now.value
        val t = now.track ?: return
        if (t.youtubeVideoId.isNullOrBlank()) {
            _notice.value = "This track has no video to show."
            return
        }
        playToken++
        playJob?.cancel()
        if (now.mode == PlaybackMode.NATIVE) engine.stop()
        lastEnded = engine.state.value.endedCount
        updateNow(now.copy(mode = PlaybackMode.IFRAME, isPlaying = true, preparingProgress = -1f))
        _notice.value = "Playing in the official YouTube player."
    }

    /** Returns from the official video player to native audio for the current track. */
    fun playAudioOnly() {
        val now = _now.value
        val t = now.track ?: return
        if (now.mode != PlaybackMode.IFRAME) return
        val queue = if (now.queue.isEmpty()) listOf(t) else now.queue
        play(queue, now.index.coerceIn(0, queue.lastIndex))
    }

    fun togglePlayPause() {
        val now = _now.value
        if (now.track == null) return
        if (now.isPlaying) pause() else resumeFromSystem()
    }

    fun pause() {
        val now = _now.value
        if (now.track == null || !now.isPlaying) return
        if (now.mode == PlaybackMode.NATIVE) engine.pause()
        updateNow(now.copy(isPlaying = false))
    }

    fun resumeFromSystem() {
        val now = _now.value
        if (now.track == null || now.isPlaying) return
        when (now.mode) {
            PlaybackMode.NATIVE -> {
                engine.resume()
                updateNow(now.copy(isPlaying = true))
            }
            PlaybackMode.IFRAME, PlaybackMode.PREPARING -> updateNow(now.copy(isPlaying = true))
            PlaybackMode.NONE -> Unit
        }
    }

    fun next() {
        val now = _now.value
        if (now.track == null) return
        if (now.index < now.queue.lastIndex) {
            play(now.queue, now.index + 1)
            return
        }
        if (settings.autoRadio) continueRadio() else finishQueue()
    }

    private fun finishQueue() {
        val now = _now.value
        if (now.mode == PlaybackMode.NATIVE) engine.stop()
        updateNow(now.copy(isPlaying = false))
    }

    /** Fetches a similar-song mix and picks a random next song when the queue ends. */
    private fun continueRadio() {
        val now = _now.value
        val t = now.track ?: return
        if (now.radioFetching) return
        val c = catalog
        if (c == null) {
            finishQueue()
            _notice.value = "Queue ended. Add a YouTube Data API key to use auto-radio."
            return
        }
        radioJob?.cancel()
        updateNow(now.copy(radioFetching = true, isPlaying = false))
        val token = playToken
        radioJob = scope.launch {
            val found = try {
                withContext(io) {
                    val first = c.search(t.artist + " radio").tracks
                    if (first.isNotEmpty()) first else c.search(t.title + " mix").tracks
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (token != playToken || _now.value.track?.key != t.key) return@launch
            val cur = _now.value
            val skip = cur.queue.map { it.key }.toSet() + t.key
            val fresh = found.filter { it.key !in skip && !it.youtubeVideoId.isNullOrBlank() }.distinctBy { it.key }
            if (fresh.isEmpty()) {
                updateNow(cur.copy(radioFetching = false, isPlaying = false))
                _notice.value = "No more similar songs found for " + t.title + "."
                return@launch
            }
            val pick = fresh.random()
            val ordered = listOf(pick) + fresh.filter { it.key != pick.key }
            val newQueue = cur.queue + ordered
            updateNow(cur.copy(radioFetching = false))
            _notice.value = "Auto-radio: " + pick.title
            play(newQueue, cur.queue.size)
        }
    }

    fun previous() {
        val now = _now.value
        if (now.track == null) return
        if (now.positionMs > 3_000L || now.index <= 0) seekTo(0L) else play(now.queue, now.index - 1)
    }

    fun seekTo(positionMs: Long) {
        val now = _now.value
        val t = now.track ?: return
        if (t.isLocalAudioFile && now.mode != PlaybackMode.NATIVE) return
        val clamped = positionMs.coerceAtLeast(0L)
        when (now.mode) {
            PlaybackMode.NATIVE -> engine.seekTo(clamped)
            PlaybackMode.IFRAME -> _youTubeSeek.value = clamped
            else -> Unit
        }
        updateNow(now.copy(positionMs = clamped))
    }

    fun consumeYouTubeSeek() { _youTubeSeek.value = null }

    /** Reports from the embedded YouTube player. */
    fun onYouTubeState(playing: Boolean?, ended: Boolean) {
        val now = _now.value
        if (now.track == null || now.mode != PlaybackMode.IFRAME) return
        if (ended) { next(); return }
        if (playing != null && playing != now.isPlaying) updateNow(now.copy(isPlaying = playing))
    }

    fun onYouTubeProgress(positionMs: Long, durationMs: Long) {
        val now = _now.value
        if (now.track == null || now.mode != PlaybackMode.IFRAME) return
        updateNow(now.copy(positionMs = positionMs.coerceAtLeast(0L), durationMs = durationMs.coerceAtLeast(0L)))
    }

    /** Audio-focus ducking for native audio. The WebView player controls its own volume. */
    fun setDucked(duck: Boolean) {
        ducked = duck
        engine.setVolume(if (duck) 0.25f else 1f)
    }

    /**
     * App left the foreground or locked. When Play in background is off, playback pauses.
     * Native audio continues under the foreground service when the setting is on.
     */
    fun onAppBackgrounded(): Boolean {
        val now = _now.value
        if (now.track == null || !now.isPlaying) return false
        if (!settings.playInBackground) {
            pause()
            return true
        }
        return false
    }

    // ---- Queue ----

    fun enqueue(tracks: List<Track>, playNext: Boolean = false) {
        val clean = tracks.filter { !it.youtubeVideoId.isNullOrBlank() }.distinctBy { it.key }
        if (clean.isEmpty()) return
        val now = _now.value
        if (now.track == null) {
            play(clean, 0)
            return
        }
        val existingKeys = now.queue.map { it.key }.toSet() + now.track!!.key
        val additions = clean.filter { it.key !in existingKeys }
        if (additions.isEmpty()) {
            _notice.value = "Those songs are already in the queue."
            return
        }
        val room = (settings.queueLimit - now.queue.size).coerceAtLeast(0)
        val capped = if (playNext) additions.take(if (room == 0) 1 else additions.size) else additions.take(room)
        if (capped.isEmpty()) {
            _notice.value = "Queue limit reached (" + settings.queueLimit + ")."
            return
        }
        val insertAt = if (playNext) (now.index + 1).coerceIn(0, now.queue.size) else now.queue.size
        val list = now.queue.toMutableList()
        list.addAll(insertAt, capped)
        while (list.size > settings.queueLimit && list.lastIndex > now.index) list.removeAt(list.lastIndex)
        updateNow(now.copy(queue = list))
        prefetchQueue()
        _notice.value = (if (playNext) "Playing next: " else "Added to queue: ") + capped.size + " song" + (if (capped.size == 1) "" else "s")
    }

    fun moveInQueue(from: Int, to: Int) {
        val now = _now.value
        if (from !in now.queue.indices) return
        val target = to.coerceIn(0, now.queue.lastIndex)
        if (from == target) return
        val list = now.queue.toMutableList()
        val moved = list.removeAt(from)
        list.add(target, moved)
        var idx = now.index
        if (now.index == from) idx = target
        else if (from < now.index && target >= now.index) idx--
        else if (from > now.index && target <= now.index) idx++
        updateNow(now.copy(queue = list, index = idx))
    }

    fun removeFromQueue(index: Int) {
        val now = _now.value
        if (index !in now.queue.indices) return
        val list = now.queue.toMutableList()
        list.removeAt(index)
        if (index == now.index) {
            if (list.isEmpty()) {
                playToken++
                playJob?.cancel()
                if (now.mode == PlaybackMode.NATIVE) engine.stop()
                updateNow(NowPlayingState(queue = list))
                return
            }
            val nextIndex = index.coerceAtMost(list.lastIndex)
            updateNow(now.copy(queue = list, index = nextIndex))
            play(list, nextIndex)
        } else {
            val idx = if (index < now.index) now.index - 1 else now.index
            updateNow(now.copy(queue = list, index = idx))
        }
    }

    // ---- Saved library and downloads ----

    fun saveForOffline(track: Track) {
        if (!settings.saveForOffline) { _notice.value = Policy.SAVE_OFFLINE_OFF; return }
        downloadTrack(track, announce = true)
    }

    fun saveAllForOffline(tracks: List<Track>) {
        if (!settings.saveForOffline) { _notice.value = Policy.SAVE_OFFLINE_OFF; return }
        if (tracks.isEmpty()) return
        scope.launch {
            for (t in tracks) {
                val existing = offline.find(t.key)?.localPath
                if (existing != null && File(existing).exists()) continue
                downloadTrack(t, announce = true)
            }
        }
    }

    fun downloadTrack(track: Track, announce: Boolean = true) {
        val existing = offline.find(track.key)
        if (existing?.localPath != null && File(existing.localPath!!).exists()) {
            if (announce) _notice.value = "Already saved offline: " + existing.title
            return
        }
        if (!Policy.canSaveToLibrary(track)) {
            if (announce) _notice.value = Policy.YOUTUBE_NOTICE
            return
        }
        val ex = extractor
        if (ex == null) {
            if (announce) _notice.value = "Audio download is not available in this build."
            return
        }
        val videoId = track.youtubeVideoId?.takeIf { it.isNotBlank() }
            ?: YouTubeLink.videoId(track.id)
        if (videoId.isNullOrBlank()) {
            if (announce) _notice.value = "This track has no video id to download."
            return
        }
        if (track.key in _downloading.value) return
        _downloading.value = _downloading.value + track.key
        if (announce) _notice.value = "Downloading: " + track.title
        scope.launch {
            var ok = false
            try {
                val dest = File(offline.directory, "yt_" + videoId + ".m4a")
                withContext(io) {
                    offline.directory.mkdirs()
                    ex.extract(videoId, dest)
                }
                val withPath = track.copy(
                    localPath = dest.absolutePath,
                    artworkUrl = track.artworkUrl ?: "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg",
                )
                offline.save(withPath)
                ok = dest.exists() && dest.length() > 0L
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("warning", "storage", "DOWNLOAD_FAILED", "Offline download failed (" + e.javaClass.simpleName + ").", "saved", "download")
            } finally {
                _downloading.value = _downloading.value - track.key
            }
            if (announce) _notice.value = if (ok) "Saved offline: " + track.title else "Download failed. Check the network and try again."
        }
    }

    private fun prefetchQueue() {
        if (!settings.autoDownloadQueue || !settings.saveForOffline || extractor == null) return
        val now = _now.value
        val upcoming = now.queue.drop(now.index + 1).take(PlaybackSettings.AUTO_DOWNLOAD_NEXT)
        upcoming.forEach { t ->
            val existing = offline.find(t.key)?.localPath
            if ((existing == null || !File(existing).exists()) && !t.youtubeVideoId.isNullOrBlank() && t.key !in _downloading.value) {
                downloadTrack(t, announce = false)
            }
        }
    }

    fun removeOffline(track: Track) {
        offline.remove(track)
        _notice.value = "Removed from saved library: " + track.title
    }

    // ---- AI and room-listen helpers ----

    fun resolveQuery(query: String, onResult: (Track?) -> Unit) {
        val clean = query.trim()
        if (clean.isEmpty()) { onResult(null); return }
        val direct = YouTubeLink.track(clean)
        if (direct != null) { onResult(direct); return }
        val c = catalog
        if (c == null) {
            _notice.value = "Search is not available."
            onResult(null)
            return
        }
        scope.launch {
            val found = try {
                withContext(io) { c.search(clean).tracks.firstOrNull() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (found == null) _notice.value = "No YouTube Music result for: " + clean
            onResult(found)
        }
    }

    fun playQuery(query: String) {
        resolveQuery(query) { t -> if (t != null) play(listOf(t), 0) }
    }

    fun downloadQuery(query: String) {
        resolveQuery(query) { t -> if (t != null) saveForOffline(t) }
    }

    fun playAiOption(option: AiSongOption) = playQuery(option.query.ifBlank { option.title })

    fun downloadAiOptions(options: List<AiSongOption>) {
        if (options.isEmpty()) return
        scope.launch {
            for (opt in options) {
                val query = opt.query.ifBlank { opt.title }
                val direct = YouTubeLink.track(query)
                val found = direct ?: withContext(io) {
                    try { catalog?.search(query)?.tracks?.firstOrNull() } catch (_: Exception) { null }
                }
                if (found != null) downloadTrack(found, announce = true)
            }
        }
    }

    fun saveOptionsToPlaylist(options: List<AiSongOption>) {
        val store = playlists
        if (store == null) { _notice.value = "Playlists are not available."; return }
        if (options.isEmpty()) return
        scope.launch {
            val resolved = ArrayList<Track>()
            for (opt in options) {
                val query = opt.query.ifBlank { opt.title }
                val direct = YouTubeLink.track(query)
                val found = direct ?: withContext(io) {
                    try { catalog?.search(query)?.tracks?.firstOrNull() } catch (_: Exception) { null }
                }
                if (found != null && resolved.none { it.key == found.key }) resolved += found
            }
            if (resolved.isEmpty()) {
                _notice.value = "Could not resolve those songs to YouTube Music."
                return@launch
            }
            val p = store.create("AI picks " + (store.playlists.value.size + 1), resolved)
            _notice.value = "Playlist created: " + p.name + " (" + resolved.size + " songs)"
        }
    }

    fun createPlaylistsFromSuggestions(savedTracks: List<Track>, suggestions: List<AiSuggestedPlaylist>) {
        val store = playlists
        if (store == null) { _notice.value = "Playlists are not available."; return }
        val matched = PlaylistMatcher.match(savedTracks, suggestions)
        if (matched.isEmpty()) {
            _notice.value = "No saved songs matched those playlists."
            return
        }
        matched.forEach { (name, tracks) -> store.create(name, tracks) }
        _notice.value = "Created " + matched.size + " playlist" + (if (matched.size == 1) "" else "s") + " from saved songs."
    }

    fun updateAudioEngine() {
        val ex = extractor
        if (ex == null) { _notice.value = "Audio engine is not available in this build."; return }
        scope.launch {
            _notice.value = "Updating audio engine…"
            _notice.value = try {
                withContext(io) { ex.update() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Audio engine update failed. Check the network and try again."
            }
        }
    }

    private fun report(severity: String, category: String, code: String, message: String, screen: String, operation: String) {
        reporter?.report(severity = severity, category = category, code = code, message = message, screen = screen, operation = operation)
    }

    fun clearNotice() { _notice.value = null }
    fun showNotice(text: String) { _notice.value = text }

    fun release() {
        playJob?.cancel()
        searchJob?.cancel()
        handoffJob?.cancel()
        radioJob?.cancel()
        updateNow(NowPlayingState())
        engine.release()
    }
}
