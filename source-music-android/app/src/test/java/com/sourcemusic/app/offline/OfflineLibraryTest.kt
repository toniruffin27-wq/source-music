package com.sourcemusic.app.offline

import com.sourcemusic.app.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineLibraryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun savesMetadataOnlyAndSurvivesRestart() {
        val dir = tmp.newFolder()
        val lib = OfflineLibrary(dir)
        val saved = lib.save(TestFixtures.tracks[0])
        assertNull("new saves must not claim a downloaded file", saved.localPath)
        assertFalse(dir.walkTopDown().any { it.isFile && it.extension == "mp3" })
        assertEquals(1, lib.tracks.value.size)

        val reopened = OfflineLibrary(dir)
        assertEquals(1, reopened.tracks.value.size)
        assertEquals(saved.key, reopened.tracks.value[0].key)
        reopened.remove(saved)
        assertTrue(reopened.tracks.value.isEmpty())
    }

    @Test fun duplicateSaveIsDeduplicated() {
        val lib = OfflineLibrary(tmp.newFolder())
        lib.save(TestFixtures.tracks[0])
        lib.save(TestFixtures.tracks[0])
        assertEquals(1, lib.tracks.value.size)
    }

    @Test fun preservesLegacyOfflineFileAndRemovesItOnExplicitRemove() {
        val dir = tmp.newFolder()
        val audio = TestFixtures.writeLegacyLibrary(dir, "legacy1")
        val lib = OfflineLibrary(dir)
        val legacy = lib.tracks.value.single()
        assertEquals("legacy1", legacy.id)
        assertEquals(audio.absolutePath, legacy.localPath)
        assertTrue(legacy.isLocalAudioFile)
        assertTrue(legacy.canSaveToLibrary)

        lib.remove(legacy)
        assertFalse(audio.exists())
        assertTrue(lib.tracks.value.isEmpty())
    }

    @Test fun missingLegacyFileKeepsLibraryBookmarkWithoutClaimingOffline() {
        val dir = tmp.newFolder()
        val audio = TestFixtures.writeLegacyLibrary(dir, "legacy2")
        assertTrue(audio.delete())
        val lib = OfflineLibrary(dir)
        val bookmark = lib.tracks.value.single()
        assertNull(bookmark.localPath)
        assertNotNull(bookmark.title)
    }
}
