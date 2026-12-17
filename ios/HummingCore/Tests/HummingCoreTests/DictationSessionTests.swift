import XCTest
@testable import HummingCore

final class DictationSessionTests: XCTestCase {
    func testCancelledPermissionCannotStartNewSession() throws {
        var session = DictationSession()
        let first = try XCTUnwrap(session.prepare())
        XCTAssertNil(session.prepare())
        XCTAssertEqual(session.phase, .preparing)
        session.end()
        XCTAssertFalse(session.accepts(first))
        XCTAssertNil(session.nextChunk())
        let second = try XCTUnwrap(session.prepare())
        XCTAssertFalse(session.accepts(first))
        XCTAssertTrue(session.accepts(second))
        let chunk = try XCTUnwrap(session.nextChunk())
        XCTAssertFalse(session.accepts(second))
        XCTAssertTrue(session.accepts(chunk))
        XCTAssertNil(session.prepare())
    }

    func testClearInvalidatesLiveResultsAndDiscardsRawCommand() throws {
        var session = DictationSession()
        _ = session.prepare()
        let chunk = try XCTUnwrap(session.nextChunk())
        session.append("delete Monday")
        session.end(discard: true)
        XCTAssertEqual(session.phase, .idle)
        XCTAssertFalse(session.accepts(chunk))
        session.append("late text")
        XCTAssertEqual(session.utterance, "")
        _ = session.prepare()
        _ = try XCTUnwrap(session.nextChunk())
        XCTAssertFalse(session.accepts(chunk))
        session.append("new text")
        XCTAssertEqual(session.utterance, "new text")
    }

    func testRolloverKeepsAllWordsButRejectsOldChunk() throws {
        var session = DictationSession()
        _ = session.prepare()
        let first = try XCTUnwrap(session.nextChunk())
        session.append("first")
        let second = try XCTUnwrap(session.nextChunk())
        XCTAssertFalse(session.accepts(first))
        XCTAssertTrue(session.accepts(second))
        session.append("second")
        session.end()
        XCTAssertFalse(session.accepts(second))
        XCTAssertEqual(session.utterance, "first second")
    }

    func testFailedStartPreservesPreviousRecordingUntilRetrySucceeds() throws {
        var session = DictationSession()
        _ = session.prepare()
        _ = try XCTUnwrap(session.nextChunk())
        session.append("undo that")
        session.end()
        let denied = try XCTUnwrap(session.prepare())
        session.end(error: "Microphone unavailable")
        XCTAssertEqual(session.phase, .unavailable("Microphone unavailable"))
        XCTAssertFalse(session.accepts(denied))
        XCTAssertEqual(session.utterance, "undo that")
        _ = try XCTUnwrap(session.prepare())
        _ = try XCTUnwrap(session.nextChunk())
        XCTAssertEqual(session.utterance, "")
    }

    func testDisabledOrInvalidMicrophoneFormatIsNotTappable() {
        XCTAssertFalse(DictationSession.validInput(sampleRate: 0, channels: 1))
        XCTAssertFalse(DictationSession.validInput(sampleRate: .nan, channels: 1))
        XCTAssertFalse(DictationSession.validInput(sampleRate: .infinity, channels: 1))
        XCTAssertFalse(DictationSession.validInput(sampleRate: 44_100, channels: 0))
        XCTAssertTrue(DictationSession.validInput(sampleRate: 48_000, channels: 2))
    }
}
