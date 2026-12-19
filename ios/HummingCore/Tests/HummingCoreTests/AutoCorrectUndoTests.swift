import Foundation
import XCTest
@testable import HummingCore

final class AutoCorrectUndoTests: XCTestCase {
    private func apply(_ text: inout String, deleteCount: Int, insertText: String) {
        if deleteCount > 0 {
            text.removeLast(min(deleteCount, text.count))
        }
        text += insertText
    }

    func testTypoCorrectionAndCancelOnErase() {
        let session = AutoCorrectSession()
        var text = "teh"

        let insert = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(insert, .init(deleteCount: 3, insertText: "the ", didAutoCorrect: true))
        apply(&text, deleteCount: insert.deleteCount, insertText: insert.insertText)
        XCTAssertEqual(text, "the ")

        let back = session.handleBackspace(contextBefore: text, hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(back, .init(deleteCount: 4, insertText: "teh", didUndoAutoCorrect: true))
        apply(&text, deleteCount: back.deleteCount, insertText: back.insertText)
        XCTAssertEqual(text, "teh")
    }

    func testSuppressionPreventsReAutoCorrectOnSecondSpace() {
        let session = AutoCorrectSession()
        var text = "Teh"

        let first = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        apply(&text, deleteCount: first.deleteCount, insertText: first.insertText)
        XCTAssertEqual(text, "The ")

        let back = session.handleBackspace(contextBefore: text, hasSelection: false, cancelOnEraseEnabled: true)
        apply(&text, deleteCount: back.deleteCount, insertText: back.insertText)
        XCTAssertEqual(text, "Teh")

        let secondSpace = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(secondSpace, .init(deleteCount: 0, insertText: " ", didAutoCorrect: false))
        apply(&text, deleteCount: secondSpace.deleteCount, insertText: secondSpace.insertText)
        XCTAssertEqual(text, "Teh ")
    }

    func testSuppressionClearedAfterAnotherWord() {
        let session = AutoCorrectSession()
        var text = "teh"

        let first = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        apply(&text, deleteCount: first.deleteCount, insertText: first.insertText)
        let back = session.handleBackspace(contextBefore: text, hasSelection: false, cancelOnEraseEnabled: true)
        apply(&text, deleteCount: back.deleteCount, insertText: back.insertText)

        // Commit a different word, which clears suppression for "teh".
        text += "adn"
        let other = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(other, .init(deleteCount: 0, insertText: " ", didAutoCorrect: false))
        apply(&text, deleteCount: other.deleteCount, insertText: other.insertText)
        XCTAssertEqual(text, "tehadn ")

        text += "teh"
        let again = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(again, .init(deleteCount: 3, insertText: "the ", didAutoCorrect: true))
        apply(&text, deleteCount: again.deleteCount, insertText: again.insertText)
        XCTAssertEqual(text, "tehadn the ")
    }

    func testDevVocabCasingFixAndCancel() {
        let session = AutoCorrectSession()
        var text = "open github"

        let insert = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(insert, .init(deleteCount: 6, insertText: "GitHub ", didAutoCorrect: true))
        apply(&text, deleteCount: insert.deleteCount, insertText: insert.insertText)
        XCTAssertEqual(text, "open GitHub ")

        let back = session.handleBackspace(contextBefore: text, hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(back, .init(deleteCount: 7, insertText: "github", didUndoAutoCorrect: true))
        apply(&text, deleteCount: back.deleteCount, insertText: back.insertText)
        XCTAssertEqual(text, "open github")

        XCTAssertEqual(AutoCorrectEngine.correct(word: "typescript"), "TypeScript")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "swiftui"), "SwiftUI")
        XCTAssertNil(AutoCorrectEngine.correct(word: "GitHub"))
    }

    func testCustomWordArrowReplacementAndCancel() {
        let session = AutoCorrectSession()
        let custom = ["k8s -> Kubernetes", "multi word -> ignored", " -> empty", "teh -> teh"]
        var text = "deploy K8S"

        let insert = session.handleInsert(
            " ",
            contextBefore: text,
            autoCorrectEnabled: true,
            cancelOnEraseEnabled: true,
            customWords: custom
        )
        XCTAssertEqual(insert, .init(deleteCount: 3, insertText: "Kubernetes ", didAutoCorrect: true))
        apply(&text, deleteCount: insert.deleteCount, insertText: insert.insertText)
        XCTAssertEqual(text, "deploy Kubernetes ")

        let back = session.handleBackspace(contextBefore: text, hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(back, .init(deleteCount: 11, insertText: "K8S", didUndoAutoCorrect: true))
        apply(&text, deleteCount: back.deleteCount, insertText: back.insertText)
        XCTAssertEqual(text, "deploy K8S")

        // Explicit identity override disables built-in typo correction.
        XCTAssertNil(AutoCorrectEngine.correct(word: "teh", customWords: custom))
        XCTAssertNil(AutoCorrectEngine.correct(word: "multi", customWords: custom))
        XCTAssertNil(AutoCorrectEngine.correct(word: "empty", customWords: custom))
    }

    func testCapitalizationAndAllCapsPreservation() {
        XCTAssertEqual(AutoCorrectEngine.correct(word: "Teh"), "The")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "Dont"), "Don't")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "TEH"), "THE")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "ADN"), "AND")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "i"), "I")
        XCTAssertNil(AutoCorrectEngine.correct(word: "I"))
        XCTAssertEqual(AutoCorrectEngine.correct(word: "im"), "I'm")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "Im"), "I'm")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "IM"), "I'M")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "ive"), "I've")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "IVE"), "I'VE")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "Alot"), "A lot")
        XCTAssertEqual(AutoCorrectEngine.correct(word: "ALOT"), "A LOT")
    }

    func testPunctuationSeparatorsTriggerCorrectionAndRevert() {
        for sep in [",", ".", "!", "?", ";", ":", "\n"] {
            let session = AutoCorrectSession()
            var text = "recieve"

            let insert = session.handleInsert(sep, contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
            XCTAssertEqual(insert, .init(deleteCount: 7, insertText: "receive" + sep, didAutoCorrect: true), "sep=\(sep)")
            apply(&text, deleteCount: insert.deleteCount, insertText: insert.insertText)
            XCTAssertEqual(text, "receive" + sep)

            let back = session.handleBackspace(contextBefore: text, hasSelection: false, cancelOnEraseEnabled: true)
            XCTAssertEqual(back, .init(deleteCount: 8, insertText: "recieve", didUndoAutoCorrect: true), "sep=\(sep)")
            apply(&text, deleteCount: back.deleteCount, insertText: back.insertText)
            XCTAssertEqual(text, "recieve")
        }
    }

    func testSelectionGuardBlocksUndoAndClearsPending() {
        let session = AutoCorrectSession()
        _ = session.handleInsert(" ", contextBefore: "teh", autoCorrectEnabled: true, cancelOnEraseEnabled: true)

        let blocked = session.handleBackspace(contextBefore: "the ", hasSelection: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(blocked, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))

        // Pending entry was consumed even though selection blocked the revert.
        let followUp = session.handleBackspace(contextBefore: "the ", hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(followUp, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))
    }

    func testDocumentUUIDSwitchBlocksUndo() {
        let docA = UUID()
        let docB = UUID()
        let session = AutoCorrectSession()

        _ = session.handleInsert(" ", contextBefore: "teh", documentID: docA, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        let diffDoc = session.handleBackspace(contextBefore: "the ", hasSelection: false, documentID: docB, cancelOnEraseEnabled: true)
        XCTAssertEqual(diffDoc, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))

        _ = session.handleInsert(" ", contextBefore: "teh", documentID: docA, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        let nilDoc = session.handleBackspace(contextBefore: "the ", hasSelection: false, documentID: nil, cancelOnEraseEnabled: true)
        XCTAssertEqual(nilDoc, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))

        _ = session.handleInsert(" ", contextBefore: "teh", documentID: nil, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        let nonNilDoc = session.handleBackspace(contextBefore: "the ", hasSelection: false, documentID: docA, cancelOnEraseEnabled: true)
        XCTAssertEqual(nonNilDoc, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))

        _ = session.handleInsert(" ", contextBefore: "teh", documentID: docA, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        let sameDoc = session.handleBackspace(contextBefore: "the ", hasSelection: false, documentID: docA, cancelOnEraseEnabled: true)
        XCTAssertEqual(sameDoc, .init(deleteCount: 4, insertText: "teh", didUndoAutoCorrect: true))
    }

    func testNonMatchingSuffixBlocksUndo() {
        let session = AutoCorrectSession()
        _ = session.handleInsert(" ", contextBefore: "teh", autoCorrectEnabled: true, cancelOnEraseEnabled: true)

        let back = session.handleBackspace(contextBefore: "something else", hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(back, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))
    }

    func testToggleDisabledBehavior() {
        let session = AutoCorrectSession()

        let off = session.handleInsert(" ", contextBefore: "teh", autoCorrectEnabled: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(off, .init(deleteCount: 0, insertText: " ", didAutoCorrect: false))

        let correctedNoUndo = session.handleInsert(" ", contextBefore: "teh", autoCorrectEnabled: true, cancelOnEraseEnabled: false)
        XCTAssertEqual(correctedNoUndo, .init(deleteCount: 3, insertText: "the ", didAutoCorrect: true))

        let back = session.handleBackspace(contextBefore: "the ", hasSelection: false, cancelOnEraseEnabled: false)
        XCTAssertEqual(back, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))

        // Even if cancel-on-erase is enabled later, nothing was recorded while it was off.
        let backLater = session.handleBackspace(contextBefore: "the ", hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(backLater, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))
    }

    func testEmptyNonWordAndApostropheInputs() {
        XCTAssertTrue(AutoCorrectEngine.isSeparator(" "))
        XCTAssertTrue(AutoCorrectEngine.isSeparator("\n"))
        XCTAssertFalse(AutoCorrectEngine.isSeparator("  "))
        XCTAssertFalse(AutoCorrectEngine.isSeparator(""))
        XCTAssertFalse(AutoCorrectEngine.isSeparator("a"))
        XCTAssertFalse(AutoCorrectEngine.isSeparator("-"))

        XCTAssertNil(AutoCorrectEngine.extractTrailingWord(from: ""))
        XCTAssertNil(AutoCorrectEngine.extractTrailingWord(from: "   "))
        XCTAssertNil(AutoCorrectEngine.extractTrailingWord(from: "hello!"))
        XCTAssertNil(AutoCorrectEngine.extractTrailingWord(from: "'"))
        XCTAssertEqual(AutoCorrectEngine.extractTrailingWord(from: "don't"), "don't")
        XCTAssertEqual(AutoCorrectEngine.extractTrailingWord(from: "don\u{2019}t"), "don\u{2019}t")
        XCTAssertNil(AutoCorrectEngine.correct(word: ""))
        XCTAssertNil(AutoCorrectEngine.correct(word: "don't"))
    }

    func testMultibyteEmojiAndAccentedGraphemeSafety() {
        let session = AutoCorrectSession()
        var text = "🚀 café teh"

        let insert = session.handleInsert(" ", contextBefore: text, autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(insert, .init(deleteCount: 3, insertText: "the ", didAutoCorrect: true))
        apply(&text, deleteCount: insert.deleteCount, insertText: insert.insertText)
        XCTAssertEqual(text, "🚀 café the ")

        let back = session.handleBackspace(contextBefore: text, hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(back, .init(deleteCount: 4, insertText: "teh", didUndoAutoCorrect: true))
        apply(&text, deleteCount: back.deleteCount, insertText: back.insertText)
        XCTAssertEqual(text, "🚀 café teh")

        var emojiText = "send rocket"
        let emojiInsert = session.handleInsert(
            " ",
            contextBefore: emojiText,
            autoCorrectEnabled: true,
            cancelOnEraseEnabled: true,
            customWords: ["rocket -> 🚀"]
        )
        XCTAssertEqual(emojiInsert, .init(deleteCount: 6, insertText: "🚀 ", didAutoCorrect: true))
        apply(&emojiText, deleteCount: emojiInsert.deleteCount, insertText: emojiInsert.insertText)
        XCTAssertEqual(emojiText, "send 🚀 ")

        let emojiBack = session.handleBackspace(contextBefore: emojiText, hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(emojiBack, .init(deleteCount: 2, insertText: "rocket", didUndoAutoCorrect: true))
        apply(&emojiText, deleteCount: emojiBack.deleteCount, insertText: emojiBack.insertText)
        XCTAssertEqual(emojiText, "send rocket")
    }

    func testSyncContextKeepsMatchingSuffixAndClearsOnDivergence() {
        let session = AutoCorrectSession()
        _ = session.handleInsert(" ", contextBefore: "teh", autoCorrectEnabled: true, cancelOnEraseEnabled: true)

        session.syncContext("prefix the ")
        session.syncContext("prefix the")
        let back = session.handleBackspace(contextBefore: "prefix the ", hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(back, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))
    }

    func testNonSeparatorInsertClearsPendingUndo() {
        let session = AutoCorrectSession()
        _ = session.handleInsert(" ", contextBefore: "teh", autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        let typed = session.handleInsert("a", contextBefore: "the ", autoCorrectEnabled: true, cancelOnEraseEnabled: true)
        XCTAssertEqual(typed, .init(deleteCount: 0, insertText: "a", didAutoCorrect: false))

        let back = session.handleBackspace(contextBefore: "the a", hasSelection: false, cancelOnEraseEnabled: true)
        XCTAssertEqual(back, .init(deleteCount: 1, insertText: "", didUndoAutoCorrect: false))
    }

    func testUndoValidationAndReset() {
        let undo = AutoCorrectUndo()
        undo.record(.init(originalWord: "teh", correctedWord: "the", trailing: " "))
        undo.record(.init(originalWord: "same", correctedWord: "same", trailing: " "))
        XCTAssertNil(undo.consumeForBackspace(contextBefore: "same ", hasSelection: false))

        undo.record(.init(originalWord: "teh", correctedWord: "the", trailing: " "))
        undo.record(.init(originalWord: "", correctedWord: "the", trailing: " "))
        XCTAssertNil(undo.consumeForBackspace(contextBefore: "the ", hasSelection: false))

        undo.record(.init(originalWord: "teh", correctedWord: "the", trailing: " "))
        let revert = undo.consumeForBackspace(contextBefore: "the ", hasSelection: false)
        XCTAssertEqual(revert, .init(deleteCount: 4, replacement: "teh", originalWord: "teh", correctedWord: "the"))
        XCTAssertTrue(undo.isAutoCommitSuppressed("teh"))

        undo.reset()
        XCTAssertFalse(undo.isAutoCommitSuppressed("teh"))
        XCTAssertNil(undo.consumeForBackspace(contextBefore: "the ", hasSelection: false))
    }
}
