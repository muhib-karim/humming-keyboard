/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 *
 * Settings > Voice: the offline model manager (Fast / Best, download on Wi-Fi only, size, delete), cleanup and
 * microphone options, and the privacy statement.
 */
package dev.patrickgold.florisboard.app.settings.voice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import com.humming.keyboard.HistoryRetention
import com.humming.keyboard.HistoryStore
import com.humming.keyboard.OnlineSession
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.humming.keyboard.ModelDownloader
import com.humming.keyboard.ModelStore
import com.humming.keyboard.Prefs
import com.humming.keyboard.QuickDictationTileToggle
import com.humming.keyboard.TinyAsrModels
import com.humming.keyboard.VoiceModel
import com.humming.keyboard.VoiceModels
import com.humming.keyboard.keyboardLocale
import com.humming.keyboard.packSummary
import com.humming.keyboard.packTitle
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import java.util.Locale

private val Ok = Color(0xFF1E9E5A)

@Composable
fun VoiceScreen() = FlorisScreen {
    title = "Voice"
    previewFieldVisible = true

    content {
        val context = LocalContext.current
        val app = context.applicationContext
        var dl by remember { mutableStateOf(ModelDownloader.state) }
        var tick by remember { mutableIntStateOf(0) }
        DisposableEffect(Unit) {
            val l: (ModelDownloader.State) -> Unit = { dl = it }
            ModelDownloader.addListener(l)
            onDispose { ModelDownloader.removeListener(l) }
        }
        var picked by remember { mutableStateOf(Prefs.voiceModel(app)) }
        var cleanEnabled by remember { mutableStateOf(Prefs.cleanMode(app)) }
        val ramMb = remember { ModelStore.totalRamMb(app) }
        val keyboardLocale = remember { app.keyboardLocale() }
        val recommended = remember(ramMb, keyboardLocale) { VoiceModels.recommended(ramMb, keyboardLocale) }
        val current = remember(picked) { VoiceModels.resolve(picked, ramMb, keyboardLocale) }
        val effective = remember(current, tick, dl.ready) { ModelStore.current(app) }
        val effectiveTitle = if (effective.kind == VoiceModel.Kind.TINYASR) effective.packTitle() else effective.label
        val ready = remember(current, tick, dl.ready) { ModelStore.ready(app, current) }
        val running = dl.running && dl.modelId == current.id
        val requested = VoiceModels.byId(picked)
        var showTinyPacks by remember { mutableStateOf(false) }
        var pendingDelete by remember { mutableStateOf<VoiceModel?>(null) }
        val tinyPacks = remember { VoiceModels.all.filter { it.kind == VoiceModel.Kind.TINYASR } }
        val tinyLanguages = remember { TinyAsrModels.ALL.flatMap { it.languages }.toSet().size }
        val tinyMinTransfer = remember { TinyAsrModels.ALL.minOf { it.transferBytes } }
        val tinyMaxTransfer = remember { TinyAsrModels.ALL.maxOf { it.transferBytes } }
        val tinySuggested = remember(current) {
            if (current.kind == VoiceModel.Kind.TINYASR) {
                current
            } else {
                VoiceModels.tinyAsrForLocale(keyboardLocale) ?: tinyPacks.first()
            }
        }
        val legacyModels = remember(ramMb, recommended) {
            VoiceModels.all.filter { it.kind != VoiceModel.Kind.TINYASR }
                .sortedBy { if (it.id == recommended.id) 0 else 1 }
        }
        val visibleLegacy = legacyModels.filter { VoiceModels.fits(it, ramMb) || it.id == current.id }
        val hiddenLegacy = legacyModels.size - visibleLegacy.size
        fun deleteModel(m: VoiceModel) {
            ModelStore.delete(app, m)
            if (Prefs.savedVoiceModel(app) == m.id) {
                Prefs.get(app).edit().remove(Prefs.KEY_VOICE_MODEL).apply()
                picked = Prefs.voiceModel(app)
            }
            ModelDownloader.refresh(app)
            tick++
        }
        fun pickModel(m: VoiceModel) {
            picked = m.id
            Prefs.set(app, Prefs.KEY_VOICE_MODEL, m.id)
            ModelDownloader.ensure(app, m, userForced = true)
            tick++
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Status card: the one thing that matters.
            Card(
                colors = CardDefaults.cardColors(containerColor = if (ready) Ok.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ready) Icons.Rounded.CloudOff else Icons.Rounded.Download, null,
                            tint = if (ready) Ok else MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            when {
                                ready -> "Offline voice is ready"
                                running && dl.stage == "unpacking" -> "Unpacking ${current.label}… ${dl.pct}%"
                                running && dl.stage == "verifying" -> "Verifying ${current.label}… ${dl.pct}%"
                                running -> "Downloading ${current.label} voice model… ${dl.pct}%"
                                dl.waiting == "wifi" && dl.modelId == current.id -> "Waiting for Wi-Fi"
                                else -> "Tap a model below to download it"
                            },
                            fontWeight = FontWeight.SemiBold, fontSize = 17.sp,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (ready) {
                            "${current.label} is downloaded. The Offline speech engine works in airplane mode. " +
                                "Online speech and optional cloud clean-up are separate settings."
                        } else if (running) {
                            "${current.label} is downloading; it activates automatically when it finishes."
                        } else {
                            "Tap a model below: it downloads and activates in one step. " +
                                "${current.label} needs ${VoiceModels.formatBytes(current.transferBytes)}."
                        },
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (effective.id != current.id) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Dictation on this keyboard uses $effectiveTitle. The selected model does " +
                                "not support this keyboard's language.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (running) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(progress = { dl.pct / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    if (dl.error != null && !dl.running && dl.modelId == current.id) {
                        Spacer(Modifier.height(6.dp))
                        Text("Download failed: ${dl.error}", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                }
            }

            Text(
                "Offline voice model",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.primary,
            )
            offlineLanguageCoverage(requested, current)
            visibleLegacy.forEach { m ->
                modelRow(
                    state = ModelRowState(
                        model = m,
                        selected = current.id == m.id,
                        fits = VoiceModels.fits(m, ramMb),
                        onDisk = ModelStore.ready(app, m),
                        recommended = m.id == recommended.id,
                    ),
                    onDelete = { pendingDelete = m },
                ) { pickModel(m) }
            }
            if (hiddenLegacy > 0) {
                Text(
                    "Models that need more RAM than this phone has are hidden.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "TinyASR language packs",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "${tinyPacks.size} packs · $tinyLanguages languages · " +
                    "${VoiceModels.formatBytes(tinyMinTransfer)}–${VoiceModels.formatBytes(tinyMaxTransfer)} each. " +
                    "One pack per language group; " +
                    "multi-language packs detect the spoken language. One pack is loaded at a time (~160 MB RAM).",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            modelRow(
                state = ModelRowState(
                    model = tinySuggested,
                    selected = current.id == tinySuggested.id,
                    fits = VoiceModels.fits(tinySuggested, ramMb),
                    onDisk = ModelStore.ready(app, tinySuggested),
                    recommended = tinySuggested.id == recommended.id,
                ),
                onDelete = { pendingDelete = tinySuggested },
            ) { pickModel(tinySuggested) }
            TextButton(onClick = { showTinyPacks = !showTinyPacks }) {
                Text(if (showTinyPacks) "Hide language packs" else "Show all ${tinyPacks.size} language packs")
            }
            if (showTinyPacks) {
                tinyPacks.filter { it.id != tinySuggested.id }.forEach { m ->
                    modelRow(
                        state = ModelRowState(
                            model = m,
                            selected = current.id == m.id,
                            fits = VoiceModels.fits(m, ramMb),
                            onDisk = ModelStore.ready(app, m),
                            recommended = m.id == recommended.id,
                        ),
                        onDelete = { pendingDelete = m },
                    ) { pickModel(m) }
                }
            }

            toggleRow(
                ToggleSpec(
                    "Download on Wi-Fi only",
                    "Never use mobile data for the model download.",
                    Prefs.KEY_WIFI_ONLY,
                    Prefs.wifiOnly(app),
                ),
            )
            HorizontalDivider()
            EngineSection()
            HorizontalDivider()
            toggleRow(
                ToggleSpec(
                    "Preview while speaking",
                    "Shows live partial words in reduced-motion mode; the text field updates only after you stop.",
                    Prefs.KEY_LIVE_TYPING,
                    Prefs.liveTyping(app),
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Clean up speech",
                    "Removes stutters and repeats, applies corrections like \"3pm, no wait, 4pm\" → \"4pm\", " +
                        "and turns spoken lists into bullets.",
                    Prefs.KEY_CLEAN,
                    cleanEnabled,
                ),
                onChanged = { cleanEnabled = it },
            )
            toggleRow(
                ToggleSpec(
                    "Edit by voice",
                    "Say a whole edit such as \"change Tuesday to Wednesday\", \"delete really\" or " +
                        "\"capitalize monday\" and it changes your text instead of being typed. " +
                        "Only when that word is already there.",
                    Prefs.KEY_VOICE_EDIT,
                    Prefs.voiceEdit(app),
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Bangla script for English words",
                    "On a Bangla keyboard, write English speech in Bangla phonetic letters " +
                        "(\"phone\" → \"ফোন\"). Off keeps English words in English.",
                    Prefs.KEY_BANGLA_SCRIPT,
                    Prefs.banglaScript(app),
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Remove filler words",
                    "Drops um, uh, er and hmm, and \"you know\" between commas. Off keeps them.",
                    Prefs.KEY_FILLERS,
                    Prefs.removeFillers(app),
                    enabled = cleanEnabled,
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Accuracy mode",
                    "Stricter English clean-up after recognition. Removes extra filler phrases and a final period. " +
                        "This setting does not change the speech model or its languages.",
                    Prefs.KEY_ACCURACY,
                    Prefs.accuracyMode(app),
                    enabled = cleanEnabled,
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Bluetooth headset mic",
                    "Dictate through a connected headset's microphone.",
                    Prefs.KEY_BT_MIC,
                    Prefs.bluetoothMic(app),
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Pause media while dictating",
                    "Pauses videos and music when the microphone starts and resumes them when you stop.",
                    Prefs.KEY_PAUSE_MEDIA,
                    Prefs.pauseMedia(app),
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Voice incognito",
                    "No voice history. Keyboard incognito also turns this on and keeps nothing in the clipboard.",
                    Prefs.KEY_INCOGNITO,
                    Prefs.voiceIncognito(app),
                ),
            )
            toggleRow(
                ToggleSpec(
                    "Sound cues",
                    "Play soft synthesized chimes when dictation starts, stops, finishes or fails (silent on vibrate).",
                    Prefs.KEY_SOUND_CUES,
                    Prefs.soundCues(app),
                ),
            )
            quickTileToggleRow()
            HorizontalDivider()
            HistorySection()
            HorizontalDivider()
            CustomWordsSection()
            HorizontalDivider()
            aiCleanupSection()
            HorizontalDivider()
            Text(
                "Voice commands",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "Say \"new line\" or \"new paragraph\" anywhere, \"bullet point\" to start a list item, and \"delete that\" or " +
                    "\"scratch that\" to remove the sentence before it. A list said as \"first, ... second, ...\" becomes bullets. " +
                    "With Connected dictation and AI clean-up on, try \"make it formal\", \"make it shorter\", " +
                    "\"bullet points\", \"fix the grammar\" or \"translate it to Spanish\".",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Text(
                "Offline by design",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "Humming has no servers and no accounts. In the default Offline mode, speech recognition, clean-up and " +
                    "history run on this phone, and a one-time download installs the voice model you " +
                    "choose. On-device sessions never send audio or text; Connected mode and AI clean-up are opt-in.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Speech model: NVIDIA Parakeet (CC-BY-4.0), run with sherpa-onnx (Apache-2.0) " +
                    "and ONNX Runtime (MIT). More languages: TinyASR (Apache-2.0). " +
                    "Voice activity detection: Silero VAD (MIT).",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
        pendingDelete?.let { m ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("Delete ${if (m.kind == VoiceModel.Kind.TINYASR) m.packTitle() else m.label}?") },
                text = {
                    Text(
                        "This removes the downloaded model " +
                            "(${VoiceModels.formatBytes(ModelStore.bytesOnDisk(app, m))}) from this phone. " +
                            "You can download it again later.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        deleteModel(m)
                        pendingDelete = null
                    }) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun offlineLanguageCoverage(requested: VoiceModel, current: VoiceModel) {
    val supported = VoiceModels.languages(VoiceModels.MULTI.id)
    var showLanguages by remember { mutableStateOf(false) }
    if (requested.id != current.id) {
        Text(
            "Offline uses ${current.label}. This phone doesn't have enough RAM for ${requested.label}.",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    TextButton(onClick = { showLanguages = true }) {
        Text("See the ${supported.size} Multilingual speech languages")
    }
    if (showLanguages) {
        AlertDialog(
            onDismissRequest = { showLanguages = false },
            title = { Text("Multilingual speech languages") },
            text = {
                val names = remember(supported) {
                    supported.map { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }.sorted()
                }
                Text(names.joinToString(", "), modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = { showLanguages = false }) { Text("Done") } },
        )
    }
}

private data class ModelRowState(
    val model: VoiceModel,
    val selected: Boolean,
    val fits: Boolean,
    val onDisk: Boolean,
    val recommended: Boolean,
)

private data class ToggleSpec(
    val title: String,
    val summary: String,
    val key: String,
    val initial: Boolean,
    val enabled: Boolean = true,
)

@Composable
private fun modelRow(state: ModelRowState, onDelete: () -> Unit, onPick: () -> Unit) {
    val m = state.model
    val fits = state.fits
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = fits, onClick = onPick),
        shape = RoundedCornerShape(14.dp),
        border = if (state.selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = state.selected, onClick = onPick, enabled = fits)
            val noteColor = if (fits) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (m.kind == VoiceModel.Kind.TINYASR) m.packTitle() else m.label,
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                    if (state.recommended) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Recommended",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (state.onDisk) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = if (state.selected) Icons.Rounded.CheckCircle else Icons.Rounded.Storage,
                            contentDescription = if (state.selected) "Active model" else "Downloaded on this phone",
                            tint = if (state.selected) Ok else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(2.dp))
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Delete ${m.label}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                modelRowNotes(m, fits, state.onDisk, noteColor)
            }
        }
    }
}

@Composable
private fun modelRowNotes(model: VoiceModel, fits: Boolean, onDisk: Boolean, color: Color) {
    if (model.kind == VoiceModel.Kind.TINYASR) {
        val summary = model.packSummary() +
            (if (onDisk) " · On phone" else "") +
            (if (fits) "" else " · needs more RAM than this phone has")
        Text(text = summary, fontSize = 13.sp, color = color)
    } else {
        Text(model.blurb, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val note = "English benchmark: ${model.werPct}% word errors · " +
            "~${model.ramMb} MB RAM while dictating" +
            if (fits) "" else " · needs more RAM than this phone has"
        Text(text = note, fontSize = 12.sp, color = color)
    }
}

@Composable
private fun toggleRow(spec: ToggleSpec, onChanged: ((Boolean) -> Unit)? = null) {
    val app = LocalContext.current.applicationContext
    var on by remember { mutableStateOf(spec.initial) }
    val alphaColor = if (spec.enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = spec.enabled) {
            on = !on
            Prefs.set(app, spec.key, on)
            onChanged?.invoke(on)
        }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(spec.title, fontSize = 16.sp, color = alphaColor)
            Text(spec.summary, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = on, enabled = spec.enabled, onCheckedChange = {
            on = it
            Prefs.set(app, spec.key, it)
            onChanged?.invoke(it)
        })
    }
}

@Composable
private fun quickTileToggleRow() {
    val app = LocalContext.current.applicationContext
    var enabled by remember { mutableStateOf(QuickDictationTileToggle.isEnabled(app)) }
    val toggle: (Boolean) -> Unit = { next ->
        enabled = next
        QuickDictationTileToggle.setEnabled(app, next)
    }
    Row(
        Modifier.fillMaxWidth().clickable { toggle(!enabled) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Quick Settings tile", fontSize = 16.sp)
            Text(
                "Add an offline Dictate tile to Android Quick Settings that copies dictated text to the clipboard.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = enabled, onCheckedChange = toggle)
    }
}

/** How long dictation history (text and audio) stays on this phone, and a way to delete all of it. */
@Composable
private fun HistorySection() {
    val app = LocalContext.current.applicationContext
    var setting by remember { mutableStateOf(Prefs.retention(app)) }
    var deleted by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val pick: (String) -> Unit = { value ->
        setting = value
        Prefs.set(app, Prefs.KEY_RETENTION, value)
        runCatching { HistoryStore(app).prune() }
    }
    Text(
        "Keep dictation history",
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        "Text and audio of past dictations, stored only on this phone. Older entries are deleted automatically.",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    HistoryRetention.ALL.forEach { (value, label) ->
        Row(Modifier.fillMaxWidth().clickable { pick(value) }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = setting == value, onClick = { pick(value) })
            Text(label, fontSize = 15.sp)
        }
    }
    OutlinedButton(onClick = { confirmDelete = true }, enabled = !deleted) {
        Text(if (deleted) "Dictation history deleted" else "Delete all dictation history")
    }
    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all dictation history?") },
            text = { Text("Every saved dictation (text and audio) on this phone is deleted. This can't be undone.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirmDelete = false
                    runCatching { HistoryStore(app).deleteAll() }
                    deleted = true
                }) { Text("Delete") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
}

/** Offline (default) or Online speech engine, with the privacy trade-off spelled out. */
@Composable
private fun EngineSection() {
    val app = LocalContext.current.applicationContext
    var engine by remember { mutableStateOf(Prefs.engine(app)) }
    val onlineOk = remember { OnlineSession.available(app) }
    Text("Speech engine", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
    engineRow(
        "Offline (recommended)",
        "Runs on this phone with the model above. Works in airplane mode; your voice never leaves the phone.",
        engine == Prefs.ENGINE_OFFLINE,
    ) {
        engine = Prefs.ENGINE_OFFLINE
        Prefs.set(app, Prefs.KEY_ENGINE, Prefs.ENGINE_OFFLINE)
    }
    engineRow(
        "Online (Connected)",
        if (onlineOk) {
            "Uses this phone's online speech service (usually Google). No account or key. " +
                "Your audio is sent to that service while you dictate, so use it only if you are fine with that."
        } else {
            "This phone has no online speech service."
        },
        engine == Prefs.ENGINE_ONLINE,
        enabled = onlineOk,
    ) {
        engine = Prefs.ENGINE_ONLINE
        Prefs.set(app, Prefs.KEY_ENGINE, Prefs.ENGINE_ONLINE)
    }
}

@Composable
internal fun engineRow(title: String, summary: String, selected: Boolean, enabled: Boolean = true, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onPick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onPick, enabled = enabled)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(summary, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Personal dictionary: names, jargon and brands, typed with their exact spelling. */
@Composable
private fun CustomWordsSection() {
    val app = LocalContext.current.applicationContext
    var words by remember { mutableStateOf(Prefs.dictionaryText(app)) }
    Text("Custom words", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
    Text(
        "Names, jargon and brands Humming should always spell your way. " +
            "One per line, e.g. \"Kubernetes\" or \"iPhone\". " +
            "To replace what you say, write \"spoken -> written\", " +
            "e.g. \"cube cuddle -> kubectl\" or \"my sig -> Best, Sam\". " +
            "Add \" @app\" to use a line in one app only, e.g. \"kubectl @termux\".",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = words,
        onValueChange = {
            words = it
            Prefs.set(app, Prefs.KEY_DICTIONARY, it)
        },
        modifier = Modifier.fillMaxWidth().height(140.dp),
        placeholder = { Text("One word or phrase per line") },
    )
}
