/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package com.humming.keyboard

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Debug
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

/**
 * Opt-in, fixture-only gate for the Android JNI. Sherpa names its local streaming API "OnlineRecognizer";
 * this test uses pinned app-private files through the CPU provider, with the device disconnected.
 */
@RunWith(AndroidJUnit4::class)
class BanglaOfflinePrototypeTest {
    private val targetContext get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun requireOptInAndOfflineDevice() {
        assumeTrue(
            "Run explicitly with -e humming.banglaOffline true",
            InstrumentationRegistry.getArguments().getString("humming.banglaOffline") == "true",
        )
        assertNoNetwork()
    }

    @Test
    fun pinnedBanglaTransducerDecodesOfflineAndCommitsExactlyOnce() {
        val directory = targetContext.filesDir.resolve(BanglaPrototypeInput.DIRECTORY)
        val config = modelConfig(directory)
        val samples = BanglaPrototypeInput.readFixture(directory)
        val started = SystemClock.elapsedRealtime()
        val recognizer = OnlineRecognizer(config = config)
        val loaded = SystemClock.elapsedRealtime()
        val out = try {
            decode(recognizer, samples).also {
                val mem = Debug.MemoryInfo()
                Debug.getMemoryInfo(mem)
                Log.i(
                    "HUMMING",
                    "BANGLA_OFFLINE_PROTOTYPE loadMs=${loaded - started} " +
                        "decodeMs=${SystemClock.elapsedRealtime() - loaded} pssKb=${mem.totalPss}",
                )
            }
        } finally {
            recognizer.release()
        }
        assertNoNetwork()

        val bengaliLetters = out.count { it in '\u0980'..'\u09ff' && it.isLetter() }
        assertTrue(
            "Native recognition must output meaningful Bengali-script text",
            bengaliLetters >= MIN_BENGALI_LETTERS,
        )

        val field = RecordingField()
        val original = DictationOutput.Target(packageName = "test.editor", fieldId = 1, generation = 1)
        val output = DictationOutput(field, {}, target = original)
        output.onStop()
        assertTrue(output.onFinal(out))
        assertFalse(output.onFinal(out))
        assertEquals(listOf(out), field.commits)

        val movedField = RecordingField()
        val moved = DictationOutput(movedField, {}, target = original) { original.copy(generation = 2) }
        moved.onStop()
        assertFalse(moved.onFinal(out))
        assertTrue("A change of editor generation must prevent any insertion", movedField.commits.isEmpty())
    }

    @Test
    fun missingOrCorruptPinnedInputIsRejectedBeforeNativeLoad() {
        val empty = Files.createTempDirectory(targetContext.cacheDir.toPath(), "bangla-prototype-").toFile()
        try {
            val missing = assertThrows(IllegalArgumentException::class.java) { modelConfig(empty) }
            assertTrue(missing.message.orEmpty().contains("Missing staged Bangla prototype file"))
            empty.resolve(
                BanglaPrototypeInput.tokens.name,
            ).writeBytes(ByteArray(BanglaPrototypeInput.tokens.size.toInt()))
            val corrupt =
                assertThrows(IllegalArgumentException::class.java) { BanglaPrototypeInput.tokens.resolve(empty) }
            assertTrue(corrupt.message.orEmpty().contains("Wrong SHA-256"))
        } finally {
            empty.deleteRecursively()
        }
    }

    @Suppress("DEPRECATION") // Here inspect secondary networks as well as Android's default route.
    private fun assertNoNetwork() {
        val ctx = targetContext
        val connectivity = requireNotNull(ctx.getSystemService(ConnectivityManager::class.java))
        assertEquals(
            "Enable airplane mode for the disconnected test",
            1,
            Settings.Global.getInt(
                ctx.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0,
            ),
        )
        assertFalse(
            "Disable Wi-Fi and mobile data; an Internet-capable Android network is present",
            connectivity.allNetworks.any {
                connectivity.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ==
                    true
            },
        )
    }

    private fun modelConfig(directory: File): OnlineRecognizerConfig = OnlineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = BanglaPrototypeInput.SAMPLE_RATE, featureDim = FEATURE_DIM),
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = BanglaPrototypeInput.encoder.resolve(directory).absolutePath,
                decoder = BanglaPrototypeInput.decoder.resolve(directory).absolutePath,
                joiner = BanglaPrototypeInput.joiner.resolve(directory).absolutePath,
            ),
            tokens = BanglaPrototypeInput.tokens.resolve(directory).absolutePath,
            numThreads = CPU_THREADS,
            provider = "cpu",
            modelType = "zipformer2",
        ),
        enableEndpoint = false,
        decodingMethod = "greedy_search",
    )

    private fun decode(recognizer: OnlineRecognizer, samples: FloatArray): String {
        val stream = recognizer.createStream()
        try {
            for (start in samples.indices step BATCH_SAMPLES) {
                val end = minOf(start + BATCH_SAMPLES, samples.size)
                stream.acceptWaveform(samples.copyOfRange(start, end), BanglaPrototypeInput.SAMPLE_RATE)
                drain(recognizer, stream)
            }
            stream.acceptWaveform(FloatArray(TAIL_SAMPLES), BanglaPrototypeInput.SAMPLE_RATE)
            stream.inputFinished()
            drain(recognizer, stream)
            return recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    private fun drain(recognizer: OnlineRecognizer, stream: OnlineStream) {
        while (recognizer.isReady(stream)) recognizer.decode(stream)
    }

    private class RecordingField : DictationOutput.Field {
        val commits = mutableListOf<String>()

        override fun setComposing(text: String) = true

        override fun commitFinal(text: String, replacesDraft: Boolean): Boolean = commits.add(text)

        override fun clearComposing() = Unit
    }

    private companion object {
        const val FEATURE_DIM = 80
        const val CPU_THREADS = 2
        const val BATCH_SAMPLES = BanglaPrototypeInput.SAMPLE_RATE / 10
        const val TAIL_SAMPLES = BATCH_SAMPLES * 4
        const val MIN_BENGALI_LETTERS = 10
    }
}
