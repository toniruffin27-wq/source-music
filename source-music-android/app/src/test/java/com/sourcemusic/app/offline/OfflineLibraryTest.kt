package com.sourcemusic.app.offline

import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.model.Track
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
        assertNull("a bookmark without a file must not claim to be downloaded", saved.localPath)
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

    @Test fun savesDownloadedFileAndMarksCloudBackup() {
        val dir = tmp.newFolder()
        val lib = OfflineLibrary(dir)
        val file = File(dir, "yt_yt1.m4a").apply { writeBytes(ByteArray(4096)) }
        val saved = lib.save(TestFixtures.tracks[0].copy(localPath = file.absolutePath))
        assertEquals(file.absolutePath, saved.localPath)
        assertTrue(saved.isLocalAudioFile)
        assertEquals(4096L, lib.deviceBytes())
        lib.markCloudBacked(setOf(saved.key))
        assertTrue(OfflineLibrary(dir).tracks.value.single().cloudBacked)
    }

    @Test fun importTracksIgnoresMissingLocalPaths() {
        val lib = OfflineLibrary(tmp.newFolder())
        val added = lib.importTracks(listOf(TestFixtures.tracks[0].copy(localPath = "/missing/file.m4a")))
        assertEquals(1, added)
        assertNull(lib.tracks.value.single().localPath)
    }

    @Test fun migratesLegacyFolderAudioFiles() {
        val root = tmp.newFolder()
        val legacyDir = File(root, "downloads").apply { mkdirs() }
        val old = File(legacyDir, "OldSong_abcdefghijk.mp3").apply { writeBytes(ByteArray(512)) }
        val lib = OfflineLibrary(File(root, "offline"))
        assertEquals(1, lib.migrateLegacyFolders(listOf(legacyDir)))
        val migrated = lib.tracks.value.single()
        assertEquals(old.absolutePath, migrated.localPath)
        assertTrue(migrated.isLocalAudioFile)
        assertEquals(0, lib.migrateLegacyFolders(listOf(legacyDir)))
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
