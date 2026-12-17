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
import dev.patrickgold.florisboard.lib.util.InputMethodUtils
import dev.patrickgold.florisboard.lib.util.launchUrl
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.launch
import org.florisboard.lib.android.AndroidVersion
import org.florisboard.lib.compose.stringRes

@Composable
fun SetupScreen() = FlorisScreen {
    title = stringRes(R.string.setup__title)
    navigationIconVisible = false
    scrollable = true

    val navController = LocalNavController.current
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

    content {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (keyboardSetupStep(isKeyboardEnabled, isKeyboardSelected)) {
                KeyboardSetupStep.ENABLE -> {
                    SetupInstructions(
                        step = stringRes(R.string.setup__step_one),
                        title = stringRes(R.string.setup__enable_ime__title),
                        description = stringRes(R.string.setup__enable_ime__description),
                    )
                    Button(onClick = { InputMethodUtils.showImeEnablerActivity(context) }) {
                        Text(stringRes(R.string.setup__enable_ime__open_settings_btn))
                    }
                }
                KeyboardSetupStep.SELECT -> {
                    SetupInstructions(
                        step = stringRes(R.string.setup__step_two),
                        title = stringRes(R.string.setup__select_ime__title),
                        description = stringRes(R.string.setup__select_ime__description),
                    )
                    Button(onClick = { InputMethodUtils.showImePicker(context) }) {
                        Text(stringRes(R.string.setup__select_ime__switch_keyboard_btn))
                    }
                }
                KeyboardSetupStep.READY -> {
                    SetupInstructions(
                        step = null,
                        title = stringRes(R.string.setup__finish_up__title),
                        description = stringRes(R.string.setup__finish_up__voice_description),
                    )
                    Button(onClick = {
                        scope.launch { prefs.internal.isImeSetUp.set(true) }
                        navController.navigate(Routes.Settings.Home) {
                            popUpTo(Routes.Setup.Screen) {
                                inclusive = true
                            }
                        }
                    }) {
                        Text(stringRes(R.string.setup__finish_up__finish_btn))
                    }

                    // Android allows microphone foreground services without POST_NOTIFICATIONS.
                    // Keep the opt-in available without making it a setup requirement.
                    if (AndroidVersion.ATLEAST_API33_T &&
                        notificationPermissionState == NotificationPermissionState.NOT_SET &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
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
                        TextButton(onClick = {
                            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }) {
                            Text(stringRes(R.string.setup__grant_notification_permission__btn))
                        }
                    }
                }
            }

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
    }
}

@Composable
private fun SetupInstructions(step: String?, title: String, description: String) {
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
