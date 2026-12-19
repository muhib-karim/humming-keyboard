import Foundation

/// Tracks the most recent auto-correction so an immediate Backspace can revert it
/// and suppress re-autocorrecting the same word on the next separator.
public final class AutoCorrectUndo {
    public struct Entry: Equatable, Sendable {
        public let originalWord: String
        public let correctedWord: String
        public let trailing: String
        public let documentID: UUID?

        public var committedText: String { correctedWord + trailing }

        public init(originalWord: String, correctedWord: String, trailing: String, documentID: UUID? = nil) {
            self.originalWord = originalWord
            self.correctedWord = correctedWord
            self.trailing = trailing
            self.documentID = documentID
        }
    }

    public struct RevertAction: Equatable, Sendable {
        public let deleteCount: Int
        public let replacement: String
        public let originalWord: String
        public let correctedWord: String

        public init(deleteCount: Int, replacement: String, originalWord: String, correctedWord: String) {
            self.deleteCount = deleteCount
            self.replacement = replacement
            self.originalWord = originalWord
            self.correctedWord = correctedWord
        }
    }

    private var pending: Entry?
    private var suppressedWord: String?
    private var suppressedDocumentID: UUID?

    public init() {}

    /// Records a newly committed auto-correction. Invalid or no-op entries clear pending state.
    public func record(_ entry: Entry) {
        guard !entry.originalWord.isEmpty,
              !entry.correctedWord.isEmpty,
              entry.originalWord != entry.correctedWord else {
            pending = nil
            return
        }
        pending = entry
        suppressedWord = nil
        suppressedDocumentID = nil
    }

    /// Consumes the pending auto-correction for Backspace.
    /// Always clears pending; reverts only when there is no selection, the document matches exactly,
    /// and `contextBefore` still ends with `committedText`.
    public func consumeForBackspace(contextBefore: String, hasSelection: Bool, documentID: UUID? = nil) -> RevertAction? {
        guard let entry = pending else { return nil }
        pending = nil
        guard !hasSelection,
              entry.documentID == documentID,
              contextBefore.hasSuffix(entry.committedText) else {
            return nil
        }
        suppressedWord = entry.originalWord
        suppressedDocumentID = documentID
        return RevertAction(
            deleteCount: entry.committedText.count,
            replacement: entry.originalWord,
            originalWord: entry.originalWord,
            correctedWord: entry.correctedWord
        )
    }

    public func isAutoCommitSuppressed(_ typedWord: String, documentID: UUID? = nil) -> Bool {
        guard let suppressed = suppressedWord else { return false }
        return suppressed == typedWord && suppressedDocumentID == documentID
    }

    public func syncContext(_ contextBefore: String) {
        guard let entry = pending else { return }
        if !contextBefore.hasSuffix(entry.committedText) {
            pending = nil
        }
    }

    public func clearPending() {
        pending = nil
    }

    public func clearSuppression() {
        suppressedWord = nil
        suppressedDocumentID = nil
    }

    public func reset() {
        pending = nil
        suppressedWord = nil
        suppressedDocumentID = nil
    }
}
