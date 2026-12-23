package com.cohere.transcribe.desktop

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
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.service.DesktopLiveController
import com.cohere.transcribe.desktop.ui.CohereDesktopTheme
import com.cohere.transcribe.desktop.ui.DesktopFloatingOverlayWindow
import com.cohere.transcribe.desktop.ui.DesktopMainScreen

fun main() = application {
    val hub = remember { DesktopEngineHub() }
    val liveController = remember { DesktopLiveController(hub) }

    var overlayShowOriginal by remember { mutableStateOf(hub.prefs.overlayShowOriginal) }
    var overlayFontSizeSp by remember { mutableStateOf(hub.prefs.overlayFontSizeSp) }
    var overlayClickThrough by remember { mutableStateOf(hub.prefs.overlayClickThrough) }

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

    CohereDesktopTheme {
        Window(
            onCloseRequest = {
                liveController.close()
                hub.close()
                exitApplication()
            },
            title = "Cohere Transcribe 2.0 桌面版",
            state = rememberWindowState(width = 1120.dp, height = 740.dp)
        ) {
            DesktopMainScreen(
                hub = hub,
                liveController = liveController,
                overlayShowOriginal = overlayShowOriginal,
                overlayFontSizeSp = overlayFontSizeSp,
                overlayClickThrough = overlayClickThrough,
                onOverlayShowOriginalChanged = {
                    overlayShowOriginal = it
                    hub.prefs.overlayShowOriginal = it
                },
                onOverlayClickThroughChanged = {
                    overlayClickThrough = it
                    hub.prefs.overlayClickThrough = it
                }
            )
        }

        if (liveState.isRunning) {
            DesktopFloatingOverlayWindow(
                state = liveState,
                showOriginal = overlayShowOriginal,
                fontSizeSp = overlayFontSizeSp,
                clickThrough = overlayClickThrough,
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
                onToggleCaptureSource = { liveController.toggleCaptureSource() },
                onSwitchToMicrophone = { liveController.switchToMicrophone() },
                onToggleClickThrough = {
                    val next = !overlayClickThrough
                    overlayClickThrough = next
                    hub.prefs.overlayClickThrough = next
                }
            )
        }
    }
}
