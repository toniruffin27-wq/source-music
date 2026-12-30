import XCTest
@testable import SourceMusic

@MainActor
final class MusicControllerTests: XCTestCase {
    func testOnlyYouTubeMusicCatalogIsUsed() async {
        let c = Fixtures.controller(engine: FakePlaybackEngine())
        XCTAssertEqual(MusicSource.allCases, [.youtube])
        await c.runSearch("golden")
        XCTAssertEqual(c.search.results.count, 1)
        XCTAssertEqual(c.search.results[0].source, .youtube)
    }

    func testPlayingYouTubeMusicUsesOfficialPlayerNotNativeEngine() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        await c.runSearch("golden")
        await c.play(c.search.results, index: 0)
        XCTAssertTrue(c.nowPlaying.isPlaying)
        XCTAssertEqual(c.nowPlaying.track?.youtubeVideoId, "yt1")
        XCTAssertTrue(engine.played.isEmpty, "YouTube never goes through the native engine")
        XCTAssertGreaterThanOrEqual(engine.stopCount, 1)
    }

    func testOnlyAnExplicitPickChangesTheTrack() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        await c.runSearch("golden")
        await c.play(c.search.results, index: 0)
        await c.runSearch("peach")
        XCTAssertEqual(c.nowPlaying.track?.id, "yt1")
        await c.play(c.search.results, index: 0)
        XCTAssertEqual(c.nowPlaying.track?.id, "yt2")
    }

    func testBackgroundPausesYouTubeButKeepsLegacyLocalAudioPlaying() async throws {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        await c.play(Fixtures.tracks, index: 0)
        XCTAssertTrue(c.onAppBackgrounded())
        XCTAssertFalse(c.nowPlaying.isPlaying)

        let dir = Fixtures.tempDir()
        _ = try Fixtures.writeLegacyLibrary(dir: dir)
        let legacyEngine = FakePlaybackEngine()
        let legacy = Fixtures.controller(engine: legacyEngine, dir: dir)
        let legacyTrack = try XCTUnwrap(legacy.offline.tracks.first)
        await legacy.play([legacyTrack], index: 0)
        XCTAssertTrue(legacyTrack.isLocalAudioFile)
        XCTAssertTrue(legacyEngine.played.first?.isFileURL ?? false)
        XCTAssertFalse(legacy.onAppBackgrounded(), "legacy local audio may continue in the background")
        XCTAssertTrue(legacy.nowPlaying.isPlaying)

        legacy.pause()
        XCTAssertFalse(legacy.nowPlaying.isPlaying)
        XCTAssertEqual(legacyEngine.pauseCount, 1)
        legacy.resumeFromSystem()
        XCTAssertTrue(legacy.nowPlaying.isPlaying)
        legacy.setDucked(true)
        XCTAssertEqual(legacyEngine.lastVolume, 0.25)
        legacy.setDucked(false)
        XCTAssertEqual(legacyEngine.lastVolume, 1)
    }

    func testPlayInBackgroundSettingControlsYouTubePause() async {
        let settings = InMemoryPlaybackSettings(playInBackground: true)
        let c = Fixtures.controller(engine: FakePlaybackEngine(), settings: settings)
        await c.play(Fixtures.tracks, index: 0)
        XCTAssertFalse(c.onAppBackgrounded())
        XCTAssertTrue(c.nowPlaying.isPlaying)
        settings.playInBackground = false
        XCTAssertTrue(c.onAppBackgrounded())
        XCTAssertFalse(c.nowPlaying.isPlaying)
    }

    func testSaveForOfflineSettingOffBlocksSaving() async {
        let settings = InMemoryPlaybackSettings(saveForOffline: false)
        let c = Fixtures.controller(engine: FakePlaybackEngine(), settings: settings)
        await c.play(Fixtures.tracks, index: 0)
        await c.saveForOffline(Fixtures.tracks[0])
        XCTAssertTrue(c.offline.tracks.isEmpty)
        XCTAssertEqual(c.notice, Policy.saveOfflineOff)
    }

    func testNextPreviousSeekAndAutoAdvanceFromYouTube() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        let q = Fixtures.tracks
        await c.play(q, index: 0)
        c.onYouTubeState(playing: true, ended: false)
        c.onYouTubeProgress(position: 5, duration: 180)
        XCTAssertEqual(c.nowPlaying.position, 5)
        XCTAssertEqual(c.nowPlaying.duration, 180)

        await c.previous()
        XCTAssertEqual(c.nowPlaying.index, 0)
        XCTAssertEqual(c.nowPlaying.position, 0)

        c.onYouTubeState(playing: nil, ended: true)
        for _ in 0..<200 where c.nowPlaying.index != 1 { await Task.yield() }
        XCTAssertEqual(c.nowPlaying.index, 1)
        XCTAssertEqual(c.nowPlaying.track?.id, "yt2")
        await c.next()
        XCTAssertEqual(c.nowPlaying.track?.id, "yt3")
        await c.next()
        XCTAssertFalse(c.nowPlaying.isPlaying)
    }

    func testSaveToLibraryStoresBookmarkOnlyAndDoesNotFakeDownload() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        await c.play(Fixtures.tracks, index: 0)
        await c.saveForOffline(Fixtures.tracks[0])
        XCTAssertEqual(c.offline.tracks.count, 1)
        XCTAssertNil(c.offline.tracks[0].localPath, "YouTube Music controls downloads")
        XCTAssertTrue(c.notice?.hasPrefix("Saved in library (not downloadable):") ?? false)
        XCTAssertTrue(engine.played.isEmpty)
        await c.saveForOffline(Fixtures.tracks[0])
        XCTAssertEqual(c.offline.tracks.count, 1)
    }

    func testSearchFailureReportsIssueAndWarnsOnce() async {
        let outbox = EcoIssueOutbox()
        var warnings: [String] = []
        let reporter = EcoIssueReporter(
            outbox: outbox, pat: { "" }, send: { _ in 201 },
            onWarning: { warnings.append($0.id) }, appVersion: "0.3.0",
            clock: { Date(timeIntervalSince1970: 1_000_000) }, idFactory: { "evt-1" }, autoFlush: false
        )
        let c = Fixtures.controller(engine: FakePlaybackEngine(), catalog: FakeCatalog(fail: true), reporter: reporter)
        await c.runSearch("golden")
        XCTAssertEqual(c.search.message, "Search failed. Check the network and try again.")
        XCTAssertEqual(outbox.pendingCount, 1)
        let event = outbox.all[0].event
        XCTAssertEqual(event.app, "source_music")
        XCTAssertEqual(event.appVersion, "0.3.0")
        XCTAssertEqual(event.severity, "error")
        XCTAssertEqual(event.category, "network")
        XCTAssertEqual(event.code, "SEARCH_FAILED")
        XCTAssertTrue(event.createdAt.hasSuffix("Z"))
        XCTAssertEqual(event.fingerprint.count, 64)

        await reporter.flush()
        XCTAssertEqual(warnings.count, 1)
        await reporter.flush()
        XCTAssertEqual(warnings.count, 1)
    }
}
