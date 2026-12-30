package com.cohere.transcribe.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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

internal data class ResolvedOverlayStack(
    val prev2Text: String,
    val prev1Orig: String,
    val prev1Text: String,
    val currentOrig: String,
    val currentTrans: String,
    val isStreaming: Boolean,
    val showDivider: Boolean
)

/**
 * Resolves vertical top-to-bottom chronological subtitle slots matching Android's proven overlay:
 * oldest (`prev2`) -> previous (`prev1`) -> hairline divider -> current (`currentOrig` / `currentTrans`).
 */
internal fun resolveOverlayStack(
    state: LiveOverlayState,
    clampedHistory: Int,
    showOriginal: Boolean,
    fallbackStatus: String,
    pausedLabel: String
): ResolvedOverlayStack {
    val isStreaming = state.interimTranslated.isNotBlank() || state.interimOriginal.isNotBlank()
    val prevOffset = if (isStreaming) 0 else 1
    val prevCandidates = if (clampedHistory > 0 && state.recentLines.size > prevOffset) {
        state.recentLines.drop(prevOffset).take(clampedHistory)
    } else {
        emptyList()
    }
    val prev1Line = prevCandidates.getOrNull(0)
    val prev2Line = prevCandidates.getOrNull(1)
    val prev1Text = prev1Line?.let { it.translatedText.ifBlank { it.originalText } }.orEmpty()
    val prev1Orig = if (
        showOriginal &&
        prev1Line != null &&
        prev1Line.originalText.isNotBlank() &&
        prev1Line.originalText != prev1Text
    ) {
        prev1Line.originalText
    } else {
        ""
    }
    val prev2Text = prev2Line?.let { it.translatedText.ifBlank { it.originalText } }.orEmpty()

    val currentOrig: String
    val currentTrans: String
    when {
        state.interimTranslated.isNotBlank() -> {
            currentOrig = state.interimOriginal
            currentTrans = state.interimTranslated
        }
        state.interimOriginal.isNotBlank() -> {
            // Avoid showing identical interim ASR text in both original and translated slots.
            currentOrig = if (showOriginal) state.interimOriginal else ""
            currentTrans = if (showOriginal) "" else state.interimOriginal
        }
        state.latestTranslated.isNotBlank() -> {
            currentOrig = if (showOriginal && state.latestOriginal != state.latestTranslated) state.latestOriginal else ""
            currentTrans = state.latestTranslated
        }
        state.latestOriginal.isNotBlank() -> {
            currentOrig = ""
            currentTrans = state.latestOriginal
        }
        state.errorMessage != null -> {
            currentOrig = ""
            currentTrans = "⚠ ${state.errorMessage}"
        }
        state.isPaused -> {
            currentOrig = ""
            currentTrans = pausedLabel
        }
        else -> {
            currentOrig = ""
            currentTrans = fallbackStatus
        }
    }

    val showDivider = (prev1Text.isNotBlank() || prev2Text.isNotBlank()) &&
        (currentOrig.isNotBlank() || currentTrans.isNotBlank())

    return ResolvedOverlayStack(
        prev2Text = prev2Text,
        prev1Orig = prev1Orig,
        prev1Text = prev1Text,
        currentOrig = currentOrig,
        currentTrans = currentTrans,
        isStreaming = isStreaming,
        showDivider = showDivider
    )
}

/**
 * Deterministic fixed overlay height derived strictly from user layout settings.
 * Keeping the transparent AWT/Skiko window size invariant across live subtitle text updates
 * guarantees zero surface recreation flicker and zero box-size jumping.
 */
internal fun computeFixedOverlayHeightDp(
    clampedHistory: Int,
    showOriginal: Boolean,
    fontSizeSp: Float,
    hasWarningBanner: Boolean,
    autoTranslate: Boolean = true
): Float {
    val safeHistory = clampedHistory.coerceIn(0, 2)
    val effectiveShowOriginal = showOriginal && autoTranslate
    val headerAndPaddingDp = 48f
    val prev2LineH = if (safeHistory >= 2) (fontSizeSp * 0.96f).coerceAtLeast(16f) + 3f else 0f
    val prev1OrigLineH = if (safeHistory >= 1 && effectiveShowOriginal) (fontSizeSp * 0.84f).coerceAtLeast(14f) + 1f else 0f
    val prev1TransLineH = if (safeHistory >= 1) (fontSizeSp * 1.06f).coerceAtLeast(18f) * 2f + 3f else 0f
    val dividerH = if (safeHistory >= 1) 7f else 0f
    val currentOrigH = if (effectiveShowOriginal) (fontSizeSp * 0.96f).coerceAtLeast(16f) * 2f + 2f else 0f
    val currentTransH = (fontSizeSp + 6f) * 2f + 4f
    val warningBannerH = if (hasWarningBanner) 30f else 0f
    return (headerAndPaddingDp + prev2LineH + prev1OrigLineH + prev1TransLineH + dividerH + currentOrigH + currentTransH + warningBannerH)
        .coerceIn(82f, 470f)
}

/**
 * Undecorated, fully transparent, always-on-top floating bilingual subtitle window.
 * Keeps the outer transparent AWT/Skiko window ceiling fixed to enabled layout features
 * (zero Skiko flicker) while bottom-anchoring a wrapContentHeight card so unused
 * space collapses cleanly to zero when features or lines are absent.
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
    onToggleClickThrough: () -> Unit,
    autoTranslate: Boolean = true,
    isLightTheme: Boolean = false
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val density = LocalDensity.current
    val screen = remember { Toolkit.getDefaultToolkit().screenSize }
    val clampedHistory = historyLines.coerceIn(0, 2)
    val effectiveShowOriginal = showOriginal && autoTranslate
    val hasWarningBanner = state.errorMessage != null || state.drmSilenceWarning
    val targetWidth = when (widthPreset) {
        "compact" -> (screen.width * 0.44f).coerceIn(440f, 660f)
        "ultra_wide" -> (screen.width * 0.80f).coerceIn(820f, 1320f)
        else -> (screen.width * 0.60f).coerceIn(620f, 980f)
    }
    val fixedHeightDp = computeFixedOverlayHeightDp(
        clampedHistory = clampedHistory,
        showOriginal = showOriginal,
        fontSizeSp = fontSizeSp,
        hasWarningBanner = hasWarningBanner,
        autoTranslate = autoTranslate
    )
    val currentTransMaxLines = 2

    val defaultX = ((screen.width - targetWidth) / 2f).coerceAtLeast(16f)
    val defaultY = (screen.height - fixedHeightDp - 88f).coerceAtLeast(40f)
    val clampedX = if (savedPosX >= 0) savedPosX.toFloat().coerceIn(0f, (screen.width - targetWidth).coerceAtLeast(0f)) else defaultX
    val clampedY = if (savedPosY >= 0) savedPosY.toFloat().coerceIn(0f, (screen.height - fixedHeightDp).coerceAtLeast(0f)) else defaultY

    val windowState = rememberWindowState(
        position = WindowPosition(clampedX.dp, clampedY.dp),
        size = DpSize(targetWidth.dp, fixedHeightDp.dp)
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

        // Update AWT window geometry ONLY when the user explicitly changes layout settings or warning banner state.
        // Never resize during live subtitle updates (prevents Skiko/AWT transparent surface teardown flicker).
        LaunchedEffect(targetWidth, fixedHeightDp, savedPosX, savedPosY) {
            val prevW = window.width.toFloat()
            val prevH = window.height.toFloat()
            val sizeChanged = abs(prevW - targetWidth) >= 2f || abs(prevH - fixedHeightDp) >= 2f
            val curLoc = runCatching { window.locationOnScreen }.getOrNull()
            val (nextX, nextY) = when {
                savedPosX < 0 || savedPosY < 0 -> {
                    ((screen.width - targetWidth) / 2f).coerceAtLeast(16f) to
                        (screen.height - fixedHeightDp - 88f).coerceAtLeast(40f)
                }
                curLoc != null && prevH > 0f && curLoc.y + prevH / 2f > screen.height / 2f -> {
                    val anchorBottom = curLoc.y + prevH
                    curLoc.x.toFloat().coerceIn(0f, (screen.width - targetWidth).coerceAtLeast(0f)) to
                        (anchorBottom - fixedHeightDp).coerceIn(0f, (screen.height - fixedHeightDp).coerceAtLeast(0f))
                }
                else -> {
                    savedPosX.toFloat().coerceIn(0f, (screen.width - targetWidth).coerceAtLeast(0f)) to
                        savedPosY.toFloat().coerceIn(0f, (screen.height - fixedHeightDp).coerceAtLeast(0f))
                }
            }
            windowState.size = DpSize(targetWidth.dp, fixedHeightDp.dp)
            windowState.position = WindowPosition(nextX.dp, nextY.dp)
            if (sizeChanged) {
                window.setSize(targetWidth.roundToInt(), fixedHeightDp.roundToInt())
            }
            if (curLoc == null || abs(curLoc.x - nextX) >= 2f || abs(curLoc.y - nextY) >= 2f) {
                window.setLocation(nextX.roundToInt(), nextY.roundToInt())
            }
        }

        LaunchedEffect(window, clickThrough, state.isRunning) {
            NativeWindowBridge.applyOverlayWindowStyle(window, "CohereOverlay", clickThrough)
        }

        val hoverSource = remember { MutableInteractionSource() }
        val isHovered by hoverSource.collectIsHoveredAsState()
        val headerAlpha by animateFloatAsState(
            targetValue = if (isHovered || state.isPaused || hasWarningBanner) 1.0f else 0.58f
        )

        var dragOffsetX by remember { mutableStateOf(0) }
        var dragOffsetY by remember { mutableStateOf(0) }

        val latestLineId = state.recentLines.firstOrNull()?.id.orEmpty()
        val slideAnim = remember { Animatable(0f) }
        LaunchedEffect(latestLineId) {
            if (latestLineId.isNotBlank()) {
                slideAnim.snapTo(1f)
                slideAnim.animateTo(0f, tween(180, easing = FastOutSlowInEasing))
            }
        }
        val slideOffsetPx = slideAnim.value * 8f * density.density
        val slideAlphaFactor = 1f - slideAnim.value * 0.16f

        val stack = remember(state, clampedHistory, effectiveShowOriginal, strings.statusSubtitlesPaused, strings.statusStandby) {
            resolveOverlayStack(
                state = state,
                clampedHistory = clampedHistory,
                showOriginal = effectiveShowOriginal,
                fallbackStatus = state.statusText.ifBlank { strings.statusStandby },
                pausedLabel = strings.statusSubtitlesPaused
            )
        }

        var rootW by remember { mutableStateOf(0f) }
        var rootH by remember { mutableStateOf(0f) }
        var cardLeft by remember { mutableStateOf(0f) }
        var cardTop by remember { mutableStateOf(0f) }
        var cardRight by remember { mutableStateOf(0f) }
        var cardBottom by remember { mutableStateOf(0f) }
        var lastClipKey by remember { mutableStateOf("") }

        val clipKey = "${cardLeft.roundToInt()},${cardTop.roundToInt()},${cardRight.roundToInt()},${cardBottom.roundToInt()},${rootW.roundToInt()},${rootH.roundToInt()},${window.width},${window.height}"
        LaunchedEffect(window, clipKey) {
            if (DesktopPlatform.currentOs == DesktopOs.WINDOWS && rootW > 1f && rootH > 1f && cardRight > cardLeft && cardBottom > cardTop) {
                if (clipKey != lastClipKey) {
                    lastClipKey = clipKey
                    NativeWindowBridge.applyOverlayRoundedClipRegion(
                        window = window,
                        cardLeft = cardLeft,
                        cardTop = cardTop,
                        cardRight = cardRight,
                        cardBottom = cardBottom,
                        rootW = rootW,
                        rootH = rootH,
                        cornerRadiusDp = 14f
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    val sz = coords.size
                    rootW = sz.width.toFloat()
                    rootH = sz.height.toFloat()
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .onGloballyPositioned { coords ->
                        val b = coords.boundsInRoot()
                        if (abs(b.left - cardLeft) >= 1f || abs(b.top - cardTop) >= 1f ||
                            abs(b.right - cardRight) >= 1f || abs(b.bottom - cardBottom) >= 1f
                        ) {
                            cardLeft = b.left
                            cardTop = b.top
                            cardRight = b.right
                            cardBottom = b.bottom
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
                                    val sx = loc.x.coerceAtLeast(0)
                                    val sy = loc.y.coerceAtLeast(0)
                                    windowState.position = WindowPosition(sx.dp, sy.dp)
                                    onPositionSaved(sx, sy)
                                }
                            }
                        )
                    },
                shape = RoundedCornerShape(14.dp),
                color = if (isLightTheme) Color(0xEBFFFFFF) else Color(0xDC0A1120),
                contentColor = if (isLightTheme) Color(0xFF0F172A) else Color.White,
                border = BorderStroke(1.dp, if (isLightTheme) Color(0x330F172A) else Color(0x36FFFFFF)),
                shadowElevation = 0.dp
            ) {
                val primaryTextColor = if (isLightTheme) Color(0xFF0F172A) else Color.White
                val streamingTextColor = if (isLightTheme) Color(0xFF1E293B) else Color(0xFFE2E8F0)
                val origTextColor = if (isLightTheme) Color(0xFF475569) else Color(0xFFCBD5E1)
                val prev1Color = if (isLightTheme) Color(0xFF334155) else Color(0xD4E2E8F0)
                val prev1OrigColor = if (isLightTheme) Color(0x9964748B) else Color(0x9994A3B8)
                val prev2Color = if (isLightTheme) Color(0xB364748B) else Color(0x94CBD5E1)
                val dividerColor = if (isLightTheme) Color(0x1F0F172A) else Color(0x2CFFFFFF)
                val headerTextColor = if (isLightTheme) Color(0xFF334155) else Color(0xFFE2E8F0)
                val neutralPillBg = if (isLightTheme) Color(0x180F172A) else Color(0x28FFFFFF)
                val errorTextColor = if (isLightTheme) Color(0xFFB91C1C) else Color(0xFFFCA5A5)
                val warnTextColor = if (isLightTheme) Color(0xFF92400E) else Color(0xFFFDE68A)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    // Auto-dimming micro-header with minHeight so CJK pills never clip vertically
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 28.dp)
                            .alpha(headerAlpha),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val dotColor = when {
                            state.isPaused -> Color(0xFFF59E0B)
                            state.isVadSpeaking -> Color(0xFF10B981)
                            else -> if (isLightTheme) Color(0xFF94A3B8) else Color(0xFF64748B)
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = when {
                                state.isPaused -> strings.statusPaused
                                state.latestLatencyMs > 0L -> LatencyFormatter.formatMs(state.latestLatencyMs)
                                else -> strings.statusListening
                            },
                            color = headerTextColor,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            softWrap = false,
                            fontWeight = FontWeight.Medium
                        )

                        if (state.stickyAutoLangCode.isNotBlank()) {
                            OverlayPill(
                                text = state.stickyAutoLangCode.uppercase(),
                                bgColor = if (isLightTheme) Color(0xFFDBEAFE) else Color(0x383B82F6),
                                textColor = if (isLightTheme) Color(0xFF1E40AF) else Color(0xFFBFDBFE),
                                onClick = null
                            )
                        }

                        OverlayPill(
                            text = if (state.captureSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                                strings.overlaySourceSystem
                            } else {
                                strings.overlaySourceMic
                            },
                            bgColor = if (isLightTheme) Color(0xFFCCFBF1) else Color(0x2D5EEAD4),
                            textColor = if (isLightTheme) Color(0xFF0F766E) else Color(0xFF5EEAD4),
                            onClick = onToggleCaptureSource
                        )

                        if (state.noHistoryMode) {
                            OverlayPill(
                                text = pickText(lang, "無紀錄", "Incognito", "履歴オフ", "기록안함", "无记录"),
                                bgColor = if (isLightTheme) Color(0xFFFEF3C7) else Color(0x38F59E0B),
                                textColor = warnTextColor,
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
                            bgColor = if (isLightTheme) Color(0xFFDBEAFE) else Color(0x2B93C5FD),
                            textColor = if (isLightTheme) Color(0xFF1D4ED8) else Color(0xFFBFDBFE),
                            onClick = onCycleHistoryLines
                        )
                        OverlayPill(
                            text = when (widthPreset) {
                                "compact" -> pickText(lang, "小框", "S", "小", "소", "小框")
                                "ultra_wide" -> pickText(lang, "大框", "L", "大", "대", "大框")
                                else -> pickText(lang, "中框", "M", "中", "중", "中框")
                            },
                            bgColor = neutralPillBg,
                            textColor = headerTextColor,
                            onClick = onCycleWidthPreset
                        )
                        if (DesktopPlatform.currentOs == DesktopOs.WINDOWS || DesktopPlatform.currentOs == DesktopOs.MACOS) {
                            OverlayPill(
                                text = if (clickThrough) {
                                    pickText(lang, "鎖定", "Locked", "固定", "잠금", "锁定")
                                } else {
                                    pickText(lang, "穿透", "Pass", "透過", "투과", "穿透")
                                },
                                bgColor = if (clickThrough) {
                                    if (isLightTheme) Color(0xFFFEF3C7) else Color(0x38F59E0B)
                                } else {
                                    neutralPillBg
                                },
                                textColor = if (clickThrough) warnTextColor else headerTextColor,
                                onClick = onToggleClickThrough
                            )
                        }
                        OverlayIconButton(
                            text = strings.overlayOrig,
                            tint = if (effectiveShowOriginal) {
                                if (isLightTheme) Color(0xFF1D4ED8) else Color(0xFF93C5FD)
                            } else {
                                if (isLightTheme) Color(0xFF94A3B8) else Color(0xFF94A3B8)
                            },
                            onClick = onToggleOriginal
                        )
                        OverlayIconButton(
                            text = "−",
                            tint = headerTextColor,
                            onClick = { onFontSizeChanged((fontSizeSp - 2f).coerceIn(14f, 34f)) }
                        )
                        OverlayIconButton(
                            text = "+",
                            tint = headerTextColor,
                            onClick = { onFontSizeChanged((fontSizeSp + 2f).coerceIn(14f, 34f)) }
                        )
                        OverlayIconButton(
                            text = if (state.isPaused) "▸" else "❚❚",
                            tint = primaryTextColor,
                            onClick = onTogglePause
                        )
                        OverlayIconButton(
                            text = "✕",
                            tint = errorTextColor,
                            onClick = onClose
                        )
                    }

                    // Render only enabled and non-blank subtitle rows — zero dead/empty placeholder boxes
                    if (clampedHistory >= 2 && stack.prev2Text.isNotBlank()) {
                        Text(
                            text = stack.prev2Text,
                            color = prev2Color,
                            fontSize = (fontSizeSp * 0.72f).coerceAtLeast(11.5f).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationY = slideOffsetPx
                                }
                        )
                    }

                    if (clampedHistory >= 1 && effectiveShowOriginal && stack.prev1Orig.isNotBlank()) {
                        Text(
                            text = stack.prev1Orig,
                            color = prev1OrigColor,
                            fontSize = (fontSizeSp * 0.60f).coerceAtLeast(10.5f).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (clampedHistory >= 1 && stack.prev1Text.isNotBlank()) {
                        Text(
                            text = stack.prev1Text,
                            color = prev1Color,
                            fontSize = (fontSizeSp * 0.80f).coerceAtLeast(12.5f).sp,
                            lineHeight = (fontSizeSp * 0.98f).coerceAtLeast(16f).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationY = slideOffsetPx
                                }
                        )
                    }

                    if (clampedHistory >= 1 && stack.showDivider) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = dividerColor,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }

                    if (effectiveShowOriginal && stack.currentOrig.isNotBlank()) {
                        val isStreamingOrig = state.interimOriginal.isNotBlank()
                        val stable = if (isStreamingOrig) state.interimStablePrefix else ""
                        if (isStreamingOrig && stable.isNotEmpty() && stack.currentOrig.startsWith(stable)) {
                            val tentative = stack.currentOrig.substring(stable.length)
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = primaryTextColor.copy(alpha = 0.88f), fontStyle = FontStyle.Normal)) {
                                        append(stable)
                                    }
                                    if (tentative.isNotEmpty()) {
                                        withStyle(SpanStyle(color = origTextColor.copy(alpha = 0.72f), fontStyle = FontStyle.Italic)) {
                                            append(tentative)
                                        }
                                    }
                                },
                                fontSize = (fontSizeSp - 5f).coerceAtLeast(12f).sp,
                                softWrap = true,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                text = stack.currentOrig,
                                color = if (isStreamingOrig) origTextColor.copy(alpha = 0.78f) else origTextColor,
                                fontSize = (fontSizeSp - 5f).coerceAtLeast(12f).sp,
                                fontStyle = if (isStreamingOrig) FontStyle.Italic else FontStyle.Normal,
                                softWrap = true,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (stack.currentTrans.isNotBlank()) {
                        Text(
                            text = stack.currentTrans,
                            color = when {
                                state.errorMessage != null && state.latestTranslated.isBlank() -> errorTextColor
                                state.interimTranslated.isNotBlank() -> streamingTextColor
                                else -> primaryTextColor
                            },
                            fontSize = fontSizeSp.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = (fontSizeSp + 6f).sp,
                            softWrap = true,
                            maxLines = currentTransMaxLines,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight()
                                .graphicsLayer {
                                    if (!stack.isStreaming) {
                                        translationY = slideOffsetPx
                                        alpha = slideAlphaFactor
                                    }
                                }
                        )
                    }

                    if (hasWarningBanner) {
                        when {
                            state.errorMessage != null -> {
                                Text(
                                    text = "⚠ ${state.errorMessage}",
                                    color = errorTextColor,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            state.drmSilenceWarning -> {
                                Text(
                                    text = DesktopPlatform.silenceWarningText(strings),
                                    color = warnTextColor,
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
}

@Composable
private fun OverlayPill(
    text: String,
    bgColor: Color,
    textColor: Color,
    onClick: (() -> Unit)?
) {
    val mod = Modifier
        .defaultMinSize(minHeight = 24.dp)
        .clip(RoundedCornerShape(6.dp))
        .background(bgColor)
        .let { if (onClick != null) it.clickable { onClick() } else it }
        .padding(horizontal = 8.dp, vertical = 3.dp)
    Box(modifier = mod, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 1,
            softWrap = false,
            fontWeight = FontWeight.SemiBold
        )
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
            .defaultMinSize(minWidth = 26.dp, minHeight = 24.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            maxLines = 1,
            softWrap = false,
            fontWeight = FontWeight.SemiBold
        )
    }
}
