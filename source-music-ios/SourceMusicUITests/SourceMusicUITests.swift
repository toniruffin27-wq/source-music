import XCTest

/// Lock -> YouTube Music search/play -> library bookmark -> relock round trips (-uiTesting).
final class SourceMusicUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-uiTesting"]
        app.launch()
    }

    private func tapCode(_ code: String) {
        for ch in code {
            let key = app.buttons["key_\(ch)"]
            XCTAssertTrue(key.waitForExistence(timeout: 10))
            key.tap()
        }
    }

    private func unlock() {
        tapCode("0110")
        // The menu button is in the top bar of every unlocked screen. "go_search" only
        // exists on an empty Now Playing, so it cannot be used after a relock while a track is loaded.
        XCTAssertTrue(app.buttons["menu_button"].waitForExistence(timeout: 10))
    }

    private func waitLabel(_ element: XCUIElement, _ text: String, timeout: TimeInterval = 10) -> Bool {
        let exp = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", text), object: element)
        return XCTWaiter().wait(for: [exp], timeout: timeout) == .completed
    }

    func testLockRejectsWrongCodeThenUnlocksWith0110() {
        tapCode("1234")
        let status = app.staticTexts["lock_status"]
        XCTAssertTrue(waitLabel(status, "Wrong code. 4 tries left."))
        XCTAssertFalse(app.buttons["go_search"].exists)
        unlock()
        XCTAssertEqual(app.staticTexts["now_title"].label, "Nothing playing yet")
    }

    func testYouTubeSearchPlayAndSaveBookmark() {
        unlock()
        app.buttons["go_search"].tap()
        let row = app.buttons["track_YOUTUBE:fixture-yt-1"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        let title = app.staticTexts["now_title"]
        XCTAssertTrue(waitLabel(title, "Golden Hour"))
        let player = app.descendants(matching: .any)["youtube_player"]
        XCTAssertTrue(player.waitForExistence(timeout: 10))
        XCTAssertGreaterThanOrEqual(player.frame.width, 200)
        XCTAssertGreaterThanOrEqual(player.frame.height, 200)
        let policy = app.staticTexts["policy_note"]
        XCTAssertTrue(policy.label.hasPrefix("YouTube Music controls downloads"))
        let save = app.buttons["save_offline"]
        XCTAssertTrue(save.isEnabled)
        XCTAssertEqual(save.label, "Save for Offline")
        save.tap()
        XCTAssertTrue(waitLabel(save, "Saved in library (not downloadable) ✓"))
        XCTAssertTrue(waitLabel(policy, "Saved in library (not downloadable)"))
        app.buttons["menu_button"].tap()
        app.buttons["nav_OFFLINE"].tap()
        XCTAssertTrue(waitLabel(app.staticTexts["offline_badge"], "YouTube Music controls downloads; saved items stay in your library."))
        XCTAssertTrue(app.buttons["offline_YOUTUBE:fixture-yt-1"].waitForExistence(timeout: 10))
    }

    func testNextMovesQueue() {
        unlock()
        app.buttons["go_search"].tap()
        let row = app.buttons["track_YOUTUBE:fixture-yt-1"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        XCTAssertTrue(waitLabel(app.staticTexts["now_title"], "Golden Hour"))
        app.buttons["next"].tap()
        XCTAssertTrue(waitLabel(app.staticTexts["now_title"], "Peach Sky"))
    }

    func testLockFromSidebarRelocks() {
        unlock()
        app.buttons["go_search"].tap()
        let row = app.buttons["track_YOUTUBE:fixture-yt-1"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        app.buttons["menu_button"].tap()
        let lock = app.buttons["nav_LOCK"]
        XCTAssertTrue(lock.waitForExistence(timeout: 5))
        lock.tap()
        XCTAssertTrue(app.buttons["key_0"].waitForExistence(timeout: 5))
        unlock()
    }

    func testSettingsShowsYouTubeAndEcosystemFields() {
        unlock()
        app.buttons["menu_button"].tap()
        let settings = app.buttons["nav_SETTINGS"]
        XCTAssertTrue(settings.waitForExistence(timeout: 5))
        settings.tap()
        XCTAssertTrue(app.secureTextFields["key_youtube"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.secureTextFields["key_github"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["save_keys"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.switches["setting_play_background"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.switches["setting_save_offline"].waitForExistence(timeout: 5))
    }
}
