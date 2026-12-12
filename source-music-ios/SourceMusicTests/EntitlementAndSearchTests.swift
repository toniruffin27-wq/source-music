import XCTest
@testable import SourceMusic

private final class CountingRepo: SevenDigitalRepository {
    let inner: SandboxPreviewRepository
    var subscriptionChecks = 0
    var fullStreamCalls = 0
    var searchCalls: [(String, Int, Int)] = []
    var subscriptionFails = false
    var isSandboxPreview: Bool { true }

    init(_ status: SubscriptionStatus) { inner = SandboxPreviewRepository(subscriptionStatus: status) }

    func search(query: String, page: Int, pageSize: Int) async throws -> SearchPage {
        searchCalls.append((query, page, pageSize))
        return try await inner.search(query: query, page: page, pageSize: pageSize)
    }
    func subscription() async throws -> Subscription {
        subscriptionChecks += 1
        if subscriptionFails { throw SevenDigitalError.http(500) }
        return try await inner.subscription()
    }
    func previewStream(trackId: String) async throws -> StreamGrant { try await inner.previewStream(trackId: trackId) }
    func fullStream(trackId: String) async throws -> StreamGrant {
        fullStreamCalls += 1
        return try await inner.fullStream(trackId: trackId)
    }
    func offlineManifest(trackId: String) async throws -> OfflineManifest { try await inner.offlineManifest(trackId: trackId) }
    func purchases() async throws -> [LockerItem] { try await inner.purchases() }
    func locker() async throws -> [LockerItem] { try await inner.locker() }
    func artistBio(artistId: String) async throws -> String? { try await inner.artistBio(artistId: artistId) }
    func releaseReview(releaseId: String) async throws -> String? { try await inner.releaseReview(releaseId: releaseId) }
    func radioStations() async throws -> [RadioStation] { try await inner.radioStations() }
    func radioTracks(stationId: String) async throws -> [Track] { try await inner.radioTracks(stationId: stationId) }
}

final class EntitlementGateTests: XCTestCase {
    func testActiveSubscriberGetsFullTrack() async throws {
        let repo = CountingRepo(.active)
        let decision = try await EntitlementGate(repo: repo).resolvePlayback(trackId: "t1")
        guard case .full(let grant) = decision else { return XCTFail("expected full") }
        XCTAssertFalse(grant.isPreview)
        XCTAssertEqual(repo.fullStreamCalls, 1)
    }

    func testLapsedSubscriptionDegradesTo30sPreview() async throws {
        let repo = CountingRepo(.lapsed)
        let decision = try await EntitlementGate(repo: repo).resolvePlayback(trackId: "t1")
        guard case .preview(let grant, let reason) = decision else { return XCTFail("expected preview") }
        XCTAssertTrue(grant.isPreview)
        XCTAssertEqual(grant.maxDuration, 30)
        XCTAssertTrue(reason.contains("lapsed"))
        XCTAssertEqual(repo.fullStreamCalls, 0)
    }

    func testSignedOutAndFailuresGetPreview() async throws {
        let none = try await EntitlementGate(repo: CountingRepo(.none)).resolvePlayback(trackId: "t1")
        XCTAssertTrue(none.grant.isPreview)
        let failing = CountingRepo(.active)
        failing.subscriptionFails = true
        let degraded = try await EntitlementGate(repo: failing).resolvePlayback(trackId: "t1")
        XCTAssertEqual(degraded.grant.maxDuration, 30)
    }

    func testEveryPlaybackAndSaveChecksSubscription() async throws {
        let repo = CountingRepo(.active)
        let gate = EntitlementGate(repo: repo)
        _ = try await gate.resolvePlayback(trackId: "a")
        _ = try await gate.resolvePlayback(trackId: "b")
        _ = await gate.checkSaveForOffline()
        XCTAssertEqual(repo.subscriptionChecks, 3)
        let lapsed = await EntitlementGate(repo: CountingRepo(.lapsed)).checkSaveForOffline()
        XCTAssertNotEqual(lapsed, .allowed)
    }
}

@MainActor
final class SearchViewModelTests: XCTestCase {
    func testTypingIsDebounced() async throws {
        let repo = CountingRepo(.active)
        let vm = SearchViewModel(repo: repo)
        vm.queryChanged("p")
        try await Task.sleep(nanoseconds: 50_000_000)
        vm.queryChanged("pe")
        try await Task.sleep(nanoseconds: 50_000_000)
        vm.queryChanged("peach")
        try await Task.sleep(nanoseconds: 150_000_000)
        XCTAssertEqual(repo.searchCalls.count, 0, "nothing before 300 ms of quiet")
        try await Task.sleep(nanoseconds: 500_000_000)
        XCTAssertEqual(repo.searchCalls.count, 1)
        XCTAssertEqual(repo.searchCalls.first?.0, "peach")
        XCTAssertEqual(repo.searchCalls.first?.2, 50)
        XCTAssertEqual(SearchViewModel.debounceMilliseconds, 300)
    }

    func testPaginatesFiftyAtATime() async throws {
        let repo = CountingRepo(.active)
        let vm = SearchViewModel(repo: repo, debounceMilliseconds: 1)
        vm.queryChanged("sandbox")
        try await Task.sleep(nanoseconds: 300_000_000)
        let total = try await SandboxPreviewRepository().search(query: "sandbox", page: 1, pageSize: 50).totalItems
        XCTAssertEqual(vm.items.count, 50)
        XCTAssertTrue(vm.hasMore)
        while vm.hasMore {
            await vm.loadNextPage()
        }
        XCTAssertEqual(vm.items.count, total)
        XCTAssertEqual(repo.searchCalls.map { $0.1 }, Array(1...repo.searchCalls.count))
        XCTAssertTrue(repo.searchCalls.allSatisfy { $0.2 == 50 })
    }
}
