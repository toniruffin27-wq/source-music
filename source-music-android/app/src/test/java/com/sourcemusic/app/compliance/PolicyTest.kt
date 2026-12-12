package com.sourcemusic.app.compliance

import com.sourcemusic.app.data.DemoCatalog
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {
    @Test fun youTubePlayerIsAtLeast200dp() {
        assertEquals(200, Policy.YOUTUBE_MIN_PLAYER_DP)
        assertTrue(Policy.YOUTUBE_PLAYER_DP >= Policy.YOUTUBE_MIN_PLAYER_DP)
        assertTrue(Policy.YOUTUBE_PINNED_PLAYER_DP >= Policy.YOUTUBE_MIN_PLAYER_DP)
    }

    @Test fun youTubeOfflineDisabledAndBackgroundPauseEnforced() {
        assertFalse(Policy.YOUTUBE_OFFLINE_ALLOWED)
        assertFalse(MusicSource.YOUTUBE.offlineAllowed)
        assertTrue(Policy.YOUTUBE_PAUSE_IN_BACKGROUND)
        DemoCatalog.tracks(MusicSource.YOUTUBE).forEach {
            assertFalse(it.canSaveOffline)
            assertNull("YouTube must never carry a raw stream URL", it.streamUrl)
        }
        val forged = Track("x", MusicSource.YOUTUBE, "t", "a", downloadUrl = "https://example.com/a.mp3", downloadAllowed = true)
        assertFalse(forged.canSaveOffline)
        assertEquals(Policy.YOUTUBE_NOTICE, Policy.offlineRefusal(forged))
    }

    @Test fun youTubeNoticeText() {
        assertEquals(
            "YouTube policy: video must stay visible (min 200×200), no background audio, no offline downloads, ads untouched.",
            Policy.YOUTUBE_NOTICE,
        )
    }

    @Test fun soundCloudOfflineDisabled() {
        assertFalse(Policy.SOUNDCLOUD_OFFLINE_ALLOWED)
        assertFalse(MusicSource.SOUNDCLOUD.offlineAllowed)
        val t = Track("1", MusicSource.SOUNDCLOUD, "t", "a", streamUrl = "s", downloadUrl = "d", downloadAllowed = true)
        assertFalse(t.canSaveOffline)
        assertEquals("SoundCloud policy: streaming only — offline downloads disabled.", Policy.offlineRefusal(t))
    }

    @Test fun jamendoEligibilityFollowsAudiodownloadAllowed() {
        val ok = Track("1", MusicSource.JAMENDO, "t", "a", downloadUrl = "https://x/d.mp3", downloadAllowed = true)
        val notAllowed = ok.copy(downloadAllowed = false)
        val noUrl = ok.copy(downloadUrl = null)
        assertTrue(ok.canSaveOffline)
        assertNull(Policy.offlineRefusal(ok))
        assertFalse(notAllowed.canSaveOffline)
        assertFalse(noUrl.canSaveOffline)
        assertEquals("Offline Ready • Indie / Creative Commons", Policy.JAMENDO_BADGE)
    }

    @Test fun embedUsesOfficialIFramePlayerOnly() {
        assertEquals("https://www.youtube.com/embed/abc123?enablejsapi=1&playsinline=1", Policy.youTubeEmbedUrl("abc123"))
        val html = Policy.youTubePlayerHtml("abc123")
        assertTrue(html.contains("https://www.youtube.com/iframe_api"))
        assertTrue(html.contains("https://www.youtube.com/embed/abc123?enablejsapi=1&playsinline=1"))
        assertFalse(html.contains("<script>alert"))
        assertTrue("script tags must close normally", html.contains("</script>"))
        assertFalse(html.contains("<\\/"))
        // Hostile ids are stripped to the YouTube id alphabet
        assertFalse(Policy.youTubePlayerHtml("a\"><script>").contains("\"><script>"))
    }
}
