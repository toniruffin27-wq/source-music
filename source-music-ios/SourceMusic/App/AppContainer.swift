import Foundation

@MainActor
final class AppContainer {
    let keys: APIKeyStore
    let controller: MusicController
    let lockGate: LockGate
    let issueReporter: EcoIssueReporter
    let settings: PlaybackSettings
    let youTube: YouTubeHost?

    init(keys: APIKeyStore, controller: MusicController, lockGate: LockGate, issueReporter: EcoIssueReporter,
         settings: PlaybackSettings = InMemoryPlaybackSettings(), embedYouTube: Bool) {
        self.keys = keys
        self.controller = controller
        self.lockGate = lockGate
        self.issueReporter = issueReporter
        self.settings = settings
        self.youTube = embedYouTube ? YouTubeHost(controller: controller) : nil
    }

    /// Build-time default key for YouTube search (injected by CI; blank in source control).
    struct DefaultKeys: Sendable {
        var youTube = ""

        static func fromInfoPlist() -> DefaultKeys {
            let v = (Bundle.main.object(forInfoDictionaryKey: "DefaultYouTubeAPIKey") as? String ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return DefaultKeys(youTube: v.hasPrefix("$(") ? "" : v)
        }
    }

    nonisolated static func catalogs(http: HTTPGetter, keys: APIKeyStore, defaults: DefaultKeys = DefaultKeys()) -> [MusicSource: MusicCatalog] {
        func pick(_ user: String, _ fallback: String) -> String {
            user.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? fallback : user
        }
        return [
            .youtube: YouTubeDataAPIClient(http: http, apiKey: { pick(keys.youTubeAPIKey, defaults.youTube) }),
        ]
    }

    /// -uiTesting: in-memory keys, a fresh library folder, a local fixture catalog, a same-size
    /// placeholder instead of the networked YouTube web player, and an in-memory lock.
    static func live() -> AppContainer {
        let uiTesting = ProcessInfo.processInfo.arguments.contains("-uiTesting")
        let keys: APIKeyStore = uiTesting ? InMemoryAPIKeyStore() : KeychainAPIKeyStore()
        let settings: PlaybackSettings = uiTesting ? InMemoryPlaybackSettings() : UserDefaultsPlaybackSettings()
        let fm = FileManager.default
        let dir: URL
        let support: URL
        if uiTesting {
            dir = fm.temporaryDirectory.appendingPathComponent("offline-" + UUID().uuidString)
            support = fm.temporaryDirectory.appendingPathComponent("ecosystem-" + UUID().uuidString)
        } else {
            let base = (try? fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
                ?? fm.temporaryDirectory
            // Keep the original folder name so existing saved/offline items survive the upgrade.
            dir = base.appendingPathComponent("Offline")
            support = base
        }
        let offline = OfflineLibrary(dir: dir)
        let defaults: DefaultKeys = uiTesting ? DefaultKeys() : DefaultKeys.fromInfoPlist()
        let catalogs: [MusicSource: MusicCatalog] = uiTesting
            ? [.youtube: UITestCatalog()]
            : Self.catalogs(http: URLSessionGetter(), keys: keys, defaults: defaults)
        let reporter = EcoIssueReporter(
            outbox: EcoIssueOutbox(fileURL: support.appendingPathComponent("ecosystem/issues.json")),
            pat: { keys.githubPat },
            onWarning: { _ in
                EcoNotify.status(
                    title: "Source Music issue queued",
                    body: "A problem was saved on this device. It will be sent when GitHub is available."
                )
            },
            appVersion: (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? ""
        )
        if !uiTesting { EcoNotify.requestAuthorization() }
        let controller = MusicController(catalogs: catalogs, engine: AVPlaybackEngine(), offline: offline,
                                        reporter: reporter, settings: settings)
        let center = SystemNowPlayingCenter(controller: controller)
        controller.nowPlayingPublisher = center
        let lock = uiTesting ? LockGate() : LockGate(store: UserDefaultsLockStateStore())
        return AppContainer(keys: keys, controller: controller, lockGate: lock, issueReporter: reporter,
                            settings: settings, embedYouTube: !uiTesting)
    }
}

/// Test-only catalog for -uiTesting. Never used in normal app runs.
private struct UITestCatalog: MusicCatalog {
    var source: MusicSource { .youtube }

    func search(_ query: String) async throws -> SearchResult {
        let all = [
            Track(id: "fixture-yt-1", source: .youtube, title: "Golden Hour", artist: "Kate Radio",
                  durationSec: 180, youtubeVideoId: "jfKfPfyJRdk"),
            Track(id: "fixture-yt-2", source: .youtube, title: "Peach Sky", artist: "Kate Radio",
                  durationSec: 200, youtubeVideoId: "jfKfPfyJRdk"),
        ]
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let found = q.isEmpty ? all : all.filter {
            $0.title.localizedCaseInsensitiveContains(q) || $0.artist.localizedCaseInsensitiveContains(q)
        }
        return SearchResult(tracks: found)
    }
}
