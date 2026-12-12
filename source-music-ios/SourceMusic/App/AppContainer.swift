import Foundation

@MainActor
final class AppContainer {
    let keys: APIKeyStore
    let controller: MusicController
    let lockGate: LockGate
    let youTube: YouTubeHost?

    init(keys: APIKeyStore, controller: MusicController, lockGate: LockGate, embedYouTube: Bool) {
        self.keys = keys
        self.controller = controller
        self.lockGate = lockGate
        self.youTube = embedYouTube ? YouTubeHost(controller: controller) : nil
    }

    /// Build-time default keys (injected by CI from repository secrets; blank in source control).
    /// A key Kate enters in API Keys & Settings always wins over the default.
    struct DefaultKeys: Sendable {
        var youTube = ""
        var jamendo = ""

        static func fromInfoPlist() -> DefaultKeys {
            func value(_ k: String) -> String {
                let v = (Bundle.main.object(forInfoDictionaryKey: k) as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                return v.hasPrefix("$(") ? "" : v
            }
            return DefaultKeys(youTube: value("DefaultYouTubeAPIKey"), jamendo: value("DefaultJamendoClientID"))
        }
    }

    nonisolated static func catalogs(http: HTTPGetter, keys: APIKeyStore, defaults: DefaultKeys = DefaultKeys()) -> [MusicSource: MusicCatalog] {
        func pick(_ user: String, _ fallback: String) -> String {
            user.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? fallback : user
        }
        return [
            .youtube: YouTubeDataAPIClient(http: http, apiKey: { pick(keys.youTubeAPIKey, defaults.youTube) }),
            .soundcloud: SoundCloudAPIClient(http: http, token: { keys.soundCloudToken }),
            .jamendo: JamendoAPIClient(http: http, clientId: { pick(keys.jamendoClientId, defaults.jamendo) }),
        ]
    }

    /// -uiTesting: in-memory keys (labelled Demo/Preview tracks), a fresh offline folder, and a same-size
    /// placeholder instead of the networked YouTube web player.
    static func live() -> AppContainer {
        let uiTesting = ProcessInfo.processInfo.arguments.contains("-uiTesting")
        let keys: APIKeyStore = uiTesting ? InMemoryAPIKeyStore() : KeychainAPIKeyStore()
        let fm = FileManager.default
        let dir: URL
        if uiTesting {
            dir = fm.temporaryDirectory.appendingPathComponent("offline-" + UUID().uuidString)
        } else {
            let support = (try? fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
                ?? fm.temporaryDirectory
            dir = support.appendingPathComponent("Offline")
        }
        let offline = OfflineLibrary(dir: dir, downloader: LiveDownloader())
        let controller = MusicController(catalogs: catalogs(http: URLSessionGetter(), keys: keys, defaults: uiTesting ? DefaultKeys() : DefaultKeys.fromInfoPlist()), engine: AVPlaybackEngine(), offline: offline)
        return AppContainer(keys: keys, controller: controller, lockGate: LockGate(), embedYouTube: !uiTesting)
    }
}
