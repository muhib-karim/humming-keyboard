/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** Opt-in synthesized harmonic chimes via AudioTrack (zero assets, silent on vibrate/silent ringer). */
object DictationSounds {
    const val SAMPLE_RATE = 22_050
    const val HEAD_MUTE_MS = 120L

    private const val AMP = 0.16
    private const val TWO_PI = 2.0 * PI
    private const val SHORT_MS = 75
    private const val LONG_MS = 120
    private const val GAP_MS = 28
    private const val ATTACK_FRAC = 0.12
    private const val MAX_SHORT = 32_767.0
    private const val HARMONIC_WEIGHT = 0.22
    private const val START_HZ_A = 523.25
    private const val START_HZ_B = 659.25
    private const val STOP_HZ_A = 587.33
    private const val STOP_HZ_B = 440.0
    private const val DONE_HZ = 783.99
    private const val CANCEL_HZ = 392.0
    private const val ERROR_HZ_A = 329.63
    private const val ERROR_HZ_B = 261.63
    private const val MS_PER_SEC = 1000
    private const val PLAY_MARGIN_MS = 80L

    enum class Cue {
        START,
        STOP,
        DONE,
        CANCEL,
        ERROR,
    }

    fun play(ctx: Context, cue: Cue) {
        val app = ctx.applicationContext
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val shouldPlay = Prefs.soundCues(app) && audio?.ringerMode == AudioManager.RINGER_MODE_NORMAL
        if (shouldPlay) {
            Thread({
                runCatching { playSamples(synthesize(cue)) }
            }, "humming-cue").apply { isDaemon = true }.start()
        }
    }

    internal fun synthesize(cue: Cue, sampleRate: Int = SAMPLE_RATE): ShortArray = when (cue) {
        Cue.START -> concat(
            tone(START_HZ_A, SHORT_MS, sampleRate),
            silence(GAP_MS, sampleRate),
            tone(START_HZ_B, SHORT_MS, sampleRate),
        )
        Cue.STOP -> concat(
            tone(STOP_HZ_A, SHORT_MS, sampleRate),
            silence(GAP_MS, sampleRate),
            tone(STOP_HZ_B, SHORT_MS, sampleRate),
        )
        Cue.DONE -> tone(DONE_HZ, LONG_MS, sampleRate)
        Cue.CANCEL -> tone(CANCEL_HZ, SHORT_MS, sampleRate)
        Cue.ERROR -> concat(
            tone(ERROR_HZ_A, SHORT_MS, sampleRate),
            silence(GAP_MS, sampleRate),
            tone(ERROR_HZ_B, LONG_MS, sampleRate),
        )
    }

    private fun tone(freqHz: Double, durationMs: Int, sampleRate: Int): ShortArray {
        val count = (sampleRate * durationMs) / MS_PER_SEC
        val attack = (count * ATTACK_FRAC).toInt().coerceAtLeast(1)
        return ShortArray(count) { i ->
            val t = i.toDouble() / sampleRate
            val env = if (i < attack) i.toDouble() / attack else 1.0 - (i - attack).toDouble() / (count - attack)
            val wave = sin(TWO_PI * freqHz * t) + HARMONIC_WEIGHT * sin(TWO_PI * freqHz * 2.0 * t)
            (wave * env * AMP * MAX_SHORT).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun silence(durationMs: Int, sampleRate: Int): ShortArray =
        ShortArray((sampleRate * durationMs) / MS_PER_SEC)

    private fun concat(vararg parts: ShortArray): ShortArray {
        val out = ShortArray(parts.sumOf { it.size })
        var offset = 0
        for (p in parts) {
            p.copyInto(out, offset)
            offset += p.size
        }
        return out
    }

    private fun playSamples(samples: ShortArray) {
        val bytes = samples.size * 2
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(samples, 0, samples.size)
            track.play()
            Thread.sleep((samples.size * MS_PER_SEC / SAMPLE_RATE) + PLAY_MARGIN_MS)
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
