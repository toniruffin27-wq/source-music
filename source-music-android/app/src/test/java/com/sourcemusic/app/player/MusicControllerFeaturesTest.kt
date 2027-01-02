package com.sourcemusic.app.player

import com.sourcemusic.app.FakePlaybackEngine
import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.assistant.AiSongOption
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchResult
import com.sourcemusic.app.model.SearchType
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.model.YouTubePlaylist
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MusicControllerFeaturesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.container(
        catalog: MusicCatalog = TestFixtures.FakeCatalog(),
        settings: InMemoryPlaybackSettings = InMemoryPlaybackSettings(),
    ) = TestFixtures.container(
        tmp.newFolder(), FakePlaybackEngine(),
        CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
        StandardTestDispatcher(testScheduler),
        catalog = catalog, settings = settings,
    )

    private class PagedCatalog : MusicCatalog {
        override val source = MusicSource.YOUTUBE
        val calls = mutableListOf<String>()
        override fun search(query: String): SearchResult = searchPage(query, null, SearchType.VIDEOS)
        override fun searchPage(query: String, pageToken: String?, type: SearchType): SearchResult {
            calls += "page:$type:$pageToken"
            return if (type == SearchType.PLAYLISTS) {
                SearchResult(
                    playlists = listOf(YouTubePlaylist("PL" + (pageToken ?: "1"), "Mix " + (pageToken ?: "1"))),
                    nextPageToken = if (pageToken == null) "PL2" else null,
                )
            } else {
                val start = if (pageToken == null) 0 else 20
                SearchResult(
                    tracks = (start until start + 2).map { Track("v$it", MusicSource.YOUTUBE, "Song $it", "Artist", youtubeVideoId = "vid%09d".format(it)) },
                    nextPageToken = if (pageToken == null) "PAGE2" else null,
                )
            }
        }

        override fun playlistItems(playlistId: String, pageToken: String?): SearchResult {
            calls += "items:$playlistId:$pageToken"
            return if (pageToken == null) {
                SearchResult(
                    tracks = listOf(Track("p1", MusicSource.YOUTUBE, "One", "A", youtubeVideoId = "aaaaaaaaaaa")),
                    nextPageToken = "P2",
                )
            } else {
                SearchResult(tracks = listOf(Track("p2", MusicSource.YOUTUBE, "Two", "B", youtubeVideoId = "bbbbbbbbbbb")))
            }
        }
    }

    @Test fun searchPaginationAndPlaylistBrowsingAppendResults() = runTest {
        val c = TestFixtures.container(
            tmp.newFolder(), FakePlaybackEngine(),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler), catalog = PagedCatalog(),
        ).controller
        c.search("songs"); advanceUntilIdle()
        assertEquals(2, c.search.value.results.size)
        assertEquals("PAGE2", c.search.value.nextPageToken)
        c.searchMore(); advanceUntilIdle()
        assertEquals(4, c.search.value.results.size)
        assertNull(c.search.value.nextPageToken)

        c.search("mixes", SearchType.PLAYLISTS); advanceUntilIdle()
        assertEquals(1, c.search.value.playlists.size)
        assertEquals("Mix 1", c.search.value.playlists.single().title)
        c.searchMore(); advanceUntilIdle()
        assertEquals(2, c.search.value.playlists.size)

        c.openPlaylist(c.search.value.playlists.first()); advanceUntilIdle()
        assertEquals(1, c.search.value.playlistView?.tracks?.size)
        c.loadMorePlaylist(); advanceUntilIdle()
        assertEquals(2, c.search.value.playlistView?.tracks?.size)
        c.closePlaylist()
        assertNull(c.search.value.playlistView)
    }

    @Test fun queuePlayNextMoveRemoveAndLimit() = runTest {
        val settings = InMemoryPlaybackSettings(queueLimit = 20)
        val c = TestFixtures.container(
            tmp.newFolder(), FakePlaybackEngine(),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler), settings = settings,
        ).controller
        val q = TestFixtures.tracks
        c.play(q, 0); advanceUntilIdle()
        val extra = Track("yt4", MusicSource.YOUTUBE, "Fourth", "Kate Radio", youtubeVideoId = "yt4")
        c.enqueue(listOf(extra), playNext = true); advanceUntilIdle()
        assertEquals("yt4", c.nowPlaying.value.queue[1].id)
        assertEquals(0, c.nowPlaying.value.index)
        assertEquals("yt1", c.nowPlaying.value.track?.id)

        c.moveInQueue(1, 3)
        assertEquals("yt4", c.nowPlaying.value.queue[3].id)
        assertEquals(0, c.nowPlaying.value.index)
        c.moveInQueue(0, 2)
        assertEquals(2, c.nowPlaying.value.index)
        assertEquals("yt1", c.nowPlaying.value.queue[2].id)

        c.removeFromQueue(3)
        assertEquals(3, c.nowPlaying.value.queue.size)
        assertEquals("yt1", c.nowPlaying.value.queue[2].id)
        assertEquals("yt1", c.nowPlaying.value.track?.id)
    }

    @Test fun queueLimitCapsAddedSongsAndAutoDownloadsNextTen() = runTest {
        val settings = InMemoryPlaybackSettings(autoDownloadQueue = true, queueLimit = 20)
        val c = TestFixtures.container(
            tmp.newFolder(), FakePlaybackEngine(),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler), settings = settings,
        ).controller
        val q = TestFixtures.tracks
        c.play(q, 0); advanceUntilIdle()
        val extras = (4..30).map { Track("yt$it", MusicSource.YOUTUBE, "Song $it", "Artist", youtubeVideoId = "yt%02d".format(it).take(11)) }
        c.enqueue(extras, playNext = false); advanceUntilIdle()
        assertEquals(20, c.nowPlaying.value.queue.size)
        val savedKeys = c.offline.tracks.value.map { it.key }.toSet()
        val nextTen = c.nowPlaying.value.queue.drop(1).take(10).filter { it.youtubeVideoId != null }
        assertTrue(savedKeys.containsAll(nextTen.map { it.key }))
        assertTrue("only the next ten are auto-downloaded", c.offline.tracks.value.size <= 10)
        assertTrue(c.offline.tracks.value.all { it.localPath != null && File(it.localPath!!).exists() })
    }

    @Test fun autoRadioPicksRandomSimilarSongWhenQueueEnds() = runTest {
        val radioTrack = Track("radio1", MusicSource.YOUTUBE, "Similar Song", "Kate Radio", youtubeVideoId = "radio000001")
        val catalog = object : MusicCatalog {
            override val source = MusicSource.YOUTUBE
            override fun search(query: String): SearchResult =
                if (query.contains("radio")) SearchResult(listOf(radioTrack)) else SearchResult(TestFixtures.tracks)
        }
        val c = TestFixtures.container(
            tmp.newFolder(), FakePlaybackEngine(),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler), catalog = catalog,
            settings = InMemoryPlaybackSettings(autoRadio = true),
        ).controller
        c.play(listOf(TestFixtures.tracks[0]), 0); advanceUntilIdle()
        c.next(); advanceUntilIdle()
        assertEquals("radio1", c.nowPlaying.value.track?.id)
        assertTrue(c.nowPlaying.value.isPlaying)
        assertTrue(c.nowPlaying.value.queue.any { it.id == "radio1" })
    }

    @Test fun savedSearchesAndAiHelpersResolveAndCreatePlaylists() = runTest {
        val c = TestFixtures.container(
            tmp.newFolder(), FakePlaybackEngine(),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler), catalog = TestFixtures.FakeCatalog(),
        )
        val controller = c.controller
        controller.search("golden"); advanceUntilIdle()
        controller.saveCurrentSearch()
        assertEquals(1, c.history.savedSearches.value.size)
        val saved = c.history.savedSearches.value.single()
        assertEquals("golden", saved.query)
        controller.search(""); advanceUntilIdle()
        controller.openSavedSearch(saved)
        assertEquals(1, controller.search.value.results.size)
        controller.removeSavedSearch(saved.id)
        assertTrue(c.history.savedSearches.value.isEmpty())

        val opts = listOf(
            AiSongOption("Golden Hour", "Golden Hour"),
            AiSongOption("Peach Sky", "Peach Sky"),
        )
        controller.saveOptionsToPlaylist(opts); advanceUntilIdle()
        val playlist = c.playlists.playlists.value.single()
        assertEquals(2, playlist.tracks.size)
        assertTrue(playlist.name.startsWith("AI picks"))

        controller.downloadAiOptions(listOf(AiSongOption("Golden Hour", "Golden Hour"))); advanceUntilIdle()
        assertTrue(c.offline.tracks.value.any { it.id == "yt1" && it.localPath != null })

        val suggestions = listOf(com.sourcemusic.app.assistant.AiSuggestedPlaylist("Calm", listOf("Golden Hour")))
        controller.createPlaylistsFromSuggestions(c.offline.tracks.value, suggestions)
        assertEquals(2, c.playlists.playlists.value.size)
    }

    @Test fun recentPlaysAreRecordedNewestFirst() = runTest {
        val c = TestFixtures.container(
            tmp.newFolder(), FakePlaybackEngine(),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler),
        ).controller
        c.play(TestFixtures.tracks, 0); advanceUntilIdle()
        c.play(TestFixtures.tracks, 1); advanceUntilIdle()
        c.play(TestFixtures.tracks, 0); advanceUntilIdle()
        val recent = c.history!!.recent.value
        assertEquals(listOf("yt1", "yt2"), recent.map { it.id })
    }
}
