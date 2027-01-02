package com.sourcemusic.app.data

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchResult
import com.sourcemusic.app.model.SearchType
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.model.YouTubePlaylist
import org.json.JSONObject

/** One search catalog. Source Music ships only the YouTube Music path. */
interface MusicCatalog {
    val source: MusicSource
    fun search(query: String): SearchResult

    /** Paged search. Catalogs that do not override this return the simple search result. */
    fun searchPage(query: String, pageToken: String? = null, type: SearchType = SearchType.VIDEOS): SearchResult = search(query)

    /** Loads tracks in a YouTube playlist. */
    fun playlistItems(playlistId: String, pageToken: String? = null): SearchResult =
        SearchResult(message = "Playlist browsing needs a YouTube Data API key.")
}

/**
 * YouTube Data API v3: search, playlist search and playlist items (10,000 units/day free; a search costs 100).
 * Playback uses the native audio engine with the official embedded player as fallback.
 */
class YouTubeDataApiClient(private val http: HttpGetter, private val apiKey: () -> String) : MusicCatalog {
    override val source = MusicSource.YOUTUBE

    override fun search(query: String): SearchResult = searchPage(query, null, SearchType.VIDEOS)

    override fun searchPage(query: String, pageToken: String?, type: SearchType): SearchResult {
        if (type == SearchType.VIDEOS && pageToken == null) {
            YouTubeLink.track(query)?.let { return SearchResult(listOf(it)) }
        }
        val key = apiKey().trim()
        if (key.isEmpty()) return SearchResult(message = NO_KEY_MESSAGE)
        if (query.isBlank()) return SearchResult(message = "Type a song, artist or album, or paste a YouTube Music link.")
        val url = if (type == SearchType.PLAYLISTS) playlistSearchUrl(query, key, pageToken) else searchUrl(query, key, pageToken)
        val body = http.get(url, emptyMap())
        return if (type == SearchType.PLAYLISTS) parsePlaylists(body) else parsePage(body)
    }

    override fun playlistItems(playlistId: String, pageToken: String?): SearchResult {
        val key = apiKey().trim()
        if (key.isEmpty()) return SearchResult(message = NO_KEY_MESSAGE)
        if (playlistId.isBlank()) return SearchResult(message = "Playlist id is missing.")
        return parsePlaylistItems(http.get(playlistItemsUrl(playlistId, key, pageToken), emptyMap()))
    }

    companion object {
        const val ENDPOINT = "https://www.googleapis.com/youtube/v3/search"
        const val PLAYLIST_ITEMS_ENDPOINT = "https://www.googleapis.com/youtube/v3/playlistItems"
        const val NO_KEY_MESSAGE =
            "Paste a YouTube Music link or video id to play it here, or add a free YouTube Data API key in Settings to search or browse playlists."

        fun searchUrl(query: String, key: String, pageToken: String? = null): String =
            ENDPOINT + "?part=snippet&type=video&videoCategoryId=10&maxResults=20&q=" + enc(query) +
                (pageToken?.takeIf { it.isNotBlank() }?.let { "&pageToken=" + enc(it) } ?: "") +
                "&key=" + enc(key)

        fun playlistSearchUrl(query: String, key: String, pageToken: String? = null): String =
            ENDPOINT + "?part=snippet&type=playlist&maxResults=20&q=" + enc(query) +
                (pageToken?.takeIf { it.isNotBlank() }?.let { "&pageToken=" + enc(it) } ?: "") +
                "&key=" + enc(key)

        fun playlistItemsUrl(playlistId: String, key: String, pageToken: String? = null): String =
            PLAYLIST_ITEMS_ENDPOINT + "?part=snippet,contentDetails&maxResults=50&playlistId=" + enc(playlistId) +
                (pageToken?.takeIf { it.isNotBlank() }?.let { "&pageToken=" + enc(it) } ?: "") +
                "&key=" + enc(key)

        fun parse(json: String): List<Track> = parsePage(json).tracks

        fun parsePage(json: String): SearchResult {
            val root = try { JSONObject(json) } catch (_: Exception) { JSONObject() }
            val items = root.optJSONArray("items") ?: return SearchResult()
            val out = ArrayList<Track>()
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val videoId = it.optJSONObject("id")?.optString("videoId").orEmpty()
                if (videoId.isEmpty()) continue
                val sn = it.optJSONObject("snippet") ?: JSONObject()
                out += Track(
                    id = videoId,
                    source = MusicSource.YOUTUBE,
                    title = decodeEntities(sn.optString("title", "Untitled").ifBlank { "Untitled" }),
                    artist = decodeEntities(sn.optString("channelTitle", "YouTube Music").ifBlank { "YouTube Music" }),
                    artworkUrl = artworkFor(videoId, sn),
                    youtubeVideoId = videoId,
                )
            }
            return SearchResult(
                tracks = out.distinctBy { it.key },
                nextPageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() },
            )
        }

        fun parsePlaylists(json: String): SearchResult {
            val root = try { JSONObject(json) } catch (_: Exception) { JSONObject() }
            val items = root.optJSONArray("items") ?: return SearchResult()
            val out = ArrayList<YouTubePlaylist>()
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val id = it.optJSONObject("id")?.optString("playlistId").orEmpty()
                if (id.isEmpty()) continue
                val sn = it.optJSONObject("snippet") ?: JSONObject()
                out += YouTubePlaylist(
                    id = id,
                    title = decodeEntities(sn.optString("title", "Playlist").ifBlank { "Playlist" }),
                    artist = decodeEntities(sn.optString("channelTitle", "YouTube Music").ifBlank { "YouTube Music" }),
                    artworkUrl = artworkFor(null, sn),
                )
            }
            return SearchResult(
                playlists = out.distinctBy { it.id },
                nextPageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() },
            )
        }

        fun parsePlaylistItems(json: String): SearchResult {
            val root = try { JSONObject(json) } catch (_: Exception) { JSONObject() }
            val items = root.optJSONArray("items") ?: return SearchResult()
            val out = ArrayList<Track>()
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val sn = it.optJSONObject("snippet") ?: JSONObject()
                val videoId = sn.optJSONObject("resourceId")?.optString("videoId").orEmpty()
                    .ifBlank { it.optJSONObject("contentDetails")?.optString("videoId").orEmpty() }
                    .ifBlank { it.optJSONObject("id")?.optString("videoId").orEmpty() }
                if (videoId.isEmpty()) continue
                val title = decodeEntities(sn.optString("title", "Untitled").ifBlank { "Untitled" })
                val artist = decodeEntities(
                    sn.optString("videoOwnerChannelTitle").ifBlank { sn.optString("channelTitle", "YouTube Music") }.ifBlank { "YouTube Music" },
                )
                val duration = durationSeconds(it.optJSONObject("contentDetails")?.optString("duration").orEmpty())
                out += Track(
                    id = videoId,
                    source = MusicSource.YOUTUBE,
                    title = title,
                    artist = artist,
                    artworkUrl = artworkFor(videoId, sn),
                    durationSec = duration,
                    youtubeVideoId = videoId,
                )
            }
            return SearchResult(
                tracks = out.distinctBy { it.key },
                nextPageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() },
            )
        }

        private fun artworkFor(videoId: String?, snippet: JSONObject): String? {
            val thumbs = snippet.optJSONObject("thumbnails")
            val fromApi = listOf("high", "medium", "standard", "default").firstNotNullOfOrNull { key ->
                thumbs?.optJSONObject(key)?.optString("url")?.takeIf { it.isNotBlank() }
            }
            if (fromApi != null) return fromApi
            return videoId?.let { "https://i.ytimg.com/vi/" + it + "/hqdefault.jpg" }
        }

        private fun durationSeconds(iso: String): Int {
            if (iso.isBlank()) return 0
            val m = Regex("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?").matchEntire(iso) ?: return 0
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val s = m.groupValues[3].toIntOrNull() ?: 0
            return h * 3600 + min * 60 + s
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
        return Track(
            id = id,
            source = MusicSource.YOUTUBE,
            title = "YouTube Music video",
            artist = "YouTube Music",
            artworkUrl = "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg",
            youtubeVideoId = id,
        )
    }
}
