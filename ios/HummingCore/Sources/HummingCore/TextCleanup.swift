import Foundation

/// Rule-based dictation clean-up matching `TextCleanup.kt` and `text_cleanup.rs`. Pure Foundation, covered by `TextCleanupTests`.
public enum TextCleanup {
    private static let W = "[\\p{L}\\p{M}\\p{N}_']"
    private static func re(_ p: String, _ ci: Bool = true) -> NSRegularExpression { try! NSRegularExpression(pattern: p, options: ci ? [.caseInsensitive] : []) }
    private static func trim(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }
    private static func fullRange(_ ns: NSString) -> NSRange { NSRange(location: 0, length: ns.length) }
    private static func applyRules(_ s: String, _ rules: [(NSRegularExpression, String)]) -> String { rules.reduce(s) { sub($0, $1.0, $1.1) } }
    private static func pad(_ value: Int, _ width: Int) -> String { let s = String(max(0, value)); return s.count >= width ? s : String(repeating: "0", count: width - s.count) + s }
    private static func applyUserVocab(_ raw: String, _ dictionary: [String], _ replacements: [(String, String)]) -> String { applyDictionary(replacePhrases(raw, replacements), terms: dictionary) }
    static func bare(_ token: String) -> String { sub(token, nonBare, "").lowercased() }
    private static func collapseSpaces(_ s: String) -> String { sub(s, spaces, " ").trimmingCharacters(in: .whitespaces) }
    private static func words(_ s: String) -> [String] { trim(s).components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty } }
    private static func isWordChar(_ c: Character) -> Bool { c.isLetter || c.isNumber || c == "'" }
    public static func compactTimes(_ input: String) -> String { subFn(input, timeAmPm) { $0[1] + $0[2].lowercased() + "m" } }
    public static func applyDictionary(_ input: String, terms: [String]) -> String { replacePhrases(input, terms.map { ($0, $0) }) }

    static func sub(_ s: String, _ r: NSRegularExpression, _ template: String) -> String {
        r.stringByReplacingMatches(in: s, options: [], range: NSRange(s.startIndex..., in: s), withTemplate: template)
    }
    static func subFn(_ s: String, _ r: NSRegularExpression, _ fn: ([String]) -> String) -> String {
        let ns = s as NSString
        var out = "", last = 0
        for m in r.matches(in: s, options: [], range: fullRange(ns)) {
            out += ns.substring(with: NSRange(location: last, length: m.range.location - last))
            out += fn((0..<m.numberOfRanges).map { let g = m.range(at: $0); return g.location == NSNotFound ? "" : ns.substring(with: g) })
            last = NSMaxRange(m.range)
        }
        return out + ns.substring(from: last)
    }

    private static let nonSpeech = re("\\[[^\\]]*]|\\((?:[^)]*(?:music|applause|silence|blank|inaudible|laugh)[^)]*)\\)|\\*[^*]+\\*")
    private static let filler = re("(?<!\(W))(?:um+|uh+|erm+|(?-i:[Ee]r)|hmm+)(?!\(W))[,.]?\\s*")
    private static let youKnow = re(",?\\s*\\byou know\\b,\\s*")
    private static let leading = re("^(?:(?:so|well|okay|ok|like|right)\\s*,\\s*)+")
    private static let marker = re(",\\s*(no wait|wait,? no|sorry,? i mean|i mean|sorry|no|scratch that|make that|or rather)\\s*,?\\s+")
    private static let unit = "(?:[ap]\\.?\\s?m\\.?|o'?clock|%|percent|dollars?|bucks|minutes?|mins?|hours?|days?|weeks?|k|kg|km|miles?)"
    private static let selfCorrectPre: [(NSRegularExpression, String)] = [
        (re("(?<![\\d.])(\\d{1,2})\\.0\\.(\\d{1,2}(?::\\d\\d)?\\s*(?:[ap]\\.?\\s?m\\.?|o'?clock))(?!\\w)"), "$1, no, $2"),
        (re("(?<![\\w.])(\\d+(?:[.:]\\d+)?)\\s*[,.]?\\s*(?:no|oh|know|nope)\\s*[,.]?\\s+(\\d+(?:[.:]\\d+)?\\s*\(unit))(?!\\w)"), "$1, no, $2"),
    ]
    private static let spoken: [(NSRegularExpression, String)] = [
        ("\\s*\\bquestion mark\\b", "?"), ("\\s*\\bexclamation (?:mark|point)\\b", "!"), ("\\s*\\bfull stop\\b", "."),
        ("\\s*\\bnew paragraph\\b\\s*", "\n\n"), ("\\s*\\bnew line\\b\\s*", "\n"), ("\\s*\\bcomma\\b", ","),
        ("\\s*\\bsemicolon\\b", ";"), ("\\s*\\bcolon\\b", ":"),
        ("[ \\t]*\\b(?:open|begin) quotes?\\b[,.]?\\s*", " \""), ("[ \\t]*,?[ \\t]*\\b(?:(?:close|end) quotes?|unquote)\\b", "\""),
        ("[ \\t]*,?[ \\t]*\\bopen (?:bracket|paren|parenthesis)\\b[,.]?\\s*", " ("),
        ("[ \\t]*,?[ \\t]*\\bclose (?:bracket|paren|parenthesis)\\b", ")"), ("\\s*\\b(?:ellipsis|dot dot dot)\\b", "..."),
    ].map { (re($0.0), NSRegularExpression.escapedTemplate(for: $0.1)) }
    private static let deleteWord = re("(?<![\\p{L}\\p{M}\\p{N}'\u{2019}])[\\p{L}\\p{M}\\p{N}'\u{2019}]+[,.!?]?\\s+(?:delete|scratch) (?:the )?last word\\b[,.!?]?")
    private static let deleteWordStart = re("^\\s*(?:(?:delete|scratch) (?:the )?last word\\b[,.!?]?\\s*)+")
    private static let strictFiller = re("(?<!\(W))(?:ah+|eh+|mm+|mhm|hm+)(?!\(W))[,.]?\\s*")
    private static let strictRules: [(NSRegularExpression, String)] = [
        (re("\\s*\\bperiod\\s*$"), "."), (re(",\\s*(?:you know|i guess|or something)\\s*(?=[.?!]|$)"), ""),
        (re(",\\s*(?:like|basically|actually|literally|honestly|sort of|kind of|i mean|you see|anyway)\\s*,\\s*"), " "),
        (re("(^|[.?!]\\s+)(?:(?:basically|actually|honestly|i mean|you know|anyway|anyways|so yeah)\\s*,\\s*)+"), "$1"),
    ]
    private static let doubled = re("([,;:])\\s*([,.?!;:])", false), arrow = re("\\s*(?:->|→)\\s*", false)
    private static let deleteSentence = re("^(?:ok(?:ay)?,? )?(?:delete|scratch|undo|remove) (?:that|the last sentence)$")
    private static let sentence = re("(?:[^.!?]|[.!?](?!\\s|$))+(?:[.!?]+(?=\\s|$)|$)", false)
    private static let timeAmPm = re("(?<![\\p{L}\\p{N}])(\\d{1,2}(?::\\d{2})?)\\s?([AaPp])\\.?\\s?[Mm](?=[\\s,.;!?]|$)", false)
    private static let nonWord = re("[^\\p{L}\\p{N}\\s]", false), multiSpace = re("\\s+", false)
    private static let nonBare = re("[^\\p{L}\\p{N}_']", false), spaces = re("[ \\t]+", false)
    private static let segEnd = re("[.?!;\\n]", false), dupPair = re("\\b(\\p{L}+ \\p{L}+) \\1\\b")
    private static let finishRules: [(NSRegularExpression, String)] = [
        (re("\\n[ \\t]+", false), "\n"), (re("\\s+([,.?!;:])", false), "$1"),
        (re("([,;:])(?=[^\\s\\d])", false), "$1 "), (re("(?<!\(W))i(?!\(W))", false), "I"),
    ]
    private static let sentCap = re("(^|[.?!]\\s+|\\n)([\"(]?)(\\p{Ll})", false), sentEnd = re("[.?!]\\s+", false)
    private static let keepRepeat = Set("had that very really so no bye ha haha go too more knock yeah yes".split(separator: " ").map(String.init))
    private static let questionStart = Set("what why how when where who which is are do does did can could would will should shall may am was were have has".split(separator: " ").map(String.init))
    private static let hallucinations: Set<String> = ["thank you for watching", "thanks for watching", "thank you so much for watching", "please subscribe", "like and subscribe", "you"]

    public static func isEnglishLocale(_ locale: String) -> Bool {
        let trimmed = trim(locale)
        if trimmed.isEmpty { return true }
        let primary = trimmed.lowercased().split { $0 == "-" || $0 == "_" }.first.map(String.init) ?? ""
        return primary.isEmpty || primary == "en"
    }

    public static func expandSnippets(_ text: String, now: Date = Date(), timeZone: TimeZone = .current,
                                      dateString: String? = nil, timeString: String? = nil, clipboard: String? = nil) -> String {
        guard text.contains("{") else { return text }
        var comps: DateComponents?
        if dateString == nil || timeString == nil {
            var cal = Calendar(identifier: .gregorian); cal.timeZone = timeZone
            comps = cal.dateComponents([.year, .month, .day, .hour, .minute], from: now)
        }
        let d = dateString ?? "\(pad(comps?.year ?? 0, 4))-\(pad(comps?.month ?? 0, 2))-\(pad(comps?.day ?? 0, 2))"
        let t = timeString ?? "\(pad(comps?.hour ?? 0, 2)):\(pad(comps?.minute ?? 0, 2))"
        var out = ""; out.reserveCapacity(text.count)
        var i = text.startIndex
        while i < text.endIndex {
            if text[i] == "{", let next = text.index(i, offsetBy: 1, limitedBy: text.endIndex), let close = text[next...].firstIndex(of: "}") {
                let inner = text[next..<close]
                if !inner.contains("{") {
                    let key = inner.lowercased()
                    let val: String? = key == "date" ? d : key == "time" ? t : key == "clipboard" ? clipboard : nil
                    if let val { out += val; i = text.index(after: close); continue }
                }
            }
            out.append(text[i]); i = text.index(after: i)
        }
        return out
    }

    public static func apply(_ raw: String, dictionary: [String] = [], strict: Bool = false, fillers: Bool = true,
                             replacements: [(String, String)] = [], devVocab: Bool = false, locale: String = "en",
                             protectedTerms: [String] = []) -> String {
        guard isEnglishLocale(locale) else { return trim(applyUserVocab(raw, dictionary, replacements)) }
        let terms = mergeProtectedTerms(dictionary: dictionary, extra: protectedTerms)
        return ListFormat.apply(retractSentences(prepare(raw, dictionary: dictionary, strict: strict, fillers: fillers, replacements: replacements, devVocab: devVocab, protectedTerms: terms)))
    }

    public static func appendChunk(_ raw: String, to transcript: inout String, clean: Bool = true,
                                   dictionary: [String] = [], strict: Bool = false, fillers: Bool = true,
                                   replacements: [(String, String)] = [], devVocab: Bool = false, locale: String = "en",
                                   protectedTerms: [String] = []) -> String {
        let english = isEnglishLocale(locale), englishClean = clean && english
        let terms = mergeProtectedTerms(dictionary: dictionary, extra: protectedTerms)
        let chunk = englishClean ? prepare(raw, dictionary: dictionary, strict: strict, fillers: fillers, replacements: replacements, devVocab: devVocab, protectedTerms: terms) : applyUserVocab(raw, dictionary, replacements)
        if !chunk.isEmpty {
            let prev = englishClean ? ListFormat.apply(transcript) : transcript
            let next = englishClean ? ListFormat.apply(chunk) : chunk
            let lastLine = prev.components(separatedBy: "\n").last ?? ""
            let sep = transcript.isEmpty ? "" : (next.hasPrefix("- ") || lastLine.hasPrefix("- ") ? "\n" : " ")
            let combined = transcript + sep + chunk
            transcript = english ? retractSentences(combined) : combined
        }
        return englishClean ? ListFormat.apply(transcript) : transcript
    }

    private static func mergeProtectedTerms(dictionary: [String], extra: [String]) -> [String] {
        guard !extra.isEmpty else { return dictionary }
        guard !dictionary.isEmpty else { return extra }
        var seen = Set(dictionary.map { $0.lowercased() })
        var out = dictionary
        for term in extra where seen.insert(term.lowercased()).inserted {
            out.append(term)
        }
        return out
    }

    private static func prepare(_ raw: String, dictionary: [String], strict: Bool, fillers: Bool,
                                replacements: [(String, String)], devVocab: Bool = false,
                                protectedTerms: [String] = []) -> String {
        var t = sub(replacePhrases(raw, replacements), nonSpeech, "")
        if isHallucination(t) { return "" }
        let strictOn = strict && fillers
        if fillers { t = sub(strictOn ? sub(sub(t, filler, ""), strictFiller, "") : sub(t, filler, ""), youKnow, " ") }
        t = deleteLastWord(applyRules(t, spoken))
        if strictOn { t = applyRules(t, strictRules) }
        t = collapseSpaces(t)
        if fillers { t = sub(t, leading, "") }
        t = removeRepeats(selfCorrect(t))
        if devVocab {
            let excluded = replacements.flatMap { [$0.0.lowercased(), $0.1.lowercased()] }
            t = DevVocab.clean(t, userEntries: dictionary.map { DictionaryEntry(written: $0) }, devPack: true, excludedLowercase: excluded)
        }
        t = applyDictionary(t, terms: dictionary)
        t = SpokenNumbers.apply(t, protectedTerms: protectedTerms)
        t = compactTimes(t)
        return finish(strictOn ? sub(t, doubled, "$2") : t)
    }

    public static func vocabulary(_ lines: [String]) -> (terms: [String], replacements: [(String, String)]) {
        var terms: [String] = [], pairs: [(String, String)] = []
        for raw in lines {
            let line = trim(raw)
            if line.isEmpty { continue }
            let ns = line as NSString
            guard let m = arrow.firstMatch(in: line, options: [], range: fullRange(ns)) else {
                if !terms.contains(line) { terms.append(line) }; continue
            }
            let spoken = ns.substring(to: m.range.location).trimmingCharacters(in: .whitespaces)
            let written = ns.substring(from: NSMaxRange(m.range)).trimmingCharacters(in: .whitespaces)
            if spoken.isEmpty || written.isEmpty { continue }
            pairs.append((spoken, written))
            if !terms.contains(written) { terms.append(written) }
        }
        return (terms, pairs)
    }

    public static func replacePhrases(_ input: String, _ pairs: [(String, String)]) -> String {
        pairs.reduce(input) { t, pair in
            let from = trim(pair.0), to = trim(pair.1)
            if from.isEmpty || to.isEmpty { return t }
            let body = words(from).map { NSRegularExpression.escapedPattern(for: $0) }.joined(separator: "\\s+")
            return sub(t, re("(?<!\(W))\(body)(?!\(W))"), NSRegularExpression.escapedTemplate(for: to))
        }
    }

    public static func isDeleteCommand(_ raw: String) -> Bool {
        var b = trim(raw)
        while let c = b.last, ".!?,".contains(c) { b.removeLast() }
        b = trim(b)
        return !b.isEmpty && deleteSentence.firstMatch(in: b, options: [], range: fullRange(b as NSString)) != nil
    }

    public static func retractSentences(_ text: String) -> String {
        let ns = text as NSString
        var out: [String] = [], changed = false
        for m in sentence.matches(in: text, options: [], range: fullRange(ns)) {
            let s = ns.substring(with: m.range)
            if trim(s).isEmpty { continue }
            if isDeleteCommand(s) { if !out.isEmpty { out.removeLast() }; changed = true } else { out.append(s) }
        }
        return changed ? trim(out.joined()) : text
    }

    public static func isHallucination(_ text: String) -> Bool {
        let n = sub(trim(sub(text.lowercased(), nonWord, "")), multiSpace, " ")
        return hallucinations.contains(n) || n.hasPrefix("subtitles by") || n.hasPrefix("transcribed by")
    }

    public static func selfCorrect(_ input: String) -> String {
        var text = applyRules(input, selfCorrectPre)
        for _ in 0..<5 {
            let ns = text as NSString
            guard let m = marker.firstMatch(in: text, options: [], range: fullRange(ns)) else { return text }
            let mk = ns.substring(with: m.range(at: 1)).lowercased(), pre = ns.substring(to: m.range.location), preNs = pre as NSString
            let boundary = [". ", "? ", "! ", "\n"].reduce(-1) { acc, sep in
                let r = preNs.range(of: sep, options: .backwards)
                return r.location == NSNotFound ? acc : max(acc, r.location)
            }
            let head = boundary < 0 ? "" : preNs.substring(to: boundary + (preNs.substring(with: NSRange(location: boundary, length: 1)) == "\n" ? 1 : 2))
            let seg = preNs.substring(from: (head as NSString).length), post = ns.substring(from: NSMaxRange(m.range)), postNs = post as NSString
            let endR = segEnd.firstMatch(in: post, options: [], range: fullRange(postNs))
            let y = endR != nil ? postNs.substring(to: endR!.range.location) : post
            let tail = endR != nil ? postNs.substring(from: endR!.range.location) : ""
            let bw = words(seg), yw = words(y)
            if bw.isEmpty || yw.isEmpty { return text }
            let y0 = bare(yw[0])
            var cut = bw.lastIndex(where: { bare($0) == y0 })
            if cut == nil && yw[0].contains(where: { $0.isNumber }) { cut = bw.lastIndex(where: { $0.contains(where: { $0.isNumber }) }) }
            if cut == nil, yw[0].first?.isUppercase == true, bw.count > 1 {
                cut = (1..<bw.count).reversed().first(where: { bw[$0].first?.isUppercase == true })
            }
            if cut == nil {
                if mk == "no" { return text }
                cut = bw.count > 1 ? max(bw.count - (yw.count == 1 ? 1 : min(yw.count, bw.count - 1)), 0) : 0
            }
            text = head + (Array(bw[0..<cut!]) + yw).joined(separator: " ") + tail
        }
        return text
    }

    public static func removeRepeats(_ input: String) -> String {
        var out: [String] = []
        for tok in input.components(separatedBy: " ") {
            if let prev = out.last {
                let a = bare(prev), b = bare(tok), prevEndsClause = prev.last.map { ",.?!;:".contains($0) } ?? false
                if !a.isEmpty && a == b && !keepRepeat.contains(a) && !prevEndsClause {
                    let trailing = tok.lastIndex(where: isWordChar).map { String(tok[tok.index(after: $0)...]) } ?? ""
                    var p = prev
                    while let c = p.last, !isWordChar(c) { p.removeLast() }
                    out[out.count - 1] = p + trailing
                    continue
                }
            }
            out.append(tok)
        }
        return sub(out.joined(separator: " "), dupPair, "$1")
    }

    public static func deleteLastWord(_ input: String) -> String {
        var t = input
        for _ in 0..<5 { let next = sub(sub(t, deleteWordStart, ""), deleteWord, ""); if next == t { break }; t = next }
        return t
    }

    public static func finish(_ input: String) -> String {
        var t = subFn(applyRules(collapseSpaces(input), finishRules), sentCap) { $0[1] + $0[2] + $0[3].uppercased() }
        if let last = t.last, last.isLetter || last.isNumber || last == "'" || last == "\"" {
            let tNs = t as NSString
            let lastSent = sentEnd.matches(in: t, options: [], range: fullRange(tNs)).last.map { tNs.substring(from: NSMaxRange($0.range)) } ?? t
            t += questionStart.contains(words(lastSent).first.map { bare($0) } ?? "") ? "?" : "."
        }
        return t
    }
}
