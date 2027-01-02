package com.sourcemusic.app.assistant

import com.sourcemusic.app.data.HttpPoster
import com.sourcemusic.app.data.requireSecureUrl
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.settings.ApiKeyStore
import com.sourcemusic.app.settings.PlaybackSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AiSongOption(
    val title: String,
    val query: String,
    val reason: String = "",
)

data class AiSuggestedPlaylist(
    val name: String,
    val titles: List<String>,
)

data class AiMessage(
    val user: Boolean,
    val text: String,
    val imageName: String? = null,
    val options: List<AiSongOption> = emptyList(),
    val playlists: List<AiSuggestedPlaylist> = emptyList(),
    val error: Boolean = false,
)

data class AiChatState(
    val messages: List<AiMessage> = emptyList(),
    val loading: Boolean = false,
    val attachedImageBase64: String? = null,
    val attachedImageName: String? = null,
    val attachedImageMime: String = "image/jpeg",
)

data class ParsedAiReply(
    val reply: String,
    val options: List<AiSongOption>,
    val playlists: List<AiSuggestedPlaylist>,
)

/** Parses the strict JSON reply from the music assistant; plain text is kept as a helpful fallback. */
object AiReplyParser {
    fun parse(content: String): ParsedAiReply {
        val text = content.trim()
        if (text.isEmpty()) return ParsedAiReply("The assistant returned an empty reply.", emptyList(), emptyList())
        val cleaned = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val root = JSONObject(cleaned.substring(start, end + 1))
                val reply = root.optString("reply").ifBlank { "Here are some songs for you." }
                val options = parseOptions(root.optJSONArray("options"))
                val playlists = parsePlaylists(root.optJSONArray("playlists"))
                return ParsedAiReply(reply, options, playlists)
            } catch (_: Exception) {
                // Fall through to plain text.
            }
        }
        return ParsedAiReply(cleaned, emptyList(), emptyList())
    }

    private fun parseOptions(arr: JSONArray?): List<AiSongOption> {
        if (arr == null) return emptyList()
        val out = ArrayList<AiSongOption>()
        for (i in 0 until arr.length()) {
            val opt = when (val raw = arr.opt(i)) {
                is String -> AiSongOption(title = raw.trim(), query = raw.trim())
                is JSONObject -> {
                    val title = raw.optString("title").ifBlank { raw.optString("query") }.trim()
                    val query = raw.optString("query").ifBlank { raw.optString("link") }.ifBlank { title }.trim()
                    AiSongOption(title = title.ifBlank { query }, query = query, reason = raw.optString("reason").trim())
                }
                else -> null
            }
            if (opt != null && opt.query.isNotBlank()) out += opt
        }
        return out.distinctBy { it.query }.take(12)
    }

    private fun parsePlaylists(arr: JSONArray?): List<AiSuggestedPlaylist> {
        if (arr == null) return emptyList()
        val out = ArrayList<AiSuggestedPlaylist>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim().ifBlank { "AI playlist" }
            val titlesArr = o.optJSONArray("titles") ?: o.optJSONArray("songs") ?: continue
            val titles = ArrayList<String>()
            for (j in 0 until titlesArr.length()) {
                val raw = titlesArr.opt(j)
                val title = when (raw) {
                    is String -> raw.trim()
                    is JSONObject -> raw.optString("title").ifBlank { raw.optString("query") }.trim()
                    else -> ""
                }
                if (title.isNotBlank()) titles += title
            }
            if (titles.isNotEmpty()) out += AiSuggestedPlaylist(name, titles.distinct())
        }
        return out
    }
}

/** Chat assistant that returns song options, playlist suggestions and optional picture input. */
class MusicAssistant(
    private val http: HttpPoster,
    private val keyStore: ApiKeyStore,
    private val settings: PlaybackSettings,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(AiChatState())
    val state: StateFlow<AiChatState> = _state

    fun attachImage(base64: String, name: String?, mime: String?) {
        _state.value = _state.value.copy(
            attachedImageBase64 = base64,
            attachedImageName = name?.takeIf { it.isNotBlank() } ?: "picture",
            attachedImageMime = mime?.takeIf { it.isNotBlank() } ?: "image/jpeg",
        )
    }

    fun clearImage() {
        _state.value = _state.value.copy(attachedImageBase64 = null, attachedImageName = null, attachedImageMime = "image/jpeg")
    }

    fun clearChat() {
        _state.value = AiChatState()
    }

    fun send(prompt: String) {
        val text = prompt.trim()
        val st = _state.value
        if (text.isEmpty() || st.loading) return
        val imageBase64 = st.attachedImageBase64
        val imageName = st.attachedImageName
        val imageMime = st.attachedImageMime
        val userMsg = AiMessage(user = true, text = text, imageName = imageName)
        _state.value = st.copy(
            messages = st.messages + userMsg,
            loading = true,
            attachedImageBase64 = null,
            attachedImageName = null,
        )
        scope.launch {
            val result = try {
                withContext(io) { request(text, st.messages, imageBase64, imageMime) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ParsedAiReply("AI request failed. Check the network, endpoint and key, then try again.", emptyList(), emptyList())
            }
            val current = _state.value
            _state.value = current.copy(
                messages = current.messages + AiMessage(
                    user = false,
                    text = result.reply,
                    options = result.options,
                    playlists = result.playlists,
                    error = result.options.isEmpty() && result.playlists.isEmpty() && result.reply.startsWith("AI request failed"),
                ),
                loading = false,
            )
        }
    }

    /** Sends the saved library to the assistant and asks for playlist organization. */
    fun organize(savedTracks: List<Track>) {
        if (savedTracks.isEmpty()) {
            _state.value = _state.value.copy(
                messages = _state.value.messages + AiMessage(
                    user = false,
                    text = "Save songs first. Then I can group them into playlists.",
                    error = true,
                ),
            )
            return
        }
        val lines = savedTracks.joinToString("\n") { "- " + it.title + " — " + it.artist }
        send("Organize my saved library into playlists. Use only these saved songs:\n" + lines)
    }

    private fun request(prompt: String, history: List<AiMessage>, imageBase64: String?, imageMime: String): ParsedAiReply {
        val baseUrl = settings.aiBaseUrl.trim().trimEnd('/').ifBlank { PlaybackSettings.DEFAULT_AI_BASE_URL }
        val endpoint = baseUrl + "/chat/completions"
        requireSecureUrl(endpoint)
        val key = keyStore.aiApiKey.trim()
        val local = endpoint.startsWith("http://127.0.0.1") || endpoint.startsWith("http://localhost")
        if (key.isEmpty() && !local) {
            return ParsedAiReply("Add an AI API key in Settings → AI assistant, then try again.", emptyList(), emptyList())
        }
        val messages = JSONArray()
        messages.put(JSONObject().apply {
            put("role", "system")
            put("content", SYSTEM_PROMPT)
        })
        history.takeLast(12).forEach { m ->
            if (m.error) return@forEach
            messages.put(JSONObject().apply {
                put("role", if (m.user) "user" else "assistant")
                put("content", if (m.user && m.imageName != null) m.text + " (picture attached earlier: " + m.imageName + ")" else m.text)
            })
        }
        val latest = JSONObject().apply {
            put("role", "user")
            if (imageBase64 != null) {
                put("content", JSONArray().apply {
                    put(JSONObject().apply { put("type", "text"); put("text", prompt) })
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().put("url", "data:" + imageMime + ";base64," + imageBase64))
                    })
                })
            } else {
                put("content", prompt)
            }
        }
        messages.put(latest)
        val body = JSONObject().apply {
            put("model", settings.aiModel.trim().ifBlank { PlaybackSettings.DEFAULT_AI_MODEL })
            put("temperature", 0.7)
            put("messages", messages)
        }.toString()
        val headers = HashMap<String, String>()
        headers["Content-Type"] = "application/json; charset=utf-8"
        if (key.isNotEmpty()) headers["Authorization"] = "Bearer " + key
        val response = http.post(endpoint, headers, body)
        if (response.code !in 200..299) {
            return ParsedAiReply("AI request failed (HTTP " + response.code + "). Check the endpoint, model and key.", emptyList(), emptyList())
        }
        val content = try {
            val root = JSONObject(response.body)
            val choices = root.optJSONArray("choices")
            val message = choices?.optJSONObject(0)?.optJSONObject("message")
            val rawContent = message?.opt("content")
            when (rawContent) {
                is String -> rawContent
                is JSONArray -> (0 until rawContent.length()).joinToString("") { idx ->
                    rawContent.optJSONObject(idx)?.optString("text").orEmpty()
                }
                else -> response.body
            }
        } catch (_: Exception) {
            response.body
        }
        return AiReplyParser.parse(content)
    }

    companion object {
        const val SYSTEM_PROMPT =
            "You are the Source Music assistant. Help the user find, organize, and save music for YouTube Music. " +
                "Return strictly one JSON object and no markdown, in this shape: " +
                "{\"reply\":\"short helpful sentence\",\"options\":[{\"title\":\"song title\",\"query\":\"YouTube Music search query or link\",\"reason\":\"why it fits\"}],\"playlists\":[{\"name\":\"playlist name\",\"titles\":[\"song title\"]}]}. " +
                "Options are songs the user can play or save offline. Only include playlists when asked to organize saved songs. " +
                "Every song must be searchable on YouTube Music. Use at most 8 options. When a picture is attached, identify the song or mood and suggest matching songs."
    }
}

/** Matches AI playlist suggestions to saved songs by title. */
object PlaylistMatcher {
    fun match(saved: List<Track>, suggestions: List<AiSuggestedPlaylist>): List<Pair<String, List<Track>>> {
        return suggestions.mapNotNull { suggestion ->
            val matched = suggestion.titles.mapNotNull { title ->
                saved.firstOrNull { it.title.equals(title, ignoreCase = true) }
                    ?: saved.firstOrNull { it.title.contains(title, ignoreCase = true) || title.contains(it.title, ignoreCase = true) }
            }.distinctBy { it.key }
            if (matched.isEmpty()) null else suggestion.name.ifBlank { "AI playlist" } to matched
        }
    }
}
