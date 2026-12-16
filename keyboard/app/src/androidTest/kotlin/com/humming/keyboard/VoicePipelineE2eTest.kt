/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package com.humming.keyboard

import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Emulator E2E voice pipeline test using an injected 16 kHz mono 16-bit PCM WAV fixture (bypassing `-noaudio`
 * missing emulator mic hardware). Exercises silence rejection, real Parakeet Fast transcription via
 * [DictationPipeline.run], text cleanup, and captures post-decode process PSS memory.
 */
@RunWith(AndroidJUnit4::class)
class VoicePipelineE2eTest {
    @Test
    fun injectedWavVoicePipelineAndSilenceGate() {
        val args = InstrumentationRegistry.getArguments()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val model = VoiceModels.FAST
        val enabled = args.getString("humming.voiceE2e") == "true" || ModelStore.ready(ctx, model)
        assumeTrue("run with -e humming.voiceE2e true or pre-downloaded Fast model", enabled)

        ensureFastModelReady(ctx, model)
        Prefs.setMode(ctx, Prefs.MODE_DEVICE)

        // 1. Silence gate: 1.0 s of zeroed PCM must be rejected without invoking STT.
        val silence = AudioClip(ByteArray(SAMPLE_RATE * 2), SAMPLE_RATE)
        val silentResult = DictationPipeline.run(ctx, silence)
        assertEquals("", silentResult.text)
        assertEquals("no speech heard", silentResult.skippedReason)

        // 2. Real WAV fixture injected into app filesDir (or optional test-arg path) by emulator_run.sh.
        val appFixture = File(ctx.filesDir, "ci/voice_fixture.wav")
        val fixturePath = args.getString("humming.voiceFixture")
            ?: if (appFixture.isFile && appFixture.length() > WAV_HEADER) appFixture.absolutePath else DEFAULT_FIXTURE
        val fixtureFile = File(fixturePath)
        assertTrue(
            "voice fixture missing or unreadable at $fixturePath (len=${fixtureFile.length()})",
            fixtureFile.isFile && fixtureFile.length() > WAV_HEADER,
        )
        val clip = readPcm16MonoWav(fixtureFile.readBytes())
        assertTrue("fixture duration >= 0.5 s", clip.durationSeconds >= 0.5)

        val t0 = SystemClock.elapsedRealtime()
        val result = DictationPipeline.run(ctx, clip)
        val wallMs = SystemClock.elapsedRealtime() - t0

        assertNull("pipeline skipped unexpectedly: ${result.skippedReason}", result.skippedReason)
        assertTrue("cleaned transcript must be non-blank", result.text.isNotBlank())
        assertTrue("raw transcript must have at least 2 words: '${result.raw}'", result.raw.split(' ').size >= 2)

        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        val out = JSONObject()
            .put("model", model.id)
            .put("fixture_path", fixturePath)
            .put("fixture_duration_s", clip.durationSeconds)
            .put("decode_ms", result.ms)
            .put("wall_ms", wallMs)
            .put("raw", result.raw)
            .put("cleaned", result.text)
            .put("pss_kb", memInfo.totalPss)
            .put("silence_rejected", silentResult.skippedReason == "no speech heard")
        File(ctx.filesDir, "ci").apply { mkdirs() }.resolve("voice_e2e.json").writeText(out.toString(2))
        android.util.Log.i("HUMMING", "HUMMING_VOICE_E2E $out")
    }

    private fun ensureFastModelReady(ctx: android.content.Context, model: VoiceModel) {
        var attempt = 0
        while (!ModelStore.ready(ctx, model)) {
            attempt++
            try {
                ModelStore.download(ctx, model) { _, _ -> }
            } catch (e: java.io.IOException) {
                if (attempt >= DOWNLOAD_ATTEMPTS) throw e
                SystemClock.sleep(RETRY_PAUSE_MS * attempt)
            }
        }
    }

    private fun readPcm16MonoWav(bytes: ByteArray): AudioClip {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        require(riff == "RIFF" && wave == "WAVE") { "invalid WAV header" }
        var pos = 12
        var sampleRate = SAMPLE_RATE
        var pcm: ByteArray? = null
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buf.getInt(pos + 4)
            val dataStart = pos + 8
            if (id == "fmt " && size >= 16 && dataStart + 16 <= bytes.size) {
                sampleRate = buf.getInt(dataStart + 4)
            } else if (id == "data" && size > 0 && dataStart + size <= bytes.size) {
                pcm = bytes.copyOfRange(dataStart, dataStart + size)
                break
            }
            pos = dataStart + size + (size and 1)
        }
        return AudioClip(requireNotNull(pcm) { "WAV missing data chunk" }, sampleRate)
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val WAV_HEADER = 44
        const val DOWNLOAD_ATTEMPTS = 3
        const val RETRY_PAUSE_MS = 5_000L
        const val DEFAULT_FIXTURE = "/data/local/tmp/humming/voice_fixture.wav"
    }
}
