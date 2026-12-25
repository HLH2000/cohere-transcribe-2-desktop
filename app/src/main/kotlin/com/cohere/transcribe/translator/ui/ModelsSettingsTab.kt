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
import androidx.compose.material3.Button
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.translator.model.CohereModelVariant
import com.cohere.transcribe.translator.model.ExecutionProviderMode
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.translate.BergamotLanguageRouter
import com.cohere.transcribe.translator.translate.TranslatorBackend
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsSettingsTab(
    state: MainUiState,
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
    onDownloadMlKitModel: (String) -> Unit,
    onDeleteMlKitModel: (String) -> Unit,
    onRefreshModels: () -> Unit
) {
    val scrollState = rememberScrollState()
    val hw = state.hardwareProfile

    var advancedExpanded by remember { mutableStateOf(false) }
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

        // Section 1: Cohere Transcribe 2.0 Models
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "語音模型",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = onRefreshModels, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "重新整理", modifier = Modifier.size(18.dp))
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
                                text = variant.displayNameZh,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (variant.totalApproxBytes > 0L) {
                                    "約 %.2f GB • 建議記憶體 ≥ %.0f GB".format(
                                        variant.totalApproxBytes / (1024.0 * 1024.0 * 1024.0),
                                        variant.recommendedMinRamGb
                                    )
                                } else {
                                    variant.subtitleZh
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isActive) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "使用中",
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
                                Text("匯入資料夾")
                            }
                            if (isDownloaded && !isActive) {
                                Button(onClick = { onLoadModel(variant) }, enabled = !state.isLoadingModel) {
                                    Text("載入")
                                }
                            }
                            if (isDownloaded) {
                                IconButton(onClick = { onDeleteModel(variant) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "刪除模型")
                                }
                            }
                        } else if (dl?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelDownload(variant) }) {
                                Text("暫停下載")
                            }
                        } else if (isDownloaded) {
                            if (isActive) {
                                OutlinedButton(onClick = { onLoadModel(variant) }, enabled = !state.isLoadingModel) {
                                    Text("重新載入")
                                }
                            } else {
                                Button(onClick = { onLoadModel(variant) }, enabled = !state.isLoadingModel) {
                                    Text("載入")
                                }
                            }
                            OutlinedButton(onClick = { onDeleteModel(variant) }) {
                                Text("刪除")
                            }
                        } else {
                            Button(onClick = { onDownloadModel(variant) }) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if ((dl?.downloadedBytes ?: 0L) > 0L) "繼續下載" else "下載")
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Recognition & Translation
        Text(
            text = "辨識與翻譯",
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
                    Text("辨識輸出模式", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = state.transcriptMode == TranscriptMode.CLEAN,
                            onClick = { onTranscriptModeSelected(TranscriptMode.CLEAN) },
                            label = { Text("精簡") }
                        )
                        FilterChip(
                            selected = state.transcriptMode == TranscriptMode.VERBATIM,
                            onClick = { onTranscriptModeSelected(TranscriptMode.VERBATIM) },
                            label = { Text("逐字") }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自動翻譯", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.autoTranslate, onCheckedChange = onAutoTranslateToggled)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("中文轉台灣繁體（OpenCC）", style = MaterialTheme.typography.bodyMedium)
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
                        Text(backend.displayNameZh, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                when (state.translatorBackend) {
                    TranslatorBackend.BERGAMOT_MARIAN -> {
                        Text(
                            text = "Mozilla Firefox Translations（MarianMT / Bergamot）原生 ARM64 I8MM 引擎，約 21–55 MB／語向，支援經英文中轉（如日 → 英 → 繁中）。點選語言包可預先下載或移除（英 ↔ 繁中已內建索引）：",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onTestBergamotTranslation,
                            enabled = !state.isTestingBergamot
                        ) {
                            Text(if (state.isTestingBergamot) "測試／下載中..." else "測試 MarianMT / Bergamot 翻譯")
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
                                                isInstalled -> "✓ ${spec.labelZh} ×"
                                                else -> "↓ ${spec.labelZh} (${spec.approxSizeMb}MB)"
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                    TranslatorBackend.LOCAL_QWEN -> {
                        val activeQwen = state.activeLoadedQwenVariant
                        Text(
                            text = if (activeQwen != null) {
                                "● 純離線 LLM 運作中：${activeQwen.displayNameZh}（${state.activeQwenLabel}）。完全不傳送任何網路資料；建議即時字幕優先使用 LFM2.5 / Qwen3 / Qwen3.5 0.8B。"
                            } else {
                                "⚠ 尚未載入本機 LLM 模型，請在下方下載或匯入 .gguf 並點擊「載入」。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeQwen != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                        if (activeQwen != null) {
                            OutlinedButton(
                                onClick = onTestQwenTranslation,
                                enabled = !state.isTestingQwen && !state.isLoadingQwenModel
                            ) {
                                Text(if (state.isTestingQwen) "測試中..." else "測試本機 ${activeQwen.shortBadgeZh} 翻譯")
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
                    TranslatorBackend.HYBRID_DIRECT, TranslatorBackend.MLKIT_OFFLINE -> {
                        Text(
                            text = if (state.translatorBackend == TranslatorBackend.HYBRID_DIRECT) {
                                if (state.activeLoadedQwenVariant != null) {
                                    "優先使用 Google 線上直譯；斷網時優先切換已載入的 ${state.activeLoadedQwenVariant.shortBadgeZh}，其次使用已安裝的 Bergamot 或 ML Kit 離線包："
                                } else {
                                    "優先使用 Google 線上直譯（日/韓/混語不走英文中繼、無需等下載）。斷網時會自動備援已安裝的 Bergamot、LLM 或下列 ML Kit 離線包："
                                }
                            } else {
                                "純離線模式（約 30 MB / 語言；英文內建）。點擊可立即下載或移除："
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            com.cohere.transcribe.translator.translate.MlKitOfflineTranslator.SUPPORTED_REMOTE_PACKS.forEach { (code, nameZh) ->
                                val isDownloaded = code in state.downloadedMlKitLanguages
                                val isDownloading = code in state.downloadingMlKitLanguages
                                FilterChip(
                                    selected = isDownloaded,
                                    enabled = !isDownloading,
                                    onClick = {
                                        if (isDownloaded) {
                                            onDeleteMlKitModel(code)
                                        } else {
                                            onDownloadMlKitModel(code)
                                        }
                                    },
                                    label = {
                                        Text(
                                            when {
                                                isDownloading -> "下載中 $nameZh..."
                                                isDownloaded -> "✓ $nameZh ($code) ×"
                                                else -> "↓ $nameZh ($code)"
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                    TranslatorBackend.CUSTOM_API -> {
                        OutlinedTextField(
                            value = apiEndpointDraft,
                            onValueChange = { apiEndpointDraft = it },
                            label = { Text("API Endpoint URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiModelDraft,
                            onValueChange = { apiModelDraft = it },
                            label = { Text("模型名稱（如 gpt-4o-mini）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            label = { Text("API Key（僅儲存於本機）") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onSaveApiConfig(apiEndpointDraft, apiKeyDraft, apiModelDraft) }
                        ) {
                            Text("儲存 API 設定")
                        }
                    }
                }
            }
        }

        // Section 2.5: Local Offline LLM Models (LFM2.5 / Gemma 3 / Qwen3 / Qwen3.5 / Custom GGUF)
        Text(
            text = "本機離線 LLM 翻譯模型（LFM2.5 / Gemma 3 / Qwen3 / Qwen3.5）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp)
        )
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
            val lowRamFor4B = variant == QwenLlmModelVariant.QWEN_3_5_4B_Q4_K_M && hw.totalRamGb < 10.5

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
                                text = variant.displayNameZh,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (variant.expectedSizeBytes > 0L) {
                                    "約 %.2f GB • 建議記憶體 ≥ %.0f GB".format(
                                        variant.expectedSizeBytes / (1024.0 * 1024.0 * 1024.0),
                                        variant.recommendedMinRamGb
                                    )
                                } else {
                                    variant.subtitleZh
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (variant.isBuiltInDownload) {
                                Text(
                                    text = if (isActive && state.activeQwenLabel.isNotBlank()) {
                                        "${variant.subtitleZh} • 目前：${state.activeQwenLabel}"
                                    } else {
                                        variant.subtitleZh
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (lowRamFor4B) {
                                Text(
                                    text = "提醒：本機記憶體僅 %.1f GB，載入 4B 可能導致記憶體吃緊或閃退".format(hw.totalRamGb),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        if (isActive) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "使用中",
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
                                text = "匯入中 %.1f MB...".format(dl.downloadedBytes / (1024.0 * 1024.0)),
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
                                Text("匯入 .gguf")
                            }
                            if (isDownloaded) {
                                if (isActive) {
                                    OutlinedButton(onClick = onUnloadQwenModel, enabled = !state.isLoadingQwenModel) {
                                        Text("卸載")
                                    }
                                } else {
                                    Button(onClick = { onLoadQwenModel(variant) }, enabled = !state.isLoadingQwenModel) {
                                        Text(if (state.isLoadingQwenModel && state.selectedQwenVariant == variant) "載入中..." else "載入")
                                    }
                                }
                                IconButton(onClick = { onDeleteQwenModel(variant) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "刪除模型")
                                }
                            }
                        } else if (dl?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelQwenDownload(variant) }) {
                                Text("暫停下載")
                            }
                        } else if (isDownloaded) {
                            if (isActive) {
                                OutlinedButton(onClick = onUnloadQwenModel, enabled = !state.isLoadingQwenModel) {
                                    Text("卸載")
                                }
                            } else {
                                Button(onClick = { onLoadQwenModel(variant) }, enabled = !state.isLoadingQwenModel) {
                                    Text(if (state.isLoadingQwenModel && state.selectedQwenVariant == variant) "載入中..." else "載入")
                                }
                            }
                            OutlinedButton(onClick = { onDeleteQwenModel(variant) }) {
                                Text("刪除")
                            }
                        } else {
                            Button(onClick = { onDownloadQwenModel(variant) }) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if ((dl?.downloadedBytes ?: 0L) > 0L) "繼續下載" else "下載")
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
                Text("立即切換為本機 ${state.activeLoadedQwenVariant.shortBadgeZh} 離線翻譯")
            }
            OutlinedButton(
                onClick = onTestQwenTranslation,
                enabled = !state.isTestingQwen && !state.isLoadingQwenModel,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.isTestingQwen) "測試中..." else "測試本機 ${state.activeLoadedQwenVariant.shortBadgeZh} 翻譯")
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
            text = "即時字幕延遲與防誤判開關",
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
                    text = "斷句速度預設",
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
                            label = { Text(preset.labelZh) }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                ToggleSettingRow(
                    title = "說話中即時預覽翻譯（Interim）",
                    subtitle = "預設開：每 1 秒即時更新翻譯，延遲最低；關閉可避免句子改寫",
                    checked = state.liveInterimEnabled,
                    onCheckedChange = onLiveInterimToggled
                )

                ToggleSettingRow(
                    title = "自動語言黏性鎖定（Sticky AUTO）",
                    subtitle = "預設關：關閉可避免自動辨識鎖錯語言或雙語影片異常",
                    checked = state.enableStickyAutoLanguage,
                    onCheckedChange = onStickyAutoLangToggled
                )

                ToggleSettingRow(
                    title = "防重複迴圈攔截（Repetition Guard）",
                    subtitle = "預設關：關閉時輸出原始 Cohere 解碼結果不截斷",
                    checked = state.enableRepetitionGuard,
                    onCheckedChange = onRepetitionGuardToggled
                )

                ToggleSettingRow(
                    title = "純標點雜訊過濾（Transcript Sanitizer）",
                    subtitle = "預設關：關閉時保留所有短句與標點輸出",
                    checked = state.enableTranscriptSanitizer,
                    onCheckedChange = onTranscriptSanitizerToggled
                )

                ToggleSettingRow(
                    title = "嚴格斷句過濾與平滑谷值（Strict VAD）",
                    subtitle = "預設關：關閉時保留所有短語並採用最直接低延遲切分",
                    checked = state.enableStrictVadFilter,
                    onCheckedChange = onStrictVadFilterToggled
                )

                if (anyAntiRewriteEnabled) {
                    OutlinedButton(
                        onClick = onDisableAllAntiRewriteFilters,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("一鍵關閉所有防誤判（最低延遲）")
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
                            text = "進階設定（天璣 9200 / Silero VAD）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${if (hw.isDimensity9200Class) "天璣 9200" else hw.socModel} • ${state.numThreads}T • 停頓 ${state.vadHangoverMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (advancedExpanded) "收合進階設定" else "展開進階設定"
                    )
                }

                AnimatedVisibility(visible = advancedExpanded) {
                    Column(
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Text(
                            text = "${hw.deviceModel} • ${hw.cpuCores} 核 • RAM %.1f GB • 剩餘儲存 %.2f GB".format(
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
                                    Text(ep.displayNameZh, style = MaterialTheme.typography.bodyMedium)
                                    Text(ep.descriptionZh, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        Text("CPU 推論執行緒：${state.numThreads}", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = state.numThreads.toFloat(),
                            onValueChange = { onNumThreadsChanged(it.roundToInt()) },
                            valueRange = 1f..8f,
                            steps = 6
                        )
                        if (state.activeLoadedVariant != null) {
                            OutlinedButton(onClick = onApplyThreads, enabled = !state.isLoadingModel && !state.isTranscribing) {
                                Text("套用執行緒數並重載模型")
                            }
                        }

                        ToggleSettingRow(
                            title = "CPU 積極喚醒（Allow Spinning）",
                            subtitle = "預設關：開啟可再降低解碼延遲，但會增加耗電與發熱",
                            checked = state.cpuAllowSpinning,
                            onCheckedChange = onCpuAllowSpinningToggled
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Text(
                            text = "VAD 靈敏度門檻：${(state.vadThreshold * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = state.vadThreshold,
                            onValueChange = { onVadThresholdChanged(it) },
                            valueRange = 0.25f..0.75f
                        )

                        Text(
                            text = "句尾停頓斷句：${state.vadHangoverMs} ms",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = state.vadHangoverMs.toFloat(),
                            onValueChange = { onVadHangoverChanged(it.roundToInt()) },
                            valueRange = 180f..1_000f
                        )

                        Text(
                            text = "強制切句上限：%.1f 秒".format(state.vadHardSplitMs / 1000.0),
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
