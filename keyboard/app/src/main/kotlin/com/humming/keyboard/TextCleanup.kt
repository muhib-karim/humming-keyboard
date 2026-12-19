package com.humming.keyboard

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Rule-based dictation cleanup run after core cleanup (TextCleanupTest). */
object TextCleanup {
    private const val W = "[\\p{L}\\p{M}\\p{N}_']"
    private const val UNIT =
        "(?:[ap]\\.?\\s?m\\.?|o'?clock|%|percent|dollars?|bucks|minutes?|mins?|hours?|days?|weeks?|k|kg|km|miles?)"
    private val NON_SPEECH = Regex(
        "\\[[^\\]]*]|\\((?:[^)]*(?:music|applause|silence|blank|inaudible|laugh)[^)]*)\\)|\\*[^*]+\\*",
        RegexOption.IGNORE_CASE,
    )
    private val FILLER = Regex("(?<!$W)(?:um+|uh+|erm+|(?-i:[Ee]r)|hmm+)(?!$W)[,.]?\\s*", RegexOption.IGNORE_CASE)
    private val YOU_KNOW = Regex(",?\\s*\\byou know\\b,\\s*", RegexOption.IGNORE_CASE)
    private val LEADING = Regex("^(?:(?:so|well|okay|ok|like|right)\\s*,\\s*)+", RegexOption.IGNORE_CASE)
    private val MARKER = Regex(
        ",\\s*(no wait|wait,? no|sorry,? i mean|i mean|sorry|no|scratch that|make that|or rather)\\s*,?\\s+",
        RegexOption.IGNORE_CASE,
    )
    private val NO_FUSED = Regex(
        "(?<![\\d.])(\\d{1,2})\\.0\\.(\\d{1,2}(?::\\d\\d)?\\s*(?:[ap]\\.?\\s?m\\.?|o'?clock))(?!\\w)",
        RegexOption.IGNORE_CASE,
    )
    private val NO_MISHEARD = Regex(
        "(?<![\\w.])(\\d+(?:[.:]\\d+)?)\\s*[,.]?\\s*(?:no|oh|know|nope)\\s*[,.]?\\s+" +
            "(\\d+(?:[.:]\\d+)?\\s*$UNIT)(?!\\w)",
        RegexOption.IGNORE_CASE,
    )
    private val SPOKEN = listOf(
        "\\s*\\bquestion mark\\b" to "?",
        "\\s*\\bexclamation (?:mark|point)\\b" to "!",
        "\\s*\\bfull stop\\b" to ".",
        "\\s*\\bnew paragraph\\b\\s*" to "\n\n",
        "\\s*\\bnew line\\b\\s*" to "\n",
        "\\s*\\bcomma\\b" to ",",
        "\\s*\\bsemicolon\\b" to ";",
        "\\s*\\bcolon\\b" to ":",
        "[ \\t]*\\b(?:open|begin) quotes?\\b[,.]?\\s*" to " \"",
        "[ \\t]*,?[ \\t]*\\b(?:(?:close|end) quotes?|unquote)\\b" to "\"",
        "[ \\t]*,?[ \\t]*\\bopen (?:bracket|paren|parenthesis)\\b[,.]?\\s*" to " (",
        "[ \\t]*,?[ \\t]*\\bclose (?:bracket|paren|parenthesis)\\b" to ")",
        "\\s*\\b(?:ellipsis|dot dot dot)\\b" to "...",
    ).map { (p, r) -> Regex(p, RegexOption.IGNORE_CASE) to r }
    private val DELETE_WORD = Regex(
        "(?<![\\p{L}\\p{M}\\p{N}'\u2019])[\\p{L}\\p{M}\\p{N}'\u2019]+[,.!?]?\\s+" +
            "(?:delete|scratch) (?:the )?last word\\b[,.!?]?",
        RegexOption.IGNORE_CASE,
    )
    private val DELETE_WORD_START =
        Regex("^\\s*(?:(?:delete|scratch) (?:the )?last word\\b[,.!?]?\\s*)+", RegexOption.IGNORE_CASE)
    private val STRICT_FILLER = Regex("(?<!$W)(?:ah+|eh+|mm+|mhm|hm+)(?!$W)[,.]?\\s*", RegexOption.IGNORE_CASE)
    private val STRICT_HEDGE = Regex(
        ",\\s*(?:like|basically|actually|literally|honestly|sort of|kind of|i mean|you see|anyway)\\s*,\\s*",
        RegexOption.IGNORE_CASE,
    )
    private val STRICT_LEADING = Regex(
        "(^|[.?!]\\s+)(?:(?:basically|actually|honestly|i mean|you know|anyway|anyways|so yeah)\\s*,\\s*)+",
        RegexOption.IGNORE_CASE,
    )
    private val STRICT_TRAILING =
        Regex(",\\s*(?:you know|i guess|or something)\\s*(?=[.?!]|$)", RegexOption.IGNORE_CASE)
    private val STRICT_PERIOD = Regex("\\s*\\bperiod\\s*$", RegexOption.IGNORE_CASE)
    private val DOUBLED = Regex("([,;:])\\s*([,.?!;:])")
    private val TIME_AMPM = Regex("(?<![\\p{L}\\p{N}])(\\d{1,2}(?::\\d{2})?)\\s?([AaPp])\\.?\\s?[Mm](?=[\\s,.;!?]|$)")
    private val SNIPPET_TOKEN = Regex("\\{([A-Za-z]+)\\}")
    private val WS_RE = Regex("\\s+")
    private val HORIZ_WS_RE = Regex("[ \\t]+")
    private val NON_WORD_SPACE_RE = Regex("[^\\p{L}\\p{N}\\s]")
    private val BARE_RE = Regex("[^\\p{L}\\p{N}_']")
    private val CLAUSE_END_RE = Regex("[.?!;\\n]")
    private val REPEAT_PAIR_RE = Regex("(?i)\\b(\\p{L}+ \\p{L}+) \\1\\b")
    private val NL_WS_RE = Regex("\\n[ \\t]+")
    private val SPACE_PUNCT_RE = Regex("\\s+([,.?!;:])")
    private val PUNCT_SPACE_RE = Regex("([,;:])(?=[^\\s\\d])")
    private val LONE_I_RE = Regex("(?<!$W)i(?!$W)")
    private val SENTENCE_CAP_RE = Regex("(^|[.?!]\\s+|\\n)([\"(]?)(\\p{Ll})")
    private val SENTENCE_SPLIT_RE = Regex("(?<=[.?!])\\s+")
    private val KEEP_REPEAT = "had that very really so no bye ha haha go too more knock yeah yes".split(' ').toSet()
    private val QUESTION_START = (
        "what why how when where who which is are do does did can could would will should shall may am was were " +
            "have has"
        ).split(' ').toSet()
    private val HALLUCINATIONS = setOf(
        "thank you for watching",
        "thanks for watching",
        "thank you so much for watching",
        "please subscribe",
        "like and subscribe",
        "you",
    )
    data class CleanupOptions(
        val dictionary: List<String> = emptyList(),
        val strict: Boolean = false,
        val fillers: Boolean = true,
        val replacements: List<Pair<String, String>> = emptyList(),
        val clipboard: String? = null,
    )

    fun apply(
        raw: String,
        dictionary: List<String> = emptyList(),
        strict: Boolean = false,
        fillers: Boolean = true,
        replacements: List<Pair<String, String>> = emptyList(),
    ): String = apply(raw, CleanupOptions(dictionary, strict, fillers, replacements))

    fun apply(raw: String, options: CleanupOptions): String {
        val dictionary = options.dictionary
        val strict = options.strict
        val fillers = options.fillers
        val replacements = options.replacements
        var t = NON_SPEECH.replace(
            expandSnippets(DevVocab.clean(raw, replacements), clipboard = options.clipboard),
            "",
        )
        if (isHallucination(t)) return ""
        val strictOn = strict && fillers
        if (fillers) {
            t = YOU_KNOW.replace(FILLER.replace(t, "").let { if (strictOn) STRICT_FILLER.replace(it, "") else it }, " ")
        }
        for ((re, rep) in SPOKEN) t = re.replace(t, Regex.escapeReplacement(rep))
        t = deleteLastWord(t)
        if (strictOn) {
            t = STRICT_LEADING.replace(
                STRICT_HEDGE.replace(STRICT_TRAILING.replace(STRICT_PERIOD.replace(t, "."), ""), " "),
                "$1",
            )
        }
        t = collapseSpaces(t)
        if (fillers) t = LEADING.replace(t, "")
        t = SpokenNumbers.apply(removeRepeats(selfCorrect(t)), protectedTerms = dictionary)
        t = compactTimes(applyDictionary(t, dictionary))
        if (strictOn) t = DOUBLED.replace(t, "$2")
        return ListFormat.apply(VoiceCommands.retract(finish(t)))
    }
    fun compactTimes(input: String): String =
        TIME_AMPM.replace(input) { m -> m.groupValues[1] + m.groupValues[2].lowercase() + "m" }
    fun isHallucination(text: String): Boolean {
        val n = NON_WORD_SPACE_RE.replace(text.lowercase(), "").trim().replace(WS_RE, " ")
        return n in HALLUCINATIONS || n.startsWith("subtitles by") || n.startsWith("transcribed by")
    }
    private fun bare(token: String) = BARE_RE.replace(token, "").lowercase()
    private fun collapseSpaces(s: String) = HORIZ_WS_RE.replace(s, " ").trim()
    fun selfCorrect(input: String): String {
        var text = NO_MISHEARD.replace(NO_FUSED.replace(input, "$1, no, $2"), "$1, no, $2")
        repeat(5) {
            val m = MARKER.find(text) ?: return text
            val marker = m.groupValues[1].lowercase()
            val pre = text.substring(0, m.range.first)
            val b = maxOf(pre.lastIndexOf(". "), pre.lastIndexOf("? "), pre.lastIndexOf("! "), pre.lastIndexOf('\n'))
            val head = if (b < 0) "" else pre.substring(0, b + if (pre[b] == '\n') 1 else 2)
            val post = text.substring(m.range.last + 1)
            val end = CLAUSE_END_RE.find(post)
            val y = if (end != null) post.substring(0, end.range.first) else post
            val tail = if (end != null) post.substring(end.range.first) else ""
            val bw = pre.substring(head.length).trim().split(WS_RE).filter { it.isNotEmpty() }
            val yw = y.trim().split(WS_RE).filter { it.isNotEmpty() }
            if (bw.isEmpty() || yw.isEmpty()) return text
            val y0 = bare(yw[0])
            var cut = bw.indexOfLast { bare(it) == y0 }.takeIf { it >= 0 }
            if (cut == null && yw[0].any { it.isDigit() }) {
                cut = bw.indexOfLast { it.any(Char::isDigit) }.takeIf { it >= 0 }
            }
            if (cut == null && yw[0].first().isUpperCase()) {
                cut = (bw.size - 1 downTo 1).firstOrNull { bw[it].first().isUpperCase() }
            }
            if (cut == null) {
                if (marker == "no") return text
                val n = if (yw.size == 1) 1 else minOf(yw.size, bw.size - 1)
                cut = if (bw.size > 1) maxOf(bw.size - n, 0) else 0
            }
            text = head + (bw.subList(0, cut) + yw).joinToString(" ") + tail
        }
        return text
    }
    fun removeRepeats(input: String): String {
        val out = mutableListOf<String>()
        for (tok in input.split(" ")) {
            if (out.isNotEmpty()) {
                val prev = out.last()
                val a = bare(prev)
                val same = a.isNotEmpty() && a == bare(tok) && a !in KEEP_REPEAT
                if (same && (prev.isEmpty() || prev.last() !in ",.?!;:")) {
                    val trailing = tok.substring(tok.indexOfLast { it.isLetterOrDigit() || it == '\'' } + 1)
                    out[out.size - 1] = prev.trimEnd { !(it.isLetterOrDigit() || it == '\'') } + trailing
                    continue
                }
            }
            out.add(tok)
        }
        return REPEAT_PAIR_RE.replace(out.joinToString(" "), "$1")
    }
    fun neutral(raw: String, dictionary: List<String>, replacements: List<Pair<String, String>>): String =
        applyDictionary(replacePhrases(raw.trim().replace(WS_RE, " "), replacements), dictionary)
    fun applyDictionary(input: String, terms: List<String>): String =
        terms.fold(input) { t, raw -> replaceWhole(t, raw.trim(), raw.trim()) }
    fun replacePhrases(input: String, pairs: List<Pair<String, String>>): String =
        pairs.fold(input) { t, (spoken, written) -> replaceWhole(t, spoken.trim(), expandSnippets(written.trim())) }
    private fun replaceWhole(input: String, from: String, to: String): String {
        if (from.isEmpty() || to.isEmpty()) return input
        val body = from.split(WS_RE).joinToString("\\s+") { Regex.escape(it) }
        return Regex("(?<!$W)$body(?!$W)", RegexOption.IGNORE_CASE).replace(input) { to }
    }
    fun deleteLastWord(input: String): String {
        var t = input
        repeat(5) {
            val next = DELETE_WORD.replace(DELETE_WORD_START.replace(t, ""), "")
            if (next == t) return t
            t = next
        }
        return t
    }
    fun finish(input: String): String {
        var t = SPACE_PUNCT_RE.replace(NL_WS_RE.replace(collapseSpaces(input), "\n"), "$1")
        t = LONE_I_RE.replace(PUNCT_SPACE_RE.replace(t, "$1 "), "I")
        t = SENTENCE_CAP_RE.replace(t) { it.groupValues[1] + it.groupValues[2] + it.groupValues[3].uppercase() }
        if (t.isNotEmpty() && (t.last().isLetterOrDigit() || t.last() == '\'' || t.last() == '"')) {
            val first = t.split(SENTENCE_SPLIT_RE).last().split(" ").firstOrNull()?.let { bare(it) } ?: ""
            t += if (first in QUESTION_START) "?" else "."
        }
        return t
    }
    fun expandSnippets(
        text: String,
        date: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
        time: String = SimpleDateFormat("HH:mm", Locale.US).format(Date()),
        clipboard: String? = null,
    ): String {
        if (!text.contains('{')) return text
        return SNIPPET_TOKEN.replace(text) { m ->
            when (m.groupValues[1].lowercase(Locale.US)) {
                "date" -> date
                "time" -> time
                "clipboard" -> clipboard ?: m.value
                else -> m.value
            }
        }
    }
}
