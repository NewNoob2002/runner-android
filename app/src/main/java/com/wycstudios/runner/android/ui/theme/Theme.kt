package com.wycstudios.runner.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val LocalRunnerColors = staticCompositionLocalOf { RunnerColors(RunnerThemes.RunnerDark) }

object RunnerThemeTokens {
    val colors: RunnerColors
        @Composable
        get() = LocalRunnerColors.current
}

@Composable
fun RunnerTheme(
    appearanceMode: AppearanceMode = AppearanceMode.Auto,
    darkThemeId: String = RunnerThemes.DEFAULT_DARK_ID,
    lightThemeId: String = RunnerThemes.DEFAULT_LIGHT_ID,
    uiTextSizeSp: Int = 17,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val spec = RunnerThemes.resolve(
        mode = appearanceMode,
        systemDark = systemDark,
        darkThemeId = darkThemeId,
        lightThemeId = lightThemeId,
    )
    RunnerTheme(spec = spec, uiTextSizeSp = uiTextSizeSp, content = content)
}

@Composable
fun RunnerTheme(
    spec: RunnerThemeSpec,
    uiTextSizeSp: Int = 17,
    content: @Composable () -> Unit,
) {
    val colors = RunnerColors(spec)
    val colorScheme = if (spec.isLight) {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.accentInk,
            primaryContainer = colors.accentTint,
            onPrimaryContainer = colors.accent,
            secondary = colors.fg2,
            onSecondary = colors.panel,
            secondaryContainer = colors.raised,
            onSecondaryContainer = colors.fg,
            tertiary = colors.info,
            background = colors.bg,
            onBackground = colors.fg,
            surface = colors.panel,
            onSurface = colors.fg,
            surfaceVariant = colors.raised,
            onSurfaceVariant = colors.fg2,
            surfaceContainerLowest = colors.bg,
            surfaceContainerLow = colors.panel,
            surfaceContainer = colors.panel,
            surfaceContainerHigh = colors.raised,
            surfaceContainerHighest = colors.segSelected,
            outline = colors.lineStrong,
            outlineVariant = colors.line,
            error = colors.danger,
            onError = colors.accentInk,
            errorContainer = colors.dangerTint,
            onErrorContainer = colors.danger,
        )
    } else {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.accentInk,
            primaryContainer = colors.accentTint,
            onPrimaryContainer = colors.accent,
            secondary = colors.fg2,
            onSecondary = colors.bg,
            secondaryContainer = colors.raised,
            onSecondaryContainer = colors.fg,
            tertiary = colors.info,
            background = colors.bg,
            onBackground = colors.fg,
            surface = colors.panel,
            onSurface = colors.fg,
            surfaceVariant = colors.raised,
            onSurfaceVariant = colors.fg2,
            surfaceContainerLowest = colors.sidebar,
            surfaceContainerLow = colors.bg,
            surfaceContainer = colors.panel,
            surfaceContainerHigh = colors.raised,
            surfaceContainerHighest = colors.segSelected,
            outline = colors.lineStrong,
            outlineVariant = colors.line,
            error = colors.danger,
            onError = colors.accentInk,
            errorContainer = colors.dangerTint,
            onErrorContainer = colors.danger,
        )
    }

    val delta = (uiTextSizeSp.coerceIn(14, 20) - 17).toFloat()
    val typography = Typography(
        headlineMedium = TextStyle(
            fontSize = (24f + delta).sp,
            lineHeight = (30f + delta).sp,
            fontWeight = FontWeight.SemiBold,
        ),
        headlineSmall = TextStyle(
            fontSize = (20f + delta).sp,
            lineHeight = (26f + delta).sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleLarge = TextStyle(
            fontSize = (18f + delta).sp,
            lineHeight = (24f + delta).sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = TextStyle(
            fontSize = (16f + delta).sp,
            lineHeight = (22f + delta).sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleSmall = TextStyle(
            fontSize = (14f + delta).sp,
            lineHeight = (20f + delta).sp,
            fontWeight = FontWeight.Medium,
        ),
        bodyLarge = TextStyle(
            fontSize = (16f + delta).sp,
            lineHeight = (22f + delta).sp,
            fontWeight = FontWeight.Normal,
        ),
        bodyMedium = TextStyle(
            fontSize = (14f + delta).sp,
            lineHeight = (20f + delta).sp,
            fontWeight = FontWeight.Normal,
        ),
        bodySmall = TextStyle(
            fontSize = (12.5f + delta * 0.5f).sp,
            lineHeight = (17f + delta * 0.5f).sp,
            fontWeight = FontWeight.Normal,
        ),
        labelLarge = TextStyle(
            fontSize = (14f + delta).sp,
            lineHeight = (18f + delta).sp,
            fontWeight = FontWeight.Medium,
        ),
        labelMedium = TextStyle(
            fontSize = (12f + delta * 0.5f).sp,
            lineHeight = (16f + delta * 0.5f).sp,
            fontWeight = FontWeight.Medium,
        ),
        labelSmall = TextStyle(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        ),
    )

    CompositionLocalProvider(LocalRunnerColors provides colors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content,
        )
    }
}
