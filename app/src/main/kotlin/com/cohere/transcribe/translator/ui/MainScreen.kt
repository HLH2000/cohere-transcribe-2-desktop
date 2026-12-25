package com.cohere.transcribe.translator.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cohere.transcribe.translator.model.CohereModelVariant
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.translate.TranslatorBackend

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestRecordPermissionAndToggle: () -> Unit,
    onStartOrStopLiveSubtitles: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickMediaFile: () -> Unit,
    onPickLocalModelFolder: () -> Unit,
    onPickLocalQwenGguf: () -> Unit,
    permissionPermanentlyDenied: Boolean,
    hasOverlayPermission: Boolean,
    hasRecordPermission: Boolean
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val titles = listOf("Cohere 翻譯", "紀錄", "設定")

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = titles[selectedTab],
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    if (selectedTab == 0) {
                        ModelStatusPill(
                            variant = state.activeLoadedVariant,
                            qwenVariant = state.activeLoadedQwenVariant,
                            translatorBackend = state.translatorBackend,
                            isLoading = state.isLoadingModel || state.isLoadingQwenModel,
                            onClick = { selectedTab = 2 },
                            modifier = Modifier.padding(end = 12.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Subtitles, contentDescription = "翻譯") },
                    label = { Text("翻譯") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.History, contentDescription = "紀錄") },
                    label = { Text("紀錄") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "設定") },
                    label = { Text("設定") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> TranscribeTab(
                    state = state,
                    hasOverlayPermission = hasOverlayPermission,
                    hasRecordPermission = hasRecordPermission,
                    onNavigateToModels = { selectedTab = 2 },
                    onInputModeSelected = viewModel::setActiveInputMode,
                    onLiveCaptureSourceSelected = viewModel::setLiveCaptureSource,
                    onStartOrStopLiveSubtitles = onStartOrStopLiveSubtitles,
                    onRequestOverlayPermission = onRequestOverlayPermission,
                    onResetLatencyStats = viewModel::resetLatencyStats,
                    onSourceLanguageSelected = viewModel::setSourceLanguage,
                    onTargetLanguageSelected = viewModel::setTargetLanguage,
                    onSwapLanguages = viewModel::swapLanguages,
                    onContinuousVadToggled = viewModel::setContinuousVadMode,
                    onToggleRecording = onRequestRecordPermissionAndToggle,
                    onCancelInference = viewModel::cancelInference,
                    onPickMediaFile = onPickMediaFile,
                    onRetranslate = viewModel::retranslateCurrent,
                    onCopy = { label, text -> copyToClipboard(context, label, text) },
                    onShare = { text -> shareText(context, text) },
                    onSpeak = viewModel::speakText,
                    onDismissError = viewModel::dismissError,
                    onOpenAppSettings = onOpenAppSettings,
                    permissionPermanentlyDenied = permissionPermanentlyDenied
                )
                1 -> HistoryTab(
                    history = state.history,
                    onCopy = { label, text -> copyToClipboard(context, label, text) },
                    onShare = { text -> shareText(context, text) },
                    onSpeak = viewModel::speakText,
                    onDeleteItem = viewModel::deleteHistoryItem,
                    onClearAll = viewModel::clearHistory
                )
                2 -> ModelsSettingsTab(
                    state = state,
                    onDownloadModel = viewModel::downloadModel,
                    onCancelDownload = viewModel::cancelDownload,
                    onLoadModel = viewModel::loadModel,
                    onDeleteModel = viewModel::deleteModel,
                    onImportLocalFolder = onPickLocalModelFolder,
                    onDownloadQwenModel = viewModel::downloadQwenModel,
                    onCancelQwenDownload = viewModel::cancelQwenDownload,
                    onLoadQwenModel = viewModel::loadQwenModel,
                    onUnloadQwenModel = viewModel::unloadQwenModel,
                    onDeleteQwenModel = viewModel::deleteQwenModel,
                    onImportLocalQwenGguf = onPickLocalQwenGguf,
                    onTestQwenTranslation = viewModel::testQwenTranslation,
                    onDownloadBergamotPair = viewModel::downloadBergamotPair,
                    onDeleteBergamotPair = viewModel::deleteBergamotPair,
                    onTestBergamotTranslation = viewModel::testBergamotTranslation,
                    onTranscriptModeSelected = viewModel::setTranscriptMode,
                    onExecutionProviderSelected = viewModel::setExecutionProvider,
                    onNumThreadsChanged = viewModel::setNumThreads,
                    onCpuAllowSpinningToggled = viewModel::setCpuAllowSpinning,
                    onApplyThreads = viewModel::applyThreadReload,
                    onVadThresholdChanged = viewModel::setVadThreshold,
                    onVadHangoverChanged = viewModel::setVadHangoverMs,
                    onVadHardSplitChanged = viewModel::setVadHardSplitMs,
                    onLiveInterimToggled = viewModel::setLiveInterimEnabled,
                    onStickyAutoLangToggled = viewModel::setStickyAutoLanguageEnabled,
                    onRepetitionGuardToggled = viewModel::setRepetitionGuardEnabled,
                    onTranscriptSanitizerToggled = viewModel::setTranscriptSanitizerEnabled,
                    onStrictVadFilterToggled = viewModel::setStrictVadFilterEnabled,
                    onApplyLatencyPreset = viewModel::applyLatencyPreset,
                    onDisableAllAntiRewriteFilters = viewModel::disableAllAntiRewriteFilters,
                    onAutoTranslateToggled = viewModel::setAutoTranslate,
                    onConvertTraditionalToggled = viewModel::setConvertChineseToTraditional,
                    onTranslatorBackendSelected = viewModel::setTranslatorBackend,
                    onSaveApiConfig = viewModel::updateApiConfig,
                    onDownloadMlKitModel = viewModel::downloadMlKitModel,
                    onDeleteMlKitModel = viewModel::deleteMlKitModel,
                    onRefreshModels = {
                        viewModel.refreshDownloadedState()
                        viewModel.refreshMlKitModels()
                        viewModel.refreshBergamotPairs()
                    }
                )
            }
        }
    }
}

@Composable
private fun ModelStatusPill(
    variant: CohereModelVariant?,
    qwenVariant: QwenLlmModelVariant?,
    translatorBackend: TranslatorBackend,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val asrLabel = when {
        variant == CohereModelVariant.COHERE_2_NANO_INT8 -> "Nano 2.0"
        variant == CohereModelVariant.COHERE_2_FULL_INT8 -> "Full 2.1B"
        variant == CohereModelVariant.CUSTOM_LOCAL -> "本地模型"
        else -> "未載入"
    }
    val txSuffix = when {
        translatorBackend == TranslatorBackend.BERGAMOT_MARIAN -> " • Bergamot"
        qwenVariant == QwenLlmModelVariant.LFM_2_5_350M_Q4_K_M -> " • LFM2.5"
        qwenVariant == QwenLlmModelVariant.GEMMA_3_270M_IT_Q4_K_M -> " • Gemma3"
        qwenVariant == QwenLlmModelVariant.QWEN_3_0_6B_Q4_K_M -> " • Q3 0.6B"
        qwenVariant == QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M -> " • Q3.5 0.8B"
        qwenVariant == QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M -> " • Q3.5 2B"
        qwenVariant == QwenLlmModelVariant.QWEN_3_5_4B_Q4_K_M -> " • Q3.5 4B"
        qwenVariant == QwenLlmModelVariant.CUSTOM_GGUF -> " • GGUF"
        else -> ""
    }
    val label = if (isLoading) "載入中" else asrLabel + txSuffix
    val dotColor = when {
        isLoading -> MaterialTheme.colorScheme.primary
        variant != null -> Color(0xFF10B981)
        else -> Color(0xFFF59E0B)
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(10.dp), strokeWidth = 1.5.dp)
            } else {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "已複製$label", Toast.LENGTH_SHORT).show()
}

private fun shareText(context: Context, text: String) {
    if (text.isBlank()) return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "分享辨識與翻譯結果"))
}
