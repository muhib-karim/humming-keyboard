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
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.humming.keyboard.AudioClip
import com.humming.keyboard.CoreLoader
import com.humming.keyboard.DictationOutput
import com.humming.keyboard.DictationCursorGuard
import com.humming.keyboard.DictationRecovery
import com.humming.keyboard.DictationRoute
import com.humming.keyboard.LlmCleanup
import com.humming.keyboard.DictationPipeline
import com.humming.keyboard.DictationService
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
import dev.patrickgold.florisboard.BuildConfig
import dev.patrickgold.florisboard.editorInstance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object HummingVoice {
    private const val TAG = "HUMMING"
    private const val LEVEL_HISTORY = 40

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
    private var finishingOnline: OnlineSession? = null
    private var viewVisible = false
    private var proposedRecovery = true

    @Volatile private var discardWhileFinishing = false
    private val recovery = DictationRecovery(SystemClock::elapsedRealtime)
    private val expireRecovery = Runnable {
        clearRecovery()
        refreshRecovery()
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
            _state.update { modelDownloadFeedback(it, st, m.downloadBytes) }
            if (!st.running && st.ready && previous.downloadPct >= 0) prewarmer.schedule()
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

    /** Stop from the notification (screen off / lock screen): the rest goes into the field if the keyboard is up. */
    private fun stopFromNotification() {
        if (recording()) stop(toField = output?.attached ?: false)
    }

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        appContext = app
        if (recording() || busy) return
        clearRecovery()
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
        val editor by app.editorInstance()
        val ime = dev.patrickgold.florisboard.FlorisImeService
        val connection = ime.currentInputConnection() ?: return fail("Choose a text field, then tap the mic again.")
        val range = DictationCursorGuard.CONTEXT_CHARS
        if (!editor.activeContent.selection.isCursorMode) {
            fail("Place the cursor without selecting text, then retry.")
            return
        }
        val before = connection.getTextBeforeCursor(range, 0)?.toString()
            ?: return fail("This editor does not expose a safe insertion point.")
        val after = connection.getTextAfterCursor(range, 0)?.toString()
            ?: return fail("This editor does not expose a safe insertion point.")
        val cursor = DictationCursorGuard(before, after, editor.activeContent.selection.start)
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
                private fun ic(): android.view.inputmethod.InputConnection? {
                    if (focusedTarget() != startedIn || ime.currentInputConnection() !== connection) return null
                    return connection.takeIf {
                        cursor.check(
                            it.getTextBeforeCursor(range, 0)?.toString(),
                            it.getTextAfterCursor(range, 0)?.toString(),
                            editor.activeContent.selection.isCursorMode && it.getSelectedText(0).isNullOrEmpty(),
                            editor.activeContent.selection.start,
                        )
                    }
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
                    val ic = ic()
                    if (ic == null || !ic.finishComposingText()) return false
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
                        proposedRecovery = ic() != null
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
            if (!o.start()) {
                fail(
                    "Online speech unavailable: ${o.error ?: "no service"}. Use Offline in Voice settings.",
                )
                clearSession()
                return
            }
            online = o
            DictationService.onStopRequested = { main.post { stopFromNotification() } }
            DictationService.begin(app)
            _state.update {
                it.copy(
                    phase = VoiceState.Phase.LISTENING, startedAt = SystemClock.elapsedRealtime(),
                    transcript = "", message = "", levels = emptyList(), level = 0f, downloadPct = -1,
                    offline = false, headset = null, incognito = dictationIncognito(app),
                )
            }
            return
        }
        levelMeter.reset()
        // No length limit: the recorder streams until the user stops it; the generation guards queued callbacks.
        val r = WavRecorder(ctx = app, onChunk = { buf: ShortArray, n: Int ->
            s?.feed(buf, n)
            pushLevel(buf, n, ticket)
        })
        if (!r.start()) {
            s?.cancel()
            clearSession()
            fail("Couldn't open the microphone.")
            return
        }
        session = s
        recorder = r
        // Screen off or keyboard hidden must not end the dictation: foreground service + wake lock while the mic is on.
        DictationService.onStopRequested = { main.post { stopFromNotification() } }
        DictationService.begin(app)
        _state.update {
            it.copy(
                phase = VoiceState.Phase.LISTENING, startedAt = SystemClock.elapsedRealtime(),
                transcript = "", message = "", levels = emptyList(), level = 0f, downloadPct = -1,
                offline = voiceModel != null && ModelStore.ready(app, voiceModel),
                headset = r.bluetoothName, incognito = dictationIncognito(app),
            )
        }
        if (BuildConfig.DEBUG) Log.i(TAG, "HUMMING_REC start streaming=$streaming")
    }

    private fun showModelPreparation(model: com.humming.keyboard.VoiceModel) {
        val status = ModelDownloader.state
        when {
            !status.running -> _state.update { it.copy(phase = VoiceState.Phase.ERROR) }
            status.modelId != model.id -> {
                _state.update { it.copy(downloadPct = -1) }
                fail("Another voice model is downloading. Wait for it to finish, then retry.")
            }
            else -> {
                val size = VoiceModels.formatBytes(model.downloadBytes)
                _state.update {
                    it.copy(
                        downloadPct = status.pct.coerceAtLeast(0),
                        message = "Getting the voice model (one time) · ${status.pct}% of $size",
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
        _state.update { st -> st.copy(level = lv, levels = (st.levels + lv).takeLast(LEVEL_HISTORY)) }
    }

    private val levelMeter = VoiceLevelMeter()

    private fun pushLevel(buf: ShortArray, n: Int, ticket: Long) {
        val lv = levelMeter.accept(buf, n) ?: return
        main.post {
            if (captureTicket != ticket || !recording()) return@post
            _state.update { st ->
                val hist = (st.levels + lv).takeLast(LEVEL_HISTORY)
                st.copy(level = lv, levels = hist)
            }
        }
    }

    private fun fail(msg: String) {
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
            refreshRecovery(reportedCursor = start >= 0 && start == end)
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
        _state.update {
            it.copy(
                open = true,
                phase = VoiceState.Phase.RECOVERABLE,
                transcript = "",
                recoveryCanInsert = reportedCursor ?: editor.activeContent.selection.isCursorMode,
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
        val hasCursor = editor.activeContent.selection.isCursorMode
        val inserted = recovery.insert(target?.packageName, incognito(app), hasCursor) { text ->
            val ic = ime.currentInputConnection()
            if (ic == null || focusedTarget() != target || !ic.getSelectedText(0).isNullOrEmpty()) {
                DictationRecovery.Insertion.NOT_ATTEMPTED
            } else {
                val before = ic.getTextBeforeCursor(DictationCursorGuard.CONTEXT_CHARS, 0)?.toString()
                if (before == null || !ic.finishComposingText()) {
                    DictationRecovery.Insertion.NOT_ATTEMPTED
                } else {
                    val put = com.humming.keyboard.DictationJoin.glue(before) + text
                    if (ic.commitText(put, 1)) {
                        DictationRecovery.Insertion.INSERTED
                    } else {
                        DictationRecovery.Insertion.UNCERTAIN
                    }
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
        val capture = Capture(recorder, online, session)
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
        ++captureTicket
        DictationService.end(app)
        DictationService.onStopRequested = null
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
        val text = decoded.text
        when {
            delivery.inserted -> {
                close()
                if (!delivery.isPrivate && text.isNotBlank()) {
                    Thread({
                        runCatching { HistoryStore(app).add(text, decoded.engine, ms, decoded.clip) }
                    }, "humming-history").start()
                }
            }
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

    /** Screenshot/preview hook: a mid-dictation state with fake levels. */
    fun previewListening(text: String, clean: Boolean = true) {
        _state.value = VoiceMeterPreview.state(text, clean, LEVEL_HISTORY)
    }
}

private fun cleanOnline(app: Context, raw: String): com.humming.keyboard.VoiceCommands.Result {
    val dict = Prefs.dictionary(app)
    val pairs = Prefs.replacements(app)
    val t = if (Prefs.cleanMode(app)) {
        com.humming.keyboard.TextCleanup.apply(raw, dict, Prefs.accuracyMode(app), Prefs.removeFillers(app), pairs)
    } else {
        com.humming.keyboard.TextCleanup.applyDictionary(
            com.humming.keyboard.TextCleanup.replacePhrases(raw, pairs),
            dict,
        )
    }
    return com.humming.keyboard.VoiceCommands.apply(t)
}

private data class Capture(val recorder: WavRecorder?, val online: OnlineSession?, val stream: StreamingSession?)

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
    val clip = capture.recorder?.stop(keepAudio = retain) ?: AudioClip(ByteArray(0), WavRecorder.SAMPLE_RATE)
    return when (finish.selected) {
        DictationRoute.CONNECTED -> {
            val recognizer = checkNotNull(capture.online)
            val raw = recognizer.finish()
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

/** Humming palette. The accent gradient is the brand; surfaces follow the keyboard theme's day/night. */
data class HummingPalette(
    val background: Color,
    val surface: Color,
    val onBackground: Color,
    val secondary: Color,
    val accentStart: Color,
    val accentEnd: Color,
    val onAccent: Color,
    val rec: Color,
    val ok: Color = Color(0xFF1E9E5A),
    /** Accent for small text and icons on accent-tinted surfaces: meets 4.5:1 there (docs/BRAND.md tokens). */
    val accentText: Color = accentStart,
) {
    val accentBrush: Brush get() = Brush.linearGradient(listOf(accentStart, accentEnd))

    companion object {
        val Light = HummingPalette(
            background = Color(0xFFEEF0F5), surface = Color(0xFFFFFFFF), onBackground = Color(0xFF11131A),
            // 1.7 contrast pass: secondary and ok darkened so 12-13sp pill text meets 4.5:1 on its tinted pill.
            secondary = Color(0xFF545A6A), accentStart = Color(0xFFE5486B), accentEnd = Color(0xFFCA349C),
            onAccent = Color.White, rec = Color(0xFFFF3B5C), ok = Color(0xFF136B3D), accentText = Color(0xFFB03050),
        )
        val Dark = HummingPalette(
            background = Color(0xFF121418), surface = Color(0xFF24272E), onBackground = Color(0xFFF3F4F8),
            secondary = Color(0xFF9BA1AF), accentStart = Color(0xFFF0607F), accentEnd = Color(0xFFD9479F),
            onAccent = Color.White, rec = Color(0xFFFF4D6A), ok = Color(0xFF3DD68C),
        )
    }
}

/** The hero mic in the Smartbar: gradient circle, soft glow, springy press. */
@Composable
fun HummingMicButton(isNight: Boolean, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val p = if (isNight) HummingPalette.Dark else HummingPalette.Light
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.88f else 1f,
        spring(dampingRatio = 0.45f, stiffness = 600f),
        label = "micPress",
    )
    // 1.7: the touch target fills the Smartbar's height and is at least 48dp wide; the visible circle keeps the size
    // the user picked (Settings > Smartbar). Same 50dp footprint as before (6 + 38 + 6).
    Box(
        modifier = modifier
            .padding(horizontal = 1.dp)
            .fillMaxHeight()
            .widthIn(min = 48.dp)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onLongClickLabel = "More voice options",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    HummingVoice.toggle(context)
                },
                // Long-press: choose the voice engine (Humming offline, or Gboard's voice typing when installed).
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (com.humming.keyboard.GboardHandoff.available(context)) {
                        HummingVoice.showMenu(true)
                    } else {
                        HummingVoice.toggle(context)
                    }
                },
            )
            .semantics { contentDescription = "Dictate with Humming. Long-press for more voice options" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                } // press spring in the draw phase, no recomposition
                .shadow(elevation = 6.dp, shape = CircleShape, ambientColor = p.accentStart, spotColor = p.accentStart)
                .clip(CircleShape)
                .background(p.accentBrush),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Mic,
                contentDescription = null,
                tint = p.onAccent,
                modifier = Modifier.size(size * 0.56f),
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
