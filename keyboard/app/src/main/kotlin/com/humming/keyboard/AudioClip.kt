package com.humming.keyboard

import kotlin.math.abs
import kotlin.math.log10

/** 16-bit little-endian mono PCM plus its sample rate. */
class AudioClip(val pcm16le: ByteArray, val sampleRate: Int) {
    val sampleCount: Int get() = pcm16le.size / 2
    val durationSeconds: Double get() = sampleCount / sampleRate.toDouble()
    fun sample(i: Int): Int = (pcm16le[2 * i + 1].toInt() shl 8) or (pcm16le[2 * i].toInt() and 0xFF)
    fun toFloat32(): FloatArray = FloatArray(sampleCount) { sample(it) / 32768f }
    fun toWav(): ByteArray = Wav.wrap(pcm16le, sampleRate)
    fun peakDbfs(): Double {
        var peak = 0
        for (i in 0 until sampleCount) peak = maxOf(peak, abs(sample(i)))
        return if (peak == 0) -120.0 else 20 * log10(peak / 32768.0)
    }
}
