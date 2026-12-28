package com.cohere.transcribe.translator.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsSettingsTab(
    state: MainUiState,
    onUiLanguageSelected: (AppUiLanguage) -> Unit,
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
    onTestBergamotTranslation: () -> Unit,
    onTranscriptModeSelected: (TranscriptMode) -> Unit,
    onExecutionProviderSelected: (ExecutionProviderMode) -> Unit,
    onNumThreadsChanged: (Int) -> Unit,
    onCpuAllowSpinningToggled: (Boolean) -> Unit,
    onApplyThreads: () -> Unit,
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
    val scrollState = rememberScrollState()
    val hw = state.hardwareProfile

    var advancedExpanded by remember { mutableStateOf(false) }
    var showBergamotDetails by remember { mutableStateOf(false) }
    var apiEndpointDraft by remember(state.apiEndpoint) { mutableStateOf(state.apiEndpoint) }
    var apiKeyDraft by remember(state.apiKey) { mutableStateOf(state.apiKey) }
    var apiModelDraft by remember(state.apiModel) { mutableStateOf(state.apiModel) }

    val anyAntiRewriteEnabled = state.enableStickyAutoLanguage ||
        state.enableRepetitionGuard ||
        state.enableTranscriptSanitizer ||
        state.enableStrictVadFilter ||
        !state.liveInterimEnabled

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        // Section 0: Interface Language Card
        Text(
            text = strings.uiLanguageLabel,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.uiLanguageSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppUiLanguage.entries.forEach { option ->
                        FilterChip(
                            selected = state.uiLanguage == option,
                            onClick = { onUiLanguageSelected(option) },
                            label = { Text(option.nativeName) }
                        )
                    }
                }
            }
        }

        // Section 1: Cohere Transcribe 2.0 Models
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.sectionSpeechModelsShort,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = onRefreshModels, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = strings.refresh, modifier = Modifier.size(18.dp))
            }
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = pickText(
                        lang,
                        "說明 • 主流支援語言：繁／簡中文、英文、日文、韓文、法文、德文、西班牙文、義大利文、葡萄牙文、荷蘭文、波蘭文、希臘文、越南文、阿拉伯文（共 14 語 + 自動偵測）",
                        "Info • Supported Languages: ZH, EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR (14 langs + Auto-detect)",
                        "説明 • 対応言語：中・英・日・韓・仏・独・西・伊・葡・蘭・波・希・越・阿（14言語＋自動検出）",
                        "설명 • 지원 언어: 중·영·일·한·프·독·스·이·포·네·폴·그·베·아 (14개 + 자동 감지)",
                        "说明 • 主流支持语言：繁／简中文、英文、日文、韩文、法文、德文、西班牙文、意大利文、葡萄牙文、荷兰文、波兰文、希腊文、越南文、阿拉伯文（14 语 + 自动检测）"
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
                        "Nano INT8：低延迟省内存（实时字幕首选）• Full INT8：高准确率但较吃内存（建议 ≥ 8 GB RAM）"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        CohereModelVariant.entries.forEach { variant ->
            val isDownloaded = variant in state.downloadedVariants
            val isActive = state.activeLoadedVariant == variant
            val dl = state.downloadProgressMap[variant]

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (isActive) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = variant.displayName(lang),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (variant.totalApproxBytes > 0L) {
                                    "~%.2f GB • RAM ≥ %.0f GB".format(
                                        variant.totalApproxBytes / (1024.0 * 1024.0 * 1024.0),
                                        variant.recommendedMinRamGb
                                    )
                                } else {
                                    variant.subtitle(lang)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isActive) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = strings.inUse,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!variant.isBuiltInDownload) {
                            OutlinedButton(onClick = onImportLocalFolder) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.importFolder)
                            }
                            if (isDownloaded && !isActive) {
                                Button(onClick = { onLoadModel(variant) }, enabled = !state.isLoadingModel) {
                                    Text(strings.load)
                                }
                            }
                            if (isDownloaded) {
                                IconButton(onClick = { onDeleteModel(variant) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = strings.delete)
                                }
                            }
                        } else if (dl?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelDownload(variant) }) {
                                Text(strings.pauseDownload)
                            }
                        } else if (isDownloaded) {
                            if (isActive) {
                                OutlinedButton(onClick = { onLoadModel(variant) }, enabled = !state.isLoadingModel) {
                                    Text(strings.reload)
                                }
                            } else {
                                Button(onClick = { onLoadModel(variant) }, enabled = !state.isLoadingModel) {
                                    Text(strings.load)
                                }
                            }
                            OutlinedButton(onClick = { onDeleteModel(variant) }) {
                                Text(strings.delete)
                            }
                        } else {
                            Button(onClick = { onDownloadModel(variant) }) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if ((dl?.downloadedBytes ?: 0L) > 0L) strings.resumeDownload else strings.download)
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Recognition & Translation
        Text(
            text = strings.sectionRecognitionTranslation,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.transcriptOutputMode, style = MaterialTheme.typography.bodyMedium)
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.autoTranslateLabel, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.autoTranslate, onCheckedChange = onAutoTranslateToggled)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.convertTraditionalShort, style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.convertChineseToTraditional,
                        onCheckedChange = onConvertTraditionalToggled
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                TranslatorBackend.entries.forEach { backend ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTranslatorBackendSelected(backend) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = state.translatorBackend == backend,
                            onClick = { onTranslatorBackendSelected(backend) }
                        )
                        Text(backend.displayName(lang), style = MaterialTheme.typography.bodyMedium)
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
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    pickText(
                                        lang,
                                        "說明 • 主流支援語言：繁／簡中文、英、日、韓、法、德、西、義、葡、荷、波、希、越、阿（${totalPairs} 組雙向模型，自動英文樞紐）",
                                        "Info • Languages: ZH, EN, JA, KO, FR, DE, ES, IT, PT, NL, PL, EL, VI, AR ($totalPairs curated pairs, auto English pivot)",
                                        "説明 • 対応言語：中・英・日・韓・仏・独・西・伊・葡・蘭・波・希・越・阿（$totalPairs 組）",
                                        "설명 • 지원 언어: 중·영·일·한·프·독·스·이·포·네·폴·그·베·아 ($totalPairs 개)",
                                        "说明 • 主流支持语言：繁／简中文、英、日、韩、法、德、西、意、葡、荷、波、希、越、阿（$totalPairs 组）"
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = if (state.translatorBackend == TranslatorBackend.BERGAMOT_MARIAN) {
                                        "速度 ★★★★★ • 品質 ★★★★☆ • 離線低耗電推薦預設"
                                    } else {
                                        strings.hybridAndroidDesc
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            pickText(
                                                lang,
                                                "一鍵全裝全部 $totalPairs 組語言包（$installedCount / $totalPairs）",
                                                "One-Click Install All $totalPairs Packs ($installedCount / $totalPairs)",
                                                "全 $totalPairs パック一括導入（$installedCount / $totalPairs）",
                                                "전체 $totalPairs 개 팩 일괄 설치 ($installedCount / $totalPairs)",
                                                "一键全装全部 $totalPairs 组语言包（$installedCount / $totalPairs）"
                                            ),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            pickText(lang, "強制涵蓋全部主流語系，免逐一挑選", "Full offline coverage without manual picking", "主要言語を漏れなく一括導入", "모든 주요 언어 자동 설치", "强制覆盖全部主流语系"),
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
                                        else -> Text(
                                            "✓",
                                            color = MaterialTheme.colorScheme.secondary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (batch.isRunning) {
                                    val prog = if (batch.totalPacks > 0) (batch.completedPacks.toFloat() / batch.totalPacks).coerceIn(0f, 1f) else 0f
                                    LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth())
                                    Text(
                                        "${batch.completedPacks}/${batch.totalPacks} • ${batch.currentPackLabel}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                } else if (batch.error != null) {
                                    Text(batch.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                color = if (state.bergamotTestResult.startsWith("✗")) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                }
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showBergamotDetails = !showBergamotDetails }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                pickText(lang, "檢視 $totalPairs 組語言包明細", "Inspect $totalPairs Individual Packs", "$totalPairs パック詳細", "$totalPairs 개 팩 상세", "查看 $totalPairs 组语言包明细"),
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
                                            if (isInstalled) {
                                                onDeleteBergamotPair(spec.source, spec.target)
                                            } else {
                                                onDownloadBergamotPair(spec.source, spec.target)
                                            }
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
                        val activeQwen = state.activeLoadedQwenVariant
                        Text(
                            text = if (activeQwen != null) {
                                "● ${activeQwen.displayName(lang)} (${state.activeQwenLabel})"
                            } else {
                                strings.qwenWarningAndroid
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeQwen != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                        if (activeQwen != null) {
                            OutlinedButton(
                                onClick = onTestQwenTranslation,
                                enabled = !state.isTestingQwen && !state.isLoadingQwenModel
                            ) {
                                Text(if (state.isTestingQwen) strings.testingTranslation else "${strings.testTranslation} ${activeQwen.shortBadge(lang)}")
                            }
                        }
                        if (state.qwenTestResult != null) {
                            Text(
                                text = state.qwenTestResult,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.qwenTestResult.startsWith("✗")) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                }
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
                        Button(
                            onClick = { onSaveApiConfig(apiEndpointDraft, apiKeyDraft, apiModelDraft) }
                        ) {
                            Text(strings.saveApiConfig)
                        }
                    }
                }
            }
        }

        // Section 2.2: On-Device Translation Benchmark & Recommendation
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            pickText(lang, "本機翻譯效能實測（Benchmark）與推薦指引", "On-Device Translation Benchmark & Guide", "ローカル翻訳ベンチマーク・推奨", "로컬 번역 벤치마크 및 추천", "本机翻译效能实测（Benchmark）与推荐指引"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            pickText(lang, "自動比較 MarianMT、Qwen3.5 與 Google 直譯延遲，測試後自動卸載暫存模型。", "Compares MarianMT, Qwen3.5, and Google Direct; auto-unloads temporary LLM after testing.", "MarianMT・Qwen3.5・Google の遅延を実測比較します。", "MarianMT·Qwen3.5·Google 속도를 실측 비교합니다.", "自动比较 MarianMT、Qwen3.5 与 Google 直译延迟。"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(enabled = !state.isBenchmarkRunning, onClick = onRunBenchmark) {
                        if (state.isBenchmarkRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"))
                        } else {
                            Text(pickText(lang, "執行實測", "Run", "実測", "실행", "执行实测"))
                        }
                    }
                }
                state.benchmarkReport?.let { report ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0x2210B981),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                report.recommendationReason,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF047857),
                                modifier = Modifier.weight(1f)
                            )
                            if (report.recommendedBackend != null) {
                                OutlinedButton(onClick = onApplyBenchmarkRecommendation) {
                                    Text(pickText(lang, "套用推薦引擎", "Apply", "推奨適用", "적용", "应用推荐"))
                                }
                            }
                        }
                    }
                    report.entries.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(entry.engineName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    when (entry.status) {
                                        AndroidBenchmarkStatus.MEASURED -> Text(
                                            "${entry.avgLatencyMs} ms • ${"%.1f".format(entry.charsPerSec)} c/s",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        AndroidBenchmarkStatus.NOT_INSTALLED -> Text(
                                            pickText(lang, "未安裝", "Not Installed", "未導入", "미설치", "未安装"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        AndroidBenchmarkStatus.FAILED -> Text(
                                            pickText(lang, "測試失敗", "Failed", "失敗", "실패", "测试失败"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                if (entry.sampleTranslation.isNotBlank()) {
                                    Text(
                                        "↳ ${entry.sampleTranslation}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (entry.note.isNotBlank()) {
                                    Text(
                                        entry.note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 2.5: Local Offline Qwen LLM Models (High Accuracy, Heavy Compute)
        Text(
            text = strings.qwenSectionTitleAndroid,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = strings.qwenWarningAndroid,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        if (state.qwenLoadError != null) {
            Text(
                text = state.qwenLoadError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        QwenLlmModelVariant.entries.forEach { variant ->
            val isDownloaded = variant in state.downloadedQwenVariants
            val isActive = state.activeLoadedQwenVariant == variant
            val dl = state.qwenDownloadProgressMap[variant]
            val lowRamFor2B = variant == QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M && hw.totalRamGb < 7.5

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (isActive) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = variant.displayName(lang),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (variant.expectedSizeBytes > 0L) {
                                    "~%.2f GB • RAM ≥ %.0f GB".format(
                                        variant.expectedSizeBytes / (1024.0 * 1024.0 * 1024.0),
                                        variant.recommendedMinRamGb
                                    )
                                } else {
                                    variant.subtitle(lang)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (variant.isBuiltInDownload) {
                                Text(
                                    text = if (isActive && state.activeQwenLabel.isNotBlank()) {
                                        "${variant.subtitle(lang)} • ${strings.inUse}: ${state.activeQwenLabel}"
                                    } else {
                                        variant.subtitle(lang)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (lowRamFor2B) {
                                Text(
                                    text = pickText(
                                        lang,
                                        "提醒：本機記憶體僅 %.1f GB，建議改用 MarianMT 或 0.8B",
                                        "Notice: %.1f GB RAM detected. MarianMT or 0.8B is recommended.",
                                        "注意: RAM %.1f GB のため MarianMT または 0.8B を推奨。",
                                        "알림: RAM %.1f GB 감지. MarianMT 또는 0.8B 권장.",
                                        "提醒：本机内存仅 %.1f GB，建议改用 MarianMT 或 0.8B"
                                    ).format(hw.totalRamGb),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        if (isActive) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = strings.inUse,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    if (dl != null && dl.isDownloading) {
                        if (dl.totalBytes > 0L && variant.isBuiltInDownload) {
                            LinearProgressIndicator(
                                progress = { dl.progressFraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "%.1f / %.1f MB (%.1f MB/s)".format(
                                    dl.downloadedBytes / (1024.0 * 1024.0),
                                    dl.totalBytes / (1024.0 * 1024.0),
                                    dl.speedBytesPerSec / (1024.0 * 1024.0)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "${strings.loading} %.1f MB".format(dl.downloadedBytes / (1024.0 * 1024.0)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else if (dl?.error != null && !isDownloaded) {
                        Text(
                            text = dl.error,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!variant.isBuiltInDownload) {
                            OutlinedButton(
                                onClick = onImportLocalQwenGguf,
                                enabled = dl?.isDownloading != true
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(pickText(lang, "匯入 .gguf", "Import .gguf", ".gguf を選択", ".gguf 가져오기", "导入 .gguf"))
                            }
                            if (isDownloaded) {
                                if (isActive) {
                                    OutlinedButton(onClick = onUnloadQwenModel, enabled = !state.isLoadingQwenModel) {
                                        Text(strings.unload)
                                    }
                                } else {
                                    Button(onClick = { onLoadQwenModel(variant) }, enabled = !state.isLoadingQwenModel) {
                                        Text(if (state.isLoadingQwenModel && state.selectedQwenVariant == variant) strings.loading else strings.load)
                                    }
                                }
                                IconButton(onClick = { onDeleteQwenModel(variant) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = strings.delete)
                                }
                            }
                        } else if (dl?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelQwenDownload(variant) }) {
                                Text(strings.pauseDownload)
                            }
                        } else if (isDownloaded) {
                            if (isActive) {
                                OutlinedButton(onClick = onUnloadQwenModel, enabled = !state.isLoadingQwenModel) {
                                    Text(strings.unload)
                                }
                            } else {
                                Button(onClick = { onLoadQwenModel(variant) }, enabled = !state.isLoadingQwenModel) {
                                    Text(if (state.isLoadingQwenModel && state.selectedQwenVariant == variant) strings.loading else strings.load)
                                }
                            }
                            OutlinedButton(onClick = { onDeleteQwenModel(variant) }) {
                                Text(strings.delete)
                            }
                        } else {
                            Button(onClick = { onDownloadQwenModel(variant) }) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if ((dl?.downloadedBytes ?: 0L) > 0L) strings.resumeDownload else strings.download)
                            }
                        }
                    }
                }
            }
        }

        if (state.activeLoadedQwenVariant != null && state.translatorBackend != TranslatorBackend.LOCAL_QWEN) {
            Button(
                onClick = { onTranslatorBackendSelected(TranslatorBackend.LOCAL_QWEN) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("${strings.load} ${state.activeLoadedQwenVariant.shortBadge(lang)}")
            }
            OutlinedButton(
                onClick = onTestQwenTranslation,
                enabled = !state.isTestingQwen && !state.isLoadingQwenModel,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.isTestingQwen) strings.testingTranslation else "${strings.testTranslation} ${state.activeLoadedQwenVariant.shortBadge(lang)}")
            }
            if (state.qwenTestResult != null) {
                Text(
                    text = state.qwenTestResult,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.qwenTestResult.startsWith("✗")) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            }
        }

        // Section 3: Always-Visible Live Latency & Anti-Rewrite Switches
        Text(
            text = strings.sectionVadAndroid,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.splitSpeedPreset,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                ToggleSettingRow(
                    title = strings.liveInterimTitle,
                    subtitle = strings.liveInterimDesc,
                    checked = state.liveInterimEnabled,
                    onCheckedChange = onLiveInterimToggled
                )

                ToggleSettingRow(
                    title = strings.stickyAutoTitle,
                    subtitle = strings.stickyAutoDesc,
                    checked = state.enableStickyAutoLanguage,
                    onCheckedChange = onStickyAutoLangToggled
                )

                ToggleSettingRow(
                    title = strings.repGuardTitle,
                    subtitle = strings.repGuardDesc,
                    checked = state.enableRepetitionGuard,
                    onCheckedChange = onRepetitionGuardToggled
                )

                ToggleSettingRow(
                    title = strings.sanitizerTitle,
                    subtitle = strings.sanitizerDesc,
                    checked = state.enableTranscriptSanitizer,
                    onCheckedChange = onTranscriptSanitizerToggled
                )

                ToggleSettingRow(
                    title = strings.strictVadTitle,
                    subtitle = strings.strictVadDesc,
                    checked = state.enableStrictVadFilter,
                    onCheckedChange = onStrictVadFilterToggled
                )

                if (anyAntiRewriteEnabled) {
                    OutlinedButton(
                        onClick = onDisableAllAntiRewriteFilters,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(strings.disableAllFilters)
                    }
                }
            }
        }

        // Section 4: Collapsible Advanced Settings (Hardware + ONNX + Silero VAD Sliders)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.advancedHardwareTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${hw.socModel} • ${state.numThreads}T • ${state.vadHangoverMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (advancedExpanded) strings.metricCollapseDesc else strings.metricExpandDesc
                    )
                }

                AnimatedVisibility(visible = advancedExpanded) {
                    Column(
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Text(
                            text = pickText(
                                lang,
                                "${hw.deviceModel} • ${hw.cpuCores} 核 • RAM %.1f GB • 可用 %.2f GB",
                                "${hw.deviceModel} • ${hw.cpuCores} cores • RAM %.1f GB • Free %.2f GB",
                                "${hw.deviceModel} • ${hw.cpuCores}コア • RAM %.1f GB • 空き %.2f GB",
                                "${hw.deviceModel} • ${hw.cpuCores}코어 • RAM %.1f GB • 여유 %.2f GB",
                                "${hw.deviceModel} • ${hw.cpuCores} 核 • RAM %.1f GB • 可用 %.2f GB"
                            ).format(
                                hw.totalRamGb,
                                state.availableStorageBytes / (1024.0 * 1024.0 * 1024.0)
                            ),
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
                                RadioButton(
                                    selected = state.executionProvider == ep,
                                    onClick = { onExecutionProviderSelected(ep) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ep.displayName(lang), style = MaterialTheme.typography.bodyMedium)
                                    Text(ep.description(lang), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        Text(strings.cpuThreadsLabel(state.numThreads), style = MaterialTheme.typography.bodyMedium)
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

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Text(
                            text = pickText(
                                lang,
                                "VAD 靈敏度門檻：${(state.vadThreshold * 100).roundToInt()}%",
                                "VAD threshold: ${(state.vadThreshold * 100).roundToInt()}%",
                                "VAD 感度しきい値: ${(state.vadThreshold * 100).roundToInt()}%",
                                "VAD 민감도 임계값: ${(state.vadThreshold * 100).roundToInt()}%",
                                "VAD 灵敏度阈值：${(state.vadThreshold * 100).roundToInt()}%"
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = state.vadThreshold,
                            onValueChange = { onVadThresholdChanged(it) },
                            valueRange = 0.25f..0.75f
                        )

                        Text(
                            text = pickText(
                                lang,
                                "句尾停頓斷句：${state.vadHangoverMs} ms",
                                "Hangover split: ${state.vadHangoverMs} ms",
                                "無音区切り待ち: ${state.vadHangoverMs} ms",
                                "문장 끝 정지 분할: ${state.vadHangoverMs} ms",
                                "句尾停顿断句：${state.vadHangoverMs} ms"
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = state.vadHangoverMs.toFloat(),
                            onValueChange = { onVadHangoverChanged(it.roundToInt()) },
                            valueRange = 180f..1_000f
                        )

                        Text(
                            text = pickText(
                                lang,
                                "強制切句上限：%.1f 秒",
                                "Hard split max: %.1f s",
                                "最大強制区切り: %.1f 秒",
                                "최대 강제 분할: %.1f 초",
                                "强制切句上限：%.1f 秒"
                            ).format(state.vadHardSplitMs / 1000.0),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = state.vadHardSplitMs.toFloat(),
                            onValueChange = { onVadHardSplitChanged(it.roundToInt()) },
                            valueRange = 2_500f..9_000f
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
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
            Text(title, style = MaterialTheme.typography.bodyMedium)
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
