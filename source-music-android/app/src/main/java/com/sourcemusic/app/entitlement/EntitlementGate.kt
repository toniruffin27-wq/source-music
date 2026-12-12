package com.sourcemusic.app.entitlement

import com.sourcemusic.app.data.SevenDigitalRepository
import com.sourcemusic.app.data.model.PREVIEW_LIMIT_MS
import com.sourcemusic.app.data.model.StreamGrant
import com.sourcemusic.app.data.model.Subscription
import com.sourcemusic.app.data.model.SubscriptionStatus

sealed interface PlaybackDecision {
    val grant: StreamGrant
    data class Full(override val grant: StreamGrant) : PlaybackDecision
    data class Preview(override val grant: StreamGrant, val reason: String) : PlaybackDecision
}

sealed interface OfflineDecision {
    data object Allowed : OfflineDecision
    data class Denied(val reason: String) : OfflineDecision
}

/**
 * Every playback and every Save for Offline goes through here. /user/subscription is checked each time;
 * anything other than ACTIVE (lapsed, signed out, network failure) degrades gracefully to the 30 s preview.
 */
class EntitlementGate(private val repo: SevenDigitalRepository) {

    suspend fun currentSubscription(): Subscription =
        runCatching { repo.subscription() }.getOrElse { Subscription(SubscriptionStatus.NONE) }

    suspend fun resolvePlayback(trackId: String): PlaybackDecision {
        val sub = currentSubscription()
        if (sub.status == SubscriptionStatus.ACTIVE) {
            val full = runCatching { repo.fullStream(trackId) }.getOrNull()
            if (full != null && full.url.isNotBlank()) return PlaybackDecision.Full(full.copy(isPreview = false))
            return preview(trackId, "Full stream unavailable - playing 30s preview")
        }
        val reason = when (sub.status) {
            SubscriptionStatus.LAPSED -> "Subscription lapsed - playing 30s preview"
            else -> "Sign in with a subscription for full tracks - playing 30s preview"
        }
        return preview(trackId, reason)
    }

    private suspend fun preview(trackId: String, reason: String): PlaybackDecision.Preview {
        val p = repo.previewStream(trackId)
        return PlaybackDecision.Preview(p.copy(isPreview = true, maxDurationMs = PREVIEW_LIMIT_MS, drm = null), reason)
    }

    suspend fun checkSaveForOffline(): OfflineDecision = when (currentSubscription().status) {
        SubscriptionStatus.ACTIVE -> OfflineDecision.Allowed
        SubscriptionStatus.LAPSED -> OfflineDecision.Denied("Subscription lapsed - Save for Offline needs an active subscription")
        SubscriptionStatus.NONE -> OfflineDecision.Denied("Save for Offline needs an active subscription")
    }
}
