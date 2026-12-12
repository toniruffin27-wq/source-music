package com.sourcemusic.app.data

import com.sourcemusic.app.model.MusicSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertFalse(r.isDemo)
        assertEquals(1, r.tracks.size)
        val t = r.tracks[0]
        assertEquals("vid1", t.youtubeVideoId)
        assertEquals("Song & Dance", t.title)
        assertEquals("Chan", t.artist)
        assertNull(t.streamUrl)
        assertTrue(http.urls[0].contains("key=KEY"))
    }

    @Test fun noKeyFallsBackToLabelledDemoTracks() {
        val http = RecordingHttp("{}")
        for (r in listOf(
            YouTubeDataApiClient(http) { "" }.search("x"),
            SoundCloudApiClient(http) { " " }.search("x"),
            JamendoApiClient(http) { "" }.search("x"),
        )) {
            assertTrue(r.isDemo)
            assertTrue(r.tracks.isNotEmpty())
            assertTrue(r.tracks.all { it.isDemo && it.title.startsWith("Demo/Preview") })
            assertTrue(r.message!!.startsWith("Demo/Preview"))
        }
        assertTrue("no network call without a key", http.urls.isEmpty())
    }

    @Test fun soundCloudSearchSendsOAuthAndParsesCollection() {
        val json = """{"collection":[{"id":123,"title":"Wave","duration":185000,"artwork_url":"https://i1.sndcdn.com/a.jpg","user":{"username":"dj"}}]}"""
        val http = RecordingHttp(json)
        val r = SoundCloudApiClient(http) { "TOKEN" }.search("wave")
        assertEquals("https://api.soundcloud.com/tracks?q=wave&limit=20&access=playable", http.urls[0])
        assertEquals("OAuth TOKEN", http.headers[0]["Authorization"])
        val t = r.tracks.single()
        assertEquals(MusicSource.SOUNDCLOUD, t.source)
        assertEquals(185, t.durationSec)
        assertEquals("dj", t.artist)
        assertEquals("https://api.soundcloud.com/tracks/123/stream", t.streamUrl)
        assertFalse(t.canSaveOffline)
    }

    @Test fun soundCloudParsesPlainArrayAndResolvesStreams() {
        assertEquals(1, SoundCloudApiClient.parse("""[{"id":7,"title":"A","user":{"username":"u"}}]""").size)
        val streams = JSONObject("""{"http_mp3_128_url":"https://cf-media.sndcdn.com/x.mp3","hls_mp3_128_url":"https://h/x.m3u8"}""")
        assertEquals("https://cf-media.sndcdn.com/x.mp3", SoundCloudApiClient.parseStreamUrl(streams))
        val http = RecordingHttp(streams.toString())
        val c = SoundCloudApiClient(http) { "T" }
        val t = SoundCloudApiClient.parse("""[{"id":7,"title":"A"}]""")[0]
        assertEquals("https://cf-media.sndcdn.com/x.mp3", c.resolve(t).streamUrl)
        assertEquals("https://api.soundcloud.com/tracks/7/streams", http.urls[0])
    }

    @Test fun jamendoSearchUrlAndParsing() {
        assertEquals(
            "https://api.jamendo.com/v3.0/tracks/?client_id=CID&format=json&limit=20&search=chill+out&audioformat=mp32",
            JamendoApiClient.searchUrl("chill out", "CID"),
        )
        val json = """{"headers":{"status":"success","results_count":2},"results":[
            {"id":"1532771","name":"Free Song","duration":201,"artist_name":"Indie A","image":"https://usercontent.jamendo.com/a.jpg","audio":"https://prod-1.storage.jamendo.com/?trackid=1532771&format=mp32","audiodownload":"https://prod-1.storage.jamendo.com/download/track/1532771/mp32/","audiodownload_allowed":true},
            {"id":"2","name":"Locked","duration":90,"artist_name":"Indie B","image":"","audio":"https://a/2","audiodownload":"https://d/2","audiodownload_allowed":false}]}"""
        val tracks = JamendoApiClient(RecordingHttp(json)) { "CID" }.search("free").tracks
        assertEquals(2, tracks.size)
        assertTrue(tracks[0].canSaveOffline)
        assertEquals(201, tracks[0].durationSec)
        assertEquals("Indie A", tracks[0].artist)
        assertTrue(tracks[0].streamUrl!!.contains("format=mp32"))
        assertFalse(tracks[1].canSaveOffline)
    }

    @Test(expected = java.io.IOException::class)
    fun jamendoErrorHeaderThrows() {
        JamendoApiClient.parse("""{"headers":{"status":"failed","error_message":"Your credential is not authorized."},"results":[]}""")
    }
}
