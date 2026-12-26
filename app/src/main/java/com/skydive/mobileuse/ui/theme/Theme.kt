package com.skydive.mobileuse.ui.theme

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
    outline = HairlineRim,
    outlineVariant = Color(0xFF1C2230),
    error = CrimsonStop,
    onError = Color.White,
    errorContainer = StatusErrorContainerDark,
    onErrorContainer = CrimsonSoft,
)

val LocalStatusPalette = staticCompositionLocalOf { DragoStatusPalette }

/**
 * Locked dark Drago Design System theme — keeps the Obsidian Void aesthetic
 * consistent across Android 12–16 regardless of system wallpaper or light mode.
 */
@Composable
fun SkydiveTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalStatusPalette provides DragoStatusPalette) {
        MaterialTheme(
            colorScheme = DragoDarkColorScheme,
            typography = SkydiveTypography,
            content = content,
        )
    }
}
