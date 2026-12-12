package com.sourcemusic.app.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class HttpTokenEndpoint(
    private val client: OkHttpClient,
    private val tokenUrl: String,
    private val clientId: String,
    private val clock: () -> Long = System::currentTimeMillis,
) : TokenEndpoint {

    override suspend fun exchangeCode(code: String, codeVerifier: String, redirectUri: String) = post(
        FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("code_verifier", codeVerifier)
            .add("redirect_uri", redirectUri)
            .add("client_id", clientId)
            .build(),
    )

    override suspend fun refresh(refreshToken: String) = post(
        FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", clientId)
            .build(),
    )

    private suspend fun post(body: FormBody): TokenSet = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(tokenUrl).post(body).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw AuthException("Token endpoint HTTP ${response.code}")
            val json = JSONObject(text)
            TokenSet(
                accessToken = json.getString("access_token"),
                refreshToken = json.optString("refresh_token").ifBlank { null },
                expiresAtEpochMs = clock() + json.optLong("expires_in", 3600L) * 1000L,
            )
        }
    }
}
