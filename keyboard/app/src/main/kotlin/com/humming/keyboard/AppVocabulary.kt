package com.humming.keyboard

/** Per-app custom words and "spoken -> written" replacements (AppVocabularyTest). */
object AppVocabulary {
    data class Line(val term: String, val apps: List<String>, val spoken: String = "")
    private val ARROW = Regex("\\s*(?:->|→)\\s*")
    private val ENDS_WITH_ARROW = Regex("(?:->|→)\\s*$")
    fun parse(line: String): Line? {
        val t = line.trim()
        if (t.isEmpty()) return null
        val at = t.lastIndexOf(" @").takeUnless { it >= 0 && ENDS_WITH_ARROW.containsMatchIn(t.substring(0, it)) } ?: -1
        val term = (if (at < 0) t else t.substring(0, at)).trim()
        val apps = if (at < 0) {
            emptyList()
        } else {
            t.substring(at + 2).split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        }
        if (term.isEmpty()) return null
        val arrow = ARROW.find(term) ?: return Line(term, apps)
        val spoken = term.substring(0, arrow.range.first).trim()
        val written = term.substring(arrow.range.last + 1).trim()
        return if (spoken.isEmpty() || written.isEmpty()) null else Line(written, apps, spoken)
    }
    fun appliesTo(l: Line, pkg: String?): Boolean =
        l.apps.isEmpty() || (pkg != null && l.apps.any { pkg.lowercase().contains(it) })
    fun select(lines: List<String>, pkg: String?): List<String> =
        lines.mapNotNull { parse(it) }.filter { appliesTo(it, pkg) }.map { it.term }.distinct()
    fun replacements(lines: List<String>, pkg: String?): List<Pair<String, String>> =
        lines.mapNotNull { parse(it) }.filter { it.spoken.isNotEmpty() && appliesTo(it, pkg) }.map {
            it.spoken to it.term
        }
}
