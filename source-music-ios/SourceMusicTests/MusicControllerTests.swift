import XCTest
@testable import SourceMusic

@MainActor
final class MusicControllerTests: XCTestCase {
    func testDefaultBrowseSourceIsYouTubeDataAPI() {
        let c = Fixtures.controller(engine: FakePlaybackEngine())
        XCTAssertEqual(c.activeBrowseSource, .youtube)
        XCTAssertEqual(MusicSource.defaultSource, .youtube)
        XCTAssertEqual(c.activeBrowseSource.label, "YouTube Data API")
        XCTAssertEqual(MusicSource.allCases, [.youtube, .soundcloud, .jamendo])
    }

    func testSwitchingBrowseSourceKeepsSoundCloudTrackPlaying() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        c.selectBrowseSource(.soundcloud)
        await c.runSearch("tone")
        await c.play(c.search.results, index: 0)
        let playing = c.nowPlaying
        XCTAssertTrue(playing.isPlaying)
        XCTAssertEqual(engine.played.count, 1)
        for s in [MusicSource.jamendo, .youtube, .soundcloud, .jamendo] {
            c.selectBrowseSource(s)
            await c.runSearch("anything")
            XCTAssertEqual(c.activeBrowseSource, s)
            XCTAssertEqual(c.nowPlaying.track, playing.track)
            XCTAssertTrue(c.nowPlaying.isPlaying, "playback must continue while browsing \(s)")
        }
        XCTAssertEqual(engine.played.count, 1, "engine must not be restarted")
        XCTAssertEqual(engine.stopCount, 0, "engine must not be stopped")
        XCTAssertEqual(engine.pauseCount, 0, "engine must not be paused")
    }

    func testSwitchingBrowseSourceKeepsYouTubeTrackPlaying() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        await c.runSearch("")
        await c.play(c.search.results, index: 0)
        let yt = c.nowPlaying.track
        XCTAssertEqual(yt?.source, .youtube)
        c.onYouTubeState(playing: true, ended: false)
        c.selectBrowseSource(.jamendo)
        await c.runSearch("x")
        c.selectBrowseSource(.soundcloud)
        XCTAssertEqual(c.nowPlaying.track, yt)
        XCTAssertTrue(c.nowPlaying.isPlaying)
        XCTAssertTrue(engine.played.isEmpty, "YouTube never goes through the native engine")
    }

    func testOnlyAnExplicitPickChangesTheTrack() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        c.selectBrowseSource(.soundcloud)
        await c.runSearch("a")
        await c.play(c.search.results, index: 0)
        c.selectBrowseSource(.jamendo)
        await c.runSearch("b")
        XCTAssertEqual(c.nowPlaying.track?.source, .soundcloud)
        // Explicit pick from the Jamendo catalog (switching re-runs the last query in the background, so pick directly).
        await c.play(DemoCatalog.tracks(.jamendo), index: 0)
        XCTAssertEqual(c.nowPlaying.track?.source, .jamendo)
        XCTAssertEqual(engine.played.count, 2)
    }

    func testBackgroundPausesYouTubeButNotNativeAudio() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        await c.play(DemoCatalog.tracks(.youtube), index: 0)
        XCTAssertTrue(c.nowPlaying.isPlaying)
        XCTAssertTrue(c.onAppBackgrounded())
        XCTAssertFalse(c.nowPlaying.isPlaying)
        await c.play(DemoCatalog.tracks(.jamendo), index: 0)
        XCTAssertFalse(c.onAppBackgrounded())
        XCTAssertTrue(c.nowPlaying.isPlaying)
    }

    func testNextPreviousAndAutoAdvance() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        let q = DemoCatalog.tracks(.soundcloud)
        await c.play(q, index: 0)
        engine.finishItem()
        for _ in 0..<200 where c.nowPlaying.index != 1 { await Task.yield() }
        XCTAssertEqual(c.nowPlaying.index, 1)
        await c.previous()
        XCTAssertEqual(c.nowPlaying.index, 0)
        await c.next()
        XCTAssertEqual(c.nowPlaying.track, q[1])
    }

    func testSaveForOfflineWorksForDownloadableJamendoOnly() async {
        let engine = FakePlaybackEngine()
        let c = Fixtures.controller(engine: engine)
        let jam = DemoCatalog.tracks(.jamendo)
        await c.play(jam, index: 0)
        await c.saveForOffline(jam[0])
        XCTAssertEqual(c.offline.tracks.count, 1)
        XCTAssertNotNil(c.nowPlaying.track?.localPath)
        await c.saveForOffline(jam[1])
        XCTAssertEqual(c.notice, Policy.jamendoNotAllowed)
        await c.saveForOffline(DemoCatalog.tracks(.youtube)[0])
        XCTAssertEqual(c.notice, Policy.youtubeNotice)
        await c.saveForOffline(DemoCatalog.tracks(.soundcloud)[0])
        XCTAssertEqual(c.notice, Policy.soundcloudNotice)
        XCTAssertEqual(c.offline.tracks.count, 1)
        await c.play(c.offline.tracks, index: 0)
        XCTAssertTrue(engine.played.last?.isFileURL ?? false)
    }
}
