package com.sourcemusic.app.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URLEncoder

/** Network side of the OAuth token endpoint, abstracted for tests. */
interface TokenEndpoint {
    suspend fun exchangeCode(code: String, codeVerifier: String, redirectUri: String): TokenSet
    suspend fun refresh(refreshToken: String): TokenSet
}

data class AuthorizationRequest(val url: String, val state: String, val codeVerifier: String)

class AuthException(message: String) : Exception(message)

/**
 * OAuth 2.0 Authorization Code + PKCE (S256) against the 7digital identity server.
 * [validAccessToken] silently refreshes tokens that expire within [refreshSkewMs]; concurrent callers share one refresh.
 */
class AuthManager(
    private val authorizeEndpoint: String,
    private val clientId: String,
    private val redirectUri: String,
    private val tokenStore: TokenStore,
    private val tokenEndpoint: TokenEndpoint,
    private val clock: () -> Long = System::currentTimeMillis,
    private val refreshSkewMs: Long = 60_000L,
) {
    private val mutex = Mutex()
    private var pending: AuthorizationRequest? = null
    private val _signedIn = MutableStateFlow(tokenStore.load() != null)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    fun beginAuthorization(scope: String = "catalogue user locker subscription stream"): AuthorizationRequest {
        val verifier = Pkce.generateVerifier()
        val state = Pkce.generateState()
        val url = authorizeEndpoint + "?" + listOf(
            "response_type" to "code",
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "scope" to scope,
            "state" to state,
            "code_challenge" to Pkce.challengeS256(verifier),
            "code_challenge_method" to Pkce.METHOD,
        ).joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
        return AuthorizationRequest(url, state, verifier).also { pending = it }
    }

    suspend fun completeAuthorization(code: String, returnedState: String) {
        val request = pending ?: throw AuthException("No authorization in progress")
        if (request.state != returnedState) throw AuthException("OAuth state mismatch")
        val tokens = tokenEndpoint.exchangeCode(code, request.codeVerifier, redirectUri)
        mutex.withLock {
            tokenStore.save(tokens)
            pending = null
            _signedIn.value = true
        }
    }

    /** Returns a usable access token, refreshing silently if needed; null when signed out or refresh failed. */
    suspend fun validAccessToken(): String? = mutex.withLock {
        val current = tokenStore.load() ?: return@withLock null
        if (current.expiresAtEpochMs - refreshSkewMs > clock()) return@withLock current.accessToken
        val refreshToken = current.refreshToken
        if (refreshToken == null) {
            signOutLocked()
            return@withLock null
        }
        try {
            val fresh = tokenEndpoint.refresh(refreshToken)
            val merged = if (fresh.refreshToken == null) fresh.copy(refreshToken = refreshToken) else fresh
            tokenStore.save(merged)
            merged.accessToken
        } catch (e: Exception) {
            signOutLocked()
            null
        }
    }

    suspend fun signOut() = mutex.withLock { signOutLocked() }

    private fun signOutLocked() {
        tokenStore.clear()
        _signedIn.value = false
    }
}
