package com.humming.keyboard

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Live dictation session: segments audio, transcribes queued phrases, and flushes on [finish]. */
class StreamingSession(
    private val ctx: Context,
    private val model: VoiceModel = ModelStore.current(ctx),
    private val onPartial: (String) -> Unit,
) {
    data class Result(
        val text: String,
        val raw: String,
        val segments: Int,
        val finishMs: Long,
        val error: String?,
        val tailAudioMs: Long = 0,
        val tailSttMs: Long = 0,
        val tailTiming: String = "{}",
        val instruction: String? = null,
    )
    private val app = ctx.applicationContext
    private val banglaScript = app.keyboardLanguage() == "bn" && Prefs.banglaScript(app)
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "humming-stt").apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    private val raws = ArrayList<String>()
    private val dictionary = Prefs.dictionary(app)
    private val cleanMode = Prefs.cleanMode(app)
    private val accuracyMode = Prefs.accuracyMode(app)
    private val fillers = Prefs.removeFillers(app)
    private val replacements = Prefs.replacements(app)
    private val english = VoiceModels.englishCleanup(model.id)
    private val acquired = AtomicBoolean(false)
    private val queued = ArrayDeque<FloatArray>()
    private val onSegment: (FloatArray) -> Unit = { seg ->
        synchronized(queued) { queued.addLast(seg) }
        worker.execute { transcribeQueued() }
    }
    private val deferredSegmenter = DeferredSegmenter {
        SileroSegmenter.create(app, onSegment)
            ?: EnergySegmenter(Segmenter(minSegSec = 1.0, maxSegSec = MAX_SEG_SEC, onSegment = onSegment))
    }
    private val segmenter: SpeechSegmenter = deferredSegmenter

    @Volatile private var engine: LocalEngine? = null

    @Volatile private var closed = false

    @Volatile private var error: String? = null

    @Volatile private var lastAudioMs = 0L

    @Volatile private var lastSttMs = 0L

    @Volatile private var lastTiming = "{}"
    init {
        worker.execute {
            runCatching {
                if (banglaScript) EnglishBangla.load(app)
                CoreLoader.whyUnavailable(app)?.let { throw TranscriberUnavailable(it) }
                if (!ModelStore.ready(app, model)) throw TranscriberUnavailable("the speech model is still downloading")
                deferredSegmenter.ensureReady()
                engine = CoreLoader.acquire(app, model).also { it.setHints(dictionary) }
                acquired.set(true)
                if (closed) releaseEngine()
            }.onFailure { error = it.message ?: it.javaClass.simpleName }
        }
    }
    private fun releaseEngine() {
        if (acquired.compareAndSet(true, false)) CoreLoader.done()
    }
    fun feed(samples: ShortArray, n: Int) = segmenter.feed(samples, n)
    private fun transcribeQueued() {
        val parts = ArrayList<FloatArray>()
        var total = 0
        synchronized(queued) {
            while (queued.isNotEmpty()) {
                val next = queued.first()
                val add = next.size + if (parts.isEmpty()) 0 else GAP
                if (parts.isNotEmpty() && total + add > MAX_PIECE) break
                parts.add(queued.removeFirst())
                total += add
            }
        }
        if (parts.isEmpty()) return
        if (parts.size == 1) return transcribe(parts[0])
        val merged = FloatArray(total)
        var at = 0
        for ((i, p) in parts.withIndex()) {
            if (i > 0) at += GAP
            System.arraycopy(p, 0, merged, at, p.size)
            at += p.size
        }
        if (BuildConfig.DEBUG) {
            Log.i("HUMMING", "HUMMING_MERGE pieces=${parts.size} audio_ms=${total * 1000L / WavRecorder.SAMPLE_RATE}")
        }
        transcribe(merged)
    }
    private fun transcribe(seg: FloatArray) {
        val e = engine ?: return
        val t0 = System.nanoTime()
        var timing = "{}"
        val text = runCatching {
            synchronized(CoreLoader.lock) {
                val t = e.transcribe(seg, WavRecorder.SAMPLE_RATE)
                timing = e.lastTiming
                t
            }.trim()
        }.getOrElse {
            error = it.message ?: it.javaClass.simpleName
            return
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        val audioMs = seg.size * 1000L / WavRecorder.SAMPLE_RATE
        lastAudioMs = audioMs
        lastSttMs = ms
        lastTiming = timing
        if (BuildConfig.DEBUG) {
            val msg = "HUMMING_SEGMENT vad=${segmenter.name} audio_ms=$audioMs stt_ms=$ms timing=$timing"
            Log.i("HUMMING", "$msg chars=${text.length}")
        }
        if (text.isEmpty() || TextCleanup.isHallucination(text)) return
        val partial = synchronized(raws) {
            raws.add(text)
            clean(raws.joinToString(" "))
        }
        if (partial.isNotBlank()) onPartial(partial)
    }
    private fun clean(raw: String): String =
        localize(if (english) VoiceCommands.apply(cleanText(raw)).text else cleanText(raw))
    private fun localize(text: String): String =
        if (banglaScript) EnglishBangla.transliterateLatinWords(text, EnglishBangla.load(app)) else text
    private fun cleanText(raw: String): String {
        if (!english) return TextCleanup.neutral(raw, dictionary, replacements)
        if (!cleanMode) {
            return TextCleanup.applyDictionary(
                TextCleanup.replacePhrases(raw.trim().replace(WS_RE, " "), replacements),
                dictionary,
            )
        }
        val core = runCatching { synchronized(CoreLoader.lock) { engine?.cleanup(raw) } ?: raw }.getOrDefault(raw)
        if (core.contains("\n- ")) {
            return TextCleanup.applyDictionary(TextCleanup.replacePhrases(core, replacements), dictionary)
        }
        return TextCleanup.apply(core, dictionary, accuracyMode, fillers, replacements)
    }
    fun finish(): Result {
        val t0 = System.nanoTime()
        val before = segmenter.segmentsEmitted
        segmenter.flush()
        val tail = segmenter.segmentsEmitted > before
        segmenter.release()
        worker.shutdown()
        worker.awaitTermination(600, TimeUnit.SECONDS)
        val raw = synchronized(raws) { raws.joinToString(" ") }
        val cmd = when {
            raw.isBlank() -> VoiceCommands.Result("", null)
            !english -> VoiceCommands.Result(cleanText(raw), null)
            else -> VoiceCommands.apply(cleanText(raw))
        }
        val text = localize(cmd.text)
        closed = true
        releaseEngine()
        return Result(
            text,
            raw,
            segmenter.segmentsEmitted,
            (System.nanoTime() - t0) / 1_000_000,
            if (text.isBlank()) error else null,
            if (tail) lastAudioMs else 0,
            if (tail) lastSttMs else 0,
            if (tail) lastTiming else "{}",
            cmd.instruction,
        )
    }
    fun cancel() {
        worker.shutdownNow()
        segmenter.release()
        closed = true
        Thread({
            runCatching { worker.awaitTermination(60, TimeUnit.SECONDS) }
            releaseEngine()
        }, "humming-stt-release").start()
    }
    private companion object {
        const val GAP = WavRecorder.SAMPLE_RATE / 5
        const val MAX_PIECE = WavRecorder.SAMPLE_RATE * 20
        const val MAX_SEG_SEC = 12.0
        val WS_RE = Regex("\\s+")
    }
}
interface SpeechSegmenter {
    val name: String
    val segmentsEmitted: Int
    fun feed(samples: ShortArray, n: Int)
    fun flush()
    fun release() = Unit
}
internal class DeferredSegmenter(private val factory: () -> SpeechSegmenter) : SpeechSegmenter {
    @Volatile private var delegate: SpeechSegmenter? = null

    @Volatile private var released = false

    override val name: String get() = delegate?.name ?: "silero"
    override val segmentsEmitted: Int get() = delegate?.segmentsEmitted ?: 0

    @Synchronized
    fun ensureReady(): SpeechSegmenter? {
        if (released) return null
        return delegate ?: factory().also { delegate = it }
    }

    @Synchronized
    override fun feed(samples: ShortArray, n: Int) {
        ensureReady()?.feed(samples, n)
    }

    @Synchronized
    override fun flush() {
        if (!released) delegate?.flush()
    }

    @Synchronized
    override fun release() {
        released = true
        delegate?.release()
        delegate = null
    }
}
class EnergySegmenter(private val s: Segmenter) : SpeechSegmenter {
    override val name = "energy"
    override val segmentsEmitted: Int get() = s.segmentsEmitted
    override fun feed(samples: ShortArray, n: Int) = s.feed(samples, n)
    override fun flush() = s.flush()
}
class SileroSegmenter private constructor(private val vad: Vad, private val onSegment: (FloatArray) -> Unit) :
    SpeechSegmenter {
    override val name = "silero"

    @Volatile override var segmentsEmitted = 0
        private set
    private var released = false

    @Synchronized
    override fun feed(samples: ShortArray, n: Int) {
        if (released) return
        vad.acceptWaveform(FloatArray(n) { samples[it] / 32768f })
        drain()
    }
    private fun drain() {
        while (!vad.empty()) {
            val seg = vad.front().samples
            vad.pop()
            if (seg.size >= WavRecorder.SAMPLE_RATE / 5) {
                segmentsEmitted++
                onSegment(pad(seg))
            }
        }
    }
    private fun pad(seg: FloatArray): FloatArray {
        val p = WavRecorder.SAMPLE_RATE * 15 / 100
        return FloatArray(seg.size + 2 * p).also { System.arraycopy(seg, 0, it, p, seg.size) }
    }

    @Synchronized
    override fun flush() {
        if (released) return
        vad.flush()
        drain()
    }

    @Synchronized
    override fun release() {
        if (released) return
        released = true
        runCatching { vad.release() }
    }
    companion object {
        const val ASSET = "humming/silero_vad.onnx"
        fun create(ctx: Context, onSegment: (FloatArray) -> Unit): SileroSegmenter? = runCatching {
            val cfg = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = ASSET,
                    threshold = 0.45f,
                    minSilenceDuration = 0.4f,
                    minSpeechDuration = 0.2f,
                    windowSize = 512,
                    maxSpeechDuration = 12f,
                ),
                sampleRate = WavRecorder.SAMPLE_RATE,
                numThreads = 1,
            )
            SileroSegmenter(Vad(ctx.assets, cfg), onSegment)
        }.onFailure { Log.w("HUMMING", "HUMMING_VAD silero unavailable: ${it.message}") }.getOrNull()
    }
}
