package com.humming.keyboard.predict

import com.humming.keyboard.writeAtomic
import java.io.File
import java.util.Locale

/** On-device learned typing model (unigrams, bigrams, blocked words). Never leaves the device. */
class UserModel(private val file: File?) {
    private val uni = HashMap<String, Int>()
    private val byLen = HashMap<Int, HashSet<String>>()
    private val bi = HashMap<String, HashMap<String, Int>>()
    private val blocked = HashSet<String>()
    private val display = HashMap<String, String>()

    @Volatile var dirty = false
        private set
    init {
        load()
    }

    @Synchronized
    fun unigram(word: String): Int = uni[word.lowercase(Locale.ROOT)] ?: 0

    @Synchronized
    fun bigram(prev: String, word: String): Int = bi[prev]?.get(word) ?: 0

    @Synchronized
    fun bigramTotal(prev: String): Int = bi[prev]?.values?.sum() ?: 0

    @Synchronized
    fun followers(prev: String): List<String> =
        bi[prev]?.entries?.sortedByDescending { it.value }?.take(8)?.map { it.key } ?: emptyList()

    @Synchronized
    fun isBlocked(word: String): Boolean = word.lowercase(Locale.ROOT) in blocked

    @Synchronized
    fun displayOf(key: String): String = display[key] ?: key

    @Synchronized
    fun wordsStartingWith(prefix: String, minUses: Int = NEW_WORD_MIN_USES): List<String> =
        uni.entries.filter { it.key.startsWith(prefix) && it.value >= minUses && it.key != prefix }
            .sortedByDescending { it.value }.take(10).map { it.key }

    @Synchronized
    fun learnedWordsOfLength(len: Int, minUses: Int = NEW_WORD_MIN_USES): List<String> =
        byLen[len]?.filter { (uni[it] ?: 0) >= minUses } ?: emptyList()

    @Synchronized
    fun learn(prev: String?, word: String) {
        val w = word.trim().trim('\'')
        if (w.isEmpty() || w.length > Lexicon.MAX_LEN || !w.all { it.isLetter() || it == '\'' }) return
        val key = w.lowercase(Locale.ROOT)
        blocked.remove(key)
        uni[key] = (uni[key] ?: 0) + 1
        byLen.getOrPut(key.length) { HashSet() }.add(key)
        val sentenceCap = prev == SENTENCE_START && w.first().isUpperCase() && w.drop(1).none { it.isUpperCase() }
        if (!sentenceCap) display[key] = w else display.putIfAbsent(key, key)
        if (prev != null) bi.getOrPut(prev.lowercase(Locale.ROOT)) { HashMap() }.let { it[key] = (it[key] ?: 0) + 1 }
        prune()
        dirty = true
    }

    @Synchronized
    fun block(word: String) {
        val key = word.lowercase(Locale.ROOT)
        blocked.add(key)
        uni.remove(key)
        byLen[key.length]?.remove(key)
        for (m in bi.values) m.remove(key)
        dirty = true
    }

    @Synchronized
    fun clear() {
        uni.clear()
        byLen.clear()
        bi.clear()
        blocked.clear()
        display.clear()
        dirty = true
        save()
    }

    @Synchronized fun stats(): Pair<Int, Int> = Pair(uni.size, bi.values.sumOf { it.size })
    private fun prune() {
        if (uni.size > MAX_WORDS) {
            val keep = uni.entries.sortedByDescending { it.value }.take(MAX_WORDS * 9 / 10).map { it.key }.toHashSet()
            uni.keys.retainAll(keep)
            display.keys.retainAll(keep)
            byLen.values.forEach { it.retainAll(keep) }
        }
        if (bi.values.sumOf { it.size } > MAX_PAIRS) {
            for (m in bi.values) m.entries.removeIf { it.value <= 1 }
            bi.entries.removeIf { it.value.isEmpty() }
        }
    }

    @Synchronized
    fun save() {
        val f = file ?: return
        if (!dirty) return
        runCatching {
            f.writeAtomic(
                buildString {
                    for ((k, v) in uni) append("u\t").append(display[k] ?: k).append('\t').append(v).append('\n')
                    for ((p, m) in bi) {
                        for ((k, v) in m) {
                            append("b\t").append(p).append('\t').append(k).append('\t').append(v).append('\n')
                        }
                    }
                    for (k in blocked) append("x\t").append(k).append('\n')
                },
            )
            dirty = false
        }
    }
    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        runCatching {
            f.forEachLine { line ->
                val p = line.split('\t')
                when {
                    p.size == 3 && p[0] == "u" -> {
                        val key = p[1].lowercase(Locale.ROOT)
                        uni[key] = p[2].toIntOrNull() ?: 0
                        byLen.getOrPut(key.length) { HashSet() }.add(key)
                        if (p[1] != key) display[key] = p[1]
                    }
                    p.size == 4 && p[0] == "b" -> bi.getOrPut(p[1]) { HashMap() }[p[2]] = p[3].toIntOrNull() ?: 0
                    p.size == 2 && p[0] == "x" -> blocked.add(p[1])
                }
            }
        }
    }
    companion object {
        const val SENTENCE_START = "<s>"
        const val NEW_WORD_MIN_USES = 2
        const val MAX_WORDS = 20_000
        const val MAX_PAIRS = 60_000
    }
}
