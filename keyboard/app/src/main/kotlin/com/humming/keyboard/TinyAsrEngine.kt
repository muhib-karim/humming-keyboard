package com.humming.keyboard

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** JNI entry points into libhumming_core.so (core/src/tinyasr_jni.rs, built with --features tinyasr,jni). */
object TinyAsrNative {
    init {
        System.loadLibrary("humming_core")
    }

    @JvmStatic external fun nativeLoad(asrPath: String, vadPath: String, lidPath: String, threads: Int): Long

    @JvmStatic external fun nativeFree(handle: Long)

    @JvmStatic external fun nativeLanguages(handle: Long): String

    @JvmStatic external fun nativeDetect(handle: Long, samples: FloatArray): String

    @JvmStatic
    external fun nativeTranscribe(handle: Long, lang: String, samples: FloatArray, beam: Int, phrases: String): String

    @JvmStatic external fun nativeVersion(): String
}

/**
 * Offline multilingual recognition through TinyASR (Apache-2.0, core/third_party/tinyasr).
 *
 * A pack names one or more languages. Single-language packs use their code directly; multi-language packs load
 * `tinylid.bin` beside the model and let it pick the spoken language for each utterance. Audio is always 16 kHz mono.
 */
class TinyAsrEngine(private val model: VoiceModel, dir: File, threads: Int) : LocalEngine {
    private val handle: Long
    private val closed = AtomicBoolean(false)
    private val languages: List<String>
    override val version: String
    override val loadMs: Long

    @Volatile override var lastRaw: String = ""
        private set

    @Volatile override var lastTiming: String = "{}"
        private set

    @Volatile private var hints: List<String> = emptyList()

    init {
        val t0 = System.nanoTime()
        val asr = File(dir, model.files.first())
        val vad = File(dir, "silero_vad.onnx")
        val lid = File(dir, "tinylid.bin")
        handle = TinyAsrNative.nativeLoad(
            asr.absolutePath,
            vad.absolutePath,
            if (lid.isFile) lid.absolutePath else "",
            threads.coerceAtLeast(1),
        )
        check(handle != 0L) { "the TinyASR speech model could not be loaded" }
        languages = TinyAsrNative.nativeLanguages(handle).split(',').filter { it.isNotBlank() }
        loadMs = (System.nanoTime() - t0) / NANOS_PER_MILLI
        version = "TinyASR ${TinyAsrNative.nativeVersion()} · ${model.dirName}"
    }

    override fun setHints(words: List<String>) {
        hints = words.map { it.trim() }.filter { it.isNotEmpty() }
    }

    override fun transcribe(samples: FloatArray, sampleRate: Int): String {
        if (samples.isEmpty() || closed.get()) return ""
        val pcm = if (sampleRate == SAMPLE_RATE) samples else resample16k(samples, sampleRate)
        val t0 = System.nanoTime()
        val lang = if (languages.size == 1) languages[0] else ""
        val text = TinyAsrNative.nativeTranscribe(handle, lang, pcm, BEAM, hints.joinToString("\n")).trim()
        val ms = (System.nanoTime() - t0) / NANOS_PER_MILLI
        lastTiming =
            "{\"stt_ms\":$ms,\"audio_ms\":${pcm.size * MILLIS_PER_SECOND / SAMPLE_RATE},\"model\":\"${model.id}\"}"
        lastRaw = text
        return text
    }

    override fun dictate(samples: FloatArray, sampleRate: Int): String = transcribe(samples, sampleRate)

    override fun warmup(): String {
        if (!closed.get()) {
            val first = languages.firstOrNull() ?: return "{}"
            runCatching { TinyAsrNative.nativeTranscribe(handle, first, FloatArray(SAMPLE_RATE), 1, "") }
        }
        return lastTiming
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            TinyAsrNative.nativeFree(handle)
        }
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val BEAM = 4
        const val NANOS_PER_MILLI = 1_000_000L
        const val MILLIS_PER_SECOND = 1000L

        /** Linear interpolation to 16 kHz; the engine only accepts 16 kHz mono. */
        fun resample16k(input: FloatArray, from: Int): FloatArray {
            if (from <= 0 || from == SAMPLE_RATE || input.isEmpty()) return input
            val outLen = (input.size.toLong() * SAMPLE_RATE / from).toInt().coerceAtLeast(1)
            val out = FloatArray(outLen)
            val step = from.toDouble() / SAMPLE_RATE
            for (i in 0 until outLen) {
                val pos = i * step
                val idx = pos.toInt()
                val frac = (pos - idx).toFloat()
                val a = input[idx.coerceAtMost(input.size - 1)]
                val b = input[(idx + 1).coerceAtMost(input.size - 1)]
                out[i] = a + (b - a) * frac
            }
            return out
        }
    }
}
