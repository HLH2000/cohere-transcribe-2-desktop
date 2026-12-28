package com.cohere.transcribe.desktop.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

private val DesktopDarkColors = darkColorScheme(
    primary = Color(0xFF93C5FD),
    onPrimary = Color(0xFF082454),
    primaryContainer = Color(0xFF16478E),
    onPrimaryContainer = Color(0xFFEFF6FF),
    secondary = Color(0xFF5EEAD4),
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = Color(0xFF0F5955),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFC4B5FD),
    onTertiary = Color(0xFF23134D),
    background = Color(0xFF0A1120),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF131F35),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E2D47),
    onSurfaceVariant = Color(0xFFCBD5E1),
    surfaceContainerLowest = Color(0xFF0A1120),
    surfaceContainerLow = Color(0xFF111B2E),
    surfaceContainer = Color(0xFF162238),
    surfaceContainerHigh = Color(0xFF1D2C46),
    surfaceContainerHighest = Color(0xFF253756),
    outline = Color(0xFF475C7A),
    outlineVariant = Color(0xFF2B3D5A),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1922),
    onErrorContainer = Color(0xFFFEE2E2)
)

@Composable
fun CohereDesktopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DesktopDarkColors
    ) {
        CompositionLocalProvider(LocalContentColor provides DesktopDarkColors.onSurface) {
            content()
        }
    }
}
