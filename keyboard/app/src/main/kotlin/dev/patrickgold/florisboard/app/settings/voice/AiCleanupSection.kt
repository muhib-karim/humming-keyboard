/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 *
 * Settings > Voice: the offline model manager (Fast / Best, download on Wi-Fi only, size, delete), cleanup and
 * microphone options, and the privacy statement.
 */
package dev.patrickgold.florisboard.app.settings.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.humming.keyboard.LlmCleanup
import com.humming.keyboard.Prefs
import com.humming.keyboard.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Optional AI clean-up with the user's own key. Off by default; the key is encrypted on the phone. */
@Composable
internal fun aiCleanupSection() {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(LlmCleanup.provider(app)) }
    var hasKey by remember { mutableStateOf(SecretStore.has(app, LlmCleanup.KEY_SECRET)) }
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(Prefs.get(app).getString(Prefs.KEY_LLM_MODEL, "") ?: "") }
    var status by remember { mutableStateOf("") }
    aiCleanupIntro()
    if (Prefs.engine(app) == Prefs.ENGINE_OFFLINE) {
        Text(
            "Currently using Offline speech engine. Switch to Online (Connected) above to run AI clean-up.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    aiCleanupProviderRows(provider) {
        provider = it
        Prefs.set(app, Prefs.KEY_LLM_PROVIDER, it.id)
        status = ""
    }
    if (provider != LlmCleanup.Provider.OFF) {
        aiCleanupKeyField(hasKey, key) { key = it }
        cleanupModelField(model, provider.defaultModel) {
            model = it
            Prefs.set(app, Prefs.KEY_LLM_MODEL, it.trim())
        }
        aiCleanupActions(
            hasTypedKey = key.isNotBlank(),
            hasSavedKey = hasKey,
            onTest = {
                if (key.isNotBlank()) {
                    SecretStore.put(app, LlmCleanup.KEY_SECRET, key)
                    key = ""
                    hasKey = true
                }
                status = "Testing…"
                scope.launch {
                    status = withContext(Dispatchers.IO) {
                        runCatching { "Works: \"" + LlmCleanup.test(app) + "\"" }
                            .getOrElse { "Didn't work: ${it.message}" }
                    }
                }
            },
            onRemove = {
                SecretStore.put(app, LlmCleanup.KEY_SECRET, null)
                hasKey = false
                status = "Key removed"
            },
        )
        cleanupStatus(status)
    }
}

@Composable
private fun aiCleanupKeyField(hasKey: Boolean, key: String, onKeyChange: (String) -> Unit) {
    OutlinedTextField(
        value = key,
        onValueChange = onKeyChange,
        label = { Text(if (hasKey) "API key (saved; type to replace)" else "API key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun aiCleanupActions(
    hasTypedKey: Boolean,
    hasSavedKey: Boolean,
    onTest: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = onTest, enabled = hasTypedKey || hasSavedKey) {
            Text(if (hasTypedKey) "Save and test" else "Test")
        }
        if (hasSavedKey) {
            OutlinedButton(onClick = onRemove) { Text("Remove key") }
        }
    }
}

@Composable
private fun aiCleanupIntro() {
    Text(
        "AI clean-up (optional, your own key)",
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        "Connected dictation only: sends the finished TEXT (never audio) after you stop, to the provider " +
            "you pick, with your own API key, to " +
            "remove fillers, fix punctuation and structure, or follow a closing command like \"make it formal\". " +
            "On-device and private sessions never call this provider. If polishing fails, Humming keeps " +
            "the original transcript. Your key is encrypted " +
            "on this phone and is only ever sent to that provider.",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun aiCleanupProviderRows(provider: LlmCleanup.Provider, onSelect: (LlmCleanup.Provider) -> Unit) {
    LlmCleanup.Provider.values().forEach { p ->
        engineRow(
            p.label,
            if (p == LlmCleanup.Provider.OFF) "Only on-device clean-up." else "Get a key at ${p.keyUrl}",
            provider == p,
        ) {
            onSelect(p)
        }
    }
}

@Composable
private fun cleanupStatus(status: String) {
    if (status.isNotEmpty()) Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun cleanupModelField(model: String, defaultModel: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = model,
        onValueChange = onChange,
        label = { Text("Model (blank = $defaultModel)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
