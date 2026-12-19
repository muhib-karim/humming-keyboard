/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package dev.patrickgold.florisboard.ime.smartbar

import org.junit.Assert.assertEquals
import org.junit.Test

class SteadyStripTest {
    private fun slot(text: String, literal: Boolean = false, auto: Boolean = false, emoji: Boolean = false) =
        SteadyStrip.Slot(key = text, isLiteral = literal, isAutoCommit = auto, isEmoji = emoji)

    @Test
    fun pinsLiteralLeftAutoCommitCenterAndEmojiRight() {
        val items = listOf(
            slot("🍕", emoji = true),
            slot("pizza", auto = true),
            slot("piza", literal = true),
        )
        val indices = SteadyStrip.stabilizeIndices(emptyList(), items, sameWord = false)
        assertEquals(listOf("piza", "pizza", "🍕"), indices.map { items[it].key })
    }

    @Test
    fun keepsSurvivingSuggestionsInOriginalSlotWhileExtendingPrefix() {
        val stabilizer = SteadyStrip.Stabilizer()
        val first = stabilizer.update(
            word = "he",
            items = listOf(slot("hello"), slot("help"), slot("here")),
            toSlot = { it },
        )
        assertEquals(listOf("hello", "help", "here"), first.map { it.key })

        val second = stabilizer.update(
            word = "hel",
            items = listOf(slot("help"), slot("helicopter"), slot("hello")),
            toSlot = { it },
        )
        assertEquals(listOf("hello", "help", "helicopter"), second.map { it.key })
    }

    @Test
    fun resetsSlotsOnNewWord() {
        val stabilizer = SteadyStrip.Stabilizer()
        stabilizer.update("he", listOf(slot("hello"), slot("help"), slot("here"))) { it }
        val fresh = stabilizer.update("ca", listOf(slot("cat"), slot("car"), slot("hello"))) { it }
        assertEquals(listOf("cat", "car", "hello"), fresh.map { it.key })
    }
}
