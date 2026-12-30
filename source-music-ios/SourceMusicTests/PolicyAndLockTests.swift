import XCTest
@testable import SourceMusic

final class PolicyTests: XCTestCase {
    func testYouTubeMusicIsTheOnlySource() {
        XCTAssertEqual(MusicSource.allCases, [.youtube])
        XCTAssertEqual(MusicSource.defaultSource, .youtube)
        XCTAssertEqual(MusicSource.youtube.label, "YouTube Music")
        XCTAssertFalse(MusicSource.youtube.offlineAllowed)
    }

    func testYouTubePlayerIsAtLeast200pt() {
        XCTAssertEqual(Policy.youtubeMinPlayerPt, 200)
        XCTAssertGreaterThanOrEqual(Policy.youtubePlayerPt, Policy.youtubeMinPlayerPt)
        XCTAssertGreaterThanOrEqual(Policy.youtubePinnedPlayerPt, Policy.youtubeMinPlayerPt)
    }

    func testYouTubeLimitsAreHonestAndBackgroundPauseEnforced() {
        XCTAssertFalse(Policy.youtubeOfflineAllowed)
        XCTAssertTrue(Policy.youtubePauseInBackground)
        XCTAssertEqual(Policy.youtubeEmpty, "YouTube Music controls downloads; saved items stay in your library.")
        XCTAssertEqual(Policy.savedInLibrary, "Saved in library (not downloadable)")
        XCTAssertEqual(Policy.saveForOffline, "Save for Offline")
        XCTAssertEqual(Policy.saveOfflineOff, "Save for offline is off in Settings.")
        XCTAssertTrue(Policy.youtubeNotice.contains("YouTube Music controls downloads"))
        XCTAssertTrue(Policy.youtubeNotice.contains("no cached downloads"))
    }

    func testSavingCreatesLibraryBookmarkAndNeverClaimsDownload() {
        let t = Fixtures.tracks[0]
        XCTAssertTrue(t.canSaveToLibrary)
        XCTAssertEqual(Policy.note(for: t, saved: false), Policy.youtubeNotice)
        XCTAssertEqual(Policy.note(for: t, saved: true), Policy.savedInLibrary)
        var legacy = t
        legacy.localPath = "/tmp/a.mp3"
        XCTAssertEqual(Policy.note(for: legacy, saved: true), Policy.legacyOfflineNote)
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
        XCTAssertEqual(g.lockoutSecondsLeft(), 30)
        if case .lockedOut = g.submit("0110") {} else { XCTFail("should still be locked out") }
        now = now.addingTimeInterval(30.5)
        XCTAssertEqual(g.submit("0110"), .unlocked)
    }

    func testLockoutGrowsExponentiallyAndResetsAfterUnlock() {
        var now = Date(timeIntervalSince1970: 1_000_000)
        let g = LockGate(clock: { now })
        for _ in 0..<5 { _ = g.submit("9999") }
        XCTAssertEqual(g.submit("0110"), .lockedOut(secondsLeft: 30))
        now = now.addingTimeInterval(30.5)
        for _ in 0..<4 { _ = g.submit("9999") }
        XCTAssertEqual(g.submit("9999"), .lockedOut(secondsLeft: 60))
        now = now.addingTimeInterval(60.5)
        for _ in 0..<4 { _ = g.submit("9999") }
        XCTAssertEqual(g.submit("9999"), .lockedOut(secondsLeft: 120))
        now = now.addingTimeInterval(120.5)
        XCTAssertEqual(g.submit("0110"), .unlocked)
        XCTAssertEqual(LockGate.lockoutWait(level: 1), 30)
        XCTAssertEqual(LockGate.lockoutWait(level: 2), 60)
        XCTAssertEqual(LockGate.lockoutWait(level: 20), LockGate.maxLockoutSeconds)
    }

    func testFailedAttemptsAndDeadlinePersistAcrossRestart() {
        var now = Date(timeIntervalSince1970: 2_000_000)
        let store = InMemoryLockStateStore()
        let first = LockGate(clock: { now }, store: store)
        for _ in 0..<2 { _ = first.submit("9999") }
        let reopened = LockGate(clock: { now }, store: store)
        XCTAssertTrue(reopened.isLocked, "app must start locked after restart")
        for _ in 0..<2 { if case .wrong = reopened.submit("9999") {} else { XCTFail() } }
        XCTAssertEqual(reopened.submit("9999"), .lockedOut(secondsLeft: 30))

        let afterRestart = LockGate(clock: { now }, store: store)
        if case .lockedOut = afterRestart.submit("0110") {} else { XCTFail("deadline must survive restart") }
        XCTAssertEqual(afterRestart.lockoutSecondsLeft(), 30)
        now = now.addingTimeInterval(30.5)
        XCTAssertEqual(afterRestart.submit("0110"), .unlocked)
    }

    func testUserDefaultsStorePersists() {
        let suite = "sm-test-" + UUID().uuidString
        let defaults = UserDefaults(suiteName: suite)!
        let store = UserDefaultsLockStateStore(defaults: defaults)
        store.fails = 3; store.lockUntil = 1234.5; store.lockoutLevel = 2
        let reopened = UserDefaultsLockStateStore(defaults: defaults)
        XCTAssertEqual(reopened.fails, 3)
        XCTAssertEqual(reopened.lockUntil, 1234.5)
        XCTAssertEqual(reopened.lockoutLevel, 2)
        defaults.removePersistentDomain(forName: suite)
    }

    func testOnlyTheHashShips() {
        XCTAssertEqual(LockGate.sha256(LockGate.salt, "0110"), LockGate.hash)
        XCTAssertEqual(LockGate.codeLength, 4)
    }

    func testPlaybackSettingsPersistWithUserDefaults() {
        let suite = "sm-settings-" + UUID().uuidString
        let defaults = UserDefaults(suiteName: suite)!
        let settings = UserDefaultsPlaybackSettings(defaults: defaults)
        XCTAssertTrue(settings.saveForOffline)
        XCTAssertFalse(settings.playInBackground)
        settings.playInBackground = true
        settings.saveForOffline = false
        let reopened = UserDefaultsPlaybackSettings(defaults: defaults)
        XCTAssertTrue(reopened.playInBackground)
        XCTAssertFalse(reopened.saveForOffline)
        defaults.removePersistentDomain(forName: suite)
    }
}
