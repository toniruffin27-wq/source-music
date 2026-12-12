package com.sourcemusic.app.player

import com.sourcemusic.app.FakePlaybackEngine
import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.data.DemoCatalog
import com.sourcemusic.app.model.MusicSource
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class MusicControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.newController(engine: FakePlaybackEngine): MusicController =
        TestFixtures.container(
            tmp.newFolder(), engine,
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler),
        ).controller

    @Test fun defaultBrowseSourceIsYouTubeDataApi() = runTest {
        val c = newController(FakePlaybackEngine())
        assertEquals(MusicSource.YOUTUBE, c.activeBrowseSource.value)
        assertEquals(MusicSource.YOUTUBE, MusicSource.DEFAULT)
        assertEquals("YouTube Data API", c.activeBrowseSource.value.label)
    }

    @Test fun switchingBrowseSourceKeepsSoundCloudTrackPlaying() = runTest {
        val engine = FakePlaybackEngine()
        val c = newController(engine)
        c.selectBrowseSource(MusicSource.SOUNDCLOUD)
        c.search("tone"); advanceUntilIdle()
        val results = c.search.value.results
        c.play(results, 0); advanceUntilIdle()
        val playing = c.nowPlaying.value
        assertTrue(playing.isPlaying)
        assertEquals(1, engine.played.size)

        for (s in listOf(MusicSource.JAMENDO, MusicSource.YOUTUBE, MusicSource.SOUNDCLOUD, MusicSource.JAMENDO)) {
            c.selectBrowseSource(s)
            c.search("anything"); advanceUntilIdle()
            assertEquals(s, c.activeBrowseSource.value)
            assertEquals(playing.track, c.nowPlaying.value.track)
            assertTrue("playback must continue while browsing " + s, c.nowPlaying.value.isPlaying)
        }
        assertEquals("engine must not be restarted", 1, engine.played.size)
        assertEquals("engine must not be stopped", 0, engine.stopCount)
        assertEquals("engine must not be paused", 0, engine.pauseCount)
    }

    @Test fun switchingBrowseSourceKeepsYouTubeTrackPlaying() = runTest {
        val engine = FakePlaybackEngine()
        val c = newController(engine)
        c.search(""); advanceUntilIdle()
        c.play(c.search.value.results, 0); advanceUntilIdle()
        val yt = c.nowPlaying.value.track
        assertEquals(MusicSource.YOUTUBE, yt?.source)
        c.onYouTubeState(playing = true, ended = false)
        c.selectBrowseSource(MusicSource.JAMENDO); advanceUntilIdle()
        c.selectBrowseSource(MusicSource.SOUNDCLOUD); advanceUntilIdle()
        assertEquals(yt, c.nowPlaying.value.track)
        assertTrue(c.nowPlaying.value.isPlaying)
        assertTrue("YouTube never goes through the native engine", engine.played.isEmpty())
    }

    @Test fun onlyAnExplicitPickChangesTheTrack() = runTest {
        val engine = FakePlaybackEngine()
        val c = newController(engine)
        c.selectBrowseSource(MusicSource.SOUNDCLOUD)
        c.search("a"); advanceUntilIdle()
        c.play(c.search.value.results, 0); advanceUntilIdle()
        c.selectBrowseSource(MusicSource.JAMENDO)
        c.search("b"); advanceUntilIdle()
        val jam = c.search.value.results
        c.play(jam, 0); advanceUntilIdle()
        assertEquals(MusicSource.JAMENDO, c.nowPlaying.value.track?.source)
        assertEquals(2, engine.played.size)
    }

    @Test fun backgroundPausesYouTubeButNotNativeAudio() = runTest {
        val engine = FakePlaybackEngine()
        val c = newController(engine)
        c.play(DemoCatalog.tracks(MusicSource.YOUTUBE), 0); advanceUntilIdle()
        assertTrue(c.nowPlaying.value.isPlaying)
        assertTrue(c.onAppBackgrounded())
        assertFalse(c.nowPlaying.value.isPlaying)

        c.play(DemoCatalog.tracks(MusicSource.JAMENDO), 0); advanceUntilIdle()
        assertFalse(c.onAppBackgrounded())
        assertTrue(c.nowPlaying.value.isPlaying)
    }

    @Test fun nextPreviousAndAutoAdvance() = runTest {
        val engine = FakePlaybackEngine()
        val c = newController(engine)
        val q = DemoCatalog.tracks(MusicSource.SOUNDCLOUD)
        c.play(q, 0); advanceUntilIdle()
        engine.finishItem(); advanceUntilIdle()
        assertEquals(1, c.nowPlaying.value.index)
        c.previous(); advanceUntilIdle()
        assertEquals(0, c.nowPlaying.value.index)
        c.next(); advanceUntilIdle()
        assertEquals(q[1], c.nowPlaying.value.track)
    }

    @Test fun saveForOfflineWorksForDownloadableJamendoOnly() = runTest {
        val engine = FakePlaybackEngine()
        val c = newController(engine)
        val jam = DemoCatalog.tracks(MusicSource.JAMENDO)
        c.play(jam, 0); advanceUntilIdle()
        c.saveForOffline(jam[0]); advanceUntilIdle()
        assertEquals(1, c.offline.tracks.value.size)
        assertNotNull(c.nowPlaying.value.track?.localPath)

        c.saveForOffline(jam[1]); advanceUntilIdle()
        c.saveForOffline(DemoCatalog.tracks(MusicSource.YOUTUBE)[0]); advanceUntilIdle()
        c.saveForOffline(DemoCatalog.tracks(MusicSource.SOUNDCLOUD)[0]); advanceUntilIdle()
        assertEquals(1, c.offline.tracks.value.size)

        // Offline copy plays from the private file
        c.play(c.offline.tracks.value, 0); advanceUntilIdle()
        assertTrue(engine.played.last().startsWith("file:"))
    }
}
