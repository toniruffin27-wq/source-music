package com.sourcemusic.app.offline

import com.sourcemusic.app.data.TrackJson
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.model.YouTubePlaylist
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SavedSearch(
    val id: String,
    val query: String,
    val tracks: List<Track> = emptyList(),
    val playlists: List<YouTubePlaylist> = emptyList(),
    val savedAt: Long = System.currentTimeMillis(),
)

/** Recent plays and saved search results in app-private storage. */
class HistoryStore(directory: File) {
    private val file = File(directory, "history.json")
    private val _recent = MutableStateFlow<List<Track>>(emptyList())
    private val _savedSearches = MutableStateFlow<List<SavedSearch>>(emptyList())
    val recent: StateFlow<List<Track>> = _recent
    val savedSearches: StateFlow<List<SavedSearch>> = _savedSearches

    init { load() }

    @Synchronized
    fun addRecent(track: Track) {
        _recent.value = (listOf(track.copy(localPath = null)) + _recent.value.filterNot { it.key == track.key }).take(MAX_RECENT)
        persist()
    }

    @Synchronized
    fun clearRecent() {
        _recent.value = emptyList()
        persist()
    }

    @Synchronized
    fun saveSearch(query: String, tracks: List<Track>, playlists: List<YouTubePlaylist>): SavedSearch {
        val clean = query.trim()
        val existing = _savedSearches.value.firstOrNull { it.query.equals(clean, ignoreCase = true) }
        val saved = SavedSearch(
            id = existing?.id ?: UUID.randomUUID().toString(),
            query = clean,
            tracks = tracks.take(50),
            playlists = playlists.take(50),
            savedAt = System.currentTimeMillis(),
        )
        _savedSearches.value = (listOf(saved) + _savedSearches.value.filterNot { it.id == saved.id }).take(MAX_SAVED_SEARCHES)
        persist()
        return saved
    }

    @Synchronized
    fun removeSavedSearch(id: String) {
        _savedSearches.value = _savedSearches.value.filterNot { it.id == id }
        persist()
    }

    @Synchronized
    fun restore(recent: List<Track>, savedSearches: List<SavedSearch>) {
        val mergedRecent = (recent + _recent.value).distinctBy { it.key }.take(MAX_RECENT)
        val byId = _savedSearches.value.associateBy { it.id }.toMutableMap()
        savedSearches.forEach { byId[it.id] = it }
        _recent.value = mergedRecent
        _savedSearches.value = byId.values.sortedByDescending { it.savedAt }.take(MAX_SAVED_SEARCHES)
        persist()
    }

    private fun persist() {
        file.parentFile?.mkdirs()
        val root = JSONObject().apply {
            put("recent", TrackJson.tracksToCloudJson(_recent.value))
            put("savedSearches", JSONArray().apply {
                _savedSearches.value.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("query", s.query)
                        put("savedAt", s.savedAt)
                        put("tracks", TrackJson.tracksToCloudJson(s.tracks))
                        put("playlists", TrackJson.playlistsToJson(s.playlists))
                    })
                }
            })
        }
        file.writeText(root.toString())
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText())
            _recent.value = TrackJson.tracksFromJson(root.optJSONArray("recent")).take(MAX_RECENT)
            val arr = root.optJSONArray("savedSearches") ?: JSONArray()
            val out = ArrayList<SavedSearch>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                out += SavedSearch(
                    id = id,
                    query = o.optString("query", ""),
                    tracks = TrackJson.tracksFromJson(o.optJSONArray("tracks")),
                    playlists = TrackJson.playlistsFromJson(o.optJSONArray("playlists")),
                    savedAt = o.optLong("savedAt", 0L),
                )
            }
            _savedSearches.value = out.sortedByDescending { it.savedAt }.take(MAX_SAVED_SEARCHES)
        } catch (_: Exception) {
            _recent.value = emptyList()
            _savedSearches.value = emptyList()
        }
    }

    companion object {
        const val MAX_RECENT = 50
        const val MAX_SAVED_SEARCHES = 20
    }
}
