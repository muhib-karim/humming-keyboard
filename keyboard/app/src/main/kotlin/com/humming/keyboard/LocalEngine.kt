package com.humming.keyboard

import android.content.Context
import android.os.Build
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File

/** On-device speech engine interface and sherpa-onnx Parakeet implementation. */
interface LocalEngine : AutoCloseable {
    val version: String
    val lastRaw: String get() = ""
    val lastTiming: String get() = "{}"
    val loadMs: Long get() = 0
    fun dictate(samples: FloatArray, sampleRate: Int): String
    fun transcribe(samples: FloatArray, sampleRate: Int): String
    fun cleanup(text: String): String = text
    fun warmup(): String = "{}"

    /** Custom words to bias recognition toward (TinyASR context phrases; sherpa-onnx ignores them here). */
    fun setHints(words: List<String>) {}
}
class SherpaEngine(private val model: VoiceModel, dir: File, threads: Int) : LocalEngine {
    override val version = "sherpa-onnx 2.0.4 · ${model.dirName}"
    private val recognizer: OfflineRecognizer
    override val loadMs: Long

    @Volatile override var lastRaw: String = ""
        private set

    @Volatile override var lastTiming: String = "{}"
        private set
    init {
        val t0 = System.nanoTime()
        val tokens = File(dir, "tokens.txt").absolutePath
        val mc = when (model.kind) {
            VoiceModel.Kind.NEMO_CTC -> OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = File(dir, "model.int8.onnx").absolutePath),
                tokens = tokens,
                numThreads = threads,
                provider = "cpu",
            )
            VoiceModel.Kind.NEMO_TRANSDUCER -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = File(dir, "encoder.int8.onnx").absolutePath,
                    decoder = File(dir, "decoder.int8.onnx").absolutePath,
                    joiner = File(dir, "joiner.int8.onnx").absolutePath,
                ),
                tokens = tokens,
                numThreads = threads,
                provider = "cpu",
                modelType = "nemo_transducer",
            )
            VoiceModel.Kind.TINYASR -> error("TinyASR models use TinyAsrEngine")
        }
        val cfg = OfflineRecognizerConfig(featConfig = FeatureConfig(16000, 80), modelConfig = mc)
        recognizer = OfflineRecognizer(null, cfg)
        loadMs = (System.nanoTime() - t0) / 1_000_000
    }
    override fun transcribe(samples: FloatArray, sampleRate: Int): String {
        if (samples.isEmpty()) return ""
        val t0 = System.nanoTime()
        val s = recognizer.createStream()
        try {
            s.acceptWaveform(samples, sampleRate)
            recognizer.decode(s)
            val text = recognizer.getResult(s).text.trim()
            val ms = (System.nanoTime() - t0) / 1_000_000
            lastTiming = "{\"stt_ms\":$ms,\"audio_ms\":${samples.size * 1000L / sampleRate},\"model\":\"${model.id}\"}"
            lastRaw = text
            return text
        } finally {
            s.release()
        }
    }
    override fun dictate(samples: FloatArray, sampleRate: Int): String = transcribe(samples, sampleRate)
    override fun warmup(): String = transcribe(FloatArray(16000), 16000).let { lastTiming }
    override fun close() = recognizer.release()
}

@Suppress("TooManyFunctions") // Coordinates engine lifecycle, thread sizing, trim policy, and active-key queries.
object CoreLoader {
    private const val TRIM_RUNNING_LOW = 10
    private const val TRIM_UI_HIDDEN = 20
    private var engine: LocalEngine? = null
    private var engineKey: String? = null

    @Volatile private var loadedKey: String? = null
    private val uses = UseCount()
    val lock = Any()

    @Volatile var variant: String = "none"
        private set
    private val SUPPORTED = setOf("arm64-v8a", "x86_64")
    fun threads(): Int {
        val n = Runtime.getRuntime().availableProcessors()
        val freqs = (0 until n).mapNotNull { i ->
            val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            runCatching { f.readText().trim().toLong() }.getOrNull()
        }
        if (freqs.size < 2 || freqs.distinct().size == 1) return minOf(4, n).coerceAtLeast(1)
        val top = freqs.max()
        return freqs.count { it >= top * 3 / 4 }.coerceIn(2, 4)
    }

    @Suppress("UnusedParameter")
    fun whyUnavailable(ctx: Context): String? = if (Build.SUPPORTED_ABIS.none { it in SUPPORTED }) {
        "voice isn't built for this phone's CPU (${Build.SUPPORTED_ABIS.firstOrNull()})"
    } else {
        null
    }

    @Synchronized
    fun engine(ctx: Context, m: VoiceModel = ModelStore.current(ctx)): LocalEngine {
        val key = m.id
        engine?.let { if (engineKey == key) return it }
        synchronized(lock) { engine?.close() }
        engine = null
        loadedKey = null
        val t = threads()
        val e: LocalEngine = when (m.kind) {
            VoiceModel.Kind.TINYASR -> TinyAsrEngine(m, ModelStore.dir(ctx, m), t)
            else -> SherpaEngine(m, ModelStore.dir(ctx, m), t)
        }
        Log.i("HUMMING", "HUMMING_ENGINE loaded ${m.id} load_ms=${e.loadMs} threads=$t")
        engine = e
        engineKey = key
        loadedKey = key
        variant = m.id
        return e
    }
    fun loaded(): Boolean = engine != null
    fun isLoaded(modelId: String): Boolean = loadedKey == modelId

    @Synchronized
    fun acquire(ctx: Context, model: VoiceModel = ModelStore.current(ctx)): LocalEngine =
        engine(ctx, model).also { uses.acquire() }

    @Synchronized
    fun done() = uses.release()

    @Synchronized
    fun releaseIfIdle(): Boolean {
        if (engine == null || !uses.idle) return false
        release()
        Log.i("HUMMING", "HUMMING_ENGINE unloaded (memory trim)")
        return true
    }
    fun shouldUnloadOnTrim(level: Int): Boolean = level >= TRIM_RUNNING_LOW && level != TRIM_UI_HIDDEN
    fun lastRaw(): String = engine?.lastRaw ?: ""

    @Synchronized
    fun release() {
        synchronized(lock) { engine?.close() }
        engine = null
        engineKey = null
        loadedKey = null
        variant = "none"
    }
}
class UseCount {
    private var n = 0
    val idle: Boolean get() = n == 0
    val count: Int get() = n
    fun acquire() {
        n++
    }
    fun release() {
        if (n > 0) n--
    }
}
