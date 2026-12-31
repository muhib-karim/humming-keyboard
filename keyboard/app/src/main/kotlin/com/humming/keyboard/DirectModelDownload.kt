package com.humming.keyboard

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

private const val DIRECT_STREAM_BUF = 256 * 1024
private const val DIRECT_STORAGE_MARGIN_BYTES = 32_000_000L
private const val DIRECT_CONNECT_TIMEOUT_MS = 15_000
private const val DIRECT_READ_TIMEOUT_MS = 30_000
private const val MAX_REDIRECTS = 8
private const val HTTP_OK_FIRST = 200
private const val HTTP_OK_LAST = 299
private const val HTTP_PARTIAL_CONTENT = 206
private const val HTTP_MOVED_PERM = 301
private const val HTTP_FOUND = 302
private const val HTTP_SEE_OTHER = 303
private const val HTTP_TEMP_REDIRECT = 307
private const val HTTP_PERM_REDIRECT = 308
private const val PARALLEL_STREAMS = 4
private const val DEFAULT_PARALLEL_MIN_BYTES = 8L * 1024 * 1024
private const val CHUNK_PERSIST_INTERVAL_BYTES = 1024L * 1024L
private const val DIRECT_FULL_PCT = 100
private const val VERIFIED_MARKER = ".verified"

internal fun openHttpWithRedirects(url: String, rangeHeader: String? = null): HttpURLConnection {
    var current = url
    var hop = 0
    while (hop <= MAX_REDIRECTS) {
        val conn = URL(current).openConnection() as HttpURLConnection
        conn.connectTimeout = DIRECT_CONNECT_TIMEOUT_MS
        conn.readTimeout = DIRECT_READ_TIMEOUT_MS
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("User-Agent", "Humming-Android")
        if (rangeHeader != null) conn.setRequestProperty("Range", rangeHeader)
        val code = conn.responseCode
        val isRedirect = code == HTTP_MOVED_PERM || code == HTTP_FOUND || code == HTTP_SEE_OTHER ||
            code == HTTP_TEMP_REDIRECT || code == HTTP_PERM_REDIRECT
        if (!isRedirect) return conn
        val location = conn.getHeaderField("Location")
        conn.disconnect()
        if (location.isNullOrBlank()) throw IOException("redirect missing Location header from $current")
        current = URL(URL(current), location).toString()
        hop++
    }
    throw IOException("too many redirects downloading $url")
}

private data class DirectContext(
    val staging: File,
    val totalBytes: Long,
    val downloaded: AtomicLong,
    val lastPct: AtomicInteger,
    val isCancelled: () -> Boolean,
    val progress: (Int, Long, String) -> Unit,
) {
    fun reportDownloading(bytes: Long) {
        val pct = ModelPolicy.directStagePercent("downloading", bytes, totalBytes)
        var prev = lastPct.get()
        while (pct > prev) {
            if (lastPct.compareAndSet(prev, pct)) {
                progress(pct, bytes, "downloading")
                return
            }
            prev = lastPct.get()
        }
    }

    fun reportVerifying(bytes: Long) {
        val pct = ModelPolicy.directStagePercent("verifying", bytes, totalBytes)
        var prev = lastPct.get()
        while (pct > prev) {
            if (lastPct.compareAndSet(prev, pct)) {
                progress(pct, bytes, "verifying")
                return
            }
            prev = lastPct.get()
        }
    }
}

private data class RangeSlice(val index: Int, val start: Long, val end: Long, val done: Long)

private data class ParallelState(
    val file: ModelFile,
    val part: File,
    val chunksFile: File,
    val channel: FileChannel,
    val progressArr: LongArray,
    val failure: AtomicReference<Throwable?>,
    val ctx: DirectContext,
) {
    fun persistChunks() {
        synchronized(progressArr) {
            runCatching { chunksFile.writeText(progressArr.joinToString(",")) }
        }
    }

    fun recordBytes(index: Int, delta: Int, newChunkDone: Long) {
        synchronized(progressArr) {
            progressArr[index] = newChunkDone
        }
        ctx.reportDownloading(ctx.downloaded.addAndGet(delta.toLong()))
    }
}

internal object DirectModelOps {
    @Volatile
    internal var parallelMinBytes: Long = DEFAULT_PARALLEL_MIN_BYTES

    fun downloadDirect(
        modelsRoot: File,
        dest: File,
        model: VoiceModel,
        isCancelled: () -> Boolean,
        progress: (Int, Long, String) -> Unit,
    ) {
        val staging = prepareStaging(modelsRoot, model)
        val totalBytes = model.directFiles.sumOf { it.bytes }
        val initialBytes = computeInitialBytes(staging, model.directFiles)
        val ctx = DirectContext(
            staging = staging,
            totalBytes = totalBytes,
            downloaded = AtomicLong(initialBytes),
            lastPct = AtomicInteger(-1),
            isCancelled = isCancelled,
            progress = progress,
        )
        ctx.reportDownloading(initialBytes)
        for (file in model.directFiles) {
            if (isCancelled()) throw CancellationException("cancelled")
            fetchAndVerifyFile(file, ctx)
        }
        if (model.kind == VoiceModel.Kind.TINYASR) gunzipStaging(staging, model)
        File(staging, VERIFIED_MARKER).writeText(model.sha256)
        dest.deleteRecursively()
        if (!staging.renameTo(dest)) {
            staging.copyRecursively(dest, overwrite = true)
            staging.deleteRecursively()
        }
        progress(DIRECT_FULL_PCT, totalBytes, "ready")
    }

    /** TinyASR packs and their VAD are downloaded gzipped; the engine reads the uncompressed files. */
    private fun gunzipStaging(staging: File, model: VoiceModel) {
        for (file in model.directFiles) {
            if (!file.name.endsWith(".gz")) continue
            val src = File(staging, file.name)
            val dst = File(staging, file.name.removeSuffix(".gz"))
            GZIPInputStream(src.inputStream()).use { input ->
                FileOutputStream(dst).use { out -> input.copyTo(out, DIRECT_STREAM_BUF) }
            }
            src.delete()
        }
    }

    private fun prepareStaging(modelsRoot: File, model: VoiceModel): File {
        val needed = if (model.kind == VoiceModel.Kind.TINYASR) {
            model.diskBytes + model.transferBytes
        } else {
            model.diskBytes
        }
        if (!ModelPolicy.hasEnoughStorage(modelsRoot.usableSpace, needed + DIRECT_STORAGE_MARGIN_BYTES)) {
            val need = VoiceModels.formatBytes(model.diskBytes)
            throw NonRetryableDownloadException("not enough free storage ($need needed)")
        }
        val staging = File(modelsRoot, "${model.dirName}.staging")
        if (!staging.exists() && !staging.mkdirs()) {
            throw NonRetryableDownloadException("could not create staging folder")
        }
        return staging
    }

    private fun computeInitialBytes(staging: File, files: List<ModelFile>): Long {
        var total = 0L
        for (file in files) {
            val target = ModelPolicy.outputFile(staging, file.name)
            val part = File(staging, "${file.name}.part")
            val chunksFile = File(staging, "${file.name}.chunks")
            total += when {
                target.isFile && target.length() == file.bytes -> file.bytes
                chunksFile.isFile && part.isFile && part.length() == file.bytes ->
                    readChunks(chunksFile, file.bytes).sum()
                part.isFile && part.length() <= file.bytes -> part.length()
                else -> 0L
            }
        }
        return total
    }

    private fun fetchAndVerifyFile(file: ModelFile, ctx: DirectContext) {
        val target = ModelPolicy.outputFile(ctx.staging, file.name)
        if (target.isFile && target.length() == file.bytes && sha256File(target, ctx.isCancelled) == file.sha256) {
            return
        }
        val part = File(ctx.staging, "${file.name}.part")
        val chunksFile = File(ctx.staging, "${file.name}.chunks")
        if (target.exists()) {
            target.delete()
            ctx.downloaded.addAndGet(-file.bytes)
        }
        val useParallel = file.bytes >= parallelMinBytes && PARALLEL_STREAMS > 1
        val parallelOk = useParallel && ParallelRangeFetcher.fetch(file, part, chunksFile, ctx)
        if (!parallelOk) {
            fetchSingleStream(file, part, chunksFile, ctx)
        }
        if (part.length() != file.bytes) {
            part.delete()
            chunksFile.delete()
            throw IOException("incomplete file download for ${file.name} (${part.length()} of ${file.bytes} bytes)")
        }
        if (ctx.downloaded.get() >= ctx.totalBytes) ctx.reportVerifying(ctx.totalBytes)
        if (sha256File(part, ctx.isCancelled) != file.sha256) {
            part.delete()
            chunksFile.delete()
            throw NonRetryableDownloadException("model checksum mismatch")
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        chunksFile.delete()
    }

    private fun fetchSingleStream(file: ModelFile, part: File, chunksFile: File, ctx: DirectContext) {
        chunksFile.delete()
        var existing = if (part.isFile) part.length() else 0L
        if (existing > file.bytes) {
            ctx.downloaded.addAndGet(-existing)
            part.delete()
            existing = 0L
        }
        if (existing == file.bytes) return
        val range = if (existing > 0L) "bytes=$existing-" else null
        val conn = openHttpWithRedirects(file.url, range)
        try {
            val code = conn.responseCode
            if (code !in HTTP_OK_FIRST..HTTP_OK_LAST) {
                throw IOException("model file HTTP $code for ${file.name}")
            }
            val append = existing > 0L && code == HTTP_PARTIAL_CONTENT
            if (!append && existing > 0L) {
                ctx.downloaded.addAndGet(-existing)
                part.delete()
            }
            streamConnectionToFile(conn, part, append, ctx)
        } finally {
            conn.disconnect()
        }
    }

    private fun streamConnectionToFile(conn: HttpURLConnection, part: File, append: Boolean, ctx: DirectContext) {
        conn.inputStream.use { input ->
            FileOutputStream(part, append).use { out ->
                copyWithProgress(input, out, ctx)
            }
        }
    }

    private fun copyWithProgress(input: java.io.InputStream, out: FileOutputStream, ctx: DirectContext) {
        val buf = ByteArray(DIRECT_STREAM_BUF)
        var n = input.read(buf)
        while (n >= 0) {
            if (ctx.isCancelled()) throw CancellationException("cancelled")
            out.write(buf, 0, n)
            ctx.reportDownloading(ctx.downloaded.addAndGet(n.toLong()))
            n = input.read(buf)
        }
    }

    private fun sha256File(file: File, isCancelled: () -> Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(DIRECT_STREAM_BUF)
        file.inputStream().use { input ->
            var n = input.read(buf)
            while (n >= 0) {
                if (isCancelled()) throw CancellationException("cancelled")
                digest.update(buf, 0, n)
                n = input.read(buf)
            }
        }
        return digest.digest().toHex()
    }
}

private fun readChunks(chunksFile: File, fileBytes: Long): LongArray {
    val parsed = runCatching {
        chunksFile.readText().trim().split(',').map { it.trim().toLong() }
    }.getOrNull()
    val valid = parsed != null && parsed.size == PARALLEL_STREAMS && parsed.all { it in 0L..fileBytes }
    return if (valid) parsed!!.toLongArray() else LongArray(PARALLEL_STREAMS)
}

private object ParallelRangeFetcher {
    fun fetch(file: ModelFile, part: File, chunksFile: File, ctx: DirectContext): Boolean {
        val slices = buildSlices(file.bytes, part, chunksFile)
        val progressArr = LongArray(PARALLEL_STREAMS) { slices[it].done }
        val firstPending = slices.firstOrNull { it.start + it.done <= it.end }
        if (firstPending == null) return true
        val probeRange = "bytes=${firstPending.start + firstPending.done}-${firstPending.end}"
        val probeConn = openHttpWithRedirects(file.url, probeRange)
        val supported = probeConn.responseCode == HTTP_PARTIAL_CONTENT
        if (!supported) {
            probeConn.disconnect()
            val reset = progressArr.sum()
            if (reset > 0L) ctx.downloaded.addAndGet(-reset)
            part.delete()
            chunksFile.delete()
        } else {
            RandomAccessFile(part, "rw").use { raf ->
                if (raf.length() != file.bytes) raf.setLength(file.bytes)
                val state = ParallelState(file, part, chunksFile, raf.channel, progressArr, AtomicReference(null), ctx)
                runWorkers(slices, firstPending.index, probeConn, state)
            }
        }
        return supported
    }

    private fun buildSlices(fileBytes: Long, part: File, chunksFile: File): List<RangeSlice> {
        val haveValidPart = chunksFile.isFile && part.isFile && part.length() == fileBytes
        val saved = if (haveValidPart) readChunks(chunksFile, fileBytes) else LongArray(PARALLEL_STREAMS)
        val chunkSize = (fileBytes + PARALLEL_STREAMS - 1) / PARALLEL_STREAMS
        return List(PARALLEL_STREAMS) { idx ->
            val start = idx * chunkSize
            val end = ((idx + 1) * chunkSize - 1).coerceAtMost(fileBytes - 1)
            val maxLen = (end - start + 1).coerceAtLeast(0L)
            RangeSlice(idx, start, end, saved[idx].coerceIn(0L, maxLen))
        }
    }

    private fun runWorkers(
        slices: List<RangeSlice>,
        probeIndex: Int,
        probeConn: HttpURLConnection,
        state: ParallelState,
    ) {
        val pool = Executors.newFixedThreadPool(PARALLEL_STREAMS)
        try {
            val futures = slices.map { slice ->
                pool.submit {
                    val conn = if (slice.index == probeIndex) probeConn else null
                    downloadSlice(slice, conn, state)
                }
            }
            futures.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        state.failure.get()?.let { err -> throw toWorkerException(err) }
    }

    private fun toWorkerException(err: Throwable): Throwable = when (err) {
        is CancellationException, is IOException -> err
        else -> IOException(err.message ?: "parallel download failed", err)
    }

    private fun downloadSlice(slice: RangeSlice, existingConn: HttpURLConnection?, state: ParallelState) {
        var done = slice.done
        if (slice.start + done > slice.end) {
            existingConn?.disconnect()
            return
        }
        val conn = existingConn ?: openHttpWithRedirects(state.file.url, "bytes=${slice.start + done}-${slice.end}")
        try {
            if (existingConn == null && conn.responseCode != HTTP_PARTIAL_CONTENT) {
                throw IOException("server refused parallel range HTTP ${conn.responseCode}")
            }
            copySliceBody(slice, conn, done, state)
        } catch (e: CancellationException) {
            state.failure.compareAndSet(null, e)
        } catch (e: IOException) {
            state.failure.compareAndSet(null, e)
        } finally {
            state.persistChunks()
            conn.disconnect()
        }
    }

    private fun copySliceBody(slice: RangeSlice, conn: HttpURLConnection, startDone: Long, state: ParallelState) {
        var done = startDone
        var sincePersist = 0L
        val buf = ByteArray(DIRECT_STREAM_BUF)
        val expectedLen = slice.end - slice.start + 1
        conn.inputStream.use { input ->
            var n = input.read(buf)
            while (n >= 0) {
                if (state.ctx.isCancelled()) throw CancellationException("cancelled")
                if (state.failure.get() != null) return
                val allowed = (expectedLen - done).coerceAtMost(n.toLong()).toInt()
                if (allowed <= 0) break
                writeAtOffset(state.channel, buf, allowed, slice.start + done)
                done += allowed
                sincePersist += allowed
                state.recordBytes(slice.index, allowed, done)
                if (sincePersist >= CHUNK_PERSIST_INTERVAL_BYTES) {
                    sincePersist = 0L
                    state.persistChunks()
                }
                n = input.read(buf)
            }
        }
    }

    private fun writeAtOffset(channel: FileChannel, buf: ByteArray, length: Int, startPos: Long) {
        val bb = ByteBuffer.wrap(buf, 0, length)
        var pos = startPos
        while (bb.hasRemaining()) {
            pos += channel.write(bb, pos)
        }
    }
}
