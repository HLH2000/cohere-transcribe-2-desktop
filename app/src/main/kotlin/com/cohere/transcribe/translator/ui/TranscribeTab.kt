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
import com.cohere.transcribe.core.SubtitleExportFormat
import com.cohere.transcribe.core.SubtitleExporter
import com.cohere.transcribe.core.SubtitleTrackMode
import com.cohere.transcribe.core.displayName
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.model.LatencyFormatter
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.model.ModeLatencyStats
import com.cohere.transcribe.translator.model.displayName
import com.cohere.transcribe.translator.translate.TargetLanguage
import com.cohere.transcribe.translator.translate.displayName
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
    onMediaExportFormatSelected: (SubtitleExportFormat) -> Unit = {},
    onMediaExportTrackSelected: (SubtitleTrackMode) -> Unit = {},
    onSaveMediaExport: (SubtitleExportFormat, SubtitleTrackMode) -> Unit = { _, _ -> },
    onShareMediaExport: (SubtitleExportFormat, SubtitleTrackMode) -> Unit = { _, _ -> },
    onRetranslate: () -> Unit,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit,
    onSpeak: (String, Locale) -> Unit,
    onDismissError: () -> Unit,
    onOpenAppSettings: () -> Unit,
    permissionPermanentlyDenied: Boolean,
    onToggleNoHistoryMode: (Boolean) -> Unit,
    onClearLiveDisplayOnly: () -> Unit,
    onExportLiveTxt: () -> Unit = {},
    onDismissOnboarding: () -> Unit,
    onReopenOnboarding: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val scrollState = rememberScrollState()
    val isBusyProcessing = state.isDecodingMedia || state.isTranscribing || state.isTranslating
    val live = state.liveOverlayState
    val anyAsrLoaded = state.activeLoadedVariant != null || state.senseVoiceState.isLoaded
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

        // 0. Compact 1-row setup strip (auto-hidden once any ASR model is loaded or dismissed)
        AnimatedVisibility(visible = !state.onboardingDismissed && !anyAsrLoaded) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = pickText(
                            lang,
                            "請先至設定載入語音模型（Cohere / SenseVoice）與 MarianMT 語言包",
                            "Load an ASR model (Cohere / SenseVoice) & MarianMT pack in Settings",
                            "設定で音声モデルと MarianMT を導入してください",
                            "설정에서 음성 모델과 MarianMT를 먼저 로드하세요",
                            "请先至设置加载语音模型（Cohere / SenseVoice）与 MarianMT 语言包"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = onNavigateToModels,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(pickText(lang, "前往", "Setup", "設定へ", "이동", "前往"), style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = onDismissOnboarding, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.close, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // 1. Contextual Error / Permission Strip (hidden when healthy)
        AnimatedVisibility(visible = state.errorBanner != null || permissionPermanentlyDenied) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.errorBanner ?: strings.micPermissionDenied,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.errorBanner != null) {
                            IconButton(onClick = onDismissError, modifier = Modifier.size(26.dp)) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = strings.close,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                    if (permissionPermanentlyDenied) {
                        TextButton(onClick = onOpenAppSettings) {
                            Text(strings.openSystemSettings)
                        }
                    }
                }
            }
        }

        // 2. Compact 1-Row Language Bar
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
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
                        contentDescription = strings.swapLanguages,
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

        // 3. Compact 3-Mode Switcher + No-History Toggle
        val modeLabels = listOf(strings.modeLiveShort, strings.modeMicShort, strings.modeMediaShort)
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.noHistoryMode,
                onClick = { onToggleNoHistoryMode(!state.noHistoryMode) },
                label = {
                    Text(
                        if (state.noHistoryMode) {
                            pickText(lang, "無紀錄翻譯：已開啟", "No-History: ON", "履歴なし: ON", "기록 안 함: ON", "无记录翻译：已开启")
                        } else {
                            pickText(lang, "無紀錄翻譯", "No-History", "履歴なし", "기록 안 함", "无记录翻译")
                        },
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
            Spacer(modifier = Modifier.weight(1f))
            if (state.activeInputMode != InputMode.SYSTEM_AUDIO && (state.currentTranscript.isNotBlank() || state.currentTranslation.isNotBlank())) {
                TextButton(onClick = onClearLiveDisplayOnly) {
                    Text(
                        pickText(lang, "清空畫面", "Clear Screen", "画面消去", "화면 지우기", "清空画面"),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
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
                    onClearLiveDisplayOnly = onClearLiveDisplayOnly,
                    onExportLiveTxt = onExportLiveTxt,
                    onCopy = onCopy,
                    onShare = onShare
                )
            }
            InputMode.MICROPHONE -> {
                if (state.isRecording && state.continuousVadMode) {
                    CompactVadBar(
                        label = if (state.inAppVadSpeaking) strings.statusSpeaking else strings.statusSilence,
                        probability = state.inAppVadProb,
                        isSpeaking = state.inAppVadSpeaking
                    )
                }
                UnifiedBilingualCard(
                    originalText = state.currentTranscript,
                    translatedText = state.currentTranslation,
                    originalPlaceholder = if (state.isRecording) strings.micPlaceholderActive else strings.micPlaceholderIdle,
                    translatedPlaceholder = if (state.autoTranslate) strings.translationPlaceholderActive else strings.translationDisabled,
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
                        onCopy(strings.historyRecordContent, content)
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
                if (state.mediaSegments.isNotEmpty()) {
                    var fmtExpanded by remember { mutableStateOf(false) }
                    var trkExpanded by remember { mutableStateOf(false) }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = pickText(
                                    lang,
                                    "匯出時間軸字幕（${state.mediaSegments.size} 段）",
                                    "Export Timed Subtitles (${state.mediaSegments.size} cues)",
                                    "タイムスタンプ字幕出力（${state.mediaSegments.size} 件）",
                                    "타임스탬프 자막 내보내기 (${state.mediaSegments.size}개)",
                                    "导出时间轴字幕（${state.mediaSegments.size} 段）"
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box {
                                    FilterChip(
                                        selected = true,
                                        onClick = { fmtExpanded = true },
                                        label = { Text(".${state.mediaExportFormat.extension.uppercase()} ▾") }
                                    )
                                    DropdownMenu(expanded = fmtExpanded, onDismissRequest = { fmtExpanded = false }) {
                                        SubtitleExportFormat.entries.forEach { fmt ->
                                            DropdownMenuItem(
                                                text = { Text("${if (fmt == state.mediaExportFormat) "✓ " else ""}${fmt.displayName(lang)}") },
                                                onClick = { fmtExpanded = false; onMediaExportFormatSelected(fmt) }
                                            )
                                        }
                                    }
                                }
                                Box {
                                    FilterChip(
                                        selected = false,
                                        onClick = { trkExpanded = true },
                                        label = { Text("${state.mediaExportTrack.displayName(lang)} ▾") }
                                    )
                                    DropdownMenu(expanded = trkExpanded, onDismissRequest = { trkExpanded = false }) {
                                        SubtitleTrackMode.entries.forEach { tr ->
                                            DropdownMenuItem(
                                                text = { Text("${if (tr == state.mediaExportTrack) "✓ " else ""}${tr.displayName(lang)}") },
                                                onClick = { trkExpanded = false; onMediaExportTrackSelected(tr) }
                                            )
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onSaveMediaExport(state.mediaExportFormat, state.mediaExportTrack) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(pickText(lang, "儲存字幕檔", "Save File", "ファイル保存", "파일 저장", "保存字幕文件"))
                                }
                                if (state.mediaExportFormat != SubtitleExportFormat.TXT) {
                                    OutlinedButton(
                                        onClick = { onSaveMediaExport(SubtitleExportFormat.TXT, state.mediaExportTrack) }
                                    ) {
                                        Text(pickText(lang, ".TXT", ".TXT", ".TXT", ".TXT", ".TXT"))
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onShareMediaExport(state.mediaExportFormat, state.mediaExportTrack) }
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.share)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            state.mediaSegments.take(20).forEach { seg ->
                                val stamp = "[${SubtitleExporter.formatVttTime(seg.startMs)} → ${SubtitleExporter.formatVttTime(seg.endMs)}]"
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(stamp, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    if (seg.translatedText.isNotBlank()) {
                                        Text(seg.translatedText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                    Text(seg.originalText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (state.mediaSegments.size > 20) {
                                Text(
                                    text = "… +${state.mediaSegments.size - 20}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                UnifiedBilingualCard(
                    originalText = state.currentTranscript,
                    translatedText = state.currentTranslation,
                    originalPlaceholder = if (state.isDecodingMedia) strings.mediaPlaceholderActive else strings.mediaPlaceholderIdle,
                    translatedPlaceholder = if (state.autoTranslate) strings.translationPlaceholderActive else strings.translationDisabled,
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
                        onCopy(strings.historyRecordContent, content)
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
    onClearLiveDisplayOnly: () -> Unit,
    onExportLiveTxt: () -> Unit = {},
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val live = state.liveOverlayState
    val modelReady = state.activeLoadedVariant != null || state.senseVoiceState.isLoaded
    val needsMicPerm = state.liveCaptureSource == LiveCaptureSource.MICROPHONE && !hasRecordPermission
    val hasMissingPrereq = !modelReady || !hasOverlayPermission || needsMicPerm

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Compact 2-pill source selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiveSourcePill(
                label = strings.sourceSystemPill,
                selected = state.liveCaptureSource == LiveCaptureSource.SYSTEM_PLAYBACK,
                enabled = !live.isRunning,
                onClick = { onCaptureSourceSelected(LiveCaptureSource.SYSTEM_PLAYBACK) },
                modifier = Modifier.weight(1f)
            )
            LiveSourcePill(
                label = strings.sourceMicPill,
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
                    AssistChip(onClick = onNavigateToModels, label = { Text(strings.goToLoadModel) })
                }
                if (!hasOverlayPermission) {
                    AssistChip(onClick = onRequestOverlayPermission, label = { Text(strings.enableOverlayPermission) })
                }
                if (needsMicPerm) {
                    AssistChip(onClick = onStartOrStop, label = { Text(strings.allowMicPermission) })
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
                text = if (live.isRunning) strings.stopLiveSubtitles else strings.startLiveSubtitles,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (state.downloadingBergamotPairs.isNotEmpty()) {
            val statusText = state.downloadingBergamotPairs.values.joinToString(" • ")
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
                        text = "MarianMT: $statusText",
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
                        Text(strings.languagePackSettings)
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
                    text = strings.drmSilenceWarningAndroid,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (live.isRunning) {
            CompactVadBar(
                label = when {
                    live.isPaused -> strings.statusPaused
                    live.isVadSpeaking -> strings.statusSpeaking
                    else -> strings.statusListening
                },
                probability = live.vadSpeechProb,
                isSpeaking = live.isVadSpeaking && !live.isPaused
            )
            if (live.autoVadStatus.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = live.autoVadStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Clean Bilingual Subtitle Feed
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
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
                        text = if (live.isRunning) strings.liveSubtitlesLabel else strings.recentSubtitlesLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (live.recentLines.isNotEmpty() || live.interimOriginal.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (live.recentLines.isNotEmpty() || live.latestOriginal.isNotBlank()) {
                                TextButton(onClick = onExportLiveTxt) {
                                    Text(
                                        pickText(lang, "匯出 .TXT", ".TXT", ".TXT", ".TXT", "导出 .TXT"),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            TextButton(onClick = onClearLiveDisplayOnly) {
                                Text(
                                    pickText(lang, "清空畫面", "Clear", "消去", "지우기", "清空画面"),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (live.recentLines.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        val text = live.recentLines.reversed().joinToString("\n\n") {
                                            "${it.translatedText}\n${it.originalText}".trim()
                                        }
                                        onCopy(strings.liveSubtitlesLabel, text)
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(16.dp))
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
                                    Icon(Icons.Rounded.Share, contentDescription = strings.share, modifier = Modifier.size(16.dp))
                                }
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
                            text = if (live.isRunning) strings.liveEmptyAndroidRunning else strings.liveEmptyAndroidIdle,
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
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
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
    val strings = LocalStrings.current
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
                    text = if (detectedLabel != null) "${strings.originalLabel} ($detectedLabel)" else strings.originalLabel,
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
                    text = strings.translationLabel,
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
                        Icon(Icons.Rounded.Refresh, contentDescription = strings.retranslate, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onSpeakTranslated, enabled = hasAnyText, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = strings.speak, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onCopy, enabled = hasAnyText, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onShare, enabled = hasAnyText, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Share, contentDescription = strings.share, modifier = Modifier.size(18.dp))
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
    val strings = LocalStrings.current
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
                label = { Text(strings.continuousVad) }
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
                    contentDescription = if (state.isRecording) strings.stopRecording else strings.startRecording,
                    modifier = Modifier.size(30.dp),
                    tint = if (state.isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                )
            }

            if (isBusyProcessing) {
                OutlinedButton(onClick = onCancelInference) {
                    Text(strings.cancel)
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
    val strings = LocalStrings.current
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
                    text = state.activeMediaFileName.ifBlank { strings.chooseMediaButton },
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
                    Text(strings.cancel)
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
    val strings = LocalStrings.current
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
            isDecodingMedia -> strings.metricDecodingElapsed(LatencyFormatter.formatMs(liveElapsedMs))
            liveChunkProgress != null && liveChunkProgress.second > 1 ->
                strings.metricChunkProgress(liveChunkProgress.first, liveChunkProgress.second, LatencyFormatter.formatMs(liveElapsedMs))
            liveTtftMs > 0L ->
                strings.metricProcessingTtft(LatencyFormatter.formatMs(liveElapsedMs), LatencyFormatter.formatMs(liveTtftMs))
            else -> strings.metricProcessing(LatencyFormatter.formatMs(liveElapsedMs))
        }
        activeStats.latest != null -> {
            val l = activeStats.latest
            buildString {
                append("${strings.metricLatency} ${LatencyFormatter.formatMs(l.totalLatencyMs)}")
                if (l.firstTokenLatencyMs > 0L) append(" • ${strings.metricTtft} ${LatencyFormatter.formatMs(l.firstTokenLatencyMs)}")
                if (l.translateLatencyMs > 0L) append(" • ${strings.metricTranslate} ${LatencyFormatter.formatMs(l.translateLatencyMs)}")
                append(" • RTF ${LatencyFormatter.formatRtf(l.rtf)}")
            }
        }
        isLiveRunning && liveOverlayLatencyMs > 0L -> "${strings.metricLatency} ${LatencyFormatter.formatMs(liveOverlayLatencyMs)}"
        else -> strings.metricExpandHint
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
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
                    contentDescription = if (expanded) strings.metricCollapseDesc else strings.metricExpandDesc,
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
                                Text(strings.metricResetStats, style = MaterialTheme.typography.labelSmall)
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
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stats.mode.displayName(lang),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (stats.sampleCount > 0) strings.sampleCount(stats.sampleCount) else strings.metricNoRecord,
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
                val queueOrDecodeLabel = if (stats.mode == InputMode.MEDIA_FILE) strings.metricDecode else strings.metricQueue
                Text(
                    text = "${strings.metricTotal} ${LatencyFormatter.formatMs(latest.totalLatencyMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (latest.firstTokenLatencyMs > 0L) {
                    Text(
                        text = "${strings.metricTtft} ${LatencyFormatter.formatMs(latest.firstTokenLatencyMs)}",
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
                        text = "${strings.metricTranslate} ${LatencyFormatter.formatMs(latest.translateLatencyMs)}",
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
                    text = "${strings.metricAvg} ${LatencyFormatter.formatMs(stats.avgTotalLatencyMs)} • RTF ${LatencyFormatter.formatRtf(stats.avgRtf)}",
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
    val lang = LocalUiLanguage.current
    var expanded by remember { mutableStateOf(false) }
    val display = if (selected == CohereLanguage.AUTO && stickyCode.isNotBlank()) {
        "${pickText(lang, "自動", "Auto", "自動", "자동", "自动")} (${stickyCode.uppercase()})"
    } else {
        selected.displayName(lang)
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
            CohereLanguage.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${option.displayName(lang)} (${option.code})") },
                    onClick = { onSelected(option); expanded = false }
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
    val lang = LocalUiLanguage.current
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
                text = selected.displayName(lang),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            TargetLanguage.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${option.displayName(lang)} (${option.code})") },
                    onClick = { onSelected(option); expanded = false }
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
