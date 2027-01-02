package com.sourcemusic.app.cloud

import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.data.HttpGetter
import com.sourcemusic.app.data.HttpPoster
import com.sourcemusic.app.data.HttpResponse
import com.sourcemusic.app.offline.HistoryStore
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.offline.PlaylistStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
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
class CloudBackupTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun snapshotRoundTripKeepsMetadataAndStripsLocalPaths() {
        val dir = tmp.newFolder()
        val audio = File(dir, "yt_yt1.m4a").apply { writeBytes(ByteArray(20)) }
        val track = TestFixtures.tracks[0].copy(localPath = audio.absolutePath, cloudBacked = true)
        val snapshot = LibrarySnapshot(
            exportedAt = 123L,
            tracks = listOf(track),
            playlists = listOf(com.sourcemusic.app.offline.Playlist("p1", "Mix", listOf(track), 5L)),
            recent = listOf(TestFixtures.tracks[1]),
            savedSearches = listOf(com.sourcemusic.app.offline.SavedSearch("s1", "golden", listOf(track), emptyList(), 6L)),
        )
        val json = snapshot.toJson()
        assertFalse(json.contains(audio.absolutePath))
        val restored = LibrarySnapshot.fromJson(json)
        assertEquals(1, restored.tracks.size)
        assertEquals("Golden Hour", restored.tracks.single().title)
        assertNull(restored.tracks.single().localPath)
        assertEquals("Mix", restored.playlists.single().name)
        assertEquals("golden", restored.savedSearches.single().query)
        assertEquals("Peach Sky", restored.recent.single().title)
    }

    @Test fun backupUploadsMetadataMarksCloudAndRestoreMerges() = runTest {
        val dir = tmp.newFolder()
        val offline = OfflineLibrary(File(dir, "offline"))
        val playlists = PlaylistStore(File(dir, "library"))
        val history = HistoryStore(File(dir, "library"))
        val audio = File(offline.directory, "yt_yt1.m4a").apply { offline.directory.mkdirs(); writeBytes(ByteArray(32)) }
        offline.save(TestFixtures.tracks[0].copy(localPath = audio.absolutePath))
        playlists.create("My Mix", TestFixtures.tracks)
        history.saveSearch("golden", TestFixtures.tracks, emptyList())

        var uploaded: String? = null
        var headers: Map<String, String> = emptyMap()
        val poster = HttpPoster { _, h, body -> uploaded = body; headers = h; HttpResponse(200, """{"ok":true}""") }
        val getter = HttpGetter { _, _ -> uploaded ?: "{}" }
        val manager = BackupManager(
            offline, playlists, history, CloudBackupClient(poster, getter),
            { "https://backup.example" to "123456789012" }, 
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler),
        )
        manager.backup(); advanceUntilIdle()
        assertTrue(manager.state.value.message!!.startsWith("Cloud backup complete"))
        assertEquals("123456789012", headers["X-Backup-Key"])
        assertTrue("local file paths must not leave the device", !uploaded!!.contains(audio.absolutePath))
        assertTrue(offline.tracks.value.single().cloudBacked)

        offline.remove(offline.tracks.value.single())
        playlists.delete(playlists.playlists.value.single().id)
        history.removeSavedSearch(history.savedSearches.value.single().id)
        assertTrue(offline.tracks.value.isEmpty())

        manager.restore(); advanceUntilIdle()
        assertTrue(manager.state.value.message!!.startsWith("Restored 1 tracks"))
        assertEquals("Golden Hour", offline.tracks.value.single().title)
        assertNull("audio stays on device", offline.tracks.value.single().localPath)
        assertEquals("My Mix", playlists.playlists.value.single().name)
        assertEquals("golden", history.savedSearches.value.single().query)
    }

    @Test fun shortBackupCodeIsRefusedWithoutNetwork() = runTest {
        val dir = tmp.newFolder()
        var called = 0
        val poster = HttpPoster { _, _, _ -> called++; HttpResponse(200, "{}") }
        val getter = HttpGetter { _, _ -> called++; "{}" }
        val manager = BackupManager(
            OfflineLibrary(dir), PlaylistStore(dir), HistoryStore(dir),
            CloudBackupClient(poster, getter), { "https://backup.example" to "short" },
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            StandardTestDispatcher(testScheduler),
        )
        manager.backup(); advanceUntilIdle()
        manager.restore(); advanceUntilIdle()
        assertEquals(0, called)
        assertTrue(manager.state.value.message!!.contains("at least 12 characters"))
    }
}
