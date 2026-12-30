package com.sourcemusic.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

fun interface HttpGetter {
    @Throws(IOException::class)
    fun get(url: String, headers: Map<String, String>): String
}

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

/** Remote traffic must be HTTPS. Cleartext is allowed only for loopback Ollama/local tests. */
fun requireSecureUrl(url: String) {
    val lower = url.trim().lowercase()
    if (lower.startsWith("https://")) return
    if (lower.startsWith("http://127.0.0.1") || lower.startsWith("http://localhost")) return
    throw IOException("HTTPS required")
}

class OkHttpGetter(
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
) : HttpGetter {
    override fun get(url: String, headers: Map<String, String>): String {
        requireSecureUrl(url)
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        var last: IOException? = null
        // Idempotent reads: one retry with a short pause on a transport error. HTTP errors are not retried.
        for (attempt in 0..1) {
            try {
                client.newCall(req).execute().use { r ->
                    // Error bodies and keys are never logged.
                    if (!r.isSuccessful) throw IOException("HTTP " + r.code)
                    return r.body?.string() ?: ""
                }
            } catch (e: IOException) {
                last = e
                if (attempt == 0) {
                    try { Thread.sleep(300) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                }
            }
        }
        throw last ?: IOException("Network error")
    }

    /** POST JSON (used only for the GitHub Issues outbox). Never logs headers or bodies. */
    fun postJson(url: String, headers: Map<String, String>, json: String): Int {
        requireSecureUrl(url)
        val req = Request.Builder().url(url)
            .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        client.newCall(req).execute().use { r -> return r.code }
    }
}

/** Minimal HTML entity decoding for API titles. */
fun decodeEntities(s: String): String = s
    .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
    .replace("&lt;", "<").replace("&gt;", ">")
