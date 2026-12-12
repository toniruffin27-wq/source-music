package com.sourcemusic.app.offline

import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.data.DemoCatalog
import com.sourcemusic.app.model.MusicSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineLibraryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun savesDownloadableJamendoAndSurvivesRestart() {
        val dir = tmp.newFolder()
        val lib = OfflineLibrary(dir, TestFixtures.fakeDownloader)
        val saved = lib.save(DemoCatalog.tracks(MusicSource.JAMENDO)[0])
        val f = File(saved.localPath!!)
        assertTrue(f.exists() && f.length() == 2048L)
        assertTrue(f.canonicalPath.startsWith(dir.canonicalPath))
        val reopened = OfflineLibrary(dir, TestFixtures.fakeDownloader)
        assertEquals(1, reopened.tracks.value.size)
        reopened.remove(saved)
        assertFalse(f.exists())
        assertTrue(reopened.tracks.value.isEmpty())
    }

    @Test fun refusesYouTubeSoundCloudAndNotAllowedJamendo() {
        val lib = OfflineLibrary(tmp.newFolder(), TestFixtures.fakeDownloader)
        val refused = listOf(
            DemoCatalog.tracks(MusicSource.YOUTUBE)[0],
            DemoCatalog.tracks(MusicSource.SOUNDCLOUD)[0],
            DemoCatalog.tracks(MusicSource.JAMENDO)[1],
        )
        for (t in refused) {
            try { lib.save(t); fail("should refuse " + t.key) } catch (e: IllegalArgumentException) { /* expected */ }
        }
        assertTrue(lib.tracks.value.isEmpty())
    }
}
