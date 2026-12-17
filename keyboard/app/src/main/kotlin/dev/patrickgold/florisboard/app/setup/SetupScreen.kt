/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.app.setup

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.app.LocalNavController
import dev.patrickgold.florisboard.app.Routes
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.florisboard.lib.compose.LOCAL_PRACTICE_FIELD
import dev.patrickgold.florisboard.lib.util.InputMethodUtils
import dev.patrickgold.florisboard.lib.util.launchUrl
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.launch
import org.florisboard.lib.android.AndroidVersion
import org.florisboard.lib.compose.stringRes

@Composable
fun setupScreen() = FlorisScreen {
    title = stringRes(R.string.setup__title)
    navigationIconVisible = false
    scrollable = true

    val navController = LocalNavController.current
    val practice = LOCAL_PRACTICE_FIELD.current
    val context = LocalContext.current
    val prefs by FlorisPreferenceStore
    val scope = rememberCoroutineScope()

    val isKeyboardEnabled by InputMethodUtils.observeIsFlorisboardEnabled(foregroundOnly = true)
    val isKeyboardSelected by InputMethodUtils.observeIsFlorisboardSelected(foregroundOnly = true)
    val notificationPermissionState by prefs.internal.notificationPermissionState.observeAsState()

    val requestNotifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            scope.launch {
                prefs.internal.notificationPermissionState.set(
                    if (isGranted) NotificationPermissionState.GRANTED else NotificationPermissionState.DENIED,
                )
            }
        }

    val step = keyboardSetupStep(isKeyboardEnabled, isKeyboardSelected)
    // Android allows microphone foreground services without POST_NOTIFICATIONS.
    val offerNotifications = AndroidVersion.ATLEAST_API33_T &&
        notificationPermissionState == NotificationPermissionState.NOT_SET &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    content {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            setupActions(
                step = step,
                onEnable = { InputMethodUtils.showImeEnablerActivity(context) },
                onSelect = { InputMethodUtils.showImePicker(context) },
                onFinish = {
                    practice?.focusForPractice = true
                    scope.launch { prefs.internal.isImeSetUp.set(true) }
                    navController.navigate(Routes.Settings.Home) {
                        popUpTo(Routes.Setup.Screen) {
                            inclusive = true
                        }
                    }
                },
            )
            if (step == KeyboardSetupStep.READY && offerNotifications) {
                setupNotifications {
                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            setupLinks()
        }
    }
}

@Composable
private fun setupActions(step: KeyboardSetupStep, onEnable: () -> Unit, onSelect: () -> Unit, onFinish: () -> Unit) {
    when (step) {
        KeyboardSetupStep.ENABLE -> {
            setupInstructions(
                step = stringRes(R.string.setup__step_one),
                title = stringRes(R.string.setup__enable_ime__title),
                description = stringRes(R.string.setup__enable_ime__description),
            )
            Button(onClick = onEnable) {
                Text(stringRes(R.string.setup__enable_ime__open_settings_btn))
            }
        }
        KeyboardSetupStep.SELECT -> {
            setupInstructions(
                step = stringRes(R.string.setup__step_two),
                title = stringRes(R.string.setup__select_ime__title),
                description = stringRes(R.string.setup__select_ime__description),
            )
            Button(onClick = onSelect) {
                Text(stringRes(R.string.setup__select_ime__switch_keyboard_btn))
            }
        }
        KeyboardSetupStep.READY -> {
            setupInstructions(
                step = null,
                title = stringRes(R.string.setup__finish_up__title),
                description = stringRes(R.string.setup__finish_up__voice_description),
            )
            Button(onClick = onFinish) {
                Text(stringRes(R.string.setup__finish_up__finish_btn))
            }
        }
    }
}

@Composable
private fun setupNotifications(onAllow: () -> Unit) {
    HorizontalDivider()
    Text(
        text = stringRes(R.string.setup__grant_notification_permission__title),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        text = stringRes(R.string.setup__grant_notification_permission__description),
        style = MaterialTheme.typography.bodyMedium,
    )
    TextButton(onClick = onAllow) {
        Text(stringRes(R.string.setup__grant_notification_permission__btn))
    }
}

@Composable
private fun setupLinks() {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val privacyPolicyUrl = stringRes(R.string.florisboard__privacy_policy_url)
        TextButton(
            onClick = { context.launchUrl(privacyPolicyUrl) },
            modifier = Modifier.weight(1f),
        ) {
            Text(stringRes(R.string.setup__footer__privacy_policy))
        }
        val repositoryUrl = stringRes(R.string.florisboard__repo_url)
        TextButton(
            onClick = { context.launchUrl(repositoryUrl) },
            modifier = Modifier.weight(1f),
        ) {
            Text(stringRes(R.string.setup__footer__repository))
        }
    }
}

@Composable
private fun setupInstructions(step: String?, title: String, description: String) {
    if (step != null) {
        Text(text = step, style = MaterialTheme.typography.labelLarge)
    }
    Text(
        text = title,
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() },
    )
    Text(text = description, style = MaterialTheme.typography.bodyLarge)
}
