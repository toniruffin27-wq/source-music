package com.sourcemusic.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sourcemusic.app.data.MusicCatalog
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.SearchResult
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.settings.InMemoryApiKeyStore
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import com.sourcemusic.app.ui.SourceMusicApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Same round trip on an emulator: 0110 lock, YouTube Music search/play, library bookmark, settings. */
@RunWith(AndroidJUnit4::class)
class SourceMusicInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val engine = FakePlaybackEngine()

    private class FixtureCatalog : MusicCatalog {
        override val source = MusicSource.YOUTUBE
        override fun search(query: String): SearchResult = SearchResult(
            listOf(Track("vid1", MusicSource.YOUTUBE, "Emulator Song", "Kate Radio", durationSec = 120, youtubeVideoId = "vid1")),
        )
    }

    private fun container(): AppContainer {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val keys = InMemoryApiKeyStore()
        val dir = File(ctx.cacheDir, "offline-test").apply { deleteRecursively(); mkdirs() }
        val settings = InMemoryPlaybackSettings()
        val c = MusicController(
            mapOf(MusicSource.YOUTUBE to FixtureCatalog()), engine, OfflineLibrary(dir),
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Dispatchers.Unconfined,
            session = null, reporter = null, settings = settings,
        )
        return AppContainer(keys, c, LockGate(), settings = settings)
    }

    @Test fun unlockThenPlayAndSaveBookmark() {
        val c = container()
        compose.setContent { SourceMusicApp(c, embedYouTube = false) }
        "1111".forEach { compose.onNodeWithTag("key_$it").performClick() }
        compose.onNodeWithTag("lock_status").assertTextContains("Wrong code", substring = true)
        "0110".forEach { compose.onNodeWithTag("key_$it").performClick() }
        compose.onNodeWithTag("now_title").assertTextEquals("Nothing playing yet")
        compose.onNodeWithTag("go_search").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { c.controller.search.value.results.isNotEmpty() }
        compose.onNodeWithTag("track_YOUTUBE:vid1").performClick()
        compose.onNodeWithTag("youtube_player").assertIsDisplayed()
        compose.onNodeWithTag("now_title").assertTextEquals("Emulator Song")
        compose.onNodeWithTag("save_offline").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) { c.controller.offline.tracks.value.size == 1 }
        assertTrue(c.controller.offline.tracks.value.single().localPath == null)
        assertTrue(c.controller.nowPlaying.value.isPlaying)
        assertTrue(engine.played.isEmpty())
        assertEquals(1, engine.stopCount)

        // Real taps on the left sidebar
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_SETTINGS").performScrollTo().performClick()
        compose.onNodeWithTag("key_youtube").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("key_github").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setting_play_background").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setting_save_offline").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("now_title").assertDoesNotExist()
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_LOCK").performScrollTo().performClick()
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
    }
}
