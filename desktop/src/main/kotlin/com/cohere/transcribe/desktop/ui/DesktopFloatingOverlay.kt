package com.cohere.transcribe.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import com.cohere.transcribe.desktop.platform.NativeWindowBridge
import com.cohere.transcribe.desktop.service.LiveOverlayState
import java.awt.MouseInfo
import java.awt.Toolkit

/**
 * Undecorated, transparent, always-on-top floating bilingual subtitle window.
 * Supports smooth screen-coordinate dragging, auto-dimming micro-header, clickable source switch,
 * Windows click-through lock, and macOS full-screen Space overlay via [NativeWindowBridge].
 */
@Composable
fun DesktopFloatingOverlayWindow(
    state: LiveOverlayState,
    showOriginal: Boolean,
    fontSizeSp: Float,
    clickThrough: Boolean,
    widthPreset: String,
    savedPosX: Int,
    savedPosY: Int,
    onPositionSaved: (Int, Int) -> Unit,
    onTogglePause: () -> Unit,
    onClose: () -> Unit,
    onToggleOriginal: () -> Unit,
    onFontSizeChanged: (Float) -> Unit,
    onToggleCaptureSource: () -> Unit,
    onSwitchToMicrophone: () -> Unit,
    onToggleClickThrough: () -> Unit
) {
    val strings = LocalStrings.current
    val screen = remember { Toolkit.getDefaultToolkit().screenSize }
    val targetWidth = when (widthPreset) {
        "compact" -> (screen.width * 0.46f).coerceIn(480f, 680f)
        "ultra_wide" -> (screen.width * 0.78f).coerceIn(820f, 1280f)
        else -> (screen.width * 0.60f).coerceIn(640f, 980f)
    }
    val initialHeight = 132f
    val defaultX = ((screen.width - targetWidth) / 2f).coerceAtLeast(16f)
    val defaultY = (screen.height - initialHeight - 96f).coerceAtLeast(40f)
    val clampedX = if (savedPosX >= 0) savedPosX.toFloat().coerceIn(0f, (screen.width - targetWidth).coerceAtLeast(0f)) else defaultX
    val clampedY = if (savedPosY >= 0) savedPosY.toFloat().coerceIn(0f, (screen.height - initialHeight).coerceAtLeast(0f)) else defaultY

    val windowState = rememberWindowState(
        position = WindowPosition(clampedX.dp, clampedY.dp),
        size = DpSize(targetWidth.dp, initialHeight.dp)
    )

    Window(
        onCloseRequest = onClose,
        title = "CohereOverlay",
        state = windowState,
        undecorated = true,
        transparent = true,
        alwaysOnTop = true,
        resizable = false,
        focusable = false
    ) {
        LaunchedEffect(widthPreset, savedPosX, savedPosY) {
            windowState.size = DpSize(targetWidth.dp, initialHeight.dp)
            if (savedPosX < 0 || savedPosY < 0) {
                window.setLocation(defaultX.toInt(), defaultY.toInt())
            } else {
                window.setLocation(clampedX.toInt(), clampedY.toInt())
            }
        }

        LaunchedEffect(window, clickThrough, state.isRunning) {
            NativeWindowBridge.applyOverlayWindowStyle(window, "CohereOverlay", clickThrough)
        }

        val hoverSource = remember { MutableInteractionSource() }
        val isHovered by hoverSource.collectIsHoveredAsState()
        val headerAlpha by animateFloatAsState(
            targetValue = if (isHovered || state.isPaused || state.errorMessage != null || state.drmSilenceWarning) 1.0f else 0.52f
        )

        var dragOffsetX by remember { mutableStateOf(0) }
        var dragOffsetY by remember { mutableStateOf(0) }

        val hasInterim = state.interimOriginal.isNotBlank() || state.interimTranslated.isNotBlank()
        val displayOrig = when {
            state.interimOriginal.isNotBlank() -> state.interimOriginal
            state.latestOriginal.isNotBlank() -> state.latestOriginal
            else -> ""
        }
        val displayTrans = when {
            state.interimTranslated.isNotBlank() -> state.interimTranslated
            state.interimOriginal.isNotBlank() -> state.interimOriginal
            state.latestTranslated.isNotBlank() -> state.latestTranslated
            state.latestOriginal.isNotBlank() -> state.latestOriginal
            state.errorMessage != null -> "⚠ ${state.errorMessage}"
            state.isPaused -> strings.statusSubtitlesPaused
            else -> state.statusText.ifBlank { strings.statusStandby }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp)
                .hoverable(hoverSource)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            val mouse = MouseInfo.getPointerInfo()?.location
                            val loc = window.locationOnScreen
                            if (mouse != null) {
                                dragOffsetX = mouse.x - loc.x
                                dragOffsetY = mouse.y - loc.y
                            }
                        },
                        onDrag = { _, _ ->
                            val mouse = MouseInfo.getPointerInfo()?.location
                            if (mouse != null) {
                                val nextX = mouse.x - dragOffsetX
                                val nextY = mouse.y - dragOffsetY
                                window.setLocation(nextX, nextY)
                            }
                        },
                        onDragEnd = {
                            runCatching {
                                val loc = window.locationOnScreen
                                onPositionSaved(loc.x.coerceAtLeast(0), loc.y.coerceAtLeast(0))
                            }
                        }
                    )
                },
            shape = RoundedCornerShape(16.dp),
            color = Color(0xE80B1120),
            border = BorderStroke(1.dp, Color(0x38FFFFFF)),
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Ultra-minimal auto-dimming micro-header
                Row(
                    modifier = Modifier.fillMaxWidth().alpha(headerAlpha),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dotColor = when {
                        state.isPaused -> Color(0xFFF59E0B)
                        state.isVadSpeaking -> Color(0xFF10B981)
                        else -> Color(0xFF64748B)
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = when {
                            state.isPaused -> strings.statusPaused
                            state.latestLatencyMs > 0L -> LatencyFormatter.formatMs(state.latestLatencyMs)
                            else -> strings.statusListening
                        },
                        color = Color(0xFFCBD5E1),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )

                    if (state.stickyAutoLangCode.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        OverlayPill(
                            text = state.stickyAutoLangCode.uppercase(),
                            bgColor = Color(0x333B82F6),
                            textColor = Color(0xFF93C5FD),
                            onClick = null
                        )
                    }

                    Spacer(Modifier.width(6.dp))
                    OverlayPill(
                        text = if (state.captureSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                            strings.overlaySourceSystem
                        } else {
                            strings.overlaySourceMic
                        },
                        bgColor = Color(0x285EEAD4),
                        textColor = Color(0xFF5EEAD4),
                        onClick = onToggleCaptureSource
                    )

                    Spacer(Modifier.weight(1f))

                    if (DesktopPlatform.currentOs == DesktopOs.WINDOWS || DesktopPlatform.currentOs == DesktopOs.MACOS) {
                        OverlayIconButton(
                            text = if (clickThrough) strings.overlayLock else strings.overlayPass,
                            tint = if (clickThrough) Color(0xFFFDE68A) else Color(0xFF94A3B8),
                            onClick = onToggleClickThrough
                        )
                    }
                    OverlayIconButton(
                        text = strings.overlayOrig,
                        tint = if (showOriginal) Color(0xFF8AB4FF) else Color(0xFF64748B),
                        onClick = onToggleOriginal
                    )
                    OverlayIconButton(
                        text = "−",
                        tint = Color(0xFFCBD5E1),
                        onClick = { onFontSizeChanged((fontSizeSp - 2f).coerceIn(14f, 34f)) }
                    )
                    OverlayIconButton(
                        text = "+",
                        tint = Color(0xFFCBD5E1),
                        onClick = { onFontSizeChanged((fontSizeSp + 2f).coerceIn(14f, 34f)) }
                    )
                    OverlayIconButton(
                        text = if (state.isPaused) "▸" else "❚❚",
                        tint = Color(0xFFE2E8F0),
                        onClick = onTogglePause
                    )
                    OverlayIconButton(
                        text = "✕",
                        tint = Color(0xFFFCA5A5),
                        onClick = onClose
                    )
                }

                if (showOriginal && displayOrig.isNotBlank() && displayOrig != displayTrans) {
                    Text(
                        text = displayOrig,
                        color = Color(0xFFCBD5E1),
                        fontSize = (fontSizeSp - 5f).coerceAtLeast(12f).sp,
                        fontStyle = if (hasInterim && state.interimOriginal.isNotBlank()) FontStyle.Italic else FontStyle.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = displayTrans,
                    color = when {
                        state.errorMessage != null && state.latestTranslated.isBlank() -> Color(0xFFFCA5A5)
                        hasInterim && state.interimTranslated.isNotBlank() -> Color(0xFFE2E8F0)
                        else -> Color.White
                    },
                    fontSize = fontSizeSp.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = (fontSizeSp + 6f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                when {
                    state.errorMessage != null -> {
                        Text(
                            text = "⚠ ${state.errorMessage}",
                            color = Color(0xFFFCA5A5),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    state.drmSilenceWarning -> {
                        Text(
                            text = DesktopPlatform.silenceWarningText(strings),
                            color = Color(0xFFFDE68A),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { onSwitchToMicrophone() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayPill(
    text: String,
    bgColor: Color,
    textColor: Color,
    onClick: (() -> Unit)?
) {
    val mod = Modifier
        .clip(RoundedCornerShape(6.dp))
        .background(bgColor)
        .let { if (onClick != null) it.clickable { onClick() } else it }
        .padding(horizontal = 7.dp, vertical = 2.dp)
    Box(modifier = mod) {
        Text(text = text, color = textColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun OverlayIconButton(
    text: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
