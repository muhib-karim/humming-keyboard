@file:Suppress("ReturnCount", "ComplexCondition")

package com.humming.keyboard

import java.util.regex.Pattern

/** D5 voice-command editing over text before the cursor (VoiceEditTest). */
object VoiceEdit {
    const val CONTEXT_CHARS = 1000
    sealed class Command {
        data class Replace(val target: String, val replacement: String) : Command()
        data class Delete(val target: String) : Command()
        data class Capitalize(val target: String) : Command()
        object Undo : Command()
    }
    data class Outcome(val text: String, val start: Int, val oldLen: Int, val inserted: String)
    data class Result(val command: Command, val outcome: Outcome?)
    private const val MAX_WORDS = 14
    private const val F = Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
    private const val WORD = "[\\p{L}\\p{M}\\p{N}_]"
    private fun icu(p: String) = Pattern.compile(p, F)
    private val LEAD = icu("^(?:(?:um+|uh+|okay|ok|so|please|hey humming|humming)[,\\s]+)+")
    private val TRAIL = icu("(?:[,\\s]+please)?[\\s.!?,]*$")
    private val RE_REPLACE = icu(
        "^(?:change|replace|switch)\\s+[\"\u201C]?(.+?)[\"\u201D]?\\s+(?:to|with|into)\\s+[\"\u201C]?(.+?)[\"\u201D]?$",
    )
    private val RE_DELETE = icu("^(?:delete|remove|erase)\\s+(?:the\\s+word\\s+)?[\"\u201C]?(.+?)[\"\u201D]?$")
    private val RE_CAP = icu("^(?:capitalize|capitalise)\\s+(?:the\\s+word\\s+)?[\"\u201C]?(.+?)[\"\u201D]?$")
    private val RE_UNDO =
        icu("^(?:undo(?:\\s+that)?|scratch\\s+that|delete\\s+that|undo\\s+the\\s+last\\s+(?:bit|part|sentence))$")
    private val WS = Regex("\\s+")
    private fun normalise(utterance: String): String? =
        TRAIL.matcher(LEAD.matcher(utterance.trim()).replaceFirst("")).replaceFirst("").trim()
            .takeIf { it.isNotEmpty() && it.split(WS).size <= MAX_WORDS }
    fun parse(utterance: String): Command? {
        val t = normalise(utterance) ?: return null
        if (RE_UNDO.matcher(t).matches()) return Command.Undo
        RE_REPLACE.matcher(t).takeIf { it.matches() }?.let { m ->
            val a = m.group(1)!!.trim()
            val b = m.group(2)!!.trim()
            return if (a.isNotEmpty() && b.isNotEmpty() && !a.equals(b, ignoreCase = true)) {
                Command.Replace(a, b)
            } else {
                null
            }
        }
        RE_CAP.matcher(t).takeIf { it.matches() }?.let { return Command.Capitalize(it.group(1)!!.trim()) }
        RE_DELETE.matcher(t).takeIf { it.matches() }?.let { return Command.Delete(it.group(1)!!.trim()) }
        return null
    }
    private fun findLast(text: String, target: String): Pair<Int, Int>? {
        val m = icu("(?<!$WORD)" + Pattern.quote(target) + "(?!$WORD)").matcher(text)
        var last: Pair<Int, Int>? = null
        var pos = 0
        while (pos <= text.length && m.find(pos)) {
            last = Pair(m.start(), m.end())
            pos = if (m.end() > m.start()) m.start() + Character.charCount(text.codePointAt(m.start())) else m.end() + 1
        }
        return last
    }
    private fun matchCase(original: String, replacement: String): String {
        val letters = original.filter { it.isLetter() }
        return when {
            letters.length > 1 && letters.all { it.isUpperCase() } -> replacement.uppercase()
            original.firstOrNull()?.isUpperCase() == true && replacement.none { it.isUpperCase() } ->
                replacement.replaceFirstChar { it.uppercase() }
            else -> replacement
        }
    }
    fun apply(text: String, cmd: Command): Outcome? = when (cmd) {
        Command.Undo -> null
        is Command.Replace -> findLast(text, cmd.target)?.let { (s, e) ->
            val ins = matchCase(text.substring(s, e), cmd.replacement)
            Outcome(text.substring(0, s) + ins + text.substring(e), s, e - s, ins)
        }
        is Command.Capitalize -> findLast(text, cmd.target)?.let { (s, e) ->
            val ins = text.substring(s, e).split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            Outcome(text.substring(0, s) + ins + text.substring(e), s, e - s, ins)
        }
        is Command.Delete -> findLast(text, cmd.target)?.let { (s, e) ->
            val before = text.substring(0, s)
            val after = text.substring(e)
            when {
                before.endsWith(' ') && (after.isEmpty() || after[0] == ' ' || after[0] in ",.!?;:") ->
                    Outcome(text.substring(0, s - 1) + after, s - 1, e - s + 1, "")
                after.startsWith(' ') -> Outcome(before + after.substring(1), s, e + 1 - s, "")
                else -> Outcome(before + after, s, e - s, "")
            }
        }
    }
    fun voiceCommand(text: String, utterance: String, truncated: Boolean = false): Result? {
        val cmd = parse(utterance) ?: return null
        if (cmd == Command.Undo) return Result(cmd, null)
        val out = apply(text, cmd) ?: return null
        return if (truncated && out.start == 0) null else Result(cmd, out)
    }
    fun fieldEdit(before: String, outcome: Outcome): Pair<Int, String> =
        Pair(before.length - outcome.start, outcome.text.substring(outcome.start))
    fun undoCount(before: String, lastCommit: String?): Int =
        if (!lastCommit.isNullOrEmpty() && before.endsWith(lastCommit)) lastCommit.length else 0
}
