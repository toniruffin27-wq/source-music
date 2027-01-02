package com.sourcemusic.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.FakePlaybackEngine
import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.player.PlaybackMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Compose round trips on the JVM (Robolectric): lock, YouTube Music search/native playback,
 * real offline download, queue, sidebar lock, and settings.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SourceMusicUiTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val engine = FakePlaybackEngine()
    private lateinit var container: AppContainer

    private fun launch() {
        container = TestFixtures.container(
            tmp.newFolder(), engine,
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Dispatchers.Unconfined,
        )
        compose.setContent { SourceMusicApp(container, embedYouTube = false) }
    }

    private fun type(code: String) = code.forEach { compose.onNodeWithTag("key_$it").performClick() }
    private fun unlock() { type("0110"); compose.waitForIdle() }
    private fun openSearchWithResults() {
        compose.onNodeWithTag("go_search").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 3_000) { container.controller.search.value.results.isNotEmpty() }
    }

    @Test fun lockRejectsWrongCodeThenUnlocksWith0110() {
        launch()
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
        type("1234")
        compose.onNodeWithTag("lock_status").assertTextContains("Wrong code", substring = true)
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
        unlock()
        compose.onNodeWithTag("now_title").assertTextEquals("Nothing playing yet")
        compose.onNodeWithTag("now_title").assertIsDisplayed()
    }

    @Test fun youTubeSearchPlaysNativeAudioAndDownloadsRealFile() {
        launch(); unlock()
        openSearchWithResults()
        compose.onNodeWithTag("track_YOUTUBE:yt1").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("now_title").assertTextEquals("Golden Hour")
        compose.waitForIdle()
        compose.onNodeWithTag("save_offline").assertIsEnabled()
        compose.onNodeWithTag("save_offline").assertTextEquals(Policy.SAVE_FOR_OFFLINE)
        compose.onNodeWithTag("policy_note").assertTextEquals(Policy.YOUTUBE_NOTICE)

        compose.onNodeWithTag("watch_video").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("youtube_player").assertIsDisplayed()
        compose.onNodeWithTag("audio_only").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("save_offline").performClick()
        compose.waitUntil(timeoutMillis = 3_000) {
            container.controller.offline.tracks.value.any { it.localPath != null }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("save_offline").assertTextEquals(Policy.SAVED_IN_LIBRARY + " ✓")
        compose.onNodeWithTag("policy_note").assertTextEquals(Policy.DOWNLOADED_NOTE)
        val saved = container.controller.offline.tracks.value.single()
        assertNotNull(saved.localPath)
        assertTrue(File(saved.localPath!!).exists())
        assertTrue(engine.played.any { it.startsWith("file:") })

        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_OFFLINE").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("offline_badge").assertTextContains("Saved / Offline", substring = true)
        compose.onNodeWithTag("track_YOUTUBE:yt1").assertIsDisplayed()
    }

    @Test fun searchResultsSurviveAndNextMovesQueue() {
        launch(); unlock()
        openSearchWithResults()
        compose.onNodeWithTag("track_YOUTUBE:yt1").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("next").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("now_title").assertTextEquals("Peach Sky")
        compose.onNodeWithTag("play_pause").assertIsDisplayed()
    }

    @Test fun lockFromSidebarRelocksAndKeepsBackgroundAudio() {
        launch(); unlock()
        openSearchWithResults()
        compose.onNodeWithTag("track_YOUTUBE:yt1").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 3_000) { container.controller.nowPlaying.value.mode == PlaybackMode.NATIVE }
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_LOCK").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
        assertTrue(container.controller.nowPlaying.value.isPlaying)
        unlock()
        compose.onNodeWithTag("now_title").assertIsDisplayed()
    }

    @Test fun settingsShowsYouTubePlaybackAiRoomCloudAndEcosystemFields() {
        launch(); unlock()
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_SETTINGS").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("key_youtube").assertIsDisplayed()
        compose.onNodeWithTag("key_github").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setting_play_background").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setting_save_offline").assertIsDisplayed()
        assertTrue(container.settings.playInBackground)
        assertTrue(container.settings.saveForOffline)
        compose.onNodeWithTag("setting_play_background").performClick()
        compose.onNodeWithTag("setting_save_offline").performClick()
        compose.waitForIdle()
        assertFalse(container.settings.playInBackground)
        assertFalse(container.settings.saveForOffline)

        compose.onNodeWithTag("setting_save_offline").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("key_ai").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("key_audd").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("cloud_url").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setting_queue_limit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("save_keys").performScrollTo().assertIsDisplayed()
    }

    @Test fun backgroundSettingOffPausesWhenLocked() {
        launch(); unlock()
        container.settings.playInBackground = false
        openSearchWithResults()
        compose.onNodeWithTag("track_YOUTUBE:yt1").performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 3_000) { container.controller.nowPlaying.value.mode == PlaybackMode.NATIVE }
        compose.onNodeWithTag("menu_button").performClick()
        compose.onNodeWithTag("nav_LOCK").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("lock_screen").assertIsDisplayed()
        assertFalse(container.controller.nowPlaying.value.isPlaying)
    }
}
