import Foundation

/// Pure 3-slot suggestion stabilizer keeping shown suggestions in their original slot
/// while typing the same word prefix:
/// - Slot 0 (left): literal typed word
/// - Slot 1 (center): auto-commit correction / primary suggestion
/// - Slot 2 (right): secondary suggestion
public struct SteadyStrip: Equatable, Sendable {
    public static let slotCount = 3

    public private(set) var slots: [String] = ["", "", ""]
    public private(set) var activePrefix: String = ""

    public init() {}

    /// Updates slots directly from `AutoCorrectEngine` for the current trailing word.
    @discardableResult
    public mutating func update(typedWord: String, customWords: [String] = []) -> [String] {
        let autoCommit = AutoCorrectEngine.correct(word: typedWord, customWords: customWords)
        let candidates = AutoCorrectEngine.suggestions(for: typedWord, customWords: customWords, limit: Self.slotCount)
        return update(typedWord: typedWord, candidates: candidates, autoCommit: autoCommit)
    }

    /// Stabilizes up to 3 suggestions for `typedWord`, preserving slot assignments while the word prefix matches.
    @discardableResult
    public mutating func update(typedWord: String, candidates: [String], autoCommit: String? = nil) -> [String] {
        let literal = typedWord.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !literal.isEmpty else {
            reset()
            return slots
        }

        let lowerLiteral = literal.lowercased()
        let lowerPrefix = activePrefix.lowercased()
        let sameWord = !lowerPrefix.isEmpty && (lowerLiteral.hasPrefix(lowerPrefix) || lowerPrefix.hasPrefix(lowerLiteral))

        // Build clean ordered candidate pool excluding literal duplicates.
        var pool: [String] = []
        func addCandidate(_ raw: String?) {
            guard let item = raw?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !item.isEmpty,
                  item != literal,
                  !pool.contains(item) else { return }
            pool.append(item)
        }
        addCandidate(autoCommit)
        for c in candidates { addCandidate(c) }

        let poolSet = Set(pool)
        var next = [literal, "", ""]

        if sameWord {
            // Keep existing non-literal suggestions pinned in their original slots while still relevant.
            for idx in 1..<Self.slotCount {
                let prev = slots[idx]
                guard !prev.isEmpty, prev != literal else { continue }
                let stillRelevant = poolSet.contains(prev) || prev.lowercased().hasPrefix(lowerLiteral)
                if stillRelevant && !next.contains(prev) {
                    next[idx] = prev
                }
            }
        }

        // Fill open slots in priority order (prefer center slot 1, then right slot 2).
        for idx in 1..<Self.slotCount where next[idx].isEmpty {
            if let candidate = pool.first(where: { !next.contains($0) }) {
                next[idx] = candidate
            }
        }

        slots = next
        activePrefix = literal
        return slots
    }

    public mutating func reset() {
        slots = ["", "", ""]
        activePrefix = ""
    }
}
