/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

import java.text.NumberFormat
import java.util.Locale

@Suppress("MagicNumber") // Canonical English lexical numeric lookup tables.
private object SpokenNumberTables {
    val UNITS = mapOf(
        "zero" to 0, "oh" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
    val DIGITS = mapOf(
        "zero" to '0', "oh" to '0', "one" to '1', "two" to '2', "three" to '3', "four" to '4',
        "five" to '5', "six" to '6', "seven" to '7', "eight" to '8', "nine" to '9',
    )
    val TENS = mapOf(
        "twenty" to 20,
        "thirty" to 30,
        "forty" to 40,
        "fifty" to 50,
        "sixty" to 60,
        "seventy" to 70,
        "eighty" to 80,
        "ninety" to 90,
    )
    val SCALES = mapOf(
        "hundred" to 100L,
        "thousand" to 1_000L,
        "million" to 1_000_000L,
        "billion" to 1_000_000_000L,
    )
    val ORDINALS = mapOf(
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5,
        "sixth" to 6, "seventh" to 7, "eighth" to 8, "ninth" to 9, "tenth" to 10,
        "eleventh" to 11, "twelfth" to 12, "thirteenth" to 13, "fourteenth" to 14, "fifteenth" to 15,
        "sixteenth" to 16, "seventeenth" to 17, "eighteenth" to 18, "nineteenth" to 19,
        "twentieth" to 20, "thirtieth" to 30,
    )
    val MONTHS = setOf(
        "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december",
        "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
    )
    val QUANTIFIED_UNITS = setOf(
        "percent", "dollar", "dollars", "cent", "cents", "buck", "bucks", "euro", "euros", "pound", "pounds",
        "second", "seconds", "sec", "secs", "minute", "minutes", "min", "mins", "hour", "hours", "hr", "hrs",
        "day", "days", "week", "weeks", "month", "months", "year", "years",
        "mile", "miles", "km", "kilometer", "kilometers", "kilometre", "kilometres",
        "meter", "meters", "metre", "metres", "cm", "mm", "foot", "feet", "ft", "inch", "inches",
        "kg", "kilogram", "kilograms", "gram", "grams", "mg", "lb", "lbs", "ounce", "ounces", "oz",
        "liter", "liters", "litre", "litres", "ml", "degree", "degrees", "px", "ms", "kb", "mb", "gb", "tb",
        "hz", "khz", "mhz", "ghz", "items", "people", "times", "pages", "steps", "cups", "stars", "points",
        "options", "dogs",
    )
    val NON_PLURAL_UNITS = setOf(
        "is", "was", "has", "does", "goes", "his", "its", "this", "us", "as", "yes", "plus", "minus", "equals",
        "always", "perhaps", "sometimes", "across", "less", "unless", "thus", "towards", "besides", "news",
        "guys", "series", "species", "process", "progress", "success", "business", "address", "access",
        "class", "glass", "pass", "mass", "loss", "boss", "toss", "cross", "miss", "kiss", "mess",
    )
    val ARITH_OPS = setOf("minus", "plus", "equals", "divided", "multiplied")
    val AMPM_TOKENS = setOf("am", "pm", "a.m", "a.m.", "p.m", "p.m.")
    val TIME_SUFFIX = AMPM_TOKENS + setOf("o'clock", "oclock")
    val CENTS_WORDS = setOf("cent", "cents")
    val DOLLARS_WORDS = setOf("dollar", "dollars")
    val RANGE_PREPS = setOf("to", "in")
    val FOOT_WORDS = setOf("foot", "feet", "ft")
}

private data class SpokenTok(val raw: String, val isWord: Boolean, val start: Int)
private data class ParsedCardinal(
    val value: Long,
    val consumed: Int,
    val hasScaleOrCompound: Boolean,
    val hadOh: Boolean,
)

@Suppress("MagicNumber") // Decimal place-value arithmetic constants (10, 20, 100, 999).
private class CardinalAcc {
    var total = 0L
    var current = 0L
    var seen = false
    var hasScaleOrCompound = false
    var hadOh = false

    fun accept(word: String, peek: String, allowLoneA: Boolean): Boolean = when {
        word == "and" -> acceptAnd(peek)
        word == "a" && allowLoneA -> acceptA(peek)
        word in SpokenNumberTables.UNITS -> acceptUnit(word)
        word in SpokenNumberTables.TENS -> acceptTen(word)
        word in SpokenNumberTables.SCALES -> acceptScale(word)
        else -> false
    }

    private fun acceptAnd(peek: String): Boolean {
        val peekIsNum = peek in SpokenNumberTables.UNITS ||
            peek in SpokenNumberTables.TENS ||
            peek in SpokenNumberTables.SCALES
        return seen && (current != 0L || total != 0L) && peekIsNum
    }

    private fun acceptA(peek: String): Boolean {
        if (seen || peek !in SpokenNumberTables.SCALES) return false
        current = 1L
        seen = true
        hasScaleOrCompound = true
        return true
    }

    private fun acceptUnit(word: String): Boolean {
        if (word == "oh") hadOh = true
        val value = SpokenNumberTables.UNITS.getValue(word)
        val afterPartialTen = current % 100L != 0L && (current < 20L || current % 10L != 0L)
        val invalid = afterPartialTen || (current == 0L && total == 0L && value < 10)
        if (seen && invalid) return false
        if (seen && current in 20L..999L) hasScaleOrCompound = true
        current += value
        seen = true
        return true
    }

    private fun acceptTen(word: String): Boolean {
        if (seen && current % 100L != 0L) return false
        if (seen) hasScaleOrCompound = true
        current += SpokenNumberTables.TENS.getValue(word)
        seen = true
        return true
    }

    private fun acceptScale(word: String): Boolean {
        if (!seen) return false
        val scale = SpokenNumberTables.SCALES.getValue(word)
        hasScaleOrCompound = true
        val base = if (current == 0L) 1L else current
        if (scale == 100L) {
            current = base * scale
        } else {
            total += base * scale
            current = 0L
        }
        return true
    }

    fun toParsed(consumed: Int): ParsedCardinal? =
        if (seen) ParsedCardinal(total + current, consumed, hasScaleOrCompound, hadOh) else null
}

/** Deterministic English spoken-number inverse text normalization (zero Unicode class flags for Android ART). */
@Suppress("MagicNumber", "ReturnCount", "TooManyFunctions")
object SpokenNumbers {
    private val TOKEN_RE = Regex("[\\p{L}\\p{N}]+(?:['\u2019.-][\\p{L}\\p{N}]+)*|[^\\p{L}\\p{N}\\s]+|\\s+")
    private const val W = "[\\p{L}\\p{M}\\p{N}_']"
    private const val MIN_COMMA_VALUE = 10_000L
    private const val MIN_DIGIT_RUN = 4
    private const val PHONE_DIGITS = 10
    private const val MAX_HOUR = 12
    private const val MAX_MINUTE = 59
    private const val SENTINEL_PREFIX = "\uE000"
    private const val SENTINEL_SUFFIX = "\uE001"
    private val CANDIDATE_STARTS: Set<String> = SpokenNumberTables.UNITS.keys +
        SpokenNumberTables.TENS.keys +
        SpokenNumberTables.ORDINALS.keys +
        SpokenNumberTables.SCALES.keys +
        SpokenNumberTables.MONTHS +
        setOf("a", "minus", "negative", "double")

    fun apply(input: String, protectedTerms: List<String> = emptyList()): String {
        if (input.isEmpty()) return input
        val (masked, restoredTerms) = maskProtected(input, protectedTerms)
        val rawTokens = TOKEN_RE.findAll(masked).map { m ->
            SpokenTok(m.value, m.value.any { it.isLetterOrDigit() }, m.range.first)
        }.toList()
        val words = rawTokens.indices.filter { rawTokens[it].isWord && !rawTokens[it].raw.startsWith(SENTINEL_PREFIX) }
        val out = StringBuilder(masked.length)
        var rawCursor = 0
        var wi = 0
        while (wi < words.size) {
            val match = convertIfEligible(rawTokens, words, wi)
            if (match == null) {
                wi++
            } else {
                val startTok = rawTokens[words[wi]]
                val lastTok = rawTokens[words[wi + match.second - 1]]
                out.append(masked, rawCursor, startTok.start).append(match.first)
                rawCursor = lastTok.start + lastTok.raw.length
                wi += match.second
            }
        }
        out.append(masked, rawCursor, masked.length)
        return unmaskProtected(out.toString(), restoredTerms)
    }

    private fun convertIfEligible(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Pair<String, Int>? {
        val tokIdx = words[wi]
        val tok = rawTokens[tokIdx]
        if (tok.raw.any { it.isDigit() } || isArithmeticClause(rawTokens, words, wi)) return null
        val lower = normalizeWord(tok.raw)
        if (lower !in CANDIDATE_STARTS) return null
        val sentenceStart = isSentenceStart(rawTokens, tokIdx)
        val isCap = tok.raw.first().isUpperCase()
        val nextIsCap = isNextWordCap(rawTokens, words, wi, tokIdx)
        val protectedCap = isCap &&
            !isTimeToken(rawTokens, words, wi) &&
            (!sentenceStart || (lower !in SpokenNumberTables.MONTHS && nextIsCap))
        return if (protectedCap) null else tryConvertAt(rawTokens, words, wi, lower, sentenceStart)
    }

    private fun isNextWordCap(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int, tokIdx: Int): Boolean {
        if (wi + 1 >= words.size || !sameClause(rawTokens, tokIdx, words[wi + 1])) return false
        return rawTokens[words[wi + 1]].raw.first().isUpperCase() && !isAmPm(rawTokens, words, wi + 1)
    }

    private fun tryConvertAt(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        lower: String,
        sentenceStart: Boolean,
    ): Pair<String, Int>? = if (lower !in CANDIDATE_STARTS) {
        null
    } else {
        tryMonthOrdinal(rawTokens, words, wi, lower)
            ?: tryOrdinalOfMonth(rawTokens, words, wi, lower)
            ?: tryNegative(rawTokens, words, wi, lower)
            ?: tryMoney(rawTokens, words, wi, sentenceStart)
            ?: tryTime(rawTokens, words, wi)
            ?: tryVersionOrDecimal(rawTokens, words, wi)
            ?: tryYear(rawTokens, words, wi, lower)
            ?: tryDigitRun(rawTokens, words, wi)
            ?: tryPercent(rawTokens, words, wi, sentenceStart)
            ?: tryCardinal(rawTokens, words, wi, sentenceStart)
    }

    private fun tryMonthOrdinal(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        lower: String,
    ): Pair<String, Int>? {
        if (lower !in SpokenNumberTables.MONTHS || !hasSameClauseNext(rawTokens, words, wi)) return null
        val ord = parseOrdinal(rawTokens, words, wi + 1) ?: return null
        if (ord.first !in 1..31) return null
        val dateHead = "${rawTokens[words[wi]].raw} ${formatOrdinal(ord.first)}"
        val afterOrd = wi + 1 + ord.second
        val year = if (afterOrd < words.size && sameClause(rawTokens, words[afterOrd - 1], words[afterOrd])) {
            tryYear(rawTokens, words, afterOrd, normalizeWord(rawTokens[words[afterOrd]].raw))
        } else {
            null
        }
        return if (year != null) {
            "$dateHead ${year.first}" to (1 + ord.second + year.second)
        } else {
            dateHead to (1 + ord.second)
        }
    }

    private fun tryOrdinalOfMonth(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        lower: String,
    ): Pair<String, Int>? {
        if (lower !in SpokenNumberTables.ORDINALS && lower !in SpokenNumberTables.TENS) return null
        val ord = parseOrdinal(rawTokens, words, wi) ?: return null
        val afterOrd = wi + ord.second
        if (ord.first !in 1..31 || afterOrd + 1 >= words.size) return null
        if (!sameClause(rawTokens, words[wi], words[afterOrd + 1])) return null
        val ofWord = normalizeWord(rawTokens[words[afterOrd]].raw)
        val monthWord = normalizeWord(rawTokens[words[afterOrd + 1]].raw)
        return if (ofWord == "of" && monthWord in SpokenNumberTables.MONTHS) {
            formatOrdinal(ord.first) to ord.second
        } else {
            null
        }
    }

    private fun tryNegative(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int, lower: String): Pair<String, Int>? {
        if (lower != "minus" && lower != "negative") return null
        if (wi > 0 && sameClause(rawTokens, words[wi - 1], words[wi]) && isPriorNumber(rawTokens, words, wi - 1)) {
            return null
        }
        if (!hasSameClauseNext(rawTokens, words, wi)) return null
        val rest = tryMoney(rawTokens, words, wi + 1, sentenceStart = true)
            ?: tryVersionOrDecimal(rawTokens, words, wi + 1)
            ?: parseCardinal(rawTokens, words, wi + 1, allowLoneA = false)?.let { formatInt(it.value) to it.consumed }
        return rest?.let { "-${it.first}" to (1 + it.second) }
    }

    private fun tryMoney(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        sentenceStart: Boolean,
    ): Pair<String, Int>? {
        val parsed = parseCardinal(rawTokens, words, wi, allowLoneA = false) ?: return null
        if (!canUseNumber(rawTokens, words, wi, parsed, sentenceStart)) return null
        val afterNum = wi + parsed.consumed
        if (afterNum >= words.size || !sameClause(rawTokens, words[afterNum - 1], words[afterNum])) return null
        val unit = normalizeWord(rawTokens[words[afterNum]].raw)
        return when (unit) {
            in SpokenNumberTables.CENTS_WORDS -> formatCentsOnly(parsed)
            in SpokenNumberTables.DOLLARS_WORDS -> formatDollars(rawTokens, words, wi, afterNum, parsed)
            else -> null
        }
    }

    private fun formatCentsOnly(parsed: ParsedCardinal): Pair<String, Int> {
        val text = if (parsed.value in 0..99) {
            "${parsed.value}¢"
        } else {
            "$${formatMoney(parsed.value / 100L, parsed.value % 100L)}"
        }
        return text to (parsed.consumed + 1)
    }

    private fun formatDollars(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        afterNum: Int,
        parsed: ParsedCardinal,
    ): Pair<String, Int> {
        val trailing = parseTrailingCents(rawTokens, words, afterNum)
        return if (trailing != null) {
            "$${formatMoney(parsed.value, trailing.first)}" to (trailing.second - wi)
        } else {
            "$${formatInt(parsed.value)}" to (parsed.consumed + 1)
        }
    }

    private fun parseTrailingCents(rawTokens: List<SpokenTok>, words: List<Int>, afterNum: Int): Pair<Long, Int>? {
        val afterUnit = afterNum + 1
        if (afterUnit >= words.size || !sameClause(rawTokens, words[afterNum], words[afterUnit])) return null
        val hasAnd = normalizeWord(rawTokens[words[afterUnit]].raw) == "and"
        val centsIdx = if (hasAnd) afterUnit + 1 else afterUnit
        if (centsIdx >= words.size || !sameClause(rawTokens, words[afterNum], words[centsIdx])) return null
        val cents = parseCardinal(rawTokens, words, centsIdx, allowLoneA = false) ?: return null
        if (cents.value !in 0..99) return null
        val afterCents = centsIdx + cents.consumed
        val hasCentsWord = afterCents < words.size &&
            sameClause(rawTokens, words[centsIdx], words[afterCents]) &&
            normalizeWord(rawTokens[words[afterCents]].raw) in SpokenNumberTables.CENTS_WORDS
        return when {
            hasCentsWord -> cents.value to (afterCents + 1)
            !hasAnd -> cents.value to afterCents
            else -> null
        }
    }

    private fun tryTime(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Pair<String, Int>? {
        val first = parseSimpleInt(rawTokens, words, wi) ?: return null
        val next = wi + first.second
        if (first.first !in 1..MAX_HOUR || next >= words.size) return null
        if (!sameClause(rawTokens, words[next - 1], words[next])) return null
        if (isAmPmOrOclock(rawTokens, words, next)) {
            val suffix = formatTimeSuffix(rawTokens, words, next)
            return "${first.first}${suffix.first}" to (first.second + suffix.second)
        }
        return tryOhMinuteTime(rawTokens, words, first, next) ?: tryFullMinuteTime(rawTokens, words, first, next)
    }

    private fun tryOhMinuteTime(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        hour: Pair<Int, Int>,
        next: Int,
    ): Pair<String, Int>? {
        if (normalizeWord(rawTokens[words[next]].raw) != "oh" || !hasSameClauseNext(rawTokens, words, next)) {
            return null
        }
        val ones = SpokenNumberTables.UNITS[normalizeWord(rawTokens[words[next + 1]].raw)] ?: return null
        val ampmIdx = next + 2
        if (ones !in 0..9 || !isSameClauseAmPm(rawTokens, words, next + 1, ampmIdx)) return null
        val suffix = formatTimeSuffix(rawTokens, words, ampmIdx)
        return "${hour.first}:0$ones${suffix.first}" to (hour.second + 2 + suffix.second)
    }

    private fun tryFullMinuteTime(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        hour: Pair<Int, Int>,
        next: Int,
    ): Pair<String, Int>? {
        val mins = parseSimpleInt(rawTokens, words, next) ?: return null
        val ampmIdx = next + mins.second
        if (mins.first !in 10..MAX_MINUTE || !isSameClauseAmPm(rawTokens, words, next, ampmIdx)) return null
        val suffix = formatTimeSuffix(rawTokens, words, ampmIdx)
        val mm = mins.first.toString().padStart(2, '0')
        return "${hour.first}:$mm${suffix.first}" to (hour.second + mins.second + suffix.second)
    }

    private fun isSameClauseAmPm(rawTokens: List<SpokenTok>, words: List<Int>, prev: Int, ampmIdx: Int): Boolean =
        ampmIdx < words.size && sameClause(rawTokens, words[prev], words[ampmIdx]) && isAmPm(rawTokens, words, ampmIdx)

    private fun tryVersionOrDecimal(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Pair<String, Int>? {
        val first = parseCardinal(rawTokens, words, wi, allowLoneA = false) ?: return null
        if (first.hadOh) return null
        var idx = wi + first.consumed
        val sb = StringBuilder(first.value.toString())
        var segments = 0
        while (isDecimalPointAt(rawTokens, words, idx)) {
            val part = readDecimalSegment(rawTokens, words, idx) ?: break
            sb.append('.').append(part.first)
            segments++
            idx = part.second
        }
        return if (segments > 0) sb.toString() to (idx - wi) else null
    }

    private fun isDecimalPointAt(rawTokens: List<SpokenTok>, words: List<Int>, idx: Int): Boolean =
        idx + 1 < words.size &&
            sameClause(rawTokens, words[idx - 1], words[idx]) &&
            normalizeWord(rawTokens[words[idx]].raw) == "point" &&
            sameClause(rawTokens, words[idx], words[idx + 1])

    private fun readDecimalSegment(rawTokens: List<SpokenTok>, words: List<Int>, pointIdx: Int): Pair<String, Int>? {
        val part = StringBuilder()
        var pi = pointIdx + 1
        while (pi < words.size && sameClause(rawTokens, words[pointIdx], words[pi])) {
            val digit = SpokenNumberTables.DIGITS[normalizeWord(rawTokens[words[pi]].raw)] ?: break
            part.append(digit)
            pi++
        }
        if (part.isNotEmpty()) return part.toString() to pi
        val sub = parseCardinal(rawTokens, words, pointIdx + 1, allowLoneA = false) ?: return null
        return sub.value.toString() to (pointIdx + 1 + sub.consumed)
    }

    private fun tryYear(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int, lower: String): Pair<String, Int>? {
        val hi = yearCentury(rawTokens, words, wi, lower) ?: return null
        val next = wi + hi.second
        if (hi.first !in 11..20 || next >= words.size || !sameClause(rawTokens, words[next - 1], words[next])) {
            return null
        }
        return parseYearTail(rawTokens, words, hi, next)
    }

    private fun yearCentury(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int, lower: String): Pair<Int, Int>? =
        when {
            lower in SpokenNumberTables.TENS -> parseSimpleInt(rawTokens, words, wi)
            SpokenNumberTables.UNITS[lower] in 11..19 -> SpokenNumberTables.UNITS[lower]?.let { it to 1 }
            else -> null
        }

    private fun parseYearTail(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        hi: Pair<Int, Int>,
        next: Int,
    ): Pair<String, Int>? {
        val nextLower = normalizeWord(rawTokens[words[next]].raw)
        if (nextLower == "hundred") return "${hi.first * 100}" to (hi.second + 1)
        if (nextLower == "oh" && hasSameClauseNext(rawTokens, words, next)) {
            val d = SpokenNumberTables.UNITS[normalizeWord(rawTokens[words[next + 1]].raw)]
            if (d != null && d in 1..9) return "${hi.first}0$d" to (hi.second + 2)
        }
        val lo = parseSimpleInt(rawTokens, words, next)
        return if (lo != null && lo.first in 10..99) "${hi.first}${lo.first}" to (hi.second + lo.second) else null
    }

    private fun tryDigitRun(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var idx = wi
        var count = 0
        var active = true
        while (active && idx < words.size) {
            active = idx == wi || sameClause(rawTokens, words[idx - 1], words[idx])
            if (!active) break
            val step = readDigitStep(rawTokens, words, idx)
            if (step == null) {
                active = false
            } else {
                sb.append(step.first)
                count += step.first.length
                idx += step.second
            }
        }
        if (count < MIN_DIGIT_RUN) return null
        val digits = sb.toString()
        val formatted = if (digits.length == PHONE_DIGITS) {
            "${digits.substring(0, 3)}-${digits.substring(3, 6)}-${digits.substring(6, PHONE_DIGITS)}"
        } else {
            digits
        }
        return formatted to (idx - wi)
    }

    private fun readDigitStep(rawTokens: List<SpokenTok>, words: List<Int>, idx: Int): Pair<String, Int>? {
        val word = normalizeWord(rawTokens[words[idx]].raw)
        if (word == "double" && hasSameClauseNext(rawTokens, words, idx)) {
            val d = SpokenNumberTables.DIGITS[normalizeWord(rawTokens[words[idx + 1]].raw)]
            return d?.let { "$it$it" to 2 }
        }
        return SpokenNumberTables.DIGITS[word]?.let { it.toString() to 1 }
    }

    private fun tryPercent(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        sentenceStart: Boolean,
    ): Pair<String, Int>? {
        val dec = tryVersionOrDecimal(rawTokens, words, wi)
        if (dec != null && nextWordIs(rawTokens, words, wi + dec.second, "percent")) {
            return "${dec.first}%" to (dec.second + 1)
        }
        val parsed = parseCardinal(rawTokens, words, wi, allowLoneA = false) ?: return null
        if (!canUseNumber(rawTokens, words, wi, parsed, sentenceStart)) return null
        return if (nextWordIs(rawTokens, words, wi + parsed.consumed, "percent")) {
            "${formatInt(parsed.value)}%" to (parsed.consumed + 1)
        } else {
            null
        }
    }

    private fun tryCardinal(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        sentenceStart: Boolean,
    ): Pair<String, Int>? {
        val parsed = parseCardinal(rawTokens, words, wi, allowLoneA = true) ?: return null
        if (parsed.hadOh || !canUseNumber(rawTokens, words, wi, parsed, sentenceStart)) return null
        val shouldEmit = parsed.value >= 10 || parsed.hasScaleOrCompound ||
            isContextualSingleCardinal(rawTokens, words, wi, parsed)
        return if (shouldEmit) formatInt(parsed.value) to parsed.consumed else null
    }

    private fun isContextualSingleCardinal(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        parsed: ParsedCardinal,
    ): Boolean {
        val after = wi + parsed.consumed
        val nextWord = if (after < words.size && sameClause(rawTokens, words[after - 1], words[after])) {
            normalizeWord(rawTokens[words[after]].raw)
        } else {
            ""
        }
        val hasUnit = nextWord in SpokenNumberTables.QUANTIFIED_UNITS || (parsed.value >= 2L && isPluralNoun(nextWord))
        val isZero = parsed.value == 0L && normalizeWord(rawTokens[words[wi]].raw) == "zero"
        return hasUnit || isZero || isRangeNeighbor(rawTokens, words, wi, after, nextWord)
    }

    private fun isRangeNeighbor(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        after: Int,
        nextWord: String,
    ): Boolean {
        val startsRange = nextWord in SpokenNumberTables.RANGE_PREPS &&
            hasSameClauseNext(rawTokens, words, after) &&
            parseCardinal(rawTokens, words, after + 1, allowLoneA = false) != null
        val afterPrepOrFoot = wi >= 2 &&
            sameClause(rawTokens, words[wi - 2], words[wi]) &&
            isPriorNumber(rawTokens, words, wi - 2) &&
            normalizeWord(rawTokens[words[wi - 1]].raw) in (
                SpokenNumberTables.RANGE_PREPS + SpokenNumberTables.FOOT_WORDS
                )
        return startsRange || afterPrepOrFoot
    }

    private fun isPluralNoun(word: String): Boolean =
        word.length >= 4 && word.endsWith('s') && !word.endsWith("ss") && word !in SpokenNumberTables.NON_PLURAL_UNITS

    private fun isPriorNumber(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Boolean {
        val w = normalizeWord(rawTokens[words[wi]].raw)
        return rawTokens[words[wi]].raw.any { it.isDigit() } ||
            w in SpokenNumberTables.UNITS ||
            w in SpokenNumberTables.TENS
    }

    private fun isArithmeticClause(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Boolean {
        val w = normalizeWord(rawTokens[words[wi]].raw)
        if (w !in SpokenNumberTables.UNITS && w !in SpokenNumberTables.TENS && w != "is") return false
        var start = wi
        while (start > 0 && sameClause(rawTokens, words[start - 1], words[start])) start--
        var end = wi
        while (end + 1 < words.size && sameClause(rawTokens, words[end], words[end + 1])) end++
        val hasOp = (start..end).any { normalizeWord(rawTokens[words[it]].raw) in SpokenNumberTables.ARITH_OPS }
        val firstWord = normalizeWord(rawTokens[words[start]].raw)
        return hasOp && firstWord != "minus" && firstWord != "negative"
    }

    private fun canUseNumber(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        wi: Int,
        parsed: ParsedCardinal,
        sentenceStart: Boolean,
    ): Boolean {
        val firstTok = rawTokens[words[wi]].raw
        if (firstTok.equals("a", ignoreCase = true) && !parsed.hasScaleOrCompound) return false
        return sentenceStart || !firstTok.first().isUpperCase()
    }

    private fun parseCardinal(
        rawTokens: List<SpokenTok>,
        words: List<Int>,
        startWi: Int,
        allowLoneA: Boolean,
    ): ParsedCardinal? {
        val acc = CardinalAcc()
        var idx = startWi
        while (idx < words.size && (idx == startWi || sameClause(rawTokens, words[idx - 1], words[idx]))) {
            val word = normalizeWord(rawTokens[words[idx]].raw)
            val peek = if (idx + 1 < words.size) normalizeWord(rawTokens[words[idx + 1]].raw) else ""
            if (!acc.accept(word, peek, allowLoneA)) break
            idx++
        }
        return acc.toParsed(idx - startWi)
    }

    private fun parseSimpleInt(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Pair<Int, Int>? {
        val w = normalizeWord(rawTokens[words[wi]].raw)
        if (w == "oh") return null
        SpokenNumberTables.TENS[w]?.let { t ->
            val u = if (hasSameClauseNext(rawTokens, words, wi)) {
                SpokenNumberTables.UNITS[normalizeWord(rawTokens[words[wi + 1]].raw)]
            } else {
                null
            }
            return if (u != null && u in 1..9) (t + u) to 2 else t to 1
        }
        return SpokenNumberTables.UNITS[w]?.let { it to 1 }
    }

    private fun parseOrdinal(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Pair<Int, Int>? {
        val w = normalizeWord(rawTokens[words[wi]].raw)
        SpokenNumberTables.ORDINALS[w]?.let { return it to 1 }
        val t = SpokenNumberTables.TENS[w] ?: return null
        if (!hasSameClauseNext(rawTokens, words, wi)) return null
        val u = SpokenNumberTables.ORDINALS[normalizeWord(rawTokens[words[wi + 1]].raw)]
        return if (u != null && u in 1..9) (t + u) to 2 else null
    }

    private fun formatOrdinal(n: Int): String {
        val suffix = when {
            n % 100 in 11..13 -> "th"
            n % 10 == 1 -> "st"
            n % 10 == 2 -> "nd"
            n % 10 == 3 -> "rd"
            else -> "th"
        }
        return "$n$suffix"
    }

    private fun formatInt(n: Long): String = if (n >= MIN_COMMA_VALUE || n <= -MIN_COMMA_VALUE) {
        NumberFormat.getIntegerInstance(Locale.US).format(n)
    } else {
        n.toString()
    }

    private fun formatMoney(dollars: Long, cents: Long): String =
        "${formatInt(dollars)}.${cents.toString().padStart(2, '0')}"

    private fun normalizeWord(raw: String): String = raw.replace('\u2019', '\'').lowercase(Locale.ROOT)

    private fun isAmPm(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Boolean {
        val w = normalizeWord(rawTokens[words[wi]].raw)
        if (w in SpokenNumberTables.AMPM_TOKENS) return true
        val split = (w == "a" || w == "p") && hasSameClauseNext(rawTokens, words, wi)
        return split && normalizeWord(rawTokens[words[wi + 1]].raw).removeSuffix(".") == "m"
    }

    private fun isAmPmOrOclock(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Boolean {
        val w = normalizeWord(rawTokens[words[wi]].raw)
        return w == "o'clock" || w == "oclock" || isAmPm(rawTokens, words, wi)
    }

    private fun isTimeToken(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Boolean =
        normalizeWord(rawTokens[words[wi]].raw) in SpokenNumberTables.TIME_SUFFIX

    private fun formatTimeSuffix(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Pair<String, Int> {
        val w = normalizeWord(rawTokens[words[wi]].raw)
        return when {
            w == "o'clock" || w == "oclock" -> " o'clock" to 1
            w == "a" || w == "p" -> " ${w.uppercase(Locale.ROOT)}M" to 2
            w.startsWith("a") -> " AM" to 1
            else -> " PM" to 1
        }
    }

    private fun hasSameClauseNext(rawTokens: List<SpokenTok>, words: List<Int>, wi: Int): Boolean =
        wi + 1 < words.size && sameClause(rawTokens, words[wi], words[wi + 1])

    private fun nextWordIs(rawTokens: List<SpokenTok>, words: List<Int>, idx: Int, expected: String): Boolean =
        idx < words.size &&
            sameClause(rawTokens, words[idx - 1], words[idx]) &&
            normalizeWord(rawTokens[words[idx]].raw) == expected

    private fun sameClause(rawTokens: List<SpokenTok>, aIdx: Int, bIdx: Int): Boolean =
        ((aIdx + 1) until bIdx).none { i ->
            val raw = rawTokens[i].raw
            raw != "-" && raw.isNotBlank() && raw.any { it in ",.;:!?()\n\"" }
        }

    private fun isSentenceStart(rawTokens: List<SpokenTok>, tokIdx: Int): Boolean {
        for (i in (tokIdx - 1) downTo 0) {
            val r = rawTokens[i].raw
            if (r.isBlank()) {
                if (r.contains('\n')) return true
            } else {
                return r.last() in ".!?\n"
            }
        }
        return true
    }

    private fun maskProtected(input: String, terms: List<String>): Pair<String, List<String>> {
        val cleaned = terms.map { it.trim() }.filter { it.isNotEmpty() }.sortedByDescending { it.length }
        if (cleaned.isEmpty()) return input to emptyList()
        var text = input
        val saved = ArrayList<String>()
        for (term in cleaned) {
            val re = Regex("(?<!$W)${Regex.escape(term)}(?!$W)", RegexOption.IGNORE_CASE)
            text = re.replace(text) { m ->
                val idx = saved.size
                saved.add(m.value)
                "$SENTINEL_PREFIX$idx$SENTINEL_SUFFIX"
            }
        }
        return text to saved
    }

    private fun unmaskProtected(input: String, saved: List<String>): String =
        saved.indices.fold(input) { acc, i -> acc.replace("$SENTINEL_PREFIX$i$SENTINEL_SUFFIX", saved[i]) }
}
