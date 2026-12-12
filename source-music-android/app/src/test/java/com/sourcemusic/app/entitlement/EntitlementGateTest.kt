package com.sourcemusic.app.entitlement

import com.sourcemusic.app.data.model.PREVIEW_LIMIT_MS
import com.sourcemusic.app.data.model.StreamGrant
import com.sourcemusic.app.data.model.Subscription
import com.sourcemusic.app.data.model.SubscriptionStatus
import com.sourcemusic.app.data.sandbox.SandboxPreviewRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementGateTest {
    private class CountingRepo(status: SubscriptionStatus, val subscriptionFails: Boolean = false) : com.sourcemusic.app.data.SevenDigitalRepository by SandboxPreviewRepository(status) {
        var subscriptionChecks = 0
        var fullStreamCalls = 0
        private val delegate = SandboxPreviewRepository(status)
        override suspend fun subscription(): Subscription {
            subscriptionChecks++
            if (subscriptionFails) throw RuntimeException("network")
            return delegate.subscription()
        }
        override suspend fun fullStream(trackId: String): StreamGrant {
            fullStreamCalls++
            return delegate.fullStream(trackId)
        }
    }

    @Test
    fun activeSubscriberGetsFullTrack() = runTest {
        val repo = CountingRepo(SubscriptionStatus.ACTIVE)
        val d = EntitlementGate(repo).resolvePlayback("t1")
        assertTrue(d is PlaybackDecision.Full)
        assertFalse(d.grant.isPreview)
        assertEquals(1, repo.fullStreamCalls)
    }

    @Test
    fun lapsedSubscriptionDegradesTo30sPreview() = runTest {
        val repo = CountingRepo(SubscriptionStatus.LAPSED)
        val d = EntitlementGate(repo).resolvePlayback("t1")
        assertTrue(d is PlaybackDecision.Preview)
        assertTrue(d.grant.isPreview)
        assertEquals(PREVIEW_LIMIT_MS, d.grant.maxDurationMs)
        assertEquals(30_000L, d.grant.maxDurationMs)
        assertEquals(0, repo.fullStreamCalls)
        assertTrue((d as PlaybackDecision.Preview).reason.contains("lapsed"))
    }

    @Test
    fun unauthenticatedUserGetsPreview() = runTest {
        val d = EntitlementGate(CountingRepo(SubscriptionStatus.NONE)).resolvePlayback("t1")
        assertTrue(d is PlaybackDecision.Preview)
        assertEquals(30_000L, d.grant.maxDurationMs)
    }

    @Test
    fun subscriptionCheckFailureDegradesGracefully() = runTest {
        val d = EntitlementGate(CountingRepo(SubscriptionStatus.ACTIVE, subscriptionFails = true)).resolvePlayback("t1")
        assertTrue(d is PlaybackDecision.Preview)
    }

    @Test
    fun everyPlaybackAndSaveChecksSubscription() = runTest {
        val repo = CountingRepo(SubscriptionStatus.ACTIVE)
        val gate = EntitlementGate(repo)
        gate.resolvePlayback("a")
        gate.resolvePlayback("b")
        gate.checkSaveForOffline()
        assertEquals(3, repo.subscriptionChecks)
    }

    @Test
    fun saveForOfflineDeniedWhenLapsed() = runTest {
        assertTrue(EntitlementGate(CountingRepo(SubscriptionStatus.LAPSED)).checkSaveForOffline() is OfflineDecision.Denied)
        assertEquals(OfflineDecision.Allowed, EntitlementGate(CountingRepo(SubscriptionStatus.ACTIVE)).checkSaveForOffline())
    }
}
