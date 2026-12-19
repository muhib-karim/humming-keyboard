import Foundation

/// Pure Foundation auto-correction rules for keyboard typing on separator characters.
public enum AutoCorrectEngine {
    private static let separators: Set<String> = [" ", ",", ".", "!", "?", ";", ":", "\n"]

    private static let typoPairs: [String: String] = [
        "teh": "the",
        "hte": "the",
        "adn": "and",
        "taht": "that",
        "wiht": "with",
        "dont": "don't",
        "cant": "can't",
        "wont": "won't",
        "im": "I'm",
        "ive": "I've",
        "didnt": "didn't",
        "doesnt": "doesn't",
        "isnt": "isn't",
        "wasnt": "wasn't",
        "werent": "weren't",
        "arent": "aren't",
        "havent": "haven't",
        "hasnt": "hasn't",
        "youre": "you're",
        "theyre": "they're",
        "thats": "that's",
        "whats": "what's",
        "shouldnt": "shouldn't",
        "wouldnt": "wouldn't",
        "couldnt": "couldn't",
        "i": "I",
        "recieve": "receive",
        "definately": "definitely",
        "seperate": "separate",
        "occured": "occurred",
        "untill": "until",
        "wierd": "weird",
        "becuase": "because",
        "thier": "their",
        "acheive": "achieve",
        "beleive": "believe",
        "freind": "friend",
        "goverment": "government",
        "independant": "independent",
        "knowlege": "knowledge",
        "neccessary": "necessary",
        "occurence": "occurrence",
        "persistant": "persistent",
        "priviledge": "privilege",
        "publically": "publicly",
        "reccomend": "recommend",
        "refered": "referred",
        "relavant": "relevant",
        "succesful": "successful",
        "tommorow": "tomorrow",
        "truely": "truly",
        "writting": "writing",
        "alot": "a lot",
    ]

    public static func isSeparator(_ text: String) -> Bool {
        separators.contains(text)
    }

    /// Returns the trailing word (letters, digits, ASCII or curly apostrophe) immediately before the cursor.
    public static func extractTrailingWord(from contextBefore: String) -> String? {
        var idx = contextBefore.endIndex
        while idx > contextBefore.startIndex {
            let prev = contextBefore.index(before: idx)
            guard isWordChar(contextBefore[prev]) else { break }
            idx = prev
        }
        guard idx < contextBefore.endIndex else { return nil }
        if idx > contextBefore.startIndex {
            let lead = contextBefore[contextBefore.index(before: idx)]
            if lead == "." || lead == "-" { return nil }
        }
        let word = String(contextBefore[idx...])
        guard word.contains(where: { $0.isLetter || $0.isNumber }) else { return nil }
        return word
    }

    /// Returns a replacement word if `word` should be auto-corrected, or `nil` if unchanged.
    public static func correct(word: String, customWords: [String] = []) -> String? {
        guard !word.isEmpty else { return nil }
        let lower = word.lowercased()

        // 1. User "spoken -> written" single-word replacements take precedence.
        for entry in customWords {
            guard let arrowRange = entry.range(of: "->") else { continue }
            let left = entry[..<arrowRange.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines)
            let right = entry[arrowRange.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
            guard !left.isEmpty, !right.isEmpty, !left.contains(where: { $0.isWhitespace }) else { continue }
            if left.lowercased() == lower {
                return right != word ? right : nil
            }
        }

        // 2. Curated common English typos and contractions with capitalization preservation.
        if let target = typoPairs[lower] {
            let cased = applyCase(original: word, target: target)
            return cased != word ? cased : nil
        }

        // 3. Developer vocabulary canonical casing (reuses DevVocab's exact index).
        if let canonical = DevVocab.canonicalTerm(for: word), canonical != word {
            let letters = word.filter { $0.isLetter }
            let isAllCaps = letters.count > 1 && letters.allSatisfy { $0.isUppercase }
            let isSentenceInitialOfLower = canonical == lower && word.first?.isUppercase == true && word.dropFirst() == lower.dropFirst()
            if !isAllCaps && !isSentenceInitialOfLower {
                return canonical
            }
        }

        // 4. Unchanged.
        return nil
    }

    /// Returns up to `limit` ranked suggestions for `word` with the literal typed word first,
    /// followed by the primary auto-commit fix (if any) and prefix/dictionary matches.
    public static func suggestions(for word: String, customWords: [String] = [], limit: Int = 3) -> [String] {
        guard !word.isEmpty, limit > 0 else { return [] }
        let lower = word.lowercased()
        var results: [String] = [word]
        var seen: Set<String> = [word]

        func appendUnique(_ candidate: String?) {
            guard results.count < limit, let raw = candidate else { return }
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty, !seen.contains(trimmed) else { return }
            seen.insert(trimmed)
            results.append(trimmed)
        }

        // 1. Primary auto-commit fix always occupies the second slot when present.
        if let fixed = correct(word: word, customWords: customWords), fixed != word {
            appendUnique(fixed)
        }

        // 2. Prefix matches from user dictionary words and "spoken -> written" replacements.
        if results.count < limit {
            for entry in customWords {
                let trimmed = entry.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty else { continue }
                if let arrowRange = trimmed.range(of: "->") {
                    let left = trimmed[..<arrowRange.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines)
                    let right = trimmed[arrowRange.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
                    if !right.isEmpty && (left.lowercased().hasPrefix(lower) || right.lowercased().hasPrefix(lower)) {
                        appendUnique(right)
                    }
                } else if !trimmed.contains(where: { $0.isWhitespace }) && trimmed.lowercased().hasPrefix(lower) {
                    appendUnique(trimmed)
                }
                if results.count >= limit { break }
            }
        }

        // 3. Sorted unique typo targets matching prefix (deterministic ordering).
        if results.count < limit && lower.count >= 2 {
            let uniqueTargets = Set(typoPairs.values).sorted()
            for target in uniqueTargets where target.lowercased().hasPrefix(lower) {
                let cased = word.first?.isUppercase == true ? upperFirst(target) : target
                appendUnique(cased)
                if results.count >= limit { break }
            }
        }

        // 4. Developer vocabulary canonical terms matching prefix.
        if results.count < limit && lower.count >= 2 {
            for term in DevVocab.vocabPack where term.lowercased().hasPrefix(lower) {
                appendUnique(term)
                if results.count >= limit { break }
            }
        }

        return results
    }

    private static func isWordChar(_ c: Character) -> Bool {
        c.isLetter || c.isNumber || c == "'" || c == "\u{2019}"
    }

    private static func applyCase(original: String, target: String) -> String {
        let letters = original.filter { $0.isLetter }
        if letters.count > 1 && letters.allSatisfy({ $0.isUppercase }) {
            return target.uppercased()
        }
        if original.first?.isUppercase == true {
            return upperFirst(target)
        }
        return target
    }

    private static func upperFirst(_ s: String) -> String {
        guard let first = s.first else { return s }
        return String(first).uppercased() + s.dropFirst()
    }
}

/// Coordinates `AutoCorrectEngine` and `AutoCorrectUndo` for keyboard insert and backspace events.
public final class AutoCorrectSession {
    public struct InsertEffect: Equatable, Sendable {
        public let deleteCount: Int
        public let insertText: String
        public let didAutoCorrect: Bool

        public init(deleteCount: Int, insertText: String, didAutoCorrect: Bool) {
            self.deleteCount = deleteCount
            self.insertText = insertText
            self.didAutoCorrect = didAutoCorrect
        }
    }

    public struct BackspaceEffect: Equatable, Sendable {
        public let deleteCount: Int
        public let insertText: String
        public let didUndoAutoCorrect: Bool

        public init(deleteCount: Int, insertText: String, didUndoAutoCorrect: Bool) {
            self.deleteCount = deleteCount
            self.insertText = insertText
            self.didUndoAutoCorrect = didUndoAutoCorrect
        }
    }

    private let undo = AutoCorrectUndo()

    public init() {}

    public func handleInsert(
        _ text: String,
        contextBefore: String,
        documentID: UUID? = nil,
        autoCorrectEnabled: Bool,
        cancelOnEraseEnabled: Bool,
        customWords: [String] = []
    ) -> InsertEffect {
        guard autoCorrectEnabled, AutoCorrectEngine.isSeparator(text) else {
            undo.clearPending()
            if !autoCorrectEnabled {
                undo.clearSuppression()
            }
            return InsertEffect(deleteCount: 0, insertText: text, didAutoCorrect: false)
        }

        guard let word = AutoCorrectEngine.extractTrailingWord(from: contextBefore) else {
            undo.clearSuppression()
            undo.clearPending()
            return InsertEffect(deleteCount: 0, insertText: text, didAutoCorrect: false)
        }

        if undo.isAutoCommitSuppressed(word, documentID: documentID) || (text == "." && word == "i") {
            undo.clearSuppression()
            undo.clearPending()
            return InsertEffect(deleteCount: 0, insertText: text, didAutoCorrect: false)
        }

        if let corrected = AutoCorrectEngine.correct(word: word, customWords: customWords), corrected != word {
            undo.clearSuppression()
            if cancelOnEraseEnabled {
                undo.record(AutoCorrectUndo.Entry(
                    originalWord: word,
                    correctedWord: corrected,
                    trailing: text,
                    documentID: documentID
                ))
            } else {
                undo.clearPending()
            }
            return InsertEffect(deleteCount: word.count, insertText: corrected + text, didAutoCorrect: true)
        }

        undo.clearSuppression()
        undo.clearPending()
        return InsertEffect(deleteCount: 0, insertText: text, didAutoCorrect: false)
    }

    public func handleBackspace(
        contextBefore: String,
        hasSelection: Bool,
        documentID: UUID? = nil,
        cancelOnEraseEnabled: Bool
    ) -> BackspaceEffect {
        if cancelOnEraseEnabled,
           let action = undo.consumeForBackspace(contextBefore: contextBefore, hasSelection: hasSelection, documentID: documentID) {
            return BackspaceEffect(
                deleteCount: action.deleteCount,
                insertText: action.replacement,
                didUndoAutoCorrect: true
            )
        }
        undo.clearPending()
        return BackspaceEffect(deleteCount: 1, insertText: "", didUndoAutoCorrect: false)
    }

    public func invalidatePending() {
        undo.clearPending()
    }

    public func syncContext(_ contextBefore: String) {
        undo.syncContext(contextBefore)
    }
}
