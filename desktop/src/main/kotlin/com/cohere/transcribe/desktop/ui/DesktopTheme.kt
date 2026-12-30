package com.cohere.transcribe.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.cohere.transcribe.core.AppThemeMode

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

private val DesktopLightColors = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF0F766E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF115E59),
    tertiary = Color(0xFF6D28D9),
    onTertiary = Color.White,
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EEF6),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = Color(0xFFE6ECF4),
    surfaceContainerHighest = Color(0xFFD5DFEC),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

@Immutable
data class DesktopSemanticColors(
    val isDark: Boolean,
    val successBg: Color,
    val successFg: Color,
    val successBorder: Color,
    val infoBg: Color,
    val infoFg: Color,
    val infoBorder: Color,
    val warningBg: Color,
    val warningFg: Color,
    val warningBorder: Color,
    val dangerBg: Color,
    val dangerFg: Color,
    val mutedBadgeBg: Color,
    val mutedBadgeFg: Color,
    val transcriptPrimary: Color,
    val transcriptSecondary: Color,
    val vadIdleDot: Color
)

private val DarkSemantic = DesktopSemanticColors(
    isDark = true,
    successBg = Color(0x2610B981),
    successFg = Color(0xFF6EE7B7),
    successBorder = Color(0x5510B981),
    infoBg = Color(0x1F38BDF8),
    infoFg = Color(0xFF7DD3FC),
    infoBorder = Color(0x4D38BDF8),
    warningBg = Color(0x28F59E0B),
    warningFg = Color(0xFFFDE68A),
    warningBorder = Color(0x55F59E0B),
    dangerBg = Color(0x2EEF4444),
    dangerFg = Color(0xFFFCA5A5),
    mutedBadgeBg = Color(0xFF273449),
    mutedBadgeFg = Color(0xFFCBD5E1),
    transcriptPrimary = Color(0xFFF8FAFC),
    transcriptSecondary = Color(0xFFCBD5E1),
    vadIdleDot = Color(0xFF64748B)
)

private val LightSemantic = DesktopSemanticColors(
    isDark = false,
    successBg = Color(0xFFDCFCE7),
    successFg = Color(0xFF166534),
    successBorder = Color(0xFF86EFAC),
    infoBg = Color(0xFFE0F2FE),
    infoFg = Color(0xFF075985),
    infoBorder = Color(0xFF7DD3FC),
    warningBg = Color(0xFFFEF3C7),
    warningFg = Color(0xFF92400E),
    warningBorder = Color(0xFFFCD34D),
    dangerBg = Color(0xFFFEE2E2),
    dangerFg = Color(0xFF991B1B),
    mutedBadgeBg = Color(0xFFE2E8F0),
    mutedBadgeFg = Color(0xFF475569),
    transcriptPrimary = Color(0xFF0F172A),
    transcriptSecondary = Color(0xFF475569),
    vadIdleDot = Color(0xFF94A3B8)
)

val LocalDesktopSemanticColors = staticCompositionLocalOf { DarkSemantic }

@Composable
fun resolveDesktopIsDark(themeMode: AppThemeMode): Boolean {
    return when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
}

@Composable
fun CohereDesktopTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = resolveDesktopIsDark(themeMode)
    val colorScheme = if (isDark) DesktopDarkColors else DesktopLightColors
    val semantic = if (isDark) DarkSemantic else LightSemantic
    MaterialTheme(
        colorScheme = colorScheme
    ) {
        CompositionLocalProvider(
            LocalContentColor provides colorScheme.onSurface,
            LocalDesktopSemanticColors provides semantic
        ) {
            content()
        }
    }
}
