package com.sourcemusic.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * On-device secrets: an optional YouTube Data API key for search, and an optional fine-grained
 * GitHub PAT used only to send IssueEvents to the Source Hub issues queue. Never logged.
 */
interface ApiKeyStore {
    var youTubeApiKey: String
    var githubPat: String
}

class InMemoryApiKeyStore : ApiKeyStore {
    override var youTubeApiKey: String = ""
    override var githubPat: String = ""
}

class EncryptedApiKeyStore private constructor(private val prefs: SharedPreferences) : ApiKeyStore {
    override var youTubeApiKey: String
        get() = prefs.getString("youtube_api_key", "").orEmpty()
        set(v) { prefs.edit().putString("youtube_api_key", v.trim()).apply() }
    override var githubPat: String
        get() = prefs.getString("github_pat", "").orEmpty()
        set(v) { prefs.edit().putString("github_pat", v.trim()).apply() }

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
