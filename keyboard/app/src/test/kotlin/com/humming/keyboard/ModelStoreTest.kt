package com.humming.keyboard

import android.app.Application
import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Humming 1.7.1: model management ([ModelStore]) end to end against a minimal HTTP server on 127.0.0.1: download,
 * resume, SHA-256 check, unpacking only the files the engine needs, delete. The archive is built here, a few bytes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ModelStoreTest {
    private val ctx: Context = RuntimeEnvironment.getApplication()
    private lateinit var server: ServerSocket
    private val requests: MutableList<String?> = java.util.Collections.synchronizedList(mutableListOf())
    private val pathResponses: MutableMap<String, Pair<Int, ByteArray>> = java.util.concurrent.ConcurrentHashMap()

    @Volatile private var honourRange = true
    private val archive = tarBz2(
        "test-model/model.int8.onnx" to ByteArray(4096) { (it % 251).toByte() },
        "test-model/tokens.txt" to "a 0\nb 1\n".toByteArray(),
        "test-model/test_wavs/0.wav" to ByteArray(64),
        "test-model/../../escaped.txt" to "x".toByteArray(),
    )

    @Before fun startServer() {
        // A plain socket server: unit tests compile against android.jar, which has no com.sun.net.httpserver.
        server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (true) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                // A client that hangs up early must not stop the server for the rest of the test.
                runCatching {
                    client.use { serve(it.getInputStream().bufferedReader(Charsets.ISO_8859_1), it.getOutputStream()) }
                }
            }
        }
    }

    @After fun stopServer() = server.close()

    /** One GET for archive or direct file path; honours "Range: bytes=N-" with 206 unless [honourRange] is off. */
    private fun serve(request: java.io.BufferedReader, out: java.io.OutputStream) {
        val headerLines = generateSequence { request.readLine() }.takeWhile { it.isNotEmpty() }.toList()
        val path = headerLines.firstOrNull()?.split(' ')?.getOrNull(1) ?: "/m.tar.bz2"
        val range = headerLines
            .lastOrNull { it.startsWith("Range:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()
        requests += range
        val custom = pathResponses[path]
        if (custom != null && custom.first != 200) {
            val head = "HTTP/1.1 ${custom.first} Error\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            return
        }
        val payload = custom?.second ?: archive
        val parsedRange = range?.takeIf { honourRange }?.removePrefix("bytes=")?.split('-')
        val from = parsedRange?.getOrNull(0)?.toIntOrNull() ?: 0
        val toExclusive = parsedRange?.getOrNull(1)?.toIntOrNull()?.plus(1)?.coerceAtMost(payload.size) ?: payload.size
        val body = payload.copyOfRange(from.coerceAtMost(payload.size), toExclusive)
        val isPartial = range != null && honourRange && (from > 0 || toExclusive < payload.size)
        val head = buildString {
            append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            if (isPartial) append("Content-Range: bytes $from-${toExclusive - 1}/${payload.size}\r\n")
            append("Content-Length: ${body.size}\r\nConnection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    private fun model(sha: String = sha256(archive), files: List<String> = listOf("model.int8.onnx", "tokens.txt")) =
        VoiceModel(
            id = "test", label = "Test", blurb = "", url = "http://127.0.0.1:${server.localPort}/m.tar.bz2",
            downloadBytes = archive.size.toLong(), sha256 = sha, dirName = "test-model", files = files,
            diskBytes = 0, ramMb = 0, minRamMb = 0, kind = VoiceModel.Kind.NEMO_CTC, werPct = 0.0,
        )

    private fun part(m: VoiceModel) = File(ModelStore.root(ctx), "${m.id}.tar.bz2.part")

    @Test fun downloadVerifiesAndUnpacksOnlyTheModelFiles() {
        val m = model()
        assertFalse(ModelStore.ready(ctx, m))
        val progress = mutableListOf<Int>()
        ModelStore.download(ctx, m) { pct, _ -> progress += pct }
        assertTrue(ModelStore.ready(ctx, m))
        val dir = ModelStore.dir(ctx, m)
        assertEquals(setOf("model.int8.onnx", "tokens.txt", ".verified"), dir.list()!!.toSet())
        assertEquals(m.sha256, File(dir, ".verified").readText())
        assertEquals("a 0\nb 1\n", File(dir, "tokens.txt").readText())
        assertFalse("archive entries never leave the model directory", File(ctx.filesDir, "escaped.txt").exists())
        assertFalse(File(ctx.filesDir.parentFile, "escaped.txt").exists())
        assertFalse("archive deleted after unpacking", part(m).exists())
        assertEquals(100, progress.last())
        assertTrue("progress never goes back", progress.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(dir.listFiles()!!.sumOf { it.length() }, ModelStore.bytesOnDisk(ctx, m))
    }

    @Test fun aChecksumMismatchKeepsNothing() {
        val m = model(sha = "0".repeat(64))
        try {
            ModelStore.download(ctx, m) { _, _ -> }
            fail("expected a checksum error")
        } catch (e: IOException) {
            assertEquals("model checksum mismatch", e.message)
        }
        assertFalse(ModelStore.ready(ctx, m))
        assertFalse(part(m).exists())
        assertFalse(File(ModelStore.dir(ctx, m), ".verified").exists())
    }

    @Test fun anInterruptedDownloadResumesWithARangeRequest() {
        val m = model()
        ModelStore.root(ctx).mkdirs()
        part(m).writeBytes(archive.copyOfRange(0, 100))
        ModelStore.download(ctx, m) { _, _ -> }
        assertEquals(listOf<String?>("bytes=100-"), requests)
        assertTrue(ModelStore.ready(ctx, m))
    }

    @Test fun aServerThatIgnoresRangeRestartsFromTheBeginning() {
        honourRange = false
        val m = model()
        ModelStore.root(ctx).mkdirs()
        part(m).writeBytes(ByteArray(100) { 7 }) // not even the right bytes: the full 200 response replaces them
        ModelStore.download(ctx, m) { _, _ -> }
        assertTrue(ModelStore.ready(ctx, m))
    }

    @Test fun aPartialFileLargerThanTheModelIsDiscarded() {
        val m = model()
        ModelStore.root(ctx).mkdirs()
        part(m).writeBytes(ByteArray(archive.size + 10))
        ModelStore.download(ctx, m) { _, _ -> }
        assertEquals(listOf<String?>(null), requests)
        assertTrue(ModelStore.ready(ctx, m))
    }

    @Test fun anArchiveMissingARequiredFileIsRejected() {
        val m = model(files = listOf("model.int8.onnx", "tokens.txt", "joiner.int8.onnx"))
        try {
            ModelStore.download(ctx, m) { _, _ -> }
            fail("expected a missing-files error")
        } catch (e: IOException) {
            assertEquals("model archive is missing files", e.message)
        }
        assertFalse(ModelStore.ready(ctx, m))
    }

    @Test fun readyNeedsTheVerifiedMarkerAndEveryFile() {
        val m = model()
        ModelStore.download(ctx, m) { _, _ -> }
        File(ModelStore.dir(ctx, m), "tokens.txt").writeText("")
        assertFalse("an empty file is not ready", ModelStore.ready(ctx, m))
        ModelStore.download(ctx, m) { _, _ -> }
        File(ModelStore.dir(ctx, m), ".verified").delete()
        assertFalse("no marker, not ready", ModelStore.ready(ctx, m))
    }

    @Test fun deleteRemovesTheModelAndAnyPartialDownload() {
        val m = model()
        ModelStore.download(ctx, m) { _, _ -> }
        part(m).writeBytes(ByteArray(10))
        assertTrue(ModelStore.delete(ctx, m))
        assertFalse(ModelStore.ready(ctx, m))
        assertFalse(ModelStore.dir(ctx, m).exists())
        assertFalse(part(m).exists())
        assertEquals(0L, ModelStore.bytesOnDisk(ctx, m))
    }

    @Test fun directFilesDownloadInParallelAndVerifyWithoutUnpacking() {
        val encoder = ByteArray(16_384) { (it * 7 % 251).toByte() }
        val tokens = "a 0\nb 1\n".toByteArray()
        pathResponses["/encoder.bin"] = 200 to encoder
        pathResponses["/tokens.txt"] = 200 to tokens
        val base = "http://127.0.0.1:${server.localPort}"
        val m = model().copy(
            directFiles = listOf(
                ModelFile("model.int8.onnx", "$base/encoder.bin", encoder.size.toLong(), sha256(encoder)),
                ModelFile("tokens.txt", "$base/tokens.txt", tokens.size.toLong(), sha256(tokens)),
            ),
            diskBytes = (encoder.size + tokens.size).toLong(),
        )
        val prevMin = DirectModelOps.parallelMinBytes
        DirectModelOps.parallelMinBytes = 1024L
        try {
            val stages = mutableListOf<String>()
            val progress = mutableListOf<Int>()
            ModelStore.download(ctx, m) { pct, _, stage ->
                progress += pct
                stages += stage
            }
            assertTrue(ModelStore.ready(ctx, m))
            assertFalse("direct download skips unpacking", "unpacking" in stages)
            assertEquals(100, progress.last())
            assertTrue("progress never goes back", progress.zipWithNext().all { (a, b) -> b >= a })
            assertTrue("used parallel ranged requests", requests.count { it != null && it.contains("-") } >= 4)
            assertFalse(File(ModelStore.root(ctx), "${m.dirName}.staging").exists())
            assertEquals(encoder.toList(), File(ModelStore.dir(ctx, m), "model.int8.onnx").readBytes().toList())
            assertEquals("a 0\nb 1\n", File(ModelStore.dir(ctx, m), "tokens.txt").readText())
        } finally {
            DirectModelOps.parallelMinBytes = prevMin
        }
    }

    @Test fun directFilesFallsBackToArchiveWhenDirectHostFails() {
        val base = "http://127.0.0.1:${server.localPort}"
        pathResponses["/fail-encoder.bin"] = 503 to ByteArray(0)
        val m = model().copy(
            directFiles = listOf(
                ModelFile("model.int8.onnx", "$base/fail-encoder.bin", 4096L, "0".repeat(64)),
                ModelFile("tokens.txt", "$base/tokens.txt", 8L, "0".repeat(64)),
            ),
        )
        ModelStore.download(ctx, m) { _, _ -> }
        assertTrue(ModelStore.ready(ctx, m))
        assertEquals("a 0\nb 1\n", File(ModelStore.dir(ctx, m), "tokens.txt").readText())
    }

    @Test fun legacyWhisperFilesAreDroppedAndNothingElse() {
        val root = ModelStore.root(ctx).apply { mkdirs() }
        File(root, "ggml-base.en.bin").writeBytes(ByteArray(8))
        File(root, "keep.txt").writeText("x")
        ModelStore.dropLegacy(ctx)
        assertEquals(listOf("keep.txt"), root.list()!!.toList())
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") {
        "%02x".format(it)
    }

    private fun tarBz2(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(bytes)).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            for ((name, data) in entries) {
                tar.putArchiveEntry(TarArchiveEntry(name, true).apply { size = data.size.toLong() })
                tar.write(data)
                tar.closeArchiveEntry()
            }
        }
        return bytes.toByteArray()
    }
}
