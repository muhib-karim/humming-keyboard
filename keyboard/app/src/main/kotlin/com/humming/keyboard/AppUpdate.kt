/* Humming (1.6): sideloaded APK self-updater (allowed in NetworkAuditTest). */
package com.humming.keyboard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/** Pure updater policy (AppUpdateTest). */
object UpdatePolicy {
    const val AUTO_CHECK_DEFAULT = false
    const val AUTO_DOWNLOAD_DEFAULT = false
    const val RELEASE_CERT_SHA256 = "8C8B68BBE63AA42A856159AAA5B0C90CD954EEF78A980D39BCB66941753E1FC6"
    data class Release(val versionCode: Int, val versionName: String, val apk: String, val notes: String)
    private val apkName = Regex("^Humming-[0-9]+(\\.[0-9]+){1,3}\\.apk$")
    private val sumLine = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$")
    fun parseFeed(json: String): Release {
        val o = Json.parseToJsonElement(json).jsonObject
        val r = Release(
            o.getValue("versionCode").jsonPrimitive.int,
            o.getValue("versionName").jsonPrimitive.content,
            o.getValue("apk").jsonPrimitive.content,
            o["notes"]?.jsonPrimitive?.content ?: "",
        )
        require(isSafeApkName(r.apk)) { "unexpected file name in the update feed" }
        return r
    }
    fun isSafeApkName(name: String): Boolean = apkName.matches(name)
    fun isNewer(remoteVersionCode: Int, installedVersionCode: Long): Boolean =
        remoteVersionCode.toLong() > installedVersionCode
    fun normalizeHex(s: String): String = s.filter { it.isLetterOrDigit() }.uppercase(Locale.ROOT)
    fun certMatches(certSha256: String): Boolean = normalizeHex(certSha256) == RELEASE_CERT_SHA256
    fun dueForCheck(nowMs: Long, lastMs: Long, everyMs: Long): Boolean =
        lastMs <= 0L || nowMs - lastMs >= everyMs || nowMs < lastMs
    fun mayDownload(autoDownload: Boolean, unmetered: Boolean, userAsked: Boolean): Boolean =
        userAsked || (autoDownload && unmetered)
    fun sumFor(sums: String, fileName: String): String? = sums.lineSequence().mapNotNull { line ->
        val m = sumLine.find(line.trim()) ?: return@mapNotNull null
        m.groupValues[2].trim().substringAfterLast('/') to m.groupValues[1].lowercase(Locale.ROOT)
    }.firstOrNull { it.first == fileName }?.second
}
object AppUpdate {
    const val FEED_BASE = "https://muhib-karim.github.io/humming-keyboard/updates/"
    const val FEED_URL = FEED_BASE + "android.json"
    const val SUMS_URL = FEED_BASE + "SHA256SUMS.txt"
    const val CHECK_EVERY_MS = 6L * 60 * 60 * 1000
    const val KEY_AUTO_CHECK = "update_auto_check"
    const val KEY_AUTO_DOWNLOAD = "update_auto_download"
    private const val KEY_LAST_CHECK = "update_last_check"
    private const val CHANNEL = "humming_updates"
    private const val MAX_APK_BYTES = 300L * 1024 * 1024
    private const val BRAND_COLOR = 0xFFE5486B.toInt()
    data class Status(
        val state: String = "idle",
        val message: String = "",
        val latest: String? = null,
        val pct: Int = 0,
    )
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    @Volatile var screenVisible: Boolean = false

    @Volatile private var running = false

    @Volatile private var pendingConfirm: Intent? = null
    val enabled: Boolean get() = dev.patrickgold.florisboard.BuildConfig.SELF_UPDATE
    fun autoCheck(ctx: Context): Boolean = Prefs.get(ctx).getBoolean(KEY_AUTO_CHECK, UpdatePolicy.AUTO_CHECK_DEFAULT)
    fun autoDownload(ctx: Context): Boolean =
        Prefs.get(ctx).getBoolean(KEY_AUTO_DOWNLOAD, UpdatePolicy.AUTO_DOWNLOAD_DEFAULT)

    @Suppress("DEPRECATION")
    private fun versionCodeOf(pi: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    fun installedVersionCode(ctx: Context): Long =
        runCatching { versionCodeOf(ctx.packageManager.getPackageInfo(ctx.packageName, 0)) }.getOrDefault(0L)
    fun installedVersionName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" }.getOrDefault("")
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()
    fun unknownSourcesSettings(ctx: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun maybeCheckInBackground(context: Context) {
        if (!enabled || running || Build.FINGERPRINT == "robolectric") return
        val ctx = context.applicationContext
        if (!autoCheck(ctx)) return
        val last = Prefs.get(ctx).getLong(KEY_LAST_CHECK, 0L)
        if (UpdatePolicy.dueForCheck(System.currentTimeMillis(), last, CHECK_EVERY_MS)) checkNow(ctx, userAsked = false)
    }
    fun checkNow(context: Context, userAsked: Boolean) {
        if (!enabled) return
        val ctx = context.applicationContext
        synchronized(this) {
            if (running) return
            running = true
        }
        Thread({
            try {
                run(ctx, userAsked)
            } catch (e: Exception) {
                val msg = "Update failed: ${e.message ?: e.javaClass.simpleName}"
                _status.value = Status("error", msg, _status.value.latest)
            } finally {
                running = false
            }
        }, "humming-update").apply { isDaemon = true }.start()
    }
    private fun run(ctx: Context, userAsked: Boolean) {
        pendingConfirm = null
        _status.value = Status("checking", "Checking for updates…")
        val release = UpdatePolicy.parseFeed(String(fetch(FEED_URL, 64 * 1024), Charsets.UTF_8))
        Prefs.get(ctx).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        if (!UpdatePolicy.isNewer(release.versionCode, installedVersionCode(ctx))) {
            _status.value = Status("up_to_date", "Humming is up to date (${installedVersionName(ctx)}).")
            return
        }
        _status.value = Status("available", "Humming ${release.versionName} is available.", release.versionName)
        if (!UpdatePolicy.mayDownload(autoDownload(ctx), unmetered(ctx), userAsked)) {
            if (!userAsked) {
                notify(
                    ctx,
                    "Humming ${release.versionName} is available",
                    "Open Settings › Updates to install it.",
                    null,
                )
            }
            return
        }
        val apk = download(ctx, release)
        verify(ctx, apk, release)
        _status.value = Status("installing", "Starting the installer…", release.versionName)
        install(ctx, apk)
    }
    private fun unmetered(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }.getOrDefault(false)
    private fun open(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "updates are fetched over HTTPS only" }
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Humming-Android")
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} for ${url.substringAfterLast('/')}")
        return c
    }
    private fun fetch(url: String, maxBytes: Int): ByteArray {
        val c = open(url)
        try {
            val bytes = c.inputStream.use { BoundedRead.read(it, maxBytes) }
            if (bytes.size > maxBytes) throw IOException("update feed too large")
            return bytes
        } finally {
            c.disconnect()
        }
    }
    private fun download(ctx: Context, release: UpdatePolicy.Release): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.name != release.apk) it.delete() }
        val out = File(dir, release.apk)
        val part = File(dir, release.apk + ".part")
        val c = open(FEED_BASE + release.apk)
        try {
            val total = c.contentLengthLong
            if (total > MAX_APK_BYTES) throw IOException("update file too large")
            c.inputStream.use { input ->
                part.outputStream().use { output ->
                    runCatching {
                        input.copyBounded(output, MAX_APK_BYTES, 1 shl 16) { done ->
                            val pct = if (total > 0) (100 * done / total).toInt() else 0
                            if (pct != _status.value.pct) {
                                val msg = "Downloading Humming ${release.versionName}… $pct%"
                                _status.value = Status("downloading", msg, release.versionName, pct)
                            }
                        }
                    }.getOrElse { throw IOException("update file too large") }
                }
            }
        } finally {
            c.disconnect()
        }
        out.delete()
        if (!part.renameTo(out)) throw IOException("could not save the update")
        return out
    }
    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            var n = input.read(buf)
            while (n >= 0) {
                md.update(buf, 0, n)
                n = input.read(buf)
            }
        }
        return md.digest().toHex()
    }
    private fun verify(ctx: Context, apk: File, release: UpdatePolicy.Release) {
        _status.value = Status("verifying", "Checking Humming ${release.versionName}…", release.versionName, 100)
        try {
            val sums = String(fetch(SUMS_URL, 64 * 1024), Charsets.UTF_8)
            val want = UpdatePolicy.sumFor(sums, release.apk)
                ?: throw SecurityException("${release.apk} is not listed in SHA256SUMS.txt")
            if (sha256(apk) != want) {
                throw SecurityException("checksum mismatch: the download is not the published file")
            }
            val info = archiveInfo(ctx, apk) ?: throw SecurityException("the download is not a readable APK")
            if (info.packageName != ctx.packageName) throw SecurityException("the download is a different app")
            if (versionCodeOf(info) != release.versionCode.toLong()) {
                throw SecurityException("the download's version does not match the feed")
            }
            val certs = signerSha256(info)
            if (certs.isEmpty() || !certs.all { UpdatePolicy.certMatches(it) }) {
                throw SecurityException("the download is not signed with Humming's release key")
            }
            val mine = runCatching { signerSha256(ownInfo(ctx)) }.getOrDefault(emptyList())
            if (mine.isNotEmpty() && !mine.all { UpdatePolicy.certMatches(it) }) {
                throw SecurityException(
                    "this copy of Humming is signed with a different key; install the release APK by hand once",
                )
            }
        } catch (e: Exception) {
            apk.delete()
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun certFlags(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun archiveInfo(ctx: Context, apk: File): PackageInfo? {
        val flags = certFlags()
        return if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            ctx.packageManager.getPackageArchiveInfo(apk.path, flags)
        }
    }
    private fun ownInfo(ctx: Context): PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, certFlags())

    @Suppress("DEPRECATION")
    private fun signerSha256(info: PackageInfo): List<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val si = info.signingInfo ?: return emptyList()
            if (si.hasMultipleSigners()) {
                si.apkContentsSigners
            } else {
                si.signingCertificateHistory?.takeLast(1)?.toTypedArray()
            }
        } else {
            info.signatures
        } ?: return emptyList()
        return sigs.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex(upper = true) }
    }
    private fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(ctx, UpdateInstallReceiver::class.java).setAction(UpdateInstallReceiver.ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
        }
    }
    internal fun onNeedsConfirm(ctx: Context, confirm: Intent?) {
        val v = _status.value.latest
        pendingConfirm = confirm
        if (confirm == null) {
            _status.value = Status("error", "Android did not open the install dialog. Tap Install now to retry.", v)
            return
        }
        if (screenVisible && launchConfirm(ctx, confirm)) return
        _status.value = Status("ready", "Humming ${v ?: ""} is ready to install.".replace("  ", " "), v, 100)
        val pi = PendingIntent.getActivity(
            ctx,
            7,
            confirm,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        notify(ctx, "Humming ${v ?: "update"} is ready to install", "Tap to install the update.", pi)
    }

    /** Opens Android's install dialog again for the pending update; nothing is downloaded again. */
    fun resumeInstall(ctx: Context) {
        val confirm = pendingConfirm
        if (confirm == null) {
            checkNow(ctx, userAsked = true)
            return
        }
        if (!launchConfirm(ctx, confirm)) {
            _status.value = Status(
                "ready",
                "Tap Install now to open Android's update dialog.",
                _status.value.latest,
                100,
            )
        }
    }

    private fun launchConfirm(ctx: Context, confirm: Intent): Boolean {
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val started = runCatching { ctx.startActivity(confirm) }.isSuccess
        if (started) {
            _status.value = Status(
                "confirming",
                "Confirm the update in the dialog Android opened, then wait: Google Play Protect can take " +
                    "15–30 seconds to verify the update.",
                _status.value.latest,
                100,
            )
        }
        return started
    }

    /**
     * The Updates screen is in front again. If an install was waiting for Android's confirm dialog to open, open
     * it; after the user confirmed, Play Protect is verifying and the screen should say to wait.
     */
    fun onScreenResumed(ctx: Context) {
        when (_status.value.state) {
            "confirming" -> {
                _status.value = Status(
                    "waiting",
                    "Installing the update… Google Play Protect is verifying the app. This usually takes " +
                        "15–30 seconds — please wait.",
                    _status.value.latest,
                    100,
                )
            }
            "ready" -> pendingConfirm?.let { launchConfirm(ctx, it) }
        }
    }
    internal fun onResult(success: Boolean, message: String?) {
        pendingConfirm = null
        val v = _status.value.latest
        _status.value = if (success) {
            Status("up_to_date", "Humming ${v ?: ""} is installed.".replace("  ", " "), v, 100)
        } else {
            Status("error", "Update not installed: ${message ?: "cancelled"}", v)
        }
    }
    private fun notify(ctx: Context, title: String, text: String, tap: PendingIntent?) {
        runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT),
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setColor(BRAND_COLOR)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .apply { if (tap != null) setContentIntent(tap) }
                .build()
            nm.notify(4242, n)
        }
    }
}
