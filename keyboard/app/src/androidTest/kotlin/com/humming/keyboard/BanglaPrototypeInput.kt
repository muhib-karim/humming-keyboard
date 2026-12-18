/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package com.humming.keyboard

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Test APK only: one version of the bundled Vosk test utterance and CPU transducer. No downloader or fallback. */
internal object BanglaPrototypeInput {
    const val DIRECTORY = "ci/bangla-prototype"
    const val SAMPLE_RATE = 16_000
    const val MAX_SECONDS = 30
    private const val BYTES_PER_SAMPLE = 2
    private const val PCM_FORMAT = 1
    private const val WAV_MIN_BYTES = 44
    private const val WAV_HEADER_BYTES = 12
    private const val CHUNK_HEADER_BYTES = 8
    private const val FMT_CHUNK_BYTES = 16
    private const val MAX_FIXTURE_BYTES = SAMPLE_RATE * MAX_SECONDS * BYTES_PER_SAMPLE + 4096
    private const val MODEL_RECEIPT_BYTES = 16 * 1024

    data class PinnedFile(val name: String, val size: Long, val sha256: String) {
        fun resolve(directory: File): File {
            val file = directory.resolve(name)
            require(file.isFile) { "Missing staged Bangla prototype file: $name" }
            require(file.length() == size) { "Unexpected Bangla prototype file size: $name" }

            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(MODEL_RECEIPT_BYTES)
                var remaining = size
                while (remaining > 0) {
                    val read = input.read(buf, 0, minOf(remaining, buf.size.toLong()).toInt())
                    require(read > 0) { "Incomplete Bangla prototype file: $name" }
                    digest.update(buf, 0, read)
                    remaining -= read
                }
                require(input.read() == -1) { "Unexpected bytes in Bangla prototype file: $name" }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(actual == sha256) { "Wrong SHA-256 for Bangla prototype file: $name" }
            return file
        }
    }

    val encoder =
        PinnedFile("encoder.onnx", 90_994_145, "779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516")
    val decoder =
        PinnedFile("decoder.onnx", 2_093_080, "fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4")
    val joiner =
        PinnedFile("joiner.onnx", 1_026_462, "1df7319f4f9c36d7130cacaf629e1d52e904070e7a14bca9d4f209edeb162da6")
    val tokens = PinnedFile("tokens.txt", 6_252, "6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1")
    val fixture = PinnedFile("bangla.wav", 223_732, "db02c9e036f842a7125d953870022846963d95a7ed03f98b629f336e5b18c666")

    fun readFixture(directory: File): FloatArray = decodePcmWav(fixture.resolve(directory).readBytes())

    fun decodePcmWav(bytes: ByteArray): FloatArray {
        require(bytes.size in WAV_MIN_BYTES..MAX_FIXTURE_BYTES) { "Bangla fixture WAV outside allowed size" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.hasTag(0, "RIFF") && bytes.hasTag(8, "WAVE")) { "Bangla fixture is not a RIFF WAVE file" }
        require(buf.getInt(4) == bytes.size - CHUNK_HEADER_BYTES) { "Incorrect RIFF length in Bangla fixture" }

        var cursor = WAV_HEADER_BYTES
        var validFormat = false
        while (cursor <= bytes.size - CHUNK_HEADER_BYTES) {
            val size = buf.getInt(cursor + 4)
            val start = cursor + CHUNK_HEADER_BYTES
            require(size >= 0 && size <= bytes.size - start) { "Invalid chunk length in Bangla fixture" }
            if (bytes.hasTag(cursor, "fmt ")) {
                require(!validFormat && size >= FMT_CHUNK_BYTES)
                require(buf.getShort(start).toInt() == PCM_FORMAT && buf.getShort(start + 2).toInt() == 1)
                require(buf.getInt(start + 4) == SAMPLE_RATE && buf.getShort(start + 14).toInt() == 16) {
                    "Bangla fixture must be 16 kHz mono 16-bit PCM"
                }
                validFormat = true
            } else if (bytes.hasTag(cursor, "data")) {
                require(validFormat && size % BYTES_PER_SAMPLE == 0)
                val samples = size / BYTES_PER_SAMPLE
                require(samples in 1..(SAMPLE_RATE * MAX_SECONDS)) { "Bangla fixture audio outside allowed duration" }
                return FloatArray(samples) { buf.getShort(start + it * BYTES_PER_SAMPLE) / 32768f }
            }
            cursor = start + size + (size and 1)
        }
        error("Bangla fixture WAV has no audio data")
    }

    private fun ByteArray.hasTag(offset: Int, tag: String): Boolean =
        tag.indices.all { this[offset + it].toInt() == tag[it].code }
}
