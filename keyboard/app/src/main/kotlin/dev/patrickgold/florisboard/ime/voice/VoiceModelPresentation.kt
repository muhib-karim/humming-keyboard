package dev.patrickgold.florisboard.ime.voice

import android.content.Context
import android.os.Handler
import android.util.Log
import com.humming.keyboard.CoreLoader
import com.humming.keyboard.ModelDownloader
import com.humming.keyboard.ModelStore
import com.humming.keyboard.Prefs
import com.humming.keyboard.VoiceModels
import dev.patrickgold.florisboard.BuildConfig

internal fun modelDownloadFeedback(
    current: VoiceState,
    state: ModelDownloader.State,
    downloadBytes: Long,
): VoiceState {
    val size = VoiceModels.formatBytes(downloadBytes)
    return when {
        state.running -> current.copy(
            downloadPct = state.pct,
            offline = false,
            message = runningDownloadMessage(state, size),
        )
        state.waiting != null && !state.ready -> current.copy(
            downloadPct = -1,
            offline = false,
            message = waitingDownloadMessage(state.waiting, size),
        )
        state.ready -> readyDownloadState(current)
        state.error != null -> current.copy(
            downloadPct = -1,
            phase = if (current.open) VoiceState.Phase.ERROR else current.phase,
            message = "Voice model download failed (${state.error}). Tap the mic to retry.",
        )
        else -> current
    }
}

private fun runningDownloadMessage(state: ModelDownloader.State, size: String): String = when {
    state.error != null -> "Connection dropped, retrying… ${state.pct}%"
    state.stage == "unpacking" -> "Unpacking voice model… ${state.pct}%"
    state.stage == "verifying" -> "Verifying voice model… ${state.pct}%"
    else -> "Getting the voice model (one time) · ${state.pct}% of $size"
}

private fun waitingDownloadMessage(waiting: String, size: String): String = if (waiting == "wifi") {
    "Voice runs fully offline after a one-time $size download. " +
        "It starts on Wi-Fi, or now from Settings › Voice."
} else {
    "Voice runs fully offline after a one-time $size download. Connect to the internet once to get it."
}

private fun readyDownloadState(current: VoiceState): VoiceState = when {
    current.downloadPct < 0 -> current.copy(offline = true)
    current.open && current.phase == VoiceState.Phase.PREPARING -> current.copy(
        offline = true,
        downloadPct = -1,
        phase = VoiceState.Phase.IDLE,
        message = "Model ready. Tap to dictate.",
    )
    else -> current.copy(offline = true, downloadPct = -1, message = "")
}

/** Idle local warmup is deliberately deferred and never required to start dictation. */
internal class VoiceModelPrewarmer(private val main: Handler, currentContext: () -> Context?) {
    @Volatile private var warmed = false

    private val task = Runnable {
        val app = currentContext() ?: return@Runnable
        val local = Prefs.engine(app) == Prefs.ENGINE_OFFLINE && Prefs.mode(app) == Prefs.MODE_DEVICE
        if (local && !warmed && Runtime.getRuntime().availableProcessors() >= MIN_CORES) warm(app)
    }

    fun schedule() {
        cancel()
        main.postDelayed(task, WARM_DELAY_MS)
    }

    fun cancel() {
        main.removeCallbacks(task)
    }

    private fun warm(app: Context) {
        Thread({
            runCatching {
                if (!ModelStore.ready(app)) return@runCatching
                val engine = CoreLoader.engine(app)
                if (!warmed) {
                    warmed = true
                    val duration = synchronized(CoreLoader.lock) { engine.warmup() }
                    if (BuildConfig.DEBUG) {
                        Log.i("HUMMING", "HUMMING_WARM variant=${CoreLoader.variant} warmup=$duration")
                    }
                }
            }
        }, "humming-warm").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private companion object {
        const val MIN_CORES = 4
        const val WARM_DELAY_MS = 3000L
    }
}
