package com.sourcemusic.app.issue

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class OutboxEntry(
    val event: EcoIssueEvent,
    val attempts: Int = 0,
    val nextAttemptAt: Long = 0L,
    val warned: Boolean = false,
)

interface IssueOutboxStore {
    fun load(): List<OutboxEntry>
    fun save(entries: List<OutboxEntry>)
}

class InMemoryIssueOutboxStore(initial: List<OutboxEntry> = emptyList()) : IssueOutboxStore {
    private var saved: List<OutboxEntry> = initial
    override fun load(): List<OutboxEntry> = saved
    override fun save(entries: List<OutboxEntry>) { saved = entries }
}

/** Durable JSON outbox in app-private storage. Contains no secrets or document content. */
class FileIssueOutboxStore(private val file: File) : IssueOutboxStore {
    override fun load(): List<OutboxEntry> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val e = o.optJSONObject("event") ?: return@mapNotNull null
                OutboxEntry(
                    event = EcoIssueEvent.fromJson(e),
                    attempts = o.optInt("attempts", 0),
                    nextAttemptAt = o.optLong("next_attempt_at", 0L),
                    warned = o.optBoolean("warned", false),
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    override fun save(entries: List<OutboxEntry>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(JSONObject().apply {
                put("event", e.event.toJson())
                put("attempts", e.attempts)
                put("next_attempt_at", e.nextAttemptAt)
                put("warned", e.warned)
            })
        }
        file.writeText(arr.toString())
    }
}

/**
 * Local issue queue with dedupe by fingerprint + dedupe_key and retry delays of
 * 1 minute, 5 minutes, 15 minutes and 1 hour.
 */
class EcoIssueOutbox(private val store: IssueOutboxStore) {
    private var entries: List<OutboxEntry> = store.load()
    private var loaded = true

    private fun ensureLoaded(): List<OutboxEntry> {
        if (!loaded) { entries = store.load(); loaded = true }
        return entries
    }

    @Synchronized
    fun all(): List<OutboxEntry> = ensureLoaded().toList()

    @Synchronized
    fun pendingCount(): Int = ensureLoaded().size

    @Synchronized
    fun add(event: EcoIssueEvent): Boolean {
        val current = ensureLoaded()
        if (current.any { it.event.fingerprint == event.fingerprint && it.event.dedupeKey == event.dedupeKey }) return false
        entries = current + OutboxEntry(event)
        store.save(entries)
        return true
    }

    @Synchronized
    fun due(nowMs: Long): List<OutboxEntry> =
        ensureLoaded().filter { it.nextAttemptAt <= nowMs }

    @Synchronized
    fun markDelivered(eventId: String) {
        entries = ensureLoaded().filterNot { it.event.id == eventId }
        store.save(entries)
    }

    @Synchronized
    fun markFailed(eventId: String, nowMs: Long) {
        entries = ensureLoaded().map { e ->
            if (e.event.id != eventId) e else {
                val attempts = e.attempts + 1
                val delay = BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
                e.copy(attempts = attempts, nextAttemptAt = nowMs + delay)
            }
        }
        store.save(entries)
    }

    @Synchronized
    fun markWarned(eventId: String) {
        entries = ensureLoaded().map { if (it.event.id == eventId) it.copy(warned = true) else it }
        store.save(entries)
    }

    @Synchronized
    fun entry(eventId: String): OutboxEntry? = ensureLoaded().firstOrNull { it.event.id == eventId }

    companion object {
        val BACKOFF_MS = longArrayOf(60_000L, 300_000L, 900_000L, 3_600_000L)
    }
}
