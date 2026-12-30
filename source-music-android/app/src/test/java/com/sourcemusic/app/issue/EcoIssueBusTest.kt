package com.sourcemusic.app.issue

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EcoIssueBusTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun event(
        id: String = "evt-1",
        code: String = "SEARCH_FAILED",
        message: String = "Search failed",
        idFactory: () -> String = { id },
    ): EcoIssueEvent = EcoIssueEvent.create(
        appVersion = "0.3.0", severity = "error", category = "network",
        code = code, message = message, screen = "search", operation = "search",
        nowMs = 1_765_000_000_000L, id = idFactory(),
    )

    @Test fun eventMatchesSchemaAndUsesIsoUtc() {
        val e = event()
        val json = e.toJson()
        assertEquals("evt-1", json.getString("id"))
        assertTrue(json.getString("created_at").matches(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")))
        assertEquals("source_music", json.getString("app"))
        assertEquals("0.3.0", json.getString("app_version"))
        assertEquals("error", json.getString("severity"))
        assertEquals("network", json.getString("category"))
        assertEquals("SEARCH_FAILED", json.getString("code"))
        assertEquals("search", json.getJSONObject("context").getString("screen"))
        assertEquals(64, json.getString("fingerprint").length)
        assertFalse(json.getBoolean("reported_to_hub"))
        assertEquals(e, EcoIssueEvent.fromJson(JSONObject(json.toString())))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidSeverityIsRejected() {
        EcoIssueEvent.create("0.3.0", "fatal", "network", "X", "message")
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidCategoryIsRejected() {
        EcoIssueEvent.create("0.3.0", "error", "database", "X", "message")
    }

    @Test fun fingerprintNormalizesWhitespaceAndCase() {
        val a = EcoIssueEvent.fingerprint("source_music", "CODE", "  Search   FAILED ")
        val b = EcoIssueEvent.fingerprint("source_music", "CODE", "search failed")
        val c = EcoIssueEvent.fingerprint("source_music", "OTHER", "search failed")
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test fun redactionRemovesSecretsAndEmails() {
        val raw = "Authorization: Bearer abc.def.ghi token=supersecret pat=github_pat_123 user@example.com failed"
        val safe = EcoRedaction.redact(raw)
        assertFalse(safe.contains("abc.def.ghi"))
        assertFalse(safe.contains("supersecret"))
        assertFalse(safe.contains("github_pat_123"))
        assertFalse(safe.contains("user@example.com"))
        assertTrue(safe.contains("[redacted]"))
        assertTrue(safe.contains("[email]"))
    }

    @Test fun outboxDeduplicatesAndPersists() {
        val file = File(tmp.newFolder(), "issues.json")
        val outbox = EcoIssueOutbox(FileIssueOutboxStore(file))
        assertTrue(outbox.add(event(id = "e1")))
        assertFalse("same fingerprint + dedupe key is ignored", outbox.add(event(id = "e2")))
        assertEquals(1, outbox.pendingCount())
        assertEquals(1, EcoIssueOutbox(FileIssueOutboxStore(file)).pendingCount())
    }

    @Test fun retryBackoffIsOneFiveFifteenSixtyMinutes() {
        val outbox = EcoIssueOutbox(InMemoryIssueOutboxStore())
        outbox.add(event())
        var now = 1_000L
        val expected = listOf(60_000L, 300_000L, 900_000L, 3_600_000L, 3_600_000L)
        expected.forEachIndexed { i, delay ->
            assertTrue(outbox.due(now).isNotEmpty())
            outbox.markFailed("evt-1", now)
            val entry = outbox.entry("evt-1")!!
            assertEquals(i + 1, entry.attempts)
            assertEquals(now + delay, entry.nextAttemptAt)
            assertTrue(outbox.due(now + delay - 1).isEmpty())
            now += delay
        }
    }

    @Test fun reporterFlushesWithGitHubIssuesContractAndRemovesDelivered() {
        val outbox = EcoIssueOutbox(InMemoryIssueOutboxStore())
        val posts = mutableListOf<Triple<String, Map<String, String>, String>>()
        val reporter = EcoIssueReporter(
            outbox = outbox,
            pat = { "TEST_PAT" },
            post = { url, headers, body -> posts += Triple(url, headers, body); 201 },
            appVersion = "0.3.0",
            clock = { 1_000_000L },
            idFactory = { "evt-1" },
        )
        val e = reporter.report("error", "network", "SEARCH_FAILED", "Authorization: Bearer leakme failed")
        assertFalse(e.message.contains("leakme"))
        reporter.flush()
        assertEquals(0, outbox.pendingCount())
        val (url, headers, body) = posts.single()
        assertEquals("https://api.github.com/repos/toniruffin27-wq/Source-Hub/issues", url)
        assertEquals("Bearer TEST_PAT", headers["Authorization"])
        val json = JSONObject(body)
        assertTrue(json.getString("title").startsWith("[IssueEvent] source_music SEARCH_FAILED:"))
        val labels = json.getJSONArray("labels")
        assertEquals("issue-event", labels.getString(0))
        assertEquals("app:source_music", labels.getString(1))
        assertEquals("severity:error", labels.getString(2))
        assertTrue(json.getString("body").contains("```json"))
        assertTrue(json.getString("body").contains("\"fingerprint\""))
    }

    @Test fun failureKeepsEventWarnsOnceAndRetriesLater() {
        val outbox = EcoIssueOutbox(InMemoryIssueOutboxStore())
        val warnings = mutableListOf<String>()
        var now = 1_000L
        val reporter = EcoIssueReporter(
            outbox = outbox, pat = { "TEST_PAT" },
            post = { _, _, _ -> 500 },
            onWarning = { warnings += it.fingerprint },
            appVersion = "0.3.0", clock = { now }, idFactory = { "evt-1" },
        )
        reporter.report("warning", "runtime", "PLAYBACK_FAILED", "Playback failed", screen = "now_playing")
        now = 10_000L
        reporter.flush()
        assertEquals(1, outbox.pendingCount())
        assertEquals(1, outbox.entry("evt-1")!!.attempts)
        assertEquals(70_000L, outbox.entry("evt-1")!!.nextAttemptAt)
        assertEquals(1, warnings.size)
        reporter.flush()
        assertEquals("still backing off and already warned", 1, warnings.size)
        now = 70_000L
        reporter.flush()
        assertEquals(2, outbox.entry("evt-1")!!.attempts)
        assertEquals(1, warnings.size)
    }
}
