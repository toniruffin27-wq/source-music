package com.sourcemusic.app.player

import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.FakePlaybackEngine
import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.issue.EcoIssueOutbox
import com.sourcemusic.app.issue.EcoIssueReporter
import com.sourcemusic.app.issue.InMemoryIssueOutboxStore
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import com.sourcemusic.app.settings.PlaybackSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MusicControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.newContainer(
        engine: FakePlaybackEngine,
        dir: File = tmp.newFolder(),
        catalog: TestFixtures.FakeCatalog = TestFixtures.FakeCatalog(),
        reporter: EcoIssueReporter? = null,
        settings: PlaybackSettings = InMemoryPlaybackSettings(),
        extractor: TestFixtures.FakeAudioExtractor? = TestFixtures.FakeAudioExtractor(),
    ): AppContainer = TestFixtures.container(
        dir, engine,
        CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
        StandardTestDispatcher(testScheduler),
        catalog, reporter, settings, extractor,
    )

    @Test fun greatSourceRequestWaitsThenResearchesPlaysAndDownloadsOffline() = runTest {
        val engine = FakePlaybackEngine()
        val c = newContainer(engine).controller
        c.receiveSongRequest("Golden Hour", "Golden Hour", autoSave = true)
        advanceUntilIdle()
        assertTrue("request must wait for unlock/process", c.nowPlaying.value.track == null)
        assertTrue(c.pendingSongRequest.value != null)

        c.processPendingSongRequest(); advanceUntilIdle()
        assertNull(c.pendingSongRequest.value)
        assertEquals("yt1", c.nowPlaying.value.track?.youtubeVideoId)
        assertTrue(c.nowPlaying.value.isPlaying)
        assertEquals(1, c.offline.tracks.value.size)
        val saved = c.offline.tracks.value.single()
        assertEquals("yt1", saved.id)
        assertNotNull("requested song is downloaded for offline use", saved.localPath)
        assertTrue(File(saved.localPath!!).exists())
        assertTrue(engine.played.any { it.startsWith("file:") })
    }

    @Test fun greatSourceRequestAcceptsYouTubeLinkWithoutSearchKey() = runTest {
        val engine = FakePlaybackEngine()
        val c = newContainer(engine).controller
        c.receiveSongRequest("https://music.youtube.com/watch?v=abc12345678", "", autoSave = false)
        c.processPendingSongRequest(); advanceUntilIdle()
        assertEquals("abc12345678", c.nowPlaying.value.track?.youtubeVideoId)
        assertTrue(c.offline.tracks.value.isEmpty())
        assertNull(c.pendingSongRequest.value)
        assertTrue(engine.played.any { it.contains("stream_abc12345678") })
    }

    @Test fun onlyYouTubeMusicCatalogIsUsed() = runTest {
        val c = newContainer(FakePlaybackEngine()).controller
        assertEquals(MusicSource.YOUTUBE, MusicSource.DEFAULT)
        assertEquals("YouTube Music", MusicSource.YOUTUBE.label)
        c.search("golden"); advanceUntilIdle()
        assertEquals(1, c.search.value.results.size)
        assertEquals(MusicSource.YOUTUBE, c.search.value.results[0].source)
    }

    @Test fun playingYouTubeMusicUsesNativeEngineAndOfficialPlayerIsFallback() = runTest {
        val engine = FakePlaybackEngine()
        val c = newContainer(engine).controller
        c.search("golden"); advanceUntilIdle()
        c.play(c.search.value.results, 0); advanceUntilIdle()
        val now = c.nowPlaying.value
        assertTrue(now.isPlaying)
        assertEquals("yt1", now.track?.youtubeVideoId)
        assertEquals(PlaybackMode.NATIVE, now.mode)
        assertTrue(engine.played.single().startsWith("file:"))
        assertEquals(0, engine.stopCount)

        c.playInIframe(); advanceUntilIdle()
        assertTrue(engine.stopCount >= 1)
        assertEquals(PlaybackMode.IFRAME, c.nowPlaying.value.mode)
        assertTrue(c.notice.value!!.contains("official YouTube player"))
        c.onYouTubeProgress(5_000L, 180_000L)
        assertEquals(5_000L, c.nowPlaying.value.positionMs)
    }

    @Test fun extractionFailureFallsBackToOfficialYouTubePlayer() = runTest {
        val engine = FakePlaybackEngine()
        val c = newContainer(engine, extractor = TestFixtures.FakeAudioExtractor(fail = true)).controller
        c.play(TestFixtures.tracks, 0); advanceUntilIdle()
        assertEquals(PlaybackMode.IFRAME, c.nowPlaying.value.mode)
        assertTrue(c.nowPlaying.value.isPlaying)
        assertTrue(c.notice.value!!.contains("official YouTube player"))
        assertTrue(engine.played.isEmpty())
    }

    @Test fun onlyAnExplicitPickChangesTheTrack() = runTest {
        val engine = FakePlaybackEngine()
        val c = newContainer(engine).controller
        c.search("golden"); advanceUntilIdle()
        c.play(c.search.value.results, 0); advanceUntilIdle()
        c.search("peach"); advanceUntilIdle()
        assertEquals("yt1", c.nowPlaying.value.track?.id)
        c.play(c.search.value.results, 0); advanceUntilIdle()
        assertEquals("yt2", c.nowPlaying.value.track?.id)
    }

    @Test fun staleExtractionNeverOverridesNewerSongSwitch() = runTest {
        val engine = FakePlaybackEngine()
        val c = newContainer(engine).controller
        c.play(TestFixtures.tracks, 0)
        c.play(TestFixtures.tracks, 1)
        advanceUntilIdle()
        assertEquals("yt2", c.nowPlaying.value.track?.id)
        assertEquals(PlaybackMode.NATIVE, c.nowPlaying.value.mode)
        assertEquals(1, engine.played.size)
        assertTrue(engine.played.single().contains("stream_yt2"))
    }

    @Test fun backgroundSettingPausesOrKeepsNativeAudioPlaying() = runTest {
        val pausedSettings = InMemoryPlaybackSettings(playInBackground = false)
        val engine = FakePlaybackEngine()
        val c = newContainer(engine, settings = pausedSettings).controller
        c.play(TestFixtures.tracks, 0); advanceUntilIdle()
        assertTrue(c.onAppBackgrounded())
        assertFalse(c.nowPlaying.value.isPlaying)

        val dir = tmp.newFolder()
        TestFixtures.writeLegacyLibrary(dir)
        val legacyEngine = FakePlaybackEngine()
        val legacy = newContainer(legacyEngine, dir).controller
        val legacyTrack = legacy.offline.tracks.value.single()
        legacy.play(listOf(legacyTrack), 0); advanceUntilIdle()
        assertTrue(legacyTrack.isLocalAudioFile)
        assertTrue(legacyEngine.played.single().startsWith("file:"))
        assertFalse("local audio may continue in the background", legacy.onAppBackgrounded())
        assertTrue(legacy.nowPlaying.value.isPlaying)

        legacy.pause(); advanceUntilIdle()
        assertFalse(legacy.nowPlaying.value.isPlaying)
        assertEquals(1, legacyEngine.pauseCount)
        legacy.resumeFromSystem(); advanceUntilIdle()
        assertTrue(legacy.nowPlaying.value.isPlaying)

        legacy.setDucked(true)
        assertEquals(0.25f, legacyEngine.lastVolume)
        legacy.setDucked(false)
        assertEquals(1f, legacyEngine.lastVolume)
    }

    @Test fun playInBackgroundSettingControlsPause() = runTest {
        val settings = InMemoryPlaybackSettings(playInBackground = true)
        val c = newContainer(FakePlaybackEngine(), settings = settings).controller
        c.play(TestFixtures.tracks, 0); advanceUntilIdle()
        assertFalse(c.onAppBackgrounded())
        assertTrue(c.nowPlaying.value.isPlaying)

        settings.playInBackground = false
        assertTrue(c.onAppBackgrounded())
        assertFalse(c.nowPlaying.value.isPlaying)
    }

    @Test fun saveForOfflineSettingOffBlocksSaving() = runTest {
        val settings = InMemoryPlaybackSettings(saveForOffline = false)
        val c = newContainer(FakePlaybackEngine(), settings = settings).controller
        c.play(TestFixtures.tracks, 0); advanceUntilIdle()
        c.saveForOffline(TestFixtures.tracks[0]); advanceUntilIdle()
        assertTrue(c.offline.tracks.value.isEmpty())
        assertEquals(Policy.SAVE_OFFLINE_OFF, c.notice.value)
    }

    @Test fun nextPreviousSeekAndAutoAdvanceFromEmbeddedPlayer() = runTest {
        val engine = FakePlaybackEngine()
        val settings = InMemoryPlaybackSettings(autoRadio = false)
        val c = newContainer(engine, settings = settings).controller
        val q = TestFixtures.tracks
        c.play(q, 0); advanceUntilIdle()
        c.playInIframe()
        c.onYouTubeState(playing = true, ended = false)
        c.onYouTubeProgress(5_000L, 180_000L)
        assertEquals(5_000L, c.nowPlaying.value.positionMs)
        assertEquals(180_000L, c.nowPlaying.value.durationMs)

        c.previous(); advanceUntilIdle()
        assertEquals(0, c.nowPlaying.value.index)
        assertEquals(0L, c.nowPlaying.value.positionMs)

        c.onYouTubeState(playing = null, ended = true); advanceUntilIdle()
        assertEquals(1, c.nowPlaying.value.index)
        assertEquals("yt2", c.nowPlaying.value.track?.id)
        c.next(); advanceUntilIdle()
        assertEquals("yt3", c.nowPlaying.value.track?.id)
        c.next(); advanceUntilIdle()
        assertFalse(c.nowPlaying.value.isPlaying)
    }

    @Test fun missingVideoIdIsReportedWithoutFalsePlayback() = runTest {
        val store = InMemoryIssueOutboxStore()
        val outbox = EcoIssueOutbox(store)
        val reporter = EcoIssueReporter(outbox, { "" }, { _, _, _ -> 201 }, appVersion = "0.4.0", clock = { 1_000_000L }, idFactory = { "evt-1" })
        val c = newContainer(FakePlaybackEngine(), reporter = reporter).controller
        val broken = Track("broken", MusicSource.YOUTUBE, "Broken", "Artist", youtubeVideoId = null)
        c.play(listOf(broken), 0); advanceUntilIdle()
        assertFalse(c.nowPlaying.value.isPlaying)
        assertTrue(c.notice.value!!.contains("no playable video"))
        assertEquals("TRACK_NO_VIDEO_ID", outbox.all().single().event.code)
    }

    @Test fun saveForOfflineDownloadsRealFileAndDeduplicates() = runTest {
        val engine = FakePlaybackEngine()
        val c = newContainer(engine).controller
        c.play(TestFixtures.tracks, 0); advanceUntilIdle()
        c.saveForOffline(TestFixtures.tracks[0]); advanceUntilIdle()
        assertEquals(1, c.offline.tracks.value.size)
        val saved = c.offline.tracks.value.single()
        assertNotNull(saved.localPath)
        assertTrue(File(saved.localPath!!).exists())
        assertEquals("Saved offline: Golden Hour", c.notice.value)
        assertTrue(engine.played.any { it.contains("stream_yt1") })
        assertTrue(engine.played.any { it.contains("yt_yt1") } || c.offline.deviceBytes() > 0)

        c.saveForOffline(TestFixtures.tracks[0]); advanceUntilIdle()
        assertEquals(1, c.offline.tracks.value.size)
    }

    @Test fun searchFailureReportsIssueAndKeepsOutbox() = runTest {
        val outbox = EcoIssueOutbox(InMemoryIssueOutboxStore())
        val warnings = mutableListOf<String>()
        val reporter = EcoIssueReporter(
            outbox = outbox, pat = { "" }, post = { _, _, _ -> 201 },
            onWarning = { warnings += it.id }, appVersion = "0.4.0",
            clock = { 1_000_000L }, idFactory = { "evt-1" },
        )
        val c = newContainer(FakePlaybackEngine(), catalog = TestFixtures.FakeCatalog(fail = true), reporter = reporter).controller
        c.search("golden"); advanceUntilIdle()
        assertEquals("Search failed. Check the network and try again.", c.search.value.message)
        assertEquals(1, outbox.pendingCount())
        val event = outbox.all().single().event
        assertEquals("source_music", event.app)
        assertEquals("0.4.0", event.appVersion)
        assertEquals("error", event.severity)
        assertEquals("network", event.category)
        assertEquals("SEARCH_FAILED", event.code)
        assertTrue(event.createdAt.endsWith("Z"))
        assertTrue(event.fingerprint.length == 64)

        reporter.flush()
        assertEquals("warning once per fingerprint", 1, warnings.size)
        reporter.flush()
        assertEquals(1, warnings.size)
    }
}
