package com.sourcemusic.app.settings

import android.content.Context

/** User choices for playback, offline saving, AI and cloud backup. */
interface PlaybackSettings {
    var saveForOffline: Boolean
    var playInBackground: Boolean
    var autoDownloadQueue: Boolean
    var queueLimit: Int
    var autoRadio: Boolean
    var aiBaseUrl: String
    var aiModel: String
    var cloudBackupUrl: String

    companion object {
        const val MIN_QUEUE_LIMIT = 20
        const val MAX_QUEUE_LIMIT = 50
        const val DEFAULT_QUEUE_LIMIT = 30
        const val AUTO_DOWNLOAD_NEXT = 10
        const val DEFAULT_AI_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_AI_MODEL = "gpt-4o-mini"
    }
}

class InMemoryPlaybackSettings(
    override var saveForOffline: Boolean = true,
    override var playInBackground: Boolean = true,
    override var autoDownloadQueue: Boolean = false,
    queueLimit: Int = PlaybackSettings.DEFAULT_QUEUE_LIMIT,
    override var autoRadio: Boolean = true,
    override var aiBaseUrl: String = PlaybackSettings.DEFAULT_AI_BASE_URL,
    override var aiModel: String = PlaybackSettings.DEFAULT_AI_MODEL,
    override var cloudBackupUrl: String = "",
) : PlaybackSettings {
    private var queueLimitValue = queueLimit.coerceIn(PlaybackSettings.MIN_QUEUE_LIMIT, PlaybackSettings.MAX_QUEUE_LIMIT)
    override var queueLimit: Int
        get() = queueLimitValue
        set(v) { queueLimitValue = v.coerceIn(PlaybackSettings.MIN_QUEUE_LIMIT, PlaybackSettings.MAX_QUEUE_LIMIT) }
}

class PrefsPlaybackSettings(context: Context) : PlaybackSettings {
    private val prefs = context.applicationContext.getSharedPreferences("source_music_playback", Context.MODE_PRIVATE)

    override var saveForOffline: Boolean
        get() = prefs.getBoolean("save_for_offline", true)
        set(v) { prefs.edit().putBoolean("save_for_offline", v).apply() }

    override var playInBackground: Boolean
        get() = prefs.getBoolean("play_in_background", true)
        set(v) { prefs.edit().putBoolean("play_in_background", v).apply() }

    override var autoDownloadQueue: Boolean
        get() = prefs.getBoolean("auto_download_queue", false)
        set(v) { prefs.edit().putBoolean("auto_download_queue", v).apply() }

    override var queueLimit: Int
        get() = prefs.getInt("queue_limit", PlaybackSettings.DEFAULT_QUEUE_LIMIT)
            .coerceIn(PlaybackSettings.MIN_QUEUE_LIMIT, PlaybackSettings.MAX_QUEUE_LIMIT)
        set(v) { prefs.edit().putInt("queue_limit", v.coerceIn(PlaybackSettings.MIN_QUEUE_LIMIT, PlaybackSettings.MAX_QUEUE_LIMIT)).apply() }

    override var autoRadio: Boolean
        get() = prefs.getBoolean("auto_radio", true)
        set(v) { prefs.edit().putBoolean("auto_radio", v).apply() }

    override var aiBaseUrl: String
        get() = prefs.getString("ai_base_url", PlaybackSettings.DEFAULT_AI_BASE_URL).orEmpty().ifBlank { PlaybackSettings.DEFAULT_AI_BASE_URL }
        set(v) { prefs.edit().putString("ai_base_url", v.trim().ifBlank { PlaybackSettings.DEFAULT_AI_BASE_URL }).apply() }

    override var aiModel: String
        get() = prefs.getString("ai_model", PlaybackSettings.DEFAULT_AI_MODEL).orEmpty().ifBlank { PlaybackSettings.DEFAULT_AI_MODEL }
        set(v) { prefs.edit().putString("ai_model", v.trim().ifBlank { PlaybackSettings.DEFAULT_AI_MODEL }).apply() }

    override var cloudBackupUrl: String
        get() = prefs.getString("cloud_backup_url", "").orEmpty()
        set(v) { prefs.edit().putString("cloud_backup_url", v.trim()).apply() }
}
