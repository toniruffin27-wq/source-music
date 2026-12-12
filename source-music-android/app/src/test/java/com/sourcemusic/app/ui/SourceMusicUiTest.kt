package com.sourcemusic.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.FakePlaybackEngine
import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.model.MusicSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Compose round trips on the JVM (Robolectric): lock, default source, search, play, switch, offline.
 * Drawer rows are activated through their click semantics here; the emulator test taps them for real.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SourceMusicUiTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val engine = FakePlaybackEngine()
    private lateinit var container: AppContainer

    private fun launch() {
        container = TestFixtures.container(tmp.newFolder(), engine, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Dispatchers.Unconfined)
        compose.setContent { SourceMusicApp(container, embedYouTube = false) }
    }

    private fun type(code: String) = code.forEach { compose.onNodeWithTag("key_$it").performClick() }

    private fun unlock() { type("0110"); compose.waitForIdle() }

    @Test fun lockRejectsWrongCodeThenUnlocksWith0110() {
        launch()
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
        type("1234")
        compose.onNodeWithTag("lock_status").assertTextContains("Wrong code", substring = true)
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
        unlock()
        compose.onNodeWithTag("active_source").assertTextEquals("Active source: YouTube Data API (Default)")
    }

    @Test fun switchingSourceDoesNotInterruptSoundCloudPlayback() {
        launch(); unlock()
        compose.onNodeWithTag("chip_SOUNDCLOUD").performClick()
        compose.onNodeWithTag("go_search").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("track_SOUNDCLOUD:demo-sc-1").performClick()
        compose.onNodeWithTag("now_title").assertTextEquals("Demo/Preview: Golden Hour Tone")
        compose.onNodeWithTag("save_offline").assertIsNotEnabled()
        compose.onNodeWithTag("policy_note").assertTextEquals(Policy.SOUNDCLOUD_NOTICE)

        compose.onNodeWithTag("chip_JAMENDO").performClick()
        compose.onNodeWithTag("chip_YOUTUBE").performClick()
        compose.onNodeWithTag("chip_JAMENDO").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("active_source").assertTextEquals("Active source: Jamendo API")
        compose.onNodeWithTag("now_title").assertTextEquals("Demo/Preview: Golden Hour Tone")
        assertTrue(container.controller.nowPlaying.value.isPlaying)
        assertEquals(1, engine.played.size)
        assertEquals(0, engine.stopCount)
    }

    @Test fun youTubeShowsVisiblePlayerAndOfflineIsDisabled() {
        launch(); unlock()
        compose.onNodeWithTag("go_search").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("track_YOUTUBE:demo-yt-1").performClick()
        compose.onNodeWithTag("youtube_player").assertIsDisplayed()
        compose.onNodeWithTag("policy_note").assertTextEquals(Policy.YOUTUBE_NOTICE)
        compose.onNodeWithTag("save_offline").assertIsNotEnabled()

        // Browse another source on the Search screen: the YouTube player stays pinned and visible
        compose.onNodeWithTag("chip_JAMENDO").performClick()
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_SEARCH").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("youtube_player").assertIsDisplayed()
        assertEquals(MusicSource.YOUTUBE, container.controller.nowPlaying.value.track?.source)
        assertTrue(container.controller.nowPlaying.value.isPlaying)
    }

    @Test fun jamendoSaveForOfflineFillsOfflineLibrary() {
        launch(); unlock()
        compose.onNodeWithTag("chip_JAMENDO").performClick()
        compose.onNodeWithTag("go_search").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("track_JAMENDO:demo-jm-1").performClick()
        compose.onNodeWithTag("policy_note").assertTextEquals(Policy.JAMENDO_BADGE)
        compose.onNodeWithTag("save_offline").assertIsEnabled().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("save_offline").assertTextEquals("Saved for Offline ✓")
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_OFFLINE").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("track_JAMENDO:demo-jm-1").assertIsDisplayed()
    }

    @Test fun lockFromSidebarPausesYouTubeAndRelocks() {
        launch(); unlock()
        compose.onNodeWithTag("go_search").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("track_YOUTUBE:demo-yt-1").performClick()
        compose.onNodeWithTag("menu_button").performClick()
                compose.onNodeWithTag("nav_LOCK").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
        assertTrue(!container.controller.nowPlaying.value.isPlaying)
        unlock()
        compose.onNodeWithTag("active_source").assertIsDisplayed()
    }
}
