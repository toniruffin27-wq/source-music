package com.sourcemusic.app.audio

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException

/** Extracts playable audio or downloads a file from a YouTube Music video id. */
interface AudioExtractor {
    @Throws(IOException::class)
    fun extract(videoId: String, destination: File, onProgress: (Float) -> Unit = {})

    @Throws(IOException::class)
    fun update(): String = "Audio engine updates are not available in this build."
}

/**
 * Native audio engine backed by youtubedl-android + FFmpeg (GPL-3.0; see LICENSE and legal/THIRD_PARTY_TERMS.md).
 * All extraction runs off the main thread. Progress is 0..1. No URLs or keys are logged.
 */
class NativeAudioExtractor(context: Context) : AudioExtractor {
    private val appContext = context.applicationContext
    private val initLock = Any()

    @Volatile
    private var initialized = false

    private fun ensureInit() {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            try {
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                initialized = true
            } catch (e: Exception) {
                throw IOException("Audio engine could not start: " + (e.message ?: e.javaClass.simpleName), e)
            }
        }
    }

    override fun extract(videoId: String, destination: File, onProgress: (Float) -> Unit) {
        ensureInit()
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw IOException("Invalid video id.")
        var lastError: Exception? = null
        for (attempt in 0..1) {
            val work = File(appContext.cacheDir, "audio-work-" + videoId + "-" + System.nanoTime())
            work.mkdirs()
            try {
                if (attempt > 0) {
                    try { Thread.sleep(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                }
                val request = YoutubeDLRequest("https://music.youtube.com/watch?v=" + videoId)
                request.addOption("--no-playlist")
                request.addOption("--no-warnings")
                request.addOption("--newline")
                request.addOption("--no-mtime")
                request.addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                request.addOption("-x")
                request.addOption("--audio-format", "m4a")
                request.addOption("--audio-quality", "0")
                if (attempt > 0) request.addOption("--extractor-args", "youtube:player_client=android,web")
                request.addOption("-o", File(work, "audio.%(ext)s").absolutePath)
                val processId = "sm-" + videoId + "-" + attempt + "-" + System.nanoTime()
                YoutubeDL.getInstance().execute(request, processId) { progress, _, _ ->
                    if (progress.isFinite() && progress >= 0f) onProgress((progress / 100f).coerceIn(0f, 1f))
                }
                val produced = work.listFiles()
                    ?.firstOrNull { it.isFile && it.name.startsWith("audio.") && !it.name.endsWith(".part") }
                    ?: throw IOException("No audio file was produced.")
                destination.parentFile?.mkdirs()
                if (destination.exists()) destination.delete()
                if (!produced.renameTo(destination)) {
                    produced.copyTo(destination, overwrite = true)
                    produced.delete()
                }
                onProgress(1f)
                return
            } catch (e: Exception) {
                lastError = e
                if (e is InterruptedException) Thread.currentThread().interrupt()
            } finally {
                work.deleteRecursively()
            }
        }
        throw IOException("Audio extraction failed: " + (lastError?.message ?: "unknown error"), lastError)
    }

    override fun update(): String {
        ensureInit()
        val status = YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel._STABLE)
        return "Audio engine update finished: " + status
    }
}
