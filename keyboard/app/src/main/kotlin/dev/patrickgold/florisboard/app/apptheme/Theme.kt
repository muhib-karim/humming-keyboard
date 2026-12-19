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

package dev.patrickgold.florisboard.app.apptheme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import dev.patrickgold.florisboard.app.AppTheme
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.jetpref.datastore.model.observeAsState
import org.florisboard.lib.color.HUMMING_PINK
import org.florisboard.lib.color.neutralDynamicColorScheme
import org.florisboard.lib.color.systemAccentOrDefault

@Suppress("MagicNumber")
private object AtelierPalette {
    val lightBg = Color(0xFFFAF8F5)
    val lightSurface = Color(0xFFFFFFFF)
    val lightSurface2 = Color(0xFFF2EFEA)
    val lightSurfaceHigh = Color(0xFFE8E3DA)
    val lightInk = Color(0xFF181715)
    val lightMuted = Color(0xFF5C5750)
    val lightLine = Color(0xFFE5E0D8)
    val lightLineStrong = Color(0xFFCBC3B7)
    val lightPrimary = Color(0xFFA02E4F)
    val lightPrimaryContainer = Color(0xFFF7E4EA)
    val lightOnPrimaryContainer = Color(0xFF842340)
    val lightSecondary = Color(0xFF9A2B4B)

    val darkBg = Color(0xFF0E0D0F)
    val darkSurface = Color(0xFF161518)
    val darkSurface2 = Color(0xFF1F1D22)
    val darkSurfaceHigh = Color(0xFF2A2730)
    val darkInk = Color(0xFFF4F1EC)
    val darkMuted = Color(0xFFB5AFA7)
    val darkLine = Color(0xFF2A2730)
    val darkLineStrong = Color(0xFF3E3A46)
    val darkPrimary = Color(0xFFC23E61)
    val darkPrimaryContainer = Color(0xFF692237)
    val darkOnPrimaryContainer = Color(0xFFF7E4EA)
    val darkSecondary = Color(0xFFE56B8A)
}

private fun ColorScheme.withAtelierTokens(isDark: Boolean, isAmoled: Boolean, useRoseGarnet: Boolean): ColorScheme {
    val surfaced = if (isDark) {
        copy(
            background = if (isAmoled) Color.Black else AtelierPalette.darkBg,
            onBackground = AtelierPalette.darkInk,
            surface = if (isAmoled) AtelierPalette.darkBg else AtelierPalette.darkSurface,
            onSurface = AtelierPalette.darkInk,
            surfaceVariant = AtelierPalette.darkSurface2,
            onSurfaceVariant = AtelierPalette.darkMuted,
            surfaceContainerLowest = if (isAmoled) Color.Black else AtelierPalette.darkBg,
            surfaceContainerLow = if (isAmoled) AtelierPalette.darkBg else AtelierPalette.darkSurface,
            surfaceContainer = if (isAmoled) AtelierPalette.darkSurface else AtelierPalette.darkSurface2,
            surfaceContainerHigh = if (isAmoled) AtelierPalette.darkSurface2 else AtelierPalette.darkSurfaceHigh,
            surfaceContainerHighest = AtelierPalette.darkSurfaceHigh,
            outline = AtelierPalette.darkLineStrong,
            outlineVariant = AtelierPalette.darkLine,
        )
    } else {
        copy(
            background = AtelierPalette.lightBg,
            onBackground = AtelierPalette.lightInk,
            surface = AtelierPalette.lightSurface,
            onSurface = AtelierPalette.lightInk,
            surfaceVariant = AtelierPalette.lightSurface2,
            onSurfaceVariant = AtelierPalette.lightMuted,
            surfaceContainerLowest = AtelierPalette.lightSurface,
            surfaceContainerLow = AtelierPalette.lightSurface2,
            surfaceContainer = AtelierPalette.lightSurface2,
            surfaceContainerHigh = AtelierPalette.lightSurfaceHigh,
            surfaceContainerHighest = AtelierPalette.lightSurfaceHigh,
            outline = AtelierPalette.lightLineStrong,
            outlineVariant = AtelierPalette.lightLine,
        )
    }
    if (!useRoseGarnet) return surfaced
    return if (isDark) {
        surfaced.copy(
            primary = AtelierPalette.darkPrimary,
            onPrimary = Color.White,
            primaryContainer = AtelierPalette.darkPrimaryContainer,
            onPrimaryContainer = AtelierPalette.darkOnPrimaryContainer,
            secondary = AtelierPalette.darkSecondary,
            onSecondary = AtelierPalette.lightInk,
        )
    } else {
        surfaced.copy(
            primary = AtelierPalette.lightPrimary,
            onPrimary = Color.White,
            primaryContainer = AtelierPalette.lightPrimaryContainer,
            onPrimaryContainer = AtelierPalette.lightOnPrimaryContainer,
            secondary = AtelierPalette.lightSecondary,
            onSecondary = Color.White,
        )
    }
}

@Composable
fun getColorScheme(theme: AppTheme): ColorScheme {
    val prefs by FlorisPreferenceStore
    val accentColor by prefs.other.accentColor.observeAsState()
    val seedColor = systemAccentOrDefault(accentColor)
    val useRoseGarnet = accentColor == HUMMING_PINK
    val isDark = when (theme) {
        AppTheme.AUTO, AppTheme.AUTO_AMOLED -> isSystemInDarkTheme()
        AppTheme.DARK, AppTheme.AMOLED_DARK -> true
        AppTheme.LIGHT -> false
    }
    val isAmoled = theme == AppTheme.AUTO_AMOLED || theme == AppTheme.AMOLED_DARK
    return neutralDynamicColorScheme(
        primary = seedColor,
        isDark = isDark,
        isAmoled = isAmoled,
    ) { scheme ->
        scheme.withAtelierTokens(isDark = isDark, isAmoled = isAmoled, useRoseGarnet = useRoseGarnet)
    }
}

fun ColorScheme.amoled(): ColorScheme = copy(background = Color.Black, surface = Color.Black)

@Suppress("FunctionNaming", "ktlint:standard:function-naming")
@Composable
fun FlorisAppTheme(theme: AppTheme, content: @Composable () -> Unit) {
    val colors = getColorScheme(theme = theme)
    val darkTheme = theme == AppTheme.DARK ||
        theme == AppTheme.AMOLED_DARK ||
        (theme == AppTheme.AUTO && isSystemInDarkTheme()) ||
        (theme == AppTheme.AUTO_AMOLED && isSystemInDarkTheme())

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colors,
        typography = Typography,
        content = content,
    )
}
