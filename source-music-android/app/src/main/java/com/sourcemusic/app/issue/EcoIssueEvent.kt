package com.sourcemusic.app.issue

import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class IssueContext(val screen: String = "", val operation: String = "")

/** Section 1 IssueEvent schema. All timestamps are ISO-8601 UTC; durations are integer milliseconds. */
data class EcoIssueEvent(
    val id: String,
    val createdAt: String,
    val app: String = APP,
    val appVersion: String,
    val severity: String,
    val category: String,
    val code: String,
    val message: String,
    val context: IssueContext = IssueContext(),
    val stack: String = "",
    val fingerprint: String,
    val dedupeKey: String,
    val durationMs: Long = 0L,
    val reportedToHub: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("created_at", createdAt)
        put("app", app)
        put("app_version", appVersion)
        put("severity", severity)
        put("category", category)
        put("code", code)
        put("message", message)
        put("context", JSONObject().apply {
            put("screen", context.screen)
            put("operation", context.operation)
        })
        put("stack", stack)
        put("fingerprint", fingerprint)
        put("dedupe_key", dedupeKey)
        put("duration_ms", durationMs)
        put("reported_to_hub", reportedToHub)
    }

    companion object {
        const val APP = "source_music"
        val SEVERITIES = setOf("error", "warning", "info")
        val CATEGORIES = setOf("runtime", "build", "sync", "network", "logic")

        fun isoUtc(ms: Long): String =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(ms))

        fun normalizeMessage(text: String): String =
            text.lowercase(Locale.US).replace(Regex("\\s+"), " ").trim()

        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        fun fingerprint(app: String, code: String, message: String): String =
            sha256(app + "|" + code + "|" + normalizeMessage(message))

        fun create(
            appVersion: String,
            severity: String,
            category: String,
            code: String,
            message: String,
            screen: String = "",
            operation: String = "",
            stack: String = "",
            durationMs: Long = 0L,
            dedupeKey: String? = null,
            nowMs: Long = System.currentTimeMillis(),
            id: String = UUID.randomUUID().toString(),
        ): EcoIssueEvent {
            require(severity in SEVERITIES) { "Invalid severity" }
            require(category in CATEGORIES) { "Invalid category" }
            require(code.isNotBlank()) { "Issue code is required" }
            require(message.isNotBlank()) { "Issue message is required" }
            val safeMessage = EcoRedaction.redact(message)
            val safeStack = EcoRedaction.redact(stack).take(2000)
            return EcoIssueEvent(
                id = id,
                createdAt = isoUtc(nowMs),
                appVersion = appVersion,
                severity = severity,
                category = category,
                code = code.trim().take(64),
                message = safeMessage,
                context = IssueContext(EcoRedaction.redact(screen).take(80), EcoRedaction.redact(operation).take(80)),
                stack = safeStack,
                fingerprint = fingerprint(APP, code.trim(), safeMessage),
                dedupeKey = dedupeKey?.take(160) ?: (code.trim() + "|" + screen + "|" + operation),
                durationMs = durationMs.coerceAtLeast(0L),
            )
        }

        fun fromJson(o: JSONObject): EcoIssueEvent {
            val ctx = o.optJSONObject("context") ?: JSONObject()
            return EcoIssueEvent(
                id = o.getString("id"),
                createdAt = o.getString("created_at"),
                app = o.optString("app", APP),
                appVersion = o.optString("app_version", ""),
                severity = o.getString("severity"),
                category = o.getString("category"),
                code = o.getString("code"),
                message = o.getString("message"),
                context = IssueContext(ctx.optString("screen", ""), ctx.optString("operation", "")),
                stack = o.optString("stack", ""),
                fingerprint = o.getString("fingerprint"),
                dedupeKey = o.optString("dedupe_key", ""),
                durationMs = o.optLong("duration_ms", 0L),
                reportedToHub = o.optBoolean("reported_to_hub", false),
            )
        }
    }
}

/** Removes secrets, tokens and email addresses before an issue leaves the app. */
object EcoRedaction {
    private val bearer = Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val keyValue = Regex("(?i)((?:pat|token|password|secret|authorization|api[_-]?key)\\s*[:=]\\s*)[^\\s,;]+")
    private val email = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    fun redact(text: String): String {
        var s = bearer.replace(text, "$1[redacted]")
        s = keyValue.replace(s, "$1[redacted]")
        s = email.replace(s, "[email]")
        s = s.replace(Regex("\\s+"), " ").trim()
        return if (s.length > 500) s.take(500) + "…" else s
    }
}
