import Foundation

/// Lists in dictation (`ListFormatTests`), matching `ListFormat.kt` and `text_cleanup::bullet_list`.
public enum ListFormat {
    private static let paragraph = try! NSRegularExpression(pattern: "\\r?\\n[ \\t\\r]*\\n")
    private static let bullet = try! NSRegularExpression(pattern: "[ \\t]*[,;:]?[ \\t]*\\b(?:(?:next|new) bullet(?: point)?|bullet point)\\b[,.;:]?[ \\t]*", options: [.caseInsensitive])
    private static let notAfter = Set("a an the this that these those each every another my your his her its our their which what no any some first second third last one".split(separator: " ").map(String.init))
    private static let listMarker = try! NSRegularExpression(
        pattern: "(?:^|[\\s,.;:])((?:and\\s+)?(?:first(?:ly)?|second(?:ly)?|third(?:ly)?|fourth(?:ly)?|fifth(?:ly)?|finally|lastly|number\\s+(?:one|two|three|four|five|[1-5])))\\b,\\s+",
        options: [.caseInsensitive])

    public static func apply(_ text: String) -> String { bullets(text) ?? spokenList(text) ?? text }
    private static func capitalize(_ s: String) -> String { s.prefix(1).uppercased() + s.dropFirst() }
    private static func afterProseWord(_ ns: NSString, at loc: Int) -> Bool {
        notAfter.contains((ns.substring(to: loc).split(whereSeparator: { $0.isWhitespace }).last.map(String.init) ?? "").lowercased())
    }

    private static func splitParagraphs(_ text: String, _ fn: (String) -> String?) -> String?? {
        let ns = text as NSString
        guard let m = paragraph.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)) else { return nil }
        let head = ns.substring(to: m.range.location), tail = ns.substring(from: NSMaxRange(m.range))
        let a = fn(head), b = fn(tail)
        return .some(a == nil && b == nil ? nil : (a ?? head) + ns.substring(with: m.range) + (b ?? tail))
    }

    public static func bullets(_ text: String) -> String? {
        if let split = splitParagraphs(text, bullets) { return split }
        let ns = text as NSString
        var parts: [String] = [], from = 0
        for m in bullet.matches(in: text, options: [], range: NSRange(location: 0, length: ns.length)) where !afterProseWord(ns, at: m.range.location) {
            parts.append(ns.substring(with: NSRange(location: from, length: m.range.location - from))); from = NSMaxRange(m.range)
        }
        parts.append(ns.substring(from: from))
        if parts.count < 2 { return nil }
        var items: [String] = [], tail = ""
        for i in 1..<parts.count {
            var p = parts[i]
            if let nl = p.firstIndex(of: "\n") {
                if i == parts.count - 1 { tail = String(p[nl...]); p = String(p[..<nl]) }
                else { p = p.split(whereSeparator: { $0.isWhitespace }).joined(separator: " ") }
            }
            let item = cleanItem(p)
            if !item.isEmpty { items.append(capitalize(item)) }
        }
        if items.isEmpty { return nil }
        var intro = parts[0].trimmingCharacters(in: .whitespacesAndNewlines)
        if let last = intro.last {
            if last.isLetter || last.isNumber { intro += ":" }
            else if last == "," || last == ";" { intro = String(intro.dropLast()) + ":" }
        }
        return (intro.isEmpty ? "" : intro + "\n") + items.map { "- " + $0 }.joined(separator: "\n") + tail
    }

    public static func spokenList(_ text: String) -> String? {
        if let split = splitParagraphs(text, spokenList) { return split }
        let ns = text as NSString
        let marks: [(start: Int, end: Int, word: String)] = listMarker.matches(in: text, options: [], range: NSRange(location: 0, length: ns.length))
            .filter { !afterProseWord(ns, at: $0.range(at: 1).location) }
            .map { let g = $0.range(at: 1); return (g.location, NSMaxRange($0.range), ns.substring(with: g).lowercased()) }
        func strip(_ w: String) -> String { w.hasPrefix("and ") ? String(w.dropFirst(4)) : w }
        guard let opener = marks.firstIndex(where: { let w = strip($0.word).trimmingCharacters(in: .whitespaces); return w.hasPrefix("first") || w == "number one" || w == "number 1" }),
              marks.count - opener >= 2 else { return nil }
        let second = strip(marks[opener + 1].word)
        guard second.hasPrefix("second") || second.hasSuffix("two") || second.hasSuffix("2") || second == "finally" else { return nil }
        var intro = ns.substring(to: marks[opener].start)
        while let c = intro.last, c.isWhitespace || ",.;:".contains(c) { intro.removeLast() }
        var items: [String] = []
        for k in opener..<marks.count {
            let end = k + 1 < marks.count ? marks[k + 1].start : ns.length
            let raw = cleanItem(ns.substring(with: NSRange(location: marks[k].end, length: end - marks[k].end)))
            if raw.isEmpty { return nil }
            items.append(capitalize(raw))
        }
        return (intro.isEmpty ? "" : intro + ":\n") + "- " + items.joined(separator: "\n- ")
    }

    private static func cleanItem(_ s: String) -> String {
        func trim(_ x: String) -> String {
            var t = x.trimmingCharacters(in: .whitespacesAndNewlines)
            while let c = t.last, ",.;:".contains(c) { t.removeLast() }
            return t.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let t = trim(s)
        return t.hasSuffix(" and") ? trim(String(t.dropLast(4))) : t
    }
}
