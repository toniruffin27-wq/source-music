package com.sourcemusic.app.data

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.model.YouTubePlaylist
import org.json.JSONArray
import org.json.JSONObject

/** Shared JSON mapping for local stores and cloud backups. Unknown fields are ignored. */
object TrackJson {
    fun trackToJson(t: Track): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("source", t.source.name)
        put("title", t.title)
        put("artist", t.artist)
        put("artworkUrl", t.artworkUrl ?: "")
        put("durationSec", t.durationSec)
        put("youtubeVideoId", t.youtubeVideoId ?: "")
        put("localPath", t.localPath ?: "")
        put("cloudBacked", t.cloudBacked)
    }

    /** Cloud copies never include local file paths. */
    fun trackToCloudJson(t: Track): JSONObject = trackToJson(t).apply {
        remove("localPath")
        remove("cloudBacked")
    }

    fun trackFromJson(o: JSONObject?): Track? {
        if (o == null) return null
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val source = try {
            MusicSource.valueOf(o.optString("source", MusicSource.YOUTUBE.name))
        } catch (_: Exception) {
            MusicSource.YOUTUBE
        }
        val videoId = o.optString("youtubeVideoId").takeIf { it.isNotBlank() } ?: id
        return Track(
            id = id,
            source = source,
            title = o.optString("title", "Untitled").ifBlank { "Untitled" },
            artist = o.optString("artist", "YouTube Music").ifBlank { "YouTube Music" },
            artworkUrl = o.optString("artworkUrl").takeIf { it.isNotBlank() },
            durationSec = o.optInt("durationSec", 0),
            youtubeVideoId = videoId,
            localPath = o.optString("localPath").takeIf { it.isNotBlank() },
            cloudBacked = o.optBoolean("cloudBacked", false),
        )
    }

    fun tracksToJson(list: List<Track>): JSONArray = JSONArray().apply {
        list.forEach { put(trackToJson(it)) }
    }

    fun tracksToCloudJson(list: List<Track>): JSONArray = JSONArray().apply {
        list.forEach { put(trackToCloudJson(it)) }
    }

    fun tracksFromJson(arr: JSONArray?): List<Track> {
        if (arr == null) return emptyList()
        val out = ArrayList<Track>()
        for (i in 0 until arr.length()) out += trackFromJson(arr.optJSONObject(i)) ?: continue
        return out.distinctBy { it.key }
    }

    fun playlistToJson(p: YouTubePlaylist): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("title", p.title)
        put("artist", p.artist)
        put("artworkUrl", p.artworkUrl ?: "")
        put("itemCount", p.itemCount)
    }

    fun playlistFromJson(o: JSONObject?): YouTubePlaylist? {
        if (o == null) return null
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        return YouTubePlaylist(
            id = id,
            title = o.optString("title", "Playlist").ifBlank { "Playlist" },
            artist = o.optString("artist", "YouTube Music").ifBlank { "YouTube Music" },
            artworkUrl = o.optString("artworkUrl").takeIf { it.isNotBlank() },
            itemCount = o.optInt("itemCount", 0),
        )
    }

    fun playlistsToJson(list: List<YouTubePlaylist>): JSONArray = JSONArray().apply {
        list.forEach { put(playlistToJson(it)) }
    }

    fun playlistsFromJson(arr: JSONArray?): List<YouTubePlaylist> {
        if (arr == null) return emptyList()
        val out = ArrayList<YouTubePlaylist>()
        for (i in 0 until arr.length()) out += playlistFromJson(arr.optJSONObject(i)) ?: continue
        return out.distinctBy { it.id }
    }
}
