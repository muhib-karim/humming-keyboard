package com.humming.keyboard.predict

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** Word prediction: suggestion strip, autocorrect and next-word prediction. */
class Predictor(val lexicon: Lexicon, private val ngrams: Ngrams, val user: UserModel, val neural: HummingLm? = null) {
    data class Settings(
        val autocorrectStrength: Int = 2,
        val allowOffensive: Boolean = false,
        val nextWord: Boolean = true,
        val count: Int = 3,
        val shortcuts: Map<String, String> = emptyMap(),
        val neuralWeight: Int = DEFAULT_NEURAL_WEIGHT,
        val personalWeight: Int = DEFAULT_PERSONAL_WEIGHT,
    )
    data class Candidate(val word: String, val score: Float, val cost: Float, val completion: Boolean)
    data class Result(
        val typed: String,
        val ranked: List<Candidate>,
        val autocorrect: String?,
        val typedIsWord: Boolean,
    )
    fun context(before: String): List<String> {
        val tail = if (before.length > 240) before.substring(before.length - 240) else before
        val ctx = ArrayList<String>().apply { add(UserModel.SENTENCE_START) }
        for (m in TOKEN.findAll(tail.replace('\u2019', '\''))) {
            val t = m.value
            if (t.length == 1 && t[0] in ".!?\n") {
                ctx.clear()
                ctx.add(UserModel.SENTENCE_START)
            } else {
                ctx.add(t.lowercase(Locale.ROOT))
            }
        }
        return if (ctx.size >= 2) ctx.subList(ctx.size - 2, ctx.size).toList() else ctx.toList()
    }
    fun sentence(before: String): List<String> {
        val tail = if (before.length > 400) before.substring(before.length - 400) else before
        val out = ArrayList<String>()
        for (m in TOKEN.findAll(tail.replace('\u2019', '\''))) {
            val t = m.value
            if (t.length == 1 && t[0] in ".!?\n") out.clear() else out.add(t.lowercase(Locale.ROOT))
        }
        return out
    }
    private fun neuralState(before: String, settings: Settings): HummingLm.State? =
        if (neural != null && settings.neuralWeight > 0) neural.distribution(sentence(before)) else null
    fun isSentenceStart(ctx: List<String>): Boolean = ctx.size == 1 && ctx[0] == UserModel.SENTENCE_START
    fun lm(key: String, ctx: List<String>, nn: HummingLm.State? = null, settings: Settings = Settings()): Float {
        val i = lexicon.indexOf(key)
        val uses = user.unigram(key)
        var pu = if (i >= 0) exp(lexicon.logP(i).toDouble()) else 0.0
        if (i < 0 && uses > 0) pu = 2e-6 * min(uses, 10)
        if (pu == 0.0) pu = 1e-9
        val bi = ngrams.get(ctx.last())
        val tri = if (ctx.size >= 2) ngrams.get(ctx[0] + " " + ctx[1]) else null
        var p = when {
            tri != null -> 0.5 * tri.p(key) + 0.35 * (bi?.p(key) ?: 0f) + 0.15 * pu
            bi != null -> 0.75 * bi.p(key) + 0.25 * pu
            else -> pu
        }
        if (nn != null && neural != null) {
            val w = settings.neuralWeight.coerceIn(0, 100) / 100.0
            p = w * neural.prob(nn, key, pu) + (1 - w) * p
        }
        val personal = settings.personalWeight.coerceIn(0, 100) / 50.0
        val ub = user.bigram(ctx.last(), key)
        if (ub > 0) p += personal * 0.5 * ub / (ub + 2.0)
        return (ln(p) + personal * 0.3 * ln(1.0 + uses)).toFloat()
    }
    fun suggest(before: String, typed: String, settings: Settings = Settings()): Result {
        val ctx = context(before)
        val nn = neuralState(before, settings)
        if (typed.isEmpty()) {
            return Result("", if (settings.nextWord) nextWords(ctx, nn, settings) else emptyList(), null, false)
        }
        val t = typed.lowercase(Locale.ROOT).replace('\u2019', '\'')
        val n = t.length
        val cands = HashMap<String, Candidate>()
        fun add(key: String, cost: Float, completion: Boolean) {
            if (user.isBlocked(key) && key != t) return
            val li = lexicon.indexOf(key)
            if (li >= 0 && lexicon.isOffensive(li) && !settings.allowOffensive && key != t) return
            val penalty = if (completion) 0.6f + 0.1f * (key.length - n) else 0f
            val s = lm(key, ctx, nn, settings) - ALPHA * cost - penalty
            val old = cands[key]
            if (old == null || s > old.score) cands[key] = Candidate(key, s, cost, completion)
        }
        val typedIsWord = lexicon.isWord(typed) || user.unigram(t) >= UserModel.NEW_WORD_MIN_USES
        if (typedIsWord) add(t, 0f, false)
        CONTRACTIONS[t]?.let { add(it.lowercase(Locale.ROOT), 0f, false) }
        for (i in lexicon.completions(t, 60)) add(lexicon.key(i), 0f, true)
        for (w in user.wordsStartingWith(t)) add(w, 0f, true)
        val triGram = if (ctx.size >= 2) ngrams.get(ctx[0] + " " + ctx[1]) else null
        for (e in listOfNotNull(triGram, ngrams.get(ctx.last()))) {
            for (w in e.next.keys) if (w.length > n && w.startsWith(t)) add(w, 0f, true)
        }
        if (n >= 2 && t.all { it.isLetter() || it == '\'' }) {
            addTypoCands(lexicon, user, t, ::add)
            if (n >= MIN_PREFIX_LEN) addPrefixCands(lexicon, t, ::add)
        }
        val ranked = cands.values.sortedByDescending { it.score }
        val glued = before.isNotEmpty() && before.last() in NO_AUTOCORRECT_AFTER
        val auto = if (glued) null else autocorrect(typed, t, typedIsWord, ctx, ranked, settings)
        val shown = ranked.take(settings.count + 1).map { it.copy(word = displayFor(it.word, typed, false)) }
        settings.shortcuts[t]?.let { phrase ->
            val top = listOf(Candidate(phrase, 999f, 0f, false))
            return Result(typed, top + shown.filter { it.word != phrase }.take(settings.count), phrase, typedIsWord)
        }
        return Result(typed, shown, auto, typedIsWord)
    }

    private fun autocorrect(
        typed: String,
        t: String,
        typedIsWord: Boolean,
        ctx: List<String>,
        ranked: List<Candidate>,
        settings: Settings,
    ): String? {
        val strength = settings.autocorrectStrength
        if (strength <= 0 || !t.all { it.isLetter() || it == '\'' }) return null
        if (typedIsWord) {
            if (strength >= 2) CONTRACTIONS[t]?.let { return matchCase(it, typed) }
            return if (t == "i") "I" else null
        }
        if (t.length < 2 || ranked.isEmpty()) return null
        if (typed[0].isUpperCase() && !isSentenceStart(ctx) && strength < 3) return null
        val limit = if (t.length <= 4) SHORT_LIMIT[strength - 1] else LONG_LIMIT[strength - 1]
        val best = ranked[0]
        val effective = if (best.completion) {
            if (best.word.length - t.length == 1 && t.length >= 3) best.cost + 0.6f else return null
        } else {
            best.cost
        }
        if (effective > limit) return null
        val gap = if (ranked.size > 1) best.score - ranked[1].score else 99f
        if (gap < MARGIN[strength - 1] && t.length < 5) return null
        return displayFor(best.word, typed, false)
    }
    private val fallbackNext: List<String> by lazy {
        if (lexicon.indexOf("the") in 0 until 8) {
            FALLBACK_NEXT
        } else {
            (0 until minOf(lexicon.size, 40)).map { lexicon.key(it) }.filter { w ->
                w.isNotEmpty() && w.all { it.isLetter() }
            }.take(10)
        }
    }
    private fun nextWords(ctx: List<String>, nn: HummingLm.State?, settings: Settings): List<Candidate> {
        val pool = LinkedHashSet<String>()
        if (nn != null && neural != null) pool.addAll(neural.top(nn, NEURAL_POOL))
        if (ctx.size >= 2) ngrams.get(ctx[0] + " " + ctx[1])?.next?.keys?.take(12)?.let { pool.addAll(it) }
        ngrams.get(ctx.last())?.next?.keys?.take(12)?.let { pool.addAll(it) }
        pool.addAll(user.followers(ctx.last()))
        if (pool.size < settings.count) pool.addAll(fallbackNext)
        val start = isSentenceStart(ctx)
        return pool.asSequence()
            .filter { w ->
                val i = lexicon.indexOf(w)
                !user.isBlocked(w) && (i >= 0 || user.unigram(w) >= UserModel.NEW_WORD_MIN_USES) &&
                    (i < 0 || settings.allowOffensive || !lexicon.isOffensive(i))
            }
            .map { Candidate(it, lm(it, ctx, nn, settings), 0f, false) }
            .sortedByDescending { it.score }
            .take(settings.count)
            .map { it.copy(word = displayFor(it.word, "", start)) }
            .toList()
    }
    fun displayFor(key: String, typed: String, sentenceStart: Boolean): String {
        val i = lexicon.indexOf(key)
        val base = CONTRACTIONS_BY_KEY[key] ?: if (i >= 0) lexicon.display(i) else user.displayOf(key)
        return matchCase(base, typed, sentenceStart)
    }
    companion object {
        const val ALPHA = 6.0f
        const val DEFAULT_NEURAL_WEIGHT = 70
        const val FUZZY_MIN_LOGP = -19.5f
        const val PREFIX_MIN_LOGP = -14.5f
        private const val DEFAULT_PERSONAL_WEIGHT = 50
        private const val NEURAL_POOL = 20
        private const val ALPHABET = 26
        private const val MIN_PREFIX_LEN = 3
        private const val UNSET_KEY_X = -99f
        private const val UNSET_KEY_ROW = -99
        private const val VOWEL_MASK = (1 shl 0) or (1 shl 4) or (1 shl 8) or (1 shl 14) or (1 shl 20)
        private val SHORT_LIMIT = floatArrayOf(0.8f, 1.0f, 1.4f)
        private val LONG_LIMIT = floatArrayOf(1.2f, 1.6f, 2.2f)
        private val MARGIN = floatArrayOf(1.5f, 0.7f, 0.2f)
        private val FALLBACK_NEXT = listOf("and", "the", "to", "a", "i", "in", "is", "for", "of", "it")
        private const val NO_AUTOCORRECT_AFTER = "@./:#_\\0123456789"
        private val TOKEN = Regex("[\\p{L}]+(?:'[\\p{L}]+)*|[.!?\\n]")
        private val EXCLUDED = setOf("well", "were", "shell", "hell", "ill", "id", "its", "wed", "shed", "hed")
        fun plausibleStart(word: String, typed: String): Boolean {
            val w0 = word[0]
            val t0 = typed[0]
            return w0 == t0 || adjacent(w0, t0) ||
                (word.length > 1 && word[1] == t0) || (typed.length > 1 && typed[1] == w0)
        }
        fun maxCost(n: Int): Float = min(2.2f, 0.4f + 0.4f * n)
        val CONTRACTIONS: Map<String, String> = """
            don't doesn't didn't isn't aren't wasn't weren't haven't hasn't hadn't wouldn't couldn't shouldn't
            mustn't needn't can't won't I'm I've I'll I'd you're you've you'll you'd they're they've they'll
            we've we're that's there's here's what's who's where's when's why's how's let's he's she's
            it'll that'll would've could've should've y'all ain't
        """.trimIndent()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .associateBy { it.replace("'", "").lowercase(Locale.ROOT) }
            .filterKeys { it !in EXCLUDED }
        private val CONTRACTIONS_BY_KEY: Map<String, String> =
            CONTRACTIONS.values.associateBy { it.lowercase(Locale.ROOT) }
        fun matchCase(word: String, typed: String, sentenceStart: Boolean = false): String = when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase(Locale.ROOT)
            typed.isNotEmpty() && typed[0].isUpperCase() -> word.replaceFirstChar { it.titlecase(Locale.ROOT) }
            typed.isEmpty() && sentenceStart -> word.replaceFirstChar { it.titlecase(Locale.ROOT) }
            else -> word
        }
        fun isVowel(c: Char): Boolean = c in 'a'..'z' && (VOWEL_MASK and (1 shl (c - 'a'))) != 0
        private val ADJ_MASK: IntArray = run {
            val pos = Array(ALPHABET) { Pair(UNSET_KEY_X, UNSET_KEY_ROW) }
            "qwertyuiop|asdfghjkl|zxcvbnm".split('|').forEachIndexed { r, row ->
                row.forEachIndexed { c, ch -> pos[ch - 'a'] = Pair(c + 0.5f * r, r) }
            }
            IntArray(ALPHABET) { i ->
                var mask = 0
                val pa = pos[i]
                if (pa.second >= 0) {
                    for (j in 0 until ALPHABET) {
                        val pb = pos[j]
                        if (pb.second >= 0 && abs(pa.second - pb.second) <= 1 && abs(pa.first - pb.first) <= 1.1f) {
                            mask = mask or (1 shl j)
                        }
                    }
                }
                mask
            }
        }
        private val NEIGHBOURS: Map<Char, CharArray> by lazy {
            ('a'..'z').associateWith { c -> ('a'..'z').filter { it != c && adjacent(it, c) }.toCharArray() }
        }
        fun neighbours(c: Char): CharArray = NEIGHBOURS[c] ?: CharArray(0)
        fun adjacent(a: Char, b: Char): Boolean =
            a in 'a'..'z' && b in 'a'..'z' && (ADJ_MASK[a - 'a'] and (1 shl (b - 'a'))) != 0
        private val scratch = ThreadLocal.withInitial { FloatArray((Lexicon.MAX_LEN + 3) * (Lexicon.MAX_LEN + 3)) }
        private fun table(a: String, b: String, maxC: Float): FloatArray? {
            val n = a.length
            val m = b.length
            if (n > Lexicon.MAX_LEN + 2 || m > Lexicon.MAX_LEN + 2) return null
            val w = m + 1
            val d = scratch.get()!!
            for (i in 0..n) d[i * w] = i * 1.0f
            for (j in 0..m) d[j] = j * 0.8f
            for (i in 1..n) {
                var rowMin = 99f
                val ai = a[i - 1]
                for (j in 1..m) {
                    val bj = b[j - 1]
                    val sub = when {
                        ai == bj -> 0f
                        adjacent(ai, bj) -> 0.7f
                        ai == '\'' || bj == '\'' -> 0.9f
                        else -> 1.2f
                    }
                    val omitted = when {
                        bj == '\'' -> 0.3f
                        (j >= 2 && b[j - 1] == b[j - 2]) || isVowel(bj) -> 0.6f
                        else -> 0.8f
                    }
                    val extra = when {
                        i >= 2 && a[i - 1] == a[i - 2] -> 0.6f
                        adjacent(ai, bj) -> 0.8f
                        else -> 1.0f
                    }
                    var v = minOf(d[(i - 1) * w + j] + extra, d[i * w + j - 1] + omitted, d[(i - 1) * w + j - 1] + sub)
                    if (i > 1 && j > 1 && ai == b[j - 2] && a[i - 2] == bj) {
                        v = min(v, d[(i - 2) * w + j - 2] + if (isVowel(ai) && isVowel(a[i - 2])) 0.5f else 0.7f)
                    }
                    if (i > 2 && j > 2 && ai != bj) {
                        val left = a[i - 3] == bj && a[i - 2] == b[j - 3] && ai == b[j - 2]
                        val right = ai == b[j - 3] && a[i - 3] == b[j - 2] && a[i - 2] == bj
                        if (left || right) v = min(v, d[(i - 3) * w + j - 3] + 1.0f)
                    }
                    d[i * w + j] = v
                    if (v < rowMin) rowMin = v
                }
                if (rowMin > maxC) return null
            }
            return d
        }
        fun cost(a: String, b: String, maxC: Float = 2.2f): Float {
            if (abs(a.length - b.length) > 2) return 99f
            val d = table(a, b, maxC) ?: return 99f
            return d[a.length * (b.length + 1) + b.length]
        }
        fun prefixCost(a: String, b: String, maxC: Float): Float {
            val stop = min(b.length - 1, a.length + 1)
            if (stop < 1) return 99f
            val d = table(a, b.substring(0, stop), maxC) ?: return 99f
            var best = 99f
            for (j in max(1, a.length - 1)..stop) best = min(best, d[a.length * (stop + 1) + j])
            return best
        }
    }
}

private const val PREFIX_MAX_COST = 1.2f
private const val PREFIX_ACCEPT_COST = 1.0f

private fun tryAddTypo(t: String, word: String, mc: Float, add: (String, Float, Boolean) -> Unit) {
    if (!Predictor.plausibleStart(word, t)) return
    val c = Predictor.cost(t, word, mc)
    if (c <= mc) add(word, c, false)
}

private fun scanBucket(
    lexicon: Lexicon,
    t: String,
    bucket: IntArray,
    seen: HashSet<Int>,
    add: (String, Float, Boolean) -> Unit,
) {
    val mc = Predictor.maxCost(t.length)
    for (i in bucket) {
        if (lexicon.logP(i) >= Predictor.FUZZY_MIN_LOGP && seen.add(i)) {
            tryAddTypo(t, lexicon.key(i), mc, add)
        }
    }
}

private fun addTypoCands(lexicon: Lexicon, user: UserModel, t: String, add: (String, Float, Boolean) -> Unit) {
    val n = t.length
    val mc = Predictor.maxCost(n)
    val firsts = LinkedHashSet<Char>().apply {
        add(t[0])
        addAll(Predictor.neighbours(t[0]).toList())
        add(t[1])
    }
    val seen = HashSet<Int>()
    for (len in max(1, n - 2)..min(Lexicon.MAX_LEN, n + 2)) {
        seen.clear()
        for (c in firsts) scanBucket(lexicon, t, lexicon.ofLengthStarting(len, c), seen, add)
        scanBucket(lexicon, t, lexicon.ofLengthSecond(len, t[0]), seen, add)
        for (w in user.learnedWordsOfLength(len)) tryAddTypo(t, w, mc, add)
    }
}

private fun scanPrefixBucket(lexicon: Lexicon, t: String, bucket: IntArray, add: (String, Float, Boolean) -> Unit) {
    for (i in bucket) {
        if (lexicon.logP(i) >= Predictor.PREFIX_MIN_LOGP) {
            val k = lexicon.key(i)
            val c = Predictor.prefixCost(t, k, PREFIX_MAX_COST)
            if (c > 0f && c <= PREFIX_ACCEPT_COST) add(k, c, true)
        }
    }
}

private fun addPrefixCands(lexicon: Lexicon, t: String, add: (String, Float, Boolean) -> Unit) {
    val starts = listOf(t[0]) + Predictor.neighbours(t[0]).toList()
    for (len in t.length + 2..Lexicon.MAX_LEN) {
        for (c0 in starts) scanPrefixBucket(lexicon, t, lexicon.ofLengthStarting(len, c0), add)
    }
}
