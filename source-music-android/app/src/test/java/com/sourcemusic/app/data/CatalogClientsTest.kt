package com.sourcemusic.app.data

import com.sourcemusic.app.model.MusicSource
import org.junit.Assert.assertEquals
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
    }

    @Test fun youTubeParsesVideosWithoutStreamUrls() {
        val json = """{"items":[{"id":{"kind":"youtube#video","videoId":"vid1"},"snippet":{"title":"Song &amp; Dance","channelTitle":"Chan","thumbnails":{"high":{"url":"https://i.ytimg.com/vi/vid1/hq.jpg"}}}},{"id":{"kind":"youtube#channel"}}]}"""
        val http = RecordingHttp(json)
        val r = YouTubeDataApiClient(http) { "KEY" }.search("song")
        assertEquals(1, r.tracks.size)
        val t = r.tracks[0]
        assertEquals(MusicSource.YOUTUBE, t.source)
        assertEquals("vid1", t.youtubeVideoId)
        assertEquals("Song & Dance", t.title)
        assertEquals("Chan", t.artist)
        assertNull(t.localPath)
        assertTrue(http.urls[0].contains("key=KEY"))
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

    @Test fun httpGetterRejectsRemoteCleartextAndAllowsLoopback() {
        for (u in listOf("http://example.com/a", "http://10.0.0.2/a")) {
            try { requireSecureUrl(u); throw AssertionError("should reject " + u) } catch (_: IOException) { /* expected */ }
        }
        requireSecureUrl("https://api.github.com/repos/toniruffin27-wq/Source-Hub/issues")
        requireSecureUrl("http://127.0.0.1:11434/api/tags")
        requireSecureUrl("http://localhost:8080/health")
    }
}
