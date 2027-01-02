package com.sourcemusic.app.assistant

import com.sourcemusic.app.TestFixtures
import com.sourcemusic.app.data.HttpPoster
import com.sourcemusic.app.data.HttpResponse
import com.sourcemusic.app.settings.InMemoryApiKeyStore
import com.sourcemusic.app.settings.InMemoryPlaybackSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicAssistantTest {
    @Test fun parserReadsFencedJsonOptionsAndPlaylists() {
        val raw = """```json
        {"reply":"Here are warm songs.","options":[{"title":"Golden Hour","query":"Golden Hour Kate Radio","reason":"warm synths"},{"title":"Peach Sky"}],"playlists":[{"name":"Sunset","titles":["Golden Hour",{"title":"Peach Sky"}]}]}
        ```"""
        val parsed = AiReplyParser.parse(raw)
        assertEquals("Here are warm songs.", parsed.reply)
        assertEquals(2, parsed.options.size)
        assertEquals("Golden Hour Kate Radio", parsed.options[0].query)
        assertEquals("Peach Sky", parsed.options[1].query)
        assertEquals("Sunset", parsed.playlists.single().name)
        assertEquals(listOf("Golden Hour", "Peach Sky"), parsed.playlists.single().titles)
    }

    @Test fun parserKeepsPlainTextWhenNotJson() {
        val parsed = AiReplyParser.parse("Try some lo-fi jazz tonight.")
        assertEquals("Try some lo-fi jazz tonight.", parsed.reply)
        assertTrue(parsed.options.isEmpty())
        assertTrue(parsed.playlists.isEmpty())
    }

    @Test fun playlistMatcherMatchesSavedTitles() {
        val suggestions = listOf(
            AiSuggestedPlaylist("Calm", listOf("Golden Hour", "Unknown Song")),
            AiSuggestedPlaylist("Empty", listOf("Nothing")),
        )
        val matched = PlaylistMatcher.match(TestFixtures.tracks, suggestions)
        assertEquals(1, matched.size)
        assertEquals("Calm", matched.single().first)
        assertEquals("yt1", matched.single().second.single().id)
    }

    @Test fun sendPostsChatWithImageAndKeyThenParsesOptions() = runTest {
        val captured = mutableListOf<Pair<Map<String, String>, String>>()
        val http = HttpPoster { _, headers, body ->
            captured += headers to body
            HttpResponse(
                200,
                """{"choices":[{"message":{"content":"{\"reply\":\"Try this\",\"options\":[{\"title\":\"Golden Hour\",\"query\":\"Golden Hour\",\"reason\":\"warm\"}]}"}}]}""",
            )
        }
        val keys = InMemoryApiKeyStore().apply { aiApiKey = "AIKEY" }
        val settings = InMemoryPlaybackSettings(aiBaseUrl = "https://example.com/v1", aiModel = "vision-model")
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val assistant = MusicAssistant(http, keys, settings, scope, StandardTestDispatcher(testScheduler))
        assistant.attachImage("QUJD", "cover.jpg", "image/jpeg")
        assistant.send("Find songs like this picture")
        advanceUntilIdle()

        val state = assistant.state.value
        assertEquals(2, state.messages.size)
        assertEquals("Try this", state.messages.last().text)
        assertEquals("Golden Hour", state.messages.last().options.single().query)
        assertNull(state.attachedImageBase64)
        val (headers, body) = captured.single()
        assertEquals("Bearer AIKEY", headers["Authorization"])
        assertTrue(body.contains("data:image/jpeg;base64,QUJD"))
        assertTrue(body.contains("vision-model"))
    }

    @Test fun sendWithoutKeyReturnsSetupMessageAndSkipsNetwork() = runTest {
        var called = 0
        val http = HttpPoster { _, _, _ -> called++; HttpResponse(200, "{}") }
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val assistant = MusicAssistant(http, InMemoryApiKeyStore(), InMemoryPlaybackSettings(aiBaseUrl = "https://example.com/v1"), scope, StandardTestDispatcher(testScheduler))
        assistant.send("Play something")
        advanceUntilIdle()
        assertEquals(0, called)
        assertTrue(assistant.state.value.messages.last().text.contains("Add an AI API key"))
    }

    @Test fun organizeSavedLibraryListsTitlesAndEmptyLibraryIsBlocked() = runTest {
        val bodies = mutableListOf<String>()
        val http = HttpPoster { _, _, body -> bodies += body; HttpResponse(200, """{"choices":[{"message":{"content":"{\"reply\":\"Done\",\"playlists\":[{\"name\":\"Favorites\",\"titles\":[\"Golden Hour\"]}]}"}}]}""") }
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val keys = InMemoryApiKeyStore().apply { aiApiKey = "K" }
        val assistant = MusicAssistant(http, keys, InMemoryPlaybackSettings(aiBaseUrl = "https://example.com/v1"), scope, StandardTestDispatcher(testScheduler))
        assistant.organize(emptyList())
        assertEquals(0, bodies.size)
        assertTrue(assistant.state.value.messages.single().text.contains("Save songs first"))

        assistant.organize(TestFixtures.tracks)
        advanceUntilIdle()
        assertEquals(1, bodies.size)
        assertTrue(bodies.single().contains("Golden Hour"))
        assertEquals("Favorites", assistant.state.value.messages.last().playlists.single().name)
    }
}
