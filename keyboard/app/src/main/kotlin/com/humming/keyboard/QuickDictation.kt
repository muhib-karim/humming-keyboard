/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.ime.voice.DarkVoiceStrip
import dev.patrickgold.florisboard.ime.voice.LightVoiceStrip
import dev.patrickgold.florisboard.ime.voice.VoiceFeedback
import dev.patrickgold.florisboard.ime.voice.VoiceLevelMeter
import dev.patrickgold.florisboard.ime.voice.VoiceState
import dev.patrickgold.florisboard.ime.voice.openVoiceSettings
import dev.patrickgold.florisboard.ime.voice.voiceCancelButton
import dev.patrickgold.florisboard.ime.voice.voiceCapsuleWell
import dev.patrickgold.florisboard.ime.voice.voiceFinishButton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Opt-in Quick Settings tile launcher helper (disabled by default in manifest). */
object QuickDictationTileToggle {
    fun component(ctx: Context): ComponentName = ComponentName(ctx.applicationContext, QuickDictationTile::class.java)

    fun isEnabled(ctx: Context): Boolean {
        val state = ctx.packageManager.getComponentEnabledSetting(component(ctx))
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    fun setEnabled(ctx: Context, enabled: Boolean) {
        val app = ctx.applicationContext
        val newState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        app.packageManager.setComponentEnabledSetting(
            component(app),
            newState,
            PackageManager.DONT_KILL_APP,
        )
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = app.getSystemService(StatusBarManager::class.java)
            sbm?.requestAddTileService(
                component(app),
                "Humming Dictate",
                Icon.createWithResource(app, android.R.drawable.ic_btn_speak_now),
                app.mainExecutor,
                {},
            )
        }
    }
}

/** Opt-in Quick Settings tile that opens [QuickDictationActivity] offline. */
class QuickDictationTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Dictate"
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, QuickDictationActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** Translucent offline bottom-sheet dictation activity launched from the Quick Settings tile. */
class QuickDictationActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private val sheetState = MutableStateFlow(VoiceState(open = true, phase = VoiceState.Phase.PREPARING))
    private val levelMeter = VoiceLevelMeter()
    private var audioFocus: DictationAudioFocus.Handle? = null
    private var recorder: WavRecorder? = null
    private var session: StreamingSession? = null
    private var mutedSamplesRemaining = 0
    private var closed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by sheetState.collectAsState()
            val isNight = isSystemInDarkTheme()
            quickDictationSheet(
                state = state,
                isNight = isNight,
                onCancel = ::cancelAndFinish,
                onDone = ::finishAndCopy,
                onStart = ::startRecording,
                onErrorTap = {
                    openVoiceSettings(this)
                    finish()
                },
            )
        }
        startRecording()
    }

    override fun onDestroy() {
        closed = true
        window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stopCaptureSilently()
        super.onDestroy()
    }

    private fun startRecording() {
        if (recorder != null) return
        val app = applicationContext
        val blocker = quickDictationBlocker(app)
        if (blocker != null) {
            failSheet(blocker)
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        } else {
            openRecorderAndStart(app, ModelStore.current(app))
        }
    }

    private fun openRecorderAndStart(app: Context, model: VoiceModel) {
        levelMeter.reset()
        mutedSamplesRemaining = if (Prefs.soundCues(app)) {
            (WavRecorder.SAMPLE_RATE * DictationSounds.HEAD_MUTE_MS / MS_PER_SECOND).toInt()
        } else {
            0
        }
        val s = StreamingSession(app, model) { partial ->
            main.post {
                if (!closed) sheetState.update { it.copy(transcript = partial) }
            }
        }
        val r = WavRecorder(ctx = app, onChunk = { buf, n ->
            mutedSamplesRemaining = deliverQuickChunk(s, buf, n, mutedSamplesRemaining, ::updateLevel)
        })
        val focus = DictationAudioFocus.acquire(app)
        if (!r.start()) {
            focus?.release()
            s.cancel()
            failSheet("Couldn't open the microphone")
            return
        }
        audioFocus = focus
        session = s
        recorder = r
        DictationSounds.play(app, DictationSounds.Cue.START)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sheetState.value = VoiceState(
            open = true,
            phase = VoiceState.Phase.LISTENING,
            startedAt = SystemClock.elapsedRealtime(),
            offline = true,
            incognito = Prefs.voiceIncognito(app),
        )
    }

    private fun updateLevel(buf: ShortArray, n: Int) {
        val lv = levelMeter.accept(buf, n) ?: return
        main.post {
            if (closed || recorder == null) return@post
            sheetState.update { st ->
                st.copy(
                    level = lv,
                    levels = (st.levels + lv).takeLast(LEVEL_HISTORY),
                    levelTick = st.levelTick + 1L,
                )
            }
        }
    }

    private fun finishAndCopy() {
        val r = recorder ?: return
        val s = session ?: return
        val focus = audioFocus
        recorder = null
        session = null
        audioFocus = null
        DictationSounds.play(this, DictationSounds.Cue.STOP)
        sheetState.update { it.copy(phase = VoiceState.Phase.FINISHING, level = 0f, levels = emptyList()) }
        Thread({
            val result = runCatching {
                try {
                    r.stop(keepAudio = false)
                } finally {
                    focus?.release()
                }
                s.finish()
            }
            main.post {
                if (closed) return@post
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                result.onSuccess { res -> copyAndClose(res.text) }
                    .onFailure { err ->
                        DictationSounds.play(this, DictationSounds.Cue.ERROR)
                        failSheet(err.message ?: "Could not transcribe")
                    }
            }
        }, "humming-quick-finish").start()
    }

    private fun copyAndClose(text: String) {
        if (text.isBlank()) {
            sheetState.update {
                it.copy(phase = VoiceState.Phase.NO_SPEECH, message = "No speech heard")
            }
            main.postDelayed({ if (!closed) finish() }, CLOSE_DELAY_MS)
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Dictation", text))
        DictationSounds.play(this, DictationSounds.Cue.DONE)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private fun cancelAndFinish() {
        DictationSounds.play(this, DictationSounds.Cue.CANCEL)
        stopCaptureSilently()
        finish()
    }

    private fun stopCaptureSilently() {
        val r = recorder
        val s = session
        val focus = audioFocus
        recorder = null
        session = null
        audioFocus = null
        if (r != null || s != null) {
            Thread({
                try {
                    runCatching { r?.stop(keepAudio = false) }
                } finally {
                    focus?.release()
                    runCatching { s?.cancel() }
                }
            }, "humming-quick-cancel").start()
        } else {
            focus?.release()
        }
    }

    private fun failSheet(message: String) {
        window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        DictationSounds.play(this, DictationSounds.Cue.ERROR)
        sheetState.update { it.copy(phase = VoiceState.Phase.ERROR, message = message, level = 0f) }
    }

    private companion object {
        const val LEVEL_HISTORY = 96
        const val MS_PER_SECOND = 1000L
        const val CLOSE_DELAY_MS = 1200L
    }
}

private fun deliverQuickChunk(
    s: StreamingSession,
    buf: ShortArray,
    n: Int,
    mutedRemaining: Int,
    onLevel: (ShortArray, Int) -> Unit,
): Int = when {
    mutedRemaining <= 0 -> {
        s.feed(buf, n)
        onLevel(buf, n)
        0
    }
    n <= mutedRemaining -> mutedRemaining - n
    else -> {
        val trimmed = buf.copyOfRange(mutedRemaining, n)
        s.feed(trimmed, trimmed.size)
        onLevel(trimmed, trimmed.size)
        0
    }
}

private fun quickDictationBlocker(app: Context): String? {
    val unavailable = CoreLoader.whyUnavailable(app)
    return when {
        unavailable != null -> "Voice unavailable: $unavailable"
        !ModelStore.ready(app, ModelStore.current(app)) -> "Download the voice model in Settings › Voice"
        else -> null
    }
}

private const val SCRIM_ALPHA = 0.28f
private const val SHEET_HEIGHT_DP = 52
private const val SHEET_CORNER_DP = 26

@Suppress("LongParameterList")
@Composable
private fun quickDictationSheet(
    state: VoiceState,
    isNight: Boolean,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    onStart: () -> Unit,
    onErrorTap: () -> Unit,
) {
    val colors = if (isNight) DarkVoiceStrip else LightVoiceStrip
    val feedback = VoiceFeedback.from(state.phase, state.downloadPct)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = SCRIM_ALPHA))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onCancel,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 20.dp)
                .height(SHEET_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(SHEET_CORNER_DP.dp))
                .background(colors.bg)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                )
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            voiceCapsuleWell(
                state = state,
                feedback = feedback,
                colors = colors,
                onErrorTap = onErrorTap,
                modifier = Modifier.weight(1f),
            )
            voiceCancelButton(colors = colors, onClick = onCancel)
            voiceFinishButton(feedback = feedback, colors = colors, onStart = onStart, onDone = onDone)
        }
    }
}
