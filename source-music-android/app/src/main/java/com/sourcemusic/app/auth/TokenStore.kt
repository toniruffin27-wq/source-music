package com.sourcemusic.app.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

data class TokenSet(val accessToken: String, val refreshToken: String?, val expiresAtEpochMs: Long)

interface TokenStore {
    fun load(): TokenSet?
    fun save(tokens: TokenSet)
    fun clear()
}

/** Refresh + access tokens encrypted at rest with EncryptedSharedPreferences (AES256-GCM, Android Keystore master key). */
class EncryptedTokenStore(context: Context) : TokenStore {
    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            "source_music_tokens",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun load(): TokenSet? {
        val access = prefs.getString(KEY_ACCESS, null) ?: return null
        return TokenSet(access, prefs.getString(KEY_REFRESH, null), prefs.getLong(KEY_EXPIRES, 0L))
    }

    override fun save(tokens: TokenSet) {
        prefs.edit()
            .putString(KEY_ACCESS, tokens.accessToken)
            .putString(KEY_REFRESH, tokens.refreshToken)
            .putLong(KEY_EXPIRES, tokens.expiresAtEpochMs)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EXPIRES = "expires_at"
    }
}

class InMemoryTokenStore(private var tokens: TokenSet? = null) : TokenStore {
    override fun load() = tokens
    override fun save(tokens: TokenSet) { this.tokens = tokens }
    override fun clear() { tokens = null }
}
