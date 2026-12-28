package com.cohere.transcribe.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import com.cohere.transcribe.desktop.platform.NativeWindowBridge
import com.cohere.transcribe.desktop.service.LiveOverlayState
import java.awt.MouseInfo
import java.awt.Toolkit
import javax.swing.JComponent
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Undecorated, fully transparent, always-on-top floating bilingual subtitle window.
 * Supports 1–3 visible sentences (current + previous 1 or 2) with smooth upward line-shift animations.
 */
@Composable
fun DesktopFloatingOverlayWindow(
    state: LiveOverlayState,
    showOriginal: Boolean,
    fontSizeSp: Float,
    clickThrough: Boolean,
    widthPreset: String,
    historyLines: Int = 1,
    savedPosX: Int,
    savedPosY: Int,
    onPositionSaved: (Int, Int) -> Unit,
    onTogglePause: () -> Unit,
    onClose: () -> Unit,
    onToggleOriginal: () -> Unit,
    onFontSizeChanged: (Float) -> Unit,
    onCycleWidthPreset: () -> Unit,
    onCycleHistoryLines: () -> Unit = {},
    onToggleCaptureSource: () -> Unit,
    onSwitchToMicrophone: () -> Unit,
    onToggleClickThrough: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val density = LocalDensity.current
    val screen = remember { Toolkit.getDefaultToolkit().screenSize }
    val clampedHistory = historyLines.coerceIn(0, 2)
    val targetWidth = when (widthPreset) {
        "compact" -> (screen.width * 0.44f).coerceIn(440f, 660f)
        "ultra_wide" -> (screen.width * 0.80f).coerceIn(820f, 1320f)
        else -> (screen.width * 0.60f).coerceIn(620f, 980f)
    }
    var measuredHeightDp by remember { mutableFloatStateOf(110f) }
    val defaultX = ((screen.width - targetWidth) / 2f).coerceAtLeast(16f)
    val defaultY = (screen.height - measuredHeightDp - 88f).coerceAtLeast(40f)
    val clampedX = if (savedPosX >= 0) savedPosX.toFloat().coerceIn(0f, (screen.width - targetWidth).coerceAtLeast(0f)) else defaultX
    val clampedY = if (savedPosY >= 0) savedPosY.toFloat().coerceIn(0f, (screen.height - measuredHeightDp).coerceAtLeast(0f)) else defaultY

    val windowState = rememberWindowState(
        position = WindowPosition(clampedX.dp, clampedY.dp),
        size = DpSize(targetWidth.dp, measuredHeightDp.dp)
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
        // Force completely transparent AWT/Swing backing so no grey rectangular halo appears behind Compose.
        LaunchedEffect(window) {
            runCatching {
                window.background = java.awt.Color(0, 0, 0, 0)
                val rpc = window as? javax.swing.RootPaneContainer
                rpc?.rootPane?.isOpaque = false
                rpc?.rootPane?.background = java.awt.Color(0, 0, 0, 0)
                (rpc?.contentPane as? JComponent)?.isOpaque = false
                rpc?.contentPane?.background = java.awt.Color(0, 0, 0, 0)
            }
        }

        // Resize smoothly whenever layout width, font size, showOriginal, or wrapped text height changes,
        // anchoring the bottom edge when the overlay sits in the lower half of the screen.
        LaunchedEffect(targetWidth, measuredHeightDp, savedPosX, savedPosY) {
            val nextH = measuredHeightDp.coerceIn(58f, 480f)
            val prevW = window.width.toFloat()
            val prevH = window.height.toFloat()
            val sizeChanged = abs(prevW - targetWidth) >= 2f || abs(prevH - nextH) >= 2f
            windowState.size = DpSize(targetWidth.dp, nextH.dp)
            if (sizeChanged) {
                val curLoc = runCatching { window.locationOnScreen }.getOrNull()
                window.setSize(targetWidth.roundToInt(), nextH.roundToInt())
                if (savedPosX < 0 || savedPosY < 0) {
                    val nx = ((screen.width - targetWidth) / 2f).coerceAtLeast(16f)
                    val ny = (screen.height - nextH - 88f).coerceAtLeast(40f)
                    window.setLocation(nx.roundToInt(), ny.roundToInt())
                } else if (curLoc != null && prevH > 0f && curLoc.y + prevH / 2f > screen.height / 2f) {
                    val anchorBottom = curLoc.y + prevH
                    val nextY = (anchorBottom - nextH).coerceIn(0f, (screen.height - nextH).coerceAtLeast(0f))
                    val nextX = curLoc.x.toFloat().coerceIn(0f, (screen.width - targetWidth).coerceAtLeast(0f))
                    window.setLocation(nextX.roundToInt(), nextY.roundToInt())
                } else {
                    val nx = savedPosX.toFloat().coerceIn(0f, (screen.width - targetWidth).coerceAtLeast(0f))
                    val ny = savedPosY.toFloat().coerceIn(0f, (screen.height - nextH).coerceAtLeast(0f))
                    window.setLocation(nx.roundToInt(), ny.roundToInt())
                }
            } else if (savedPosX < 0 || savedPosY < 0) {
                val nx = ((screen.width - targetWidth) / 2f).coerceAtLeast(16f)
                val ny = (screen.height - nextH - 88f).coerceAtLeast(40f)
                window.setLocation(nx.roundToInt(), ny.roundToInt())
            }
        }

        LaunchedEffect(window, clickThrough, state.isRunning) {
            NativeWindowBridge.applyOverlayWindowStyle(window, "CohereOverlay", clickThrough)
        }

        val hoverSource = remember { MutableInteractionSource() }
        val isHovered by hoverSource.collectIsHoveredAsState()
        val headerAlpha by animateFloatAsState(
            targetValue = if (isHovered || state.isPaused || state.errorMessage != null || state.drmSilenceWarning) 1.0f else 0.58f
        )

        var dragOffsetX by remember { mutableStateOf(0) }
        var dragOffsetY by remember { mutableStateOf(0) }

        val hasInterim = state.interimOriginal.isNotBlank() || state.interimTranslated.isNotBlank()
        val latestLineId = state.recentLines.firstOrNull()?.id ?: ""
        val prevLines = remember(state.recentLines, clampedHistory, hasInterim) {
            if (clampedHistory <= 0) {
                emptyList()
            } else if (hasInterim) {
                state.recentLines.take(clampedHistory).reversed()
            } else {
                state.recentLines.drop(1).take(clampedHistory).reversed()
            }
        }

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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .background(Color.Transparent)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .onGloballyPositioned { coords ->
                        val hDp = (coords.size.height / density.density).coerceIn(58f, 480f)
                        if (abs(hDp - measuredHeightDp) >= 2f) {
                            measuredHeightDp = hDp
                        }
                    }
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
                shape = RoundedCornerShape(14.dp),
                color = Color(0xDC0A1120),
                contentColor = Color.White,
                border = BorderStroke(1.dp, Color(0x36FFFFFF)),
                shadowElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = tween(220, easing = FastOutSlowInEasing))
                        .padding(horizontal = 16.dp, vertical = 9.dp),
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
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )

                        if (state.stickyAutoLangCode.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            OverlayPill(
                                text = state.stickyAutoLangCode.uppercase(),
                                bgColor = Color(0x383B82F6),
                                textColor = Color(0xFFBFDBFE),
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
                            bgColor = Color(0x2D5EEAD4),
                            textColor = Color(0xFF5EEAD4),
                            onClick = onToggleCaptureSource
                        )

                        if (state.noHistoryMode) {
                            Spacer(Modifier.width(6.dp))
                            OverlayPill(
                                text = pickText(lang, "無紀錄", "Incognito", "履歴オフ", "기록안함", "无记录"),
                                bgColor = Color(0x38F59E0B),
                                textColor = Color(0xFFFDE68A),
                                onClick = null
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        OverlayPill(
                            text = when (clampedHistory) {
                                0 -> pickText(lang, "1句", "1L", "1行", "1줄", "1句")
                                1 -> pickText(lang, "2句", "2L", "2行", "2줄", "2句")
                                else -> pickText(lang, "3句", "3L", "3行", "3줄", "3句")
                            },
                            bgColor = Color(0x2B93C5FD),
                            textColor = Color(0xFFBFDBFE),
                            onClick = onCycleHistoryLines
                        )
                        Spacer(Modifier.width(4.dp))
                        OverlayPill(
                            text = when (widthPreset) {
                                "compact" -> pickText(lang, "窄", "S", "狭", "좁", "窄")
                                "ultra_wide" -> pickText(lang, "超寬", "L", "広", "넓", "超宽")
                                else -> pickText(lang, "寬", "M", "標", "중", "宽")
                            },
                            bgColor = Color(0x28FFFFFF),
                            textColor = Color(0xFFE2E8F0),
                            onClick = onCycleWidthPreset
                        )
                        Spacer(Modifier.width(4.dp))
                        if (DesktopPlatform.currentOs == DesktopOs.WINDOWS || DesktopPlatform.currentOs == DesktopOs.MACOS) {
                            OverlayIconButton(
                                text = if (clickThrough) strings.overlayLock else strings.overlayPass,
                                tint = if (clickThrough) Color(0xFFFDE68A) else Color(0xFFCBD5E1),
                                onClick = onToggleClickThrough
                            )
                        }
                        OverlayIconButton(
                            text = strings.overlayOrig,
                            tint = if (showOriginal) Color(0xFF93C5FD) else Color(0xFF94A3B8),
                            onClick = onToggleOriginal
                        )
                        OverlayIconButton(
                            text = "−",
                            tint = Color(0xFFE2E8F0),
                            onClick = { onFontSizeChanged((fontSizeSp - 2f).coerceIn(14f, 34f)) }
                        )
                        OverlayIconButton(
                            text = "+",
                            tint = Color(0xFFE2E8F0),
                            onClick = { onFontSizeChanged((fontSizeSp + 2f).coerceIn(14f, 34f)) }
                        )
                        OverlayIconButton(
                            text = if (state.isPaused) "▸" else "❚❚",
                            tint = Color(0xFFF1F5F9),
                            onClick = onTogglePause
                        )
                        OverlayIconButton(
                            text = "✕",
                            tint = Color(0xFFFCA5A5),
                            onClick = onClose
                        )
                    }

                    // Animated sentence history stack: shifts smoothly upward on every new finalized sentence
                    AnimatedContent(
                        targetState = latestLineId,
                        transitionSpec = {
                            (slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200))) togetherWith
                                (slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(150)))
                        },
                        label = "overlayLineShift"
                    ) { _ ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            prevLines.forEachIndexed { idx, line ->
                                val isOldestOfTwo = prevLines.size == 2 && idx == 0
                                val lineText = line.translatedText.ifBlank { line.originalText }
                                if (showOriginal && !isOldestOfTwo && line.originalText.isNotBlank() && line.originalText != lineText) {
                                    Text(
                                        text = line.originalText,
                                        color = Color(0x8A94A3B8),
                                        fontSize = (fontSizeSp * 0.62f).coerceAtLeast(10.5f).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = lineText,
                                    color = if (isOldestOfTwo) Color(0x94CBD5E1) else Color(0xCCE2E8F0),
                                    fontSize = if (isOldestOfTwo) {
                                        (fontSizeSp * 0.72f).coerceAtLeast(12f).sp
                                    } else {
                                        (fontSizeSp * 0.84f).coerceAtLeast(13f).sp
                                    },
                                    maxLines = if (isOldestOfTwo) 1 else 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!hasInterim) {
                                if (showOriginal && displayOrig.isNotBlank() && displayOrig != displayTrans) {
                                    Text(
                                        text = displayOrig,
                                        color = Color(0xFFCBD5E1),
                                        fontSize = (fontSizeSp - 5f).coerceAtLeast(12f).sp,
                                        softWrap = true,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = displayTrans,
                                    color = if (state.errorMessage != null && state.latestTranslated.isBlank()) {
                                        Color(0xFFFCA5A5)
                                    } else {
                                        Color.White
                                    },
                                    fontSize = fontSizeSp.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = (fontSizeSp + 6f).sp,
                                    softWrap = true,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Streaming interim text stays anchored smoothly below animated finalized lines
                    if (hasInterim) {
                        if (showOriginal && displayOrig.isNotBlank() && displayOrig != displayTrans) {
                            Text(
                                text = displayOrig,
                                color = Color(0xFFCBD5E1),
                                fontSize = (fontSizeSp - 5f).coerceAtLeast(12f).sp,
                                fontStyle = if (state.interimOriginal.isNotBlank()) FontStyle.Italic else FontStyle.Normal,
                                softWrap = true,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = displayTrans,
                            color = if (state.interimTranslated.isNotBlank()) Color(0xFFE2E8F0) else Color.White,
                            fontSize = fontSizeSp.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = (fontSizeSp + 6f).sp,
                            softWrap = true,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    when {
                        state.errorMessage != null -> {
                            Text(
                                text = "⚠ ${state.errorMessage}",
                                color = Color(0xFFFCA5A5),
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        state.drmSilenceWarning -> {
                            Text(
                                text = DesktopPlatform.silenceWarningText(strings),
                                color = Color(0xFFFDE68A),
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable { onSwitchToMicrophone() }
                            )
                        }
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
