/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package dev.patrickgold.florisboard.ime.smartbar

import java.util.Locale

/** Keeps suggestion slots steady while typing the same word prefix (pinned literal left, fix center, emoji right). */
object SteadyStrip {
    const val DEFAULT_SLOTS = 3
    private const val CENTER_SLOT = 1
    private const val LEFT_SLOT = 0
    private const val EMOJI_CODEPOINT_FLOOR = 0x2600

    data class Slot(
        val key: String,
        val isLiteral: Boolean = false,
        val isAutoCommit: Boolean = false,
        val isEmoji: Boolean = false,
    )

    fun normalize(text: String): String = text.trim().lowercase(Locale.ROOT)

    fun looksLikeEmoji(text: String): Boolean {
        if (text.isEmpty()) return false
        val first = text.codePointAt(0)
        return first >= EMOJI_CODEPOINT_FLOOR
    }

    /** Returns indices into [incoming] representing the stabilized display order (at most [maxSlots] items). */
    @Suppress("CyclomaticComplexMethod") // Explicit slot assignment priority keeps invariants clear.
    fun stabilizeIndices(
        previous: List<Slot>,
        incoming: List<Slot>,
        sameWord: Boolean,
        maxSlots: Int = DEFAULT_SLOTS,
    ): List<Int> {
        val limit = minOf(maxSlots, incoming.size)
        return when {
            limit <= 0 -> emptyList()
            limit == 1 -> listOf(0)
            else -> assignStabilizedSlots(previous, incoming, sameWord, limit)
        }
    }

    private fun assignStabilizedSlots(
        previous: List<Slot>,
        incoming: List<Slot>,
        sameWord: Boolean,
        limit: Int,
    ): List<Int> {
        val assigned = IntArray(limit) { -1 }
        val used = BooleanArray(incoming.size)
        pinAnchors(incoming, assigned, used, limit)
        if (sameWord && previous.isNotEmpty()) {
            reusePriorSlots(previous, incoming, assigned, used, limit)
        }
        fillRemaining(incoming.size, assigned, used, limit)
        return assigned.filter { it >= 0 }
    }

    private fun pinAnchors(incoming: List<Slot>, assigned: IntArray, used: BooleanArray, limit: Int) {
        fun pin(slot: Int, predicate: (Slot) -> Boolean) {
            if (slot !in 0 until limit || assigned[slot] != -1) return
            val idx = incoming.indices.firstOrNull { !used[it] && predicate(incoming[it]) } ?: return
            assigned[slot] = idx
            used[idx] = true
        }
        pin(LEFT_SLOT) { it.isLiteral }
        if (limit >= DEFAULT_SLOTS) {
            pin(CENTER_SLOT) { it.isAutoCommit }
            pin(limit - 1) { it.isEmoji }
        } else {
            pin(LEFT_SLOT) { it.isAutoCommit }
        }
    }

    private fun reusePriorSlots(
        previous: List<Slot>,
        incoming: List<Slot>,
        assigned: IntArray,
        used: BooleanArray,
        limit: Int,
    ) {
        val prevSlotByKey = HashMap<String, Int>()
        previous.forEachIndexed { i, entry ->
            val k = normalize(entry.key)
            if (k.isNotEmpty() && k !in prevSlotByKey) prevSlotByKey[k] = i
        }
        for (idx in incoming.indices) {
            val prevSlot = prevSlotByKey[normalize(incoming[idx].key)]
            val slotFree = prevSlot != null && prevSlot in 0 until limit && assigned[prevSlot] == -1
            if (!used[idx] && slotFree) {
                assigned[prevSlot!!] = idx
                used[idx] = true
            }
        }
    }

    private fun fillRemaining(incomingSize: Int, assigned: IntArray, used: BooleanArray, limit: Int) {
        var cursor = 0
        for (slot in 0 until limit) {
            if (assigned[slot] == -1) {
                while (cursor < incomingSize && used[cursor]) cursor++
                if (cursor < incomingSize) {
                    assigned[slot] = cursor
                    used[cursor] = true
                }
            }
        }
    }

    /** Stateful per-strip stabilizer keyed on the active composing word prefix. */
    class Stabilizer(private val maxSlots: Int = DEFAULT_SLOTS) {
        private var lastWord: String = ""
        private var lastSlots: List<Slot> = emptyList()

        fun <T> update(word: String, items: List<T>, toSlot: (T) -> Slot): List<T> {
            val normWord = normalize(word)
            val slots = items.map(toSlot)
            val sameWord = normWord.isNotEmpty() && lastWord.isNotEmpty() && normWord.startsWith(lastWord)
            val order = stabilizeIndices(lastSlots, slots, sameWord, maxSlots)
            val result = order.map { items[it] }
            lastWord = normWord
            lastSlots = order.map { slots[it] }
            return result
        }

        fun reset() {
            lastWord = ""
            lastSlots = emptyList()
        }
    }
}
