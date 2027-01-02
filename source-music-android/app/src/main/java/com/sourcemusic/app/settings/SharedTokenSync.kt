package com.sourcemusic.app.settings

import android.content.Context
import android.net.Uri
import android.os.Bundle

/**
 * Reads the GitHub PAT already saved by another Source app through its cert-pinned,
 * signature-permission provider. No token is pasted or logged.
 */
object SharedTokenSync {
    private val githubProviders = listOf(
        "com.source.hub.ecosystem" to "Source Hub",
        "com.unfiltered.chat.ecosystem" to "Great Source AI",
        "com.sourcebots.app.ecosystem" to "SourceBots",
    )

    private fun callToken(context: Context, authority: String, method: String): String {
        return try {
            val b: Bundle = context.contentResolver.call(
                Uri.parse("content://$authority"), method, null, null,
            ) ?: return ""
            if (!b.getBoolean("ok", false)) return ""
            b.getString("token", "").orEmpty().trim()
        } catch (_: Throwable) {
            ""
        }
    }

    fun githubPat(context: Context): String {
        for ((authority, _) in githubProviders) {
            val t = callToken(context, authority, "githubToken")
            if (t.isNotEmpty()) return t
        }
        return ""
    }

    fun githubPatSource(context: Context): String {
        for ((authority, label) in githubProviders) {
            if (callToken(context, authority, "githubToken").isNotEmpty()) return label
        }
        return ""
    }
}
