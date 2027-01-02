package com.cohere.transcribe.translator.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cohere.transcribe.core.AppThemeMode
import com.cohere.transcribe.core.AppUiLanguage
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.translator.model.CohereModelVariant
import com.cohere.transcribe.translator.model.ExecutionProviderMode
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.model.description
import com.cohere.transcribe.translator.model.displayName
import com.cohere.transcribe.translator.model.shortBadge
import com.cohere.transcribe.translator.model.subtitle
import com.cohere.transcribe.translator.service.AndroidBenchmarkStatus
import com.cohere.transcribe.translator.translate.BergamotLanguageRouter
import com.cohere.transcribe.translator.translate.TranslatorBackend
import com.cohere.transcribe.translator.translate.displayName
import kotlin.math.roundToInt

private enum class AndroidSettingsStep {
    STEP1_COHERE_ASR,
    STEP2_TRANSLATION,
    STEP3_SUBTITLE_VAD,
    STEP4_ADVANCED
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsSettingsTab(
    state: MainUiState,
    onUiLanguageSelected: (AppUiLanguage) -> Unit,
    onThemeModeSelected: (AppThemeMode) -> Unit = {},
    onDownloadModel: (CohereModelVariant) -> Unit,
    onCancelDownload: (CohereModelVariant) -> Unit,
    onLoadModel: (CohereModelVariant) -> Unit,
    onDeleteModel: (CohereModelVariant) -> Unit,
    onImportLocalFolder: () -> Unit,
    onDownloadQwenModel: (QwenLlmModelVariant) -> Unit,
    onCancelQwenDownload: (QwenLlmModelVariant) -> Unit,
    onLoadQwenModel: (QwenLlmModelVariant) -> Unit,
    onUnloadQwenModel: () -> Unit,
    onDeleteQwenModel: (QwenLlmModelVariant) -> Unit,
    onImportLocalQwenGguf: () -> Unit,
    onTestQwenTranslation: () -> Unit,
    onDownloadBergamotPair: (String, String) -> Unit,
    onDeleteBergamotPair: (String, String) -> Unit,
    onDownloadAllBergamotPairs: () -> Unit,
    onCancelAllBergamotDownloads: () -> Unit,
    onDeleteAllBergamotPairs: () -> Unit,
    onRunBenchmark: () -> Unit,
    onApplyBenchmarkRecommendation: () -> Unit,
    onBenchAudioPresetSelected: (String) -> Unit = {},
    onAsrBenchAudioPresetSelected: (String) -> Unit = {},
    onRunAsrBenchmark: () -> Unit = {},
    onApplyAsrBenchmarkRecommendation: () -> Unit = {},
    onAsrExecutionModeSelected: (com.cohere.transcribe.core.AsrExecutionMode) -> Unit = {},
    onUserGlossaryTextChanged: (String) -> Unit = {},
    onDownloadSenseVoice: () -> Unit = {},
    onCancelSenseVoiceDownload: () -> Unit = {},
    onLoadSenseVoice: () -> Unit = {},
    onUnloadSenseVoice: () -> Unit = {},
    onDeleteSenseVoice: () -> Unit = {},
    onTestBergamotTranslation: () -> Unit,
    onTranscriptModeSelected: (TranscriptMode) -> Unit,
    onExecutionProviderSelected: (ExecutionProviderMode) -> Unit,
    onNumThreadsChanged: (Int) -> Unit,
    onCpuAllowSpinningToggled: (Boolean) -> Unit,
    onApplyThreads: () -> Unit,
    onAutoVadEnabledToggled: (Boolean) -> Unit,
    onAutoVadProfileSelected: (com.cohere.transcribe.core.AutoVadProfile) -> Unit = {},
    onOverlayHistoryLinesChanged: (Int) -> Unit,
    onApplySmartAutoConfig: () -> Unit,
    onVadThresholdChanged: (Float) -> Unit,
    onVadHangoverChanged: (Int) -> Unit,
    onVadHardSplitChanged: (Int) -> Unit,
    onLiveInterimToggled: (Boolean) -> Unit,
    onStickyAutoLangToggled: (Boolean) -> Unit,
    onRepetitionGuardToggled: (Boolean) -> Unit,
    onTranscriptSanitizerToggled: (Boolean) -> Unit,
    onStrictVadFilterToggled: (Boolean) -> Unit,
    onApplyLatencyPreset: (LatencyPreset) -> Unit,
    onDisableAllAntiRewriteFilters: () -> Unit,
    onAutoTranslateToggled: (Boolean) -> Unit,
    onConvertTraditionalToggled: (Boolean) -> Unit,
    onTranslatorBackendSelected: (TranslatorBackend) -> Unit,
    onSaveApiConfig: (String, String, String) -> Unit,
    onRefreshModels: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val sem = LocalAndroidSemanticColors.current
    val scrollState = rememberScrollState()
    val hw = state.hardwareProfile

    var activeStep by remember { mutableStateOf(AndroidSettingsStep.STEP1_COHERE_ASR) }
    var inspectedAsr by remember(state.activeLoadedVariant, state.selectedVariant) {
        mutableStateOf(state.activeLoadedVariant ?: state.selectedVariant)
    }
    var inspectedQwen by remember(state.activeLoadedQwenVariant, state.selectedQwenVariant) {
        mutableStateOf(state.activeLoadedQwenVariant ?: state.selectedQwenVariant)
    }
    var showAsrGuide by remember { mutableStateOf(false) }
    var showTxGuide by remember { mutableStateOf(false) }
    var showBergamotDetails by remember { mutableStateOf(false) }
    var showAsrBenchmark by remember(state.asrBenchmarkReport) { mutableStateOf(state.asrBenchmarkReport != null) }
    var showBenchmark by remember(state.benchmarkReport) { mutableStateOf(state.benchmarkReport != null) }
    var showManualVad by remember { mutableStateOf(false) }
    var showAntiRewrite by remember { mutableStateOf(false) }

    var apiEndpointDraft by remember(state.apiEndpoint) { mutableStateOf(state.apiEndpoint) }
    var apiKeyDraft by remember(state.apiKey) { mutableStateOf(state.apiKey) }
    var apiModelDraft by remember(state.apiModel) { mutableStateOf(state.apiModel) }

    val step1Done = state.activeLoadedVariant != null || state.downloadedVariants.isNotEmpty()
    val step2Done = !state.autoTranslate || when (state.translatorBackend) {
        TranslatorBackend.BERGAMOT_MARIAN -> state.installedBergamotPairs.isNotEmpty()
        TranslatorBackend.LOCAL_QWEN -> state.downloadedQwenVariants.isNotEmpty()
        else -> true
    }

    val liveAutoVadStatus = state.liveOverlayState.autoVadStatus.ifBlank { state.autoVadStatus }

    val anyAntiRewriteEnabled = state.enableStickyAutoLanguage ||
        state.enableRepetitionGuard ||
        state.enableTranscriptSanitizer ||
        state.enableStrictVadFilter ||
        !state.liveInterimEnabled

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        // 1-Click Smart Auto-Configure bar
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pickText(lang, "一鍵智慧最佳配置", "Smart Auto-Configure", "ワンクリック最適設定", "원클릭 자동 최적화", "一键智能最佳配置"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = pickText(
                            lang,
                            "Nano INT8 • MarianMT • 自動 VAD • 雙行換句動畫",
                            "Nano INT8 • MarianMT • Auto-VAD • 2-line animated overlay",
                            "Nano INT8 • MarianMT • 自動 VAD • 2行アニメ字幕",
                            "Nano INT8 • MarianMT • 자동 VAD • 2줄 애니메이션 자막",
                            "Nano INT8 • MarianMT • 自动 VAD • 双行换句动画"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }
                Button(onClick = onApplySmartAutoConfig) {
                    Text(pickText(lang, "套用", "Apply", "適用", "적용", "应用"), fontSize = 12.sp)
                }
            }
        }

        // Guided 1-2-3-4 Step Selector
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AndroidStepPill(
                stepNumber = "1",
                label = pickText(lang, "語音 (Cohere)", "Speech (Cohere)", "音声 (Cohere)", "음성 (Cohere)", "语音 (Cohere)"),
                selected = activeStep == AndroidSettingsStep.STEP1_COHERE_ASR,
                completed = step1Done,
                onClick = { activeStep = AndroidSettingsStep.STEP1_COHERE_ASR }
            )
            AndroidStepPill(
                stepNumber = "2",
                label = pickText(lang, "翻譯引擎", "Translation", "翻訳エンジン", "번역 엔진", "翻译引擎"),
                selected = activeStep == AndroidSettingsStep.STEP2_TRANSLATION,
                completed = step2Done,
                onClick = { activeStep = AndroidSettingsStep.STEP2_TRANSLATION }
            )
            AndroidStepPill(
                stepNumber = "3",
                label = pickText(lang, "字幕與自動 VAD", "Subtitles & VAD", "字幕と自動 VAD", "자막 및 자동 VAD", "字幕与自动 VAD"),
                selected = activeStep == AndroidSettingsStep.STEP3_SUBTITLE_VAD,
                completed = state.autoVadEnabled,
                onClick = { activeStep = AndroidSettingsStep.STEP3_SUBTITLE_VAD }
            )
            AndroidStepPill(
                stepNumber = "4",
                label = pickText(lang, "進階", "Advanced", "詳細", "고급", "进阶"),
                selected = activeStep == AndroidSettingsStep.STEP4_ADVANCED,
                completed = false,
                onClick = { activeStep = AndroidSettingsStep.STEP4_ADVANCED }
            )
        }

        when (activeStep) {
            AndroidSettingsStep.STEP1_COHERE_ASR -> {
                AndroidSectionCard(
                    title = pickText(lang, "辨識架構模式（v3.4 雙模型）", "ASR Execution Mode (v3.4 Dual-Model)", "認識アーキテクチャ（v3.4 デュアル）", "인식 모드 (v3.4 듀얼 모델)", "识别架构模式（v3.4 双模型）")
                ) {
                    val sv = state.senseVoiceState
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val modes = listOf(
                            com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL to pickText(lang, "極速雙模型（推薦預設）", "Turbo Dual (Rec)", "高速デュアル（推奨）", "고속 듀얼 (권장)", "极速双模型（推荐）"),
                            com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL to pickText(lang, "穩準雙模型（零改字）", "Stable Dual", "安定デュアル", "안정 듀얼", "稳准双模型（零改字）"),
                            com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING to pickText(lang, "極速 SenseVoice", "Fast SenseVoice", "高速 SenseVoice", "고속 SenseVoice", "极速 SenseVoice"),
                            com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY to pickText(lang, "僅 Cohere 精準", "Cohere Precision", "Cohere 精度優先", "Cohere 정밀", "仅 Cohere 精准")
                        )
                        modes.forEach { (mode, label) ->
                            FilterChip(
                                selected = state.asrExecutionMode == mode,
                                onClick = { onAsrExecutionModeSelected(mode) },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }
                    Text(
                        text = when (state.asrExecutionMode) {
                            com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL -> pickText(
                                lang,
                                "推薦預設：SenseVoice-Small (~228 MB) 秒出首句，背景再由 Cohere 2.0 原地低干擾精修（內建中文抗 BGM 保護）。",
                                "Recommended: SenseVoice-Small (~228 MB) emits instant drafts, then Cohere 2.0 refines asynchronously with low-churn gating & ZH BGM guard.",
                                "推奨既定：SenseVoice-Small が即時出力し、Cohere 2.0 が裏で低干渉修正します。",
                                "권장 기본: SenseVoice-Small로 즉시 출력하고 Cohere 2.0이 백그라운드에서 저간섭 보정합니다.",
                                "推荐默认：SenseVoice-Small (~228 MB) 秒出首句，Cohere 2.0 后台低干扰精修（内置中文抗 BGM 保护）。"
                            )
                            com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL -> pickText(
                                lang,
                                "SenseVoice 負責即時預覽；終稿依語言自動路由一次出句（中/粵用 SenseVoice、日/英用 Cohere），零閃爍改字。",
                                "SenseVoice drives live previews; final utterances commit once per language with zero rewrite flash.",
                                "SenseVoice がリアルタイム下書きを担当し、確定文は言語別に1回のみ出力します。",
                                "SenseVoice가 실시간 초안을 담당하고 확정 문장은 언어별 최적 엔진으로 1회 출력합니다.",
                                "SenseVoice 负责实时预览；终稿按语言自动路由一次出句，零闪烁改字。"
                            )
                            com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING -> pickText(
                                lang,
                                "僅用 SenseVoice-Small INT8（最低耗電），適合中／英／日／韓／粵即時串流。",
                                "SenseVoice-Small INT8 only (lowest CPU/battery) for ZH/EN/JA/KO/YUE.",
                                "SenseVoice-Small 単体（最軽量）日中英韓広東語向け。",
                                "SenseVoice-Small 단독 (최저 부하) 중/영/일/한/광둥어.",
                                "仅用 SenseVoice-Small INT8（最低负载），支持中/英/日/韩/粤。"
                            )
                            com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY -> pickText(
                                lang,
                                "單模 Cohere Transcribe 2.0：完整 14 語自動偵測與最高日／歐語標點精準度。",
                                "Single-model Cohere 2.0: full 14-language support with best JA/EN/EU punctuation accuracy.",
                                "Cohere 2.0 単体：14 言語完全対応・日英欧最高精度。",
                                "Cohere 2.0 단독: 14개 언어 전체 지원 · 일/영/유럽어 최고 정확도.",
                                "单模 Cohere Transcribe 2.0：完整 14 语自动检测与最高日/欧语标点精度。"
                            )
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SenseVoice-Small INT8 (~228 MB)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = pickText(
                                    lang,
                                    "中 / 英 / 日 / 韓 / 粵 • CPU 極速草稿",
                                    "zh / en / ja / ko / yue • Fast CPU draft",
                                    "中 / 英 / 日 / 韓 / 広東 • 高速 CPU",
                                    "중 / 영 / 일 / 한 / 광둥 • 고속 CPU",
                                    "中 / 英 / 日 / 韩 / 粤 • CPU 极速草稿"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val svBadge = when {
                            sv.isLoaded -> pickText(lang, "已載入", "Loaded", "読込済", "로드됨", "已加载")
                            sv.isDownloaded -> pickText(lang, "已下載", "Installed", "導入済", "설치됨", "已下载")
                            else -> pickText(lang, "未下載", "Not Installed", "未導入", "미설치", "未下载")
                        }
                        val svColor = when {
                            sv.isLoaded -> sem.successFg
                            sv.isDownloaded -> sem.infoFg
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = svColor.copy(alpha = 0.16f),
                            contentColor = svColor
                        ) {
                            Text(
                                svBadge,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = svColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (sv.isDownloading) {
                        LinearProgressIndicator(progress = { sv.downloadProgress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "${(sv.downloadProgress * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (!sv.error.isNullOrBlank()) {
                        Text(
                            text = sv.error,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        when {
                            sv.isDownloading -> OutlinedButton(onClick = onCancelSenseVoiceDownload) { Text(strings.pauseDownload) }
                            !sv.isDownloaded -> Button(onClick = onDownloadSenseVoice) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(pickText(lang, "下載 SenseVoice (228 MB)", "Download (228 MB)", "ダウンロード (228 MB)", "다운로드 (228 MB)", "下载 SenseVoice (228 MB)"))
                            }
                            sv.isLoaded -> {
                                OutlinedButton(onClick = onUnloadSenseVoice) {
                                    Text(pickText(lang, "卸載釋放 RAM", "Unload", "解放", "언로드", "卸载释放 RAM"))
                                }
                                OutlinedButton(onClick = onDeleteSenseVoice) { Text(strings.delete) }
                            }
                            else -> {
                                Button(onClick = onLoadSenseVoice, enabled = !sv.isLoading) {
                                    Text(if (sv.isLoading) strings.loadingShort else strings.load)
                                }
                                OutlinedButton(onClick = onDeleteSenseVoice) { Text(strings.delete) }
                            }
                        }
                    }
                }

                AndroidSectionCard(
                    title = pickText(lang, "步驟 1：Cohere Transcribe 2.0 語音辨識模型", "Step 1: Cohere Transcribe 2.0 Speech Model", "ステップ 1：Cohere Transcribe 2.0 音声モデル", "단계 1: Cohere Transcribe 2.0 음성 모델", "步骤 1：Cohere Transcribe 2.0 语音识别模型"),
                    trailing = {
                        IconButton(onClick = onRefreshModels, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = strings.refresh, modifier = Modifier.size(18.dp))
                        }
                    }
                ) {
                    val asrOptions = CohereModelVariant.entries.map { variant ->
                        val isDl = variant in state.downloadedVariants
                        val isAct = state.activeLoadedVariant == variant
                        AndroidDropdownOption(
                            value = variant,
                            title = variant.displayName(lang),
                            subtitle = if (variant.totalApproxBytes > 0L) {
                                "~%.2f GB • RAM ≥ %.0f GB".format(
                                    variant.totalApproxBytes / (1024.0 * 1024.0 * 1024.0),
                                    variant.recommendedMinRamGb
                                )
                            } else {
                                variant.subtitle(lang)
                            },
                            badge = when {
                                isAct -> pickText(lang, "使用中", "Active", "使用中", "사용 중", "使用中")
                                isDl -> pickText(lang, "已下載", "Installed", "導入済", "설치됨", "已下载")
                                variant == CohereModelVariant.COHERE_2_NANO_INT8 -> pickText(lang, "推薦", "Best", "推奨", "추천", "推荐")
                                else -> null
                            },
                            highlight = isAct || isDl
                        )
                    }
                    AndroidDropdownPicker(
                        label = pickText(lang, "選擇語音辨識模型（點擊下拉切換）", "Select ASR Model", "音声認識モデルを選択", "음성 모델 선택", "选择语音识别模型"),
                        options = asrOptions,
                        selectedValue = inspectedAsr,
                        onSelected = { inspectedAsr = it }
                    )

                    val isDownloaded = inspectedAsr in state.downloadedVariants
                    val isActive = state.activeLoadedVariant == inspectedAsr
                    val dl = state.downloadProgressMap[inspectedAsr]

                    if (dl != null && dl.isDownloading) {
                        LinearProgressIndicator(
                            progress = { dl.progressFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "${dl.currentFileName} • %.1f / %.1f MB (%.1f MB/s)".format(
                                dl.downloadedBytes / (1024.0 * 1024.0),
                                dl.totalBytes / (1024.0 * 1024.0),
                                dl.speedBytesPerSec / (1024.0 * 1024.0)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (dl?.error != null && !isDownloaded) {
                        Text(
                            text = dl.error,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!inspectedAsr.isBuiltInDownload) {
                            OutlinedButton(onClick = onImportLocalFolder) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.importFolder)
                            }
                            if (isDownloaded && !isActive) {
                                Button(onClick = { onLoadModel(inspectedAsr) }, enabled = !state.isLoadingModel) {
                                    Text(strings.load)
                                }
                            }
                            if (isDownloaded) {
                                OutlinedButton(onClick = { onDeleteModel(inspectedAsr) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.delete)
                                }
                            }
                        } else if (dl?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelDownload(inspectedAsr) }) {
                                Text(strings.pauseDownload)
                            }
                        } else if (isDownloaded) {
                            if (isActive) {
                                OutlinedButton(onClick = { onLoadModel(inspectedAsr) }, enabled = !state.isLoadingModel) {
                                    Text(strings.reload)
                                }
                            } else {
                                Button(onClick = { onLoadModel(inspectedAsr) }, enabled = !state.isLoadingModel) {
                                    Text(strings.load)
                                }
                            }
                            OutlinedButton(onClick = { onDeleteModel(inspectedAsr) }) {
                                Text(strings.delete)
                            }
                        } else {
                            Button(onClick = { onDownloadModel(inspectedAsr) }) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if ((dl?.downloadedBytes ?: 0L) > 0L) strings.resumeDownload else strings.download)
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.transcriptOutputMode, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = state.transcriptMode == TranscriptMode.CLEAN,
                                onClick = { onTranscriptModeSelected(TranscriptMode.CLEAN) },
                                label = { Text(strings.modeCleanChip) }
                            )
                            FilterChip(
                                selected = state.transcriptMode == TranscriptMode.VERBATIM,
                                onClick = { onTranscriptModeSelected(TranscriptMode.VERBATIM) },
                                label = { Text(strings.modeVerbatimChip) }
                            )
                        }
                    }

                    // Collapsible guide card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAsrGuide = !showAsrGuide }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = pickText(lang, "模型說明與支援語言（14 語 + 自動偵測）", "Model Info & Supported Languages", "モデル説明と対応言語", "모델 설명 및 지원 언어", "模型说明与支持语言"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (showAsrGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    AnimatedVisibility(visible = showAsrGuide) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = pickText(
                                        lang,
                                        "主流支援語言：繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、荷蘭文、波蘭文、希臘文、越南文、阿拉伯文（共 14 語 + 自動偵測）",
                                        "Languages: ZH, EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR (14 langs + Auto-detect)",
                                        "対応言語：中・英・日・韓・仏・独・西・伊・葡・蘭・波・希・越・阿（14言語＋自動検出）",
                                        "지원 언어: 중·영·일·한·프·독·스·이·포·네·폴·그·베·아 (14개 + 자동 감지)",
                                        "主流支持语言：繁／简中文、英文、日文、韩文、法文、德文、西班牙文、意大利文、葡萄牙文、荷兰文、波兰文、希腊文、越南文、阿拉伯文"
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = pickText(
                                        lang,
                                        "Nano INT8：低延遲省記憶體（即時字幕首選） • Full INT8：高準確率但較吃記憶體（建議 ≥ 8 GB RAM）",
                                        "Nano INT8: Low-latency default • Full INT8: Higher accuracy, heavier RAM (≥ 8 GB recommended)",
                                        "Nano INT8：低遅延推奨・Full INT8：高精度（RAM 8GB 以上推奨）",
                                        "Nano INT8: 저지연 권장 • Full INT8: 고정밀(8GB RAM 이상 권장)",
                                        "Nano INT8：低延迟省内存 • Full INT8：高准确率（建议 ≥ 8 GB RAM）"
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                AndroidSectionCard(
                    title = pickText(
                        lang,
                        "語音辨識（ASR）獨立效能實測",
                        "Speech Model (ASR) Benchmark",
                        "音声認識（ASR）単体ベンチマーク",
                        "음성 모델 (ASR) 단독 벤치마크",
                        "语音识别（ASR）独立效能实测"
                    ),
                    trailing = {
                        IconButton(onClick = { showAsrBenchmark = !showAsrBenchmark }, modifier = Modifier.size(30.dp)) {
                            Icon(if (showAsrBenchmark) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                        }
                    }
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "auto" to pickText(lang, "自動", "Auto", "自動", "자동", "自动"),
                            "en" to pickText(lang, "英文 WAV (7.2s)", "EN WAV (7.2s)", "英語 WAV", "영어 WAV", "英文 WAV"),
                            "ja" to pickText(lang, "日文 WAV (7.2s)", "JA WAV (7.2s)", "日本語 WAV", "일본어 WAV", "日文 WAV"),
                            "zh" to pickText(lang, "中文 WAV (5.6s)", "ZH WAV (5.6s)", "中国語 WAV", "중국어 WAV", "中文 WAV")
                        ).forEach { (preset, label) ->
                            FilterChip(
                                selected = state.asrBenchAudioPreset == preset,
                                onClick = { onAsrBenchAudioPresetSelected(preset) },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            pickText(
                                lang,
                                "單獨實測 SenseVoice / Cohere 2.0 / 雙模型首句與精修 RTF。",
                                "Compare SenseVoice, Cohere 2.0, and Dual-Model latency & RTF.",
                                "SenseVoice・Cohere・デュアルの速度と RTF を比較。",
                                "SenseVoice·Cohere·듀얼 속도 및 RTF 비교.",
                                "单独实测 SenseVoice / Cohere 2.0 / 双模型速度与 RTF。"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = !state.isAsrBenchmarkRunning,
                            onClick = { showAsrBenchmark = true; onRunAsrBenchmark() }
                        ) {
                            if (state.isAsrBenchmarkRunning) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(6.dp))
                                Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"))
                            } else {
                                Text(pickText(lang, "執行 ASR 實測", "Run ASR Bench", "ASR 実測", "ASR 실측", "执行 ASR 实测"))
                            }
                        }
                    }
                    AnimatedVisibility(visible = showAsrBenchmark && state.asrBenchmarkReport != null) {
                        val rep = state.asrBenchmarkReport
                        if (rep != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = sem.successBg,
                                    contentColor = sem.successFg,
                                    border = BorderStroke(1.dp, sem.successBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = rep.recommendationReason,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = sem.successFg,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedButton(onClick = onApplyAsrBenchmarkRecommendation) {
                                            Text(pickText(lang, "套用推薦模式", "Apply Mode", "モード適用", "모드 적용", "应用推荐模式"), fontSize = 11.sp)
                                        }
                                    }
                                }
                                rep.entries.forEach { asr ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(asr.engineName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                            if (asr.status == AndroidBenchmarkStatus.MEASURED) {
                                                Text(
                                                    "ASR ${asr.asrMs} ms • TTFT ${asr.ttftMs} ms • RTF ${"%.3f".format(asr.rtf)}${if (asr.note.isNotBlank()) " • ${asr.note}" else ""}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            } else if (asr.note.isNotBlank()) {
                                                Text(asr.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (asr.transcript.isNotBlank()) {
                                                Text("↳ ${asr.transcript}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AndroidSettingsStep.STEP2_TRANSLATION -> {
                var glossaryExpanded by remember { mutableStateOf(state.userGlossaryText.isNotBlank()) }
                val glossaryCount = remember(state.userGlossaryText) {
                    com.cohere.transcribe.core.GlossaryBiasing.parse(state.userGlossaryText).size
                }
                AndroidSectionCard(
                    title = pickText(
                        lang,
                        "熱詞／專名詞表（Glossary • $glossaryCount 條）",
                        "Glossary / Hotwords ($glossaryCount entries)",
                        "用語集・ホットワード（$glossaryCount 件）",
                        "용어집 / 핫워드 (${glossaryCount}개)",
                        "热词/专名词表（Glossary • $glossaryCount 条）"
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            pickText(
                                lang,
                                "ASR 詞彙對齊 + 翻譯術語干預（Qwen / API / MarianMT / Google）",
                                "ASR alignment + translation terminology biasing (Qwen / API / MarianMT / Google)",
                                "ASR 補正＋翻訳用語介入",
                                "ASR 정렬 + 번역 용어 개입",
                                "ASR 词汇对齐 + 翻译术语干预"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { glossaryExpanded = !glossaryExpanded }) {
                            Text(
                                if (glossaryExpanded) pickText(lang, "收合 ▲", "Collapse ▲", "閉じる ▲", "접기 ▲", "收起 ▲")
                                else pickText(lang, "展開編輯 ▼", "Edit ▼", "編集 ▼", "편집 ▼", "展开编辑 ▼"),
                                fontSize = 11.sp
                            )
                        }
                    }
                    if (glossaryExpanded) {
                        Text(
                            pickText(
                                lang,
                                "每行一條：誤聽 => 正確詞、原文 -> 譯文、誤聽 => 原文 -> 譯文，或專有名詞。",
                                "One per line: alias => canonical, src -> tgt, alias => src -> tgt, or hotword.",
                                "1行1件：誤認識 => 正解、原文 -> 訳語、または固有名詞。",
                                "줄당 1개: 오인식 => 정답, 원문 -> 번역, 또는 고유명사.",
                                "每行一条：误听 => 正确词、原文 -> 译文、误听 => 原文 -> 译文，或专有名词。"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = state.userGlossaryText,
                            onValueChange = onUserGlossaryTextChanged,
                            modifier = Modifier.fillMaxWidth().height(112.dp),
                            placeholder = {
                                Text("クライエント => クライアント -> 客戶端\n三菱酸线肝 => 三磷酸腺苷 -> ATP\nWi-Fi", fontSize = 11.sp)
                            }
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(onClick = {
                                val next = listOf(state.userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_VTUBER_ANIME)
                                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                                onUserGlossaryTextChanged(next)
                            }) { Text("+ VTuber/動畫", fontSize = 11.sp) }
                            OutlinedButton(onClick = {
                                val next = listOf(state.userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_GAMING)
                                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                                onUserGlossaryTextChanged(next)
                            }) { Text("+ 遊戲術語", fontSize = 11.sp) }
                            OutlinedButton(onClick = {
                                val next = listOf(state.userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_TECH_TERMS)
                                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                                onUserGlossaryTextChanged(next)
                            }) { Text("+ 技術詞彙", fontSize = 11.sp) }
                            OutlinedButton(onClick = {
                                val next = listOf(state.userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_LITURGICAL_CHANT)
                                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                                onUserGlossaryTextChanged(next)
                            }) { Text(pickText(lang, "+ 天主教聖歌禮儀", "+ Sacred Chant", "+ 聖歌・典礼", "+ 성가/전례", "+ 天主教圣歌礼仪"), fontSize = 11.sp) }
                            if (state.userGlossaryText.isNotBlank()) {
                                TextButton(onClick = { onUserGlossaryTextChanged("") }) {
                                    Text(pickText(lang, "清空", "Clear", "消去", "비우기", "清空"), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }

                AndroidSectionCard(
                    title = pickText(lang, "步驟 2：即時翻譯引擎（獨立設定）", "Step 2: Live Translation Engine", "ステップ 2：リアルタイム翻訳エンジン", "단계 2: 실시간 번역 엔진", "步骤 2：实时翻译引擎")
                ) {
                    ToggleSettingRow(
                        title = strings.autoTranslateLabel,
                        subtitle = pickText(lang, "辨識完成後自動翻譯成目標語言", "Automatically translate recognized speech", "認識後に自動で目標言語へ翻訳", "인식 후 자동으로 대상 언어로 번역", "识别完成后自动翻译"),
                        checked = state.autoTranslate,
                        onCheckedChange = onAutoTranslateToggled
                    )
                    ToggleSettingRow(
                        title = strings.convertTraditionalShort,
                        subtitle = pickText(lang, "輸出中文時自動轉為台灣繁體", "Convert Chinese output to Traditional (TW)", "中国語出力を繁体字に変換", "중국어 출력을 번체로 변환", "输出中文时自动转为繁体"),
                        checked = state.convertChineseToTraditional,
                        onCheckedChange = onConvertTraditionalToggled
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    val txOptions = TranslatorBackend.entries.map { backend ->
                        AndroidDropdownOption(
                            value = backend,
                            title = backend.displayName(lang),
                            subtitle = when (backend) {
                                TranslatorBackend.BERGAMOT_MARIAN -> pickText(lang, "極速離線 • 推薦預設 • 0 MB LLM RAM", "Fast offline default • 0 MB LLM RAM", "超高速オフライン推奨", "초고속 오프라인 권장", "极速离线 • 推荐默认")
                                TranslatorBackend.LOCAL_QWEN -> pickText(lang, "離線高精度 • 較吃記憶體與算力", "High accuracy offline • heavier compute", "高精度オフライン • 高負荷", "고정밀 오프라인 • 고부하", "离线高精度 • 较吃算力")
                                TranslatorBackend.HYBRID_DIRECT -> pickText(lang, "Google 線上直譯 + MarianMT 備援", "Google online + MarianMT fallback", "Google オンライン + 予備", "Google 온라인 + 백업", "Google 在线 + 备用")
                                TranslatorBackend.CUSTOM_API -> pickText(lang, "OpenAI 相容 / 自建 Ollama API", "OpenAI-compatible / Ollama API", "OpenAI 互換 / Ollama API", "OpenAI 호환 / Ollama API", "OpenAI 兼容 / Ollama API")
                            },
                            badge = when (backend) {
                                TranslatorBackend.BERGAMOT_MARIAN -> pickText(lang, "預設推薦", "Recommended", "推奨", "추천", "默认推荐")
                                else -> null
                            },
                            highlight = backend == TranslatorBackend.BERGAMOT_MARIAN
                        )
                    }
                    AndroidDropdownPicker(
                        label = pickText(lang, "選擇翻譯引擎（點擊下拉切換）", "Select Translation Engine", "翻訳エンジンを選択", "번역 엔진 선택", "选择翻译引擎"),
                        options = txOptions,
                        selectedValue = state.translatorBackend,
                        onSelected = onTranslatorBackendSelected
                    )

                    // Collapsible guide
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showTxGuide = !showTxGuide }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = pickText(lang, "引擎差異說明與支援語言", "Engine Guide & Supported Languages", "エンジン比較と対応言語", "엔진 설명 및 지원 언어", "引擎差异说明与支持语言"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (showTxGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    AnimatedVisibility(visible = showTxGuide) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    pickText(
                                        lang,
                                        "MarianMT：主流覆蓋中／英／日／韓／法／德／西／義／葡／荷／波／希／越／阿，極速省電免網路。",
                                        "MarianMT: Covers ZH, EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR — ultra-fast offline.",
                                        "MarianMT：主要 14 言語に対応し、超高速・省電力のオフライン動作。",
                                        "MarianMT: 주요 14개 언어 지원, 초고속·저전력 오프라인.",
                                        "MarianMT：主流覆盖中／英／日／韩／法／德／西／意／葡／荷／波／希／越／阿，极速省电。"
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    pickText(
                                        lang,
                                        "Qwen3.5 Local LLM：語意更自然但很吃 CPU/RAM；建議記憶體 ≥ 8 GB 再使用 2B。",
                                        "Qwen3.5 Local LLM: Higher accuracy but compute/RAM intensive; ≥ 8 GB RAM advised for 2B.",
                                        "Qwen3.5：高精度だが高負荷。2B は RAM 8GB 以上推奨。",
                                        "Qwen3.5: 자연스럽지만 고부하. 2B는 RAM 8GB 이상 권장.",
                                        "Qwen3.5 Local LLM：语义更自然但很吃 CPU/RAM。"
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    when (state.translatorBackend) {
                        TranslatorBackend.BERGAMOT_MARIAN, TranslatorBackend.HYBRID_DIRECT -> {
                            val totalPairs = BergamotLanguageRouter.CURATED_PAIRS.size
                            val installedCount = BergamotLanguageRouter.CURATED_PAIRS.count { it.key in state.installedBergamotPairs }
                            val allInstalled = installedCount == totalPairs
                            val batch = state.bergamotBatchDownload

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                pickText(
                                                    lang,
                                                    "MarianMT 語言包一鍵全裝（$installedCount / $totalPairs）",
                                                    "Install All $totalPairs MarianMT Packs ($installedCount / $totalPairs)",
                                                    "全 $totalPairs パック一括導入（$installedCount / $totalPairs）",
                                                    "전체 $totalPairs 개 팩 일괄 설치 ($installedCount / $totalPairs)",
                                                    "MarianMT 语言包一键全装（$installedCount / $totalPairs）"
                                                ),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Text(
                                                pickText(lang, "一次涵蓋全部主流語系，免逐一挑選", "Full offline coverage without manual picking", "主要言語を漏れなく一括導入", "모든 주요 언어 자동 설치", "一次覆盖全部主流语系"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        when {
                                            batch.isRunning -> OutlinedButton(onClick = onCancelAllBergamotDownloads) {
                                                Text(strings.cancel)
                                            }
                                            !allInstalled -> Button(onClick = onDownloadAllBergamotPairs) {
                                                Text(pickText(lang, "一鍵全裝", "Install All", "一括導入", "일괄 설치", "一键全装"))
                                            }
                                            else -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = sem.successFg)
                                        }
                                    }
                                    if (batch.isRunning) {
                                        val prog = if (batch.totalPacks > 0) (batch.completedPacks.toFloat() / batch.totalPacks).coerceIn(0f, 1f) else 0f
                                        LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth())
                                        Text("${batch.completedPacks}/${batch.totalPacks} • ${batch.currentPackLabel}", style = MaterialTheme.typography.labelSmall)
                                    } else if (batch.error != null) {
                                        Text(batch.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        OutlinedButton(
                                            onClick = onTestBergamotTranslation,
                                            enabled = !state.isTestingBergamot
                                        ) {
                                            Text(if (state.isTestingBergamot) strings.testingOrDownloading else strings.testMarianBtn)
                                        }
                                        if (installedCount > 0 && !batch.isRunning) {
                                            TextButton(onClick = onDeleteAllBergamotPairs) {
                                                Text(pickText(lang, "移除全部", "Delete All", "全削除", "모두 삭제", "移除全部"), color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                            if (state.bergamotTestResult != null) {
                                Text(
                                    text = state.bergamotTestResult,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.bergamotTestResult.startsWith("✗")) MaterialTheme.colorScheme.error else sem.successFg
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showBergamotDetails = !showBergamotDetails }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    pickText(lang, "檢視 $totalPairs 組語言包明細", "Inspect $totalPairs Packs", "$totalPairs パック詳細", "$totalPairs 개 팩 상세", "查看 $totalPairs 组语言包明细"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    if (showBergamotDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            AnimatedVisibility(visible = showBergamotDetails) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    BergamotLanguageRouter.CURATED_PAIRS.forEach { spec ->
                                        val isInstalled = spec.key in state.installedBergamotPairs
                                        val dlStatus = state.downloadingBergamotPairs[spec.key]
                                        FilterChip(
                                            selected = isInstalled,
                                            enabled = dlStatus == null,
                                            onClick = {
                                                if (isInstalled) onDeleteBergamotPair(spec.source, spec.target)
                                                else onDownloadBergamotPair(spec.source, spec.target)
                                            },
                                            label = {
                                                Text(
                                                    when {
                                                        dlStatus != null -> dlStatus
                                                        isInstalled -> "✓ ${spec.displayLabel(lang)} ×"
                                                        else -> "↓ ${spec.displayLabel(lang)} (${spec.approxSizeMb}MB)"
                                                    }
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        TranslatorBackend.LOCAL_QWEN -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = strings.qwenWarningAndroid,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                            val qwenOptions = QwenLlmModelVariant.entries.map { variant ->
                                val isDl = variant in state.downloadedQwenVariants
                                val isAct = state.activeLoadedQwenVariant == variant
                                AndroidDropdownOption(
                                    value = variant,
                                    title = variant.displayName(lang),
                                    subtitle = if (variant.expectedSizeBytes > 0L) {
                                        "~%.2f GB • RAM ≥ %.0f GB".format(
                                            variant.expectedSizeBytes / (1024.0 * 1024.0 * 1024.0),
                                            variant.recommendedMinRamGb
                                        )
                                    } else {
                                        variant.subtitle(lang)
                                    },
                                    badge = when {
                                        isAct -> pickText(lang, "使用中", "Active", "使用中", "사용 중", "使用中")
                                        isDl -> pickText(lang, "已下載", "Installed", "導入済", "설치됨", "已下载")
                                        else -> null
                                    },
                                    highlight = isAct || isDl
                                )
                            }
                            AndroidDropdownPicker(
                                label = pickText(lang, "選擇本機 Qwen3.5 GGUF 模型", "Select Local Qwen3.5 Model", "ローカル Qwen3.5 モデル選択", "로컬 Qwen3.5 모델 선택", "选择本机 Qwen3.5 模型"),
                                options = qwenOptions,
                                selectedValue = inspectedQwen,
                                onSelected = { inspectedQwen = it }
                            )
                            val isDownloaded = inspectedQwen in state.downloadedQwenVariants
                            val isActive = state.activeLoadedQwenVariant == inspectedQwen
                            val dl = state.qwenDownloadProgressMap[inspectedQwen]
                            if (inspectedQwen == QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M && hw.totalRamGb < 7.5) {
                                Text(
                                    text = pickText(lang, "提醒：本機記憶體僅 %.1f GB，建議改用 MarianMT 或 0.8B", "Notice: %.1f GB RAM. MarianMT or 0.8B advised.", "注意: RAM %.1f GB", "알림: RAM %.1f GB", "提醒：内存仅 %.1f GB").format(hw.totalRamGb),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (dl != null && dl.isDownloading) {
                                if (dl.totalBytes > 0L && inspectedQwen.isBuiltInDownload) {
                                    LinearProgressIndicator(progress = { dl.progressFraction }, modifier = Modifier.fillMaxWidth())
                                    Text("%.1f / %.1f MB (%.1f MB/s)".format(dl.downloadedBytes / (1024.0 * 1024.0), dl.totalBytes / (1024.0 * 1024.0), dl.speedBytesPerSec / (1024.0 * 1024.0)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            } else if (dl?.error != null && !isDownloaded) {
                                Text(dl.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                            if (state.qwenLoadError != null) {
                                Text(state.qwenLoadError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!inspectedQwen.isBuiltInDownload) {
                                    OutlinedButton(onClick = onImportLocalQwenGguf, enabled = dl?.isDownloading != true) {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(pickText(lang, "匯入 .gguf", "Import .gguf", ".gguf 選択", ".gguf 가져오기", "导入 .gguf"))
                                    }
                                }
                                if (dl?.isDownloading == true) {
                                    OutlinedButton(onClick = { onCancelQwenDownload(inspectedQwen) }) { Text(strings.pauseDownload) }
                                } else if (isDownloaded) {
                                    if (isActive) {
                                        OutlinedButton(onClick = onUnloadQwenModel, enabled = !state.isLoadingQwenModel) { Text(strings.unload) }
                                        OutlinedButton(onClick = onTestQwenTranslation, enabled = !state.isTestingQwen) {
                                            Text(if (state.isTestingQwen) strings.testingTranslation else strings.testTranslation)
                                        }
                                    } else {
                                        Button(onClick = { onLoadQwenModel(inspectedQwen) }, enabled = !state.isLoadingQwenModel) {
                                            Text(if (state.isLoadingQwenModel) strings.loading else strings.load)
                                        }
                                    }
                                    OutlinedButton(onClick = { onDeleteQwenModel(inspectedQwen) }) { Text(strings.delete) }
                                } else if (inspectedQwen.isBuiltInDownload) {
                                    Button(onClick = { onDownloadQwenModel(inspectedQwen) }) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if ((dl?.downloadedBytes ?: 0L) > 0L) strings.resumeDownload else strings.download)
                                    }
                                }
                            }
                            if (state.qwenTestResult != null) {
                                Text(
                                    text = state.qwenTestResult,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.qwenTestResult.startsWith("✗")) MaterialTheme.colorScheme.error else sem.successFg
                                )
                            }
                        }

                        TranslatorBackend.CUSTOM_API -> {
                            OutlinedTextField(
                                value = apiEndpointDraft,
                                onValueChange = { apiEndpointDraft = it },
                                label = { Text(strings.apiEndpointLabel) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = apiModelDraft,
                                onValueChange = { apiModelDraft = it },
                                label = { Text(strings.apiModelLabel) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = apiKeyDraft,
                                onValueChange = { apiKeyDraft = it },
                                label = { Text(strings.apiKeyLabel) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = { onSaveApiConfig(apiEndpointDraft, apiKeyDraft, apiModelDraft) }) {
                                Text(strings.saveApiConfig)
                            }
                        }
                    }
                }

                // Collapsible Benchmark card with high-contrast non-clipping status pills
                AndroidSectionCard(
                    title = pickText(lang, "端到端效能實測（音檔 + VAD + ASR + 無快取翻譯）", "E2E Benchmark (Audio + VAD + ASR + Uncached MT)", "E2E ベンチマーク（音声+VAD+ASR+翻訳）", "E2E 벤치마크 (음성+VAD+ASR+번역)", "端到端效能实测（音档 + VAD + ASR + 无快取翻译）"),
                    trailing = {
                        IconButton(onClick = { showBenchmark = !showBenchmark }, modifier = Modifier.size(30.dp)) {
                            Icon(if (showBenchmark) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                        }
                    }
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val presets = listOf(
                            "auto" to pickText(lang, "自動", "Auto", "自動", "자동", "自动"),
                            "en" to pickText(lang, "英文 WAV (7.2s)", "EN WAV (7.2s)", "英語 WAV (7.2s)", "영어 WAV (7.2s)", "英文 WAV (7.2s)"),
                            "ja" to pickText(lang, "日文 WAV (7.2s)", "JA WAV (7.2s)", "日本語 WAV (7.2s)", "일본어 WAV (7.2s)", "日文 WAV (7.2s)"),
                            "zh" to pickText(lang, "中文 WAV (5.6s)", "ZH WAV (5.6s)", "中国語 WAV (5.6s)", "중국어 WAV (5.6s)", "中文 WAV (5.6s)")
                        )
                        presets.forEach { (preset, label) ->
                            FilterChip(
                                selected = state.benchAudioPreset == preset,
                                onClick = { onBenchAudioPresetSelected(preset) },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            pickText(lang, "強制繞過翻譯快取，實測音檔解碼、VAD、語音辨識與翻譯總延遲。", "Bypasses translation cache to measure real decode, VAD, ASR, and MT E2E latency.", "翻訳キャッシュを無効化し、実音声デコード・VAD・ASR・翻訳の総遅延を計測。", "번역 캐시를 우회해 실제 디코딩·VAD·ASR·번역 E2E 지연을 측정.", "强制绕过翻译快取，实测音档解码、VAD、语音识别与翻译总延迟。"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Button(enabled = !state.isBenchmarkRunning, onClick = { showBenchmark = true; onRunBenchmark() }) {
                            if (state.isBenchmarkRunning) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(6.dp))
                                Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"))
                            } else {
                                Text(pickText(lang, "執行實測", "Run E2E", "実測", "실행", "执行实测"))
                            }
                        }
                    }
                    AnimatedVisibility(visible = showBenchmark && state.benchmarkReport != null) {
                        val report = state.benchmarkReport
                        if (report != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = sem.successBg,
                                    contentColor = sem.successFg,
                                    border = BorderStroke(1.dp, sem.successBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                pickText(
                                                    lang,
                                                    "無快取實測 #${report.runNumber} • ${report.audioLabel} • 解碼+VAD ${report.decodeAndVadMs}ms",
                                                    "Uncached Run #${report.runNumber} • ${report.audioLabel} • Decode+VAD ${report.decodeAndVadMs}ms",
                                                    "非キャッシュ実測 #${report.runNumber} • ${report.audioLabel} • Decode+VAD ${report.decodeAndVadMs}ms",
                                                    "캐시 우회 #${report.runNumber} • ${report.audioLabel} • Decode+VAD ${report.decodeAndVadMs}ms",
                                                    "无快取实测 #${report.runNumber} • ${report.audioLabel} • 解码+VAD ${report.decodeAndVadMs}ms"
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = sem.successFg,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                report.recommendationReason,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (report.recommendedBackend != null) {
                                                OutlinedButton(onClick = onApplyBenchmarkRecommendation) {
                                                    Text(pickText(lang, "套用推薦", "Apply", "適用", "적용", "应用推荐"))
                                                }
                                            }
                                        }
                                    }
                                }
                                if (report.asrResults.isNotEmpty()) {
                                    val asrSummary = report.asrResults.joinToString(" • ") { asr ->
                                        if (asr.status == AndroidBenchmarkStatus.MEASURED) {
                                            "${asr.engineName}: ${asr.asrMs}ms (RTF ${"%.2f".format(asr.rtf)})"
                                        } else {
                                            "${asr.engineName}: ${asr.note}"
                                        }
                                    }
                                    Text(
                                        text = "ASR: $asrSummary",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                report.entries.forEach { entry ->
                                    val (statusBg, statusFg, statusLabel) = when (entry.status) {
                                        AndroidBenchmarkStatus.MEASURED -> when {
                                            entry.avgLatencyMs < 150L -> Triple(sem.successBg, sem.successFg, pickText(lang, "極速", "Ultra Fast", "超高速", "초고속", "极速"))
                                            entry.avgLatencyMs < 450L -> Triple(sem.infoBg, sem.infoFg, pickText(lang, "流暢", "Smooth", "快適", "쾌적", "流畅"))
                                            entry.avgLatencyMs < 900L -> Triple(sem.warningBg, sem.warningFg, pickText(lang, "中等", "Moderate", "普通", "보통", "中等"))
                                            else -> Triple(sem.dangerBg, sem.dangerFg, pickText(lang, "偏慢", "Heavy", "やや遅い", "느림", "偏慢"))
                                        }
                                        AndroidBenchmarkStatus.NOT_INSTALLED -> Triple(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant, pickText(lang, "未安裝", "Not Installed", "未導入", "미설치", "未安装"))
                                        AndroidBenchmarkStatus.FAILED -> Triple(sem.dangerBg, sem.dangerFg, pickText(lang, "失敗", "Failed", "失敗", "실패", "失败"))
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    entry.engineName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = statusBg,
                                                    contentColor = statusFg
                                                ) {
                                                    Text(
                                                        statusLabel,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = statusFg,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            if (entry.status == AndroidBenchmarkStatus.MEASURED) {
                                                val e2eSuffix = if (entry.e2eLatencyMs > 0L) " • E2E ${entry.e2eLatencyMs} ms" else ""
                                                Text(
                                                    "MT ${entry.avgLatencyMs} ms$e2eSuffix • ${"%.1f".format(entry.charsPerSec)} c/s • ${entry.note}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (entry.note.isNotBlank()) {
                                                Text(entry.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (entry.sampleTranslation.isNotBlank()) {
                                                Text(
                                                    "↳ ${entry.sampleTranslation}",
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
                }
            }

            AndroidSettingsStep.STEP3_SUBTITLE_VAD -> {
                AndroidSectionCard(
                    title = pickText(lang, "步驟 3：懸浮字幕行數與換句動畫", "Step 3: Floating Subtitles & History Lines", "ステップ 3：フローティング字幕行数", "단계 3: 플로팅 자막 줄 수", "步骤 3：悬浮字幕行数与换句动画")
                ) {
                    Text(
                        pickText(lang, "同時顯示歷史句數（新句進來時自動上滑淡入）", "Visible previous lines (with smooth slide-up animation)", "同時表示する履歴行数（上スライドアニメ）", "동시 표시할 이전 문장 수(슬라이드 애니메이션)", "同时显示历史句数（上滑淡入动画）"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            0 to pickText(lang, "1 句（僅當前）", "1 Line", "1行", "1줄", "1 句"),
                            1 to pickText(lang, "2 句（含上一句）", "2 Lines (+prev)", "2行 (+前句)", "2줄 (+이전)", "2 句 (+上一句)"),
                            2 to pickText(lang, "3 句（含上上句）", "3 Lines (+2 prev)", "3行 (+2前句)", "3줄 (+2이전)", "3 句 (+上上句)")
                        ).forEach { (lines, label) ->
                            FilterChip(
                                selected = state.overlayHistoryLines == lines,
                                onClick = { onOverlayHistoryLinesChanged(lines) },
                                label = { Text(label, fontSize = 11.5.sp) }
                            )
                        }
                    }
                    ToggleSettingRow(
                        title = strings.liveInterimTitle,
                        subtitle = strings.liveInterimDesc,
                        checked = state.liveInterimEnabled,
                        onCheckedChange = onLiveInterimToggled
                    )
                }

                AndroidSectionCard(
                    title = pickText(lang, "自適應自動 VAD v4.0（四子演算法）", "Adaptive Auto-VAD v4.0", "適応型自動 VAD v4.0", "적응형 자동 VAD v4.0", "自适应自动 VAD v4.0")
                ) {
                    ToggleSettingRow(
                        title = pickText(lang, "啟用自動 VAD（語速＋韻律＋語意守衛）", "Enable Auto-VAD (cadence + prosody + semantic guard)", "自動 VAD v4.0 を有効化", "자동 VAD v4.0 사용", "启用自动 VAD（语速+韵律+语义守卫）"),
                        subtitle = pickText(lang, "自動偵測長輩慢速／一般／快速語速，防子音誤切與懸空詞斷句。", "Adapts to elder/deliberate vs fast speech, rejects consonant dips, and guards dangling words.", "話速を自動判定し子音誤分割と途中切断を防ぎます。", "화속을 자동 감지하고 자음 오분할과 중간 절단을 방지합니다.", "自动检测慢速/一般/快速语速，防辅音误切与悬空词断句。"),
                        checked = state.autoVadEnabled,
                        onCheckedChange = onAutoVadEnabledToggled
                    )
                    if (state.autoVadEnabled) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            com.cohere.transcribe.core.AutoVadProfile.entries.forEach { profile ->
                                FilterChip(
                                    selected = state.autoVadProfile == profile,
                                    onClick = { onAutoVadProfileSelected(profile) },
                                    label = {
                                        Text(
                                            when (profile) {
                                                com.cohere.transcribe.core.AutoVadProfile.AUTO -> pickText(lang, "自動偵測（推薦）", "Auto (Rec)", "自動（推奨）", "자동 (권장)", "自动检测（推荐）")
                                                com.cohere.transcribe.core.AutoVadProfile.DELIBERATE -> pickText(lang, "長輩慢速", "Slow/Elder", "ゆっくり", "느린 말", "长辈慢速")
                                                com.cohere.transcribe.core.AutoVadProfile.NORMAL -> pickText(lang, "標準對話", "Normal", "標準会話", "표준 대화", "标准对话")
                                                com.cohere.transcribe.core.AutoVadProfile.FAST -> pickText(lang, "快速直播", "Fast", "早口・配信", "빠른 말", "快速直播")
                                                com.cohere.transcribe.core.AutoVadProfile.CHANT -> pickText(lang, "聖歌／合唱", "Chant/Choir", "聖歌・合唱", "성가/합창", "圣歌／合唱")
                                            },
                                            fontSize = 11.5.sp
                                        )
                                    }
                                )
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (state.autoVadEnabled) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (state.autoVadEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = when {
                                liveAutoVadStatus.isNotBlank() -> liveAutoVadStatus
                                state.autoVadEnabled -> pickText(lang, "Auto-VAD v4.0 待命中：開始即時辨識後將顯示音節率／底噪／語速狀態", "Auto-VAD v4.0 armed: live telemetry appears once capture starts", "Auto-VAD v4.0 待機中", "Auto-VAD v4.0 대기 중", "Auto-VAD v4.0 待命中：开始识别后显示实时状态")
                                else -> pickText(lang, "已切換為手動 VAD 模式", "Manual VAD mode active", "手動 VAD モード", "수동 VAD 모드", "已切换为手动 VAD 模式")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.autoVadEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showManualVad = !showManualVad }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            pickText(lang, "手動微調 VAD 參數與預設檔", "Manual VAD Sliders & Presets", "手動 VAD スライダー", "수동 VAD 설정", "手动微调 VAD 参数"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(if (showManualVad) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    AnimatedVisibility(visible = showManualVad) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LatencyPreset.entries.forEach { preset ->
                                    val selected = state.vadHangoverMs == preset.hangoverMs &&
                                        state.vadHardSplitMs == preset.hardSplitMs &&
                                        state.liveInterimEnabled == preset.enableInterim
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onApplyLatencyPreset(preset) },
                                        label = { Text(preset.label(lang)) }
                                    )
                                }
                            }
                            Text(
                                text = pickText(lang, "VAD 靈敏度門檻：${(state.vadThreshold * 100).roundToInt()}%", "VAD threshold: ${(state.vadThreshold * 100).roundToInt()}%", "VAD 感度: ${(state.vadThreshold * 100).roundToInt()}%", "VAD 임계값: ${(state.vadThreshold * 100).roundToInt()}%", "VAD 灵敏度：${(state.vadThreshold * 100).roundToInt()}%"),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(value = state.vadThreshold, onValueChange = onVadThresholdChanged, valueRange = 0.25f..0.75f)
                            Text(
                                text = pickText(lang, "句尾停頓斷句：${state.vadHangoverMs} ms", "Hangover split: ${state.vadHangoverMs} ms", "無音待ち: ${state.vadHangoverMs} ms", "정지 분할: ${state.vadHangoverMs} ms", "句尾停顿：${state.vadHangoverMs} ms"),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(value = state.vadHangoverMs.toFloat(), onValueChange = { onVadHangoverChanged(it.roundToInt()) }, valueRange = 180f..1_000f)
                            Text(
                                text = pickText(lang, "強制切句上限：%.1f 秒", "Hard split max: %.1f s", "強制区切り: %.1f 秒", "강제 분할: %.1f 초", "强制切句上限：%.1f 秒").format(state.vadHardSplitMs / 1000.0),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(value = state.vadHardSplitMs.toFloat(), onValueChange = { onVadHardSplitChanged(it.roundToInt()) }, valueRange = 2_500f..9_000f)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAntiRewrite = !showAntiRewrite }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            pickText(lang, "進階防誤寫／雜訊過濾（選用）", "Optional Anti-Rewrite & Noise Filters", "オプションの誤認識フィルタ", "선택형 필터", "进阶防误写／杂讯过滤"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(if (showAntiRewrite) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AnimatedVisibility(visible = showAntiRewrite) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ToggleSettingRow(strings.stickyAutoTitle, strings.stickyAutoDesc, state.enableStickyAutoLanguage, onStickyAutoLangToggled)
                            ToggleSettingRow(strings.repGuardTitle, strings.repGuardDesc, state.enableRepetitionGuard, onRepetitionGuardToggled)
                            ToggleSettingRow(strings.sanitizerTitle, strings.sanitizerDesc, state.enableTranscriptSanitizer, onTranscriptSanitizerToggled)
                            ToggleSettingRow(strings.strictVadTitle, strings.strictVadDesc, state.enableStrictVadFilter, onStrictVadFilterToggled)
                            if (anyAntiRewriteEnabled) {
                                OutlinedButton(onClick = onDisableAllAntiRewriteFilters, modifier = Modifier.fillMaxWidth()) {
                                    Text(strings.disableAllFilters)
                                }
                            }
                        }
                    }
                }
            }

            AndroidSettingsStep.STEP4_ADVANCED -> {
                AndroidSectionCard(
                    title = pickText(lang, "外觀主題（深色 / 淺色 / 跟隨系統）", "Appearance Theme", "外観テーマ", "화면 테마", "外观主题（深色 / 浅色 / 跟随系统）")
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.themeMode == mode,
                                onClick = { onThemeModeSelected(mode) },
                                label = { Text(mode.displayName(lang)) }
                            )
                        }
                    }
                }

                AndroidSectionCard(title = strings.uiLanguageLabel) {
                    val langOptions = AppUiLanguage.entries.map { option ->
                        AndroidDropdownOption(
                            value = option,
                            title = option.nativeName,
                            subtitle = "",
                            badge = null,
                            highlight = state.uiLanguage == option
                        )
                    }
                    AndroidDropdownPicker(
                        label = strings.uiLanguageSubtitle,
                        options = langOptions,
                        selectedValue = state.uiLanguage,
                        onSelected = onUiLanguageSelected
                    )
                }

                AndroidSectionCard(
                    title = strings.advancedHardwareTitle,
                    trailing = {
                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    }
                ) {
                    Text(
                        text = pickText(
                            lang,
                            "${hw.deviceModel} • ${hw.socModel} • ${hw.cpuCores} 核 • RAM %.1f GB • 可用 %.2f GB",
                            "${hw.deviceModel} • ${hw.socModel} • ${hw.cpuCores} cores • RAM %.1f GB • Free %.2f GB",
                            "${hw.deviceModel} • ${hw.cpuCores}コア • RAM %.1f GB • 空き %.2f GB",
                            "${hw.deviceModel} • ${hw.cpuCores}코어 • RAM %.1f GB • 여유 %.2f GB",
                            "${hw.deviceModel} • ${hw.cpuCores} 核 • RAM %.1f GB • 可用 %.2f GB"
                        ).format(hw.totalRamGb, state.availableStorageBytes / (1024.0 * 1024.0 * 1024.0)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ExecutionProviderMode.entries.forEach { ep ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onExecutionProviderSelected(ep) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = state.executionProvider == ep, onClick = { onExecutionProviderSelected(ep) })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ep.displayName(lang), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text(ep.description(lang), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Text(strings.cpuThreadsLabel(state.numThreads), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    Slider(
                        value = state.numThreads.toFloat(),
                        onValueChange = { onNumThreadsChanged(it.roundToInt()) },
                        valueRange = 1f..8f,
                        steps = 6
                    )
                    if (state.activeLoadedVariant != null) {
                        OutlinedButton(onClick = onApplyThreads, enabled = !state.isLoadingModel && !state.isTranscribing) {
                            Text(strings.applyThreadsReload)
                        }
                    }
                    ToggleSettingRow(
                        title = strings.cpuAllowSpinningTitle,
                        subtitle = strings.cpuAllowSpinningDesc,
                        checked = state.cpuAllowSpinning,
                        onCheckedChange = onCpuAllowSpinningToggled
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

private data class AndroidDropdownOption<T>(
    val value: T,
    val title: String,
    val subtitle: String,
    val badge: String?,
    val highlight: Boolean
)

@Composable
private fun AndroidStepPill(
    stepNumber: String,
    label: String,
    selected: Boolean,
    completed: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalAndroidSemanticColors.current
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = if (completed) "✓" else stepNumber,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (completed) sem.successFg else fg
            )
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun <T> AndroidDropdownPicker(
    label: String,
    options: List<AndroidDropdownOption<T>>,
    selectedValue: T,
    onSelected: (T) -> Unit
) {
    val sem = LocalAndroidSemanticColors.current
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.value == selectedValue } ?: options.first()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(selected.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        if (selected.subtitle.isNotBlank()) {
                            Text(selected.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (selected.badge != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (selected.highlight) sem.successBg else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (selected.highlight) sem.successFg else MaterialTheme.colorScheme.onSurface
                        ) {
                            Text(
                                selected.badge,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected.highlight) sem.successFg else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { opt ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = if (opt.value == selectedValue) "✓ ${opt.title}" else opt.title,
                                    fontWeight = if (opt.value == selectedValue) FontWeight.Bold else FontWeight.Normal
                                )
                                if (opt.subtitle.isNotBlank()) {
                                    Text(opt.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelected(opt.value)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AndroidSectionCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
