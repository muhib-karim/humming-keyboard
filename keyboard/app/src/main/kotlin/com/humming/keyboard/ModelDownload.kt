package com.humming.keyboard

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger

private const val STREAM_BUF = 256 * 1024
private const val STORAGE_MARGIN_BYTES = 32_000_000L
private const val MAX_ATTEMPTS = 4
private const val RETRY_STEP_MS = 3_000L
private const val DOWNLOAD_MAX_PCT = 85
private const val VERIFY_BASE_PCT = 85
private const val VERIFY_SPAN_PCT = 4
private const val UNPACK_BASE_PCT = 90
private const val UNPACK_SPAN_PCT = 9
private const val FULL_PCT = 100
private const val WAKE_LOCK_TIMEOUT_MS = 15L * 60 * 1000
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000
private const val EXTRA_BODY_SLACK = 1024L * 1024L
private const val HTTP_OK_MIN = 200
private const val HTTP_OK_MAX = 299
private const val HTTP_PARTIAL = 206
private const val LOG_PCT_STEP = 10

internal class NonRetryableDownloadException(message: String) : IOException(message)

private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
    var count: Long = 0L
        private set

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) count++
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) count += n
        return n
    }
}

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
    fun hasEnoughStorage(usableBytes: Long, neededBytes: Long): Boolean =
        usableBytes <= 0L || usableBytes >= neededBytes
}
object ModelStore {
    private const val OK = ".verified"
    fun totalRamMb(ctx: Context): Long = runCatching {
        val mi = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        mi.totalMem / 1_000_000
    }.getOrDefault(0L)
    fun current(ctx: Context): VoiceModel = VoiceModels.resolve(Prefs.voiceModel(ctx), totalRamMb(ctx))
    fun root(ctx: Context): File = File(ctx.filesDir, "models")
    fun dir(ctx: Context, m: VoiceModel): File = File(root(ctx), m.dirName)
    fun ready(ctx: Context, m: VoiceModel = current(ctx)): Boolean = dir(ctx, m).let { d ->
        File(d, OK).isFile && m.files.all { File(d, it).let { f -> f.isFile && f.length() > 0 } }
    }
    fun bytesOnDisk(ctx: Context, m: VoiceModel): Long {
        val dirBytes = dir(ctx, m).listFiles()?.sumOf { it.length() } ?: 0L
        val partBytes = File(root(ctx), "${m.id}.tar.bz2.part").let { if (it.isFile) it.length() else 0L }
        return dirBytes + partBytes
    }
    fun delete(ctx: Context, m: VoiceModel): Boolean {
        CoreLoader.release()
        File(root(ctx), "${m.id}.tar.bz2.part").delete()
        File(root(ctx), "${m.dirName}.unpacking").deleteRecursively()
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
        val part = File(modelsRoot, "${m.id}.tar.bz2.part")
        if (part.isFile && part.length() > m.downloadBytes) part.delete()
        val done = ModelArchiveOps.fetchArchive(part, m, isCancelled, progress)
        val actualBytes = part.length()
        ModelPolicy.checkDownloadLength(actualBytes, m.downloadBytes)?.let { msg ->
            if (actualBytes > m.downloadBytes) part.delete()
            throw IOException(msg)
        }
        ModelArchiveOps.verifyArchive(part, m, done, isCancelled, progress)
        if (!ModelPolicy.hasEnoughStorage(modelsRoot.usableSpace, m.diskBytes + STORAGE_MARGIN_BYTES)) {
            val need = VoiceModels.formatBytes(m.diskBytes)
            throw NonRetryableDownloadException("not enough free storage ($need needed)")
        }
        val spec = UnpackSpec(part, modelsRoot, dir(ctx, m), m, done)
        ModelArchiveOps.unpackArchive(spec, isCancelled, progress)
        part.delete()
        progress(FULL_PCT, done, "ready")
    }
}

private data class UnpackSpec(
    val part: File,
    val modelsRoot: File,
    val dest: File,
    val model: VoiceModel,
    val done: Long,
)

private object ModelArchiveOps {
    private const val OK = ".verified"

    fun verifyArchive(
        part: File,
        m: VoiceModel,
        done: Long,
        isCancelled: () -> Boolean,
        progress: (Int, Long, String) -> Unit,
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        var readTotal = 0L
        var lastPct = -1
        progress(VERIFY_BASE_PCT, done, "verifying")
        part.inputStream().use { input ->
            val buf = ByteArray(STREAM_BUF)
            var n = input.read(buf)
            while (n >= 0) {
                if (isCancelled()) throw CancellationException("cancelled")
                digest.update(buf, 0, n)
                readTotal += n
                val pct = ModelPolicy.stagePercent("verifying", readTotal, m.downloadBytes)
                if (pct != lastPct) {
                    lastPct = pct
                    progress(pct, done, "verifying")
                }
                n = input.read(buf)
            }
        }
        if (digest.digest().toHex() != m.sha256) {
            part.delete()
            throw NonRetryableDownloadException("model checksum mismatch")
        }
    }

    fun unpackArchive(spec: UnpackSpec, isCancelled: () -> Boolean, progress: (Int, Long, String) -> Unit) {
        val staging = File(spec.modelsRoot, "${spec.model.dirName}.unpacking")
        staging.deleteRecursively()
        if (!staging.mkdirs()) throw NonRetryableDownloadException("could not create staging folder")
        progress(UNPACK_BASE_PCT, spec.done, "unpacking")
        var promoted = false
        try {
            val remaining = extractEntries(spec, staging, isCancelled, progress)
            verifyExtracted(staging, spec.model, remaining)
            promoteStaging(staging, spec.dest, spec.model.sha256)
            promoted = true
        } finally {
            if (!promoted) staging.deleteRecursively()
        }
    }

    private fun extractEntries(
        spec: UnpackSpec,
        staging: File,
        isCancelled: () -> Boolean,
        progress: (Int, Long, String) -> Unit,
    ): Set<String> {
        val remaining = spec.model.files.toMutableSet()
        var lastPct = -1
        spec.part.inputStream().use { raw ->
            val counting = CountingInputStream(raw)
            val bz = BZip2CompressorInputStream(BufferedInputStream(counting, STREAM_BUF), true)
            TarArchiveInputStream(bz).use { tar ->
                copyTarEntries(tar, staging, remaining, counting, spec, isCancelled) { pct ->
                    if (pct != lastPct) {
                        lastPct = pct
                        progress(pct, spec.done, "unpacking")
                    }
                }
            }
        }
        return remaining
    }

    @Suppress("LongParameterList")
    private fun copyTarEntries(
        tar: TarArchiveInputStream,
        staging: File,
        remaining: MutableSet<String>,
        counting: CountingInputStream,
        spec: UnpackSpec,
        isCancelled: () -> Boolean,
        onPct: (Int) -> Unit,
    ) {
        var entry = tar.nextEntry
        while (entry != null && remaining.isNotEmpty()) {
            if (isCancelled()) throw CancellationException("cancelled")
            val rel = if (entry.isDirectory) null else ModelPolicy.extractTarget(entry.name, spec.model)
            if (rel != null) {
                extractEntry(tar, staging, rel, counting, spec, isCancelled, onPct)
                remaining.remove(rel)
            }
            if (remaining.isNotEmpty()) entry = tar.nextEntry
        }
    }

    private fun verifyExtracted(staging: File, model: VoiceModel, remaining: Set<String>) {
        val complete = model.files.all { name ->
            val file = File(staging, name)
            file.isFile && file.length() > 0
        }
        if (remaining.isNotEmpty() || !complete) {
            throw NonRetryableDownloadException("model archive is missing files")
        }
    }

    private fun promoteStaging(staging: File, dest: File, sha256: String) {
        File(staging, OK).writeText(sha256)
        dest.deleteRecursively()
        if (!staging.renameTo(dest)) {
            staging.copyRecursively(dest, overwrite = true)
            staging.deleteRecursively()
        }
    }

    @Suppress("LongParameterList")
    private fun extractEntry(
        tar: TarArchiveInputStream,
        staging: File,
        rel: String,
        counting: CountingInputStream,
        spec: UnpackSpec,
        isCancelled: () -> Boolean,
        onPct: (Int) -> Unit,
    ) {
        val outFile = ModelPolicy.outputFile(staging, rel)
        BufferedOutputStream(FileOutputStream(outFile), STREAM_BUF).use { out ->
            val buf = ByteArray(STREAM_BUF)
            var n = tar.read(buf)
            while (n >= 0) {
                if (isCancelled()) throw CancellationException("cancelled")
                out.write(buf, 0, n)
                onPct(ModelPolicy.stagePercent("unpacking", counting.count, spec.model.downloadBytes))
                n = tar.read(buf)
            }
        }
        onPct(ModelPolicy.stagePercent("unpacking", counting.count.coerceAtMost(spec.done), spec.model.downloadBytes))
    }

    fun fetchArchive(
        part: File,
        m: VoiceModel,
        isCancelled: () -> Boolean,
        progress: (Int, Long, String) -> Unit,
    ): Long {
        var done = if (part.isFile) part.length() else 0L
        if (done >= m.downloadBytes) return done
        val conn = URL(m.url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.instanceFollowRedirects = true
        if (done > 0) conn.setRequestProperty("Range", "bytes=$done-")
        try {
            val code = conn.responseCode
            if (code !in HTTP_OK_MIN..HTTP_OK_MAX) throw IOException("model download HTTP $code")
            val append = done > 0 && code == HTTP_PARTIAL
            val base = if (append) done else 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    done = base + input.copyBounded(out, m.downloadBytes - base + EXTRA_BODY_SLACK, STREAM_BUF) { n ->
                        if (isCancelled()) throw CancellationException("cancelled")
                        val cur = base + n
                        val pct = ModelPolicy.stagePercent("downloading", cur, m.downloadBytes)
                        if (pct != lastPct) {
                            lastPct = pct
                            progress(pct, cur, "downloading")
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return done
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
        val (online, unmetered) = network(app)
        val decision = ModelPolicy.decide(ModelStore.ready(app, m), online, unmetered, Prefs.wifiOnly(app), userForced)
        val readyNow = decision == ModelPolicy.Decision.ALREADY_THERE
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
        return readyNow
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
