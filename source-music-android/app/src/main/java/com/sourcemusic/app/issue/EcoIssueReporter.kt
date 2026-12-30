package com.sourcemusic.app.issue

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Emits validated IssueEvents to the local outbox, then flushes them to GitHub Issues on
 * toniruffin27-wq/Source-Hub. PAT auth only. No secret or token is ever logged or sent in a body.
 */
class EcoIssueReporter(
    private val outbox: EcoIssueOutbox,
    private val pat: () -> String,
    private val post: (url: String, headers: Map<String, String>, json: String) -> Int,
    private val onWarning: (EcoIssueEvent) -> Unit = {},
    private val appVersion: String = "",
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idFactory: () -> String = { java.util.UUID.randomUUID().toString() },
    private val scope: CoroutineScope? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    fun report(
        severity: String,
        category: String,
        code: String,
        message: String,
        screen: String = "",
        operation: String = "",
        stack: String = "",
        durationMs: Long = 0L,
    ): EcoIssueEvent {
        val event = EcoIssueEvent.create(
            appVersion = appVersion,
            severity = severity,
            category = category,
            code = code,
            message = message,
            screen = screen,
            operation = operation,
            stack = stack,
            durationMs = durationMs,
            nowMs = clock(),
            id = idFactory(),
        )
        if (outbox.add(event)) requestFlush()
        return event
    }

    fun requestFlush() {
        scope?.launch(io) { flush() }
    }

    /** Safe to call from a background dispatcher. Failures stay queued and warn once per fingerprint. */
    fun flush() {
        val now = clock()
        val token = pat().trim()
        if (token.isEmpty()) {
            outbox.due(now).forEach { notifyOnce(it.event) }
            return
        }
        for (entry in outbox.due(now)) {
            val event = entry.event
            val status = try {
                post(ISSUES_URL, headers(token), payload(event))
            } catch (_: Exception) {
                -1
            }
            if (status in 200..299) {
                outbox.markDelivered(event.id)
            } else {
                outbox.markFailed(event.id, now)
                notifyOnce(event)
            }
        }
    }

    private fun notifyOnce(event: EcoIssueEvent) {
        val entry = outbox.entry(event.id) ?: return
        if (entry.warned) return
        outbox.markWarned(event.id)
        onWarning(event)
    }

    private fun headers(token: String): Map<String, String> = mapOf(
        "Authorization" to "Bearer $token",
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28",
        "Content-Type" to "application/json; charset=utf-8",
    )

    private fun payload(event: EcoIssueEvent): String {
        val body = "Automated IssueEvent from Source Music.\n\n```json\n" +
            event.toJson().toString(2) + "\n```\n"
        return JSONObject().apply {
            put("title", title(event))
            put("body", body)
            put("labels", listOf("issue-event", "app:source_music", "severity:" + event.severity))
        }.toString()
    }

    companion object {
        const val ISSUES_URL = "https://api.github.com/repos/toniruffin27-wq/Source-Hub/issues"

        fun title(event: EcoIssueEvent): String {
            val short = event.message.replace("`", "'").take(80)
            return "[IssueEvent] source_music " + event.code + ": " + short
        }
    }
}
