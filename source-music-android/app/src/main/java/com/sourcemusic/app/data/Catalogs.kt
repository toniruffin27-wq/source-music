package com.sourcemusic.app.data

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchResult
import com.sourcemusic.app.model.Track
import org.json.JSONObject

/** One search catalog. Source Music ships only the YouTube Music path. */
interface MusicCatalog {
    val source: MusicSource
    fun search(query: String): SearchResult
}

/** YouTube Data API v3 search (10,000 units/day free; each search costs 100 units). Playback is IFrame-only. */
class YouTubeDataApiClient(private val http: HttpGetter, private val apiKey: () -> String) : MusicCatalog {
    override val source = MusicSource.YOUTUBE

    override fun search(query: String): SearchResult {
        // Zero-key path: a pasted YouTube Music link or video id plays in the official IFrame Player.
        YouTubeLink.track(query)?.let { return SearchResult(listOf(it)) }
        val key = apiKey().trim()
        if (key.isEmpty()) return SearchResult(emptyList(), NO_KEY_MESSAGE)
        if (query.isBlank()) return SearchResult(emptyList(), "Type a song, artist or album, or paste a YouTube Music link.")
        return SearchResult(parse(http.get(searchUrl(query, key), emptyMap())))
    }

    companion object {
        const val ENDPOINT = "https://www.googleapis.com/youtube/v3/search"
        const val NO_KEY_MESSAGE =
            "Paste a YouTube Music link or video id to play it here, or add a free YouTube Data API key in Settings to search. YouTube Music controls playback and downloads."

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
                    artist = decodeEntities(sn.optString("channelTitle", "YouTube Music")),
                    artworkUrl = art,
                    youtubeVideoId = videoId,
                )
            }
            return out
        }
    }
}

/** Parses YouTube / YouTube Music links and raw 11-character video ids without any API key. */
object YouTubeLink {
    private val ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val HOSTS = setOf("youtu.be", "www.youtube.com", "youtube.com", "m.youtube.com", "music.youtube.com")

    fun videoId(input: String): String? {
        val s = input.trim()
        if (s.matches(ID)) return s
        val uri = try { java.net.URI(s) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (host !in HOSTS) return null
        if (host == "youtu.be") return uri.path?.trim('/')?.takeIf { it.matches(ID) }
        val raw = uri.rawQuery ?: return null
        return raw.split('&').mapNotNull { part ->
            val pieces = part.split('=', limit = 2)
            if (pieces.size == 2 && pieces[0] == "v") pieces[1] else null
        }.firstOrNull { it.matches(ID) }
    }

    fun track(input: String): Track? {
        val id = videoId(input) ?: return null
        return Track(id = id, source = MusicSource.YOUTUBE, title = "YouTube Music video", artist = "YouTube Music", youtubeVideoId = id)
    }
}
