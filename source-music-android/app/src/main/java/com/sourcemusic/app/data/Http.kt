package com.sourcemusic.app.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

fun interface HttpGetter {
    @Throws(IOException::class)
    fun get(url: String, headers: Map<String, String>): String
}

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

class OkHttpGetter(
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) : HttpGetter {
    override fun get(url: String, headers: Map<String, String>): String {
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(req).execute().use { r ->
            // Error bodies and keys are never logged.
            if (!r.isSuccessful) throw IOException("HTTP " + r.code)
            return r.body?.string() ?: ""
        }
    }

    fun download(url: String, dest: File) {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP " + r.code)
            val body = r.body ?: throw IOException("Empty download")
            dest.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
    }
}

/** Minimal HTML entity decoding for API titles. */
fun decodeEntities(s: String): String = s
    .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
    .replace("&lt;", "<").replace("&gt;", ">")
