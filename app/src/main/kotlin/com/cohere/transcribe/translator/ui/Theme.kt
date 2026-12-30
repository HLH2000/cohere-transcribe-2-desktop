package com.cohere.transcribe.translator.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.cohere.transcribe.core.AppThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF1A56DB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDAE6FF),
    onPrimaryContainer = Color(0xFF001A43),
    secondary = Color(0xFF0F766E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEDE9FE),
    onTertiaryContainer = Color(0xFF2E1065),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    surfaceVariant = Color(0xFFEEF2F9),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = Color(0xFFE2E8F0),
    surfaceContainerHighest = Color(0xFFCBD5E1),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB4FF),
    onPrimary = Color(0xFF002E6E),
    primaryContainer = Color(0xFF0C3A85),
    onPrimaryContainer = Color(0xFFEFF6FF),
    secondary = Color(0xFF5EEAD4),
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF115E59),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFC4B5FD),
    onTertiary = Color(0xFF2E1065),
    tertiaryContainer = Color(0xFF4C1D95),
    onTertiaryContainer = Color(0xFFEDE9FE),
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF121C2E),
    surfaceVariant = Color(0xFF1B2940),
    surfaceContainerLowest = Color(0xFF090F1A),
    surfaceContainerLow = Color(0xFF10192A),
    surfaceContainer = Color(0xFF152034),
    surfaceContainerHigh = Color(0xFF1C2B45),
    surfaceContainerHighest = Color(0xFF243554),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF475569),
    outlineVariant = Color(0xFF334155),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

@Immutable
data class AndroidSemanticColors(
    val isDark: Boolean,
    val successBg: Color,
    val successFg: Color,
    val successBorder: Color,
    val infoBg: Color,
    val infoFg: Color,
    val warningBg: Color,
    val warningFg: Color,
    val dangerBg: Color,
    val dangerFg: Color
)

private val DarkSemanticColors = AndroidSemanticColors(
    isDark = true,
    successBg = Color(0x2610B981),
    successFg = Color(0xFF6EE7B7),
    successBorder = Color(0x5510B981),
    infoBg = Color(0x2438BDF8),
    infoFg = Color(0xFF7DD3FC),
    warningBg = Color(0x28F59E0B),
    warningFg = Color(0xFFFCD34D),
    dangerBg = Color(0x2EEF4444),
    dangerFg = Color(0xFFFCA5A5)
)

private val LightSemanticColors = AndroidSemanticColors(
    isDark = false,
    successBg = Color(0xFFDCFCE7),
    successFg = Color(0xFF166534),
    successBorder = Color(0xFF86EFAC),
    infoBg = Color(0xFFE0F2FE),
    infoFg = Color(0xFF075985),
    warningBg = Color(0xFFFEF3C7),
    warningFg = Color(0xFF92400E),
    dangerBg = Color(0xFFFEE2E2),
    dangerFg = Color(0xFF991B1B)
)

val LocalAndroidSemanticColors = staticCompositionLocalOf { DarkSemanticColors }

@Composable
fun resolveAndroidIsDark(themeMode: AppThemeMode): Boolean {
    return when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
}

@Composable
fun CohereTranslateTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = resolveAndroidIsDark(themeMode)
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(activity.window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(
        colorScheme = colorScheme
    ) {
        CompositionLocalProvider(
            LocalContentColor provides colorScheme.onSurface,
            LocalAndroidSemanticColors provides semanticColors
        ) {
            content()
        }
    }
}
