package com.skydive.mobileuse.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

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

private val LightStatusPalette = StatusPalette(
    okContainer = StatusOkContainerLight,
    okContent = StatusOkOnContainerLight,
    okDot = StatusOkDotLight,
    warnContainer = StatusWarnContainerLight,
    warnContent = StatusWarnOnContainerLight,
    warnDot = StatusWarnDotLight,
    errorContainer = StatusErrorContainerLight,
    errorContent = StatusErrorOnContainerLight,
    errorDot = StatusErrorDotLight,
)

private val DarkStatusPalette = StatusPalette(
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

val LocalStatusPalette = staticCompositionLocalOf { LightStatusPalette }

@Composable
fun SkydiveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // minSdk is 31 (Android 12), so Material You dynamic color is always available.
    val colorScheme = if (darkTheme) {
        dynamicDarkColorScheme(context)
    } else {
        dynamicLightColorScheme(context)
    }
    val statusPalette = if (darkTheme) DarkStatusPalette else LightStatusPalette

    androidx.compose.runtime.CompositionLocalProvider(LocalStatusPalette provides statusPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SkydiveTypography,
            content = content,
        )
    }
}
