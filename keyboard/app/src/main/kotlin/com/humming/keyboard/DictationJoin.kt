package com.humming.keyboard

/** Fits dictated text into the sentence around the cursor (DictationJoinTest). */
object DictationJoin {
    private const val OPENERS = "([{“‘«@#/"
    private const val CLOSERS = ")]}”’»\"'"
    private val COMMON = (
        "the a an and but or so then if when because as to for of in on at by with from about that this these " +
            "those it its it's we you they he she them us our your their my me him her is are was were be been " +
            "would can could should do does did have has had not no yes maybe also just please thanks there here " +
            "what which who how why where all some any more very really let's we're you're they're"
        ).split(' ').toSet()
    fun glue(before: String): String {
        if (before.isEmpty()) return ""
        val last = before.last()
        if (last.isWhitespace() || last in OPENERS) return ""
        if ((last == '"' || last == '\'') && (before.length == 1 || before[before.length - 2].isWhitespace())) return ""
        return " "
    }
    fun adapt(before: String, text: String, after: String = "", dictionary: List<String> = emptyList()): String {
        if (text.isBlank()) return text
        var t = text
        val prev = before.trimEnd(' ', '\t').lastOrNull()
        if (prev != null && (prev.isLetterOrDigit() || prev in ",;:")) t = lowercaseFirstWord(t, dictionary)
        val next = after.trimStart().firstOrNull()
        val sentence = t.trimEnd { it in CLOSERS }
        if (next != null && next.isLetterOrDigit() && sentence.endsWith(".") && !sentence.endsWith("..")) {
            t = sentence.dropLast(1) + t.substring(sentence.length)
            if (after.first().isLetterOrDigit()) t += " "
        }
        return t
    }
    private fun lowercaseFirstWord(text: String, dictionary: List<String>): String {
        val word = text.takeWhile { it.isLetter() || it == '\'' || it == '’' }
        if (word.isEmpty() || !word[0].isUpperCase() || word.drop(1).any { it.isUpperCase() }) return text
        if (word.lowercase() !in COMMON || dictionary.any { it.trim() == word }) return text
        return word[0].lowercaseChar() + text.substring(1)
    }
}
