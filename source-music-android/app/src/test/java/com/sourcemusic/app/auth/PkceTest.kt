package com.sourcemusic.app.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {
    @Test
    fun challengeMatchesRfc7636AppendixB() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challengeS256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun verifierIsUrlSafeAndWithinLength() {
        val v = Pkce.generateVerifier()
        assertEquals(43, v.length)
        assertTrue(v.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertNotEquals(v, Pkce.generateVerifier())
    }

    @Test
    fun base64UrlHasNoPadding() {
        assertEquals("Zg", Pkce.base64Url("f".toByteArray()))
        assertEquals("Zm8", Pkce.base64Url("fo".toByteArray()))
        assertEquals("Zm9v", Pkce.base64Url("foo".toByteArray()))
        assertEquals("-_8", Pkce.base64Url(byteArrayOf(0xfb.toByte(), 0xff.toByte())))
    }

    @Test
    fun methodIsS256() = assertEquals("S256", Pkce.METHOD)
}
