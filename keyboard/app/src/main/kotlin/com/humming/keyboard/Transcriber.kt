package com.humming.keyboard

import android.content.Context
import java.io.IOException
import java.util.Locale

interface Transcriber {
    val label: String
    fun transcribe(clip: AudioClip): String
}
class TranscriberUnavailable(message: String) : IOException(message)

/** On-device Parakeet dictation. */
class OnDeviceTranscriber(private val ctx: Context) : Transcriber {
    override val label = "on-device"
    override fun transcribe(clip: AudioClip): String {
        CoreLoader.whyUnavailable(ctx)?.let { throw TranscriberUnavailable(it) }
        if (!ModelStore.ready(ctx)) throw TranscriberUnavailable("the speech model is still downloading")
        val engine = CoreLoader.acquire(ctx).also { it.setHints(Prefs.dictionary(ctx)) }
        try {
            val text = synchronized(CoreLoader.lock) { engine.dictate(clip.toFloat32(), clip.sampleRate) }.trim()
            return if (ctx.keyboardLanguage() == "bn") {
                BanglaPhonetic.transliterateLatinWords(text)
            } else {
                text
            }
        } finally {
            CoreLoader.done()
        }
    }
}

/** Debuggable-build test transcriber. */
class MockTranscriber : Transcriber {
    override val label = "test mode"
    override fun transcribe(clip: AudioClip): String {
        val peak = clip.peakDbfs()
        val heard =
            if (peak < -60.0) "silence (mic may be blocked)" else String.format(Locale.US, "peak %.0f dBFS", peak)
        return String.format(Locale.US, "[mock] Humming heard %.1f s of audio, %s.", clip.durationSeconds, heard)
    }
}
object Transcribers {
    fun create(ctx: Context): Transcriber = when (Prefs.mode(ctx)) {
        Prefs.MODE_DEVICE -> OnDeviceTranscriber(ctx)
        else -> MockTranscriber()
    }
}
