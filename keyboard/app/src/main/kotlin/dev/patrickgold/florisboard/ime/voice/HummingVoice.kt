/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 *
 * The voice surface previews words in the IME only. The app editor is untouched until a safe, single final write.
 * A foreground service lets an on-device session finish while the keyboard is hidden without inserting elsewhere.
 */
package dev.patrickgold.florisboard.ime.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.humming.keyboard.AudioClip
import com.humming.keyboard.CoreLoader
import com.humming.keyboard.DictationAudioFocus
import com.humming.keyboard.DictationCaret
import com.humming.keyboard.DictationCursorGuard
import com.humming.keyboard.DictationOutput
import com.humming.keyboard.DictationRecovery
import com.humming.keyboard.DictationRoute
import com.humming.keyboard.LlmCleanup
import com.humming.keyboard.DictationPipeline
import com.humming.keyboard.DictationService
import com.humming.keyboard.DictationSounds
import com.humming.keyboard.HistoryStore
import com.humming.keyboard.ModelDownloader
import com.humming.keyboard.ModelStore
import com.humming.keyboard.OnlineSession
import com.humming.keyboard.PermissionActivity
import com.humming.keyboard.Prefs
import com.humming.keyboard.StreamingSession
import com.humming.keyboard.TranscriberUnavailable
import com.humming.keyboard.VoiceModels
import com.humming.keyboard.WavRecorder
import com.humming.keyboard.hasSelectedText
import com.humming.keyboard.readBestEffortContext
import com.humming.keyboard.readDictationCaret
import dev.patrickgold.florisboard.BuildConfig
import dev.patrickgold.florisboard.editorInstance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Suppress("LargeClass") // Coordinates microphone capture, recovery, preview, and final commit state.
object HummingVoice {
    private const val TAG = "HUMMING"
    private const val LEVEL_HISTORY = 96
    private const val UNDO_TTL_MS = 15_000L

    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private var recorder: WavRecorder? = null

    /** Online mode (opt-in): the phone's speech service instead of the on-device engine. */
    private var online: OnlineSession? = null
    private fun recording() = recorder != null || online != null

    private fun usesOfflineModel(app: Context): Boolean =
        Prefs.engine(app) == Prefs.ENGINE_OFFLINE && Prefs.mode(app) == Prefs.MODE_DEVICE
    private var session: StreamingSession? = null
    private var output: DictationOutput? = null
    private var route: DictationRoute? = null
    private var providerAtStart = LlmCleanup.Provider.OFF
    private var captureTicket = 0L
    private var startedTarget: DictationOutput.Target? = null
    private var captureCursor: DictationCursorGuard? = null
    private var audioFocus: DictationAudioFocus.Handle? = null
    private var finishingOnline: OnlineSession? = null
    private var viewVisible = false
    private var proposedRecovery = true

    @Volatile private var discardWhileFinishing = false
    private val recovery = DictationRecovery(SystemClock::elapsedRealtime)
    private val expireRecovery = Runnable {
        clearRecovery()
        refreshRecovery()
    }
    private val expireUndo = Runnable {
        _state.update { if (it.undoAvailable) it.copy(undoAvailable = false) else it }
    }

    /** Raw words of the recording being committed, before clean-up: what edit by voice reads (1.8). */
    private var spokenRaw = ""

    /** The keyboard's own last dictated commit and the field it went into (what "undo that" may remove). Kept
     *  across recordings; a different field (or a new input session of it) means there is nothing of ours. */
    private var lastCommit: String? = null
    private var lastCommitTarget: com.humming.keyboard.DictationOutput.Target? = null
    private var busy = false

    private val prewarmer = VoiceModelPrewarmer(main) { appContext }
    private var appContext: Context? = null

    val isOpen: Boolean get() = _state.value.open

    /** The long-press voice menu (Humming offline / Gboard voice). */
    private val _menu = MutableStateFlow(false)
    val menu: StateFlow<Boolean> = _menu.asStateFlow()
    fun showMenu(on: Boolean) {
        _menu.value = on
    }

    /**
     * The field that has input focus now (package, field id, input type, name, hint and input generation), or null
     * once input finished. Tracked by FlorisImeService on onStartInput/onFinishInput, never a stale EditorInfo.
     */
    private fun focusedTarget(): com.humming.keyboard.DictationOutput.Target? =
        dev.patrickgold.florisboard.FlorisImeService.currentDictationTarget

    /** Keyboard became visible: make sure the speech model is there (one-time download) and warm the engine. */
    fun onStartInputView(ctx: Context) {
        val app = ctx.applicationContext
        appContext = app
        viewVisible = true
        updatePrivateInput()
        // Keyboard shown again while still dictating: keep listening and re-attach. The draft is replayed only in the
        // same input session of the field where the dictation started. A fresh input generation is not the same
        // destination; an eligible final result can only be offered for explicit recovery.
        val active = recording() || busy
        if (active) output?.attach()
        val offlineModel = usesOfflineModel(app)
        _state.update {
            val offline = if (active) it.offline else offlineModel && ModelStore.ready(app)
            it.copy(clean = Prefs.cleanMode(app), offline = offline)
        }
        ModelDownloader.removeListener(modelListener)
        ModelDownloader.addListener(modelListener)
        refreshRecovery()
        if (!active && offlineModel && CoreLoader.whyUnavailable(app) == null) {
            if (ModelDownloader.ensure(app)) prewarmer.schedule()
        }
    }

    /**
     * Keyboard hidden mid-dictation (screen off, lock screen, another app): keep listening; only the user stops a
     * dictation (the panel's mic, or Stop in the notification). Nothing is typed while hidden; the words wait.
     */
    fun onFinishInputView() {
        viewVisible = false
        _menu.value = false
        prewarmer.cancel()
        // A final transcript can still arrive while the microphone is already off.
        if (recording() || busy) output?.detach() else close()
    }

    private val modelListener: (ModelDownloader.State) -> Unit = listener@{ st ->
        main.post {
            val app = appContext ?: return@post
            val m = ModelStore.current(app)
            if (!VoiceModels.canDisplayModelEvent(usesOfflineModel(app), recording() || busy, m.id, st.modelId)) {
                return@post
            }
            val previous = _state.value
            if (previous.phase == VoiceState.Phase.RECOVERABLE) return@post
            _state.update { modelDownloadFeedback(it, st, m.transferBytes) }
            if (!st.running && st.ready && previous.downloadPct >= 0) prewarmer.schedule(0L)
        }
    }

    fun toggleClean(ctx: Context) {
        val app = ctx.applicationContext
        val on = !Prefs.cleanMode(app)
        Prefs.get(app).edit().putBoolean(Prefs.KEY_CLEAN, on).apply()
        _state.update { it.copy(clean = on) }
    }

    /** The mic: open the panel and start listening (or stop, if already listening). */
    fun toggle(ctx: Context) {
        if (recording()) done() else start(ctx)
    }

    /** Hides the temporary "Undo dictation" Smartbar chip (called on normal typing or dismiss). */
    fun clearUndoChip() {
        main.removeCallbacks(expireUndo)
        _state.update { if (it.undoAvailable) it.copy(undoAvailable = false) else it }
    }

    /** Deletes our last committed dictation if it is still directly before the cursor in the same target field. */
    fun undoLastDictation() {
        clearUndoChip()
        val mine = lastCommit
        val sameTarget = lastCommitTarget != null && focusedTarget() == lastCommitTarget
        if (!mine.isNullOrEmpty() && sameTarget && !fieldForcesIncognito) {
            VoiceAudioHelpers.deleteLastDictationFromField(mine)
            lastCommit = null
            lastCommitTarget = null
        }
    }

    /** Stop from the notification (screen off / lock screen): the rest goes into the field if the keyboard is up. */
    private fun stopFromNotification() {
        if (recording()) stop(toField = output?.attached ?: false)
    }

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        appContext = app
        if (recording() || busy) return
        clearRecovery()
        clearUndoChip()
        val selected = DictationRoute.select(
            connected = Prefs.engine(app) == Prefs.ENGINE_ONLINE,
            mock = Prefs.mode(app) == Prefs.MODE_MOCK,
        )
        _state.update {
            VoiceState(
                open = true,
                phase = VoiceState.Phase.PREPARING,
                clean = Prefs.cleanMode(app),
                downloadPct = it.downloadPct,
                message = it.message,
                routeLabel = selected.label,
            )
        }
        if (!selected.canStart(fieldForcesIncognito, incognito(app))) {
            if (fieldForcesIncognito) {
                fail("Dictation isn't available in this sensitive field.")
            } else {
                fail("Connected dictation is off in incognito. Choose On-device in Voice settings.")
            }
            return
        }
        val tappedTarget = focusedTarget() ?: return fail("Choose a text field, then tap the mic again.")
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            app.startActivity(Intent(app, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fail("Allow the microphone, then tap the mic again.")
            return
        }
        val onlineMode = selected == DictationRoute.CONNECTED
        val streaming = selected == DictationRoute.ON_DEVICE
        val voiceModel = if (streaming) ModelStore.current(app) else null
        if (voiceModel != null) {
            CoreLoader.whyUnavailable(app)?.let {
                fail("Voice isn't available on this device: $it")
                return
            }
            ModelDownloader.removeListener(modelListener)
            ModelDownloader.addListener(modelListener)
            if (!ModelDownloader.ensure(app, voiceModel)) {
                showModelPreparation(voiceModel)
                return // The ready model never starts a microphone without a fresh tap.
            }
        }
        if (focusedTarget() != tappedTarget) return fail("The text field changed. Tap the mic again.")
        val startedIn = tappedTarget
        val ime = dev.patrickgold.florisboard.FlorisImeService
        val initialConn = ime.currentInputConnection() ?: return fail("Choose a text field, then tap the mic again.")
        fun liveConnection(): android.view.inputmethod.InputConnection? =
            ime.currentInputConnection()?.takeIf { focusedTarget() == startedIn && !fieldForcesIncognito }
        fun sameEditor() = liveConnection() != null
        fun readCaretFor(ic: android.view.inputmethod.InputConnection) =
            DictationCaret.readStable(::sameEditor, ic::readDictationCaret)
        val initial = when (val caret = readCaretFor(initialConn)) {
            is DictationCaret.Collapsed -> caret
            DictationCaret.Rejected.UNKNOWN -> null
            DictationCaret.Rejected.SELECTED -> return fail("Place the cursor without selecting text, then retry.")
            DictationCaret.Rejected.EDITOR_CHANGED -> return fail("The text field changed. Tap the mic again.")
        }
        val (before, after) = if (initial != null) {
            initial.before to initial.after
        } else {
            initialConn.readBestEffortContext()
        }
        val cursor = initial?.let { DictationCursorGuard(before, after, it.position) }
        captureCursor = cursor
        val glue = com.humming.keyboard.DictationJoin.glue(before)
        sessionIncognito = incognito(app)
        route = selected
        val chosenProvider = selected == DictationRoute.CONNECTED && LlmCleanup.enabled(app, sessionIncognito, "ready")
        providerAtStart = if (chosenProvider) {
            LlmCleanup.provider(app)
        } else {
            LlmCleanup.Provider.OFF
        }
        startedTarget = startedIn
        proposedRecovery = true
        discardWhileFinishing = false
        val ticket = ++captureTicket
        val dictionary = Prefs.dictionary(app)
        val s = if (voiceModel != null) {
            StreamingSession(app, voiceModel) { partial ->
                main.post { if (captureTicket == ticket) onPartial(partial) }
            }
        } else {
            null
        }
        output = DictationOutput(
            object : DictationOutput.Field {
                private fun verifiedConnection(): android.view.inputmethod.InputConnection? {
                    val ic = liveConnection() ?: return null
                    val ok = if (cursor != null) {
                        cursor.check(readCaretFor(ic))
                    } else {
                        !ic.hasSelectedText() && sameEditor()
                    }
                    return ic.takeIf { ok }
                }

                // Android may finalize composing text itself when the user moves focus or the caret.
                // Never place a live dictation preview in an application editor.
                override fun setComposing(text: String) = false

                override fun clearComposing() = Unit

                private fun remember(text: String?) {
                    lastCommit = text.takeUnless { dictationIncognito(app) }
                    lastCommitTarget = if (lastCommit == null) null else startedIn
                }

                @Suppress("ReturnCount")
                override fun commitFinal(text: String, replacesDraft: Boolean): Boolean {
                    val ic = verifiedConnection() ?: return false
                    runCatching { ic.finishComposingText() }
                    if (verifiedConnection() !== ic) return false
                    // Voice editing replaces text only when the spoken target is present; otherwise dictate normally.
                    val voiceEditOn = com.humming.keyboard.Prefs.voiceEdit(app)
                    // Commands are read from this recording's raw words, not the cleaned text (1.8).
                    val spoken = spokenRaw.ifBlank { text }
                    if (voiceEditOn && com.humming.keyboard.VoiceEdit.parse(spoken) != null) {
                        proposedRecovery = false
                        val ctxChars = com.humming.keyboard.VoiceEdit.CONTEXT_CHARS
                        val before = ic.getTextBeforeCursor(ctxChars, 0)?.toString() ?: ""
                        val truncated = before.length >= ctxChars
                        val r = com.humming.keyboard.VoiceEdit.voiceCommand(before, spoken, truncated)
                        ic.beginBatchEdit()
                        val done: Boolean
                        val o = r?.outcome
                        if (r == null) {
                            done = ic.commitText(text, 1)
                            if (done) remember(text)
                        } else if (o == null) {
                            // Undo only our own last dictation, still before the cursor in this same field.
                            val mine = lastCommit.takeIf { lastCommitTarget == startedIn }
                            val n = com.humming.keyboard.VoiceEdit.undoCount(before, mine)
                            if (n > 0) ic.deleteSurroundingText(n, 0)
                            remember(null)
                            done = true
                        } else {
                            val (del, put) = com.humming.keyboard.VoiceEdit.fieldEdit(before, o)
                            if (del > 0) ic.deleteSurroundingText(del, 0)
                            done = ic.commitText(put, 1)
                            remember(null)
                        }
                        ic.endBatchEdit()
                        return done
                    }
                    ic.beginBatchEdit()
                    val ok = ic.commitText(text, 1)
                    if (ok) remember(text)
                    ic.endBatchEdit()
                    if (!ok) {
                        // A false result is ambiguous unless the original editor context is still intact.
                        proposedRecovery = verifiedConnection() != null
                    }
                    return ok
                }
            },
            { p -> _state.update { it.copy(transcript = p) } },
            glue = glue,
            live = Prefs.liveTyping(app),
            adapt = { t -> com.humming.keyboard.DictationJoin.adapt(before, t, after, dictionary) },
            target = startedIn,
            editorDrafts = false,
            currentTarget = { focusedTarget() },
        )
        if (onlineMode) {
            val o = com.humming.keyboard.OnlineSession(
                app,
                onPartial = { p -> if (captureTicket == ticket) onOnlinePartial(app, p) },
                onLevel = { lv -> if (captureTicket == ticket && online != null) pushLevelValue(lv) },
            )
            val focus = DictationAudioFocus.acquire(app)
            if (!o.start()) {
                focus?.release()
                fail(
                    "Online speech unavailable: ${o.error ?: "no service"}. Use Offline in Voice settings.",
                )
                clearSession()
                return
            }
            audioFocus = focus
            online = o
            DictationService.onStopRequested = { main.post { stopFromNotification() } }
            DictationService.begin(app)
            DictationSounds.play(app, DictationSounds.Cue.START)
            _state.update {
                it.copy(
                    phase = VoiceState.Phase.LISTENING, startedAt = SystemClock.elapsedRealtime(),
                    transcript = "", message = "", levels = emptyList(), level = 0f, levelTick = 0L,
                    downloadPct = -1, offline = false, headset = null, incognito = dictationIncognito(app),
                )
            }
            return
        }
        levelMeter.reset()
        var mutedSamplesRemaining = VoiceAudioHelpers.headMuteSamples(app)
        // No length limit: the recorder streams until the user stops it; the generation guards queued callbacks.
        val r = WavRecorder(ctx = app, onChunk = { buf: ShortArray, n: Int ->
            mutedSamplesRemaining = VoiceAudioHelpers.dispatchMutedChunk(buf, n, mutedSamplesRemaining) { smpl, sz ->
                s?.feed(smpl, sz)
                pushLevel(smpl, sz, ticket)
            }
        })
        val focus = DictationAudioFocus.acquire(app)
        if (!r.start()) {
            focus?.release()
            s?.cancel()
            clearSession()
            fail("Couldn't open the microphone.")
            return
        }
        audioFocus = focus
        session = s
        recorder = r
        // Screen off or keyboard hidden must not end the dictation: foreground service + wake lock while the mic is on.
        DictationService.onStopRequested = { main.post { stopFromNotification() } }
        DictationService.begin(app)
        DictationSounds.play(app, DictationSounds.Cue.START)
        _state.update {
            it.copy(
                phase = VoiceState.Phase.LISTENING, startedAt = SystemClock.elapsedRealtime(),
                transcript = "", message = "", levels = emptyList(), level = 0f, levelTick = 0L, downloadPct = -1,
                offline = voiceModel != null && ModelStore.ready(app, voiceModel),
                headset = r.bluetoothName, incognito = dictationIncognito(app),
            )
        }
        if (BuildConfig.DEBUG) Log.i(TAG, "HUMMING_REC start streaming=$streaming")
    }

    private fun showModelPreparation(model: com.humming.keyboard.VoiceModel) {
        val status = ModelDownloader.state
        when {
            status.ready && status.modelId == model.id -> _state.update {
                it.copy(
                    offline = true,
                    downloadPct = -1,
                    phase = VoiceState.Phase.IDLE,
                    message = "Model ready. Tap to dictate.",
                )
            }
            !status.running -> _state.update { it.copy(phase = VoiceState.Phase.ERROR) }
            status.modelId != model.id -> {
                _state.update { it.copy(downloadPct = -1) }
                fail("Another voice model is downloading. Wait for it to finish, then retry.")
            }
            else -> {
                val size = VoiceModels.formatBytes(model.transferBytes)
                val msg = when (status.stage) {
                    "unpacking" -> "Unpacking voice model… ${status.pct}%"
                    "verifying" -> "Verifying voice model… ${status.pct}%"
                    else -> "Getting the voice model (one time) · ${status.pct}% of $size"
                }
                _state.update {
                    it.copy(
                        downloadPct = status.pct.coerceAtLeast(0),
                        message = msg,
                    )
                }
            }
        }
    }

    private fun onPartial(text: String) {
        if (session == null || focusedTarget() != startedTarget || !viewVisible) return
        output?.onPartial(text)
    }

    /** Online mode: the same on-device clean-up, personal dictionary and spoken commands as offline. */
    private fun onOnlinePartial(app: Context, raw: String) {
        if (online == null || focusedTarget() != startedTarget || !viewVisible) return
        output?.onPartial(cleanOnline(app, raw).text)
    }

    private fun pushLevelValue(lv: Float) {
        _state.update { st ->
            st.copy(level = lv, levels = (st.levels + lv).takeLast(LEVEL_HISTORY), levelTick = st.levelTick + 1L)
        }
    }

    private val levelMeter = VoiceLevelMeter()

    private fun pushLevel(buf: ShortArray, n: Int, ticket: Long) {
        val lv = levelMeter.accept(buf, n) ?: return
        main.post {
            if (captureTicket != ticket || !recording()) return@post
            _state.update { st ->
                val hist = (st.levels + lv).takeLast(LEVEL_HISTORY)
                st.copy(level = lv, levels = hist, levelTick = st.levelTick + 1L)
            }
        }
    }

    private fun fail(msg: String) {
        appContext?.let { DictationSounds.play(it, DictationSounds.Cue.ERROR) }
        _state.update { it.copy(open = true, phase = VoiceState.Phase.ERROR, message = msg, level = 0f) }
    }

    /** Stop (the mic orb, tapped again): the rest of the words go into the field. */
    fun done() {
        if (recording()) {
            stop(toField = output?.attached ?: true)
        } else if (!busy) {
            close()
        }
    }

    /** Cancel starts no final decode or new upload; it cannot recall audio already sent in Connected mode. */
    fun cancel() {
        clearRecovery()
        if (recording()) {
            stop(toField = false, discard = true)
        } else if (busy) {
            discardWhileFinishing = true
            output?.discard()
            finishingOnline?.cancel()
            close()
        } else {
            close()
        }
    }

    fun close() {
        if (recording()) {
            stop(toField = output?.attached ?: false)
            return
        }
        _state.update {
            VoiceState(
                clean = it.clean,
                downloadPct = it.downloadPct,
                offline = it.offline,
                message = if (it.downloadPct >= 0) it.message else "",
                routeLabel = it.routeLabel,
                undoAvailable = it.undoAvailable,
            )
        }
    }

    /** Set by the keyboard when its incognito mode is on (private fields, or the incognito toggle). */
    @Volatile var keyboardIncognito: Boolean = false
        set(value) {
            field = value
            if (value) updatePrivateInput()
        }

    /** Set on onStartInput, even when the keyboard view is not visible. */
    @Volatile var fieldForcesIncognito: Boolean = false
        set(value) {
            field = value
            if (value) updatePrivateInput()
        }

    fun incognito(ctx: Context): Boolean = keyboardIncognito || fieldForcesIncognito || Prefs.voiceIncognito(ctx)

    @Volatile private var sessionIncognito = false

    private fun dictationIncognito(ctx: Context): Boolean = sessionIncognito || incognito(ctx)

    fun onEditorChanged() {
        updatePrivateInput()
        if (startedTarget != null && focusedTarget() != startedTarget) {
            _state.update { it.copy(transcript = "") }
        }
        refreshRecovery()
    }

    fun onEditorSelectionChanged(start: Int, end: Int) {
        if (startedTarget != null && focusedTarget() == startedTarget) captureCursor?.observeCursor(start, end)
        if (_state.value.phase == VoiceState.Phase.RECOVERABLE) {
            val hasSelection = start >= 0 && end >= 0 && start != end
            refreshRecovery(reportedCursor = !hasSelection)
        }
    }

    fun onImeDestroyed() {
        viewVisible = false
        cancel()
    }

    private fun updatePrivateInput() {
        val app = appContext ?: return
        if (!incognito(app)) return
        if (route != null) sessionIncognito = true
        clearRecovery()
        lastCommit = null
        lastCommitTarget = null
        if (_state.value.phase == VoiceState.Phase.RECOVERABLE) close()
        // Don't leave a connected microphone running when Android moves into a private field.
        if (online != null || (fieldForcesIncognito && recording())) cancel()
    }

    private fun clearRecovery() {
        recovery.clear()
        main.removeCallbacks(expireRecovery)
    }

    private fun refreshRecovery(
        message: String = "Dictation not inserted. Place the cursor, then tap Insert.",
        reportedCursor: Boolean? = null,
    ) {
        val app = appContext ?: return
        val target = focusedTarget()
        if (!viewVisible || !recovery.visible(target?.packageName, incognito(app))) {
            if (_state.value.phase == VoiceState.Phase.RECOVERABLE) close()
            return
        }
        val editor by app.editorInstance()
        val selection = editor.activeContent.selection
        val ic = dev.patrickgold.florisboard.FlorisImeService.currentInputConnection()
        val canInsert = reportedCursor ?: (!selection.isSelectionMode && ic != null && !ic.hasSelectedText())
        _state.update {
            it.copy(
                open = true,
                phase = VoiceState.Phase.RECOVERABLE,
                transcript = "",
                recoveryCanInsert = canInsert,
                message = message,
            )
        }
    }

    fun discardRecoveredDraft() {
        clearRecovery()
        close()
    }

    fun insertRecoveredDraft() {
        val app = appContext ?: return
        if (recording() || busy || !viewVisible) return
        val ime = dev.patrickgold.florisboard.FlorisImeService
        val target = focusedTarget()
        val editor by app.editorInstance()
        val hasCursor = !editor.activeContent.selection.isSelectionMode &&
            ime.currentInputConnection()?.let { !it.hasSelectedText() } == true
        val inserted = recovery.insert(target?.packageName, incognito(app), hasCursor) { text ->
            val ic = ime.currentInputConnection()
            if (ic == null || focusedTarget() != target || ic.hasSelectedText()) {
                DictationRecovery.Insertion.NOT_ATTEMPTED
            } else {
                val before = ic.readBestEffortContext().first
                runCatching { ic.finishComposingText() }
                val put = com.humming.keyboard.DictationJoin.glue(before) + text
                if (ic.commitText(put, 1)) {
                    DictationRecovery.Insertion.INSERTED
                } else {
                    DictationRecovery.Insertion.UNCERTAIN
                }
            }
        }
        when (inserted) {
            DictationRecovery.Insertion.INSERTED -> discardRecoveredDraft()
            DictationRecovery.Insertion.NOT_ATTEMPTED -> {
                refreshRecovery("Place a cursor without selecting text, then tap Insert.")
            }
            DictationRecovery.Insertion.UNCERTAIN -> {
                clearRecovery()
                fail("Could not confirm insertion. Check the field before dictating again.")
            }
        }
    }

    private fun clearSession() {
        session = null
        output = null
        route = null
        startedTarget = null
        spokenRaw = ""
        captureCursor = null
        audioFocus?.release()
        audioFocus = null
        finishingOnline = null
        providerAtStart = LlmCleanup.Provider.OFF
        sessionIncognito = false
        busy = false
    }

    @Suppress("ReturnCount") // Invalid or cancelled state never runs the final decode.
    private fun stop(toField: Boolean, discard: Boolean = false) {
        if (!recording()) return
        val app = appContext ?: return
        val selected = route ?: return
        val capture = Capture(recorder, online, session, audioFocus)
        val finish = Finish(
            selected,
            providerAtStart,
            startedTarget?.packageName,
            dictationIncognito(app),
            toField,
            SystemClock.elapsedRealtime(),
        )
        output?.onStop()
        recorder = null
        online = null
        audioFocus = null
        ++captureTicket
        DictationService.end(app)
        DictationService.onStopRequested = null
        DictationSounds.play(app, if (discard) DictationSounds.Cue.CANCEL else DictationSounds.Cue.STOP)
        busy = true
        finishingOnline = capture.online

        _state.update {
            it.copy(phase = VoiceState.Phase.FINISHING, level = 0f, levels = emptyList(), open = !discard && it.open)
        }
        if (discard) {
            dropCapture(capture)
        } else {
            Thread({
                val startNs = System.nanoTime()
                val decoded = runCatching { decode(app, capture, finish) }
                val ms = (System.nanoTime() - startNs) / 1_000_000
                main.post { finishOnMain(app, finish, decoded, ms) }
            }, "humming-finish").start()
        }
    }

    private fun dropCapture(capture: Capture) {
        output?.discard()
        capture.online?.cancel()
        close()
        // AudioRecord.stop joins its capture thread; don't block the editor while the cancelled recorder unwinds.
        Thread({
            try {
                capture.recorder?.stop(keepAudio = false)
            } finally {
                capture.focus?.release()
                capture.stream?.cancel()
                main.post {
                    clearSession()
                    close()
                }
            }
        }, "humming-cancel").start()
    }

    private fun decode(app: Context, capture: Capture, finish: Finish): Decoded =
        decodeCapture(app, capture, finish) { decoded, instruction ->
            polishConnected(app, finish, decoded, instruction)
        }

    private fun polishConnected(app: Context, finish: Finish, decoded: Decoded, instruction: String?): Decoded {
        val privateNow = finish.keepPrivate || dictationIncognito(app)
        val routeAllowsText = finish.selected.canSendText(finish.provider != LlmCleanup.Provider.OFF, privateNow)
        val providerStillChosen = routeAllowsText && LlmCleanup.provider(app) == finish.provider
        val eligible =
            !discardWhileFinishing && providerStillChosen && LlmCleanup.enabled(app, privateNow, decoded.text)
        if (!eligible) return decoded

        main.post { if (!discardWhileFinishing) _state.update { it.copy(message = "AI clean-up…") } }
        val polished = if (discardWhileFinishing || dictationIncognito(app)) {
            null
        } else {
            runCatching {
                LlmCleanup.polish(app, decoded.text, instruction, expectedProvider = finish.provider)
            }.getOrNull()
        }
        return if (polished ==
            null
        ) {
            decoded
        } else {
            decoded.copy(text = polished, engine = decoded.engine + " + AI clean-up")
        }
    }

    private fun finishOnMain(app: Context, finish: Finish, result: Result<Decoded>, ms: Long) {
        if (discardWhileFinishing) {
            clearSession()
            close()
            return
        }
        result.onSuccess { applyFinal(app, finish, it, ms) }.onFailure { e ->
            output?.onFinal("")
            clearSession()
            fail("Couldn't transcribe: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun applyFinal(app: Context, finish: Finish, decoded: Decoded, ms: Long) {
        spokenRaw = decoded.raw
        val text = decoded.text
        val isPrivate = finish.keepPrivate || dictationIncognito(app)
        val undoOnly = finish.toField && text.isBlank() && Prefs.voiceEdit(app) &&
            com.humming.keyboard.VoiceEdit.parse(decoded.raw) == com.humming.keyboard.VoiceEdit.Command.Undo
        val inserted = output?.onFinal(if (undoOnly) decoded.raw else text, toField = finish.toField) == true
        val offer = !inserted && proposedRecovery && recovery.offer(text, finish.originalApp, isPrivate)
        if (offer) {
            main.removeCallbacks(expireRecovery)
            main.postDelayed(expireRecovery, DictationRecovery.TTL_MS)
        }
        if (BuildConfig.DEBUG) {
            Log.i(
                TAG,
                "HUMMING_FINAL engine=${decoded.engine} chars=${text.length} " +
                    "stop_to_insert_ms=${SystemClock.elapsedRealtime() - finish.stopAt} to_field=$inserted",
            )
        }
        clearSession()
        showDelivery(app, Delivery(inserted, isPrivate, undoOnly, offer), decoded, ms)
    }

    private fun showDelivery(app: Context, delivery: Delivery, decoded: Decoded, ms: Long) {
        if (delivery.inserted) {
            onInsertedDelivery(app, delivery, decoded, ms)
        } else {
            showNonInsertedDelivery(delivery, decoded.text)
        }
    }

    private fun showNonInsertedDelivery(delivery: Delivery, text: String) {
        when {
            delivery.offer -> {
                close()
                refreshRecovery()
            }
            text.isBlank() && !delivery.undoOnly && viewVisible -> _state.update {
                it.copy(
                    phase = VoiceState.Phase.NO_SPEECH,
                    transcript = "",
                    message = "No speech heard. Tap the mic to try again.",
                )
            }
            !delivery.isPrivate && viewVisible && text.isNotBlank() -> {
                fail("Could not confirm insertion. Check the field before dictating again.")
            }
            else -> close()
        }
    }

    private fun onInsertedDelivery(app: Context, delivery: Delivery, decoded: Decoded, ms: Long) {
        val text = decoded.text
        DictationSounds.play(app, DictationSounds.Cue.DONE)
        close()
        if (!delivery.isPrivate && text.isNotBlank()) {
            if (!delivery.undoOnly) {
                main.removeCallbacks(expireUndo)
                _state.update { it.copy(undoAvailable = true) }
                main.postDelayed(expireUndo, UNDO_TTL_MS)
            }
            Thread({
                runCatching { HistoryStore(app).add(text, decoded.engine, ms, decoded.clip) }
            }, "humming-history").start()
        }
    }

    /** Screenshot/preview hook: a mid-dictation state with fake levels. */
    fun previewListening(text: String, clean: Boolean = true) {
        _state.value = VoiceMeterPreview.state(text, clean, LEVEL_HISTORY)
    }
}

private object VoiceAudioHelpers {
    const val VOICE_MS_PER_SECOND = 1000L

    fun headMuteSamples(app: Context): Int = if (Prefs.soundCues(app)) {
        (WavRecorder.SAMPLE_RATE * DictationSounds.HEAD_MUTE_MS / VOICE_MS_PER_SECOND).toInt()
    } else {
        0
    }

    fun dispatchMutedChunk(buf: ShortArray, n: Int, remaining: Int, deliver: (ShortArray, Int) -> Unit): Int = when {
        remaining <= 0 -> {
            deliver(buf, n)
            0
        }
        n <= remaining -> remaining - n
        else -> {
            val trimmed = buf.copyOfRange(remaining, n)
            deliver(trimmed, trimmed.size)
            0
        }
    }

    fun deleteLastDictationFromField(mine: String) {
        val ic = dev.patrickgold.florisboard.FlorisImeService.currentInputConnection() ?: return
        val before = ic.getTextBeforeCursor(com.humming.keyboard.VoiceEdit.CONTEXT_CHARS, 0)?.toString() ?: return
        val n = com.humming.keyboard.VoiceEdit.undoCount(before, mine)
        if (n > 0) {
            ic.beginBatchEdit()
            ic.deleteSurroundingText(n, 0)
            ic.endBatchEdit()
        }
    }
}

private fun cleanOnline(app: Context, raw: String): com.humming.keyboard.VoiceCommands.Result {
    val dict = Prefs.dictionary(app)
    val pairs = Prefs.replacements(app)
    val t = if (Prefs.cleanMode(app)) {
        val needsCb = pairs.any { (_, w) -> w.contains("{clipboard}", ignoreCase = true) }
        val clip = if (needsCb && !HummingVoice.incognito(app)) readClipboardPlainText(app) else null
        com.humming.keyboard.TextCleanup.apply(
            raw,
            com.humming.keyboard.TextCleanup.CleanupOptions(
                dictionary = dict,
                strict = Prefs.accuracyMode(app),
                fillers = Prefs.removeFillers(app),
                replacements = pairs,
                clipboard = clip,
            ),
        )
    } else {
        com.humming.keyboard.TextCleanup.applyDictionary(
            com.humming.keyboard.TextCleanup.replacePhrases(raw, pairs),
            dict,
        )
    }
    val commandResult = com.humming.keyboard.VoiceCommands.apply(t)
    return commandResult.copy(text = com.humming.keyboard.EnglishBangla.forKeyboard(app, commandResult.text))
}

private fun readClipboardPlainText(app: Context): String? = runCatching {
    val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
    val clip = cm?.primaryClip ?: return@runCatching null
    if (clip.itemCount == 0) return@runCatching null
    clip.getItemAt(0)?.coerceToText(app)?.toString()?.takeIf { it.isNotBlank() }
}.getOrNull()

private data class Capture(
    val recorder: WavRecorder?,
    val online: OnlineSession?,
    val stream: StreamingSession?,
    val focus: DictationAudioFocus.Handle? = null,
)

private data class Finish(
    val selected: DictationRoute,
    val provider: LlmCleanup.Provider,
    val originalApp: String?,
    val keepPrivate: Boolean,
    val toField: Boolean,
    val stopAt: Long,
)

private data class Decoded(val text: String, val engine: String, val raw: String, val clip: AudioClip)

private data class Delivery(val inserted: Boolean, val isPrivate: Boolean, val undoOnly: Boolean, val offer: Boolean)

private fun decodeCapture(
    app: Context,
    capture: Capture,
    finish: Finish,
    polish: (Decoded, String?) -> Decoded,
): Decoded {
    val retain = !finish.keepPrivate || finish.selected == DictationRoute.TEST
    val clip = try {
        capture.recorder?.stop(keepAudio = retain) ?: AudioClip(ByteArray(0), WavRecorder.SAMPLE_RATE)
    } finally {
        if (finish.selected != DictationRoute.CONNECTED) capture.focus?.release()
    }
    return when (finish.selected) {
        DictationRoute.CONNECTED -> {
            val recognizer = checkNotNull(capture.online)
            val raw = try {
                recognizer.finish()
            } finally {
                capture.focus?.release()
            }
            if (raw.isBlank() && recognizer.error != null) {
                throw TranscriberUnavailable(recognizer.error.orEmpty())
            }
            val result = cleanOnline(app, raw)
            val decoded = Decoded(result.text, "online · speech service", raw, clip)
            polish(decoded, result.instruction)
        }
        DictationRoute.ON_DEVICE -> {
            val result = checkNotNull(capture.stream).finish()
            if (result.text.isBlank() && result.error != null) throw TranscriberUnavailable(result.error)
            Decoded(result.text, "on-device · ${CoreLoader.variant}", result.raw, clip)
        }
        DictationRoute.TEST -> {
            val result = DictationPipeline.runTest(clip)
            Decoded(result.text, result.engine, result.raw, clip)
        }
    }
}

/* ----------------------------------------------------------------------------------------------------------------
 * UI
 * -------------------------------------------------------------------------------------------------------------- */

/** Atelier Ink & Alabaster palette; surfaces follow the keyboard theme's day/night. */
@Suppress("MagicNumber")
data class HummingPalette(
    val background: Color,
    val surface: Color,
    val onBackground: Color,
    val secondary: Color,
    val accentStart: Color,
    val accentEnd: Color,
    val onAccent: Color,
    val rec: Color,
    val ok: Color = Color(0xFF15693F),
    /** Accent for small text and icons on accent-tinted surfaces: meets 4.5:1 there (docs/BRAND.md tokens). */
    val accentText: Color = accentStart,
) {
    val accentBrush: Brush get() = Brush.linearGradient(listOf(accentStart, accentEnd))

    companion object {
        val Light = HummingPalette(
            background = Color(0xFFF2EFEA), surface = Color(0xFFFFFFFF), onBackground = Color(0xFF181715),
            secondary = Color(0xFF5C5750), accentStart = Color(0xFFC83E67), accentEnd = Color(0xFF9E295E),
            onAccent = Color.White, rec = Color(0xFFC42344), ok = Color(0xFF15693F), accentText = Color(0xFF9A2B4B),
        )
        val Dark = HummingPalette(
            background = Color(0xFF0E0D0F), surface = Color(0xFF161518), onBackground = Color(0xFFF4F1EC),
            secondary = Color(0xFFB5AFA7), accentStart = Color(0xFFE56B8A), accentEnd = Color(0xFFC23E61),
            onAccent = Color.White, rec = Color(0xFFFF5270), ok = Color(0xFF56D496), accentText = Color(0xFFEE7D99),
        )
    }
}

private const val MIC_HOLD_MS = 350L
private const val MIC_SLIDE_DP = 14
private const val MIC_PRESS_SCALE = 0.88f
private const val MIC_SPRING_DAMPING = 0.45f
private const val MIC_SPRING_STIFFNESS = 600f
private const val MIC_ICON_RATIO = 0.56f

private enum class MicGestureOutcome {
    PENDING,
    PUSH_TO_TALK,
    SLID,
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.runMicGesture(
    context: Context,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    slideSlopPx: Float,
    onPressed: (Boolean) -> Unit,
) {
    val down = awaitFirstDown(requireUnconsumed = false)
    down.consume()
    onPressed(true)
    val deadline = down.uptimeMillis + MIC_HOLD_MS
    var outcome = MicGestureOutcome.PENDING
    try {
        while (outcome == MicGestureOutcome.PENDING) {
            val remaining = (deadline - SystemClock.uptimeMillis()).coerceAtLeast(1L)
            val event = withTimeoutOrNull(remaining) { awaitPointerEvent() }
            if (event == null) {
                outcome = MicGestureOutcome.PUSH_TO_TALK
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                HummingVoice.start(context)
                waitForUpOrCancellation()?.consume()
            } else {
                outcome = processMicPointerEvent(event, down.id, down.position, slideSlopPx, context, haptic)
            }
        }
    } finally {
        onPressed(false)
        if (outcome == MicGestureOutcome.PUSH_TO_TALK) HummingVoice.done()
    }
}

@Suppress("LongParameterList")
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.processMicPointerEvent(
    event: androidx.compose.ui.input.pointer.PointerEvent,
    pointerId: androidx.compose.ui.input.pointer.PointerId,
    downPos: androidx.compose.ui.geometry.Offset,
    slideSlopPx: Float,
    context: Context,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
): MicGestureOutcome {
    val change = event.changes.firstOrNull { it.id == pointerId }
    return when {
        change == null -> MicGestureOutcome.PENDING
        !change.pressed -> {
            change.consume()
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            HummingVoice.toggle(context)
            MicGestureOutcome.SLID
        }
        (change.position - downPos).getDistance() > slideSlopPx -> {
            change.consume()
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (com.humming.keyboard.GboardHandoff.available(context)) {
                HummingVoice.showMenu(true)
            } else {
                openVoiceSettings(context)
            }
            waitForUpOrCancellation()?.consume()
            MicGestureOutcome.SLID
        }
        else -> MicGestureOutcome.PENDING
    }
}

/** The hero mic in the Smartbar: tap to toggle, hold for push-to-talk, slide for voice engine options. */
@Composable
fun HummingMicButton(isNight: Boolean, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val p = if (isNight) HummingPalette.Dark else HummingPalette.Light
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (pressed) MIC_PRESS_SCALE else 1f,
        spring(dampingRatio = MIC_SPRING_DAMPING, stiffness = MIC_SPRING_STIFFNESS),
        label = "micPress",
    )
    val slideSlopPx = with(density) { MIC_SLIDE_DP.dp.toPx() }
    Box(
        modifier = modifier
            .padding(horizontal = 1.dp)
            .fillMaxHeight()
            .widthIn(min = 48.dp)
            .pointerInput(context, slideSlopPx) {
                awaitEachGesture { runMicGesture(context, haptic, slideSlopPx) { pressed = it } }
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "Dictate with Humming. Hold to talk, slide for more voice options"
                onClick {
                    HummingVoice.toggle(context)
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(p.accentBrush),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Mic,
                contentDescription = null,
                tint = p.onAccent,
                modifier = Modifier.size(size * MIC_ICON_RATIO),
            )
        }
    }
}

/** Settings > Voice (model download and management). */
fun openVoiceSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("ui://florisboard/settings/voice"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Long-press on the mic: pick the voice engine. Shown over the keys; tap outside to dismiss. */
@Composable
fun VoiceEngineMenu(isNight: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val p = if (isNight) HummingPalette.Dark else HummingPalette.Light
    val st by HummingVoice.state.collectAsState()
    Box(
        modifier = modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))
            .clickable(
                indication = null,
                interactionSource = remember {
                    MutableInteractionSource()
                },
            ) { HummingVoice.showMenu(false) },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier.padding(top = 10.dp, start = 14.dp, end = 14.dp).fillMaxWidth()
                .shadow(8.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(p.surface)
                .padding(vertical = 8.dp),
        ) {
            Text(
                "Dictate with",
                color = p.secondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            )
            val onlineEngine = com.humming.keyboard.Prefs.engine(context) == com.humming.keyboard.Prefs.ENGINE_ONLINE
            EngineRow(
                p,
                "Humming",
                if (onlineEngine) "Online · uses the phone's speech service" else "Offline · on this phone · private",
                brush = p.accentBrush,
            ) {
                HummingVoice.showMenu(false)
                HummingVoice.start(context)
            }
            EngineRow(
                p,
                "Gboard voice typing",
                "Google's voice typing (Rambler on Pixel). Gboard's keyboard button brings you back.",
                brush = Brush.linearGradient(listOf(Color(0xFF4285F4), Color(0xFF34A853))),
            ) {
                HummingVoice.showMenu(false)
                dev.patrickgold.florisboard.FlorisImeService.switchToGboardVoice()
            }
        }
    }
}

@Composable
private fun EngineRow(p: HummingPalette, title: String, subtitle: String, brush: Brush, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(brush), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.onBackground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = p.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}
