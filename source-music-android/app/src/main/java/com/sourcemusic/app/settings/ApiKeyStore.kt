package com.sourcemusic.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** User-entered API keys. Stored encrypted; never logged, never sent anywhere except the matching API. */
interface ApiKeyStore {
    var youTubeApiKey: String
    var soundCloudToken: String
    var jamendoClientId: String
}

class InMemoryApiKeyStore : ApiKeyStore {
    override var youTubeApiKey: String = ""
    override var soundCloudToken: String = ""
    override var jamendoClientId: String = ""
}

class EncryptedApiKeyStore private constructor(private val prefs: SharedPreferences) : ApiKeyStore {
    override var youTubeApiKey: String
        get() = prefs.getString("youtube_api_key", "").orEmpty()
        set(v) { prefs.edit().putString("youtube_api_key", v.trim()).apply() }
    override var soundCloudToken: String
        get() = prefs.getString("soundcloud_token", "").orEmpty()
        set(v) { prefs.edit().putString("soundcloud_token", v.trim()).apply() }
    override var jamendoClientId: String
        get() = prefs.getString("jamendo_client_id", "").orEmpty()
        set(v) { prefs.edit().putString("jamendo_client_id", v.trim()).apply() }

    companion object {
        /** Falls back to memory-only (never plain-text disk) if the Android Keystore is unavailable. */
        fun create(context: Context): ApiKeyStore = try {
            val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedApiKeyStore(
                EncryptedSharedPreferences.create(
                    context, "source_music_api_keys", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                ),
            )
        } catch (e: Exception) {
            InMemoryApiKeyStore()
        }
    }
}
