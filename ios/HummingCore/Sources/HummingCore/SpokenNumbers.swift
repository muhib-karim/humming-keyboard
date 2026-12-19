import Foundation

/// Deterministic rule-based English spoken-number inverse text normalization (ITN),
/// matching `rust/humming-core/src/spoken_numbers.rs` and `core/testdata/spoken_numbers_vectors.json`.
public enum SpokenNumbers {
    private struct Token {
        let wsBefore: String
        let raw: String
        let lead: String
        let core: String
        let tail: String
        let lower: String
    }

    private static let units: [String: UInt64] = [
        "zero": 0, "one": 1, "two": 2, "three": 3, "four": 4,
        "five": 5, "six": 6, "seven": 7, "eight": 8, "nine": 9,
    ]
    private static let digitOrOh: [String: Character] = [
        "zero": "0", "oh": "0", "one": "1", "two": "2", "three": "3", "four": "4",
        "five": "5", "six": "6", "seven": "7", "eight": "8", "nine": "9",
    ]
    private static let teens: [String: UInt64] = [
        "ten": 10, "eleven": 11, "twelve": 12, "thirteen": 13, "fourteen": 14,
        "fifteen": 15, "sixteen": 16, "seventeen": 17, "eighteen": 18, "nineteen": 19,
    ]
    private static let tens: [String: UInt64] = [
        "twenty": 20, "thirty": 30, "forty": 40, "fifty": 50,
        "sixty": 60, "seventy": 70, "eighty": 80, "ninety": 90,
    ]
    private static let ordinalWords: [String: UInt64] = [
        "first": 1, "second": 2, "third": 3, "fourth": 4, "fifth": 5,
        "sixth": 6, "seventh": 7, "eighth": 8, "ninth": 9, "tenth": 10,
        "eleventh": 11, "twelfth": 12, "thirteenth": 13, "fourteenth": 14, "fifteenth": 15,
        "sixteenth": 16, "seventeenth": 17, "eighteenth": 18, "nineteenth": 19,
        "twentieth": 20, "thirtieth": 30,
    ]
    private static let centuries: [String: UInt64] = [
        "eleven": 11, "twelve": 12, "thirteen": 13, "fourteen": 14, "fifteen": 15,
        "sixteen": 16, "seventeen": 17, "eighteen": 18, "nineteen": 19, "twenty": 20,
    ]
    private static let months: Set<String> = [
        "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december",
    ]
    private static let largeScales: Set<String> = ["million", "billion", "trillion"]
    private static let currencyWords: Set<String> = ["dollar", "dollars", "cent", "cents"]
    private static let unitWords: Set<String> = [
        "foot", "feet", "inch", "inches", "mile", "miles", "yard", "yards",
        "meter", "meters", "metre", "metres", "cm", "mm", "km", "kilometer", "kilometers",
        "pound", "pounds", "lb", "lbs", "ounce", "ounces", "oz", "gram", "grams",
        "kg", "kilogram", "kilograms", "ton", "tons", "cup", "cups",
        "liter", "liters", "litre", "litres", "gallon", "gallons",
        "second", "seconds", "sec", "secs", "minute", "minutes", "min", "mins",
        "hour", "hours", "hr", "hrs", "day", "days", "week", "weeks",
        "month", "months", "year", "years", "degree", "degrees",
        "step", "steps", "page", "pages", "line", "lines", "word", "words",
        "file", "files", "item", "items", "option", "options", "thing", "things",
        "time", "times", "way", "ways", "point", "points", "ticket", "tickets",
        "seat", "seats", "room", "rooms", "floor", "floors", "block", "blocks",
        "star", "stars", "byte", "bytes", "bit", "bits", "pixel", "pixels",
        "buck", "bucks", "euro", "euros",
    ]
    private static let irregularPlurals: Set<String> = [
        "people", "children", "men", "women", "teeth", "geese", "sheep", "fish",
    ]
    private static let nonCountedSWords: Set<String> = [
        "is", "as", "us", "has", "was", "his", "this", "its", "does", "yes", "thus",
        "plus", "minus", "times", "equals", "across", "always", "perhaps", "sometimes",
        "ours", "yours", "theirs", "hers", "less",
    ]
    private static let guardedBeforeOne: Set<String> = [
        "no", "any", "some", "every", "each", "that", "this", "which",
        "another", "only", "number", "the",
    ]

    public static func apply(_ text: String, protectedTerms: [String] = []) -> String {
        guard !text.isEmpty else { return "" }
        let (tokens, trailingWS) = tokenize(text)
        guard !tokens.isEmpty else { return text }

        var mask = Array(repeating: false, count: tokens.count)
        markProtectedTerms(tokens, terms: protectedTerms, mask: &mask)
        markProperNouns(tokens, mask: &mask)
        markArithmetic(tokens, mask: &mask)

        var out = ""
        out.reserveCapacity(text.count)
        var i = 0

        while i < tokens.count {
            let tok = tokens[i]
            if mask[i] || tok.core.isEmpty {
                pushRaw(&out, tok)
                i += 1
                continue
            }
            if tok.core.contains("$") || tok.core.contains(where: { $0.isASCII && $0.isNumber }) {
                pushRaw(&out, tok)
                i += 1
                continue
            }

            // 1. Date: "<Month> <ordinal 1...31>" -> "November 22nd"
            if months.contains(tok.lower), canContinue(tokens, mask, i, i + 1),
               let (day, end) = parseOrdinalDate(tokens, mask, i + 1) {
                pushSpan(&out, tokens, i, end, "\(tok.core) \(day)\(ordinalSuffix(day))")
                i = end
                continue
            }

            // 2. Date: "the <ordinal 1...31> of <Month>" -> "the 4th of July"
            if i > 0, tokens[i - 1].lower == "the", tokens[i - 1].tail.isEmpty,
               let (day, end) = parseOrdinalDate(tokens, mask, i),
               canContinue(tokens, mask, end - 1, end),
               tokens[end].lower == "of",
               canContinue(tokens, mask, end, end + 1),
               months.contains(tokens[end + 1].lower) {
                pushSpan(&out, tokens, i, end, "\(day)\(ordinalSuffix(day))")
                i = end
                continue
            }

            // 3. Years: "nineteen ninety nine" -> "1999", "twenty twenty six" -> "2026"
            if let (year, end) = parseYear(tokens, mask, i) {
                pushSpan(&out, tokens, i, end, "\(year)")
                i = end
                continue
            }

            // 4. Optional leading sign: "minus" / "negative"
            let hasSign = (tok.lower == "minus" || tok.lower == "negative") && canContinue(tokens, mask, i, i + 1)
            let numStart = hasSign ? i + 1 : i
            let sign = hasSign ? "-" : ""

            // 5. Times with markers (unsigned only): "six am", "seven fifteen pm", "nine o'clock"
            if !hasSign, let (formatted, end) = parseTime(tokens, mask, i) {
                pushSpan(&out, tokens, i, end, formatted)
                i = end
                continue
            }

            // 6. Decimals / versions (+ optional percent or large scale)
            if let (dec, initialEnd) = parseDecimal(tokens, mask, numStart) {
                var end = initialEnd
                var body = "\(sign)\(dec)"
                if canContinue(tokens, mask, end - 1, end) {
                    let nextW = tokens[end].lower
                    if nextW == "percent" {
                        body.append("%")
                        end += 1
                    } else if largeScales.contains(nextW) {
                        body += " \(nextW)"
                        end += 1
                    }
                }
                pushSpan(&out, tokens, i, end, body)
                i = end
                continue
            }

            // 7. Money / percent / large scale
            if let (val, initialEnd) = parseCardinal(tokens, mask, numStart) {
                var end = initialEnd
                if canContinue(tokens, mask, end - 1, end) {
                    let nextW = tokens[end].lower
                    if nextW == "dollar" || nextW == "dollars" {
                        end += 1
                        var body = "\(sign)$\(formatInt(val))"
                        var centsPos = end
                        if canContinue(tokens, mask, end - 1, end), tokens[end].lower == "and" {
                            centsPos = end + 1
                        }
                        if centsPos != end, canContinue(tokens, mask, centsPos - 1, centsPos),
                           let (cents, cEnd) = parseUnder100(tokens, mask, centsPos),
                           canContinue(tokens, mask, cEnd - 1, cEnd),
                           tokens[cEnd].lower == "cent" || tokens[cEnd].lower == "cents" {
                            body = "\(sign)$\(formatInt(val)).\(pad2(cents))"
                            end = cEnd + 1
                        }
                        pushSpan(&out, tokens, i, end, body)
                        i = end
                        continue
                    }
                    if nextW == "percent" {
                        pushSpan(&out, tokens, i, end + 1, "\(sign)\(formatInt(val))%")
                        i = end + 1
                        continue
                    }
                    if largeScales.contains(nextW) {
                        pushSpan(&out, tokens, i, end + 1, "\(sign)\(formatInt(val)) \(nextW)")
                        i = end + 1
                        continue
                    }
                }
            }

            // 8. Digit runs & 10-digit phone numbers (unsigned only, len >= 3)
            if !hasSign, let (run, end) = parseDigitRun(tokens, mask, i) {
                pushSpan(&out, tokens, i, end, run)
                i = end
                continue
            }

            // 9. Ranges / ratios ("five to ten", "one in ten") and height ("five foot six")
            if !hasSign, let (val1, end1) = parseCardinal(tokens, mask, i),
               canContinue(tokens, mask, end1 - 1, end1) {
                let mid = tokens[end1].lower
                if (mid == "to" || mid == "in"), canContinue(tokens, mask, end1, end1 + 1),
                   let (val2, end2) = parseCardinal(tokens, mask, end1 + 1) {
                    pushSpan(&out, tokens, i, end2, "\(formatInt(val1)) \(mid) \(formatInt(val2))")
                    i = end2
                    continue
                }
                if (mid == "foot" || mid == "feet"), canContinue(tokens, mask, end1, end1 + 1),
                   let (val2, end2) = parseCardinal(tokens, mask, end1 + 1), val2 <= 11 {
                    pushSpan(&out, tokens, i, end2, "\(formatInt(val1)) \(tokens[end1].core) \(formatInt(val2))")
                    i = end2
                    continue
                }
            }

            // 10. Cardinals: signed, multi-token, >= 10, or 0...9 in unit/plural context
            if let (val, end) = parseCardinal(tokens, mask, numStart) {
                let tokenCount = end - numStart
                let convert: Bool
                if hasSign || tokenCount >= 2 || val >= 10 {
                    convert = true
                } else if val == 1 {
                    convert = !isGuardedBeforeOne(tokens, numStart)
                        && canContinue(tokens, mask, end - 1, end)
                        && unitWords.contains(tokens[end].lower)
                } else {
                    convert = canContinue(tokens, mask, end - 1, end)
                        && isPluralCountedNoun(tokens[end].lower)
                }
                if convert {
                    pushSpan(&out, tokens, i, end, "\(sign)\(formatInt(val))")
                    i = end
                    continue
                }
            }

            pushRaw(&out, tok)
            i += 1
        }

        out += trailingWS
        return out
    }

    private static func splitAffixes(_ raw: String) -> (String, String, String) {
        let chars = Array(raw)
        guard let leadEnd = chars.firstIndex(where: { $0.isLetter || $0.isNumber || $0 == "$" }) else {
            return (raw, "", "")
        }
        let rest = chars[leadEnd...]
        guard let lastIdx = rest.lastIndex(where: { $0.isLetter || $0.isNumber || $0 == "%" || $0 == "'" || $0 == "\u{2019}" }) else {
            return (String(chars[..<leadEnd]), "", String(rest))
        }
        let tailStart = rest.index(after: lastIdx)
        return (String(chars[..<leadEnd]), String(rest[..<tailStart]), String(rest[tailStart...]))
    }

    private static func tokenize(_ text: String) -> ([Token], String) {
        var tokens: [Token] = []
        let chars = Array(text)
        var i = 0
        while i < chars.count {
            let wsStart = i
            while i < chars.count && chars[i].isWhitespace { i += 1 }
            let wsBefore = String(chars[wsStart..<i])
            if i >= chars.count {
                return (tokens, wsBefore)
            }
            let tokStart = i
            while i < chars.count && !chars[i].isWhitespace { i += 1 }
            let raw = String(chars[tokStart..<i])
            let (lead, core, tail) = splitAffixes(raw)
            tokens.append(Token(
                wsBefore: wsBefore,
                raw: raw,
                lead: lead,
                core: core,
                tail: tail,
                lower: core.lowercased()
            ))
        }
        return (tokens, "")
    }

    private static func isNumberWord(_ w: String) -> Bool {
        units[w] != nil || teens[w] != nil || tens[w] != nil || w == "hundred" || w == "thousand" || largeScales.contains(w)
    }

    private static func isDigitOrNumber(_ tok: Token) -> Bool {
        isNumberWord(tok.lower) || (!tok.core.isEmpty && tok.core.allSatisfy { $0.isASCII && $0.isNumber })
    }

    private static func startsUpper(_ core: String) -> Bool {
        guard let first = core.unicodeScalars.first else { return false }
        return first.value >= 65 && first.value <= 90
    }

    private static func canContinue(_ tokens: [Token], _ protected: [Bool], _ prev: Int, _ next: Int) -> Bool {
        prev >= 0 && prev < tokens.count && next < tokens.count
            && !protected[next]
            && tokens[prev].tail.isEmpty
            && tokens[next].lead.isEmpty
            && !tokens[next].wsBefore.contains("\n")
    }

    private static func normAlnum(_ s: String) -> String {
        String(s.lowercased().filter { $0.isLetter || $0.isNumber })
    }

    private static func markProtectedTerms(_ tokens: [Token], terms: [String], mask: inout [Bool]) {
        guard !terms.isEmpty else { return }
        let normalizedTokens = tokens.map { normAlnum($0.core) }
        for term in terms {
            let words = term
                .split { $0.isWhitespace || $0 == "-" || $0 == "_" }
                .map { normAlnum(String($0)) }
                .filter { !$0.isEmpty }
            guard !words.isEmpty else { continue }
            let joined = words.joined()
            for i in 0..<tokens.count {
                if words.count > 1 && normalizedTokens[i] == joined {
                    mask[i] = true
                }
                if i + words.count <= tokens.count {
                    var matched = true
                    for j in 0..<words.count where normalizedTokens[i + j] != words[j] {
                        matched = false
                        break
                    }
                    if matched {
                        for j in 0..<words.count { mask[i + j] = true }
                    }
                }
            }
        }
    }

    private static func markProperNouns(_ tokens: [Token], mask: inout [Bool]) {
        var i = 0
        while i < tokens.count {
            if !startsUpper(tokens[i].core) || months.contains(tokens[i].lower) {
                i += 1
                continue
            }
            let runStart = i
            var runEnd = i + 1
            while runEnd < tokens.count
                && tokens[runEnd - 1].tail.isEmpty
                && tokens[runEnd].lead.isEmpty
                && !tokens[runEnd].wsBefore.contains("\n")
                && startsUpper(tokens[runEnd].core) {
                runEnd += 1
            }
            if runEnd - runStart >= 2 {
                let hasNonNumCap = tokens[runStart..<runEnd].contains { t in
                    !isNumberWord(t.lower)
                        && !months.contains(t.lower)
                        && !currencyWords.contains(t.lower)
                        && timeMarker(t.lower) == nil
                        && t.lower != "percent"
                        && t.lower != "o'clock"
                        && ordinalWords[t.lower] == nil
                }
                if hasNonNumCap {
                    for j in runStart..<runEnd { mask[j] = true }
                }
            }
            i = runEnd
        }
    }

    private static func arithOpEnd(_ tokens: [Token], _ idx: Int) -> Int? {
        switch tokens[idx].lower {
        case "minus", "plus", "times", "equals": return idx + 1
        case "divided" where idx + 1 < tokens.count && tokens[idx + 1].lower == "by": return idx + 2
        default: return nil
        }
    }

    private static func markArithmetic(_ tokens: [Token], mask: inout [Bool]) {
        var i = 1
        while i < tokens.count {
            if let afterOp = arithOpEnd(tokens, i) {
                let prevOK = tokens[i - 1].tail.isEmpty
                    && !tokens[i].wsBefore.contains("\n")
                    && isDigitOrNumber(tokens[i - 1])
                let nextOK = afterOp < tokens.count
                    && tokens[afterOp - 1].tail.isEmpty
                    && isDigitOrNumber(tokens[afterOp])
                if prevOK && nextOK {
                    var start = i - 1
                    while start > 0 && tokens[start - 1].tail.isEmpty && isNumberWord(tokens[start - 1].lower) {
                        start -= 1
                    }
                    var end = afterOp + 1
                    while end < tokens.count && tokens[end - 1].tail.isEmpty && isNumberWord(tokens[end].lower) {
                        end += 1
                    }
                    while end + 1 < tokens.count && tokens[end - 1].tail.isEmpty {
                        if let nextOpEnd = arithOpEnd(tokens, end),
                           nextOpEnd < tokens.count,
                           isDigitOrNumber(tokens[nextOpEnd]) {
                            end = nextOpEnd + 1
                            while end < tokens.count && tokens[end - 1].tail.isEmpty && isNumberWord(tokens[end].lower) {
                                end += 1
                            }
                            continue
                        }
                        if tokens[end].lower == "is" && isDigitOrNumber(tokens[end + 1]) {
                            end += 2
                            while end < tokens.count && tokens[end - 1].tail.isEmpty && isNumberWord(tokens[end].lower) {
                                end += 1
                            }
                            continue
                        }
                        break
                    }
                    for j in start..<end { mask[j] = true }
                    i = end
                    continue
                }
            }
            i += 1
        }
    }

    private static func timeMarker(_ w: String) -> String? {
        switch w {
        case "am", "a.m": return "AM"
        case "pm", "p.m": return "PM"
        default: return nil
        }
    }

    private static func parseOrdinalDate(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (UInt64, Int)? {
        guard start < tokens.count, !protected[start] else { return nil }
        if let n = ordinalWords[tokens[start].lower] {
            return (1...31).contains(n) ? (n, start + 1) : nil
        }
        if let t = tens[tokens[start].lower], (t == 20 || t == 30),
           canContinue(tokens, protected, start, start + 1),
           let u = ordinalWords[tokens[start + 1].lower], (1...9).contains(u) {
            let val = t + u
            return (1...31).contains(val) ? (val, start + 2) : nil
        }
        return nil
    }

    private static func parseUnder100(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (UInt64, Int)? {
        guard start < tokens.count, !protected[start] else { return nil }
        let w = tokens[start].lower
        if let u = units[w] { return (u, start + 1) }
        if let tn = teens[w] { return (tn, start + 1) }
        if let t = tens[w] {
            if canContinue(tokens, protected, start, start + 1),
               let u = units[tokens[start + 1].lower], u >= 1 {
                return (t + u, start + 2)
            }
            return (t, start + 1)
        }
        return nil
    }

    private static func parseUnder1000(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (UInt64, Int)? {
        guard start < tokens.count, !protected[start] else { return nil }
        var pos = start
        var value: UInt64 = 0
        var sawHundred = false

        if tokens[pos].lower == "a",
           canContinue(tokens, protected, pos, pos + 1),
           tokens[pos + 1].lower == "hundred" {
            value = 100
            pos += 2
            sawHundred = true
        } else if let u = units[tokens[pos].lower] {
            if u >= 1, canContinue(tokens, protected, pos, pos + 1), tokens[pos + 1].lower == "hundred" {
                value = u * 100
                pos += 2
                sawHundred = true
            } else {
                return (u, pos + 1)
            }
        } else if let tn = teens[tokens[pos].lower] {
            if canContinue(tokens, protected, pos, pos + 1), tokens[pos + 1].lower == "hundred" {
                value = tn * 100
                pos += 2
                sawHundred = true
            } else {
                return (tn, pos + 1)
            }
        } else if let (v, next) = parseUnder100(tokens, protected, pos) {
            return (v, next)
        } else {
            return nil
        }

        if sawHundred {
            var restPos = pos
            if canContinue(tokens, protected, pos - 1, pos), tokens[pos].lower == "and" {
                restPos = pos + 1
            }
            if (restPos == pos || canContinue(tokens, protected, pos, restPos)),
               canContinue(tokens, protected, restPos - 1, restPos),
               let (rem, next) = parseUnder100(tokens, protected, restPos), rem > 0 {
                value += rem
                pos = next
            }
        }

        return (value, pos)
    }

    private static func parseCardinal(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (UInt64, Int)? {
        guard start < tokens.count, !protected[start] else { return nil }
        if tokens[start].lower == "a",
           canContinue(tokens, protected, start, start + 1),
           tokens[start + 1].lower == "thousand" {
            var pos = start + 2
            var total: UInt64 = 1_000
            var restPos = pos
            if canContinue(tokens, protected, pos - 1, pos), tokens[pos].lower == "and" {
                restPos = pos + 1
            }
            if canContinue(tokens, protected, restPos - 1, restPos),
               let (rem, next) = parseUnder1000(tokens, protected, restPos), rem > 0 {
                total += rem
                pos = next
            }
            return (total, pos)
        }

        guard let (first, initialPos) = parseUnder1000(tokens, protected, start) else { return nil }
        var pos = initialPos
        var total = first

        if canContinue(tokens, protected, pos - 1, pos), tokens[pos].lower == "thousand", first > 0 {
            total = first * 1_000
            pos += 1
            var restPos = pos
            if canContinue(tokens, protected, pos - 1, pos), tokens[pos].lower == "and" {
                restPos = pos + 1
            }
            if canContinue(tokens, protected, restPos - 1, restPos),
               let (rem, next) = parseUnder1000(tokens, protected, restPos), rem > 0 {
                total += rem
                pos = next
            }
        }

        return (total, pos)
    }

    private static func parseYear(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (UInt64, Int)? {
        guard start < tokens.count, !protected[start],
              let century = centuries[tokens[start].lower],
              canContinue(tokens, protected, start, start + 1) else {
            return nil
        }

        let tailVal: UInt64
        let end: Int
        if tokens[start + 1].lower == "oh", canContinue(tokens, protected, start + 1, start + 2) {
            guard let u = units[tokens[start + 2].lower], u > 0 else { return nil }
            tailVal = u
            end = start + 3
        } else if let (v, next) = parseUnder100(tokens, protected, start + 1), v >= 10 {
            tailVal = v
            end = next
        } else {
            return nil
        }

        if canContinue(tokens, protected, end - 1, end) {
            let after = tokens[end].lower
            if currencyWords.contains(after) || largeScales.contains(after) || after == "percent" || after == "point" || timeMarker(after) != nil {
                return nil
            }
        }
        return (century * 100 + tailVal, end)
    }

    private static func parseTime(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (String, Int)? {
        guard let (hour, hEnd) = parseUnder100(tokens, protected, start),
              (1...12).contains(hour),
              canContinue(tokens, protected, hEnd - 1, hEnd) else {
            return nil
        }
        let nextW = tokens[hEnd].lower
        if nextW == "o'clock" || nextW == "o\u{2019}clock" {
            return ("\(hour) o'clock", hEnd + 1)
        }
        if let marker = timeMarker(nextW) {
            return ("\(hour) \(marker)", hEnd + 1)
        }
        if nextW == "oh", canContinue(tokens, protected, hEnd, hEnd + 1),
           let u = units[tokens[hEnd + 1].lower], u <= 9,
           canContinue(tokens, protected, hEnd + 1, hEnd + 2),
           let marker = timeMarker(tokens[hEnd + 2].lower) {
            return ("\(hour):\(pad2(u)) \(marker)", hEnd + 3)
        }
        if let (minute, mEnd) = parseUnder100(tokens, protected, hEnd),
           (10...59).contains(minute),
           canContinue(tokens, protected, mEnd - 1, mEnd),
           let marker = timeMarker(tokens[mEnd].lower) {
            return ("\(hour):\(pad2(minute)) \(marker)", mEnd + 1)
        }
        return nil
    }

    private static func parseDecimal(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (String, Int)? {
        guard let (intVal, initialPos) = parseCardinal(tokens, protected, start) else { return nil }
        var pos = initialPos
        guard canContinue(tokens, protected, pos - 1, pos), tokens[pos].lower == "point" else { return nil }
        var out = formatInt(intVal)
        var segments = 0

        while canContinue(tokens, protected, pos - 1, pos), tokens[pos].lower == "point" {
            let segStart = pos + 1
            guard canContinue(tokens, protected, pos, segStart) else { break }
            if teens[tokens[segStart].lower] != nil || tens[tokens[segStart].lower] != nil {
                if let (v, next) = parseUnder100(tokens, protected, segStart) {
                    out += ".\(v)"
                    pos = next
                    segments += 1
                    continue
                }
            }
            var dPos = segStart
            var digits = ""
            while dPos < tokens.count && (dPos == segStart || canContinue(tokens, protected, dPos - 1, dPos)) {
                if let ch = digitOrOh[tokens[dPos].lower] {
                    digits.append(ch)
                    dPos += 1
                } else {
                    break
                }
            }
            guard !digits.isEmpty else { break }
            out += ".\(digits)"
            pos = dPos
            segments += 1
        }
        return segments > 0 ? (out, pos) : nil
    }

    private static func parseDigitRun(_ tokens: [Token], _ protected: [Bool], _ start: Int) -> (String, Int)? {
        var pos = start
        var digits: [Character] = []
        while pos < tokens.count
            && (pos == start || canContinue(tokens, protected, pos - 1, pos))
            && !protected[pos] {
            if let ch = digitOrOh[tokens[pos].lower] {
                digits.append(ch)
                pos += 1
            } else {
                break
            }
        }
        guard digits.count >= 3 else { return nil }
        if digits.count == 10 {
            let a = String(digits[0..<3])
            let b = String(digits[3..<6])
            let c = String(digits[6..<10])
            return ("\(a)-\(b)-\(c)", pos)
        }
        return (String(digits), pos)
    }

    private static func isPluralCountedNoun(_ w: String) -> Bool {
        if unitWords.contains(w) || irregularPlurals.contains(w) { return true }
        guard w.count >= 3, w.hasSuffix("s"), w.unicodeScalars.allSatisfy({ $0.value >= 97 && $0.value <= 122 }) else {
            return false
        }
        return !nonCountedSWords.contains(w)
    }

    private static func isGuardedBeforeOne(_ tokens: [Token], _ idx: Int) -> Bool {
        guard idx > 0, tokens[idx - 1].tail.isEmpty else { return false }
        return guardedBeforeOne.contains(tokens[idx - 1].lower)
    }

    private static func pushSpan(_ out: inout String, _ tokens: [Token], _ start: Int, _ end: Int, _ body: String) {
        out += tokens[start].wsBefore
        out += tokens[start].lead
        out += body
        out += tokens[end - 1].tail
    }

    private static func pushRaw(_ out: inout String, _ tok: Token) {
        out += tok.wsBefore
        out += tok.raw
    }

    private static func formatInt(_ n: UInt64) -> String {
        guard n >= 10_000 else { return String(n) }
        let s = Array(String(n))
        var out = ""
        out.reserveCapacity(s.count + s.count / 3)
        for (idx, ch) in s.enumerated() {
            if idx > 0 && (s.count - idx) % 3 == 0 { out.append(",") }
            out.append(ch)
        }
        return out
    }

    private static func ordinalSuffix(_ n: UInt64) -> String {
        switch n % 100 {
        case 11, 12, 13: return "th"
        default:
            switch n % 10 {
            case 1: return "st"
            case 2: return "nd"
            case 3: return "rd"
            default: return "th"
            }
        }
    }

    private static func pad2(_ value: UInt64) -> String {
        value < 10 ? "0\(value)" : "\(value)"
    }
}
