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

    func testStopAcceptsTheFinalChunkInsteadOfItsPartialAndRejectsDuplicates() throws {
        var session = DictationSession()
        XCTAssertNil(session.beginFinishing())
        let permission = try XCTUnwrap(session.prepare())
        XCTAssertNil(session.beginFinishing())
        let first = try XCTUnwrap(session.nextChunk())
        session.append("First sentence.")
        let current = try XCTUnwrap(session.nextChunk())
        XCTAssertEqual(session.beginFinishing(), current)
        XCTAssertEqual(session.phase, .finishing)
        XCTAssertNil(session.beginFinishing())
        XCTAssertNil(session.nextChunk())
        XCTAssertNil(session.prepare())
        XCTAssertFalse(session.accepts(permission))
        XCTAssertNil(session.finishingText(for: first, final: "Old chunk.", partial: "Old"))

        let final = try XCTUnwrap(session.finishingText(for: current, final: "Meet at four.", partial: "Meet"))
        XCTAssertEqual(final, "Meet at four.")
        session.append(final)
        session.end()
        XCTAssertEqual(session.utterance, "First sentence. Meet at four.")
        XCTAssertNil(session.finishingText(for: current, final: final, partial: "Meet"))
    }

    func testStopKeepsLatestHypothesisOnTimeoutOrEmptyFinal() throws {
        var session = DictationSession()
        _ = session.prepare()
        let current = try XCTUnwrap(session.nextChunk())
        _ = session.beginFinishing()
        XCTAssertEqual(session.finishingText(for: current, final: nil, partial: "Latest words"), "Latest words")
        XCTAssertEqual(session.finishingText(for: current, final: " \n", partial: "Latest words"), "Latest words")
        XCTAssertEqual(session.finishingText(for: current, final: nil, partial: ""), "")
    }

    func testClearAndNewRecordingRejectTheOldStopTimerAndFinal() throws {
        var session = DictationSession()
        _ = session.prepare()
        let old = try XCTUnwrap(session.nextChunk())
        _ = session.beginFinishing()
        session.end(discard: true)
        XCTAssertNil(session.finishingText(for: old, final: "Discarded text.", partial: "Discarded"))
        _ = session.prepare()
        let current = try XCTUnwrap(session.nextChunk())
        _ = session.beginFinishing()
        XCTAssertNil(session.finishingText(for: old, final: nil, partial: "Old timeout"))
        XCTAssertNil(session.finishingText(for: old, final: "Old final", partial: "Old hypothesis"))
        XCTAssertEqual(session.finishingText(for: current, final: "New final", partial: ""), "New final")
    }

    func testDisabledOrInvalidMicrophoneFormatIsNotTappable() {
        XCTAssertFalse(DictationSession.validInput(sampleRate: 0, channels: 1))
        XCTAssertFalse(DictationSession.validInput(sampleRate: .nan, channels: 1))
        XCTAssertFalse(DictationSession.validInput(sampleRate: .infinity, channels: 1))
        XCTAssertFalse(DictationSession.validInput(sampleRate: 44_100, channels: 0))
        XCTAssertTrue(DictationSession.validInput(sampleRate: 48_000, channels: 2))
    }

    func testInterruptionAndBackgroundTransitionsPreservePartialOrAbortPrepare() throws {
        var session = DictationSession()
        _ = try XCTUnwrap(session.prepare())
        let active = try XCTUnwrap(session.nextChunk())
        XCTAssertEqual(session.beginFinishing(), active)
        let kept = try XCTUnwrap(session.finishingText(for: active, final: nil, partial: "Keep these words"))
        XCTAssertEqual(kept, "Keep these words")
        session.append(kept)
        session.end()
        XCTAssertEqual(session.phase, .idle)
        XCTAssertEqual(session.utterance, "Keep these words")

        let pending = try XCTUnwrap(session.prepare())
        XCTAssertEqual(session.phase, .preparing)
        session.end()
        XCTAssertEqual(session.phase, .idle)
        XCTAssertFalse(session.accepts(pending))
    }
}
