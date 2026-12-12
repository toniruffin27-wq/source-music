import XCTest
@testable import SourceMusic

final class OfflineTests: XCTestCase {
    private func makeManager(status: SubscriptionStatus, scheduler: RecordingRenewalScheduler,
                             store: MetadataStore, now: Date) -> (OfflineManager, SandboxPreviewRepository, OfflineFileStore) {
        let repo = SandboxPreviewRepository(subscriptionStatus: status)
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("offline-\(UUID().uuidString)")
        let files = OfflineFileStore(rootDirectory: dir)
        let manager = OfflineManager(repo: repo, gate: EntitlementGate(repo: repo), metadata: store,
                                     persister: SandboxSegmentPersister(store: files), fileStore: files,
                                     scheduler: scheduler, now: { now })
        return (manager, repo, files)
    }

    func testSaveForOfflineStores30DayLicenseAndSchedulesRenewal() async throws {
        let scheduler = RecordingRenewalScheduler()
        let store = MetadataStore(inMemory: true)
        let now = Date(timeIntervalSince1970: 1_000_000)
        let (manager, repo, _) = makeManager(status: .active, scheduler: scheduler, store: store, now: now)
        let track = try XCTUnwrap(repo.track(id: "sandbox-track-8"))
        let result = await manager.saveForOffline(track)
        XCTAssertEqual(result, .saved("sandbox-track-8"))
        let saved = try XCTUnwrap(store.offlineTrack(id: "sandbox-track-8"))
        XCTAssertEqual(saved.licenseExpiresAt, now.addingTimeInterval(30 * 24 * 3600))
        XCTAssertEqual(scheduler.calls, 1)
    }

    func testSaveDeniedWhenLapsed() async throws {
        let scheduler = RecordingRenewalScheduler()
        let store = MetadataStore(inMemory: true)
        let (manager, repo, _) = makeManager(status: .lapsed, scheduler: scheduler, store: store, now: Date())
        let result = await manager.saveForOffline(try XCTUnwrap(repo.track(id: "sandbox-track-1")))
        guard case .denied = result else { return XCTFail("expected denied") }
        XCTAssertTrue(store.offlineTracks().isEmpty)
        XCTAssertEqual(scheduler.calls, 0)
    }

    func testRenewalOnlyWhileSubscribed() async throws {
        let store = MetadataStore(inMemory: true)
        let now = Date(timeIntervalSince1970: 0)
        let (manager, repo, _) = makeManager(status: .active, scheduler: RecordingRenewalScheduler(), store: store, now: now)
        _ = await manager.saveForOffline(try XCTUnwrap(repo.track(id: "sandbox-track-2")))
        let renewed = await manager.renewAllLicenses()
        XCTAssertEqual(renewed, 1)
        repo.subscriptionStatus = .lapsed
        let renewedLapsed = await manager.renewAllLicenses()
        XCTAssertEqual(renewedLapsed, 0)
    }

    func testBackgroundRenewalRequestIs30DaysOut() {
        let now = Date(timeIntervalSince1970: 0)
        let request = LicenseRenewalScheduler.makeRequest(now: now)
        XCTAssertEqual(request.identifier, "com.sourcemusic.app.license-renewal")
        XCTAssertEqual(request.earliestBeginDate, now.addingTimeInterval(30 * 24 * 3600))
    }

    func testOfflineFilesWrittenWithCompleteProtection() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("protect-\(UUID().uuidString)")
        let files = OfflineFileStore(rootDirectory: dir)
        try files.write(Data("x".utf8), name: "a.seg")
        XCTAssertEqual(files.read(name: "a.seg"), Data("x".utf8))
        // The Simulator may not report protection attributes; on device this must be .complete.
        if let protection = files.protection(ofFileNamed: "a.seg") {
            XCTAssertEqual(protection, .complete)
        }
        let values = try files.rootDirectory.resourceValues(forKeys: [.isExcludedFromBackupKey])
        XCTAssertEqual(values.isExcludedFromBackup, true)
    }
}

final class ModelAndCacheTests: XCTestCase {
    func testArtworkSizesDerivedFromAnySize() {
        let a = Artwork.fromAnySize("https://img.example/sleeve/0012345_200.jpg")
        XCTAssertEqual(a.small200?.absoluteString, "https://img.example/sleeve/0012345_200.jpg")
        XCTAssertEqual(a.large600?.absoluteString, "https://img.example/sleeve/0012345_600.jpg")
        XCTAssertEqual(a.xl1200?.absoluteString, "https://img.example/sleeve/0012345_1200.jpg")
    }

    func testDurationFormatting() {
        XCTAssertEqual(formatDuration(185), "3:05")
        XCTAssertEqual(formatDuration(3723), "1:02:03")
    }

    func testParserReadsSearchResults() throws {
        let json = """
        {"searchResults":{"page":1,"pageSize":50,"totalItems":120,"searchResult":[
          {"type":"track","track":{"id":"11","title":"Song","duration":185,"explicitContent":true,
            "artist":{"id":"a1","name":"Band"},"release":{"id":"r1","title":"LP","image":"https://img/x_50.jpg"},
            "price":{"priceTier":"Tier A"}}},
          {"type":"artist","artist":{"id":"a2","name":"Other"}}
        ]}}
        """
        let object = try XCTUnwrap(try JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any])
        let page = SevenDigitalParser.searchPage(object, page: 1, pageSize: 50)
        XCTAssertEqual(page.items.count, 2)
        XCTAssertTrue(page.hasMore)
        guard case .track(let t) = page.items[0] else { return XCTFail("expected track") }
        XCTAssertTrue(t.explicit)
        XCTAssertEqual(t.priceTier, "Tier A")
        XCTAssertEqual(t.artwork.large600?.absoluteString, "https://img/x_600.jpg")
    }

    func testCoreDataCachesBios() async {
        let store = MetadataStore(inMemory: true)
        let cache = MetadataCache(repo: SandboxPreviewRepository(), store: store)
        let bio = await cache.artistBio("sandbox-artist-1")
        XCTAssertEqual(bio, "Sandbox Preview biography for sandbox-artist-1.")
        XCTAssertEqual(store.cachedText(entity: "ArtistBio", key: "artistId", id: "sandbox-artist-1", maxAge: 3600), bio)
    }

    func testCrossfadeCurveIsFiveSecondEqualPower() {
        XCTAssertEqual(CrossfadeCurve.duration, 5)
        let start = CrossfadeCurve.volumes(elapsed: 0)
        XCTAssertEqual(start.outgoing, 1, accuracy: 0.0001)
        XCTAssertEqual(start.incoming, 0, accuracy: 0.0001)
        let end = CrossfadeCurve.volumes(elapsed: 5)
        XCTAssertEqual(end.incoming, 1, accuracy: 0.0001)
        let mid = CrossfadeCurve.volumes(elapsed: 2.5)
        XCTAssertEqual(mid.outgoing * mid.outgoing + mid.incoming * mid.incoming, 1, accuracy: 0.001)
        XCTAssertTrue(CrossfadeCurve.shouldStart(position: 195, itemDuration: 200))
        XCTAssertFalse(CrossfadeCurve.shouldStart(position: 100, itemDuration: 200))
    }
}
