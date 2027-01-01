package com.humming.keyboard

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import dev.patrickgold.florisboard.subtypeManager
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

private const val STREAM_BUF = 256 * 1024
private const val PIPE_BUF = 1024 * 1024
private const val STORAGE_MARGIN_BYTES = 32_000_000L
private const val MAX_ATTEMPTS = 4
private const val RETRY_STEP_MS = 3_000L
private const val DOWNLOAD_MAX_PCT = 85
private const val STREAM_UNPACK_MAX_PCT = 96
private const val VERIFY_BASE_PCT = 85
private const val VERIFY_SPAN_PCT = 4
private const val UNPACK_BASE_PCT = 90
private const val UNPACK_SPAN_PCT = 9
private const val DIRECT_DOWNLOAD_MAX_PCT = 98
private const val DIRECT_VERIFY_PCT = 99
private const val FULL_PCT = 100
private const val WAKE_LOCK_TIMEOUT_MS = 15L * 60 * 1000
private const val EXTRA_BODY_SLACK = 1024L * 1024L
private const val HTTP_OK_MIN = 200
private const val HTTP_OK_MAX = 299
private const val HTTP_PARTIAL = 206
private const val HTTP_MOVED_PERM = 301
private const val HTTP_FOUND = 302
private const val HTTP_SEE_OTHER = 303
private const val HTTP_TEMP_REDIRECT = 307
private const val HTTP_PERM_REDIRECT = 308
private const val LOG_PCT_STEP = 10
private const val DIRECT_CONNECT_TIMEOUT_MS = 15_000
private const val DIRECT_READ_TIMEOUT_MS = 30_000
private const val MAX_REDIRECTS = 8
private const val PARALLEL_STREAMS = 4
private const val DEFAULT_PARALLEL_MIN_BYTES = 8L * 1024 * 1024
private const val CHUNK_PERSIST_INTERVAL_BYTES = 1024L * 1024L
private const val VERIFIED_MARKER = ".verified"

internal class NonRetryableDownloadException(message: String) : IOException(message)

/** Pure download policy (ModelPolicyTest). */
object ModelPolicy {
    enum class Decision { ALREADY_THERE, DOWNLOAD, WAIT_FOR_WIFI, OFFLINE }
    fun decide(ready: Boolean, online: Boolean, unmetered: Boolean, wifiOnly: Boolean, userForced: Boolean): Decision =
        when {
            ready -> Decision.ALREADY_THERE
            !online -> Decision.OFFLINE
            userForced -> Decision.DOWNLOAD
            wifiOnly && !unmetered -> Decision.WAIT_FOR_WIFI
            else -> Decision.DOWNLOAD
        }
    fun extractTarget(entryName: String, m: VoiceModel): String? =
        entryName.removePrefix("./").takeUnless { ".." in it }?.removePrefix(m.dirName + "/")?.takeIf { it in m.files }
    fun outputFile(dir: File, rel: String): File {
        val f = File(dir, rel)
        if (!f.toPath().normalize().startsWith(dir.toPath().normalize())) {
            throw IOException("archive entry outside the model directory: $rel")
        }
        return f
    }
    fun checkDownloadLength(actualBytes: Long, expectedBytes: Long): String? = when {
        actualBytes < expectedBytes -> "incomplete model download ($actualBytes of $expectedBytes bytes)"
        actualBytes > expectedBytes -> "model download exceeded expected size ($actualBytes > $expectedBytes bytes)"
        else -> null
    }
    fun stagePercent(stage: String, done: Long, total: Long): Int {
        val safeTotal = total.coerceAtLeast(1L)
        val safeDone = done.coerceIn(0L, safeTotal)
        return when (stage) {
            "downloading" -> (safeDone * DOWNLOAD_MAX_PCT / safeTotal).toInt().coerceIn(0, DOWNLOAD_MAX_PCT)
            "verifying" ->
                VERIFY_BASE_PCT + (safeDone * VERIFY_SPAN_PCT / safeTotal).toInt().coerceIn(0, VERIFY_SPAN_PCT)
            "unpacking" ->
                UNPACK_BASE_PCT + (safeDone * UNPACK_SPAN_PCT / safeTotal).toInt().coerceIn(0, UNPACK_SPAN_PCT)
            "ready" -> FULL_PCT
            else -> 0
        }
    }
    fun directStagePercent(stage: String, done: Long, total: Long): Int {
        val safeTotal = total.coerceAtLeast(1L)
        val safeDone = done.coerceIn(0L, safeTotal)
        return when (stage) {
            "downloading" ->
                (safeDone * DIRECT_DOWNLOAD_MAX_PCT / safeTotal).toInt().coerceIn(0, DIRECT_DOWNLOAD_MAX_PCT)
            "verifying" -> DIRECT_VERIFY_PCT
            "ready" -> FULL_PCT
            else -> 0
        }
    }
    fun hasEnoughStorage(usableBytes: Long, neededBytes: Long): Boolean =
        usableBytes <= 0L || usableBytes >= neededBytes
}

/** The active keyboard subtype's locale, or the device locale when there is no keyboard state yet. */
fun Context.keyboardLocale(): Locale = runCatching {
    applicationContext.subtypeManager().value.activeSubtype.primaryLocale.base
}.getOrDefault(Locale.getDefault())

/** The active keyboard subtype's language code ("bn", "en", …). */
fun Context.keyboardLanguage(): String = keyboardLocale().language.lowercase(Locale.ROOT)

object ModelStore {
    @Volatile private var cachedRamMb: Long = -1L
    fun totalRamMb(ctx: Context): Long {
        if (cachedRamMb > 0L) return cachedRamMb
        val ram = runCatching {
            val mi = ActivityManager.MemoryInfo()
            ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
            mi.totalMem / 1_000_000
        }.getOrDefault(0L)
        if (ram > 0L) cachedRamMb = ram
        return ram
    }

    /**
     * The model to dictate with right now, following the active keyboard's language: a model that cannot recognize
     * that language (for example Parakeet while the Bangla keyboard is up) is replaced by one that can.
     */
    fun current(ctx: Context): VoiceModel {
        val locale = ctx.keyboardLocale()
        val ramMb = totalRamMb(ctx)
        val lang = locale.language
        val saved = Prefs.savedVoiceModel(ctx)
        if (saved == null) {
            return bestInstalledFor(lang, ramMb) { ready(ctx, it) }
                ?: VoiceModels.recommended(ramMb, locale)
        }
        val chosen = VoiceModels.resolve(saved, ramMb, locale)
        return VoiceModels.forLanguage(chosen, lang, ramMb) { ready(ctx, it) }
    }

    fun root(ctx: Context): File = File(ctx.filesDir, "models")
    fun dir(ctx: Context, m: VoiceModel): File = File(root(ctx), m.dirName)
    fun ready(ctx: Context, m: VoiceModel = current(ctx)): Boolean = dir(ctx, m).let { d ->
        File(d, VERIFIED_MARKER).isFile && m.files.all { File(d, it).let { f -> f.isFile && f.length() > 0 } }
    }
    fun bytesOnDisk(ctx: Context, m: VoiceModel): Long {
        val dirBytes = dir(ctx, m).listFiles()?.sumOf { it.length() } ?: 0L
        val stagingBytes = File(root(ctx), "${m.dirName}.staging").listFiles()?.sumOf { it.length() } ?: 0L
        val partBytes = File(root(ctx), "${m.id}.tar.bz2.part").let { if (it.isFile) it.length() else 0L }
        return dirBytes + stagingBytes + partBytes
    }
    fun delete(ctx: Context, m: VoiceModel): Boolean {
        CoreLoader.release()
        File(root(ctx), "${m.id}.tar.bz2.part").delete()
        File(root(ctx), "${m.dirName}.unpacking").deleteRecursively()
        File(root(ctx), "${m.dirName}.staging").deleteRecursively()
        return dir(ctx, m).deleteRecursively()
    }
    fun dropLegacy(ctx: Context) {
        root(ctx).listFiles()?.forEach { if (it.isFile && it.name.startsWith("ggml-")) it.delete() }
    }
    fun download(ctx: Context, m: VoiceModel, progress: (Int, Long) -> Unit) =
        download(ctx, m, { false }) { pct, bytes, _ -> progress(pct, bytes) }
    fun download(
        ctx: Context,
        m: VoiceModel,
        isCancelled: () -> Boolean = { false },
        progress: (Int, Long, String) -> Unit,
    ) {
        val modelsRoot = root(ctx).apply { mkdirs() }
        dropLegacy(ctx)
        val dest = dir(ctx, m)
        if (m.directFiles.isNotEmpty() && tryDirectDownload(modelsRoot, dest, m, isCancelled, progress)) return
        val part = File(modelsRoot, "${m.id}.tar.bz2.part")
        if (part.isFile && part.length() > m.downloadBytes) part.delete()
        val existing = if (part.isFile) part.length() else 0L
        val need = (if (existing >= m.downloadBytes) m.diskBytes else m.downloadBytes + m.diskBytes) +
            STORAGE_MARGIN_BYTES
        if (!ModelPolicy.hasEnoughStorage(modelsRoot.usableSpace, need)) {
            val needed = VoiceModels.formatBytes(m.diskBytes)
            throw NonRetryableDownloadException("not enough free storage ($needed needed)")
        }
        ModelArchiveOps.streamAndUnpack(StreamSpec(part, modelsRoot, dest, m), isCancelled, progress)
    }
}

private fun tryDirectDownload(
    modelsRoot: File,
    dest: File,
    m: VoiceModel,
    isCancelled: () -> Boolean,
    progress: (Int, Long, String) -> Unit,
): Boolean = try {
    DirectModelOps.downloadDirect(modelsRoot, dest, m, isCancelled, progress)
    true
} catch (e: NonRetryableDownloadException) {
    throw e
} catch (e: CancellationException) {
    throw e
} catch (e: IOException) {
    if (m.kind == VoiceModel.Kind.TINYASR) throw e
    android.util.Log.w("HUMMING", "HUMMING_MODEL direct failed (${e.message}), falling back to archive")
    File(modelsRoot, "${m.dirName}.staging").deleteRecursively()
    false
}

private data class StreamSpec(val part: File, val modelsRoot: File, val dest: File, val model: VoiceModel)

private data class PipeContext(
    val spec: StreamSpec,
    val staging: File,
    val unpackDone: AtomicBoolean,
    val consumerError: AtomicReference<Throwable?>,
    val isCancelled: () -> Boolean,
)

private object ModelArchiveOps {
    fun streamAndUnpack(spec: StreamSpec, isCancelled: () -> Boolean, progress: (Int, Long, String) -> Unit) {
        val staging = File(spec.modelsRoot, "${spec.model.dirName}.unpacking")
        staging.deleteRecursively()
        if (!staging.mkdirs()) throw NonRetryableDownloadException("could not create staging folder")
        val pipeCtx = PipeContext(spec, staging, AtomicBoolean(false), AtomicReference(null), isCancelled)
        val pipedIn = PipedInputStream(PIPE_BUF)
        val pipedOut = PipedOutputStream(pipedIn)
        val consumer = startConsumer(pipedIn, pipeCtx)
        var promoted = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val totalRead = feedStream(pipeCtx, pipedOut, digest, progress)
            pipedOut.close()
            consumer.join()
            validateResult(spec, totalRead, digest.digest().toHex(), pipeCtx.consumerError.get())
            promoteStaging(staging, spec.dest, spec.model.sha256)
            promoted = true
            spec.part.delete()
            progress(FULL_PCT, totalRead, "ready")
        } finally {
            runCatching { pipedOut.close() }
            consumer.join()
            runCatching { pipedIn.close() }
            if (!promoted) staging.deleteRecursively()
        }
    }

    private fun startConsumer(pipedIn: PipedInputStream, pipeCtx: PipeContext): Thread = Thread({
        try {
            extractFromPipe(pipedIn, pipeCtx)
        } catch (e: CancellationException) {
            pipeCtx.consumerError.compareAndSet(null, e)
        } catch (e: NonRetryableDownloadException) {
            pipeCtx.consumerError.compareAndSet(null, e)
        } catch (e: OutOfMemoryError) {
            pipeCtx.consumerError.compareAndSet(null, e)
        } catch (e: IOException) {
            pipeCtx.consumerError.compareAndSet(null, e)
        } finally {
            pipeCtx.unpackDone.set(true)
            runCatching { pipedIn.close() }
        }
    }, "humming-unpack").apply {
        isDaemon = true
        start()
    }

    private fun extractFromPipe(pipedIn: PipedInputStream, pipeCtx: PipeContext) {
        val model = pipeCtx.spec.model
        val remaining = model.files.toMutableSet()
        val bz = BZip2CompressorInputStream(BufferedInputStream(pipedIn, STREAM_BUF), true)
        TarArchiveInputStream(bz).use { tar ->
            var entry = tar.nextEntry
            while (entry != null && remaining.isNotEmpty()) {
                if (pipeCtx.isCancelled()) throw CancellationException("cancelled")
                val rel = if (entry.isDirectory) null else ModelPolicy.extractTarget(entry.name, model)
                if (rel != null) {
                    copyTarEntry(tar, pipeCtx.staging, rel, pipeCtx.isCancelled)
                    remaining.remove(rel)
                }
                if (remaining.isNotEmpty()) entry = tar.nextEntry
            }
        }
        val complete = model.files.all { name -> File(pipeCtx.staging, name).let { it.isFile && it.length() > 0 } }
        if (remaining.isNotEmpty() || !complete) {
            throw NonRetryableDownloadException("model archive is missing files")
        }
    }

    private fun copyTarEntry(tar: TarArchiveInputStream, staging: File, rel: String, isCancelled: () -> Boolean) {
        val outFile = ModelPolicy.outputFile(staging, rel)
        val buf = ByteArray(STREAM_BUF)
        BufferedOutputStream(FileOutputStream(outFile), STREAM_BUF).use { out ->
            var n = tar.read(buf)
            while (n >= 0) {
                if (isCancelled()) throw CancellationException("cancelled")
                out.write(buf, 0, n)
                n = tar.read(buf)
            }
        }
    }

    private fun feedStream(
        pipeCtx: PipeContext,
        pipedOut: PipedOutputStream,
        digest: MessageDigest,
        progress: (Int, Long, String) -> Unit,
    ): Long {
        val spec = pipeCtx.spec
        val existing = if (spec.part.isFile) spec.part.length() else 0L
        if (existing >= spec.model.downloadBytes) {
            return streamFilePrefix(spec.part, existing, pipeCtx, pipedOut, digest, progress)
        }
        val range = if (existing > 0L) "bytes=$existing-" else null
        val conn = openHttpWithRedirects(spec.model.url, range)
        try {
            val code = conn.responseCode
            if (code !in HTTP_OK_MIN..HTTP_OK_MAX) throw IOException("model download HTTP $code")
            val append = existing > 0L && code == HTTP_PARTIAL
            val prefixBytes = if (append) {
                streamFilePrefix(spec.part, existing, pipeCtx, pipedOut, digest, progress)
            } else {
                if (existing > 0L) spec.part.delete()
                0L
            }
            return prefixBytes + streamHttpBody(conn, append, prefixBytes, pipeCtx, pipedOut, digest, progress)
        } finally {
            conn.disconnect()
        }
    }

    @Suppress("LongParameterList")
    private fun streamFilePrefix(
        part: File,
        expectedPrefix: Long,
        pipeCtx: PipeContext,
        pipedOut: PipedOutputStream,
        digest: MessageDigest,
        progress: (Int, Long, String) -> Unit,
    ): Long {
        val buf = ByteArray(STREAM_BUF)
        val total = pipeCtx.spec.model.downloadBytes.coerceAtLeast(1L)
        var read = 0L
        var lastPct = -1
        part.inputStream().use { input ->
            var n = input.read(buf)
            while (n >= 0 && read < expectedPrefix) {
                if (pipeCtx.isCancelled()) throw CancellationException("cancelled")
                val take = (expectedPrefix - read).coerceAtMost(n.toLong()).toInt()
                digest.update(buf, 0, take)
                writePipeQuietly(pipedOut, buf, take, pipeCtx.unpackDone)
                read += take
                val pct = (read * STREAM_UNPACK_MAX_PCT / total).toInt().coerceIn(0, STREAM_UNPACK_MAX_PCT)
                if (pct != lastPct) {
                    lastPct = pct
                    progress(pct, read, "unpacking")
                }
                n = if (read < expectedPrefix) input.read(buf) else -1
            }
        }
        return read
    }

    private data class BodyCopyState(
        val baseBytes: Long,
        val maxBody: Long,
        val total: Long,
        val pipeCtx: PipeContext,
        val pipedOut: PipedOutputStream,
        val digest: MessageDigest,
        val progress: (Int, Long, String) -> Unit,
    )

    @Suppress("LongParameterList")
    private fun streamHttpBody(
        conn: HttpURLConnection,
        append: Boolean,
        baseBytes: Long,
        pipeCtx: PipeContext,
        pipedOut: PipedOutputStream,
        digest: MessageDigest,
        progress: (Int, Long, String) -> Unit,
    ): Long {
        val spec = pipeCtx.spec
        val state = BodyCopyState(
            baseBytes = baseBytes,
            maxBody = spec.model.downloadBytes - baseBytes + EXTRA_BODY_SLACK,
            total = spec.model.downloadBytes.coerceAtLeast(1L),
            pipeCtx = pipeCtx,
            pipedOut = pipedOut,
            digest = digest,
            progress = progress,
        )
        return conn.inputStream.use { input ->
            FileOutputStream(spec.part, append).use { out -> copyHttpStream(input, out, state) }
        }
    }

    private fun copyHttpStream(input: java.io.InputStream, out: FileOutputStream, state: BodyCopyState): Long {
        val buf = ByteArray(STREAM_BUF)
        var written = 0L
        var lastPct = -1
        var n = input.read(buf)
        while (n >= 0) {
            if (state.pipeCtx.isCancelled()) throw CancellationException("cancelled")
            written += n
            if (written > state.maxBody) throw IOException("model download exceeded expected size")
            out.write(buf, 0, n)
            state.digest.update(buf, 0, n)
            writePipeQuietly(state.pipedOut, buf, n, state.pipeCtx.unpackDone)
            val cur = state.baseBytes + written
            val pct = (cur * STREAM_UNPACK_MAX_PCT / state.total).toInt().coerceIn(0, STREAM_UNPACK_MAX_PCT)
            if (pct != lastPct) {
                lastPct = pct
                state.progress(pct, cur, "downloading")
            }
            n = input.read(buf)
        }
        return written
    }

    private fun validateResult(spec: StreamSpec, totalRead: Long, sha256: String, consumerErr: Throwable?) {
        val lengthErr = ModelPolicy.checkDownloadLength(totalRead, spec.model.downloadBytes)
        if (lengthErr != null && totalRead > spec.model.downloadBytes) spec.part.delete()
        if (sha256 != spec.model.sha256) spec.part.delete()
        val problem: Throwable? = when {
            lengthErr != null -> IOException(lengthErr)
            sha256 != spec.model.sha256 -> NonRetryableDownloadException("model checksum mismatch")
            consumerErr is NonRetryableDownloadException ||
                consumerErr is CancellationException ||
                consumerErr is OutOfMemoryError -> consumerErr
            consumerErr != null -> IOException(consumerErr.message ?: "unpack failed", consumerErr)
            else -> null
        }
        if (problem != null) throw problem
    }

    private fun promoteStaging(staging: File, dest: File, sha256: String) {
        File(staging, VERIFIED_MARKER).writeText(sha256)
        dest.deleteRecursively()
        if (!staging.renameTo(dest)) {
            staging.copyRecursively(dest, overwrite = true)
            staging.deleteRecursively()
        }
    }
}

private fun writePipeQuietly(pipedOut: PipedOutputStream, buf: ByteArray, len: Int, unpackDone: AtomicBoolean) {
    if (unpackDone.get()) return
    try {
        pipedOut.write(buf, 0, len)
    } catch (e: IOException) {
        if (!unpackDone.get()) throw e
    }
}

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
        progress(FULL_PCT, totalBytes, "ready")
    }

    /** TinyASR packs and their VAD are downloaded gzipped; the engine reads the uncompressed files. */
    private fun gunzipStaging(staging: File, model: VoiceModel) {
        for (file in model.directFiles) {
            if (!file.name.endsWith(".gz")) continue
            val src = File(staging, file.name)
            val dst = File(staging, file.name.removeSuffix(".gz"))
            GZIPInputStream(src.inputStream()).use { input ->
                FileOutputStream(dst).use { out -> input.copyTo(out, STREAM_BUF) }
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
        if (!ModelPolicy.hasEnoughStorage(modelsRoot.usableSpace, needed + STORAGE_MARGIN_BYTES)) {
            val need = VoiceModels.formatBytes(model.diskBytes)
            throw NonRetryableDownloadException("not enough free storage ($need needed)")
        }
        val staging = File(modelsRoot, "${model.dirName}.staging")
        if (!staging.exists() && !staging.mkdirs()) {
            throw NonRetryableDownloadException("could not create staging folder")
        }
        return staging
    }

    /** Bytes already on disk for [file] that [computeInitialBytes] counted as downloaded. */
    private fun countedBytesForFile(staging: File, file: ModelFile): Long {
        val target = ModelPolicy.outputFile(staging, file.name)
        val part = File(staging, "${file.name}.part")
        val chunksFile = File(staging, "${file.name}.chunks")
        return when {
            target.isFile && target.length() == file.bytes -> file.bytes
            chunksFile.isFile && part.isFile && part.length() == file.bytes ->
                readChunks(chunksFile, file.bytes).sum()
            part.isFile && part.length() <= file.bytes -> part.length()
            else -> 0L
        }
    }

    private fun computeInitialBytes(staging: File, files: List<ModelFile>): Long {
        var total = 0L
        for (file in files) {
            total += countedBytesForFile(staging, file)
        }
        return total
    }

    private fun fetchAndVerifyFile(file: ModelFile, ctx: DirectContext) {
        val target = ModelPolicy.outputFile(ctx.staging, file.name)
        val part = File(ctx.staging, "${file.name}.part")
        val chunksFile = File(ctx.staging, "${file.name}.chunks")
        var counted = countedBytesForFile(ctx.staging, file)
        if (target.isFile && target.length() == file.bytes && sha256File(target, ctx.isCancelled) == file.sha256) {
            part.delete()
            chunksFile.delete()
            return
        }
        if (target.exists()) {
            discardStaleTarget(file, ctx, counted)
            counted = countedBytesForFile(ctx.staging, file)
        }
        val useParallel = file.bytes >= parallelMinBytes && PARALLEL_STREAMS > 1
        val parallelOk = useParallel && ParallelRangeFetcher.fetch(file, part, chunksFile, counted, ctx)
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
        val counted = countedBytesForFile(ctx.staging, file)
        chunksFile.delete()
        var existing = if (part.isFile) part.length() else 0L
        if (existing > file.bytes) {
            if (counted > 0L) ctx.downloaded.addAndGet(-counted)
            part.delete()
            existing = 0L
        }
        if (existing == file.bytes) {
            if (counted < file.bytes) ctx.downloaded.addAndGet(file.bytes - counted)
            return
        }
        val range = if (existing > 0L) "bytes=$existing-" else null
        val conn = openHttpWithRedirects(file.url, range)
        try {
            val code = conn.responseCode
            if (code !in HTTP_OK_MIN..HTTP_OK_MAX) {
                throw IOException("model file HTTP $code for ${file.name}")
            }
            val append = existing > 0L && code == HTTP_PARTIAL
            if (!append && existing > 0L) {
                if (counted > 0L) ctx.downloaded.addAndGet(-counted)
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
        val buf = ByteArray(STREAM_BUF)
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
        val buf = ByteArray(STREAM_BUF)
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

private fun discardStaleTarget(file: ModelFile, ctx: DirectContext, counted: Long) {
    val target = ModelPolicy.outputFile(ctx.staging, file.name)
    val part = File(ctx.staging, "${file.name}.part")
    val chunksFile = File(ctx.staging, "${file.name}.chunks")
    val targetWasCounted = counted == file.bytes && target.length() == file.bytes
    target.delete()
    if (targetWasCounted) {
        ctx.downloaded.addAndGet(-file.bytes)
        part.delete()
        chunksFile.delete()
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
    fun fetch(file: ModelFile, part: File, chunksFile: File, counted: Long, ctx: DirectContext): Boolean {
        var activeCounted = counted
        if (part.exists() && part.length() != file.bytes) {
            part.delete()
            chunksFile.delete()
            if (activeCounted > 0L) ctx.downloaded.addAndGet(-activeCounted)
            activeCounted = 0L
        }
        if (part.isFile && !chunksFile.isFile) return true
        return fetchRanges(file, part, chunksFile, activeCounted, ctx)
    }

    private fun fetchRanges(
        file: ModelFile,
        part: File,
        chunksFile: File,
        activeCounted: Long,
        ctx: DirectContext,
    ): Boolean {
        val slices = buildSlices(file.bytes, part, chunksFile)
        val progressArr = LongArray(PARALLEL_STREAMS) { slices[it].done }
        val firstPending = slices.firstOrNull { it.start + it.done <= it.end } ?: return true
        val probeRange = "bytes=${firstPending.start + firstPending.done}-${firstPending.end}"
        val probeConn = openHttpWithRedirects(file.url, probeRange)
        val supported = probeConn.responseCode == HTTP_PARTIAL
        if (!supported) {
            probeConn.disconnect()
            if (activeCounted > 0L) ctx.downloaded.addAndGet(-activeCounted)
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
        val probeClaimed = AtomicBoolean(false)
        try {
            val futures = slices.map { slice ->
                pool.submit {
                    val conn = if (slice.index == probeIndex) {
                        probeClaimed.set(true)
                        probeConn
                    } else {
                        null
                    }
                    downloadSlice(slice, conn, state)
                }
            }
            try {
                futures.forEach { it.get() }
            } catch (e: ExecutionException) {
                throw workerFailure(e)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("parallel download interrupted", e)
            }
        } finally {
            pool.shutdownNow()
            if (!probeClaimed.get()) probeConn.disconnect()
        }
        throwIfWorkersFailed(state)
    }

    private fun workerFailure(e: ExecutionException): Throwable {
        val cause = e.cause
        return when (cause) {
            is Error, is CancellationException, is IOException -> cause
            else -> IOException(cause?.message ?: "parallel download failed", e)
        }
    }

    private fun throwIfWorkersFailed(state: ParallelState) {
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
            if (existingConn == null && conn.responseCode != HTTP_PARTIAL) {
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
        val buf = ByteArray(STREAM_BUF)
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

/** Background speech-model downloader notifying listeners on state changes. */
object ModelDownloader {
    data class State(
        val ready: Boolean,
        val running: Boolean,
        val pct: Int,
        val bytes: Long,
        val error: String?,
        val waiting: String? = null,
        val modelId: String = VoiceModels.FAST.id,
        val stage: String = "downloading",
    )

    @Volatile var state = State(ready = false, running = false, pct = 0, bytes = 0, error = null)
        private set
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<(State) -> Unit>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    fun addListener(l: (State) -> Unit) {
        listeners.add(l)
        l(state)
    }
    fun removeListener(l: (State) -> Unit) {
        listeners.remove(l)
    }
    private fun publish(s: State) {
        state = s
        main.post { listeners.forEach { it(s) } }
    }
    private fun network(ctx: Context): Pair<Boolean, Boolean> {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false to false
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return false to false
        val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return online to unmetered
    }
    fun refresh(ctx: Context) {
        if (state.running) return
        val m = ModelStore.current(ctx)
        val ready = ModelStore.ready(ctx, m)
        publish(
            State(
                ready = ready,
                running = false,
                pct = if (ready) FULL_PCT else 0,
                bytes = 0,
                error = null,
                modelId = m.id,
                stage = if (ready) "ready" else "downloading",
            ),
        )
    }

    @Synchronized
    fun cancel() {
        generation.incrementAndGet()
        if (state.running) {
            publish(state.copy(running = false, error = null))
        }
    }

    @Synchronized
    fun ensure(ctx: Context, m: VoiceModel = ModelStore.current(ctx), userForced: Boolean = false): Boolean {
        val app = ctx.applicationContext
        if (state.running) {
            if (state.modelId == m.id || !userForced) return ModelStore.ready(app, m)
            generation.incrementAndGet()
        }
        val ready = ModelStore.ready(app, m)
        if (ready) {
            if (!state.ready || state.modelId != m.id) {
                publish(State(true, false, FULL_PCT, m.diskBytes, null, modelId = m.id, stage = "ready"))
            }
            return true
        }
        val (online, unmetered) = network(app)
        val decision = ModelPolicy.decide(false, online, unmetered, Prefs.wifiOnly(app), userForced)
        when (decision) {
            ModelPolicy.Decision.ALREADY_THERE -> if (!state.ready || state.modelId != m.id) {
                publish(State(true, false, FULL_PCT, m.diskBytes, null, modelId = m.id, stage = "ready"))
            }
            ModelPolicy.Decision.OFFLINE ->
                publish(State(false, false, 0, 0, null, waiting = "offline", modelId = m.id))
            ModelPolicy.Decision.WAIT_FOR_WIFI ->
                publish(State(false, false, 0, 0, null, waiting = "wifi", modelId = m.id))
            ModelPolicy.Decision.DOWNLOAD -> startWorker(app, m, userForced)
        }
        return false
    }
    private fun startWorker(app: Context, m: VoiceModel, userForced: Boolean) {
        val myGen = generation.incrementAndGet()
        publish(State(false, true, 0, 0, null, modelId = m.id, stage = "downloading"))
        android.util.Log.i("HUMMING", "HUMMING_MODEL start ${m.id}")
        val worker = ModelDownloadWorker(
            app = app,
            model = m,
            userForced = userForced,
            myGen = myGen,
            hooks = WorkerHooks(
                currentGen = { generation.get() },
                currentState = { state },
                networkCheck = { network(app) },
                publish = ::publish,
            ),
        )
        Thread({ worker.run() }, "humming-model").apply { isDaemon = true }.start()
    }
}

private data class WorkerHooks(
    val currentGen: () -> Int,
    val currentState: () -> ModelDownloader.State,
    val networkCheck: () -> Pair<Boolean, Boolean>,
    val publish: (ModelDownloader.State) -> Unit,
)

private class ModelDownloadWorker(
    private val app: Context,
    private val model: VoiceModel,
    private val userForced: Boolean,
    private val myGen: Int,
    private val hooks: WorkerHooks,
) {
    fun run() {
        val wake = acquireWakeLock()
        try {
            var attempt = 1
            var stopped = false
            while (!stopped && attempt <= MAX_ATTEMPTS && hooks.currentGen() == myGen) {
                val waitReason = if (attempt > 1) retryWaitReason() else null
                if (waitReason != null) {
                    val s = hooks.currentState()
                    hooks.publish(
                        ModelDownloader.State(false, false, s.pct, s.bytes, null, waitReason, model.id),
                    )
                    stopped = true
                } else {
                    stopped = runAttempt(attempt)
                    attempt++
                }
            }
        } finally {
            runCatching { wake?.let { if (it.isHeld) it.release() } }
            val s = hooks.currentState()
            if (hooks.currentGen() == myGen && s.running) {
                hooks.publish(s.copy(running = false, error = s.error ?: "download stopped"))
            }
        }
    }

    private fun acquireWakeLock(): PowerManager.WakeLock? {
        val pm = runCatching { app.getSystemService(PowerManager::class.java) }.getOrNull()
        return runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "humming:model-download")?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()
    }

    private fun retryWaitReason(): String? {
        val (online, unmetered) = hooks.networkCheck()
        return when (ModelPolicy.decide(false, online, unmetered, Prefs.wifiOnly(app), userForced)) {
            ModelPolicy.Decision.WAIT_FOR_WIFI -> "wifi"
            ModelPolicy.Decision.OFFLINE -> "offline"
            else -> null
        }
    }

    private fun runAttempt(attempt: Int): Boolean {
        val isCancelled = { hooks.currentGen() != myGen }
        return try {
            downloadWithLogging(isCancelled)
            true
        } catch (_: CancellationException) {
            true
        } catch (e: NonRetryableDownloadException) {
            publishTerminalError(isCancelled, e.message)
            true
        } catch (e: OutOfMemoryError) {
            publishTerminalError(isCancelled, e.message ?: "not enough memory to unpack model")
            true
        } catch (e: IOException) {
            handleIoFailure(e, attempt)
        }
    }

    private fun downloadWithLogging(isCancelled: () -> Boolean) {
        var lastLogged = -1
        ModelStore.download(app, model, isCancelled) { pct, bytes, stage ->
            if (!isCancelled()) {
                hooks.publish(ModelDownloader.State(false, true, pct, bytes, null, modelId = model.id, stage = stage))
                if (pct / LOG_PCT_STEP != lastLogged) {
                    lastLogged = pct / LOG_PCT_STEP
                    android.util.Log.i("HUMMING", "HUMMING_MODEL $stage $pct")
                }
            }
        }
        if (!isCancelled()) {
            hooks.publish(
                ModelDownloader.State(
                    ready = true,
                    running = false,
                    pct = FULL_PCT,
                    bytes = model.diskBytes,
                    error = null,
                    modelId = model.id,
                    stage = "ready",
                ),
            )
            android.util.Log.i("HUMMING", "HUMMING_MODEL ready ${model.id} sha256=${model.sha256}")
        }
    }

    private fun publishTerminalError(isCancelled: () -> Boolean, message: String?) {
        if (!isCancelled()) {
            val s = hooks.currentState()
            hooks.publish(
                ModelDownloader.State(
                    ready = false,
                    running = false,
                    pct = s.pct,
                    bytes = s.bytes,
                    error = message ?: "download failed",
                    modelId = model.id,
                ),
            )
        }
    }

    private fun handleIoFailure(e: IOException, attempt: Int): Boolean {
        android.util.Log.w("HUMMING", "HUMMING_MODEL attempt $attempt failed: ${e.message}")
        val terminal = attempt >= MAX_ATTEMPTS
        if (hooks.currentGen() == myGen) {
            val s = hooks.currentState()
            val msg = if (terminal) e.message ?: "download failed" else "retrying…"
            hooks.publish(
                ModelDownloader.State(false, !terminal, s.pct, s.bytes, msg, modelId = model.id, stage = s.stage),
            )
        }
        if (!terminal && hooks.currentGen() == myGen) Thread.sleep(RETRY_STEP_MS * attempt)
        return terminal
    }
}
