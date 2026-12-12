import Foundation

enum PlaybackDecision: Equatable {
    case full(StreamGrant)
    case preview(StreamGrant, reason: String)

    var grant: StreamGrant {
        switch self {
        case .full(let g): return g
        case .preview(let g, _): return g
        }
    }
}

enum OfflineDecision: Equatable {
    case allowed
    case denied(String)
}

/// Every playback and Save for Offline checks /user/subscription. Anything but active (lapsed,
/// signed out, network failure) degrades gracefully to the 30 s preview.
final class EntitlementGate {
    private let repo: SevenDigitalRepository

    init(repo: SevenDigitalRepository) {
        self.repo = repo
    }

    func currentSubscription() async -> Subscription {
        (try? await repo.subscription()) ?? Subscription(status: .none)
    }

    func resolvePlayback(trackId: String) async throws -> PlaybackDecision {
        let subscription = await currentSubscription()
        if subscription.status == .active {
            if let full = try? await repo.fullStream(trackId: trackId) {
                return .full(full)
            }
            return try await preview(trackId, reason: "Full stream unavailable - playing 30s preview")
        }
        let reason = subscription.status == .lapsed
            ? "Subscription lapsed - playing 30s preview"
            : "Sign in with a subscription for full tracks - playing 30s preview"
        return try await preview(trackId, reason: reason)
    }

    private func preview(_ trackId: String, reason: String) async throws -> PlaybackDecision {
        var grant = try await repo.previewStream(trackId: trackId)
        grant = StreamGrant(trackId: grant.trackId, url: grant.url, isPreview: true, maxDuration: previewLimitSeconds)
        return .preview(grant, reason: reason)
    }

    func checkSaveForOffline() async -> OfflineDecision {
        switch await currentSubscription().status {
        case .active: return .allowed
        case .lapsed: return .denied("Subscription lapsed - Save for Offline needs an active subscription")
        case .none: return .denied("Save for Offline needs an active subscription")
        }
    }
}
