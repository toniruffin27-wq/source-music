import XCTest
@testable import SourceMusic

final class PolicyTests: XCTestCase {
    func testYouTubePlayerIsAtLeast200pt() {
        XCTAssertEqual(Policy.youtubeMinPlayerPt, 200)
        XCTAssertGreaterThanOrEqual(Policy.youtubePlayerPt, Policy.youtubeMinPlayerPt)
        XCTAssertGreaterThanOrEqual(Policy.youtubePinnedPlayerPt, Policy.youtubeMinPlayerPt)
    }

    func testYouTubeOfflineDisabledAndBackgroundPauseEnforced() {
        XCTAssertFalse(Policy.youtubeOfflineAllowed)
        XCTAssertFalse(MusicSource.youtube.offlineAllowed)
        XCTAssertTrue(Policy.youtubePauseInBackground)
        for t in DemoCatalog.tracks(.youtube) {
            XCTAssertFalse(t.canSaveOffline)
            XCTAssertNil(t.streamURL, "YouTube must never carry a raw stream URL")
        }
        let forged = Track(id: "x", source: .youtube, title: "t", artist: "a", downloadURL: "https://example.com/a.mp3", downloadAllowed: true)
        XCTAssertFalse(forged.canSaveOffline)
        XCTAssertEqual(Policy.offlineRefusal(forged), Policy.youtubeNotice)
        XCTAssertEqual(Policy.youtubeNotice, "YouTube policy: video must stay visible (min 200×200), no background audio, no offline downloads, ads untouched.")
    }

    func testSoundCloudOfflineDisabled() {
        XCTAssertFalse(Policy.soundcloudOfflineAllowed)
        XCTAssertFalse(MusicSource.soundcloud.offlineAllowed)
        let t = Track(id: "1", source: .soundcloud, title: "t", artist: "a", streamURL: "s", downloadURL: "d", downloadAllowed: true)
        XCTAssertFalse(t.canSaveOffline)
        XCTAssertEqual(Policy.offlineRefusal(t), "SoundCloud policy: streaming only — offline downloads disabled.")
    }

    func testJamendoEligibilityFollowsAudiodownloadAllowed() {
        let ok = Track(id: "1", source: .jamendo, title: "t", artist: "a", downloadURL: "https://x/d.mp3", downloadAllowed: true)
        var notAllowed = ok; notAllowed.downloadAllowed = false
        var noURL = ok; noURL.downloadURL = nil
        XCTAssertTrue(ok.canSaveOffline)
        XCTAssertNil(Policy.offlineRefusal(ok))
        XCTAssertFalse(notAllowed.canSaveOffline)
        XCTAssertFalse(noURL.canSaveOffline)
        XCTAssertEqual(Policy.jamendoBadge, "Offline Ready • Indie / Creative Commons")
    }

    func testEmbedUsesOfficialIFramePlayerOnly() {
        XCTAssertEqual(Policy.youTubeEmbedURL("abc123"), "https://www.youtube.com/embed/abc123?enablejsapi=1&playsinline=1")
        let html = Policy.youTubePlayerHTML("abc123")
        XCTAssertTrue(html.contains("https://www.youtube.com/iframe_api"))
        XCTAssertTrue(html.contains("</script>"))
        XCTAssertFalse(html.contains("<\\/"))
        XCTAssertTrue(html.contains("https://www.youtube.com/embed/abc123?enablejsapi=1&playsinline=1"))
        XCTAssertFalse(Policy.youTubePlayerHTML("a\"><script>").contains("\"><script>"))
    }
}

final class LockGateTests: XCTestCase {
    func testUnlocksWith0110() {
        let g = LockGate()
        XCTAssertTrue(g.isLocked)
        XCTAssertEqual(g.submit("0110"), .unlocked)
        XCTAssertFalse(g.isLocked)
        g.lock()
        XCTAssertTrue(g.isLocked)
    }

    func testRejectsWrongCodes() {
        for code in ["0000", "1100", "0111", "1234", "011", "01100", ""] {
            let g = LockGate()
            if case .wrong = g.submit(code) {} else { XCTFail("should reject \(code)") }
            XCTAssertTrue(g.isLocked)
        }
    }

    func testFiveWrongTriesLockOutFor30Seconds() {
        var now = Date(timeIntervalSince1970: 1_000_000)
        let g = LockGate(clock: { now })
        for _ in 0..<4 { if case .wrong = g.submit("9999") {} else { XCTFail() } }
        XCTAssertEqual(g.submit("9999"), .lockedOut(secondsLeft: 30))
        if case .lockedOut = g.submit("0110") {} else { XCTFail("should still be locked out") }
        now = now.addingTimeInterval(30.5)
        XCTAssertEqual(g.submit("0110"), .unlocked)
    }

    func testOnlyTheHashShips() {
        XCTAssertEqual(LockGate.sha256(LockGate.salt, "0110"), LockGate.hash)
        XCTAssertEqual(LockGate.codeLength, 4)
    }
}
