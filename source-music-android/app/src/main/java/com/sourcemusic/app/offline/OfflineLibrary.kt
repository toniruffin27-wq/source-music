package com.sourcemusic.app.offline

import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

fun interface Downloader {
    @Throws(IOException::class)
    fun download(url: String, dest: File)
}

/**
 * Offline Library for Jamendo tracks whose artist allowed downloads. Files live in app-private storage
 * (no backup, no device transfer, not readable by other apps). YouTube and SoundCloud are always refused.
 */
class OfflineLibrary(private val dir: File, private val downloader: Downloader) {
    private val index = File(dir, "library.json")
    private val _tracks = MutableStateFlow(load())
    val tracks: StateFlow<List<Track>> = _tracks

    fun find(key: String): Track? = _tracks.value.firstOrNull { it.key == key }
    fun isSaved(t: Track): Boolean = find(t.key) != null

    @Synchronized
    @Throws(IOException::class)
    fun save(t: Track): Track {
        Policy.offlineRefusal(t)?.let { throw IllegalArgumentException(it) }
        find(t.key)?.let { return it }
        dir.mkdirs()
        val safe = t.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        val file = File(dir, "jamendo_" + safe + ".mp3")
        val part = File(dir, file.name + ".part")
        part.delete()
        downloader.download(t.downloadUrl!!, part)
        if (part.length() <= 0L) { part.delete(); throw IOException("Download was empty") }
        file.delete()
        if (!part.renameTo(file)) throw IOException("Could not store the offline file")
        val saved = t.copy(localPath = file.absolutePath)
        _tracks.value = _tracks.value + saved
        persist()
        return saved
    }

    @Synchronized
    fun remove(t: Track) {
        val existing = find(t.key) ?: return
        existing.localPath?.let { File(it).delete() }
        _tracks.value = _tracks.value.filterNot { it.key == t.key }
        persist()
    }

    private fun persist() {
        dir.mkdirs()
        val arr = JSONArray()
        _tracks.value.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id); put("title", t.title); put("artist", t.artist)
                put("artworkUrl", t.artworkUrl ?: ""); put("durationSec", t.durationSec)
                put("downloadUrl", t.downloadUrl ?: ""); put("localPath", t.localPath ?: ""); put("isDemo", t.isDemo)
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
                val path = o.optString("localPath")
                if (path.isEmpty() || !File(path).exists()) return@mapNotNull null
                Track(
                    id = o.optString("id"), source = MusicSource.JAMENDO,
                    title = o.optString("title"), artist = o.optString("artist"),
                    artworkUrl = o.optString("artworkUrl").ifEmpty { null }, durationSec = o.optInt("durationSec"),
                    downloadUrl = o.optString("downloadUrl").ifEmpty { null }, downloadAllowed = true,
                    isDemo = o.optBoolean("isDemo"), localPath = path,
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
