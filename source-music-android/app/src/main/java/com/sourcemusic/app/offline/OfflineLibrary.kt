package com.sourcemusic.app.offline

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Saved library for YouTube Music tracks. YouTube Music controls downloads, so new saves are bookmarks
 * only and never claim to be downloadable. Existing offline files saved by older app versions are
 * preserved, play from app-private storage, and are removed only on explicit user action.
 */
class OfflineLibrary(private val dir: File) {
    private val index = File(dir, "library.json")
    private val _tracks = MutableStateFlow(load())
    val tracks: StateFlow<List<Track>> = _tracks

    fun find(key: String): Track? = _tracks.value.firstOrNull { it.key == key }
    fun isSaved(t: Track): Boolean = find(t.key) != null

    /** Saves metadata only. No download is attempted and no local file path is set. */
    @Synchronized
    @Throws(IOException::class)
    fun save(t: Track): Track {
        find(t.key)?.let { return it }
        dir.mkdirs()
        val saved = t.copy(localPath = null)
        _tracks.value = _tracks.value + saved
        persist()
        return saved
    }

    @Synchronized
    fun remove(t: Track) {
        val existing = find(t.key) ?: return
        existing.localPath?.let { File(it).delete() }
        _tracks.value = _tracks.value.filterNot { it.key == t.key }
        try { persist() } catch (_: IOException) { /* keep UI responsive; remaining items stay visible */ }
    }

    private fun persist() {
        dir.mkdirs()
        val arr = JSONArray()
        _tracks.value.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id); put("title", t.title); put("artist", t.artist)
                put("artworkUrl", t.artworkUrl ?: ""); put("durationSec", t.durationSec)
                put("youtubeVideoId", t.youtubeVideoId ?: "")
                put("localPath", t.localPath ?: "")
            })
        }
        index.writeText(arr.toString())
    }

    private fun load(): List<Track> {
        if (!index.exists()) return emptyList()
        return try {
            val arr = JSONArray(index.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val path = o.optString("localPath").takeIf { it.isNotBlank() && File(it).exists() }
                Track(
                    id = id,
                    source = MusicSource.YOUTUBE,
                    title = o.optString("title", "Untitled"),
                    artist = o.optString("artist", "YouTube Music"),
                    artworkUrl = o.optString("artworkUrl").ifEmpty { null },
                    durationSec = o.optInt("durationSec", 0),
                    youtubeVideoId = o.optString("youtubeVideoId").ifEmpty { id },
                    localPath = path,
                )
            }.distinctBy { it.key }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
