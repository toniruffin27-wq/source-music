import XCTest

/// Search -> Play -> Save for Offline round-trip on the Sandbox Preview provider.
final class SearchPlayOfflineUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func waitForLabel(_ element: XCUIElement, containing text: String, timeout: TimeInterval = 15) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS %@", text)
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: element)
        return XCTWaiter().wait(for: [expectation], timeout: timeout) == .completed
    }

    func testSearchPlaySaveForOfflineRoundTrip() {
        let app = XCUIApplication()
        app.launchArguments = ["-uiTesting"]
        app.launch()

        XCTAssertTrue(app.staticTexts["sandbox_banner"].waitForExistence(timeout: 15))
        let field = app.textFields["search_field"]
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        field.tap()
        field.typeText("Peach Sky\n")

        let play = app.buttons["play_sandbox-track-8"]
        XCTAssertTrue(play.waitForExistence(timeout: 15))
        play.tap()

        let title = app.staticTexts["now_playing_title"]
        XCTAssertTrue(title.waitForExistence(timeout: 15))
        XCTAssertEqual(title.label, "Peach Sky 8")
        XCTAssertTrue(app.staticTexts["full_badge"].exists)

        app.buttons["save_offline"].tap()
        XCTAssertTrue(waitForLabel(app.staticTexts["player_message"], containing: "Saved for Offline"))

        app.tabBars.buttons["Library"].tap()
        let saved = app.descendants(matching: .any)["offline_sandbox-track-8"]
        XCTAssertTrue(saved.waitForExistence(timeout: 15))
    }

    func testLapsedSubscriptionPlaysPreviewAndBlocksSave() {
        let app = XCUIApplication()
        app.launchArguments = ["-uiTesting", "-sandboxLapsed"]
        app.launch()

        let field = app.textFields["search_field"]
        XCTAssertTrue(field.waitForExistence(timeout: 15))
        field.tap()
        field.typeText("Peach Sky\n")
        let play = app.buttons["play_sandbox-track-8"]
        XCTAssertTrue(play.waitForExistence(timeout: 15))
        play.tap()
        XCTAssertTrue(app.staticTexts["preview_badge"].waitForExistence(timeout: 15))
        app.buttons["save_offline"].tap()
        XCTAssertTrue(waitForLabel(app.staticTexts["player_message"], containing: "lapsed"))
    }
}
