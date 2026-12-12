import Foundation

/// Manual dependency graph. Live 7digital client unless the consumer key is blank (Sandbox Preview).
final class AppContainer {
    let config: AppConfig
    let repository: SevenDigitalRepository
    let auth: AuthManager?
    let metadataStore: MetadataStore
    let metadata: MetadataCache
    let gate: EntitlementGate
    let engine: PlaybackEngine
    let offline: OfflineManager
    let fileStore: OfflineFileStore

    init(config: AppConfig, repository: SevenDigitalRepository, auth: AuthManager?, metadataStore: MetadataStore,
         engine: PlaybackEngine, fileStore: OfflineFileStore, persister: SegmentPersisting,
         scheduler: RenewalScheduling, keyCache: FairPlayLicenseCache?) {
        self.config = config
        self.repository = repository
        self.auth = auth
        self.metadataStore = metadataStore
        self.metadata = MetadataCache(repo: repository, store: metadataStore)
        self.gate = EntitlementGate(repo: repository)
        self.engine = engine
        self.fileStore = fileStore
        self.offline = OfflineManager(repo: repository, gate: gate, metadata: metadataStore, persister: persister,
                                      fileStore: fileStore, scheduler: scheduler, keyCache: keyCache)
    }

    static func live(arguments: [String] = ProcessInfo.processInfo.arguments) -> AppContainer {
        let config = AppConfig.fromBundle()
        if arguments.contains("-uiTesting") {
            return sandbox(status: arguments.contains("-sandboxLapsed") ? .lapsed : .active, inMemory: true)
        }
        if config.useSandboxPreview {
            return sandbox(status: .active, inMemory: false)
        }
        let fileStore = OfflineFileStore()
        let auth = AuthManager(
            authorizeEndpoint: config.authorizeEndpoint,
            clientId: config.consumerKey,
            redirectURI: config.redirectURI,
            store: KeychainTokenStore(),
            endpoint: HTTPTokenEndpoint(tokenURL: config.tokenEndpoint, clientId: config.consumerKey)
        )
        let keyCache = FairPlayLicenseCache(store: fileStore, certificateURL: config.fairPlayCertificateURL) {
            config.apiBaseURL.appendingPathComponent("track/license")
        }
        return AppContainer(
            config: config,
            repository: RemoteSevenDigitalRepository(config: config, auth: auth),
            auth: auth,
            metadataStore: MetadataStore(),
            engine: AVPlaybackEngine(keyCache: keyCache),
            fileStore: fileStore,
            persister: HLSSegmentPersister(keyCache: keyCache),
            scheduler: LicenseRenewalScheduler(),
            keyCache: keyCache
        )
    }

    static func sandbox(status: SubscriptionStatus, inMemory: Bool,
                        engine: PlaybackEngine = AVPlaybackEngine(),
                        scheduler: RenewalScheduling = LicenseRenewalScheduler()) -> AppContainer {
        let fileStore = OfflineFileStore()
        return AppContainer(
            config: AppConfig.fromBundle(),
            repository: SandboxPreviewRepository(subscriptionStatus: status),
            auth: nil,
            metadataStore: MetadataStore(inMemory: inMemory),
            engine: engine,
            fileStore: fileStore,
            persister: SandboxSegmentPersister(store: fileStore),
            scheduler: scheduler,
            keyCache: nil
        )
    }
}
