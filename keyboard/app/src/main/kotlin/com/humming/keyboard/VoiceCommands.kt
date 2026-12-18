package com.humming.keyboard

/** Spoken editing commands applied to dictated text (VoiceCommandsTest). */
object VoiceCommands {
    data class Result(val text: String, val instruction: String?)
    private val deleteCmd =
        Regex("^(?:ok(?:ay)?,? )?(?:delete|scratch|undo|remove) (?:that|the last sentence)$", RegexOption.IGNORE_CASE)
    private val rewrites: List<Pair<Regex, (MatchResult) -> String>> = listOf(
        "^(?:please )?make (?:it|this|that) (?:more )?formal$" to
            { _: MatchResult -> "rewrite it in a formal, professional tone" },
        "^(?:please )?make (?:it|this|that) (?:more )?(?:casual|friendly|relaxed)$" to
            { _: MatchResult -> "rewrite it in a casual, friendly tone" },
        "^(?:please )?make (?:it|this|that) (?:shorter|concise|brief)$" to
            { _: MatchResult -> "make it shorter and more concise" },
        "^(?:please )?(?:make (?:it|this|that) (?:a|into a) (?:bulleted )?list|bullet points)$" to
            { _: MatchResult -> "format it as a bulleted list" },
        "^(?:please )?fix (?:the )?(?:grammar|spelling)$" to { _: MatchResult -> "fix grammar and spelling only" },
        "^(?:please )?translate (?:it |this |that )?(?:in)?to ([a-z]+)$" to
            { m: MatchResult -> "translate it to ${m.groupValues[1]}" },
    ).map { (p, f) -> Regex(p, RegexOption.IGNORE_CASE) to f }
    private val sentenceRe = Regex("(?:[^.!?]|[.!?](?!\\s|$))+(?:[.!?]+(?=\\s|$)|$)")
    private fun bare(s: String) = s.trim().trimEnd('.', '!', '?', ',').trim()
    private fun retractSentences(text: String): Pair<ArrayList<String>, Boolean> {
        val out = ArrayList<String>()
        var changed = false
        for (s in sentenceRe.findAll(text).map { it.value }.filter { it.isNotBlank() }) {
            if (deleteCmd.matches(bare(s))) {
                if (out.isNotEmpty()) out.removeAt(out.size - 1)
                changed = true
            } else {
                out.add(s)
            }
        }
        return out to changed
    }
    fun retract(text: String): String =
        retractSentences(text).let { (out, changed) -> if (changed) out.joinToString("").trim() else text }
    fun apply(text: String): Result {
        if (text.isBlank()) return Result(text, null)
        val (out, _) = retractSentences(text)
        var instruction: String? = null
        if (out.isNotEmpty()) {
            val last = bare(out.last())
            val matched = rewrites.firstNotNullOfOrNull { (re, f) -> re.matchEntire(last)?.let(f) }
            if (matched != null) {
                instruction = matched
                out.removeAt(out.size - 1)
            }
        }
        return Result(out.joinToString("").trim(), instruction)
    }
}
