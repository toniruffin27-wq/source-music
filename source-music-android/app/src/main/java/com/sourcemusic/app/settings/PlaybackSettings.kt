package com.sourcemusic.app.settings

import android.content.Context

/** User choices for offline saving and background playback. */
interface PlaybackSettings {
    var saveForOffline: Boolean
    var playInBackground: Boolean
}

class InMemoryPlaybackSettings(
    override var saveForOffline: Boolean = true,
    override var playInBackground: Boolean = false,
) : PlaybackSettings

class PrefsPlaybackSettings(context: Context) : PlaybackSettings {
    private val prefs = context.applicationContext.getSharedPreferences("source_music_playback", Context.MODE_PRIVATE)

    override var saveForOffline: Boolean
        get() = prefs.getBoolean("save_for_offline", true)
        set(v) { prefs.edit().putBoolean("save_for_offline", v).apply() }

    override var playInBackground: Boolean
        get() = prefs.getBoolean("play_in_background", false)
        set(v) { prefs.edit().putBoolean("play_in_background", v).apply() }
}
