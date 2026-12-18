package com.humming.keyboard

/** Humming 1.7: lists in dictation (ListFormatTest), run after TextCleanup.finish. */
object ListFormat {
    private val PARAGRAPH = Regex("\\r?\\n[ \\t\\r]*\\n")
    private val WS = Regex("\\s+")
    private val TRAIL_PUNCT = Regex("[\\s,.;:]+$")
    private val BULLET = Regex(
        "[ \\t]*[,;:]?[ \\t]*\\b(?:(?:next|new) bullet(?: point)?|bullet point)\\b[,.;:]?[ \\t]*",
        RegexOption.IGNORE_CASE,
    )
    private val NOT_AFTER_SET = (
        "a an the this that these those each every another my your his her its our their which what no any some " +
            "first second third last one"
        ).split(' ').toSet()
    private val LIST_MARKER = Regex(
        "(?:^|[\\s,.;:])((?:and\\s+)?(?:first(?:ly)?|second(?:ly)?|third(?:ly)?|fourth(?:ly)?|fifth(?:ly)?|" +
            "finally|lastly|number\\s+(?:one|two|three|four|five|[1-5])))\\b,\\s+",
        RegexOption.IGNORE_CASE,
    )
    fun apply(text: String): String = bullets(text) ?: spokenList(text) ?: text
    private fun byParagraph(text: String, fn: (String) -> String?): String? {
        val p = PARAGRAPH.find(text) ?: return null
        val head = text.substring(0, p.range.first)
        val tail = text.substring(p.range.last + 1)
        val a = fn(head)
        val b = fn(tail)
        return if (a == null && b == null) null else (a ?: head) + p.value + (b ?: tail)
    }
    private fun afterDeterminer(prefix: String): Boolean = prefix.trim().split(WS).last().lowercase() in NOT_AFTER_SET
    private fun cleanItem(raw: String): String {
        var item = raw.trim().trimEnd(',', '.', ';', ':').trim()
        if (item.endsWith(" and")) item = item.dropLast(4).trim().trimEnd(',', '.', ';', ':').trim()
        return if (item.isEmpty()) "" else item.substring(0, 1).uppercase() + item.substring(1)
    }
    fun bullets(text: String): String? {
        PARAGRAPH.find(text)?.let { return byParagraph(text, ::bullets) }
        val parts = mutableListOf<String>()
        var from = 0
        for (m in BULLET.findAll(text)) {
            if (afterDeterminer(text.substring(0, m.range.first))) continue
            parts.add(text.substring(from, m.range.first))
            from = m.range.last + 1
        }
        parts.add(text.substring(from))
        if (parts.size < 2) return null
        val items = mutableListOf<String>()
        var tail = ""
        for (i in 1 until parts.size) {
            var p = parts[i]
            val nl = p.indexOf('\n')
            if (nl >= 0) {
                if (i == parts.size - 1) {
                    tail = p.substring(nl)
                    p = p.substring(0, nl)
                } else {
                    p = p.replace(WS, " ")
                }
            }
            cleanItem(p).takeIf { it.isNotEmpty() }?.let { items.add(it) }
        }
        if (items.isEmpty()) return null
        var intro = parts[0].trim()
        if (intro.isNotEmpty()) {
            val last = intro.last()
            if (last.isLetterOrDigit()) {
                intro += ":"
            } else if (last == ',' || last == ';') {
                intro = intro.dropLast(1) + ":"
            }
        }
        return (if (intro.isEmpty()) "" else "$intro\n") + items.joinToString("\n") { "- $it" } + tail
    }
    fun spokenList(text: String): String? {
        PARAGRAPH.find(text)?.let { return byParagraph(text, ::spokenList) }
        val marks = LIST_MARKER.findAll(text)
            .filter { !afterDeterminer(text.substring(0, it.groups[1]!!.range.first)) }
            .map { Triple(it.groups[1]!!.range.first, it.range.last + 1, it.groupValues[1].lowercase()) }
            .toList()
        val opener = marks.indexOfFirst { m ->
            val w = m.third.removePrefix("and ").trim()
            w.startsWith("first") || w == "number one" || w == "number 1"
        }
        if (opener < 0 || marks.size - opener < 2) return null
        val second = marks[opener + 1].third.removePrefix("and ")
        val valid = second.startsWith("second") || second.endsWith("two") || second.endsWith("2") || second == "finally"
        if (!valid) return null
        val intro = text.substring(0, marks[opener].first).replace(TRAIL_PUNCT, "")
        val items = mutableListOf<String>()
        for (k in opener until marks.size) {
            val end = if (k + 1 < marks.size) marks[k + 1].first else text.length
            val item = cleanItem(text.substring(marks[k].second, end))
            if (item.isEmpty()) return null
            items.add(item)
        }
        return (if (intro.isEmpty()) "" else "$intro:\n") + "- " + items.joinToString("\n- ")
    }
}
