package com.cohere.transcribe.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.service.DesktopLiveController
import com.cohere.transcribe.desktop.ui.CohereDesktopTheme
import com.cohere.transcribe.desktop.ui.DesktopFloatingOverlayWindow
import com.cohere.transcribe.desktop.ui.DesktopMainScreen
import com.cohere.transcribe.desktop.ui.LocalStrings
import com.cohere.transcribe.desktop.ui.LocalUiLanguage

fun main() = application {
    val hub = remember { DesktopEngineHub() }
    val liveController = remember { DesktopLiveController(hub) }

    val uiLanguage by hub.uiLanguage.collectAsState()
    val resolvedLang = remember(uiLanguage) { uiLanguage.resolve() }
    val strings = remember(resolvedLang) { AppStrings.forLanguage(resolvedLang) }

    var overlayShowOriginal by remember { mutableStateOf(hub.prefs.overlayShowOriginal) }
    var overlayFontSizeSp by remember { mutableStateOf(hub.prefs.overlayFontSizeSp) }
    var overlayClickThrough by remember { mutableStateOf(hub.prefs.overlayClickThrough) }
    var overlayWidthPreset by remember { mutableStateOf(hub.prefs.overlayWidthPreset) }
    var overlayHistoryLines by remember { mutableStateOf(hub.prefs.overlayHistoryLines) }
    var overlayPosX by remember { mutableStateOf(hub.prefs.overlayPosX) }
    var overlayPosY by remember { mutableStateOf(hub.prefs.overlayPosY) }

    DisposableEffect(Unit) {
        val hook = Thread {
            runCatching { liveController.close() }
            runCatching { hub.close() }
        }
        Runtime.getRuntime().addShutdownHook(hook)
        onDispose {
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
            liveController.close()
            hub.close()
        }
    }

    val liveState by hub.liveOverlayState.collectAsState()
    val autoTranslate by hub.autoTranslateFlow.collectAsState()
    val themeMode by hub.themeMode.collectAsState()
    val isDark = com.cohere.transcribe.desktop.ui.resolveDesktopIsDark(themeMode)

    CompositionLocalProvider(
        LocalUiLanguage provides resolvedLang,
        LocalStrings provides strings
    ) {
        CohereDesktopTheme(themeMode = themeMode) {
            Window(
                onCloseRequest = {
                    liveController.close()
                    hub.close()
                    exitApplication()
                },
                title = strings.desktopWindowTitle,
                state = rememberWindowState(width = 1120.dp, height = 740.dp)
            ) {
                DesktopMainScreen(
                    hub = hub,
                    liveController = liveController,
                    overlayShowOriginal = overlayShowOriginal,
                    overlayFontSizeSp = overlayFontSizeSp,
                    overlayClickThrough = overlayClickThrough,
                    overlayWidthPreset = overlayWidthPreset,
                    overlayHistoryLines = overlayHistoryLines,
                    onOverlayShowOriginalChanged = {
                        overlayShowOriginal = it
                        hub.prefs.overlayShowOriginal = it
                    },
                    onOverlayClickThroughChanged = {
                        overlayClickThrough = it
                        hub.prefs.overlayClickThrough = it
                    },
                    onOverlayWidthPresetChanged = { preset ->
                        overlayWidthPreset = preset
                        hub.prefs.overlayWidthPreset = preset
                    },
                    onOverlayHistoryLinesChanged = { count ->
                        val clamped = count.coerceIn(0, 2)
                        overlayHistoryLines = clamped
                        hub.prefs.overlayHistoryLines = clamped
                    },
                    onResetOverlayPosition = {
                        overlayPosX = -1
                        overlayPosY = -1
                        hub.prefs.overlayPosX = -1
                        hub.prefs.overlayPosY = -1
                    }
                )
            }

            if (liveState.isRunning) {
                DesktopFloatingOverlayWindow(
                    state = liveState,
                    showOriginal = overlayShowOriginal,
                    fontSizeSp = overlayFontSizeSp,
                    clickThrough = overlayClickThrough,
                    widthPreset = overlayWidthPreset,
                    historyLines = overlayHistoryLines,
                    savedPosX = overlayPosX,
                    savedPosY = overlayPosY,
                    onPositionSaved = { x, y ->
                        overlayPosX = x
                        overlayPosY = y
                        hub.prefs.overlayPosX = x
                        hub.prefs.overlayPosY = y
                    },
                    onTogglePause = { liveController.togglePause() },
                    onClose = { liveController.stop() },
                    onToggleOriginal = {
                        val next = !overlayShowOriginal
                        overlayShowOriginal = next
                        hub.prefs.overlayShowOriginal = next
                    },
                    onFontSizeChanged = { next ->
                        overlayFontSizeSp = next
                        hub.prefs.overlayFontSizeSp = next
                    },
                    onCycleWidthPreset = {
                        val next = when (overlayWidthPreset) {
                            "compact" -> "wide"
                            "wide" -> "ultra_wide"
                            else -> "compact"
                        }
                        overlayWidthPreset = next
                        hub.prefs.overlayWidthPreset = next
                    },
                    onCycleHistoryLines = {
                        val next = (overlayHistoryLines + 1) % 3
                        overlayHistoryLines = next
                        hub.prefs.overlayHistoryLines = next
                    },
                    onToggleCaptureSource = { liveController.toggleCaptureSource() },
                    onSwitchToMicrophone = { liveController.switchToMicrophone() },
                    onToggleClickThrough = {
                        val next = !overlayClickThrough
                        overlayClickThrough = next
                        hub.prefs.overlayClickThrough = next
                    },
                    autoTranslate = autoTranslate,
                    isLightTheme = !isDark
                )
            }
        }
    }
}
