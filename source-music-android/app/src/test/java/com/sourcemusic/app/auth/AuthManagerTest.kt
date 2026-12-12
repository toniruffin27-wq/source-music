package com.sourcemusic.app.auth

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.URLDecoder

class AuthManagerTest {
    private class FakeEndpoint(var failRefresh: Boolean = false) : TokenEndpoint {
        var refreshCalls = 0
        var lastVerifier: String? = null
        override suspend fun exchangeCode(code: String, codeVerifier: String, redirectUri: String): TokenSet {
            lastVerifier = codeVerifier
            return TokenSet("access-1", "refresh-1", 10_000_000L)
        }
        override suspend fun refresh(refreshToken: String): TokenSet {
            refreshCalls++
            delay(50)
            if (failRefresh) throw AuthException("revoked")
            return TokenSet("access-refreshed", null, 20_000_000L)
        }
    }

    private fun manager(store: TokenStore, endpoint: TokenEndpoint, now: Long) = AuthManager(
        authorizeEndpoint = "https://account.example/oauth2/authorize",
        clientId = "key",
        redirectUri = "sourcemusic://oauth/callback",
        tokenStore = store,
        tokenEndpoint = endpoint,
        clock = { now },
    )

    private fun params(url: String): Map<String, String> = url.substringAfter('?').split('&').associate {
        val (k, v) = it.split('=', limit = 2)
        k to URLDecoder.decode(v, "UTF-8")
    }

    @Test
    fun authorizationUrlUsesPkceS256AndCodeExchangeSendsVerifier() = runTest {
        val endpoint = FakeEndpoint()
        val store = InMemoryTokenStore()
        val auth = manager(store, endpoint, 0L)
        val req = auth.beginAuthorization()
        val p = params(req.url)
        assertEquals("code", p["response_type"])
        assertEquals("S256", p["code_challenge_method"])
        assertEquals(Pkce.challengeS256(req.codeVerifier), p["code_challenge"])
        assertEquals(req.state, p["state"])
        auth.completeAuthorization("the-code", req.state)
        assertEquals(req.codeVerifier, endpoint.lastVerifier)
        assertTrue(auth.signedIn.value)
        assertEquals("access-1", store.load()?.accessToken)
    }

    @Test
    fun stateMismatchIsRejected() = runTest {
        val auth = manager(InMemoryTokenStore(), FakeEndpoint(), 0L)
        auth.beginAuthorization()
        try {
            auth.completeAuthorization("code", "forged")
            fail("expected AuthException")
        } catch (e: AuthException) {
            assertFalse(auth.signedIn.value)
        }
    }

    @Test
    fun validTokenIsReturnedWithoutRefresh() = runTest {
        val endpoint = FakeEndpoint()
        val auth = manager(InMemoryTokenStore(TokenSet("a", "r", 1_000_000L)), endpoint, 0L)
        assertEquals("a", auth.validAccessToken())
        assertEquals(0, endpoint.refreshCalls)
    }

    @Test
    fun expiringTokenIsRefreshedSilentlyOnceForConcurrentCallers() = runTest {
        val endpoint = FakeEndpoint()
        val store = InMemoryTokenStore(TokenSet("old", "refresh-1", 30_000L))
        val auth = manager(store, endpoint, 0L) // expires within 60 s skew
        val tokens = (1..5).map { async { auth.validAccessToken() } }.awaitAll()
        assertTrue(tokens.all { it == "access-refreshed" })
        assertEquals(1, endpoint.refreshCalls)
        assertEquals("refresh-1", store.load()?.refreshToken) // refresh token kept when server omits it
    }

    @Test
    fun failedRefreshSignsOut() = runTest {
        val store = InMemoryTokenStore(TokenSet("old", "refresh-1", 0L))
        val auth = manager(store, FakeEndpoint(failRefresh = true), 100_000L)
        assertNull(auth.validAccessToken())
        assertNull(store.load())
        assertFalse(auth.signedIn.value)
    }
}
