package com.humming.keyboard

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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
        return dir(ctx, m).deleteRecursively()
    }
    fun dropLegacy(ctx: Context) {
        root(ctx).listFiles()?.forEach { if (it.isFile && it.name.startsWith("ggml-")) it.delete() }
    }
    fun download(ctx: Context, m: VoiceModel, progress: (Int, Long) -> Unit) {
        root(ctx).mkdirs()
        dropLegacy(ctx)
        val part = File(root(ctx), "${m.id}.tar.bz2.part")
        if (part.isFile && part.length() > m.downloadBytes) part.delete()
        val done = fetchArchive(part, m, progress)
        val actualBytes = part.length()
        ModelPolicy.checkDownloadLength(actualBytes, m.downloadBytes)?.let { msg ->
            if (actualBytes > m.downloadBytes) part.delete()
            throw IOException(msg)
        }
        val digest = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            var n = input.read(buf)
            while (n >= 0) {
                digest.update(buf, 0, n)
                n = input.read(buf)
            }
        }
        if (digest.digest().toHex() != m.sha256) {
            part.delete()
            throw IOException("model checksum mismatch")
        }
        progress(96, done)
        val d = dir(ctx, m)
        d.deleteRecursively()
        d.mkdirs()
        val tarStream = BZip2CompressorInputStream(BufferedInputStream(part.inputStream(), 1 shl 16))
        TarArchiveInputStream(tarStream).use { tar ->
            var e = tar.nextEntry
            while (e != null) {
                if (!e.isDirectory) {
                    ModelPolicy.extractTarget(e.name, m)?.let { rel ->
                        ModelPolicy.outputFile(d, rel).outputStream().use { tar.copyTo(it, 1 shl 16) }
                    }
                }
                e = tar.nextEntry
            }
        }
        if (!m.files.all { File(d, it).isFile }) throw IOException("model archive is missing files")
        File(d, OK).writeText(m.sha256)
        part.delete()
        progress(100, done)
    }
    private fun fetchArchive(part: File, m: VoiceModel, progress: (Int, Long) -> Unit): Long {
        var done = if (part.isFile) part.length() else 0L
        if (done >= m.downloadBytes) return done
        val conn = URL(m.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        if (done > 0) conn.setRequestProperty("Range", "bytes=$done-")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("model download HTTP $code")
            val append = done > 0 && code == 206
            val base = if (append) done else 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    done = base + input.copyBounded(out, m.downloadBytes - base + 1024 * 1024, 256 * 1024) { n ->
                        val cur = base + n
                        val pct = (cur * 95 / m.downloadBytes).toInt().coerceAtMost(95)
                        if (pct != lastPct) {
                            lastPct = pct
                            progress(pct, cur)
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
    )

    @Volatile var state = State(ready = false, running = false, pct = 0, bytes = 0, error = null)
        private set
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<(State) -> Unit>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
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
        publish(State(ready, false, if (ready) 100 else 0, 0, null, modelId = m.id))
    }

    @Synchronized
    fun ensure(ctx: Context, m: VoiceModel = ModelStore.current(ctx), userForced: Boolean = false): Boolean {
        val app = ctx.applicationContext
        if (state.running) return ModelStore.ready(app, m)
        val (online, unmetered) = network(app)
        when (ModelPolicy.decide(ModelStore.ready(app, m), online, unmetered, Prefs.wifiOnly(app), userForced)) {
            ModelPolicy.Decision.ALREADY_THERE -> {
                if (!state.ready || state.modelId != m.id) {
                    publish(State(true, false, 100, m.diskBytes, null, modelId = m.id))
                }
                return true
            }
            ModelPolicy.Decision.OFFLINE -> {
                publish(State(false, false, 0, 0, null, waiting = "offline", modelId = m.id))
                return false
            }
            ModelPolicy.Decision.WAIT_FOR_WIFI -> {
                publish(State(false, false, 0, 0, null, waiting = "wifi", modelId = m.id))
                return false
            }
            ModelPolicy.Decision.DOWNLOAD -> Unit
        }
        publish(State(false, true, 0, 0, null, modelId = m.id))
        android.util.Log.i("HUMMING", "HUMMING_MODEL start ${m.id}")
        Thread({ runDownloadLoop(app, m) }, "humming-model").apply { isDaemon = true }.start()
        return false
    }
    private fun runDownloadLoop(app: Context, m: VoiceModel) {
        for (attempt in 1..4) {
            try {
                var lastLogged = -1
                ModelStore.download(app, m) { pct, bytes ->
                    publish(State(false, true, pct, bytes, null, modelId = m.id))
                    if (pct / 10 != lastLogged) {
                        lastLogged = pct / 10
                        android.util.Log.i("HUMMING", "HUMMING_MODEL progress $pct")
                    }
                }
                publish(State(true, false, 100, m.diskBytes, null, modelId = m.id))
                android.util.Log.i("HUMMING", "HUMMING_MODEL ready ${m.id} sha256=${m.sha256}")
                return
            } catch (e: Exception) {
                android.util.Log.w("HUMMING", "HUMMING_MODEL attempt $attempt failed: ${e.message}")
                if (attempt >= 4) {
                    publish(State(false, false, state.pct, state.bytes, e.message ?: "download failed", modelId = m.id))
                    return
                }
                publish(State(false, true, state.pct, state.bytes, "retrying…", modelId = m.id))
                Thread.sleep(3_000L * attempt)
            }
        }
    }
}
