package com.sourcemusic.app.offline

import com.sourcemusic.app.data.TrackJson
import com.sourcemusic.app.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Playlist(
    val id: String,
    val name: String,
    val tracks: List<Track> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Local user playlists, saved as JSON in app-private storage. */
class PlaylistStore(directory: File) {
    private val file = File(directory, "playlists.json")
    private val _playlists = MutableStateFlow(load())
    val playlists: StateFlow<List<Playlist>> = _playlists

    fun find(id: String): Playlist? = _playlists.value.firstOrNull { it.id == id }

    @Synchronized
    fun create(name: String, tracks: List<Track> = emptyList()): Playlist {
        val clean = name.trim().ifBlank { "Playlist " + (_playlists.value.size + 1) }
        val p = Playlist(
            id = UUID.randomUUID().toString(),
            name = clean,
            tracks = tracks.distinctBy { it.key },
            updatedAt = System.currentTimeMillis(),
        )
        _playlists.value = _playlists.value + p
        persist()
        return p
    }

    @Synchronized
    fun addTrack(id: String, track: Track) = addTracks(id, listOf(track))

    @Synchronized
    fun addTracks(id: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        _playlists.value = _playlists.value.map { p ->
            if (p.id != id) p else {
                val merged = (p.tracks + tracks).distinctBy { it.key }
                p.copy(tracks = merged, updatedAt = System.currentTimeMillis())
            }
        }
        persist()
    }

    @Synchronized
    fun removeTrack(id: String, key: String) {
        _playlists.value = _playlists.value.map { p ->
            if (p.id != id) p else p.copy(tracks = p.tracks.filterNot { it.key == key }, updatedAt = System.currentTimeMillis())
        }
        persist()
    }

    @Synchronized
    fun delete(id: String) {
        _playlists.value = _playlists.value.filterNot { it.id == id }
        persist()
    }

    @Synchronized
    fun rename(id: String, name: String) {
        val clean = name.trim().ifBlank { return }
        _playlists.value = _playlists.value.map { if (it.id == id) it.copy(name = clean, updatedAt = System.currentTimeMillis()) else it }
        persist()
    }

    @Synchronized
    fun replaceAll(incoming: List<Playlist>) {
        _playlists.value = incoming.distinctBy { it.id }
        persist()
    }

    @Synchronized
    fun mergeFromBackup(incoming: List<Playlist>) {
        if (incoming.isEmpty()) return
        val map = _playlists.value.associateBy { it.id }.toMutableMap()
        incoming.forEach { p -> map[p.id] = p }
        _playlists.value = map.values.toList()
        persist()
    }

    private fun persist() {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        _playlists.value.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("updatedAt", p.updatedAt)
                put("tracks", TrackJson.tracksToJson(p.tracks))
            })
        }
        file.writeText(arr.toString())
    }

    private fun load(): List<Playlist> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Playlist(
                    id = id,
                    name = o.optString("name", "Playlist").ifBlank { "Playlist" },
                    tracks = TrackJson.tracksFromJson(o.optJSONArray("tracks")),
                    updatedAt = o.optLong("updatedAt", 0L),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
