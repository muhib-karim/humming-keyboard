package com.humming.keyboard.predict

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.tanh

/** On-device word-level int8 LSTM next-word model (`assets/predict/hlm_en.bin`). */
class HummingLm(data: ByteArray) {
    val vocabSize: Int
    val embDim: Int
    val hidden: Int
    private val words: Array<String>
    private val index: HashMap<String, Int>
    private val emb: ByteArray
    private val embScale: FloatArray
    private val wIh: ByteArray
    private val ihScale: FloatArray
    private val wHh: ByteArray
    private val hhScale: FloatArray
    private val bias: FloatArray
    private val proj: ByteArray
    private val projScale: FloatArray
    private val projBias: FloatArray
    private val outBias: FloatArray
    init {
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        require(String(ByteArray(4).also { b.get(it) }, Charsets.US_ASCII) == "HLM1") { "not a Humming language model" }
        vocabSize = b.int
        embDim = b.int
        hidden = b.int
        words = String(ByteArray(b.int).also { b.get(it) }, Charsets.UTF_8).split('\n').toTypedArray()
        require(words.size == vocabSize) { "vocabulary size ${words.size} != $vocabSize" }
        index = HashMap<String, Int>(vocabSize * 2).apply { words.forEachIndexed { i, w -> put(w, i) } }
        fun bytes(n: Int) = ByteArray(n).also { b.get(it) }
        fun floats(n: Int) = FloatArray(n).also {
            b.asFloatBuffer().get(it)
            b.position(b.position() + 4 * n)
        }
        val g = 4 * hidden
        emb = bytes(vocabSize * embDim)
        embScale = floats(vocabSize)
        wIh = bytes(g * embDim)
        ihScale = floats(g)
        wHh = bytes(g * hidden)
        hhScale = floats(g)
        bias = floats(g)
        proj = bytes(embDim * hidden)
        projScale = floats(embDim)
        projBias = floats(embDim)
        outBias = floats(vocabSize)
    }
    class State(internal val h: FloatArray, internal val c: FloatArray, val logP: FloatArray)
    fun id(word: String): Int = index[word] ?: UNK
    fun word(id: Int): String = words[id]
    fun contains(word: String): Boolean = index.containsKey(word)
    private val zero by lazy { State(FloatArray(hidden), FloatArray(hidden), FloatArray(0)) }
    private fun dot(w: ByteArray, off: Int, x: FloatArray, len: Int): Float {
        var acc = 0f
        for (j in 0 until len) acc += w[off + j] * x[j]
        return acc
    }
    fun step(prev: State, token: Int): State {
        val e = embDim
        val hs = hidden
        val x = FloatArray(e) { j -> emb[token * e + j] * embScale[token] }
        val gates = FloatArray(4 * hs) { r ->
            dot(wIh, r * e, x, e) * ihScale[r] + dot(wHh, r * hs, prev.h, hs) * hhScale[r] + bias[r]
        }
        val h = FloatArray(hs)
        val c = FloatArray(hs)
        for (j in 0 until hs) {
            val i = sigmoid(gates[j])
            val f = sigmoid(gates[hs + j])
            c[j] = f * prev.c[j] + i * tanh(gates[2 * hs + j])
            h[j] = sigmoid(gates[3 * hs + j]) * tanh(c[j])
        }
        val p = FloatArray(e) { k -> dot(proj, k * hs, h, hs) * projScale[k] + projBias[k] }
        var max = Float.NEGATIVE_INFINITY
        val logits = FloatArray(vocabSize) { v ->
            val l = dot(emb, v * e, p, e) * embScale[v] + outBias[v]
            if (l > max) max = l
            l
        }
        var sum = 0.0
        for (v in 0 until vocabSize) sum += exp((logits[v] - max).toDouble())
        val lse = max + ln(sum).toFloat()
        for (v in 0 until vocabSize) logits[v] -= lse
        return State(h, c, logits)
    }
    private val cache = object : LinkedHashMap<String, State>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, State>?): Boolean = size > 48
    }

    @Synchronized
    fun distribution(sentence: List<String>): State {
        val toks =
            if (sentence.size > MAX_CONTEXT) sentence.subList(sentence.size - MAX_CONTEXT, sentence.size) else sentence
        var state = cache[""] ?: step(zero, BOS).also { cache[""] = it }
        val key = StringBuilder()
        var hit = true
        for ((n, t) in toks.withIndex()) {
            if (n > 0) key.append(' ')
            key.append(t)
            val k = key.toString()
            val cached = if (hit) cache[k] else null
            if (cached != null) {
                state = cached
            } else {
                hit = false
                state = step(state, id(t)).also { cache[k] = it }
            }
        }
        return state
    }
    fun prob(s: State, word: String, unigram: Double): Double {
        val i = index[word]
        return if (i != null && i > BOS) exp(s.logP[i].toDouble()) else exp(s.logP[UNK].toDouble()) * unigram
    }
    fun top(s: State, k: Int): List<String> {
        val best = IntArray(k) { -1 }
        val bestP = FloatArray(k) { Float.NEGATIVE_INFINITY }
        for (v in 2 until vocabSize) {
            val l = s.logP[v]
            if (l <= bestP[k - 1]) continue
            var j = k - 1
            while (j > 0 && bestP[j - 1] < l) {
                bestP[j] = bestP[j - 1]
                best[j] = best[j - 1]
                j--
            }
            bestP[j] = l
            best[j] = v
        }
        return best.filter { it >= 0 }.map { words[it] }
    }
    companion object {
        const val UNK = 0
        const val BOS = 1
        const val MAX_CONTEXT = 20
        private fun sigmoid(x: Float): Float = 1f / (1f + exp(-x))
    }
}
