package com.drago.ascends.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class StatusPalette(
    val okContainer: Color,
    val okContent: Color,
    val okDot: Color,
    val warnContainer: Color,
    val warnContent: Color,
    val warnDot: Color,
    val errorContainer: Color,
    val errorContent: Color,
    val errorDot: Color,
)

private val DragoStatusPalette = StatusPalette(
    okContainer = StatusOkContainerDark,
    okContent = StatusOkOnContainerDark,
    okDot = StatusOkDotDark,
    warnContainer = StatusWarnContainerDark,
    warnContent = StatusWarnOnContainerDark,
    warnDot = StatusWarnDotDark,
    errorContainer = StatusErrorContainerDark,
    errorContent = StatusErrorOnContainerDark,
    errorDot = StatusErrorDotDark,
)

private val DragoDarkColorScheme = darkColorScheme(
    primary = MoltenAmber,
    onPrimary = ObsidianVoid,
    primaryContainer = StatusWarnContainerDark,
    onPrimaryContainer = MoltenAmberBright,
    secondary = AstralCyan,
    onSecondary = ObsidianVoid,
    secondaryContainer = Color(0xFF0A2630),
    onSecondaryContainer = AstralCyan,
    tertiary = EmeraldAct,
    onTertiary = ObsidianVoid,
    tertiaryContainer = StatusOkContainerDark,
    onTertiaryContainer = EmeraldAct,
    background = ObsidianVoid,
    onBackground = DragoTextPrimary,
    surface = GlassSurface,
    onSurface = DragoTextPrimary,
    surfaceVariant = GlassElevated,
    onSurfaceVariant = DragoTextSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = Color(0xFF0C0F16),
    surfaceContainer = GlassSurface,
    surfaceContainerHigh = GlassElevated,
    surfaceContainerHighest = Color(0xFF1A202E),
    outline = Color(0xFF6C768B),
    outlineVariant = HairlineRim,
    error = CrimsonSoft,
    onError = ObsidianVoid,
    errorContainer = StatusErrorContainerDark,
    onErrorContainer = CrimsonSoft,
)

val LocalStatusPalette = staticCompositionLocalOf { DragoStatusPalette }

@Composable
fun DragoTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalStatusPalette provides DragoStatusPalette,
        LocalContentColor provides DragoTextPrimary,
    ) {
        MaterialTheme(
            colorScheme = DragoDarkColorScheme,
            typography = DragoTypography,
            content = content,
        )
    }
}
