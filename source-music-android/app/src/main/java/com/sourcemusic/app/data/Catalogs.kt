package com.sourcemusic.app.data

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchResult
import com.sourcemusic.app.model.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** One browse/search source. Calls are blocking; callers run them off the main thread. */
interface MusicCatalog {
    val source: MusicSource
    fun search(query: String): SearchResult
    /** Final playable form of a track (e.g. a resolved stream URL). */
    fun resolve(track: Track): Track = track
    /** Extra request headers for streaming this source's audio. */
    fun streamHeaders(): Map<String, String> = emptyMap()
}

/** YouTube Data API v3 search (10,000 units/day free; each search costs 100 units). Playback is IFrame-only. */
class YouTubeDataApiClient(private val http: HttpGetter, private val apiKey: () -> String) : MusicCatalog {
    override val source = MusicSource.YOUTUBE

    override fun search(query: String): SearchResult {
        val key = apiKey().trim()
        if (key.isEmpty()) return SearchResult(DemoCatalog.tracks(source), true, DemoCatalog.NO_KEY_YOUTUBE)
        return SearchResult(parse(http.get(searchUrl(query, key), emptyMap())), false)
    }

    companion object {
        const val ENDPOINT = "https://www.googleapis.com/youtube/v3/search"

        fun searchUrl(query: String, key: String): String =
            ENDPOINT + "?part=snippet&type=video&videoCategoryId=10&maxResults=20&q=" + enc(query) + "&key=" + enc(key)

        fun parse(json: String): List<Track> {
            val items = JSONObject(json).optJSONArray("items") ?: return emptyList()
            val out = ArrayList<Track>()
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val videoId = it.optJSONObject("id")?.optString("videoId").orEmpty()
                if (videoId.isEmpty()) continue
                val sn = it.optJSONObject("snippet") ?: JSONObject()
                val thumbs = sn.optJSONObject("thumbnails")
                val art = listOf("high", "medium", "default").firstNotNullOfOrNull { k ->
                    thumbs?.optJSONObject(k)?.optString("url")?.takeIf { u -> u.isNotEmpty() }
                }
                out += Track(
                    id = videoId,
                    source = MusicSource.YOUTUBE,
                    title = decodeEntities(sn.optString("title", "Untitled")),
                    artist = decodeEntities(sn.optString("channelTitle", "YouTube")),
                    artworkUrl = art,
                    youtubeVideoId = videoId,
                )
            }
            return out
        }
    }
}

/** SoundCloud API search + stream (OAuth access token from Settings). Streaming only. */
class SoundCloudApiClient(private val http: HttpGetter, private val token: () -> String) : MusicCatalog {
    override val source = MusicSource.SOUNDCLOUD

    override fun search(query: String): SearchResult {
        val t = token().trim()
        if (t.isEmpty()) return SearchResult(DemoCatalog.tracks(source), true, DemoCatalog.NO_KEY_SOUNDCLOUD)
        return SearchResult(parse(http.get(searchUrl(query), authHeaders(t))), false)
    }

    override fun resolve(track: Track): Track {
        val t = token().trim()
        if (track.isDemo || t.isEmpty()) return track
        return try {
            val streams = JSONObject(http.get(streamsUrl(track.id), authHeaders(t)))
            val url = parseStreamUrl(streams) ?: return track
            track.copy(streamUrl = url)
        } catch (e: Exception) {
            track
        }
    }

    override fun streamHeaders(): Map<String, String> {
        val t = token().trim()
        return if (t.isEmpty()) emptyMap() else authHeaders(t)
    }

    companion object {
        const val ENDPOINT = "https://api.soundcloud.com/tracks"

        fun searchUrl(query: String): String = ENDPOINT + "?q=" + enc(query) + "&limit=20&access=playable"
        fun streamsUrl(id: String): String = ENDPOINT + "/" + enc(id) + "/streams"
        fun authHeaders(token: String): Map<String, String> = mapOf("Authorization" to "OAuth " + token)

        fun parseStreamUrl(o: JSONObject): String? =
            listOf("http_mp3_128_url", "hls_mp3_128_url", "hls_aac_160_url").firstNotNullOfOrNull { k ->
                o.optString(k).takeIf { it.isNotEmpty() }
            }

        fun parse(json: String): List<Track> {
            val trimmed = json.trim()
            val arr: JSONArray = if (trimmed.startsWith("[")) JSONArray(trimmed)
            else JSONObject(trimmed).optJSONArray("collection") ?: JSONArray()
            val out = ArrayList<Track>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.opt("id")?.toString().orEmpty()
                if (id.isEmpty()) continue
                val stream = o.optString("stream_url").takeIf { it.isNotEmpty() } ?: (ENDPOINT + "/" + id + "/stream")
                out += Track(
                    id = id,
                    source = MusicSource.SOUNDCLOUD,
                    title = o.optString("title", "Untitled"),
                    artist = o.optJSONObject("user")?.optString("username").orEmpty().ifEmpty { "SoundCloud" },
                    artworkUrl = o.optString("artwork_url").takeIf { it.isNotEmpty() && it != "null" },
                    durationSec = (o.optLong("duration", 0L) / 1000L).toInt(),
                    streamUrl = stream,
                )
            }
            return out
        }
    }
}

/** Jamendo API v3.0: search + stream + Save for Offline when audiodownload_allowed is true. */
class JamendoApiClient(private val http: HttpGetter, private val clientId: () -> String) : MusicCatalog {
    override val source = MusicSource.JAMENDO

    override fun search(query: String): SearchResult {
        val id = clientId().trim()
        if (id.isEmpty()) return SearchResult(DemoCatalog.tracks(source), true, DemoCatalog.NO_KEY_JAMENDO)
        return SearchResult(parse(http.get(searchUrl(query, id), emptyMap())), false)
    }

    companion object {
        const val ENDPOINT = "https://api.jamendo.com/v3.0/tracks/"

        fun searchUrl(query: String, clientId: String): String =
            ENDPOINT + "?client_id=" + enc(clientId) + "&format=json&limit=20&search=" + enc(query) + "&audioformat=mp32"

        fun parse(json: String): List<Track> {
            val root = JSONObject(json)
            val headers = root.optJSONObject("headers")
            if (headers != null && headers.optString("status") == "failed") {
                throw IOException("Jamendo: " + headers.optString("error_message", "request failed"))
            }
            val arr = root.optJSONArray("results") ?: return emptyList()
            val out = ArrayList<Track>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.opt("id")?.toString().orEmpty()
                if (id.isEmpty()) continue
                val download = o.optString("audiodownload").takeIf { it.isNotEmpty() }
                out += Track(
                    id = id,
                    source = MusicSource.JAMENDO,
                    title = o.optString("name", "Untitled"),
                    artist = o.optString("artist_name", "Jamendo"),
                    artworkUrl = (o.optString("image").ifEmpty { o.optString("album_image") }).takeIf { it.isNotEmpty() },
                    durationSec = o.optInt("duration", 0),
                    streamUrl = o.optString("audio").takeIf { it.isNotEmpty() },
                    downloadUrl = download,
                    downloadAllowed = o.optBoolean("audiodownload_allowed", false),
                )
            }
            return out
        }
    }
}

/** Clearly labelled Demo/Preview tracks so the app and tests work before any key is entered. */
object DemoCatalog {
    const val DEMO_AUDIO = "asset:///sandbox/sandbox_tone.wav"
    const val NO_KEY_YOUTUBE = "Demo/Preview tracks — add your YouTube Data API key in API Keys & Settings for real search."
    const val NO_KEY_SOUNDCLOUD = "Demo/Preview tracks — add your SoundCloud OAuth token in API Keys & Settings for real search."
    const val NO_KEY_JAMENDO = "Demo/Preview tracks — add your Jamendo client_id in API Keys & Settings for real search."

    fun tracks(source: MusicSource): List<Track> = when (source) {
        MusicSource.YOUTUBE -> listOf(
            Track("demo-yt-1", source, "Demo/Preview: Lofi Radio", "Lofi Girl (YouTube)", youtubeVideoId = "jfKfPfyJRdk", isDemo = true),
        )
        MusicSource.SOUNDCLOUD -> listOf(
            Track("demo-sc-1", source, "Demo/Preview: Golden Hour Tone", "Source Music Demo", durationSec = 10, streamUrl = DEMO_AUDIO, isDemo = true),
            Track("demo-sc-2", source, "Demo/Preview: Peach Sky Tone", "Source Music Demo", durationSec = 10, streamUrl = DEMO_AUDIO, isDemo = true),
        )
        MusicSource.JAMENDO -> listOf(
            Track("demo-jm-1", source, "Demo/Preview: Creative Commons Tone", "Source Music Demo", durationSec = 10,
                streamUrl = DEMO_AUDIO, downloadUrl = DEMO_AUDIO, downloadAllowed = true, isDemo = true),
            Track("demo-jm-2", source, "Demo/Preview: Stream-Only Tone", "Source Music Demo", durationSec = 10,
                streamUrl = DEMO_AUDIO, downloadUrl = null, downloadAllowed = false, isDemo = true),
        )
    }
}
