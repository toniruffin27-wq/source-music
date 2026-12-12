package com.sourcemusic.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sourcemusic.app.data.model.SubscriptionStatus
import com.sourcemusic.app.data.sandbox.SandboxPreviewRepository
import com.sourcemusic.app.offline.NoOpRenewalScheduler
import com.sourcemusic.app.playback.PlaybackEngine
import com.sourcemusic.app.playback.ExoPlaybackEngine
import androidx.test.platform.app.InstrumentationRegistry
import com.sourcemusic.app.ui.SourceMusicApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Search -> Play -> Save for Offline round-trip against the Sandbox Preview provider. */
@RunWith(AndroidJUnit4::class)
class SearchPlayOfflineRoundTripTest {
    @get:Rule
    val compose = createComposeRule()

    private fun waitForTag(tag: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Real Media3 ExoPlayer engine, created on the main thread, playing the bundled sandbox tone. */
    private fun realEngine(context: Context): PlaybackEngine {
        var engine: PlaybackEngine? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { engine = ExoPlaybackEngine(context) }
        return engine!!
    }

    @Test
    fun searchPlaySaveForOfflineRoundTrip() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = NoOpRenewalScheduler()
        val engine = realEngine(context)
        val container = AppContainer.sandboxForTests(context, engine, scheduler)
        compose.setContent { SourceMusicApp(container) }

        compose.onNodeWithTag("sandbox_banner").assertIsDisplayed()
        compose.onNodeWithTag("search_field").performTextInput("Peach Sky")
        waitForTag("play_sandbox-track-8")
        compose.onNodeWithTag("play_sandbox-track-8").performClick()

        waitForTag("now_playing_title")
        compose.onNodeWithTag("now_playing_title").assertTextEquals("Peach Sky 8")
        compose.onNodeWithTag("full_badge").assertIsDisplayed()

        compose.onNodeWithTag("save_offline").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("player_message") and hasText("Saved for Offline")).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithTag("tab_LIBRARY").performClick()
        waitForTag("offline_sandbox-track-8")
        compose.onNodeWithTag("offline_sandbox-track-8").assertIsDisplayed()
        assertEquals(1, scheduler.calls)
    }

    @Test
    fun lapsedSubscriptionPlaysPreviewAndBlocksSave() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = NoOpRenewalScheduler()
        val container = AppContainer.sandboxForTests(context, realEngine(context), scheduler)
        (container.repository as SandboxPreviewRepository).subscriptionStatus = SubscriptionStatus.LAPSED
        compose.setContent { SourceMusicApp(container) }

        compose.onNodeWithTag("search_field").performTextInput("Peach Sky")
        waitForTag("play_sandbox-track-8")
        compose.onNodeWithTag("play_sandbox-track-8").performClick()
        waitForTag("preview_badge")
        compose.onNodeWithTag("save_offline").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("player_message") and hasText("lapsed", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, scheduler.calls)
    }
}
