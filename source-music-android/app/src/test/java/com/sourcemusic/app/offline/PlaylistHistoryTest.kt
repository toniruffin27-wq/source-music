package com.sourcemusic.app.offline

import com.sourcemusic.app.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistHistoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun playlistStoreCreatesAddsRemovesRenamesAndPersists() {
        val dir = tmp.newFolder()
        val store = PlaylistStore(dir)
        val p = store.create("  ", TestFixtures.tracks.take(1))
        assertTrue(p.name.startsWith("Playlist "))
        store.addTracks(p.id, TestFixtures.tracks)
        assertEquals(3, store.find(p.id)!!.tracks.size)
        store.rename(p.id, "Road Trip")
        assertEquals("Road Trip", store.find(p.id)!!.name)
        store.removeTrack(p.id, TestFixtures.tracks[1].key)
        assertEquals(2, store.find(p.id)!!.tracks.size)

        val reopened = PlaylistStore(dir)
        assertEquals("Road Trip", reopened.playlists.value.single().name)
        assertEquals(2, reopened.playlists.value.single().tracks.size)
        reopened.delete(p.id)
        assertTrue(PlaylistStore(dir).playlists.value.isEmpty())
    }

    @Test fun historyStoreKeepsRecentOrderDedupesAndPersistsSavedSearches() {
        val dir = tmp.newFolder()
        val history = HistoryStore(dir)
        history.addRecent(TestFixtures.tracks[0])
        history.addRecent(TestFixtures.tracks[1])
        history.addRecent(TestFixtures.tracks[0])
        assertEquals(listOf("yt1", "yt2"), history.recent.value.map { it.id })

        val saved = history.saveSearch("golden", TestFixtures.tracks.take(2), emptyList())
        history.saveSearch("golden", TestFixtures.tracks.take(1), emptyList())
        assertEquals(1, history.savedSearches.value.size)
        assertEquals(1, history.savedSearches.value.single().tracks.size)

        val reopened = HistoryStore(dir)
        assertEquals(listOf("yt1", "yt2"), reopened.recent.value.map { it.id })
        assertEquals("golden", reopened.savedSearches.value.single().query)
        reopened.removeSavedSearch(saved.id)
        reopened.clearRecent()
        assertTrue(HistoryStore(dir).savedSearches.value.isEmpty())
        assertTrue(HistoryStore(dir).recent.value.isEmpty())
    }
}
