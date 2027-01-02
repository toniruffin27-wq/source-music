package com.sourcemusic.app.room

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.sourcemusic.app.data.HttpGetter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class RecognizedSong(
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String? = null,
    val songLink: String? = null,
) {
    val query: String get() = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
}

sealed interface AudDOutcome {
    data class Found(val song: RecognizedSong) : AudDOutcome
    data class NoMatch(val message: String) : AudDOutcome
    data class Error(val message: String) : AudDOutcome
}

/** AudD music recognition over HTTPS. The token is sent only in the multipart form and never logged. */
class AudDClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build(),
    private val endpoint: String = ENDPOINT,
) {
    fun recognize(token: String, audioFile: File): AudDOutcome {
        val clean = token.trim()
        if (clean.isEmpty()) return AudDOutcome.Error("Add an AudD API token in Settings → Room Listen.")
        if (!audioFile.exists() || audioFile.length() == 0L) return AudDOutcome.Error("The recording was empty. Try again.")
        return try {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("api_token", clean)
                .addFormDataPart("return", "apple_music,spotify")
                .addFormDataPart("file", "room.m4a", audioFile.asRequestBody("audio/mp4".toMediaType()))
                .build()
            val request = Request.Builder().url(endpoint).post(body).build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) return AudDOutcome.Error("AudD request failed (HTTP " + response.code + ").")
                parse(text)
            }
        } catch (_: Exception) {
            AudDOutcome.Error("Could not reach AudD. Check the network and try again.")
        }
    }

    companion object {
        const val ENDPOINT = "https://api.audd.io/recognize"

        fun parse(json: String): AudDOutcome {
            return try {
                val root = JSONObject(json)
                val status = root.optString("status")
                if (status == "error") {
                    val message = root.optJSONObject("error")?.optString("message").orEmpty()
                    return AudDOutcome.Error(if (message.isBlank()) "AudD could not identify the song." else "AudD: " + message.take(160))
                }
                val result = root.optJSONObject("result") ?: return AudDOutcome.NoMatch("No match found. Try again closer to the speaker.")
                val title = result.optString("title").trim()
                val artist = result.optString("artist").trim()
                if (title.isBlank() && artist.isBlank()) return AudDOutcome.NoMatch("No match found. Try again closer to the speaker.")
                val album = result.optString("album").trim()
                val spotifyArt = result.optJSONObject("spotify")
                    ?.optJSONObject("album")?.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty()
                val appleArt = result.optJSONObject("apple_music")
                    ?.optJSONObject("artwork")?.optString("url").orEmpty()
                    .replace("{w}", "512").replace("{h}", "512")
                val art = spotifyArt.ifBlank { appleArt }.takeIf { it.isNotBlank() }
                AudDOutcome.Found(
                    RecognizedSong(
                        title = title.ifBlank { "Recognized song" },
                        artist = artist.ifBlank { "Unknown artist" },
                        album = album,
                        artworkUrl = art,
                        songLink = result.optString("song_link").takeIf { it.isNotBlank() },
                    ),
                )
            } catch (_: Exception) {
                AudDOutcome.Error("AudD returned an unreadable reply. Try again.")
            }
        }
    }
}

sealed interface RoomState {
    data object Idle : RoomState
    data class Recording(val secondsLeft: Int) : RoomState
    data object Identifying : RoomState
    data class Found(val song: RecognizedSong) : RoomState
    data class Message(val text: String) : RoomState
}

/** Records a short room clip with the microphone and asks AudD to identify it. */
class RoomRecognizer(
    context: Context,
    private val client: AudDClient = AudDClient(),
    private val tokenProvider: () -> String,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow<RoomState>(RoomState.Idle)
    val state: StateFlow<RoomState> = _state
    private var job: Job? = null

    @Volatile
    private var recorder: MediaRecorder? = null

    fun start() {
        if (tokenProvider().isBlank()) {
            _state.value = RoomState.Message("Add an AudD API token in Settings → Room Listen.")
            return
        }
        if (_state.value is RoomState.Recording || _state.value is RoomState.Identifying) return
        val output = File(appContext.cacheDir, "room_listen.m4a")
        if (output.exists()) output.delete()
        job?.cancel()
        _state.value = RoomState.Recording(SECONDS)
        job = scope.launch(io) {
            var rec: MediaRecorder? = null
            try {
                rec = newRecorder()
                recorder = rec
                rec.setAudioSource(MediaRecorder.AudioSource.MIC)
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setAudioEncodingBitRate(64_000)
                rec.setAudioSamplingRate(44_100)
                rec.setOutputFile(output.absolutePath)
                rec.prepare()
                rec.start()
                for (i in 0 until SECONDS) {
                    Thread.sleep(1000)
                    _state.value = RoomState.Recording(SECONDS - i - 1)
                }
                rec.stop()
                runCatching { rec.release() }
                recorder = null
                rec = null
                _state.value = RoomState.Identifying
                _state.value = when (val outcome = client.recognize(tokenProvider(), output)) {
                    is AudDOutcome.Found -> RoomState.Found(outcome.song)
                    is AudDOutcome.NoMatch -> RoomState.Message(outcome.message)
                    is AudDOutcome.Error -> RoomState.Message(outcome.message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                _state.value = RoomState.Message("Microphone permission is required to listen to the room.")
            } catch (_: Exception) {
                _state.value = RoomState.Message("Could not record audio. Try again.")
            } finally {
                runCatching { rec?.release() }
                runCatching { recorder?.release() }
                recorder = null
                runCatching { output.delete() }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        _state.value = RoomState.Idle
    }

    fun reset() {
        if (_state.value !is RoomState.Recording && _state.value !is RoomState.Identifying) _state.value = RoomState.Idle
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(appContext) else MediaRecorder()

    companion object {
        const val SECONDS = 10
    }
}
