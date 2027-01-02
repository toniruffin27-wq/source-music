package com.sourcemusic.app.cloud

import com.sourcemusic.app.data.HttpGetter
import com.sourcemusic.app.data.HttpPoster
import com.sourcemusic.app.data.TrackJson
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.model.YouTubePlaylist
import com.sourcemusic.app.offline.HistoryStore
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.offline.Playlist
import com.sourcemusic.app.offline.PlaylistStore
import com.sourcemusic.app.offline.SavedSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Portable library snapshot. Audio files stay on the device; metadata, playlists and history sync. */
data class LibrarySnapshot(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val recent: List<Track> = emptyList(),
    val savedSearches: List<SavedSearch> = emptyList(),
) {
    fun toJson(): String = JSONObject().apply {
        put("version", version)
        put("exportedAt", exportedAt)
        put("tracks", TrackJson.tracksToCloudJson(tracks))
        put("playlists", JSONArray().apply {
            playlists.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("updatedAt", p.updatedAt)
                    put("tracks", TrackJson.tracksToCloudJson(p.tracks))
                })
            }
        })
        put("recent", TrackJson.tracksToCloudJson(recent))
        put("savedSearches", JSONArray().apply {
            savedSearches.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("query", s.query)
                    put("savedAt", s.savedAt)
                    put("tracks", TrackJson.tracksToCloudJson(s.tracks))
                    put("playlists", TrackJson.playlistsToJson(s.playlists))
                })
            }
        })
    }.toString()

    companion object {
        fun fromJson(text: String): LibrarySnapshot {
            val root = JSONObject(text)
            val playlists = ArrayList<Playlist>()
            root.optJSONArray("playlists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    playlists += Playlist(
                        id = id,
                        name = o.optString("name", "Playlist").ifBlank { "Playlist" },
                        tracks = TrackJson.tracksFromJson(o.optJSONArray("tracks")),
                        updatedAt = o.optLong("updatedAt", 0L),
                    )
                }
            }
            val searches = ArrayList<SavedSearch>()
            root.optJSONArray("savedSearches")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    searches += SavedSearch(
                        id = id,
                        query = o.optString("query", ""),
                        tracks = TrackJson.tracksFromJson(o.optJSONArray("tracks")),
                        playlists = TrackJson.playlistsFromJson(o.optJSONArray("playlists")),
                        savedAt = o.optLong("savedAt", 0L),
                    )
                }
            }
            return LibrarySnapshot(
                version = root.optInt("version", 1),
                exportedAt = root.optLong("exportedAt", 0L),
                tracks = TrackJson.tracksFromJson(root.optJSONArray("tracks")),
                playlists = playlists,
                recent = TrackJson.tracksFromJson(root.optJSONArray("recent")),
                savedSearches = searches,
            )
        }
    }
}

/** Talks to the small Source Music backup Worker. The backup code travels only in a request header. */
class CloudBackupClient(
    private val http: HttpPoster,
    private val getter: HttpGetter,
) {
    fun upload(baseUrl: String, backupCode: String, snapshot: LibrarySnapshot) {
        val url = backupUrl(baseUrl)
        val headers = mapOf(
            "Content-Type" to "application/json; charset=utf-8",
            "X-Backup-Key" to backupCode,
        )
        val r = http.post(url, headers, snapshot.toJson())
        if (r.code !in 200..299) throw IOException("HTTP " + r.code)
    }

    fun download(baseUrl: String, backupCode: String): LibrarySnapshot {
        val url = backupUrl(baseUrl)
        val body = getter.get(url, mapOf("X-Backup-Key" to backupCode))
        return LibrarySnapshot.fromJson(body)
    }

    private fun backupUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        if (clean.isEmpty()) throw IOException("Backup URL is empty")
        return clean + "/backup"
    }
}

data class BackupState(
    val busy: Boolean = false,
    val message: String? = null,
    val lastBackupAt: Long = 0L,
)

/** Device library and cloud backup orchestration. Audio stays in device storage. */
class BackupManager(
    private val offline: OfflineLibrary,
    private val playlists: PlaylistStore,
    private val history: HistoryStore,
    private val client: CloudBackupClient,
    private val config: () -> Pair<String, String>,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _state = MutableStateFlow(BackupState())
    val state: StateFlow<BackupState> = _state

    fun backup() {
        if (_state.value.busy) return
        val (url, code) = config()
        if (url.isBlank() || code.trim().length < 12) {
            _state.value = _state.value.copy(message = "Add a cloud backup URL and a backup code of at least 12 characters in Settings.")
            return
        }
        _state.value = _state.value.copy(busy = true, message = "Backing up library metadata…")
        scope.launch {
            try {
                val snapshot = withContext(io) {
                    LibrarySnapshot(
                        exportedAt = clock(),
                        tracks = offline.tracks.value,
                        playlists = playlists.playlists.value,
                        recent = history.recent.value,
                        savedSearches = history.savedSearches.value,
                    )
                }
                withContext(io) { client.upload(url, code.trim(), snapshot) }
                offline.markCloudBacked(snapshot.tracks.map { it.key }.toSet())
                _state.value = BackupState(
                    busy = false,
                    message = "Cloud backup complete: " + snapshot.tracks.valueCount() + " tracks, " + snapshot.playlists.size + " playlists.",
                    lastBackupAt = clock(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false, message = friendlyError(e, "Backup failed"))
            }
        }
    }

    fun restore() {
        if (_state.value.busy) return
        val (url, code) = config()
        if (url.isBlank() || code.trim().length < 12) {
            _state.value = _state.value.copy(message = "Add a cloud backup URL and a backup code of at least 12 characters in Settings.")
            return
        }
        _state.value = _state.value.copy(busy = true, message = "Restoring library metadata…")
        scope.launch {
            try {
                val snapshot = withContext(io) { client.download(url, code.trim()) }
                val added = withContext(io) {
                    val addedTracks = offline.importTracks(snapshot.tracks)
                    playlists.mergeFromBackup(snapshot.playlists)
                    history.restore(snapshot.recent, snapshot.savedSearches)
                    addedTracks
                }
                _state.value = BackupState(
                    busy = false,
                    message = "Restored " + snapshot.tracks.size + " tracks (" + added + " new), " + snapshot.playlists.size + " playlists and saved searches. Audio files are not included in cloud backups; save tracks again on this device.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false, message = friendlyError(e, "Restore failed"))
            }
        }
    }

    private fun friendlyError(e: Exception, prefix: String): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("HTTP 404") -> prefix + ": no backup found for that code."
            m.contains("HTTPS required") -> prefix + ": the backup URL must use HTTPS."
            m.contains("HTTP ") -> prefix + " (" + m + "). Try again."
            else -> prefix + ". Check the URL, backup code and network."
        }
    }

    private fun List<Track>.valueCount(): Int = size
}
