package com.sourcemusic.app.offline

import com.sourcemusic.app.data.TrackJson
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Saved library and offline audio storage. Entries with an existing app-private audio file play
 * without a network. Metadata-only bookmarks remain possible and are clearly marked. Legacy files
 * from older app versions are migrated when they can be found.
 */
class OfflineLibrary(val directory: File) {
    private val index = File(directory, "library.json")
    private val _tracks = MutableStateFlow(load())
    val tracks: StateFlow<List<Track>> = _tracks

    fun find(key: String): Track? = _tracks.value.firstOrNull { it.key == key }
    fun isSaved(t: Track): Boolean = find(t.key) != null

    /**
     * Saves or updates a track. An existing local file is kept unless the new track supplies an
     * existing file path. A track without a local file stays a library bookmark.
     */
    @Synchronized
    @Throws(IOException::class)
    fun save(t: Track): Track {
        val existing = find(t.key)
        val existingPath = existing?.localPath?.takeIf { File(it).exists() }
        val newPath = t.localPath?.takeIf { File(it).exists() }
        val validPath = newPath ?: existingPath
        if (existing != null && validPath == existingPath && t.cloudBacked == existing.cloudBacked) return existing
        directory.mkdirs()
        val saved = t.copy(
            source = MusicSource.YOUTUBE,
            localPath = validPath,
            cloudBacked = existing?.cloudBacked ?: t.cloudBacked,
        )
        _tracks.value = if (existing != null) _tracks.value.map { if (it.key == saved.key) saved else it } else _tracks.value + saved
        persist()
        return saved
    }

    @Synchronized
    fun markCloudBacked(keys: Set<String>) {
        if (keys.isEmpty()) return
        var changed = false
        val next = _tracks.value.map { t ->
            if (t.key in keys && !t.cloudBacked) { changed = true; t.copy(cloudBacked = true) } else t
        }
        if (!changed) return
        _tracks.value = next
        try { persist() } catch (_: IOException) { }
    }

    /** Merges restored tracks. Local paths from a backup are ignored unless the file exists here. */
    @Synchronized
    fun importTracks(incoming: List<Track>): Int {
        if (incoming.isEmpty()) return 0
        val existing = _tracks.value.associateBy { it.key }.toMutableMap()
        var added = 0
        for (t in incoming) {
            val old = existing[t.key]
            val path = t.localPath?.takeIf { File(it).exists() } ?: old?.localPath?.takeIf { File(it).exists() }
            val merged = t.copy(localPath = path, cloudBacked = old?.cloudBacked ?: t.cloudBacked)
            if (old == null) added++
            existing[t.key] = merged
        }
        _tracks.value = existing.values.toList()
        try { persist() } catch (_: IOException) { }
        return added
    }

    @Synchronized
    fun remove(t: Track) {
        val existing = find(t.key) ?: return
        existing.localPath?.let { runCatching { File(it).delete() } }
        _tracks.value = _tracks.value.filterNot { it.key == t.key }
        try { persist() } catch (_: IOException) { /* keep UI responsive; remaining items stay visible */ }
    }

    fun deviceBytes(): Long = _tracks.value.sumOf { t ->
        t.localPath?.let { path -> runCatching { File(path).length() }.getOrDefault(0L) } ?: 0L
    }

    /**
     * Migrates audio files left by older builds in app-private or app-specific legacy folders.
     * Returns the number of files added to the library.
     */
    @Synchronized
    fun migrateLegacyFolders(legacyDirs: List<File>): Int {
        val knownPaths = _tracks.value.mapNotNull { it.localPath }.toSet()
        val added = ArrayList<Track>()
        for (folder in legacyDirs) {
            val files = try { folder.listFiles()?.toList().orEmpty() } catch (_: Exception) { emptyList() }
            for (f in files) {
                if (!f.isFile || f.extension.lowercase() !in AUDIO_EXTS) continue
                if (f.absolutePath in knownPaths) continue
                val stem = f.nameWithoutExtension
                val id = Regex("[A-Za-z0-9_-]{11}").findAll(stem).lastOrNull()?.value ?: stem.ifBlank { "legacy-" + f.length() }
                if (_tracks.value.any { it.key == "YOUTUBE:$id" } || added.any { it.key == "YOUTUBE:$id" }) continue
                added += Track(
                    id = id,
                    source = MusicSource.YOUTUBE,
                    title = stem.replace('_', ' ').trim().ifBlank { "Legacy offline audio" },
                    artist = "Legacy offline",
                    youtubeVideoId = id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) },
                    localPath = f.absolutePath,
                )
            }
        }
        if (added.isEmpty()) return 0
        _tracks.value = _tracks.value + added
        try { persist() } catch (_: IOException) { }
        return added.size
    }

    private fun persist() {
        directory.mkdirs()
        val arr = JSONArray()
        _tracks.value.forEach { t -> arr.put(TrackJson.trackToJson(t)) }
        index.writeText(arr.toString())
    }

    private fun load(): List<Track> {
        if (!index.exists()) return emptyList()
        return try {
            val arr = JSONArray(index.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val parsed = TrackJson.trackFromJson(o) ?: return@mapNotNull null
                val path = parsed.localPath?.takeIf { File(it).exists() }
                    ?: findLegacyAudio(directory, parsed.id, parsed.youtubeVideoId)
                parsed.copy(localPath = path)
            }.distinctBy { it.key }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun findLegacyAudio(dir: File, id: String, videoId: String?): String? {
        val files = try { dir.listFiles()?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        val match = files.firstOrNull { f ->
            f.isFile && f.extension.lowercase() in AUDIO_EXTS &&
                (f.name.contains(id) || (videoId != null && videoId.isNotBlank() && f.name.contains(videoId)))
        }
        return match?.absolutePath
    }

    companion object {
        val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "opus", "webm", "ogg", "wav", "flac")
    }
}
