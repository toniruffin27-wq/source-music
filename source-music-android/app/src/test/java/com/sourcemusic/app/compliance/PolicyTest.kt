package com.sourcemusic.app.compliance

import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.model.MusicSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {
    @Test fun youTubeMusicIsTheOnlySource() {
        assertEquals(listOf(MusicSource.YOUTUBE), MusicSource.entries)
        assertEquals(MusicSource.YOUTUBE, MusicSource.DEFAULT)
        assertEquals("YouTube Music", MusicSource.YOUTUBE.label)
        assertFalse(MusicSource.YOUTUBE.offlineAllowed)
    }

    @Test fun youTubePlayerIsAtLeast200dp() {
        assertEquals(200, Policy.YOUTUBE_MIN_PLAYER_DP)
        assertTrue(Policy.YOUTUBE_PLAYER_DP >= Policy.YOUTUBE_MIN_PLAYER_DP)
        assertTrue(Policy.YOUTUBE_PINNED_PLAYER_DP >= Policy.YOUTUBE_MIN_PLAYER_DP)
    }

    @Test fun youTubeLimitsAreHonestAndBackgroundPauseEnforced() {
        assertFalse(Policy.YOUTUBE_OFFLINE_ALLOWED)
        assertTrue(Policy.YOUTUBE_PAUSE_IN_BACKGROUND)
        assertEquals(Policy.YOUTUBE_NOTICE, MusicSource.YOUTUBE.policyNotice)
        assertEquals("YouTube Music controls downloads; saved items stay in your library.", Policy.YOUTUBE_EMPTY)
        assertEquals("Saved in library (not downloadable)", Policy.SAVED_IN_LIBRARY)
        assertEquals("Save for Offline", Policy.SAVE_FOR_OFFLINE)
        assertEquals("Save for offline is off in Settings.", Policy.SAVE_OFFLINE_OFF)
        assertTrue(Policy.YOUTUBE_NOTICE.contains("YouTube Music controls downloads"))
        assertTrue(Policy.YOUTUBE_NOTICE.contains("no cached downloads"))
    }

    @Test fun savingCreatesLibraryBookmarkAndNeverClaimsDownload() {
        val t = TestFixtures.tracks[0]
        assertTrue(t.canSaveToLibrary)
        assertEquals(Policy.YOUTUBE_NOTICE, Policy.note(t, saved = false))
        assertEquals(Policy.SAVED_IN_LIBRARY, Policy.note(t, saved = true))
        assertEquals(Policy.LEGACY_OFFLINE_NOTE, Policy.note(t.copy(localPath = "/tmp/a.mp3"), saved = true))
    }

    @Test fun embedUsesOfficialIFramePlayerOnly() {
        assertEquals("https://www.youtube.com/embed/abc123?enablejsapi=1&playsinline=1", Policy.youTubeEmbedUrl("abc123"))
        val html = Policy.youTubePlayerHtml("abc123")
        assertTrue(html.contains("https://www.youtube.com/iframe_api"))
        assertTrue(html.contains("https://www.youtube.com/embed/abc123?enablejsapi=1&playsinline=1"))
        assertFalse(html.contains("<script>alert"))
        assertTrue("script tags must close normally", html.contains("</script>"))
        assertFalse(html.contains("<\\/"))
        assertFalse(Policy.youTubePlayerHtml("a\"><script>").contains("\"><script>"))
    }
}
