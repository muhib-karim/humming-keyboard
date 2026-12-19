import XCTest

/// Drives the actual app on an iPhone simulator, using the same deterministic fixtures as the screenshots.
final class DictationSmokeTests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    @MainActor
    func testStopCopyAndClearDictation() {
        let app = launch(demo: "listening")
        let language = app.descendants(matching: .any).matching(identifier: "dictation-language").firstMatch
        assertLabel(language, "English (US), on-device")
        let mic = app.buttons["mic"]
        XCTAssertTrue(mic.waitForExistence(timeout: 10))
        XCTAssertEqual(mic.label, "Stop dictation")
        mic.tap()
        assertLabel(mic, "Start dictation")

        let copy = app.buttons["Copy text"]
        XCTAssertTrue(copy.waitForExistence(timeout: 5))
        XCTAssertTrue(copy.isEnabled)
        copy.tap()
        XCTAssertTrue(app.buttons["Copied"].waitForExistence(timeout: 5))

        app.buttons["Clear"].tap()
        XCTAssertTrue(app.staticTexts["Your words will appear here as you speak."].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Copy text"].isEnabled)
    }

    @MainActor
    func testStopShowsFinishingThenPublishesOnlyTheDelayedFinalText() {
        let app = launch(demo: "delayed-final")
        let mic = app.buttons["mic"]
        assertLabel(mic, "Stop dictation")
        mic.tap()
        assertLabel(mic, "Finishing dictation")
        assertLabel(mic, "Start dictation")

        let final = "Meet at 4pm on Friday."
        assertLabel(app.staticTexts[final], final)
        XCTAssertFalse(app.staticTexts["Meet at four"].exists)
        XCTAssertTrue(app.buttons["Copy text"].isEnabled)
    }

    @MainActor
    func testRecoveryShowsReasonKeepsTextAndOffersRetry() {
        let app = launch(demo: "recovery")
        let status = app.staticTexts["dictation-status"]
        assertLabel(status, "Dictation unavailable")
        assertLabel(app.buttons["mic"], "Try again")
        let reason = app.staticTexts.matching(
            NSPredicate(format: "label BEGINSWITH %@", "Microphone access is off")
        ).firstMatch
        XCTAssertTrue(reason.exists)
        XCTAssertTrue(app.staticTexts["Meet at 4pm on Friday."].exists)
        XCTAssertTrue(app.buttons["Copy text"].isEnabled)
    }

    @MainActor
    func testKeyboardPreviewInsertsFixtureAndDeletesACharacter() {
        let app = launch(demo: "keyboard")
        let insert = app.buttons["Insert your latest dictation"]
        XCTAssertTrue(insert.waitForExistence(timeout: 10))
        insert.tap()

        let sample = "Please send the quarterly report to the whole team by Friday afternoon."
        let output = app.staticTexts["keyboard-preview-output"]
        assertLabel(output, sample)
        app.buttons["⌫"].tap()
        assertLabel(output, String(sample.dropLast()))
    }

    @MainActor
    func testKeyboardPreviewAutoCorrectAndCancelOnErase() {
        let app = launch(demo: "keyboard")
        let keyT = app.buttons["T"]
        XCTAssertTrue(keyT.waitForExistence(timeout: 10))
        keyT.tap()
        app.buttons["e"].tap()
        app.buttons["h"].tap()
        app.buttons["space"].tap()

        let output = app.staticTexts["keyboard-preview-output"]
        assertLabel(output, "The ")

        app.buttons["⌫"].tap()
        assertLabel(output, "Teh")

        app.buttons["space"].tap()
        assertLabel(output, "Teh ")
    }

    @MainActor
    func testKeyboardPreviewMicMorphsSuggestionStripKeepingKeysVisible() {
        let app = launch(demo: "keyboard")
        let keyT = app.buttons["T"]
        XCTAssertTrue(keyT.waitForExistence(timeout: 10))
        let mic = app.buttons["Dictate with Humming"]
        XCTAssertTrue(mic.waitForExistence(timeout: 5))
        mic.tap()

        XCTAssertTrue(app.buttons["Cancel dictation"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Finish dictation"].waitForExistence(timeout: 5))
        XCTAssertTrue(keyT.exists)

        app.buttons["Cancel dictation"].tap()
        XCTAssertTrue(mic.waitForExistence(timeout: 5))
        XCTAssertTrue(keyT.exists)
    }

    @MainActor
    private func launch(demo: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-demo", demo]
        app.launch()
        return app
    }

    @MainActor
    private func assertLabel(_ element: XCUIElement, _ title: String, file: StaticString = #filePath, line: UInt = #line) {
        let condition = NSPredicate(format: "exists == true AND label == %@", title)
        let ready = XCTNSPredicateExpectation(predicate: condition, object: element)
        XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 5), .completed,
                       "Expected “\(title)” on \(element)", file: file, line: line)
    }
}
