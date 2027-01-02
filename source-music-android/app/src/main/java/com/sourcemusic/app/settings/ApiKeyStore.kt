package com.sourcemusic.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * On-device secrets: optional YouTube, AI, AudD and cloud-backup keys, plus an optional
 * fine-grained GitHub PAT used only to send IssueEvents to the Source Hub issues queue. Never logged.
 */
interface ApiKeyStore {
    var youTubeApiKey: String
    var githubPat: String
    var aiApiKey: String
    var audDToken: String
    var backupCode: String
}

class InMemoryApiKeyStore : ApiKeyStore {
    override var youTubeApiKey: String = ""
    override var githubPat: String = ""
    override var aiApiKey: String = ""
    override var audDToken: String = ""
    override var backupCode: String = ""
}

class EncryptedApiKeyStore private constructor(private val prefs: SharedPreferences) : ApiKeyStore {
    private fun read(name: String): String = prefs.getString(name, "").orEmpty()
    private fun write(name: String, v: String) { prefs.edit().putString(name, v.trim()).apply() }

    override var youTubeApiKey: String
        get() = read("youtube_api_key")
        set(v) = write("youtube_api_key", v)
    override var githubPat: String
        get() = read("github_pat")
        set(v) = write("github_pat", v)
    override var aiApiKey: String
        get() = read("ai_api_key")
        set(v) = write("ai_api_key", v)
    override var audDToken: String
        get() = read("audd_token")
        set(v) = write("audd_token", v)
    override var backupCode: String
        get() = read("backup_code")
        set(v) = write("backup_code", v)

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
