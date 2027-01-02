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

data class HttpResponse(val code: Int, val body: String)

/** JSON POST used by the AI assistant, cloud backup and issue outbox. */
fun interface HttpPoster {
    @Throws(IOException::class)
    fun post(url: String, headers: Map<String, String>, body: String): HttpResponse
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
) : HttpGetter, HttpPoster {
    override fun get(url: String, headers: Map<String, String>): String {
        requireSecureUrl(url)
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        var last: IOException? = null
        // Idempotent reads: one retry on a transport error, HTTP 403, 429 or a 5xx response.
        for (attempt in 0..1) {
            var retryThis = false
            try {
                client.newCall(req).execute().use { r ->
                    // Error bodies and keys are never logged.
                    if (r.isSuccessful) return r.body?.string() ?: ""
                    val code = r.code
                    if (attempt == 0 && (code == 403 || code == 429 || code >= 500)) {
                        retryThis = true
                        last = IOException("HTTP " + code)
                    } else {
                        throw IOException("HTTP " + code)
                    }
                }
            } catch (e: IOException) {
                val httpError = e.message?.startsWith("HTTP ") == true
                if (httpError && !retryThis) throw e
                last = e
                retryThis = attempt == 0
            }
            if (!retryThis) break
            try { Thread.sleep(350) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
        }
        throw last ?: IOException("Network error")
    }

    override fun post(url: String, headers: Map<String, String>, body: String): HttpResponse {
        requireSecureUrl(url)
        val req = Request.Builder().url(url)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        client.newCall(req).execute().use { r ->
            return HttpResponse(r.code, r.body?.string() ?: "")
        }
    }

    /** POST JSON (used by the GitHub Issues outbox). Never logs headers or bodies. */
    fun postJson(url: String, headers: Map<String, String>, json: String): Int = post(url, headers, json).code
}

/** Minimal HTML entity decoding for API titles. */
fun decodeEntities(s: String): String = s
    .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
    .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
