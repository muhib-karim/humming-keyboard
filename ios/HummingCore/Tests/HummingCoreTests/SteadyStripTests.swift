import XCTest
@testable import HummingCore

final class SteadyStripTests: XCTestCase {
    func testInitialLayoutPlacesLiteralCenterAndRight() {
        var strip = SteadyStrip()
        let slots = strip.update(typedWord: "teh", candidates: ["teh", "the", "their"], autoCommit: "the")
        XCTAssertEqual(slots, ["teh", "the", "their"])
    }

    func testSuggestionsStayInOriginalSlotWhileExtendingPrefix() {
        var strip = SteadyStrip()
        XCTAssertEqual(
            strip.update(typedWord: "rec", candidates: ["rec", "receive", "recommend"]),
            ["rec", "receive", "recommend"]
        )

        // Even when candidate ranking flips, existing survivors stay pinned in slots 1 and 2.
        XCTAssertEqual(
            strip.update(typedWord: "recc", candidates: ["recc", "recommend", "receive"]),
            ["recc", "receive", "recommend"]
        )

        // When one drops out, the remaining suggestion keeps its original slot.
        XCTAssertEqual(
            strip.update(typedWord: "recco", candidates: ["recco", "recommend", "recover"]),
            ["recco", "recover", "recommend"]
        )
    }

    func testSwitchingToUnrelatedWordResetsSlotMemory() {
        var strip = SteadyStrip()
        _ = strip.update(typedWord: "rec", candidates: ["rec", "receive", "recommend"])
        let next = strip.update(typedWord: "hel", candidates: ["hel", "hello", "help"])
        XCTAssertEqual(next, ["hel", "hello", "help"])
    }

    func testResetAndEmptyInputClearSlots() {
        var strip = SteadyStrip()
        _ = strip.update(typedWord: "teh", customWords: [])
        XCTAssertEqual(strip.update(typedWord: "   ", customWords: []), ["", "", ""])
        XCTAssertEqual(strip.activePrefix, "")
    }

    func testAutoCorrectEngineSuggestionsAndSteadyStripIntegration() {
        let suggestions = AutoCorrectEngine.suggestions(for: "teh", customWords: ["teh -> the"])
        XCTAssertEqual(suggestions.first, "teh")
        XCTAssertTrue(suggestions.contains("the"))
        XCTAssertLessThanOrEqual(suggestions.count, 3)

        let devSuggestions = AutoCorrectEngine.suggestions(for: "kub", customWords: [])
        XCTAssertEqual(devSuggestions.first, "kub")
        XCTAssertTrue(devSuggestions.contains("Kubernetes"))

        var strip = SteadyStrip()
        let slots = strip.update(typedWord: "teh", customWords: [])
        XCTAssertEqual(slots[0], "teh")
        XCTAssertEqual(slots[1], "the")
    }
}
