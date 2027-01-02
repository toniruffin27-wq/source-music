package com.sourcemusic.app.data

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CatalogClientsTest {
    private class RecordingHttp(private val body: String) : HttpGetter {
        val urls = mutableListOf<String>()
        val headers = mutableListOf<Map<String, String>>()
        override fun get(url: String, headers: Map<String, String>): String { urls += url; this.headers += headers; return body }
    }

    @Test fun youTubeSearchUrlMatchesDataApiV3() {
        assertEquals(
            "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoCategoryId=10&maxResults=20&q=lofi+beats&key=K1",
            YouTubeDataApiClient.searchUrl("lofi beats", "K1"),
        )
        assertEquals(
            "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoCategoryId=10&maxResults=20&q=lofi+beats&pageToken=NEXT&key=K1",
            YouTubeDataApiClient.searchUrl("lofi beats", "K1", "NEXT"),
        )
        assertTrue(YouTubeDataApiClient.playlistSearchUrl("chill", "K").contains("type=playlist"))
        assertTrue(YouTubeDataApiClient.playlistItemsUrl("PL1", "K", "P2").contains("playlistId=PL1"))
        assertTrue(YouTubeDataApiClient.playlistItemsUrl("PL1", "K", "P2").contains("pageToken=P2"))
    }

    @Test fun youTubeParsesVideosWithoutStreamUrls() {
        val json = """{"items":[{"id":{"kind":"youtube#video","videoId":"vid1"},"snippet":{"title":"Song &amp; Dance","channelTitle":"Chan","thumbnails":{"high":{"url":"https://i.ytimg.com/vi/vid1/hq.jpg"}}}},{"id":{"kind":"youtube#channel"}}],"nextPageToken":"PAGE2"}"""
        val http = RecordingHttp(json)
        val r = YouTubeDataApiClient(http) { "KEY" }.search("song")
        assertEquals(1, r.tracks.size)
        assertEquals("PAGE2", r.nextPageToken)
        val t = r.tracks[0]
        assertEquals(MusicSource.YOUTUBE, t.source)
        assertEquals("vid1", t.youtubeVideoId)
        assertEquals("Song & Dance", t.title)
        assertEquals("Chan", t.artist)
        assertNull(t.localPath)
        assertTrue(http.urls[0].contains("key=KEY"))
    }

    @Test fun missingArtworkFallsBackToYouTubeMusicThumbnail() {
        val json = """{"items":[{"id":{"videoId":"vid1"},"snippet":{"title":"Song","channelTitle":"Chan"}}]}"""
        val r = YouTubeDataApiClient(RecordingHttp(json)) { "KEY" }.search("song")
        assertEquals("https://i.ytimg.com/vi/vid1/hqdefault.jpg", r.tracks.single().artworkUrl)
    }

    @Test fun parsesPlaylistSearchAndPlaylistItemsWithDuration() {
        val listJson = """{"items":[{"id":{"playlistId":"PL1"},"snippet":{"title":"Chill Mix","channelTitle":"Kate","thumbnails":{"high":{"url":"https://i.ytimg.com/pl.jpg"}}}}],"nextPageToken":"N1"}"""
        val search = YouTubeDataApiClient(RecordingHttp(listJson)) { "KEY" }.searchPage("chill", null, SearchType.PLAYLISTS)
        assertEquals(1, search.playlists.size)
        assertEquals("PL1", search.playlists.single().id)
        assertEquals("Chill Mix", search.playlists.single().title)
        assertEquals("N1", search.nextPageToken)

        val itemsJson = """{"items":[{"snippet":{"title":"Song A","videoOwnerChannelTitle":"Artist A","resourceId":{"videoId":"abcdefghijk"},"thumbnails":{"default":{"url":"https://i.ytimg.com/a.jpg"}}},"contentDetails":{"duration":"PT1H2M3S"}}],"nextPageToken":"N2"}"""
        val http = RecordingHttp(itemsJson)
        val items = YouTubeDataApiClient(http) { "KEY" }.playlistItems("PL1")
        assertEquals(1, items.tracks.size)
        assertEquals("abcdefghijk", items.tracks.single().youtubeVideoId)
        assertEquals("Artist A", items.tracks.single().artist)
        assertEquals(3723, items.tracks.single().durationSec)
        assertEquals("N2", items.nextPageToken)
        assertTrue(http.urls.single().contains("playlistItems"))
    }

    @Test fun noKeyReturnsClearMessageWithoutNetwork() {
        val http = RecordingHttp("{}")
        val r = YouTubeDataApiClient(http) { " " }.search("x")
        assertTrue(r.tracks.isEmpty())
        assertTrue(r.message!!.startsWith("Paste a YouTube Music link"))
        assertTrue("no network call without a key", http.urls.isEmpty())
    }

    @Test fun pastedYouTubeMusicLinkPlaysWithoutAnyApiKey() {
        val http = RecordingHttp("{}")
        val client = YouTubeDataApiClient(http) { "" }
        for (link in listOf(
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RD",
            "https://youtu.be/dQw4w9WgXcQ",
            "dQw4w9WgXcQ",
        )) {
            val r = client.search(link)
            assertTrue(link, r.tracks.size == 1)
            assertEquals("dQw4w9WgXcQ", r.tracks[0].youtubeVideoId)
            assertEquals(MusicSource.YOUTUBE, r.tracks[0].source)
            assertNotNull(r.tracks[0].artworkUrl)
        }
        assertNull(YouTubeLink.videoId("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(http.urls.isEmpty())
    }

    @Test fun blankQueryWithKeyDoesNotCallNetwork() {
        val http = RecordingHttp("{}")
        val r = YouTubeDataApiClient(http) { "KEY" }.search("  ")
        assertTrue(r.tracks.isEmpty())
        assertEquals("Type a song, artist or album, or paste a YouTube Music link.", r.message)
        assertTrue(http.urls.isEmpty())
    }

    @Test fun httpGetterRetries403OnceAndRejectsRemoteCleartext() {
        var calls = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val req = chain.request()
            val code = if (calls == 1) 403 else 200
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .body("ok".toResponseBody("text/plain".toMediaType())).build()
        }.build()
        assertEquals("ok", OkHttpGetter(client).get("https://example.com/search", emptyMap()))
        assertEquals(2, calls)

        for (u in listOf("http://example.com/a", "http://10.0.0.2/a")) {
            try { requireSecureUrl(u); throw AssertionError("should reject " + u) } catch (_: IOException) { /* expected */ }
        }
        requireSecureUrl("https://api.github.com/repos/toniruffin27-wq/Source-Hub/issues")
        requireSecureUrl("http://127.0.0.1:11434/api/tags")
        requireSecureUrl("http://localhost:8080/health")
    }
}
