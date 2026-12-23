package com.cohere.transcribe.translator.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.model.LatencyFormatter
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.model.ModeLatencyStats
import com.cohere.transcribe.translator.translate.TargetLanguage
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscribeTab(
    state: MainUiState,
    hasOverlayPermission: Boolean,
    hasRecordPermission: Boolean,
    onNavigateToModels: () -> Unit,
    onInputModeSelected: (InputMode) -> Unit,
    onLiveCaptureSourceSelected: (LiveCaptureSource) -> Unit,
    onStartOrStopLiveSubtitles: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onResetLatencyStats: () -> Unit,
    onSourceLanguageSelected: (CohereLanguage) -> Unit,
    onTargetLanguageSelected: (TargetLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    onContinuousVadToggled: (Boolean) -> Unit,
    onToggleRecording: () -> Unit,
    onCancelInference: () -> Unit,
    onPickMediaFile: () -> Unit,
    onRetranslate: () -> Unit,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit,
    onSpeak: (String, Locale) -> Unit,
    onDismissError: () -> Unit,
    onOpenAppSettings: () -> Unit,
    permissionPermanentlyDenied: Boolean
) {
    val scrollState = rememberScrollState()
    val isBusyProcessing = state.isDecodingMedia || state.isTranscribing || state.isTranslating
    val live = state.liveOverlayState
    val stickyHint = when {
        state.sourceLanguage != CohereLanguage.AUTO -> ""
        state.activeInputMode == InputMode.SYSTEM_AUDIO && live.stickyAutoLangCode.isNotBlank() -> live.stickyAutoLangCode
        state.activeInputMode == InputMode.MICROPHONE && state.stickyMicAutoLangCode.isNotBlank() -> state.stickyMicAutoLangCode
        else -> ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        // 1. Contextual Error / Permission Strip (hidden when healthy)
        AnimatedVisibility(visible = state.errorBanner != null || permissionPermanentlyDenied) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.errorBanner ?: "麥克風權限已被拒絕，請至系統設定開啟。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.errorBanner != null) {
                            IconButton(onClick = onDismissError, modifier = Modifier.size(26.dp)) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "關閉",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                    if (permissionPermanentlyDenied) {
                        TextButton(onClick = onOpenAppSettings) {
                            Text("開啟系統設定")
                        }
                    }
                }
            }
        }

        // 2. Compact 1-Row Language Bar
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactSourceLangPicker(
                    selected = state.sourceLanguage,
                    stickyCode = stickyHint,
                    onSelected = onSourceLanguageSelected,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onSwapLanguages, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Rounded.SwapHoriz,
                        contentDescription = "交換語言",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                CompactTargetLangPicker(
                    selected = state.targetLanguage,
                    onSelected = onTargetLanguageSelected,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. Compact 3-Mode Switcher
        val modeLabels = listOf("即時字幕", "麥克風", "影音檔")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            InputMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = state.activeInputMode == mode,
                    onClick = { onInputModeSelected(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = InputMode.entries.size),
                    label = {
                        Text(
                            text = modeLabels[index],
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        // 4. Focused Mode Workspace
        when (state.activeInputMode) {
            InputMode.SYSTEM_AUDIO -> {
                LiveSubtitleWorkspace(
                    state = state,
                    hasOverlayPermission = hasOverlayPermission,
                    hasRecordPermission = hasRecordPermission,
                    onCaptureSourceSelected = onLiveCaptureSourceSelected,
                    onStartOrStop = onStartOrStopLiveSubtitles,
                    onRequestOverlayPermission = onRequestOverlayPermission,
                    onNavigateToModels = onNavigateToModels,
                    onCopy = onCopy,
                    onShare = onShare
                )
            }
            InputMode.MICROPHONE -> {
                if (state.isRecording && state.continuousVadMode) {
                    CompactVadBar(
                        label = if (state.inAppVadSpeaking) "語音偵測中" else "監聽靜音中",
                        probability = state.inAppVadProb,
                        isSpeaking = state.inAppVadSpeaking
                    )
                }
                UnifiedBilingualCard(
                    originalText = state.currentTranscript,
                    translatedText = state.currentTranslation,
                    originalPlaceholder = if (state.isRecording) "請直接說話..." else "點擊下方麥克風開始辨識",
                    translatedPlaceholder = if (state.autoTranslate) "翻譯結果將顯示於此" else "已關閉自動翻譯",
                    detectedLabel = if (state.sourceLanguage == CohereLanguage.AUTO && state.lastDetectedSourceCode.isNotBlank()) {
                        state.lastDetectedSourceCode.uppercase()
                    } else {
                        null
                    },
                    isOriginalBusy = state.isTranscribing,
                    isTranslationBusy = state.isTranslating,
                    onSpeakTranslated = { onSpeak(state.currentTranslation.ifBlank { state.currentTranscript }, state.targetLanguage.ttsLocale) },
                    onCopy = {
                        val content = buildString {
                            if (state.currentTranscript.isNotBlank()) appendLine(state.currentTranscript)
                            if (state.currentTranslation.isNotBlank()) append(state.currentTranslation)
                        }.trim()
                        onCopy("辨識與翻譯", content)
                    },
                    onShare = {
                        val content = buildString {
                            if (state.currentTranscript.isNotBlank()) appendLine(state.currentTranscript)
                            if (state.currentTranslation.isNotBlank()) append(state.currentTranslation)
                        }.trim()
                        onShare(content)
                    },
                    onRetranslate = if (state.currentTranscript.isNotBlank() && !state.isTranslating) onRetranslate else null
                )
                CleanMicDock(
                    state = state,
                    isBusyProcessing = isBusyProcessing,
                    onContinuousVadToggled = onContinuousVadToggled,
                    onToggleRecording = onToggleRecording,
                    onCancelInference = onCancelInference
                )
            }
            InputMode.MEDIA_FILE -> {
                CompactMediaPickerBar(
                    state = state,
                    isBusyProcessing = isBusyProcessing,
                    onPickMediaFile = onPickMediaFile,
                    onCancelInference = onCancelInference
                )
                UnifiedBilingualCard(
                    originalText = state.currentTranscript,
                    translatedText = state.currentTranslation,
                    originalPlaceholder = if (state.isDecodingMedia) "正在抽取音軌..." else "選擇影片或音訊檔案開始辨識",
                    translatedPlaceholder = if (state.autoTranslate) "翻譯結果將顯示於此" else "已關閉自動翻譯",
                    detectedLabel = if (state.sourceLanguage == CohereLanguage.AUTO && state.lastDetectedSourceCode.isNotBlank()) {
                        state.lastDetectedSourceCode.uppercase()
                    } else {
                        null
                    },
                    isOriginalBusy = state.isDecodingMedia || state.isTranscribing,
                    isTranslationBusy = state.isTranslating,
                    onSpeakTranslated = { onSpeak(state.currentTranslation.ifBlank { state.currentTranscript }, state.targetLanguage.ttsLocale) },
                    onCopy = {
                        val content = buildString {
                            if (state.currentTranscript.isNotBlank()) appendLine(state.currentTranscript)
                            if (state.currentTranslation.isNotBlank()) append(state.currentTranslation)
                        }.trim()
                        onCopy("辨識與翻譯", content)
                    },
                    onShare = {
                        val content = buildString {
                            if (state.currentTranscript.isNotBlank()) appendLine(state.currentTranscript)
                            if (state.currentTranslation.isNotBlank()) append(state.currentTranslation)
                        }.trim()
                        onShare(content)
                    },
                    onRetranslate = if (state.currentTranscript.isNotBlank() && !state.isTranslating) onRetranslate else null
                )
            }
        }

        // 5. Compact Expandable Latency Strip
        ExpandableLatencyStrip(
            activeMode = state.activeInputMode,
            isDecodingMedia = state.isDecodingMedia,
            isTranscribing = state.isTranscribing,
            isTranslating = state.isTranslating,
            isLiveRunning = live.isRunning,
            liveElapsedMs = state.liveElapsedLatencyMs,
            liveTtftMs = state.liveFirstTokenLatencyMs,
            liveChunkProgress = state.liveChunkProgress,
            liveOverlayLatencyMs = live.latestLatencyMs,
            systemAudioStats = state.systemAudioLatencyStats,
            micStats = state.micLatencyStats,
            mediaStats = state.mediaFileLatencyStats,
            onResetStats = onResetLatencyStats
        )

        Spacer(modifier = Modifier.height(10.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveSubtitleWorkspace(
    state: MainUiState,
    hasOverlayPermission: Boolean,
    hasRecordPermission: Boolean,
    onCaptureSourceSelected: (LiveCaptureSource) -> Unit,
    onStartOrStop: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onNavigateToModels: () -> Unit,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit
) {
    val live = state.liveOverlayState
    val modelReady = state.activeLoadedVariant != null
    val needsMicPerm = state.liveCaptureSource == LiveCaptureSource.MICROPHONE && !hasRecordPermission
    val hasMissingPrereq = !modelReady || !hasOverlayPermission || needsMicPerm

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Compact 2-pill source selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiveSourcePill(
                label = "全系統音訊內錄",
                selected = state.liveCaptureSource == LiveCaptureSource.SYSTEM_PLAYBACK,
                enabled = !live.isRunning,
                onClick = { onCaptureSourceSelected(LiveCaptureSource.SYSTEM_PLAYBACK) },
                modifier = Modifier.weight(1f)
            )
            LiveSourcePill(
                label = "麥克風收音",
                selected = state.liveCaptureSource == LiveCaptureSource.MICROPHONE,
                enabled = !live.isRunning,
                onClick = { onCaptureSourceSelected(LiveCaptureSource.MICROPHONE) },
                modifier = Modifier.weight(1f)
            )
        }

        // Show prerequisites ONLY when something is missing
        if (hasMissingPrereq) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!modelReady) {
                    AssistChip(onClick = onNavigateToModels, label = { Text("前往載入模型") })
                }
                if (!hasOverlayPermission) {
                    AssistChip(onClick = onRequestOverlayPermission, label = { Text("開啟懸浮視窗權限") })
                }
                if (needsMicPerm) {
                    AssistChip(onClick = onStartOrStop, label = { Text("允許麥克風權限") })
                }
            }
        }

        // Single clean primary CTA pill button
        Button(
            onClick = onStartOrStop,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = if (live.isRunning) {
                ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            } else {
                ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            }
        ) {
            Icon(
                imageVector = if (live.isRunning) Icons.Rounded.Stop else Icons.Rounded.Subtitles,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (live.isRunning) "停止即時字幕" else "啟動即時字幕",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (state.downloadingMlKitLanguages.isNotEmpty()) {
            val names = state.downloadingMlKitLanguages.joinToString("、") {
                com.cohere.transcribe.translator.translate.MlKitOfflineTranslator.displayNameForMlKit(it)
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "正在下載離線翻譯語言包：$names...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        if (live.errorMessage != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = live.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onNavigateToModels) {
                        Text("語言包設定")
                    }
                }
            }
        }

        if (live.drmSilenceWarning) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "偵測到持續靜音（此 App 可能封鎖內錄或屬通話音訊），可點擊懸浮窗「全系統」標籤或提示列一鍵切至麥克風收音。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (live.isRunning) {
            CompactVadBar(
                label = when {
                    live.isPaused -> "已暫停"
                    live.isVadSpeaking -> "語音偵測中"
                    else -> "監聽中"
                },
                probability = live.vadSpeechProb,
                isSpeaking = live.isVadSpeaking && !live.isPaused
            )
        }

        // Clean Bilingual Subtitle Feed
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp)
        ) {
            val hasLines = live.interimOriginal.isNotBlank() || live.recentLines.isNotEmpty()
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (live.isRunning) "即時字幕" else "最近字幕",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (live.recentLines.isNotEmpty()) {
                        Row {
                            IconButton(
                                onClick = {
                                    val text = live.recentLines.reversed().joinToString("\n\n") {
                                        "${it.translatedText}\n${it.originalText}".trim()
                                    }
                                    onCopy("即時字幕", text)
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "複製", modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = {
                                    val text = live.recentLines.reversed().joinToString("\n\n") {
                                        "${it.translatedText}\n${it.originalText}".trim()
                                    }
                                    onShare(text)
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = "分享", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                if (!hasLines) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (live.isRunning) "播放任何 App 音訊（影片、瀏覽器、Podcast、遊戲、音樂等）即會浮現即時字幕" else "啟動後支援全系統音訊輸出（影片、瀏覽器、Podcast、社群、遊戲，含耳機與喇叭）；遇通話或 DRM 封鎖可於懸浮窗一鍵切麥克風",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    if (live.interimOriginal.isNotBlank()) {
                        Text(
                            text = live.interimOriginal,
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    live.recentLines.take(10).forEachIndexed { idx, line ->
                        if (idx > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (line.translatedText.isNotBlank()) {
                                Text(
                                    text = line.translatedText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = line.originalText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSourcePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        } else {
            null
        },
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactVadBar(
    label: String,
    probability: Float,
    isSpeaking: Boolean
) {
    val activeColor = if (isSpeaking) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = activeColor, modifier = Modifier.size(15.dp))
        Text(
            text = "Silero VAD • $label",
            style = MaterialTheme.typography.labelSmall,
            color = activeColor,
            fontWeight = FontWeight.Medium
        )
        LinearProgressIndicator(
            progress = { probability.coerceIn(0f, 1f) },
            color = activeColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
        )
    }
}

@Composable
private fun UnifiedBilingualCard(
    originalText: String,
    translatedText: String,
    originalPlaceholder: String,
    translatedPlaceholder: String,
    detectedLabel: String?,
    isOriginalBusy: Boolean,
    isTranslationBusy: Boolean,
    onSpeakTranslated: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onRetranslate: (() -> Unit)?
) {
    val hasAnyText = originalText.isNotBlank() || translatedText.isNotBlank()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 210.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (detectedLabel != null) "原文（$detectedLabel）" else "原文",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (isOriginalBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp)
                }
            }
            Text(
                text = originalText.ifBlank { originalPlaceholder },
                style = MaterialTheme.typography.bodyMedium,
                color = if (originalText.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "譯文",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (isTranslationBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp)
                }
            }
            Text(
                text = translatedText.ifBlank { translatedPlaceholder },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (translatedText.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                color = if (translatedText.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onRetranslate != null) {
                    IconButton(onClick = onRetranslate, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "重新翻譯", modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onSpeakTranslated, enabled = hasAnyText, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "朗讀", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onCopy, enabled = hasAnyText, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "複製", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onShare, enabled = hasAnyText, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Share, contentDescription = "分享", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun CleanMicDock(
    state: MainUiState,
    isBusyProcessing: Boolean,
    onContinuousVadToggled: (Boolean) -> Unit,
    onToggleRecording: () -> Unit,
    onCancelInference: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.isRecording) {
            LiveAmplitudeBars(amplitude = state.liveAmplitude)
            if (!state.continuousVadMode) {
                Text(
                    text = "%.1f s".format(state.recordingDurationSec),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        } else {
            Text(
                text = state.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.continuousVadMode,
                onClick = { onContinuousVadToggled(!state.continuousVadMode) },
                label = { Text("連續 VAD") }
            )

            FloatingActionButton(
                onClick = onToggleRecording,
                shape = CircleShape,
                modifier = Modifier.size(68.dp),
                containerColor = if (state.isRecording) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp)
            ) {
                Icon(
                    imageVector = if (state.isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (state.isRecording) "停止錄音" else "開始錄音",
                    modifier = Modifier.size(30.dp),
                    tint = if (state.isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                )
            }

            if (isBusyProcessing) {
                OutlinedButton(onClick = onCancelInference) {
                    Text("取消")
                }
            } else {
                Spacer(modifier = Modifier.width(78.dp))
            }
        }
    }
}

@Composable
private fun CompactMediaPickerBar(
    state: MainUiState,
    isBusyProcessing: Boolean,
    onPickMediaFile: () -> Unit,
    onCancelInference: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onPickMediaFile,
                enabled = !isBusyProcessing,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = state.activeMediaFileName.ifBlank { "選擇影片或音訊檔案" },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isBusyProcessing) {
                OutlinedButton(
                    onClick = onCancelInference,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("取消")
                }
            }
        }

        val progress = state.liveChunkProgress
        if (state.isDecodingMedia) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else if (isBusyProcessing && progress != null && progress.second > 1) {
            LinearProgressIndicator(
                progress = { (progress.first.toFloat() / progress.second.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ExpandableLatencyStrip(
    activeMode: InputMode,
    isDecodingMedia: Boolean,
    isTranscribing: Boolean,
    isTranslating: Boolean,
    isLiveRunning: Boolean,
    liveElapsedMs: Long,
    liveTtftMs: Long,
    liveChunkProgress: Pair<Int, Int>?,
    liveOverlayLatencyMs: Long,
    systemAudioStats: ModeLatencyStats,
    micStats: ModeLatencyStats,
    mediaStats: ModeLatencyStats,
    onResetStats: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val isBusy = isDecodingMedia || isTranscribing || isTranslating
    val activeStats = when (activeMode) {
        InputMode.SYSTEM_AUDIO -> systemAudioStats
        InputMode.MICROPHONE -> micStats
        InputMode.MEDIA_FILE -> mediaStats
    }
    val hasAnyStats = systemAudioStats.sampleCount > 0 || micStats.sampleCount > 0 || mediaStats.sampleCount > 0

    val summaryText = when {
        isBusy -> when {
            isDecodingMedia -> "解碼抽音中 ${LatencyFormatter.formatMs(liveElapsedMs)}"
            liveChunkProgress != null && liveChunkProgress.second > 1 ->
                "分段 ${liveChunkProgress.first}/${liveChunkProgress.second} • ${LatencyFormatter.formatMs(liveElapsedMs)}"
            liveTtftMs > 0L ->
                "處理中 ${LatencyFormatter.formatMs(liveElapsedMs)} • 首字 ${LatencyFormatter.formatMs(liveTtftMs)}"
            else -> "處理中 ${LatencyFormatter.formatMs(liveElapsedMs)}"
        }
        activeStats.latest != null -> {
            val l = activeStats.latest
            buildString {
                append("延遲 ${LatencyFormatter.formatMs(l.totalLatencyMs)}")
                if (l.firstTokenLatencyMs > 0L) append(" • 首字 ${LatencyFormatter.formatMs(l.firstTokenLatencyMs)}")
                if (l.translateLatencyMs > 0L) append(" • 翻譯 ${LatencyFormatter.formatMs(l.translateLatencyMs)}")
                append(" • RTF ${LatencyFormatter.formatRtf(l.rtf)}")
            }
        }
        isLiveRunning && liveOverlayLatencyMs > 0L -> "延遲 ${LatencyFormatter.formatMs(liveOverlayLatencyMs)}"
        else -> "延遲監測 • 點擊展開三模式明細"
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "收合延遲明細" else "展開延遲明細",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    CompactModeStatsRow(systemAudioStats, isActive = activeMode == InputMode.SYSTEM_AUDIO)
                    CompactModeStatsRow(micStats, isActive = activeMode == InputMode.MICROPHONE)
                    CompactModeStatsRow(mediaStats, isActive = activeMode == InputMode.MEDIA_FILE)
                    if (hasAnyStats) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = onResetStats) {
                                Text("重設統計", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactModeStatsRow(
    stats: ModeLatencyStats,
    isActive: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stats.mode.displayNameZh,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (stats.sampleCount > 0) "${stats.sampleCount} 次" else "尚無紀錄",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val latest = stats.latest
        if (latest != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val queueOrDecodeLabel = if (stats.mode == InputMode.MEDIA_FILE) "解碼" else "佇列"
                Text(
                    text = "總計 ${LatencyFormatter.formatMs(latest.totalLatencyMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (latest.firstTokenLatencyMs > 0L) {
                    Text(
                        text = "首字 ${LatencyFormatter.formatMs(latest.firstTokenLatencyMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "ASR ${LatencyFormatter.formatMs(latest.asrLatencyMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$queueOrDecodeLabel ${LatencyFormatter.formatMs(latest.captureOrDecodeLatencyMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (latest.translateLatencyMs > 0L) {
                    Text(
                        text = "翻譯 ${LatencyFormatter.formatMs(latest.translateLatencyMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "RTF ${LatencyFormatter.formatRtf(latest.rtf)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (stats.sampleCount > 1) {
                Text(
                    text = "平均 ${LatencyFormatter.formatMs(stats.avgTotalLatencyMs)} • RTF ${LatencyFormatter.formatRtf(stats.avgRtf)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
private fun CompactSourceLangPicker(
    selected: CohereLanguage,
    stickyCode: String,
    onSelected: (CohereLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val display = if (selected == CohereLanguage.AUTO && stickyCode.isNotBlank()) {
        "自動 (${stickyCode.uppercase()})"
    } else {
        selected.displayNameZh
    }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = display,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            CohereLanguage.entries.forEach { lang ->
                DropdownMenuItem(
                    text = { Text("${lang.displayNameZh} (${lang.code})") },
                    onClick = { onSelected(lang); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun CompactTargetLangPicker(
    selected: TargetLanguage,
    onSelected: (TargetLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = selected.displayNameZh,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            TargetLanguage.entries.forEach { lang ->
                DropdownMenuItem(
                    text = { Text("${lang.displayNameZh} (${lang.code})") },
                    onClick = { onSelected(lang); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun LiveAmplitudeBars(amplitude: Float) {
    val barWeights = listOf(0.45f, 0.7f, 1.0f, 0.85f, 0.6f, 0.95f, 0.75f, 0.5f, 0.8f, 0.4f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(28.dp)
    ) {
        barWeights.forEachIndexed { idx, w ->
            val targetHeight = (5f + 22f * (amplitude * w).coerceIn(0f, 1f))
            val animHeight by animateFloatAsState(targetValue = targetHeight, label = "bar_$idx")
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(animHeight.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}
