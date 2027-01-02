package com.sourcemusic.app.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomListenTest {
    @Test fun parseFoundSongWithSpotifyArtwork() {
        val json = """{"status":"success","result":{"title":"Golden Hour","artist":"Kate Radio","album":"Sunset","song_link":"https://song.link/x","spotify":{"album":{"images":[{"url":"https://i.scdn.co/image/art"}]}}}}"""
        val outcome = AudDClient.parse(json) as AudDOutcome.Found
        val song = outcome.song
        assertEquals("Golden Hour", song.title)
        assertEquals("Kate Radio", song.artist)
        assertEquals("Sunset", song.album)
        assertEquals("https://i.scdn.co/image/art", song.artworkUrl)
        assertEquals("https://song.link/x", song.songLink)
        assertEquals("Kate Radio Golden Hour", song.query)
    }

    @Test fun parseAppleMusicArtworkTemplateAndNullResult() {
        val json = """{"status":"success","result":{"title":"Song","artist":"Artist","apple_music":{"artwork":{"url":"https://example.com/{w}x{h}.jpg"}}}}"""
        val found = AudDClient.parse(json) as AudDOutcome.Found
        assertEquals("https://example.com/512x512.jpg", found.song.artworkUrl)

        val none = AudDClient.parse("""{"status":"success","result":null}""")
        assertTrue(none is AudDOutcome.NoMatch)
        assertTrue((none as AudDOutcome.NoMatch).message.contains("No match"))
    }

    @Test fun parseAudDErrorAndInvalidJson() {
        val err = AudDClient.parse("""{"status":"error","error":{"message":"Invalid token"}}""")
        assertTrue(err is AudDOutcome.Error)
        assertTrue((err as AudDOutcome.Error).message.contains("Invalid token"))
        val bad = AudDClient.parse("not json")
        assertTrue(bad is AudDOutcome.Error)
    }
}
