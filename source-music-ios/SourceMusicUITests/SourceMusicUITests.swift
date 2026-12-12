import XCTest

/// Lock -> source switch -> play -> Save for Offline round trips on labelled Demo/Preview tracks (-uiTesting).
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
        XCTAssertTrue(app.staticTexts["active_source"].waitForExistence(timeout: 10))
    }

    private func waitLabel(_ element: XCUIElement, _ text: String, timeout: TimeInterval = 10) -> Bool {
        let exp = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", text), object: element)
        return XCTWaiter().wait(for: [exp], timeout: timeout) == .completed
    }

    func testLockRejectsWrongCodeThenUnlocksWith0110() {
        tapCode("1234")
        let status = app.staticTexts["lock_status"]
        XCTAssertTrue(waitLabel(status, "Wrong code. 4 tries left."))
        XCTAssertFalse(app.staticTexts["active_source"].exists)
        unlock()
        XCTAssertEqual(app.staticTexts["active_source"].label, "Active source: YouTube Data API (Default)")
    }

    func testSwitchingSourceDoesNotInterruptPlayback() {
        unlock()
        app.buttons["chip_SOUNDCLOUD"].tap()
        app.buttons["go_search"].tap()
        let row = app.buttons["track_SOUNDCLOUD:demo-sc-1"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        let title = app.staticTexts["now_title"]
        XCTAssertTrue(waitLabel(title, "Demo/Preview: Golden Hour Tone"))
        XCTAssertFalse(app.buttons["save_offline"].isEnabled)
        app.buttons["chip_JAMENDO"].tap()
        app.buttons["chip_YOUTUBE"].tap()
        app.buttons["chip_JAMENDO"].tap()
        XCTAssertTrue(waitLabel(app.staticTexts["active_source"], "Active source: Jamendo API"))
        XCTAssertEqual(title.label, "Demo/Preview: Golden Hour Tone")
        XCTAssertTrue(waitLabel(app.buttons["play_pause"], "Pause"))
    }

    func testYouTubeShowsVisiblePlayerAndOfflineIsDisabled() {
        unlock()
        app.buttons["go_search"].tap()
        let row = app.buttons["track_YOUTUBE:demo-yt-1"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        let player = app.descendants(matching: .any)["youtube_player"]
        XCTAssertTrue(player.waitForExistence(timeout: 10))
        XCTAssertGreaterThanOrEqual(player.frame.width, 200)
        XCTAssertGreaterThanOrEqual(player.frame.height, 200)
        XCTAssertFalse(app.buttons["save_offline"].isEnabled)
        XCTAssertTrue(app.staticTexts["policy_note"].label.hasPrefix("YouTube policy"))

        app.buttons["chip_JAMENDO"].tap()
        app.buttons["menu_button"].tap()
        let nav = app.buttons["nav_SEARCH"]
        XCTAssertTrue(nav.waitForExistence(timeout: 5))
        nav.tap()
        XCTAssertTrue(app.textFields["search_field"].waitForExistence(timeout: 5))
        let pinned = app.descendants(matching: .any)["youtube_player"]
        XCTAssertTrue(pinned.waitForExistence(timeout: 5))
        XCTAssertGreaterThanOrEqual(pinned.frame.width, 200)
        XCTAssertTrue(waitLabel(app.buttons["pinned_play_pause"], "Pause"))
    }

    func testJamendoSaveForOfflineFillsOfflineLibrary() {
        unlock()
        app.buttons["chip_JAMENDO"].tap()
        app.buttons["go_search"].tap()
        let row = app.buttons["track_JAMENDO:demo-jm-1"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        let save = app.buttons["save_offline"]
        XCTAssertTrue(save.waitForExistence(timeout: 10))
        XCTAssertTrue(save.isEnabled)
        save.tap()
        XCTAssertTrue(waitLabel(save, "Saved for Offline ✓"))
        app.buttons["menu_button"].tap()
        app.buttons["nav_OFFLINE"].tap()
        XCTAssertTrue(app.buttons["offline_JAMENDO:demo-jm-1"].waitForExistence(timeout: 10))
    }

    func testLockFromSidebarRelocks() {
        unlock()
        app.buttons["menu_button"].tap()
        let lock = app.buttons["nav_LOCK"]
        XCTAssertTrue(lock.waitForExistence(timeout: 5))
        lock.tap()
        XCTAssertTrue(app.buttons["key_0"].waitForExistence(timeout: 5))
        unlock()
    }
}
