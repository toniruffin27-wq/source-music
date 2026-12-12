package com.sourcemusic.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sourcemusic.app.data.HttpGetter
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.offline.Downloader
import com.sourcemusic.app.offline.OfflineLibrary
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.settings.InMemoryApiKeyStore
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
import java.io.IOException

/** Same round trip on an emulator: 0110 lock, then a source switch that must not interrupt playback. */
@RunWith(AndroidJUnit4::class)
class SourceMusicInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val engine = FakePlaybackEngine()

    private fun container(): AppContainer {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val keys = InMemoryApiKeyStore()
        val http = HttpGetter { _, _ -> throw IOException("offline test") }
        val dir = File(ctx.cacheDir, "offline-test").apply { deleteRecursively(); mkdirs() }
        val lib = OfflineLibrary(dir, Downloader { _, dest -> dest.writeBytes(ByteArray(1024)) })
        val c = MusicController(AppContainer.catalogs(http, keys), engine, lib, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Dispatchers.Unconfined)
        return AppContainer(keys, c, LockGate())
    }

    @Test fun unlockThenSwitchSourceKeepsPlaying() {
        val c = container()
        compose.setContent { SourceMusicApp(c, embedYouTube = false) }
        "1111".forEach { compose.onNodeWithTag("key_$it").performClick() }
        compose.onNodeWithTag("lock_status").assertTextContains("Wrong code", substring = true)
        "0110".forEach { compose.onNodeWithTag("key_$it").performClick() }
        compose.onNodeWithTag("active_source").assertTextEquals("Active source: YouTube Data API (Default)")
        compose.onNodeWithTag("chip_SOUNDCLOUD").performClick()
        compose.onNodeWithTag("go_search").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("track_SOUNDCLOUD:demo-sc-1").performClick()
        compose.onNodeWithTag("chip_JAMENDO").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("now_title").assertTextEquals("Demo/Preview: Golden Hour Tone")
        compose.onNodeWithTag("album_art_card").assertIsDisplayed()
        assertTrue(c.controller.nowPlaying.value.isPlaying)
        assertEquals(1, engine.played.size)
        assertEquals(0, engine.stopCount)

        // Real taps on the left sidebar
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_SETTINGS").performClick()
        compose.onNodeWithTag("key_youtube").assertIsDisplayed()
        compose.onNodeWithTag("now_title").assertDoesNotExist()
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_LOCK").performClick()
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
    }
}
