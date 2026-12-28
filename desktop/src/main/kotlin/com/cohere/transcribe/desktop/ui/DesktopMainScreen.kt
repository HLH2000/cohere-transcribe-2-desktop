package com.cohere.transcribe.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.core.AppUiLanguage
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.LocalizedLanguageNames
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.core.displayName
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.desktop.audio.AudioDeviceCatalog
import com.cohere.transcribe.desktop.audio.DesktopAudioCapture
import com.cohere.transcribe.desktop.audio.DesktopMediaDecoder
import com.cohere.transcribe.desktop.data.DesktopHistoryItem
import com.cohere.transcribe.desktop.data.DesktopHistoryRepository
import com.cohere.transcribe.desktop.gpu.DesktopGpuPluginPack
import com.cohere.transcribe.desktop.gpu.DesktopGpuRuntimeManager
import com.cohere.transcribe.desktop.gpu.DetectedGpuAdapter
import com.cohere.transcribe.desktop.gpu.GpuPluginDownloadProgress
import com.cohere.transcribe.desktop.gpu.GpuVendor
import com.cohere.transcribe.desktop.gpu.SystemCudaRuntimeInfo
import com.cohere.transcribe.desktop.model.DesktopExecutionProvider
import com.cohere.transcribe.desktop.model.DesktopGuideEngineId
import com.cohere.transcribe.desktop.model.DesktopModelGuideCatalog
import com.cohere.transcribe.desktop.model.DesktopModelVariant
import com.cohere.transcribe.desktop.model.ModelGuideSpec
import com.cohere.transcribe.desktop.model.InputMode
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.model.LatencyMeasurement
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.model.ModeLatencyStats
import com.cohere.transcribe.desktop.model.description
import com.cohere.transcribe.desktop.model.displayName
import com.cohere.transcribe.desktop.model.shortLabel
import com.cohere.transcribe.desktop.model.subtitle
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.VisibilityOff
import com.cohere.transcribe.desktop.service.DesktopBenchmarkEntry
import com.cohere.transcribe.desktop.service.DesktopBenchmarkReport
import com.cohere.transcribe.desktop.service.DesktopBenchmarkStatus
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.service.DesktopLiveController
import com.cohere.transcribe.desktop.service.DesktopMemorySnapshot
import com.cohere.transcribe.desktop.translate.Ct2BatchDownloadState
import com.cohere.transcribe.desktop.translate.Ct2DownloadProgress
import com.cohere.transcribe.desktop.translate.Ct2EngineSnapshot
import com.cohere.transcribe.desktop.translate.Ct2ModelPack
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.EmbeddedGgufModelVariant
import com.cohere.transcribe.desktop.translate.EmbeddedGgufSnapshot
import com.cohere.transcribe.desktop.translate.GgufDownloadProgress
import com.cohere.transcribe.desktop.translate.GgufModelFamily
import com.cohere.transcribe.desktop.translate.LocalLlmDiscoveryReport
import com.cohere.transcribe.desktop.translate.LocalLlmServiceDetector
import com.cohere.transcribe.desktop.translate.LocalTranslationDownloadProgress
import com.cohere.transcribe.desktop.translate.LocalTranslationModelVariant
import com.cohere.transcribe.desktop.translate.MarianBatchDownloadState
import com.cohere.transcribe.desktop.translate.MarianDownloadProgress
import com.cohere.transcribe.desktop.translate.MarianModelPack
import com.cohere.transcribe.desktop.translate.TargetLanguage
import com.cohere.transcribe.desktop.translate.displayName
import com.cohere.transcribe.desktop.translate.shortBadge
import com.cohere.transcribe.desktop.translate.subtitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.swing.JFileChooser
import kotlin.math.max
import kotlin.math.roundToInt

private enum class DesktopTab {
    LIVE,
    HISTORY,
    SETTINGS;

    fun label(strings: AppStrings): String = when (this) {
        LIVE -> strings.tabLive
        HISTORY -> strings.tabHistory
        SETTINGS -> strings.tabSettings
    }
}

private enum class SettingsSubTab {
    MODELS,
    AUDIO_OVERLAY,
    ADVANCED
}

@Composable
fun DesktopMainScreen(
    hub: DesktopEngineHub,
    liveController: DesktopLiveController,
    overlayShowOriginal: Boolean,
    overlayFontSizeSp: Float,
    overlayClickThrough: Boolean,
    overlayWidthPreset: String,
    onOverlayShowOriginalChanged: (Boolean) -> Unit,
    onOverlayClickThroughChanged: (Boolean) -> Unit,
    onOverlayWidthPresetChanged: (String) -> Unit,
    onResetOverlayPosition: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val uiLanguage by hub.uiLanguage.collectAsState()
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current

    val engineSnap by hub.engineSnapshot.collectAsState()
    val memorySnap by hub.memorySnapshot.collectAsState()
    val ggufSnap by hub.embeddedGguf.snapshot.collectAsState()
    val ggufDownloads by hub.embeddedGguf.downloadProgress.collectAsState()
    val ct2Snap by hub.ctranslate2.snapshot.collectAsState()
    val installedCt2Packs by hub.ctranslate2.installedPacks.collectAsState()
    val ct2Downloads by hub.ctranslate2.downloadProgress.collectAsState()
    val ct2BatchDownload by hub.ctranslate2.batchDownloadState.collectAsState()
    val localMtSnap by hub.localMtSnapshot.collectAsState()
    val installedMarianPacks by hub.marianTranslator.installedPacks.collectAsState()
    val marianDownloads by hub.marianTranslator.downloadProgress.collectAsState()
    val marianBatchDownload by hub.marianTranslator.batchDownloadState.collectAsState()
    val liveState by hub.liveOverlayState.collectAsState()
    val noHistoryMode by hub.noHistoryMode.collectAsState()
    val clearLiveSignal by hub.clearLiveSignal.collectAsState()
    val benchmarkReport by hub.benchmarkReport.collectAsState()
    val isBenchmarkRunning by hub.isBenchmarkRunning.collectAsState()
    val history by hub.history.collectAsState()
    val sysStats by hub.systemAudioStats.collectAsState()
    val micStats by hub.micStats.collectAsState()
    val mediaStats by hub.mediaFileStats.collectAsState()
    val downloads by hub.downloadManager.progress.collectAsState()
    val mtDownloads by hub.translationDownloadManager.progress.collectAsState()
    val detectedGpus by hub.detectedGpus.collectAsState()
    val systemCudaInfo by hub.systemCudaInfo.collectAsState()
    val gpuPluginDownloads by hub.gpuPluginDownloadManager.progress.collectAsState()

    var selectedTab by remember { mutableStateOf(DesktopTab.LIVE) }
    var onboardingDismissed by remember { mutableStateOf(hub.prefs.onboardingDismissed) }
    var activeInputMode by remember { mutableStateOf(InputMode.SYSTEM_AUDIO) }
    var sourceLang by remember { mutableStateOf(hub.prefs.sourceLanguage) }
    var targetLang by remember { mutableStateOf(hub.prefs.targetLanguage) }
    var transcriptMode by remember { mutableStateOf(hub.prefs.transcriptMode) }
    var epMode by remember { mutableStateOf(hub.prefs.executionProvider) }
    var preferredGpuAdapterKey by remember { mutableStateOf(hub.prefs.preferredGpuAdapterKey) }
    var gpuPluginRevision by remember { mutableStateOf(0) }
    var numThreads by remember { mutableStateOf(hub.prefs.numThreads) }
    var autoTranslate by remember { mutableStateOf(hub.prefs.autoTranslate) }
    var convertTw by remember { mutableStateOf(hub.prefs.convertChineseToTraditional) }
    var translatorBackend by remember { mutableStateOf(hub.prefs.translatorBackend) }
    var ggufVariant by remember { mutableStateOf(hub.prefs.selectedGgufModelVariant) }
    var customGgufPath by remember { mutableStateOf(hub.prefs.customGgufModelPath) }
    var ggufUseGpu by remember { mutableStateOf(hub.prefs.ggufUseGpu) }
    var ggufRevision by remember { mutableStateOf(0) }
    var ct2PreferredMode by remember { mutableStateOf(hub.prefs.ct2PreferredMode) }
    var customCt2ModelDir by remember { mutableStateOf(hub.prefs.customCt2ModelDir) }
    var autoUnloadIdleMinutes by remember { mutableStateOf(hub.prefs.autoUnloadIdleMinutes) }
    var localLlmEndpoint by remember { mutableStateOf(hub.prefs.localLlmEndpoint) }
    var localLlmModel by remember { mutableStateOf(hub.prefs.localLlmModel) }
    var llmDiscovery by remember { mutableStateOf<LocalLlmDiscoveryReport?>(null) }
    var isProbingLlm by remember { mutableStateOf(false) }
    var isTestingTranslation by remember { mutableStateOf(false) }
    var translationTestStatus by remember { mutableStateOf<String?>(null) }
    var apiEndpoint by remember { mutableStateOf(hub.prefs.apiEndpoint) }
    var apiKey by remember { mutableStateOf(hub.prefs.apiKey) }
    var apiModel by remember { mutableStateOf(hub.prefs.apiModel) }
    var customModelDir by remember { mutableStateOf(hub.prefs.customModelDir) }
    var customMtModelDir by remember { mutableStateOf(hub.prefs.customTranslationModelDir) }

    var vadThreshold by remember { mutableStateOf(hub.prefs.vadThreshold) }
    var vadHangoverMs by remember { mutableStateOf(hub.prefs.vadHangoverMs) }
    var vadHardSplitMs by remember { mutableStateOf(hub.prefs.vadHardSplitMs) }
    var liveInterim by remember { mutableStateOf(hub.prefs.liveInterimEnabled) }
    var stickyAuto by remember { mutableStateOf(hub.prefs.enableStickyAutoLanguage) }
    var repGuard by remember { mutableStateOf(hub.prefs.enableRepetitionGuard) }
    var sanitizer by remember { mutableStateOf(hub.prefs.enableTranscriptSanitizer) }
    var strictVad by remember { mutableStateOf(hub.prefs.enableStrictVadFilter) }

    var outputDeviceId by remember { mutableStateOf(hub.prefs.preferredOutputDeviceId) }
    var inputDeviceId by remember { mutableStateOf(hub.prefs.preferredInputDeviceId) }
    var deviceCatalog by remember { mutableStateOf(AudioDeviceCatalog()) }
    var modelRevision by remember { mutableStateOf(0) }
    var mtModelRevision by remember { mutableStateOf(0) }
    var mediaPathInput by remember { mutableStateOf("") }
    var mediaStatus by remember { mutableStateOf("") }
    var isProcessingMedia by remember { mutableStateOf(false) }
    var mediaOrigText by remember { mutableStateOf("") }
    var mediaTransText by remember { mutableStateOf("") }
    var bannerMessage by remember { mutableStateOf<String?>(null) }
    var langMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(clearLiveSignal) {
        if (clearLiveSignal > 0L) {
            mediaOrigText = ""
            mediaTransText = ""
            mediaStatus = ""
        }
    }

    LaunchedEffect(bannerMessage) {
        if (bannerMessage != null) {
            delay(3_500L)
            bannerMessage = null
        }
    }

    fun refreshDevices() {
        scope.launch {
            deviceCatalog = DesktopAudioCapture.listDevices()
        }
    }

    fun probeLocalLlmServices(autoBindIfEmpty: Boolean = false) {
        scope.launch {
            isProbingLlm = true
            try {
                val report = LocalLlmServiceDetector.discoverAll()
                llmDiscovery = report
                val pref = report.preferredService
                if (pref != null && pref.isOnline && !pref.recommendedModel.isNullOrBlank()) {
                    if (autoBindIfEmpty && localLlmModel.isBlank()) {
                        localLlmEndpoint = pref.chatCompletionsUrl
                        localLlmModel = pref.recommendedModel
                        hub.prefs.localLlmEndpoint = localLlmEndpoint
                        hub.prefs.localLlmModel = localLlmModel
                    }
                }
            } finally {
                isProbingLlm = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshDevices()
        hub.ctranslate2.refreshInstalledPacks()
        hub.marianTranslator.refreshInstalledPacks()
        hub.refreshMemorySnapshot()
        if (hub.prefs.translatorBackend == DesktopTranslatorBackend.LOCAL_LLM) {
            probeLocalLlmServices(autoBindIfEmpty = true)
        }
        // Only load the user's selected ASR model on startup; translators load lazily on demand to save RAM/VRAM.
        val prefVariant = hub.prefs.selectedModelVariant
        if (engineSnap.activeVariant == null && prefVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir)) {
            hub.loadModel(prefVariant, hub.prefs.executionProvider, hub.prefs.numThreads)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Sleek left navigation rail
        Surface(
            modifier = Modifier.width(220.dp).fillMaxHeight(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Cohere Transcribe 2.0",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${DesktopPlatform.currentOs.displayNameZh} • ${DesktopPlatform.osArch}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))

                // Speech ASR Model status pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (engineSnap.activeVariant != null) Color(0x2210B981) else Color(0x22F59E0B),
                    modifier = Modifier.fillMaxWidth().clickable { selectedTab = DesktopTab.SETTINGS }
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = when {
                                engineSnap.isLoading -> strings.statusSpeechLoading
                                engineSnap.activeVariant != null -> strings.statusSpeechReady
                                else -> strings.statusSpeechMissing
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (engineSnap.activeVariant != null) Color(0xFF34D399) else Color(0xFFFBBF24)
                        )
                        Text(
                            text = engineSnap.activeVariant?.displayName(lang)?.substringAfter("2.0 ") ?: strings.tapToDownloadLoad,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Translation engine status pill
                val txReady = when (translatorBackend) {
                    DesktopTranslatorBackend.EMBEDDED_GGUF -> ggufVariant.isDownloaded(customPath = customGgufPath)
                    DesktopTranslatorBackend.CTRANSLATE2 -> installedCt2Packs.isNotEmpty() || customCt2ModelDir.isNotBlank()
                    DesktopTranslatorBackend.MARIAN_MT -> installedMarianPacks.isNotEmpty()
                    DesktopTranslatorBackend.LOCAL_ONNX -> localMtSnap.activeVariant != null
                    DesktopTranslatorBackend.LOCAL_LLM -> localLlmModel.isNotBlank() || llmDiscovery?.anyOnline == true
                    else -> autoTranslate
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (txReady) Color(0x2238BDF8) else Color(0x2294A3B8),
                    modifier = Modifier.fillMaxWidth().clickable { selectedTab = DesktopTab.SETTINGS }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                        val badgeTitle = when {
                            !autoTranslate -> strings.statusAutoTxOff
                            ggufSnap.isStarting -> pickText(lang, "⏳ 啟動 GGUF 引擎…", "⏳ Starting GGUF…", "⏳ GGUF 起動中…", "⏳ GGUF 시작 중…", "⏳ 启动 GGUF 引擎…")
                            localMtSnap.isLoading -> strings.statusLocalMtLoading
                            translatorBackend == DesktopTranslatorBackend.EMBEDDED_GGUF -> {
                                if (ggufSnap.isRunning) {
                                    "● ${ggufSnap.activeBackendLabel}"
                                } else if (ggufVariant.isDownloaded(customPath = customGgufPath)) {
                                    "○ ${ggufVariant.shortBadge(lang)}"
                                } else {
                                    pickText(lang, "尚未下載 ${ggufVariant.shortBadge(lang)}", "Download ${ggufVariant.shortBadge(lang)}", "${ggufVariant.shortBadge(lang)} 未取得", "${ggufVariant.shortBadge(lang)} 미설치", "尚未下载 ${ggufVariant.shortBadge(lang)}")
                                }
                            }
                            translatorBackend == DesktopTranslatorBackend.CTRANSLATE2 -> {
                                when {
                                    ct2Snap.isRunning -> "● ${ct2Snap.loadedPack?.shortBadgeZh ?: "CTranslate2"}"
                                    installedCt2Packs.isNotEmpty() -> pickText(lang, "○ CTranslate2 (${installedCt2Packs.size})", "○ CTranslate2 (${installedCt2Packs.size})", "○ CTranslate2 (${installedCt2Packs.size})", "○ CTranslate2 (${installedCt2Packs.size})", "○ CTranslate2 (${installedCt2Packs.size})")
                                    else -> pickText(lang, "尚未下載 CT2 模型", "Download CT2 model", "CT2 モデル未取得", "CT2 모델 미설치", "尚未下载 CT2 模型")
                                }
                            }
                            translatorBackend == DesktopTranslatorBackend.MARIAN_MT ->
                                if (installedMarianPacks.isNotEmpty()) strings.statusMarianPacks(installedMarianPacks.size) else strings.statusNeedMarian
                            translatorBackend == DesktopTranslatorBackend.LOCAL_ONNX ->
                                if (localMtSnap.activeVariant != null) "● ${localMtSnap.activeVariant!!.shortBadge(lang)}" else strings.statusNeedNllb
                            translatorBackend == DesktopTranslatorBackend.LOCAL_LLM ->
                                if (localLlmModel.isNotBlank()) "● Qwen LLM ($localLlmModel)" else "● Qwen LLM"
                            else -> "● ${translatorBackend.shortBadge(lang)}"
                        }
                        Text(
                            text = badgeTitle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (txReady) Color(0xFF7DD3FC) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                NavItem(DesktopTab.LIVE, selectedTab == DesktopTab.LIVE, Icons.Rounded.Subtitles, strings) {
                    selectedTab = DesktopTab.LIVE
                }
                NavItem(DesktopTab.HISTORY, selectedTab == DesktopTab.HISTORY, Icons.Rounded.History, strings) {
                    selectedTab = DesktopTab.HISTORY
                }
                NavItem(DesktopTab.SETTINGS, selectedTab == DesktopTab.SETTINGS, Icons.Rounded.Settings, strings) {
                    selectedTab = DesktopTab.SETTINGS
                }

                Spacer(Modifier.weight(1f))

                // Re-open Beginner Onboarding Wizard button
                TextButton(
                    onClick = {
                        onboardingDismissed = false
                        hub.prefs.onboardingDismissed = false
                        selectedTab = DesktopTab.LIVE
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.HelpOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        pickText(lang, "新手指引", "Quick Guide", "初心者ガイド", "초보자 가이드", "新手指引"),
                        fontSize = 11.5.sp
                    )
                }

                // Compact Memory & VRAM release pill
                val hasLoadedAny = memorySnap.asrLoadedLabel.isNotBlank() || memorySnap.translatorLoadedLabel.isNotBlank()
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = if (hasLoadedAny) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (hasLoadedAny) {
                                    pickText(lang, "已載入模型", "Models loaded", "読込済み", "로드됨", "已加载模型")
                                } else {
                                    pickText(lang, "待命釋放", "Memory free", "待機中", "대기 중", "待命释放")
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasLoadedAny) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "JVM ${memorySnap.heapUsedMb} MB",
                                fontSize = 9.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (hasLoadedAny) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        hub.releaseAllUnusedMemory(includeAsr = true)
                                        bannerMessage = pickText(lang, "已釋放記憶體與顯存", "Released RAM & VRAM", "メモリを解放しました", "메모리 해제됨", "已释放内存与显存")
                                    }
                                },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(pickText(lang, "釋放", "Free", "解放", "해제", "释放"), fontSize = 10.sp, color = Color(0xFFFBBF24))
                            }
                        }
                    }
                }

                if (overlayClickThrough) {
                    Button(
                        onClick = { onOverlayClickThroughChanged(false) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFF59E0B),
                            contentColor = Color(0xFF0B1220)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.overlayUnlockClickThrough, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // Compact instant language switcher
                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().clickable { langMenuExpanded = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                            Text(
                                text = uiLanguage.nativeName,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    DropdownMenu(expanded = langMenuExpanded, onDismissRequest = { langMenuExpanded = false }) {
                        AppUiLanguage.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (uiLanguage == option) "✓ ${option.nativeName}" else option.nativeName,
                                        fontSize = 13.sp
                                    )
                                },
                                onClick = {
                                    langMenuExpanded = false
                                    hub.setUiLanguage(option)
                                }
                            )
                        }
                    }
                }

                Text(
                    text = "${strings.dataPathLabel}\n${DesktopPlatform.appDataDir.name}",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable {
                        copyToClipboard(DesktopPlatform.appDataDir.absolutePath)
                        bannerMessage = strings.copiedDataDir
                    }
                )
            }
        }

        // Main workspace
        Column(modifier = Modifier.weight(1f).fillMaxHeight().padding(20.dp)) {
            AnimatedVisibility(visible = bannerMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = bannerMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { bannerMessage = null }) { Text(strings.close) }
                    }
                }
            }

            when (selectedTab) {
                DesktopTab.LIVE -> LiveAndTranscribePane(
                    activeInputMode = activeInputMode,
                    onInputModeSelected = { activeInputMode = it },
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    onSourceLangSelected = {
                        sourceLang = it
                        hub.prefs.sourceLanguage = it
                    },
                    onTargetLangSelected = {
                        targetLang = it
                        hub.prefs.targetLanguage = it
                    },
                    onSwapLanguages = {
                        val oldSrc = sourceLang
                        val oldTgt = targetLang
                        sourceLang = oldTgt.toCohereLanguage()
                        hub.prefs.sourceLanguage = sourceLang
                        if (oldSrc != CohereLanguage.AUTO) {
                            targetLang = TargetLanguage.fromCode(
                                if (oldSrc == CohereLanguage.ZH) TargetLanguage.ZH_TW.code else oldSrc.code
                            )
                            hub.prefs.targetLanguage = targetLang
                        }
                    },
                    deviceCatalog = deviceCatalog,
                    outputDeviceId = outputDeviceId,
                    inputDeviceId = inputDeviceId,
                    onOutputDeviceSelected = {
                        outputDeviceId = it
                        hub.prefs.preferredOutputDeviceId = it
                    },
                    onInputDeviceSelected = {
                        inputDeviceId = it
                        hub.prefs.preferredInputDeviceId = it
                    },
                    onRefreshDevices = ::refreshDevices,
                    liveState = liveState,
                    hasActiveModel = engineSnap.activeVariant != null ||
                        remember(modelRevision, customModelDir, engineSnap.activeVariant) {
                            hub.prefs.selectedModelVariant.isDownloaded(customDirOverride = customModelDir)
                        },
                    needsMarianPack = autoTranslate && translatorBackend == DesktopTranslatorBackend.MARIAN_MT && installedMarianPacks.isEmpty(),
                    opusInstalledCount = Ct2ModelPack.opusQuickPacks.count { it in installedCt2Packs },
                    opusTotalCount = Ct2ModelPack.opusQuickPacks.size,
                    ct2BatchDownload = ct2BatchDownload,
                    onDownloadAllOpusPacks = {
                        scope.launch {
                            val res = hub.ctranslate2.downloadAllOpusPacks()
                            bannerMessage = res.fold(
                                onSuccess = { count -> "✓ OPUS-MT ($count/${Ct2ModelPack.opusQuickPacks.size})" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelAllOpusDownloads = { hub.ctranslate2.cancelAllOpusDownloads() },
                    onboardingDismissed = onboardingDismissed,
                    onDismissOnboarding = {
                        onboardingDismissed = true
                        hub.prefs.onboardingDismissed = true
                    },
                    noHistoryMode = noHistoryMode,
                    onNoHistoryModeChanged = { enabled ->
                        hub.setNoHistoryMode(enabled)
                        bannerMessage = if (enabled) {
                            pickText(lang, "已開啟無紀錄翻譯（不會寫入紀錄與匯出）", "No-History mode ON (nothing saved to history)", "履歴オフモードを有効化", "기록 안 함 모드 켜짐", "已开启无记录翻译（不会写入记录与导出）")
                        } else {
                            pickText(lang, "已關閉無紀錄翻譯（恢復正常儲存）", "No-History mode OFF (saving enabled)", "履歴オフモードを無効化", "기록 안 함 모드 꺼짐", "已关闭无记录翻译（恢复正常保存）")
                        }
                    },
                    activeEngineLabel = DesktopModelGuideCatalog.engineGuide(
                        DesktopGuideEngineId.fromActive(translatorBackend, ct2PreferredMode, ggufVariant, customGgufPath),
                        lang
                    ).title,
                    translatorSetupHint = if (!autoTranslate) {
                        null
                    } else when (translatorBackend) {
                        DesktopTranslatorBackend.EMBEDDED_GGUF -> {
                            val ready = remember(ggufRevision, ggufVariant, customGgufPath) {
                                ggufVariant.isDownloaded(customPath = customGgufPath)
                            }
                            if (ready) null else pickText(
                                lang,
                                "尚未下載離線翻譯模型（${ggufVariant.shortBadge(lang)}）。可前往設定下載（暫時將自動使用 Google 線上直譯備援）。",
                                "Offline translator (${ggufVariant.shortBadge(lang)}) not downloaded yet. Download in Settings (falls back to Google Direct for now).",
                                "オフライン翻訳モデル（${ggufVariant.shortBadge(lang)}）が未ダウンロードです。設定で取得できます。",
                                "오프라인 번역 모델(${ggufVariant.shortBadge(lang)})이 아직 다운로드되지 않았습니다.",
                                "尚未下载离线翻译模型（${ggufVariant.shortBadge(lang)}）。可前往设置下载。"
                            )
                        }
                        DesktopTranslatorBackend.CTRANSLATE2 -> {
                            val opusCount = Ct2ModelPack.opusQuickPacks.count { it in installedCt2Packs }
                            when {
                                customCt2ModelDir.isNotBlank() -> null
                                ct2PreferredMode == "m2m100" && Ct2ModelPack.M2M100_418M in installedCt2Packs -> null
                                ct2PreferredMode == "opus_mt" && opusCount == Ct2ModelPack.opusQuickPacks.size -> null
                                ct2PreferredMode == "opus_mt" -> pickText(
                                    lang,
                                    "OPUS-MT 預設極速離線包尚未全裝（目前 $opusCount / ${Ct2ModelPack.opusQuickPacks.size}），建議點擊「一鍵全裝」覆蓋全部主流語系！",
                                    "OPUS-MT full bundle incomplete ($opusCount / ${Ct2ModelPack.opusQuickPacks.size}). Click One-Click Install All for full offline coverage!",
                                    "OPUS-MT 全パック未完了（$opusCount / ${Ct2ModelPack.opusQuickPacks.size}）。一括導入を推奨します。",
                                    "OPUS-MT 전체 팩 미완료 ($opusCount / ${Ct2ModelPack.opusQuickPacks.size}). 일괄 설치를 권장합니다!",
                                    "OPUS-MT 默认极速离线包尚未全装（目前 $opusCount / ${Ct2ModelPack.opusQuickPacks.size}），建议点击「一键全装」！"
                                )
                                installedCt2Packs.isNotEmpty() -> null
                                else -> pickText(
                                    lang,
                                    "尚未下載 CTranslate2 語言包，建議一鍵全裝 OPUS-MT 16 組語言包（暫時將自動使用 Google 直譯備援）。",
                                    "No CTranslate2 pack installed yet. Install the 16-pack OPUS-MT bundle (falls back to Google Direct for now).",
                                    "CTranslate2 パック未導入。OPUS-MT 全 16 パック導入を推奨します。",
                                    "CTranslate2 팩 미설치. OPUS-MT 16개 일괄 설치를 권장합니다.",
                                    "尚未下载 CTranslate2 语言包，建议一键全装 OPUS-MT 16 组语言包。"
                                )
                            }
                        }
                        else -> null
                    },
                    onGoToModels = { selectedTab = DesktopTab.SETTINGS },
                    onClearFeed = { hub.clearLiveDisplayOnly() },
                    onClearMediaDisplay = {
                        mediaOrigText = ""
                        mediaTransText = ""
                        mediaStatus = ""
                    },
                    onStartOrStopLive = {
                        if (liveState.isRunning) {
                            liveController.stop()
                        } else {
                            val capSource = if (activeInputMode == InputMode.MICROPHONE) {
                                LiveCaptureSource.MICROPHONE
                            } else {
                                LiveCaptureSource.SYSTEM_PLAYBACK
                            }
                            liveController.start(capSource)
                        }
                    },
                    onTogglePause = { liveController.togglePause() },
                    onSwitchToMic = { liveController.switchToMicrophone() },
                    mediaPathInput = mediaPathInput,
                    onMediaPathChanged = { mediaPathInput = it },
                    mediaStatus = mediaStatus,
                    isProcessingMedia = isProcessingMedia,
                    mediaOrigText = mediaOrigText,
                    mediaTransText = mediaTransText,
                    onPickAndTranscribeMedia = { path ->
                        val targetFile = File(path.trim())
                        if (!targetFile.isFile) {
                            bannerMessage = strings.fileNotFound(path.trim())
                            return@LiveAndTranscribePane
                        }
                        if (hub.engine == null && !hub.prefs.selectedModelVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir)) {
                            selectedTab = DesktopTab.SETTINGS
                            bannerMessage = strings.pleaseLoadModelFirst
                            return@LiveAndTranscribePane
                        }
                        scope.launch {
                            isProcessingMedia = true
                            mediaOrigText = ""
                            mediaTransText = ""
                            mediaStatus = if (hub.engine == null) strings.statusSpeechLoading else strings.decodingAudio(targetFile.name)
                            val t0 = System.nanoTime()
                            try {
                                if (hub.engine == null) {
                                    hub.ensureAsrModelLoaded().getOrThrow()
                                }
                                mediaStatus = strings.decodingAudio(targetFile.name)
                                val decoded = DesktopMediaDecoder.decodeFile(targetFile)
                                val decodeMs = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                                mediaStatus = strings.recognizingWithBackend(decoded.backendLabel)
                                val res = hub.transcribeAndTranslateDirect(
                                    samples = decoded.samples,
                                    sourceLanguage = sourceLang,
                                    translationSourceLanguage = sourceLang,
                                    targetLanguage = targetLang,
                                    transcriptMode = transcriptMode,
                                    autoTranslate = autoTranslate,
                                    convertTraditional = convertTw,
                                    onPartialText = { partial -> mediaOrigText = partial }
                                )
                                if (res != null) {
                                    val totalMs = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                                    mediaOrigText = res.displayTranscript
                                    mediaTransText = res.translatedText
                                    mediaStatus = res.translationError
                                        ?: strings.doneTotalRtf(LatencyFormatter.formatMs(totalMs), LatencyFormatter.formatRtf(res.asrResult.rtf))
                                    val m = LatencyMeasurement(
                                        inputMode = InputMode.MEDIA_FILE,
                                        sourceLabel = targetFile.name,
                                        audioDurationSec = res.asrResult.audioDurationSec,
                                        captureOrDecodeLatencyMs = decodeMs,
                                        featureLatencyMs = res.asrResult.featureTimeMs,
                                        encoderLatencyMs = res.asrResult.encoderTimeMs,
                                        firstTokenLatencyMs = res.asrResult.firstTokenLatencyMs,
                                        asrLatencyMs = res.asrResult.inferenceTimeMs,
                                        translateLatencyMs = res.translateLatencyMs,
                                        totalLatencyMs = totalMs,
                                        rtf = res.asrResult.rtf,
                                        chunkCount = res.asrResult.chunkCount,
                                        tokenCount = res.asrResult.tokenCount
                                    )
                                    hub.appendHistoryAndRecordStats(
                                        DesktopHistoryItem(
                                            sourceLangCode = res.detectedSourceCode,
                                            targetLangCode = targetLang.code,
                                            transcriptText = res.displayTranscript,
                                            translatedText = res.translatedText,
                                            audioDurationSec = res.asrResult.audioDurationSec,
                                            inferenceTimeMs = res.asrResult.inferenceTimeMs,
                                            rtf = res.asrResult.rtf,
                                            backendLabel = res.backendLabel,
                                            inputModeId = InputMode.MEDIA_FILE.id,
                                            sourceLabel = targetFile.name,
                                            decodeLatencyMs = decodeMs,
                                            firstTokenLatencyMs = res.asrResult.firstTokenLatencyMs,
                                            translateLatencyMs = res.translateLatencyMs,
                                            totalLatencyMs = totalMs
                                        ),
                                        m
                                    )
                                }
                            } catch (e: Exception) {
                                mediaStatus = strings.processFailed(e.message)
                            } finally {
                                isProcessingMedia = false
                            }
                        }
                    },
                    sysStats = sysStats,
                    micStats = micStats,
                    mediaStats = mediaStats,
                    onResetStats = { hub.resetLatencyStats() },
                    onCopyNotice = { bannerMessage = it }
                )

                DesktopTab.HISTORY -> HistoryAndExportPane(
                    history = history,
                    onCopy = { text ->
                        copyToClipboard(text)
                        bannerMessage = strings.copiedToClipboard
                    },
                    onDelete = { hub.deleteHistoryItem(it) },
                    onClearCategory = { mode ->
                        hub.clearHistoryByCategory(mode)
                        bannerMessage = pickText(
                            lang,
                            "已清除「${mode.shortLabel(lang)}」類別紀錄",
                            "Cleared ${mode.shortLabel(lang)} records",
                            "「${mode.shortLabel(lang)}」履歴を削除しました",
                            "${mode.shortLabel(lang)} 기록 삭제됨",
                            "已清除「${mode.shortLabel(lang)}」类别记录"
                        )
                    },
                    onClearAll = {
                        hub.clearHistoryAllIncludingLive()
                        mediaOrigText = ""
                        mediaTransText = ""
                        mediaStatus = ""
                        bannerMessage = pickText(
                            lang,
                            "已全部清除（涵蓋即時轉錄與紀錄頁面）",
                            "Cleared all data (both Live and History tabs)",
                            "ライブ画面と履歴のデータをすべて削除しました",
                            "실시간 및 기록 데이터를 모두 삭제했습니다",
                            "已全部清除（涵盖实时转录与记录页面）"
                        )
                    },
                    onExport = { itemsToExport, isSrt ->
                        val ext = if (isSrt) "srt" else "txt"
                        val content = if (isSrt) {
                            DesktopHistoryRepository.exportToSrt(itemsToExport, includeOriginal = true)
                        } else {
                            DesktopHistoryRepository.exportToTxt(itemsToExport)
                        }
                        if (content.isBlank()) {
                            bannerMessage = strings.noExportRecords
                        } else {
                            val saved = saveTextFileDialog(strings.dialogExportSubtitle, "cohere-subtitles.$ext", content)
                            if (saved != null) {
                                bannerMessage = strings.exportedTo(saved.absolutePath)
                            }
                        }
                    }
                )

                DesktopTab.SETTINGS -> ModelsAndSettingsPane(
                    uiLanguage = uiLanguage,
                    onUiLanguageSelected = { hub.setUiLanguage(it) },
                    memorySnap = memorySnap,
                    autoUnloadIdleMinutes = autoUnloadIdleMinutes,
                    onAutoUnloadIdleMinutesChanged = { mins ->
                        autoUnloadIdleMinutes = mins
                        hub.prefs.autoUnloadIdleMinutes = mins
                    },
                    onReleaseAllMemory = {
                        scope.launch {
                            hub.releaseAllUnusedMemory(includeAsr = true)
                            bannerMessage = pickText(lang, "已立即釋放未使用的記憶體與顯存", "Released unused RAM & VRAM", "未使用のメモリと VRAM を解放しました", "미사용 메모리 및 VRAM을 해제했습니다", "已立即释放未使用的内存与显存")
                        }
                    },
                    ggufVariant = ggufVariant,
                    customGgufPath = customGgufPath,
                    ggufUseGpu = ggufUseGpu,
                    ggufSnap = ggufSnap,
                    ggufDownloads = ggufDownloads,
                    ggufRevision = ggufRevision,
                    onToggleAutoGpu = { enableGpu ->
                        ggufUseGpu = enableGpu
                        hub.prefs.ggufUseGpu = enableGpu
                        val nextEp = if (enableGpu) DesktopExecutionProvider.GPU_AUTO else DesktopExecutionProvider.CPU
                        epMode = nextEp
                        hub.prefs.executionProvider = nextEp
                        scope.launch {
                            if (hub.embeddedGguf.isRunning) {
                                hub.embeddedGguf.unload()
                            }
                            val active = engineSnap.activeVariant
                            if (active != null) {
                                val res = hub.loadModel(active, nextEp, numThreads)
                                bannerMessage = res.fold(
                                    onSuccess = { (eng, notice) -> notice ?: "✓ ${eng.metadata.providerLabel}" },
                                    onFailure = { it.message ?: strings.processFailed("") }
                                )
                            } else {
                                bannerMessage = if (enableGpu) {
                                    pickText(lang, "已開啟自動 GPU 加速", "Auto GPU acceleration enabled", "自動 GPU 加速を有効化", "자동 GPU 가속 켜짐", "已开启自动 GPU 加速")
                                } else {
                                    pickText(lang, "已切換為僅 CPU 模式", "Switched to CPU-only mode", "CPU のみモードに切替", "CPU 전용 모드로 전환됨", "已切换为仅 CPU 模式")
                                }
                            }
                        }
                    },
                    onSelectGgufVariant = { variant ->
                        ggufVariant = variant
                        scope.launch {
                            hub.selectGgufVariant(variant)
                            hub.selectTranslatorBackend(DesktopTranslatorBackend.EMBEDDED_GGUF)
                            translatorBackend = DesktopTranslatorBackend.EMBEDDED_GGUF
                            translationTestStatus = null
                        }
                    },
                    onPickCustomGgufFile = {
                        pickFileDialog(pickText(lang, "選擇本機 .gguf 翻譯模型", "Select local .gguf translation model", ".gguf モデルファイルを選択", "로컬 .gguf 파일 선택", "选择本地 .gguf 翻译模型"))?.let { f ->
                            if (f.name.endsWith(".gguf", ignoreCase = true)) {
                                customGgufPath = f.absolutePath
                                hub.prefs.customGgufModelPath = f.absolutePath
                                ggufVariant = EmbeddedGgufModelVariant.CUSTOM_GGUF
                                hub.prefs.selectedGgufModelVariant = EmbeddedGgufModelVariant.CUSTOM_GGUF
                                ggufRevision++
                                scope.launch {
                                    hub.selectGgufVariant(EmbeddedGgufModelVariant.CUSTOM_GGUF)
                                    hub.selectTranslatorBackend(DesktopTranslatorBackend.EMBEDDED_GGUF)
                                    translatorBackend = DesktopTranslatorBackend.EMBEDDED_GGUF
                                }
                            } else {
                                bannerMessage = pickText(lang, "請選擇 .gguf 檔案", "Please select a .gguf file", ".gguf ファイルを選択してください", ".gguf 파일을 선택하세요", "请选择 .gguf 文件")
                            }
                        }
                    },
                    onDownloadGguf = { variant ->
                        scope.launch {
                            val res = hub.embeddedGguf.downloadVariant(variant)
                            ggufRevision++
                            bannerMessage = res.fold(
                                onSuccess = {
                                    ggufVariant = variant
                                    hub.selectGgufVariant(variant)
                                    "✓ ${variant.shortBadge(lang)}"
                                },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelGguf = { hub.embeddedGguf.cancelDownload(it) },
                    onDeleteGguf = { variant ->
                        scope.launch {
                            hub.embeddedGguf.deleteVariantFiles(variant)
                            ggufRevision++
                            hub.refreshMemorySnapshot()
                            bannerMessage = "${strings.delete}: ${variant.shortBadge(lang)}"
                        }
                    },
                    onUnloadGguf = {
                        scope.launch {
                            hub.embeddedGguf.unload()
                            hub.refreshMemorySnapshot()
                            bannerMessage = strings.unload
                        }
                    },
                    ct2PreferredMode = ct2PreferredMode,
                    onCt2PreferredModeChanged = { mode ->
                        ct2PreferredMode = mode
                        hub.prefs.ct2PreferredMode = mode
                    },
                    customCt2ModelDir = customCt2ModelDir,
                    onPickCustomCt2Dir = {
                        pickDirectoryDialog(strings.dialogPickModelDir)?.let { dir ->
                            customCt2ModelDir = dir.absolutePath
                            hub.prefs.customCt2ModelDir = dir.absolutePath
                            scope.launch {
                                hub.selectTranslatorBackend(DesktopTranslatorBackend.CTRANSLATE2)
                                translatorBackend = DesktopTranslatorBackend.CTRANSLATE2
                            }
                        }
                    },
                    ct2Snap = ct2Snap,
                    installedCt2Packs = installedCt2Packs,
                    ct2Downloads = ct2Downloads,
                    ct2BatchDownload = ct2BatchDownload,
                    onDownloadAllOpusPacks = {
                        scope.launch {
                            val res = hub.ctranslate2.downloadAllOpusPacks()
                            bannerMessage = res.fold(
                                onSuccess = { count -> "✓ OPUS-MT ($count/${Ct2ModelPack.opusQuickPacks.size})" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelAllOpusDownloads = { hub.ctranslate2.cancelAllOpusDownloads() },
                    onDeleteAllOpusPacks = {
                        scope.launch {
                            val removed = hub.ctranslate2.deleteAllOpusPacks()
                            hub.refreshMemorySnapshot()
                            bannerMessage = "${strings.remove}: OPUS-MT ($removed)"
                        }
                    },
                    marianBatchDownload = marianBatchDownload,
                    onDownloadAllMarianPacks = {
                        scope.launch {
                            val res = hub.marianTranslator.downloadAllPacks()
                            bannerMessage = res.fold(
                                onSuccess = { count -> "✓ MarianMT ($count/${MarianModelPack.entries.size})" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelAllMarianDownloads = { hub.marianTranslator.cancelAllDownloads() },
                    onDeleteAllMarianPacks = {
                        scope.launch {
                            val removed = hub.marianTranslator.deleteAllPacks()
                            hub.refreshMemorySnapshot()
                            bannerMessage = "${strings.remove}: MarianMT ($removed)"
                        }
                    },
                    benchmarkReport = benchmarkReport,
                    isBenchmarkRunning = isBenchmarkRunning,
                    onRunBenchmark = {
                        scope.launch {
                            val report = hub.runTranslationBenchmark(targetLang)
                            bannerMessage = report.recommendationReason
                        }
                    },
                    onApplyBenchmarkRecommendation = { recId ->
                        scope.launch {
                            hub.applyBenchmarkRecommendation(recId)
                            translatorBackend = hub.prefs.translatorBackend
                            ct2PreferredMode = hub.prefs.ct2PreferredMode
                            ggufVariant = hub.prefs.selectedGgufModelVariant
                            bannerMessage = "✓ ${DesktopModelGuideCatalog.engineGuide(recId, lang).title}"
                        }
                    },
                    onDownloadCt2Pack = { pack ->
                        scope.launch {
                            val res = hub.ctranslate2.downloadPack(pack)
                            bannerMessage = res.fold(
                                onSuccess = { "✓ ${pack.shortBadgeZh}" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelCt2Download = { hub.ctranslate2.cancelDownload(it) },
                    onDeleteCt2Pack = { pack ->
                        scope.launch {
                            hub.ctranslate2.deletePack(pack)
                            hub.refreshMemorySnapshot()
                            bannerMessage = "${strings.remove}: ${pack.shortBadgeZh}"
                        }
                    },
                    onUnloadCt2 = {
                        scope.launch {
                            hub.ctranslate2.unload()
                            hub.refreshMemorySnapshot()
                            bannerMessage = strings.unload
                        }
                    },
                    modelRevision = modelRevision,
                    engineActive = engineSnap.activeVariant,
                    engineProviderLabel = engineSnap.activeProviderLabel,
                    isLoadingEngine = engineSnap.isLoading,
                    engineLoadError = engineSnap.loadError,
                    downloads = downloads,
                    customModelDir = customModelDir,
                    onPickCustomModelDir = {
                        pickDirectoryDialog(strings.dialogPickModelDir)?.let { dir ->
                            customModelDir = dir.absolutePath
                            hub.prefs.customModelDir = dir.absolutePath
                            modelRevision++
                        }
                    },
                    onDownloadModel = { variant ->
                        scope.launch {
                            val res = hub.downloadManager.downloadVariant(variant)
                            modelRevision++
                            bannerMessage = res.fold(
                                onSuccess = { "✓ ${variant.displayName(lang)}" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelDownload = { hub.downloadManager.cancelDownload(it) },
                    onDeleteModel = { variant ->
                        hub.downloadManager.deleteVariantFiles(variant)
                        modelRevision++
                        bannerMessage = "${strings.delete}: ${variant.displayName(lang)}"
                    },
                    onLoadModel = { variant ->
                        scope.launch {
                            val res = hub.loadModel(variant, epMode, numThreads)
                            bannerMessage = res.fold(
                                onSuccess = { (_, notice) -> notice ?: "✓ ${variant.displayName(lang)}" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onUnloadModel = {
                        scope.launch {
                            hub.unloadModel()
                            bannerMessage = strings.unload
                        }
                    },
                    epMode = epMode,
                    onEpModeChanged = {
                        epMode = it
                        hub.prefs.executionProvider = it
                    },
                    detectedGpus = detectedGpus,
                    systemCudaInfo = systemCudaInfo,
                    preferredGpuAdapterKey = preferredGpuAdapterKey,
                    onPreferredGpuAdapterChanged = { key ->
                        preferredGpuAdapterKey = key
                        hub.prefs.preferredGpuAdapterKey = key
                    },
                    onRefreshGpus = {
                        hub.refreshGpuHardware()
                    },
                    onReloadActiveModel = {
                        val active = engineSnap.activeVariant
                        if (active != null) {
                            scope.launch {
                                val res = hub.loadModel(active, epMode, numThreads)
                                bannerMessage = res.fold(
                                    onSuccess = { (eng, notice) -> notice ?: "✓ ${eng.metadata.providerLabel}" },
                                    onFailure = { it.message ?: strings.processFailed("") }
                                )
                            }
                        }
                    },
                    gpuPluginDownloads = gpuPluginDownloads,
                    gpuPluginRevision = gpuPluginRevision,
                    onDownloadGpuPlugin = { pack ->
                        scope.launch {
                            val res = hub.gpuPluginDownloadManager.downloadAndInstall(pack)
                            gpuPluginRevision++
                            bannerMessage = res.fold(
                                onSuccess = { "✓ ${pack.id}" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelGpuPlugin = { hub.gpuPluginDownloadManager.cancelDownload(it) },
                    onDeleteGpuPlugin = { pack ->
                        hub.gpuPluginDownloadManager.deletePlugin(pack)
                        gpuPluginRevision++
                        bannerMessage = "${strings.remove}: ${pack.id}"
                    },
                    numThreads = numThreads,
                    onThreadsChanged = {
                        numThreads = it
                        hub.prefs.numThreads = it
                    },
                    transcriptMode = transcriptMode,
                    onTranscriptModeChanged = {
                        transcriptMode = it
                        hub.prefs.transcriptMode = it
                    },
                    autoTranslate = autoTranslate,
                    onAutoTranslateChanged = {
                        autoTranslate = it
                        hub.prefs.autoTranslate = it
                    },
                    convertTw = convertTw,
                    onConvertTwChanged = {
                        convertTw = it
                        hub.prefs.convertChineseToTraditional = it
                    },
                    translatorBackend = translatorBackend,
                    onTranslatorBackendChanged = {
                        translatorBackend = it
                        translationTestStatus = null
                        scope.launch {
                            hub.selectTranslatorBackend(it)
                            if (it == DesktopTranslatorBackend.LOCAL_LLM) {
                                probeLocalLlmServices(autoBindIfEmpty = true)
                            } else if (it == DesktopTranslatorBackend.MARIAN_MT) {
                                hub.marianTranslator.warmUp(sourceLang, targetLang, numThreads)
                            }
                        }
                    },
                    installedMarianPacks = installedMarianPacks,
                    marianDownloads = marianDownloads,
                    onDownloadMarianPack = { pack ->
                        scope.launch {
                            val res = hub.marianTranslator.downloadPack(pack)
                            bannerMessage = res.fold(
                                onSuccess = { "✓ ${pack.displayName(lang)}" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelMarianDownload = { hub.marianTranslator.cancelDownload(it) },
                    onDeleteMarianPack = { pack ->
                        scope.launch {
                            hub.marianTranslator.deletePack(pack)
                            bannerMessage = "${strings.remove}: ${pack.shortBadge(lang)}"
                        }
                    },
                    mtModelRevision = mtModelRevision,
                    mtActive = localMtSnap.activeVariant,
                    mtProviderLabel = localMtSnap.activeLabel,
                    isLoadingMt = localMtSnap.isLoading,
                    mtLoadError = localMtSnap.loadError,
                    mtDownloads = mtDownloads,
                    customMtModelDir = customMtModelDir,
                    onPickCustomMtModelDir = {
                        pickDirectoryDialog(strings.dialogPickModelDir)?.let { dir ->
                            customMtModelDir = dir.absolutePath
                            hub.prefs.customTranslationModelDir = dir.absolutePath
                            mtModelRevision++
                        }
                    },
                    onDownloadMtModel = { variant ->
                        scope.launch {
                            val res = hub.translationDownloadManager.downloadVariant(variant)
                            mtModelRevision++
                            res.fold(
                                onSuccess = {
                                    bannerMessage = "✓ ${variant.displayName(lang)} — ${strings.loading}"
                                    val loadRes = hub.loadTranslationModel(variant, numThreads)
                                    bannerMessage = loadRes.fold(
                                        onSuccess = { "✓ ${variant.displayName(lang)}" },
                                        onFailure = { it.message ?: strings.processFailed("") }
                                    )
                                },
                                onFailure = { bannerMessage = it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onCancelMtDownload = { hub.translationDownloadManager.cancelDownload(it) },
                    onDeleteMtModel = { variant ->
                        scope.launch {
                            if (localMtSnap.activeVariant == variant) {
                                hub.unloadTranslationModel()
                            }
                            hub.translationDownloadManager.deleteVariantFiles(variant)
                            mtModelRevision++
                            bannerMessage = "${strings.delete}: ${variant.displayName(lang)}"
                        }
                    },
                    onLoadMtModel = { variant ->
                        scope.launch {
                            val res = hub.loadTranslationModel(variant, numThreads)
                            bannerMessage = res.fold(
                                onSuccess = { "✓ ${variant.displayName(lang)}" },
                                onFailure = { it.message ?: strings.processFailed("") }
                            )
                        }
                    },
                    onUnloadMtModel = {
                        scope.launch {
                            hub.unloadTranslationModel()
                            bannerMessage = strings.unload
                        }
                    },
                    localLlmEndpoint = localLlmEndpoint,
                    onLocalLlmEndpointChanged = {
                        localLlmEndpoint = it
                        hub.prefs.localLlmEndpoint = it
                    },
                    localLlmModel = localLlmModel,
                    onLocalLlmModelChanged = {
                        localLlmModel = it
                        hub.prefs.localLlmModel = it
                    },
                    llmDiscovery = llmDiscovery,
                    isProbingLlm = isProbingLlm,
                    onProbeLocalLlm = { probeLocalLlmServices(autoBindIfEmpty = true) },
                    isTestingTranslation = isTestingTranslation,
                    translationTestStatus = translationTestStatus,
                    onTestTranslation = {
                        scope.launch {
                            isTestingTranslation = true
                            translationTestStatus = strings.testingTranslation
                            val sampleSrc = if (targetLang == TargetLanguage.EN) CohereLanguage.ZH else CohereLanguage.EN
                            val sampleText = if (targetLang == TargetLanguage.EN) {
                                "今天天氣很好，即時本機翻譯測試成功。"
                            } else {
                                "Hello, how are you today? Real-time local translation is ready."
                            }
                            val t0 = System.nanoTime()
                            try {
                                val out = hub.translateText(
                                    text = sampleText,
                                    sourceLanguage = sampleSrc,
                                    targetLanguage = targetLang,
                                    bypassOnlineCooldown = true
                                )
                                val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                                translationTestStatus = "✓ ${LatencyFormatter.formatMs(ms)} • ${out.usedBackendLabel}: ${out.translatedText}"
                            } catch (e: Exception) {
                                translationTestStatus = "✗ ${e.message}"
                            } finally {
                                isTestingTranslation = false
                            }
                        }
                    },
                    apiEndpoint = apiEndpoint,
                    onApiEndpointChanged = {
                        apiEndpoint = it
                        hub.prefs.apiEndpoint = it
                    },
                    apiKey = apiKey,
                    onApiKeyChanged = {
                        apiKey = it
                        hub.prefs.apiKey = it
                    },
                    apiModel = apiModel,
                    onApiModelChanged = {
                        apiModel = it
                        hub.prefs.apiModel = it
                    },
                    vadThreshold = vadThreshold,
                    onVadThresholdChanged = {
                        vadThreshold = it
                        hub.prefs.vadThreshold = it
                    },
                    vadHangoverMs = vadHangoverMs,
                    onVadHangoverChanged = {
                        vadHangoverMs = it
                        hub.prefs.vadHangoverMs = it
                    },
                    vadHardSplitMs = vadHardSplitMs,
                    onVadHardSplitChanged = {
                        vadHardSplitMs = it
                        hub.prefs.vadHardSplitMs = it
                    },
                    liveInterim = liveInterim,
                    onLiveInterimChanged = {
                        liveInterim = it
                        hub.prefs.liveInterimEnabled = it
                    },
                    stickyAuto = stickyAuto,
                    onStickyAutoChanged = {
                        stickyAuto = it
                        hub.prefs.enableStickyAutoLanguage = it
                    },
                    repGuard = repGuard,
                    onRepGuardChanged = {
                        repGuard = it
                        hub.prefs.enableRepetitionGuard = it
                    },
                    sanitizer = sanitizer,
                    onSanitizerChanged = {
                        sanitizer = it
                        hub.prefs.enableTranscriptSanitizer = it
                    },
                    strictVad = strictVad,
                    onStrictVadChanged = {
                        strictVad = it
                        hub.prefs.enableStrictVadFilter = it
                    },
                    overlayShowOriginal = overlayShowOriginal,
                    onOverlayShowOriginalChanged = onOverlayShowOriginalChanged,
                    overlayClickThrough = overlayClickThrough,
                    onOverlayClickThroughChanged = onOverlayClickThroughChanged,
                    overlayFontSizeSp = overlayFontSizeSp,
                    overlayWidthPreset = overlayWidthPreset,
                    onOverlayWidthPresetChanged = onOverlayWidthPresetChanged,
                    onResetOverlayPosition = {
                        onResetOverlayPosition()
                        bannerMessage = strings.overlayPositionResetNotice
                    }
                )
            }
        }
    }
}

@Composable
private fun NavItem(
    tab: DesktopTab,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    strings: AppStrings,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                tab.label(strings),
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveAndTranscribePane(
    activeInputMode: InputMode,
    onInputModeSelected: (InputMode) -> Unit,
    sourceLang: CohereLanguage,
    targetLang: TargetLanguage,
    onSourceLangSelected: (CohereLanguage) -> Unit,
    onTargetLangSelected: (TargetLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    deviceCatalog: AudioDeviceCatalog,
    outputDeviceId: String,
    inputDeviceId: String,
    onOutputDeviceSelected: (String) -> Unit,
    onInputDeviceSelected: (String) -> Unit,
    onRefreshDevices: () -> Unit,
    liveState: com.cohere.transcribe.desktop.service.LiveOverlayState,
    hasActiveModel: Boolean,
    needsMarianPack: Boolean,
    opusInstalledCount: Int,
    opusTotalCount: Int,
    ct2BatchDownload: Ct2BatchDownloadState,
    onDownloadAllOpusPacks: () -> Unit,
    onCancelAllOpusDownloads: () -> Unit,
    onboardingDismissed: Boolean,
    onDismissOnboarding: () -> Unit,
    noHistoryMode: Boolean,
    onNoHistoryModeChanged: (Boolean) -> Unit,
    activeEngineLabel: String,
    translatorSetupHint: String? = null,
    onGoToModels: () -> Unit,
    onClearFeed: () -> Unit,
    onClearMediaDisplay: () -> Unit,
    onStartOrStopLive: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchToMic: () -> Unit,
    mediaPathInput: String,
    onMediaPathChanged: (String) -> Unit,
    mediaStatus: String,
    isProcessingMedia: Boolean,
    mediaOrigText: String,
    mediaTransText: String,
    onPickAndTranscribeMedia: (String) -> Unit,
    sysStats: ModeLatencyStats,
    micStats: ModeLatencyStats,
    mediaStats: ModeLatencyStats,
    onResetStats: () -> Unit,
    onCopyNotice: (String) -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 0. Dismissible 3-Step Beginner Onboarding Wizard (新手指引)
        AnimatedVisibility(visible = !onboardingDismissed) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0x1E38BDF8)),
                border = BorderStroke(1.dp, Color(0x5538BDF8)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            pickText(lang, "新手指引：3 步驟開始即時雙語字幕", "Quick Start Guide: 3 Steps to Live Bilingual Subtitles", "初心者ガイド：3ステップで字幕開始", "초보자 가이드: 3단계로 실시간 자막 시작", "新手指引：3 步骤开始实时双语字幕"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = Color(0xFF7DD3FC),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissOnboarding) {
                            Text(pickText(lang, "不再顯示", "Dismiss", "閉じる", "닫기", "不再显示"), fontSize = 11.5.sp)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OnboardingStepCard(
                            step = "1",
                            title = pickText(lang, "下載／載入語音模型", "Speech Model", "音声モデル", "음성 모델", "下载/加载语音模型"),
                            detail = if (hasActiveModel) {
                                pickText(lang, "✓ 已就緒（Cohere 2.0）", "✓ Ready (Cohere 2.0)", "✓ 準備完了", "✓ 준비됨", "✓ 已就绪")
                            } else {
                                pickText(lang, "尚未下載，推薦 Nano INT8", "Download Nano INT8", "Nano INT8 推奨", "Nano INT8 권장", "尚未下载，推荐 Nano INT8")
                            },
                            done = hasActiveModel,
                            actionLabel = if (hasActiveModel) null else pickText(lang, "前往設定", "Open", "設定へ", "설정", "前往设置"),
                            onAction = onGoToModels,
                            modifier = Modifier.weight(1f)
                        )
                        OnboardingStepCard(
                            step = "2",
                            title = pickText(lang, "OPUS-MT 全套翻譯包", "OPUS-MT Full Bundle", "OPUS-MT 一括導入", "OPUS-MT 일괄 설치", "OPUS-MT 全套翻译包"),
                            detail = if (opusInstalledCount >= opusTotalCount) {
                                pickText(lang, "✓ 已全裝 ($opusInstalledCount/$opusTotalCount)", "✓ Installed ($opusInstalledCount/$opusTotalCount)", "✓ 完了 ($opusInstalledCount/$opusTotalCount)", "✓ 완료 ($opusInstalledCount/$opusTotalCount)", "✓ 已全装 ($opusInstalledCount/$opusTotalCount)")
                            } else {
                                pickText(lang, "目前 $opusInstalledCount/$opusTotalCount（預設極速）", "$opusInstalledCount/$opusTotalCount packs ready", "現在 $opusInstalledCount/$opusTotalCount", "현재 $opusInstalledCount/$opusTotalCount", "目前 $opusInstalledCount/$opusTotalCount")
                            },
                            done = opusInstalledCount >= opusTotalCount,
                            actionLabel = when {
                                ct2BatchDownload.isDownloading -> pickText(lang, "取消", "Cancel", "中止", "취소", "取消")
                                opusInstalledCount >= opusTotalCount -> null
                                else -> pickText(lang, "一鍵全裝", "Install All", "一括導入", "일괄 설치", "一键全装")
                            },
                            onAction = if (ct2BatchDownload.isDownloading) onCancelAllOpusDownloads else onDownloadAllOpusPacks,
                            modifier = Modifier.weight(1f)
                        )
                        OnboardingStepCard(
                            step = "3",
                            title = pickText(lang, "選擇來源啟動字幕", "Start Live Subtitles", "字幕を開始", "자막 시작", "选择来源启动字幕"),
                            detail = pickText(lang, "支援系統音訊／麥克風／影音檔", "System / Mic / Media file", "システム音声/マイク/動画", "시스템/마이크/파일", "支持系统音频/麦克风/影音文件"),
                            done = liveState.isRunning,
                            actionLabel = if (liveState.isRunning) null else pickText(lang, "立即啟動", "Start", "開始", "시작", "立即启动"),
                            onAction = onStartOrStopLive,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (ct2BatchDownload.isDownloading) {
                        LinearProgressIndicator(progress = { ct2BatchDownload.progressFraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${ct2BatchDownload.completedCount}/${ct2BatchDownload.totalCount} • ${(ct2BatchDownload.progressFraction * 100).roundToInt()}% • ${LatencyFormatter.formatBytes(ct2BatchDownload.speedBytesPerSec)}/s",
                            fontSize = 11.sp,
                            color = Color(0xFF7DD3FC)
                        )
                    }
                }
            }
        }

        // Contextual setup alert when wizard dismissed
        AnimatedVisibility(visible = onboardingDismissed && (!hasActiveModel || needsMarianPack || translatorSetupHint != null)) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0x22F59E0B)),
                border = BorderStroke(1.dp, Color(0x55F59E0B)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (!hasActiveModel) Text(strings.quickStartNeedModel, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                        if (needsMarianPack) Text(strings.quickStartNeedMarian, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                        if (translatorSetupHint != null) Text(translatorSetupHint, fontSize = 12.sp, color = Color(0xFFFDE68A))
                    }
                    if (translatorSetupHint != null && opusInstalledCount < opusTotalCount && !ct2BatchDownload.isDownloading) {
                        Button(onClick = onDownloadAllOpusPacks) {
                            Text(pickText(lang, "一鍵全裝", "Install All", "一括導入", "일괄 설치", "一键全装"), fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(onClick = onGoToModels) {
                        Text(strings.quickStartGoSettings, fontSize = 12.sp)
                    }
                }
            }
        }

        // Step 1: Source & Language Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StepBadge("①")
                    Text(
                        pickText(lang, "來源與語言", "Source & Languages", "入力元と言語", "소스 및 언어", "来源与语言"),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(4.dp))
                    InputMode.entries.forEach { mode ->
                        FilterChip(
                            selected = activeInputMode == mode,
                            onClick = { onInputModeSelected(mode) },
                            label = { Text(mode.shortLabel(lang), fontSize = 12.5.sp) },
                            leadingIcon = {
                                val icon = when (mode) {
                                    InputMode.SYSTEM_AUDIO -> Icons.Rounded.GraphicEq
                                    InputMode.MICROPHONE -> Icons.Rounded.Mic
                                    InputMode.MEDIA_FILE -> Icons.Rounded.VideoFile
                                }
                                Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    DropdownSelector(
                        label = sourceLang.displayName(lang),
                        items = CohereLanguage.entries.map { it.displayName(lang) to it },
                        onSelected = onSourceLangSelected
                    )
                    IconButton(onClick = onSwapLanguages, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = strings.swapLanguages, modifier = Modifier.size(18.dp))
                    }
                    DropdownSelector(
                        label = targetLang.displayName(lang),
                        items = TargetLanguage.entries.map { it.displayName(lang) to it },
                        onSelected = onTargetLangSelected
                    )
                }
            }
        }

        // Step 2: Controls, Incognito No-History Toggle & Active Engine Pill
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeInputMode != InputMode.MEDIA_FILE) {
                    val devices = if (activeInputMode == InputMode.SYSTEM_AUDIO) deviceCatalog.outputs else deviceCatalog.inputs
                    val selectedId = if (activeInputMode == InputMode.SYSTEM_AUDIO) outputDeviceId else inputDeviceId
                    val selectedName = devices.firstOrNull { it.id == selectedId }?.name
                        ?: if (selectedId == "default") strings.systemDefaultDevice else selectedId
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StepBadge("②")
                        DropdownSelector(
                            label = selectedName,
                            items = listOf(strings.systemDefaultDevice to "default") + devices.map {
                                val suffix = if (it.isDefault) strings.defaultSuffix else ""
                                "${it.name}$suffix" to it.id
                            },
                            onSelected = { id ->
                                if (activeInputMode == InputMode.SYSTEM_AUDIO) onOutputDeviceSelected(id)
                                else onInputDeviceSelected(id)
                            }
                        )
                        IconButton(onClick = onRefreshDevices, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshDevices, modifier = Modifier.size(17.dp))
                        }

                        // No-History Incognito Toggle
                        FilterChip(
                            selected = noHistoryMode,
                            onClick = { onNoHistoryModeChanged(!noHistoryMode) },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(15.dp)) },
                            label = {
                                Text(
                                    pickText(lang, "無紀錄翻譯", "No-History", "履歴オフ", "기록안함", "无记录翻译"),
                                    fontSize = 12.sp
                                )
                            }
                        )

                        // Active Engine quick pill
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.clickable { onGoToModels() }
                        ) {
                            Text(
                                text = activeEngineLabel,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }

                        Spacer(Modifier.weight(1f))
                        if (liveState.isRunning) {
                            OutlinedButton(onClick = onTogglePause) {
                                Text(if (liveState.isPaused) strings.resume else strings.pause)
                            }
                        }
                        Button(
                            onClick = onStartOrStopLive,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (liveState.isRunning) Color(0xFFDC2626) else MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(
                                if (liveState.isRunning) Icons.Rounded.Stop else Icons.Rounded.Subtitles,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (liveState.isRunning) strings.stopLiveOverlay else strings.startLiveOverlay)
                        }
                    }

                    // Level & VAD status strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val dotColor = when {
                            !liveState.isRunning -> Color(0xFF64748B)
                            liveState.isPaused -> Color(0xFFF59E0B)
                            liveState.isVadSpeaking -> Color(0xFF10B981)
                            else -> Color(0xFF64748B)
                        }
                        Box(Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                        Text(
                            text = "${liveState.vadBackendName} • ${liveState.statusText}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (noHistoryMode) {
                            Surface(shape = RoundedCornerShape(6.dp), color = Color(0x33F59E0B)) {
                                Text(
                                    pickText(lang, "無紀錄模式：不會寫入紀錄與匯出", "No-History ON: won't save to history", "履歴オフ中", "기록 안 함 켜짐", "无记录模式：不保存至记录"),
                                    fontSize = 10.5.sp,
                                    color = Color(0xFFFCD34D),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        LinearProgressIndicator(
                            progress = { liveState.audioLevel },
                            modifier = Modifier.width(120.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
                        )
                    }

                    if (liveState.drmSilenceWarning) {
                        Surface(
                            color = Color(0x28F59E0B),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable { onSwitchToMic() }
                        ) {
                            Text(
                                text = DesktopPlatform.silenceWarningText(strings),
                                color = Color(0xFFFDE68A),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    if (liveState.errorMessage != null) {
                        Text("⚠ ${liveState.errorMessage}", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StepBadge("②")
                        OutlinedTextField(
                            value = mediaPathInput,
                            onValueChange = onMediaPathChanged,
                            label = { Text(strings.mediaPathLabel) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = noHistoryMode,
                            onClick = { onNoHistoryModeChanged(!noHistoryMode) },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(15.dp)) },
                            label = { Text(pickText(lang, "無紀錄", "No-History", "履歴オフ", "기록안함", "无记录"), fontSize = 12.sp) }
                        )
                        OutlinedButton(onClick = {
                            pickFileDialog(strings.dialogPickMedia)?.let { f -> onMediaPathChanged(f.absolutePath) }
                        }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.chooseFile)
                        }
                        Button(
                            enabled = !isProcessingMedia && mediaPathInput.isNotBlank(),
                            onClick = { onPickAndTranscribeMedia(mediaPathInput) }
                        ) {
                            if (isProcessingMedia) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text(strings.startMediaTranscribe)
                            }
                        }
                    }
                    if (mediaStatus.isNotBlank()) {
                        Text(mediaStatus, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Step 3: Live feed / media result
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (activeInputMode == InputMode.MEDIA_FILE) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StepBadge("③")
                        Text(strings.originalTranscript, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.weight(1f))
                        if (mediaOrigText.isNotBlank() || mediaTransText.isNotBlank()) {
                            TextButton(onClick = onClearMediaDisplay) {
                                Text(
                                    pickText(lang, "清空畫面（不影響紀錄）", "Clear Screen (Keep History)", "画面クリア（履歴保持）", "화면 비우기 (기록 유지)", "清空画面（不影响记录）"),
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        if (mediaOrigText.isNotBlank()) {
                            IconButton(onClick = {
                                copyToClipboard(mediaOrigText)
                                onCopyNotice(strings.copiedOriginal)
                            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Text(mediaOrigText.ifBlank { strings.notTranscribedYet }, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(strings.translationResult, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.weight(1f))
                        if (mediaTransText.isNotBlank()) {
                            IconButton(onClick = {
                                copyToClipboard(mediaTransText)
                                onCopyNotice(strings.copiedTranslation)
                            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Text(mediaTransText.ifBlank { strings.notTranslatedYet }, fontSize = 16.sp, color = Color.White)
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StepBadge("③")
                        Text(
                            strings.liveSubtitlesLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.weight(1f))
                        if (liveState.recentLines.isNotEmpty() || liveState.latestOriginal.isNotBlank()) {
                            TextButton(onClick = onClearFeed) {
                                Text(
                                    pickText(lang, "清空畫面（不影響紀錄）", "Clear Screen (Keep History)", "画面クリア（履歴保持）", "화면 비우기 (기록 유지)", "清空画面（不影响记录）"),
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (liveState.interimOriginal.isNotBlank() || liveState.interimTranslated.isNotBlank()) {
                            item(key = "interim") {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0x228AB4FF),
                                    border = BorderStroke(1.dp, Color(0x448AB4FF)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(strings.livePreviewLabel, fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                                        if (liveState.interimOriginal.isNotBlank()) {
                                            Text(
                                                liveState.interimOriginal,
                                                fontSize = 13.sp,
                                                fontStyle = FontStyle.Italic,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (liveState.interimTranslated.isNotBlank()) {
                                            Text(
                                                liveState.interimTranslated,
                                                fontSize = 15.sp,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        items(liveState.recentLines, key = { it.id }) { line ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${line.captureSource.shortLabel(lang)} • ${LatencyFormatter.formatMs(line.latencyMs)} • RTF ${LatencyFormatter.formatRtf(line.rtf)}",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.weight(1f))
                                        IconButton(
                                            modifier = Modifier.size(22.dp),
                                            onClick = {
                                                copyToClipboard("${line.originalText}\n${line.translatedText}")
                                                onCopyNotice(strings.copiedBilingual)
                                            }
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                    Text(line.originalText, fontSize = 13.sp, color = Color(0xFFCBD5E1))
                                    if (line.translatedText.isNotBlank() && line.translatedText != line.originalText) {
                                        Text(line.translatedText, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White)
                                    }
                                }
                            }
                        }
                        if (liveState.recentLines.isEmpty() && liveState.interimOriginal.isBlank()) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    Text(strings.liveEmptyDesktop, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact 3-mode latency bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                LatencyBadge(strings.overlaySourceSystem, sysStats, modifier = Modifier.weight(1f))
                LatencyBadge(strings.overlaySourceMic, micStats, modifier = Modifier.weight(1f))
                LatencyBadge(strings.modeMediaShort, mediaStats, modifier = Modifier.weight(1f))
                TextButton(onClick = onResetStats) { Text(strings.reset, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun LatencyBadge(title: String, stats: ModeLatencyStats, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val latest = stats.latest
    Column(modifier = modifier) {
        Text("$title (${stats.sampleCount})", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (latest != null) {
            Text(
                "${strings.metricTotalShort} ${LatencyFormatter.formatMs(latest.totalLatencyMs)} • ${strings.metricTtft} ${LatencyFormatter.formatMs(latest.firstTokenLatencyMs)} • ${strings.metricTranslateShort} ${LatencyFormatter.formatMs(latest.translateLatencyMs)} • RTF ${LatencyFormatter.formatRtf(latest.rtf)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Text(strings.metricNoData, fontSize = 11.sp, color = Color(0xFF64748B))
        }
    }
}

@Composable
private fun StepBadge(num: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    ) {
        Text(
            text = num,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun OnboardingStepCard(
    step: String,
    title: String,
    detail: String,
    done: Boolean,
    actionLabel: String?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (done) Color(0x1E10B981) else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, if (done) Color(0x5510B981) else MaterialTheme.colorScheme.surfaceVariant),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (done) "✓" else step,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (done) Color(0xFF34D399) else Color(0xFF7DD3FC)
                )
                Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(detail, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (actionLabel != null) {
                OutlinedButton(
                    onClick = onAction,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text(actionLabel, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun ModelGuideInfoCard(spec: ModelGuideSpec) {
    val lang = LocalUiLanguage.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0x1A38BDF8),
        border = BorderStroke(1.dp, Color(0x3D38BDF8)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = Color(0xFF7DD3FC), modifier = Modifier.size(15.dp))
                Text(spec.title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE0F2FE))
                Surface(shape = RoundedCornerShape(6.dp), color = Color(0x3338BDF8)) {
                    Text(spec.badge, fontSize = 10.sp, color = Color(0xFF7DD3FC), modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "${pickText(lang, "速度", "Speed", "速度", "속도", "速度")} ${spec.speedRating}  •  ${pickText(lang, "品質", "Quality", "品質", "품질", "质量")} ${spec.qualityRating}",
                    fontSize = 10.5.sp,
                    color = Color(0xFFCBD5E1)
                )
            }
            Text(
                "${pickText(lang, "主流支援語言", "Mainstream languages", "対応主要言語", "주요 지원 언어", "主流支持语言")}：${spec.supportedMainstreamLanguages}",
                fontSize = 11.sp,
                color = Color(0xFFE2E8F0)
            )
            Text(
                "${spec.hardwarePath}  •  ${spec.memoryFootprint}  •  ${pickText(lang, "適合", "Best for", "推奨", "추천", "适合")}：${spec.recommendedFor}",
                fontSize = 10.5.sp,
                color = Color(0xFF94A3B8)
            )
            Text(spec.expertNote, fontSize = 10.5.sp, color = Color(0xFF7DD3FC))
        }
    }
}

@Composable
private fun BenchmarkPanelCard(
    report: DesktopBenchmarkReport?,
    isRunning: Boolean,
    onRunBenchmark: () -> Unit,
    onApplyRecommendation: (DesktopGuideEngineId) -> Unit
) {
    val lang = LocalUiLanguage.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        pickText(lang, "本機翻譯效能實測（Benchmark）與推薦指引", "On-Device Translation Benchmark & Recommendation", "ローカル翻訳ベンチマーク・推奨ガイド", "로컬 번역 벤치마크 및 추천 가이드", "本机翻译效能实测（Benchmark）与推荐指引"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        DesktopModelGuideCatalog.selectionTip(lang),
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(enabled = !isRunning, onClick = onRunBenchmark) {
                    if (isRunning) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"), fontSize = 11.5.sp)
                    } else {
                        Text(pickText(lang, "執行效能實測", "Run Benchmark", "ベンチマーク実行", "벤치마크 실행", "执行效能实测"), fontSize = 11.5.sp)
                    }
                }
            }
            if (report != null) {
                Surface(shape = RoundedCornerShape(8.dp), color = Color(0x2210B981), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            report.recommendationReason,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF6EE7B7),
                            modifier = Modifier.weight(1f)
                        )
                        val recId = report.recommendedEngineId
                        if (recId != null) {
                            OutlinedButton(onClick = { onApplyRecommendation(recId) }) {
                                Text(pickText(lang, "套用推薦引擎", "Apply Recommended", "推奨を適用", "추천 적용", "应用推荐引擎"), fontSize = 11.sp)
                            }
                        }
                    }
                }
                report.entries.forEach { entry ->
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(entry.engineName, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                when (entry.status) {
                                    DesktopBenchmarkStatus.MEASURED -> Text(
                                        "${entry.avgLatencyMs} ms  •  ${"%.1f".format(entry.charsPerSec)} chars/s  •  ${entry.note}",
                                        fontSize = 11.sp,
                                        color = if (entry.avgLatencyMs < 150L) Color(0xFF34D399) else Color(0xFFFCD34D)
                                    )
                                    DesktopBenchmarkStatus.NOT_INSTALLED -> Text(
                                        pickText(lang, "未安裝", "Not Installed", "未導入", "미설치", "未安装"),
                                        fontSize = 10.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    DesktopBenchmarkStatus.FAILED -> Text(
                                        pickText(lang, "測試失敗", "Failed", "失敗", "실패", "测试失败"),
                                        fontSize = 10.5.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            if (entry.sampleTranslation.isNotBlank()) {
                                Text(
                                    "↳ ${entry.sampleTranslation}",
                                    fontSize = 10.5.sp,
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (entry.note.isNotBlank()) {
                                Text(entry.note, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryAndExportPane(
    history: List<DesktopHistoryItem>,
    onCopy: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearCategory: (InputMode) -> Unit,
    onClearAll: () -> Unit,
    onExport: (List<DesktopHistoryItem>, Boolean) -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    var query by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf<InputMode?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var pendingCategoryClear by remember { mutableStateOf<InputMode?>(null) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    val sdf = remember { SimpleDateFormat("MM/dd HH:mm:ss", Locale.US) }
    val filtered = remember(history, query, selectedMode) {
        val q = query.trim().lowercase(Locale.ROOT)
        history.filter { item ->
            val modeOk = selectedMode == null || item.inputModeId == selectedMode?.id
            val queryOk = q.isEmpty() ||
                item.transcriptText.lowercase(Locale.ROOT).contains(q) ||
                item.translatedText.lowercase(Locale.ROOT).contains(q)
            modeOk && queryOk
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(pickText(lang, "全部清除翻譯資料", "Clear All Translation Data", "全翻訳データを削除", "모든 번역 데이터 삭제", "全部清除翻译数据")) },
            text = {
                Text(
                    pickText(
                        lang,
                        "將同時清除「紀錄與匯出」以及「即時與轉錄」兩個頁面的所有翻譯資料（含影音檔案預覽與懸浮字幕）。此動作無法復原，確定繼續嗎？",
                        "This will permanently clear ALL translation data from BOTH History & Export and Live & Transcribe (including media preview and floating overlay). Continue?",
                        "「履歴と書き出し」および「ライブと文字起こし」の両ページの全翻訳データを削除します。よろしいですか？",
                        "기록 및 내보내기 페이지와 실시간 및 전사 페이지의 모든 번역 데이터를 동시에 삭제합니다. 계속하시겠습니까?",
                        "将同时清除「记录与导出」以及「实时与转录」两个页面的所有翻译数据（含影音预览与悬浮字幕）。此操作无法恢复，确定继续吗？"
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearAll()
                }) {
                    Text(strings.clearAll, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    pendingCategoryClear?.let { cat ->
        val catCount = history.count { it.inputModeId == cat.id }
        AlertDialog(
            onDismissRequest = { pendingCategoryClear = null },
            title = { Text(pickText(lang, "清除「${cat.shortLabel(lang)}」類別紀錄", "Clear ${cat.shortLabel(lang)} Records", "「${cat.shortLabel(lang)}」履歴を削除", "${cat.shortLabel(lang)} 기록 삭제", "清除「${cat.shortLabel(lang)}」类别记录")) },
            text = {
                Text(
                    pickText(
                        lang,
                        "僅清除 $catCount 筆「${cat.shortLabel(lang)}」的歷史紀錄，不會影響其他類別或即時轉錄畫面。",
                        "Deletes only the $catCount saved records in ${cat.shortLabel(lang)}. Other categories are unaffected.",
                        "「${cat.shortLabel(lang)}」の履歴 $catCount 件のみ削除します。他のカテゴリには影響しません。",
                        "${cat.shortLabel(lang)} 카테고리의 기록 $catCount 개만 삭제합니다.",
                        "仅清除 $catCount 条「${cat.shortLabel(lang)}」的历史记录，不影响其他类别。"
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCategoryClear = null
                    onClearCategory(cat)
                }) {
                    Text(strings.delete, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCategoryClear = null }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(strings.historySearchPrompt) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { onExport(filtered, true) }, enabled = filtered.isNotEmpty()) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(strings.exportSrt, fontSize = 12.sp)
            }
            OutlinedButton(onClick = { onExport(filtered, false) }, enabled = filtered.isNotEmpty()) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(strings.exportTxt, fontSize = 12.sp)
            }
            Box {
                OutlinedButton(onClick = { categoryMenuExpanded = true }, enabled = history.isNotEmpty()) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(pickText(lang, "依類別清除", "Clear Category", "カテゴリ削除", "카테고리 삭제", "按类别清除"), fontSize = 12.sp)
                }
                DropdownMenu(expanded = categoryMenuExpanded, onDismissRequest = { categoryMenuExpanded = false }) {
                    InputMode.entries.forEach { mode ->
                        val count = history.count { it.inputModeId == mode.id }
                        DropdownMenuItem(
                            enabled = count > 0,
                            text = { Text("${mode.shortLabel(lang)} ($count)", fontSize = 13.sp) },
                            onClick = {
                                categoryMenuExpanded = false
                                pendingCategoryClear = mode
                            }
                        )
                    }
                }
            }
            TextButton(onClick = { showClearConfirm = true }) {
                Text(strings.clearAll, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        }

        // Mode Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedMode == null,
                onClick = { selectedMode = null },
                label = { Text(strings.sourceAll, fontSize = 12.sp) }
            )
            InputMode.entries.forEach { mode ->
                FilterChip(
                    selected = selectedMode == mode,
                    onClick = { selectedMode = mode },
                    label = { Text("${mode.shortLabel(lang)} (${history.count { it.inputModeId == mode.id }})", fontSize = 12.sp) }
                )
            }
            Spacer(Modifier.weight(1f))
            if (selectedMode != null) {
                val cur = selectedMode!!
                if (history.any { it.inputModeId == cur.id }) {
                    TextButton(onClick = { pendingCategoryClear = cur }) {
                        Text(pickText(lang, "清除此類別", "Clear This", "このカテゴリ削除", "이 카테고리 삭제", "清除此类别"), color = MaterialTheme.colorScheme.error, fontSize = 11.5.sp)
                    }
                }
            }
            Text(
                strings.historyCount(filtered.size),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(strings.historyEmpty, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${sdf.format(Date(item.timestampMs))} • ${LocalizedLanguageNames.pairLabel(item.sourceLangCode, item.targetLangCode, lang)} • ${LatencyFormatter.formatMs(item.totalLatencyMs)} • ${item.backendLabel}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))
                                IconButton(modifier = Modifier.size(26.dp), onClick = {
                                    onCopy("${item.transcriptText}\n${item.translatedText}")
                                }) { Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(15.dp)) }
                                IconButton(modifier = Modifier.size(26.dp), onClick = { onDelete(item.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = strings.delete, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            Text(item.transcriptText, fontSize = 13.sp, color = Color(0xFFCBD5E1))
                            if (item.translatedText.isNotBlank()) {
                                Text(item.translatedText, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White)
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
private fun ModelsAndSettingsPane(
    uiLanguage: AppUiLanguage,
    onUiLanguageSelected: (AppUiLanguage) -> Unit,
    memorySnap: DesktopMemorySnapshot,
    autoUnloadIdleMinutes: Int,
    onAutoUnloadIdleMinutesChanged: (Int) -> Unit,
    onReleaseAllMemory: () -> Unit,
    ggufVariant: EmbeddedGgufModelVariant,
    customGgufPath: String,
    ggufUseGpu: Boolean,
    ggufSnap: EmbeddedGgufSnapshot,
    ggufDownloads: Map<EmbeddedGgufModelVariant, GgufDownloadProgress>,
    ggufRevision: Int,
    onToggleAutoGpu: (Boolean) -> Unit,
    onSelectGgufVariant: (EmbeddedGgufModelVariant) -> Unit,
    onPickCustomGgufFile: () -> Unit,
    onDownloadGguf: (EmbeddedGgufModelVariant) -> Unit,
    onCancelGguf: (EmbeddedGgufModelVariant) -> Unit,
    onDeleteGguf: (EmbeddedGgufModelVariant) -> Unit,
    onUnloadGguf: () -> Unit,
    ct2PreferredMode: String,
    onCt2PreferredModeChanged: (String) -> Unit,
    customCt2ModelDir: String,
    onPickCustomCt2Dir: () -> Unit,
    ct2Snap: Ct2EngineSnapshot,
    installedCt2Packs: Set<Ct2ModelPack>,
    ct2Downloads: Map<Ct2ModelPack, Ct2DownloadProgress>,
    ct2BatchDownload: Ct2BatchDownloadState,
    onDownloadAllOpusPacks: () -> Unit,
    onCancelAllOpusDownloads: () -> Unit,
    onDeleteAllOpusPacks: () -> Unit,
    marianBatchDownload: MarianBatchDownloadState,
    onDownloadAllMarianPacks: () -> Unit,
    onCancelAllMarianDownloads: () -> Unit,
    onDeleteAllMarianPacks: () -> Unit,
    benchmarkReport: DesktopBenchmarkReport?,
    isBenchmarkRunning: Boolean,
    onRunBenchmark: () -> Unit,
    onApplyBenchmarkRecommendation: (DesktopGuideEngineId) -> Unit,
    onDownloadCt2Pack: (Ct2ModelPack) -> Unit,
    onCancelCt2Download: (Ct2ModelPack) -> Unit,
    onDeleteCt2Pack: (Ct2ModelPack) -> Unit,
    onUnloadCt2: () -> Unit,
    modelRevision: Int,
    engineActive: DesktopModelVariant?,
    engineProviderLabel: String,
    isLoadingEngine: Boolean,
    engineLoadError: String?,
    downloads: Map<DesktopModelVariant, com.cohere.transcribe.desktop.model.DesktopDownloadProgress>,
    customModelDir: String,
    onPickCustomModelDir: () -> Unit,
    onDownloadModel: (DesktopModelVariant) -> Unit,
    onCancelDownload: (DesktopModelVariant) -> Unit,
    onDeleteModel: (DesktopModelVariant) -> Unit,
    onLoadModel: (DesktopModelVariant) -> Unit,
    onUnloadModel: () -> Unit,
    epMode: DesktopExecutionProvider,
    onEpModeChanged: (DesktopExecutionProvider) -> Unit,
    detectedGpus: List<DetectedGpuAdapter>,
    systemCudaInfo: SystemCudaRuntimeInfo,
    preferredGpuAdapterKey: String,
    onPreferredGpuAdapterChanged: (String) -> Unit,
    onRefreshGpus: () -> Unit,
    onReloadActiveModel: () -> Unit,
    gpuPluginDownloads: Map<DesktopGpuPluginPack, GpuPluginDownloadProgress>,
    gpuPluginRevision: Int,
    onDownloadGpuPlugin: (DesktopGpuPluginPack) -> Unit,
    onCancelGpuPlugin: (DesktopGpuPluginPack) -> Unit,
    onDeleteGpuPlugin: (DesktopGpuPluginPack) -> Unit,
    numThreads: Int,
    onThreadsChanged: (Int) -> Unit,
    transcriptMode: TranscriptMode,
    onTranscriptModeChanged: (TranscriptMode) -> Unit,
    autoTranslate: Boolean,
    onAutoTranslateChanged: (Boolean) -> Unit,
    convertTw: Boolean,
    onConvertTwChanged: (Boolean) -> Unit,
    translatorBackend: DesktopTranslatorBackend,
    onTranslatorBackendChanged: (DesktopTranslatorBackend) -> Unit,
    installedMarianPacks: Set<MarianModelPack>,
    marianDownloads: Map<MarianModelPack, MarianDownloadProgress>,
    onDownloadMarianPack: (MarianModelPack) -> Unit,
    onCancelMarianDownload: (MarianModelPack) -> Unit,
    onDeleteMarianPack: (MarianModelPack) -> Unit,
    mtModelRevision: Int,
    mtActive: LocalTranslationModelVariant?,
    mtProviderLabel: String,
    isLoadingMt: Boolean,
    mtLoadError: String?,
    mtDownloads: Map<LocalTranslationModelVariant, LocalTranslationDownloadProgress>,
    customMtModelDir: String,
    onPickCustomMtModelDir: () -> Unit,
    onDownloadMtModel: (LocalTranslationModelVariant) -> Unit,
    onCancelMtDownload: (LocalTranslationModelVariant) -> Unit,
    onDeleteMtModel: (LocalTranslationModelVariant) -> Unit,
    onLoadMtModel: (LocalTranslationModelVariant) -> Unit,
    onUnloadMtModel: () -> Unit,
    localLlmEndpoint: String,
    onLocalLlmEndpointChanged: (String) -> Unit,
    localLlmModel: String,
    onLocalLlmModelChanged: (String) -> Unit,
    llmDiscovery: LocalLlmDiscoveryReport?,
    isProbingLlm: Boolean,
    onProbeLocalLlm: () -> Unit,
    isTestingTranslation: Boolean,
    translationTestStatus: String?,
    onTestTranslation: () -> Unit,
    apiEndpoint: String,
    onApiEndpointChanged: (String) -> Unit,
    apiKey: String,
    onApiKeyChanged: (String) -> Unit,
    apiModel: String,
    onApiModelChanged: (String) -> Unit,
    vadThreshold: Float,
    onVadThresholdChanged: (Float) -> Unit,
    vadHangoverMs: Int,
    onVadHangoverChanged: (Int) -> Unit,
    vadHardSplitMs: Int,
    onVadHardSplitChanged: (Int) -> Unit,
    liveInterim: Boolean,
    onLiveInterimChanged: (Boolean) -> Unit,
    stickyAuto: Boolean,
    onStickyAutoChanged: (Boolean) -> Unit,
    repGuard: Boolean,
    onRepGuardChanged: (Boolean) -> Unit,
    sanitizer: Boolean,
    onSanitizerChanged: (Boolean) -> Unit,
    strictVad: Boolean,
    onStrictVadChanged: (Boolean) -> Unit,
    overlayShowOriginal: Boolean,
    onOverlayShowOriginalChanged: (Boolean) -> Unit,
    overlayClickThrough: Boolean,
    onOverlayClickThroughChanged: (Boolean) -> Unit,
    overlayFontSizeSp: Float,
    overlayWidthPreset: String,
    onOverlayWidthPresetChanged: (String) -> Unit,
    onResetOverlayPosition: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val isWindows = DesktopPlatform.currentOs == DesktopOs.WINDOWS
    val isMac = DesktopPlatform.currentOs == DesktopOs.MACOS
    val physicalGpus = remember(detectedGpus) { detectedGpus.filter { !it.isSoftware } }

    var selectedSubTab by remember { mutableStateOf(SettingsSubTab.MODELS) }
    var inspectedAsrVariant by remember(engineActive) {
        mutableStateOf(engineActive ?: DesktopModelVariant.COHERE_2_NANO_INT8)
    }
    var showOpusPacks by remember { mutableStateOf(false) }
    var showMarianPacks by remember { mutableStateOf(false) }
    var showAdvancedVad by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top 3-step workflow tab selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = selectedSubTab == SettingsSubTab.MODELS,
                onClick = { selectedSubTab = SettingsSubTab.MODELS },
                label = {
                    Text(
                        pickText(lang, "① 語音與翻譯引擎", "① Speech & Translation", "① 音声と翻訳エンジン", "① 음성 및 번역 엔진", "① 语音与翻译引擎"),
                        fontSize = 13.sp
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            )
            FilterChip(
                selected = selectedSubTab == SettingsSubTab.AUDIO_OVERLAY,
                onClick = { selectedSubTab = SettingsSubTab.AUDIO_OVERLAY },
                label = {
                    Text(
                        pickText(lang, "② 字幕與語音切句", "② Subtitles & VAD", "② 字幕と音声区切り", "② 자막 및 음성 분할", "② 字幕与语音切句"),
                        fontSize = 13.sp
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            )
            FilterChip(
                selected = selectedSubTab == SettingsSubTab.ADVANCED,
                onClick = { selectedSubTab = SettingsSubTab.ADVANCED },
                label = {
                    Text(
                        pickText(lang, "③ 進階與外接", "③ Advanced & External", "③ 詳細と外部連携", "③ 고급 및 외부 연결", "③ 进阶与外接"),
                        fontSize = 13.sp
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedSubTab) {
                SettingsSubTab.MODELS -> {
                    // 1. Compact Hardware & Memory Card
                    SectionCard(
                        pickText(
                            lang,
                            "硬體加速與自動記憶體管理",
                            "Hardware Acceleration & Memory Lifecycle",
                            "ハードウェア加速と自動メモリ管理",
                            "하드웨어 가속 및 자동 메모리 관리",
                            "硬件加速与自动内存管理"
                        )
                    ) {
                        val gpuLine = when {
                            isMac -> pickText(
                                lang,
                                "偵測裝置：Apple Silicon（Metal / CoreML 內建加速）",
                                "Device: Apple Silicon (Built-in Metal / CoreML)",
                                "検出デバイス：Apple Silicon（Metal / CoreML 内蔵）",
                                "감지된 장치: Apple Silicon (Metal / CoreML 내장)",
                                "检测设备：Apple Silicon（Metal / CoreML 内置加速）"
                            )
                            physicalGpus.isNotEmpty() -> {
                                val top = physicalGpus.first()
                                val extra = if (physicalGpus.size > 1) " (+${physicalGpus.size - 1})" else ""
                                pickText(
                                    lang,
                                    "偵測顯卡：${top.displayLabel()}$extra • 免裝 Ollama / CUDA Toolkit",
                                    "GPU: ${top.displayLabel()}$extra • Zero Ollama / CUDA setup",
                                    "検出 GPU：${top.displayLabel()}$extra・Ollama 不要",
                                    "감지된 GPU: ${top.displayLabel()}$extra • Ollama 불필요",
                                    "检测显卡：${top.displayLabel()}$extra • 免装 Ollama / CUDA Toolkit"
                                )
                            }
                            else -> pickText(
                                lang,
                                "偵測裝置：未找到獨立顯卡（將自動使用 CPU 模式）",
                                "Device: No discrete GPU detected (automatic CPU mode)",
                                "検出デバイス：外部 GPU なし（CPU モード自動使用）",
                                "감지된 장치: 외장 GPU 없음 (자동 CPU 모드)",
                                "检测设备：未找到独立显卡（自动使用 CPU 模式）"
                            )
                        }
                        Text(gpuLine, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = ggufUseGpu,
                                onClick = { onToggleAutoGpu(true) },
                                label = {
                                    Text(
                                        pickText(lang, "自動 GPU 加速", "Auto GPU", "自動 GPU", "자동 GPU", "自动 GPU 加速"),
                                        fontSize = 12.sp
                                    )
                                }
                            )
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = !ggufUseGpu,
                                onClick = { onToggleAutoGpu(false) },
                                label = {
                                    Text(
                                        pickText(lang, "僅 CPU", "CPU Only", "CPU のみ", "CPU 전용", "仅 CPU"),
                                        fontSize = 12.sp
                                    )
                                }
                            )
                            Spacer(Modifier.width(4.dp))
                            OutlinedButton(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                onClick = onReleaseAllMemory
                            ) {
                                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    pickText(lang, "立即釋放記憶體", "Release Memory", "メモリ即時解放", "메모리 즉시 해제", "立即释放内存"),
                                    fontSize = 12.sp
                                )
                            }
                        }

                        SettingSwitch(
                            label = if (autoUnloadIdleMinutes > 0) {
                                pickText(
                                    lang,
                                    "閒置自動卸載釋放記憶體與顯存（翻譯 ${autoUnloadIdleMinutes} 分鐘）",
                                    "Auto-unload idle models to free RAM/VRAM (translator: ${autoUnloadIdleMinutes}m)",
                                    "アイドル時にモデルを自動解放（翻訳: ${autoUnloadIdleMinutes}分）",
                                    "유휴 시 모델 자동 해제하여 메모리/VRAM 절약 (번역 ${autoUnloadIdleMinutes}분)",
                                    "闲置自动卸载释放内存与显存（翻译 ${autoUnloadIdleMinutes} 分钟）"
                                )
                            } else {
                                pickText(
                                    lang,
                                    "閒置自動卸載釋放記憶體與顯存（已關閉）",
                                    "Auto-unload idle models to free RAM/VRAM (Off)",
                                    "アイドル時にモデルを自動解放（オフ）",
                                    "유휴 시 모델 자동 해제 (꺼짐)",
                                    "闲置自动卸载释放内存与显存（已关闭）"
                                )
                            },
                            checked = autoUnloadIdleMinutes > 0,
                            onCheckedChange = { enabled ->
                                onAutoUnloadIdleMinutesChanged(if (enabled) 3 else 0)
                            }
                        )

                        val noneLabel = pickText(lang, "未載入", "Idle", "未読込", "대기", "未加载")
                        val asrLabel = memorySnap.asrLoadedLabel.ifBlank { noneLabel }
                        val txLabel = memorySnap.translatorLoadedLabel.ifBlank { noneLabel }
                        Text(
                            pickText(
                                lang,
                                "目前佔用：語音 [$asrLabel] • 翻譯 [$txLabel] • JVM Heap ${memorySnap.heapUsedMb} MB",
                                "Active: Speech [$asrLabel] • Translator [$txLabel] • JVM Heap ${memorySnap.heapUsedMb} MB",
                                "使用中：音声 [$asrLabel]・翻訳 [$txLabel]・Heap ${memorySnap.heapUsedMb} MB",
                                "사용 중: 음성 [$asrLabel] • 번역 [$txLabel] • Heap ${memorySnap.heapUsedMb} MB",
                                "当前占用：语音 [$asrLabel] • 翻译 [$txLabel] • JVM Heap ${memorySnap.heapUsedMb} MB"
                            ),
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (memorySnap.lastAutoUnloadNotice != null) {
                            Text(
                                "● ${memorySnap.lastAutoUnloadNotice}",
                                fontSize = 11.5.sp,
                                color = Color(0xFF34D399)
                            )
                        }
                    }

                    // 2. Clean Primary Translation Engine Card
                    SectionCard(strings.sectionTranslationEngine) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(strings.autoTranslateLabel, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Switch(checked = autoTranslate, onCheckedChange = onAutoTranslateChanged)
                            }
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(strings.convertTraditionalDesktop, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Switch(checked = convertTw, onCheckedChange = onConvertTwChanged)
                            }
                            OutlinedButton(enabled = !isTestingTranslation, onClick = onTestTranslation) {
                                Text(
                                    if (isTestingTranslation) strings.testingTranslation else strings.testTranslation,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        if (translationTestStatus != null) {
                            val isErr = translationTestStatus.startsWith("✗")
                            Text(
                                text = translationTestStatus,
                                fontSize = 12.sp,
                                color = if (isErr) MaterialTheme.colorScheme.error else Color(0xFF34D399)
                            )
                        }

                        val isOpusSelected = translatorBackend == DesktopTranslatorBackend.CTRANSLATE2 &&
                            !ct2PreferredMode.equals("m2m100", ignoreCase = true)
                        val isM2mCt2Selected = translatorBackend == DesktopTranslatorBackend.CTRANSLATE2 &&
                            ct2PreferredMode.equals("m2m100", ignoreCase = true)
                        val isMarianSelected = translatorBackend == DesktopTranslatorBackend.MARIAN_MT
                        val isOnnxMtSelected = translatorBackend == DesktopTranslatorBackend.LOCAL_ONNX
                        val isHyMt3Selected = translatorBackend == DesktopTranslatorBackend.EMBEDDED_GGUF &&
                            ggufVariant.resolvedFamily(customGgufPath) == GgufModelFamily.HY_MT3
                        val isGemmaSelected = translatorBackend == DesktopTranslatorBackend.EMBEDDED_GGUF &&
                            ggufVariant.resolvedFamily(customGgufPath) == GgufModelFamily.TRANSLATEGEMMA
                        val isGoogleSelected = translatorBackend == DesktopTranslatorBackend.GOOGLE_DIRECT
                        val isAppleSelected = translatorBackend == DesktopTranslatorBackend.APPLE_OFFLINE
                        val isExternalBackend = translatorBackend == DesktopTranslatorBackend.LOCAL_LLM ||
                            translatorBackend == DesktopTranslatorBackend.CUSTOM_API

                        val activeGuideId = DesktopGuideEngineId.fromActive(
                            backend = translatorBackend,
                            ct2PreferredMode = ct2PreferredMode,
                            ggufVariant = ggufVariant,
                            customGgufPath = customGgufPath
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = isOpusSelected,
                                onClick = {
                                    onCt2PreferredModeChanged("opus_mt")
                                    onTranslatorBackendChanged(DesktopTranslatorBackend.CTRANSLATE2)
                                },
                                label = {
                                    Text(
                                        pickText(lang, "OPUS-MT / tc-big (預設極速 • CT2)", "OPUS-MT / tc-big (Default Fast • CT2)", "OPUS-MT (標準高速・CT2)", "OPUS-MT (기본 고속 • CT2)", "OPUS-MT / tc-big (默认极速 • CT2)"),
                                        fontSize = 12.sp
                                    )
                                }
                            )
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = isM2mCt2Selected,
                                onClick = {
                                    onCt2PreferredModeChanged("m2m100")
                                    onTranslatorBackendChanged(DesktopTranslatorBackend.CTRANSLATE2)
                                },
                                label = {
                                    Text(
                                        pickText(lang, "M2M100-418M (15 語單包 • CT2)", "M2M100-418M (15-Lang • CT2)", "M2M100-418M (15言語・CT2)", "M2M100-418M (15개 언어 • CT2)", "M2M100-418M (15 语单包 • CT2)"),
                                        fontSize = 12.sp
                                    )
                                }
                            )
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = isMarianSelected,
                                onClick = { onTranslatorBackendChanged(DesktopTranslatorBackend.MARIAN_MT) },
                                label = {
                                    Text("MarianMT (INT8 ONNX)", fontSize = 12.sp)
                                }
                            )
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = isOnnxMtSelected,
                                onClick = { onTranslatorBackendChanged(DesktopTranslatorBackend.LOCAL_ONNX) },
                                label = {
                                    Text("NLLB-200 / M2M100 (ONNX)", fontSize = 12.sp)
                                }
                            )
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = isHyMt3Selected,
                                onClick = {
                                    val next = if (ggufVariant == EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0) {
                                        EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0
                                    } else {
                                        EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M
                                    }
                                    onSelectGgufVariant(next)
                                },
                                label = {
                                    Text("Hy-MT3 1.8B (GPU GGUF)", fontSize = 12.sp)
                                }
                            )
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = isGemmaSelected,
                                onClick = { onSelectGgufVariant(EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M) },
                                label = {
                                    Text("TranslateGemma 4B (GPU GGUF)", fontSize = 12.sp)
                                }
                            )
                            FilterChip(
                                modifier = Modifier.align(Alignment.CenterVertically),
                                selected = isGoogleSelected,
                                onClick = { onTranslatorBackendChanged(DesktopTranslatorBackend.GOOGLE_DIRECT) },
                                label = {
                                    Text(
                                        pickText(lang, "Google 線上直譯", "Google Direct", "Google 直訳", "Google 직역", "Google 在线直译"),
                                        fontSize = 12.sp
                                    )
                                }
                            )
                            if (isMac) {
                                FilterChip(
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                    selected = isAppleSelected,
                                    onClick = { onTranslatorBackendChanged(DesktopTranslatorBackend.APPLE_OFFLINE) },
                                    label = {
                                        Text(
                                            pickText(lang, "Apple 離線翻譯", "Apple Offline", "Apple オフライン", "Apple 오프라인", "Apple 离线翻译"),
                                            fontSize = 12.sp
                                        )
                                    }
                                )
                            }
                        }

                        ModelGuideInfoCard(spec = DesktopModelGuideCatalog.engineGuide(activeGuideId, lang))

                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

                        when {
                            isOpusSelected -> {
                                if (ct2Snap.isRunning || ct2Snap.lastError != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (ct2Snap.lastError != null) {
                                                "⚠ ${ct2Snap.lastError}"
                                            } else {
                                                "● ${ct2Snap.loadedPack?.shortBadgeZh ?: "OPUS-MT CT2"} (0 MB VRAM)"
                                            },
                                            fontSize = 12.sp,
                                            color = if (ct2Snap.lastError != null) Color(0xFFFDE68A) else Color(0xFF34D399),
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (ct2Snap.isRunning) {
                                            OutlinedButton(onClick = onUnloadCt2) { Text(strings.unload, fontSize = 11.sp) }
                                        }
                                    }
                                }

                                val totalOpus = Ct2ModelPack.opusQuickPacks.size
                                val installedOpusCount = Ct2ModelPack.opusQuickPacks.count { it in installedCt2Packs }
                                val allOpusInstalled = installedOpusCount == totalOpus
                                val opusBundleApproxBytes = remember { Ct2ModelPack.opusQuickPacks.sumOf { it.totalApproxBytes } }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    pickText(
                                                        lang,
                                                        "一鍵全裝全部 $totalOpus 組 OPUS-MT 語言包（強制全裝 • $installedOpusCount / $totalOpus 已安裝）",
                                                        "One-Click Full Bundle: All $totalOpus OPUS-MT Packs ($installedOpusCount / $totalOpus installed)",
                                                        "全 $totalOpus 件 OPUS-MT パック一括導入（$installedOpusCount / $totalOpus 導入済み）",
                                                        "OPUS-MT 전체 $totalOpus 개 팩 일괄 설치 ($installedOpusCount / $totalOpus 설치됨)",
                                                        "一键全装全部 $totalOpus 组 OPUS-MT 语言包（强制全装 • $installedOpusCount / $totalOpus 已安装）"
                                                    ),
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    pickText(
                                                        lang,
                                                        "合計約 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 涵蓋中/英/日/韓/歐/越/阿主流雙語，2 槽 LRU 快取極速切換、0 MB 顯存",
                                                        "Total ~${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • Covers ZH/EN/JA/KO/EU/VI/AR pairs with 2-slot LRU cache & 0 MB VRAM",
                                                        "合計約 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 主要語系を一括カバー（2スロットLRU・VRAM 0 MB）",
                                                        "합계 약 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 주요 언어 일괄 지원 (2슬롯 LRU • 0 MB VRAM)",
                                                        "合计约 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 覆盖中/英/日/韩/欧/越/阿主流双语，2 槽 LRU 极速切换"
                                                    ),
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            when {
                                                ct2BatchDownload.isDownloading -> OutlinedButton(onClick = onCancelAllOpusDownloads) {
                                                    Text(strings.cancel, fontSize = 11.5.sp)
                                                }
                                                !allOpusInstalled -> Button(onClick = onDownloadAllOpusPacks) {
                                                    Text(
                                                        pickText(lang, "一鍵全裝", "Install All", "一括導入", "일괄 설치", "一键全装"),
                                                        fontSize = 11.5.sp
                                                    )
                                                }
                                                else -> Text(
                                                    pickText(lang, "✓ 全部已就緒", "✓ All Ready", "✓ 全件完了", "✓ 모두 준비됨", "✓ 全部已就绪"),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color(0xFF34D399)
                                                )
                                            }
                                            if (installedOpusCount > 0 && !ct2BatchDownload.isDownloading) {
                                                TextButton(onClick = onDeleteAllOpusPacks) {
                                                    Text(
                                                        pickText(lang, "移除全部", "Delete All", "全削除", "모두 삭제", "移除全部"),
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                        if (ct2BatchDownload.isDownloading) {
                                            LinearProgressIndicator(progress = { ct2BatchDownload.progressFraction }, modifier = Modifier.fillMaxWidth())
                                            val curLabel = ct2BatchDownload.currentPack?.shortBadgeZh ?: ""
                                            Text(
                                                "${ct2BatchDownload.completedCount}/${ct2BatchDownload.totalCount} • $curLabel • ${LatencyFormatter.formatBytes(ct2BatchDownload.speedBytesPerSec)}/s",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        } else if (ct2BatchDownload.error != null) {
                                            Text(ct2BatchDownload.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showOpusPacks = !showOpusPacks }
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        pickText(
                                            lang,
                                            "檢視 $totalOpus 組語言包明細",
                                            "Inspect $totalOpus Individual Packs",
                                            "$totalOpus パックの詳細を表示",
                                            "$totalOpus 개 팩 상세 보기",
                                            "查看 $totalOpus 组语言包明细"
                                        ),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        if (showOpusPacks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }

                                AnimatedVisibility(visible = showOpusPacks) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Ct2ModelPack.opusQuickPacks.forEach { pack ->
                                            Ct2PackRow(
                                                pack = pack,
                                                installed = pack in installedCt2Packs,
                                                dp = ct2Downloads[pack],
                                                onDownload = { onDownloadCt2Pack(pack) },
                                                onCancel = { onCancelCt2Download(pack) },
                                                onDelete = { onDeleteCt2Pack(pack) }
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        if (customCt2ModelDir.isNotBlank()) customCt2ModelDir else pickText(
                                            lang,
                                            "免裝 Python • 原生 C++ cohere-ct2-worker v2.0.0（2 槽 LRU 快取）",
                                            "Zero Python • Native C++ cohere-ct2-worker v2.0.0 (2-slot LRU cache)",
                                            "Python 不要 • ネイティブ C++ cohere-ct2-worker v2.0.0",
                                            "Python 불필요 • 네이티브 C++ cohere-ct2-worker v2.0.0",
                                            "免装 Python • 原生 C++ cohere-ct2-worker v2.0.0（2 槽 LRU 缓存）"
                                        ),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomCt2Dir) {
                                        Text(
                                            pickText(lang, "自訂 CT2 資料夾…", "Custom CT2 Folder…", "CT2 フォルダ指定…", "CT2 폴더 선택…", "自定义 CT2 文件夹…"),
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }

                            isM2mCt2Selected -> {
                                if (ct2Snap.isRunning || ct2Snap.lastError != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (ct2Snap.lastError != null) {
                                                "⚠ ${ct2Snap.lastError}"
                                            } else {
                                                "● ${ct2Snap.loadedPack?.shortBadgeZh ?: "M2M100 CT2"} (0 MB VRAM)"
                                            },
                                            fontSize = 12.sp,
                                            color = if (ct2Snap.lastError != null) Color(0xFFFDE68A) else Color(0xFF34D399),
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (ct2Snap.isRunning) {
                                            OutlinedButton(onClick = onUnloadCt2) { Text(strings.unload, fontSize = 11.sp) }
                                        }
                                    }
                                }
                                Ct2PackRow(
                                    pack = Ct2ModelPack.M2M100_418M,
                                    installed = Ct2ModelPack.M2M100_418M in installedCt2Packs,
                                    dp = ct2Downloads[Ct2ModelPack.M2M100_418M],
                                    onDownload = { onDownloadCt2Pack(Ct2ModelPack.M2M100_418M) },
                                    onCancel = { onCancelCt2Download(Ct2ModelPack.M2M100_418M) },
                                    onDelete = { onDeleteCt2Pack(Ct2ModelPack.M2M100_418M) }
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        if (customCt2ModelDir.isNotBlank()) customCt2ModelDir else pickText(
                                            lang,
                                            "單包支援 15 語直譯（無需英文樞紐）• 免裝 Python",
                                            "15-language direct single pack (no English pivot) • Zero Python",
                                            "15言語単一パック（英語ピボット不要）",
                                            "15개 언어 단일 팩 (영어 피벗 불필요)",
                                            "单包支持 15 语直译（无需英文枢纽）• 免装 Python"
                                        ),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomCt2Dir) {
                                        Text(
                                            pickText(lang, "自訂 CT2 資料夾…", "Custom CT2 Folder…", "CT2 フォルダ指定…", "CT2 폴더 선택…", "自定义 CT2 文件夹…"),
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }

                            isMarianSelected -> {
                                val totalMarian = MarianModelPack.entries.size
                                val installedMarianCount = MarianModelPack.entries.count { it in installedMarianPacks }
                                val allMarianInstalled = installedMarianCount == totalMarian
                                val marianApproxBytes = remember { MarianModelPack.entries.sumOf { it.totalApproxBytes } }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    pickText(
                                                        lang,
                                                        "一鍵全裝全部 $totalMarian 組 MarianMT INT8 語言包（$installedMarianCount / $totalMarian 已安裝）",
                                                        "One-Click Full Bundle: All $totalMarian MarianMT Packs ($installedMarianCount / $totalMarian installed)",
                                                        "全 $totalMarian 件 MarianMT パック一括導入（$installedMarianCount / $totalMarian）",
                                                        "MarianMT 전체 $totalMarian 개 팩 일괄 설치 ($installedMarianCount / $totalMarian)",
                                                        "一键全装全部 $totalMarian 组 MarianMT INT8 语言包（$installedMarianCount / $totalMarian 已安装）"
                                                    ),
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    pickText(
                                                        lang,
                                                        "合計約 ${LatencyFormatter.formatBytes(marianApproxBytes)} • 6 層輕量 INT8 ONNX，相容性極佳、0 MB 顯存",
                                                        "Total ~${LatencyFormatter.formatBytes(marianApproxBytes)} • Lightweight 6-layer INT8 ONNX, 0 MB VRAM",
                                                        "合計約 ${LatencyFormatter.formatBytes(marianApproxBytes)} • 軽量 6 層 INT8 ONNX",
                                                        "합계 약 ${LatencyFormatter.formatBytes(marianApproxBytes)} • 경량 6계층 INT8 ONNX",
                                                        "合计约 ${LatencyFormatter.formatBytes(marianApproxBytes)} • 轻量 6 层 INT8 ONNX，0 MB 显存"
                                                    ),
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            when {
                                                marianBatchDownload.isDownloading -> OutlinedButton(onClick = onCancelAllMarianDownloads) {
                                                    Text(strings.cancel, fontSize = 11.5.sp)
                                                }
                                                !allMarianInstalled -> Button(onClick = onDownloadAllMarianPacks) {
                                                    Text(pickText(lang, "一鍵全裝", "Install All", "一括導入", "일괄 설치", "一键全装"), fontSize = 11.5.sp)
                                                }
                                                else -> Text(
                                                    pickText(lang, "✓ 全部已就緒", "✓ All Ready", "✓ 全件完了", "✓ 모두 준비됨", "✓ 全部已就绪"),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color(0xFF34D399)
                                                )
                                            }
                                            if (installedMarianCount > 0 && !marianBatchDownload.isDownloading) {
                                                TextButton(onClick = onDeleteAllMarianPacks) {
                                                    Text(pickText(lang, "移除全部", "Delete All", "全削除", "모두 삭제", "移除全部"), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                        if (marianBatchDownload.isDownloading) {
                                            LinearProgressIndicator(progress = { marianBatchDownload.progressFraction }, modifier = Modifier.fillMaxWidth())
                                            val curLabel = marianBatchDownload.currentPack?.shortBadge(lang) ?: ""
                                            Text(
                                                "${marianBatchDownload.completedCount}/${marianBatchDownload.totalCount} • $curLabel • ${LatencyFormatter.formatBytes(marianBatchDownload.speedBytesPerSec)}/s",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        } else if (marianBatchDownload.error != null) {
                                            Text(marianBatchDownload.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showMarianPacks = !showMarianPacks }
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        pickText(lang, "檢視 $totalMarian 組 MarianMT 語言包明細", "Inspect $totalMarian MarianMT Packs", "$totalMarian パックの詳細", "$totalMarian 개 팩 상세 보기", "查看 $totalMarian 组 MarianMT 语言包明细"),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        if (showMarianPacks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }

                                AnimatedVisibility(visible = showMarianPacks) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MarianModelPack.entries.forEach { pack ->
                                            val installed = pack in installedMarianPacks
                                            val dp = marianDownloads[pack]
                                            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)) {
                                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Column(Modifier.weight(1f)) {
                                                            Text(pack.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                                            Text(
                                                                if (installed) "${pack.subtitle(lang)} • ${strings.marianInstalledReady}" else pack.subtitle(lang),
                                                                fontSize = 11.sp,
                                                                color = if (installed) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                        when {
                                                            dp?.isDownloading == true -> OutlinedButton(onClick = { onCancelMarianDownload(pack) }) { Text(strings.cancel, fontSize = 11.sp) }
                                                            !installed -> Button(onClick = { onDownloadMarianPack(pack) }) { Text("${strings.download} (${LatencyFormatter.formatBytes(pack.totalApproxBytes)})", fontSize = 11.sp) }
                                                            else -> TextButton(onClick = { onDeleteMarianPack(pack) }) { Text(strings.remove, fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                                                        }
                                                    }
                                                    if (dp?.isDownloading == true) {
                                                        LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                                                    } else if (dp?.error != null) {
                                                        Text(dp.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            isOnnxMtSelected -> {
                                if (mtLoadError != null) {
                                    Text("⚠ $mtLoadError", fontSize = 11.5.sp, color = Color(0xFFFDE68A))
                                }
                                LocalTranslationModelVariant.entries.forEach { variant ->
                                    val downloaded = remember(mtModelRevision, customMtModelDir, variant) {
                                        variant.isDownloaded(customDirOverride = customMtModelDir)
                                    }
                                    val dp = mtDownloads[variant]
                                    val isLoaded = mtActive == variant
                                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)) {
                                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(variant.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                                    Text(
                                                        if (isLoaded) "${variant.subtitle(lang)} • $mtProviderLabel" else variant.subtitle(lang),
                                                        fontSize = 11.sp,
                                                        color = if (isLoaded) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (!variant.isBuiltInDownload) {
                                                    OutlinedButton(onClick = onPickCustomMtModelDir) { Text(strings.chooseFolder, fontSize = 11.sp) }
                                                } else if (!downloaded && dp?.isDownloading != true) {
                                                    Button(onClick = { onDownloadMtModel(variant) }) { Text("${strings.download} (${LatencyFormatter.formatBytes(variant.totalApproxBytes)})", fontSize = 11.sp) }
                                                }
                                                if (dp?.isDownloading == true) {
                                                    OutlinedButton(onClick = { onCancelMtDownload(variant) }) { Text(strings.cancel, fontSize = 11.sp) }
                                                }
                                                if (downloaded) {
                                                    if (isLoaded) {
                                                        OutlinedButton(onClick = onUnloadMtModel) { Text(strings.unload, fontSize = 11.sp) }
                                                    } else {
                                                        Button(enabled = !isLoadingMt, onClick = { onLoadMtModel(variant) }) { Text(if (isLoadingMt) strings.loading else strings.load, fontSize = 11.sp) }
                                                    }
                                                    if (variant.isBuiltInDownload) {
                                                        TextButton(onClick = { onDeleteMtModel(variant) }) { Text(strings.delete, fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                                                    }
                                                }
                                            }
                                            if (dp?.isDownloading == true) {
                                                LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                                            } else if (dp?.error != null) {
                                                Text(dp.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }

                            isHyMt3Selected -> {
                                if (ggufSnap.isRunning || ggufSnap.isStarting || ggufSnap.lastError != null) {
                                    val statusText = when {
                                        ggufSnap.lastError != null -> "⚠ ${ggufSnap.lastError}"
                                        ggufSnap.isStarting -> pickText(lang, "正在啟動內建引擎（llama-server）…", "Starting built-in engine (llama-server)…", "内蔵エンジン起動中…", "내장 엔진 시작 중…", "正在启动内置引擎…")
                                        else -> "● ${ggufSnap.activeBackendLabel}"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            statusText,
                                            fontSize = 12.sp,
                                            color = if (ggufSnap.lastError != null) Color(0xFFFDE68A) else Color(0xFF34D399),
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (ggufSnap.isRunning) {
                                            OutlinedButton(onClick = onUnloadGguf) { Text(strings.unload, fontSize = 11.sp) }
                                        }
                                    }
                                }
                                EmbeddedGgufModelVariant.hyMt3BuiltIn.forEach { variant ->
                                    GgufVariantRow(
                                        variant = variant,
                                        isSelected = ggufVariant == variant,
                                        isRunning = ggufSnap.isRunning && ggufSnap.activeVariant == variant,
                                        ggufRevision = ggufRevision,
                                        customGgufPath = customGgufPath,
                                        dp = ggufDownloads[variant],
                                        onSelect = { onSelectGgufVariant(variant) },
                                        onDownload = { onDownloadGguf(variant) },
                                        onCancel = { onCancelGguf(variant) },
                                        onDelete = { onDeleteGguf(variant) },
                                        onUnload = onUnloadGguf
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        if (ggufVariant == EmbeddedGgufModelVariant.CUSTOM_GGUF && customGgufPath.isNotBlank()) {
                                            customGgufPath
                                        } else {
                                            pickText(lang, "免裝 Ollama • 自動使用 Vulkan / Metal GPU", "No Ollama required • Auto Vulkan / Metal GPU", "Ollama 不要 • Vulkan / Metal 自動", "Ollama 불필요 • Vulkan / Metal 자동", "免装 Ollama • 自动使用 Vulkan / Metal GPU")
                                        },
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomGgufFile) {
                                        Text(
                                            pickText(lang, "匯入本機 .gguf…", "Import .gguf…", ".gguf 読込…", ".gguf 불러오기…", "导入本地 .gguf…"),
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }

                            isGemmaSelected -> {
                                if (ggufSnap.isRunning || ggufSnap.isStarting || ggufSnap.lastError != null) {
                                    val statusText = when {
                                        ggufSnap.lastError != null -> "⚠ ${ggufSnap.lastError}"
                                        ggufSnap.isStarting -> pickText(lang, "正在啟動內建引擎（llama-server）…", "Starting built-in engine (llama-server)…", "内蔵エンジン起動中…", "내장 엔진 시작 중…", "正在启动内置引擎…")
                                        else -> "● ${ggufSnap.activeBackendLabel}"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            statusText,
                                            fontSize = 12.sp,
                                            color = if (ggufSnap.lastError != null) Color(0xFFFDE68A) else Color(0xFF34D399),
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (ggufSnap.isRunning) {
                                            OutlinedButton(onClick = onUnloadGguf) { Text(strings.unload, fontSize = 11.sp) }
                                        }
                                    }
                                }
                                val gemma = EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M
                                GgufVariantRow(
                                    variant = gemma,
                                    isSelected = ggufVariant == gemma,
                                    isRunning = ggufSnap.isRunning && ggufSnap.activeVariant == gemma,
                                    ggufRevision = ggufRevision,
                                    customGgufPath = customGgufPath,
                                    dp = ggufDownloads[gemma],
                                    onSelect = { onSelectGgufVariant(gemma) },
                                    onDownload = { onDownloadGguf(gemma) },
                                    onCancel = { onCancelGguf(gemma) },
                                    onDelete = { onDeleteGguf(gemma) },
                                    onUnload = onUnloadGguf
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        if (ggufVariant == EmbeddedGgufModelVariant.CUSTOM_GGUF && customGgufPath.isNotBlank()) {
                                            customGgufPath
                                        } else {
                                            pickText(lang, "採用原生 Gemma 3 翻譯模板 • 適合 6–10 GB+ 顯存 GPU", "Uses native Gemma 3 translation prompt • Best on 6–10 GB+ VRAM GPUs", "Gemma 3 翻訳テンプレート使用 • VRAM 6–10 GB 以上推奨", "네이티브 Gemma 3 번역 템플릿 • 6–10 GB+ VRAM GPU 권장", "采用原生 Gemma 3 翻译模板 • 适合 6–10 GB+ 显存 GPU")
                                        },
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomGgufFile) {
                                        Text(
                                            pickText(lang, "匯入本機 .gguf…", "Import .gguf…", ".gguf 読込…", ".gguf 불러오기…", "导入本地 .gguf…"),
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }

                            isGoogleSelected -> {
                                Text(
                                    pickText(
                                        lang,
                                        "● 0 MB 記憶體／顯存佔用，透過 Google 線上直譯快速輸出；斷線或受限時將自動回退至已下載的離線引擎。",
                                        "● 0 MB RAM/VRAM footprint using Google Direct online; automatically falls back to downloaded offline engines if unavailable.",
                                        "● RAM/VRAM 消費 0 MB。障害時は導入済みのオフラインエンジンへ自動フォールバックします。",
                                        "● RAM/VRAM 0 MB 사용. 네트워크 오류 시 설치된 오프라인 엔진으로 자동 전환됩니다.",
                                        "● 0 MB 内存/显存占用，使用 Google 在线直译；断线或受限时自动回退至已下载的离线引擎。"
                                    ),
                                    fontSize = 12.sp,
                                    color = Color(0xFF34D399)
                                )
                            }

                            isAppleSelected -> {
                                Text(strings.appleOfflineDescMac, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            isExternalBackend -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        pickText(
                                            lang,
                                            "目前使用外部引擎：${translatorBackend.displayName(lang)}",
                                            "Currently using external engine: ${translatorBackend.displayName(lang)}",
                                            "外部エンジン使用中：${translatorBackend.displayName(lang)}",
                                            "외부 엔진 사용 중: ${translatorBackend.displayName(lang)}",
                                            "当前使用外部引擎：${translatorBackend.displayName(lang)}"
                                        ),
                                        fontSize = 12.sp,
                                        color = Color(0xFFFDE68A),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(onClick = { selectedSubTab = SettingsSubTab.ADVANCED }) {
                                        Text(
                                            pickText(lang, "前往③進階與外接", "Open ③ Advanced", "③詳細設定へ", "③고급 설정 열기", "前往③进阶与外接"),
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2b. Built-in On-Device Translation Benchmark & Recommendation Card
                    BenchmarkPanelCard(
                        report = benchmarkReport,
                        isRunning = isBenchmarkRunning,
                        onRunBenchmark = onRunBenchmark,
                        onApplyRecommendation = onApplyBenchmarkRecommendation
                    )

                    // 3. Compact Unified Speech Recognition (ASR) Card
                    SectionCard(strings.sectionSpeechModels) {
                        if (engineLoadError != null) {
                            Text("⚠ $engineLoadError", fontSize = 12.sp, color = Color(0xFFFDE68A))
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DesktopModelVariant.entries.forEach { variant ->
                                val downloaded = remember(modelRevision, customModelDir, variant) {
                                    variant.isDownloaded(customDirOverride = customModelDir)
                                }
                                val isLoaded = engineActive == variant
                                val shortName = when (variant) {
                                    DesktopModelVariant.COHERE_2_NANO_INT8 -> "Nano INT8"
                                    DesktopModelVariant.COHERE_2_NANO_FP32 -> "Nano FP32 GPU"
                                    DesktopModelVariant.COHERE_2_FULL_INT8 -> "Full INT8"
                                    DesktopModelVariant.CUSTOM_LOCAL -> pickText(lang, "自訂資料夾", "Custom Folder", "カスタム", "사용자 지정", "自定义文件夹")
                                }
                                val badge = when {
                                    isLoaded -> "● $shortName"
                                    downloaded -> "✓ $shortName"
                                    else -> shortName
                                }
                                FilterChip(
                                    selected = inspectedAsrVariant == variant,
                                    onClick = { inspectedAsrVariant = variant },
                                    label = { Text(badge, fontSize = 12.sp) }
                                )
                            }
                        }

                        val variant = inspectedAsrVariant
                        val downloaded = remember(modelRevision, customModelDir, variant) {
                            variant.isDownloaded(customDirOverride = customModelDir)
                        }
                        val dp = downloads[variant]
                        val isLoaded = engineActive == variant

                        ModelGuideInfoCard(spec = DesktopModelGuideCatalog.asrGuide(variant, lang))

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(variant.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                        Text(
                                            if (isLoaded) "${variant.subtitle(lang)} • ${strings.inUse}: $engineProviderLabel" else variant.subtitle(lang),
                                            fontSize = 11.5.sp,
                                            color = if (isLoaded) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (!variant.isBuiltInDownload && customModelDir.isNotBlank()) {
                                            Text(customModelDir, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    if (!variant.isBuiltInDownload) {
                                        OutlinedButton(onClick = onPickCustomModelDir) { Text(strings.chooseFolder, fontSize = 12.sp) }
                                    } else if (!downloaded && dp?.isDownloading != true) {
                                        Button(onClick = { onDownloadModel(variant) }) {
                                            Text("${strings.download} (${LatencyFormatter.formatBytes(variant.totalApproxBytes)})", fontSize = 12.sp)
                                        }
                                    }
                                    if (dp?.isDownloading == true) {
                                        OutlinedButton(onClick = { onCancelDownload(variant) }) { Text(strings.cancel, fontSize = 12.sp) }
                                    }
                                    if (downloaded) {
                                        if (isLoaded) {
                                            OutlinedButton(onClick = onUnloadModel) { Text(strings.unload, fontSize = 12.sp) }
                                        } else {
                                            Button(enabled = !isLoadingEngine, onClick = { onLoadModel(variant) }) {
                                                Text(if (isLoadingEngine) strings.loading else strings.load, fontSize = 12.sp)
                                            }
                                        }
                                        if (variant.isBuiltInDownload) {
                                            TextButton(onClick = { onDeleteModel(variant) }) {
                                                Text(strings.delete, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                                if (dp?.isDownloading == true) {
                                    LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                                    Text(
                                        "${dp.currentFileName} • ${(dp.progressFraction * 100).roundToInt()}% • ${LatencyFormatter.formatBytes(dp.speedBytesPerSec)}/s",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else if (dp?.error != null) {
                                    Text(dp.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }

                SettingsSubTab.AUDIO_OVERLAY -> {
                    // Overlay preferences
                    SectionCard(strings.overlaySectionTitle(overlayFontSizeSp.roundToInt())) {
                        SettingSwitch(strings.overlayShowOriginalTitle, overlayShowOriginal, onOverlayShowOriginalChanged)
                        SettingSwitch(strings.overlayClickThroughTitle, overlayClickThrough, onOverlayClickThroughChanged)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(strings.overlayWidthLabel, fontSize = 13.sp)
                            FilterChip(
                                selected = overlayWidthPreset == "compact",
                                onClick = { onOverlayWidthPresetChanged("compact") },
                                label = { Text(strings.overlayWidthCompact, fontSize = 12.sp) }
                            )
                            FilterChip(
                                selected = overlayWidthPreset == "wide",
                                onClick = { onOverlayWidthPresetChanged("wide") },
                                label = { Text(strings.overlayWidthWide, fontSize = 12.sp) }
                            )
                            FilterChip(
                                selected = overlayWidthPreset == "ultra_wide",
                                onClick = { onOverlayWidthPresetChanged("ultra_wide") },
                                label = { Text(strings.overlayWidthUltraWide, fontSize = 12.sp) }
                            )
                            Spacer(Modifier.weight(1f))
                            OutlinedButton(onClick = onResetOverlayPosition) {
                                Text(strings.overlayResetPosition, fontSize = 12.sp)
                            }
                        }
                    }

                    // VAD & Transcript Style
                    SectionCard(strings.sectionVadDesktop) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(strings.transcriptStyleLabel, fontSize = 13.sp)
                            DropdownSelector(
                                label = transcriptMode.displayName(lang),
                                items = TranscriptMode.entries.map { it.displayName(lang) to it },
                                onSelected = onTranscriptModeChanged
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                onVadHangoverChanged(240); onVadHardSplitChanged(3_000); onLiveInterimChanged(true)
                            }) { Text(strings.presetUltraFast) }
                            OutlinedButton(onClick = {
                                onVadHangoverChanged(300); onVadHardSplitChanged(3_800); onLiveInterimChanged(true)
                            }) { Text(strings.presetBalanced) }
                            OutlinedButton(onClick = {
                                onVadHangoverChanged(450); onVadHardSplitChanged(5_200); onLiveInterimChanged(false)
                            }) { Text(strings.presetStable) }
                        }
                        SettingSwitch(strings.liveInterimTitle, liveInterim, onLiveInterimChanged)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showAdvancedVad = !showAdvancedVad }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                pickText(
                                    lang,
                                    "進階 VAD 與過濾參數",
                                    "Advanced VAD & Filter Parameters",
                                    "詳細 VAD・フィルタ設定",
                                    "고급 VAD 및 필터 매개변수",
                                    "进阶 VAD 与过滤参数"
                                ),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                if (showAdvancedVad) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        AnimatedVisibility(visible = showAdvancedVad) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val thStr = String.format(Locale.US, "%.2f", vadThreshold)
                                Text(
                                    pickText(
                                        lang,
                                        "Silero VAD 靈敏度：$thStr | 停頓切句：${vadHangoverMs}ms | 最長強制切句：${vadHardSplitMs}ms",
                                        "Silero VAD threshold: $thStr | Pause split: ${vadHangoverMs}ms | Hard split: ${vadHardSplitMs}ms",
                                        "Silero VAD 感度: $thStr | 無音区切り: ${vadHangoverMs}ms | 最大分割: ${vadHardSplitMs}ms",
                                        "Silero VAD 민감도: $thStr | 정지 분할: ${vadHangoverMs}ms | 최대 강제 분할: ${vadHardSplitMs}ms",
                                        "Silero VAD 灵敏度：$thStr | 停顿切句：${vadHangoverMs}ms | 最长强制切句：${vadHardSplitMs}ms"
                                    ),
                                    fontSize = 12.sp
                                )
                                Slider(value = vadThreshold, onValueChange = onVadThresholdChanged, valueRange = 0.25f..0.75f)
                                Slider(value = vadHangoverMs.toFloat(), onValueChange = { onVadHangoverChanged(it.roundToInt()) }, valueRange = 180f..1000f)
                                Slider(value = vadHardSplitMs.toFloat(), onValueChange = { onVadHardSplitChanged(it.roundToInt()) }, valueRange = 2500f..9000f)
                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                                Text(strings.advancedFiltersNote, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                SettingSwitch(strings.stickyAutoTitle, stickyAuto, onStickyAutoChanged)
                                SettingSwitch(strings.repGuardTitle, repGuard, onRepGuardChanged)
                                SettingSwitch(strings.sanitizerTitle, sanitizer, onSanitizerChanged)
                                SettingSwitch(strings.strictVadTitle, strictVad, onStrictVadChanged)
                            }
                        }
                    }
                }

                SettingsSubTab.ADVANCED -> {
                    // 1. UI Language
                    SectionCard(strings.uiLanguageLabel) {
                        Text(strings.uiLanguageSubtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppUiLanguage.entries.forEach { option ->
                                FilterChip(
                                    selected = uiLanguage == option,
                                    onClick = { onUiLanguageSelected(option) },
                                    label = { Text(option.nativeName, fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    // 2. Idle auto-unload timer
                    SectionCard(
                        pickText(
                            lang,
                            "閒置自動卸載逾時",
                            "Idle Auto-Unload Timeout",
                            "アイドル自動解放タイムアウト",
                            "유휴 자동 해제 대기 시간",
                            "闲置自动卸载超时"
                        )
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1, 3, 5, 10, 0).forEach { mins ->
                                val label = if (mins == 0) {
                                    pickText(lang, "關閉", "Off", "オフ", "꺼짐", "关闭")
                                } else {
                                    pickText(lang, "${mins} 分鐘", "${mins} min", "${mins}分", "${mins}분", "${mins} 分钟")
                                }
                                FilterChip(
                                    selected = autoUnloadIdleMinutes == mins,
                                    onClick = { onAutoUnloadIdleMinutesChanged(mins) },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                        Text(
                            pickText(
                                lang,
                                "閒置後會先卸載翻譯模型釋放 VRAM/RAM；語音模型則於約 2 倍時間後自動卸載，下次開始辨識會自動重載。",
                                "Translators unload first when idle to free VRAM/RAM; speech ASR unloads after ~2x timeout and reloads transparently on next start.",
                                "翻訳モデルが先に解放され、音声モデルは約2倍のアイドル後に解放されます（次回開始時に自動再読込）。",
                                "유휴 시 번역 모델이 먼저 해제되며 음성 모델은 약 2배 시간 후 해제됩니다(다음 시작 시 자동 재로딩).",
                                "闲置后会先卸载翻译模型释放显存/内存；语音模型约 2 倍时间后自动卸载，下次开始识别自动重载。"
                            ),
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // 3. Advanced GPU & ONNX Runtime Overrides
                    SectionCard(strings.sectionInference) {
                        if (isWindows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    pickText(lang, "偵測到的顯示卡（AMD / NVIDIA / Intel）", "Detected GPUs (AMD / NVIDIA / Intel)", "検出 GPU", "감지된 GPU", "检测到的显卡"),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(onClick = onRefreshGpus) {
                                    Text(pickText(lang, "重新偵測", "Refresh", "再検出", "다시 감지", "重新检测"), fontSize = 12.sp)
                                }
                            }
                            if (physicalGpus.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    physicalGpus.forEach { gpu ->
                                        val badgeColor = when (gpu.vendor) {
                                            GpuVendor.AMD -> Color(0xFFEF4444)
                                            GpuVendor.NVIDIA -> Color(0xFF22C55E)
                                            GpuVendor.INTEL -> Color(0xFF38BDF8)
                                            else -> Color(0xFF94A3B8)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = badgeColor.copy(alpha = 0.14f),
                                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Surface(shape = RoundedCornerShape(4.dp), color = badgeColor.copy(alpha = 0.85f)) {
                                                    Text(
                                                        gpu.vendor.label,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                    )
                                                }
                                                Text(gpu.displayLabel(), fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(strings.executionBackendLabel, fontSize = 13.sp)
                            DropdownSelector(
                                label = epMode.displayName(lang),
                                items = DesktopExecutionProvider.listForHost().map { it.displayName(lang) to it },
                                onSelected = onEpModeChanged
                            )
                        }
                        Text(epMode.description(lang), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        if (isWindows && epMode != DesktopExecutionProvider.CPU && physicalGpus.isNotEmpty()) {
                            val autoAdapterLabel = pickText(lang, "自動選擇（優先獨立顯卡）", "Auto (Prefer Discrete GPU)", "自動選択（外部 GPU 優先）", "자동 선택 (외장 GPU 우선)", "自动选择（优先独立显卡）")
                            val selectedGpuLabel = if (preferredGpuAdapterKey == "auto") {
                                autoAdapterLabel
                            } else {
                                physicalGpus.firstOrNull { it.adapterKey == preferredGpuAdapterKey }?.displayLabel() ?: autoAdapterLabel
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(pickText(lang, "指定顯卡", "Preferred GPU", "使用 GPU", "선호 GPU", "指定显卡"), fontSize = 13.sp)
                                DropdownSelector(
                                    label = selectedGpuLabel,
                                    items = listOf(autoAdapterLabel to "auto") + physicalGpus.map { it.displayLabel() to it.adapterKey },
                                    onSelected = onPreferredGpuAdapterChanged
                                )
                            }
                        }

                        if (engineActive != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(enabled = !isLoadingEngine, onClick = onReloadActiveModel) {
                                    Text(
                                        if (isLoadingEngine) strings.loading else pickText(lang, "套用並重新載入目前模型", "Apply & Reload Model", "適用して再読込", "적용 및 다시 불러오기", "应用并重新加载当前模型"),
                                        fontSize = 12.sp
                                    )
                                }
                                Text("${strings.inUse}: $engineProviderLabel", fontSize = 12.sp, color = Color(0xFF34D399))
                            }
                        }

                        if (isWindows) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                            val cudaParts = buildList {
                                if (systemCudaInfo.hasCuda13) add("CUDA 13 ✓")
                                if (systemCudaInfo.hasCuda12) add("CUDA 12 ✓")
                                if (systemCudaInfo.hasCudnn9) add("cuDNN 9 ✓")
                            }
                            Text(
                                if (cudaParts.isEmpty()) {
                                    pickText(lang, "系統 CUDA Toolkit：未偵測到（WebGPU 與 Hy-MT3 Vulkan 仍可免裝驅動直接使用）", "System CUDA Toolkit: Not detected (WebGPU & Vulkan work out of the box)", "CUDA Toolkit: 未検出（WebGPU / Vulkan はそのまま動作）", "시스템 CUDA Toolkit: 감지되지 않음 (WebGPU/Vulkan 바로 사용 가능)", "系统 CUDA Toolkit：未检测到（WebGPU 与 Vulkan 仍可直接使用）")
                                } else {
                                    "Detected: ${cudaParts.joinToString(" • ")}"
                                },
                                fontSize = 11.5.sp,
                                color = if (systemCudaInfo.hasAnyCuda) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            listOf(
                                DesktopGpuPluginPack.WEBGPU,
                                DesktopGpuPluginPack.OPENVINO,
                                DesktopGpuPluginPack.CUDA_13,
                                DesktopGpuPluginPack.CUDA_12
                            ).forEach { pack ->
                                val isBundled = remember(gpuPluginRevision, pack) { DesktopGpuRuntimeManager.isPluginBundled(pack) }
                                val isInstalled = remember(gpuPluginRevision, pack) { DesktopGpuRuntimeManager.isPluginInstalled(pack) }
                                val dp = gpuPluginDownloads[pack]
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    when (pack) {
                                                        DesktopGpuPluginPack.WEBGPU -> "WebGPU 0.6.0 (AMD / NVIDIA / Intel)"
                                                        DesktopGpuPluginPack.OPENVINO -> "Intel OpenVINO™ 1.9.0"
                                                        DesktopGpuPluginPack.CUDA_13 -> "NVIDIA CUDA 13 Plugin EP 0.4.0"
                                                        DesktopGpuPluginPack.CUDA_12 -> "NVIDIA CUDA 12 Plugin EP 0.4.0"
                                                    },
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            when {
                                                dp?.isDownloading == true -> OutlinedButton(onClick = { onCancelGpuPlugin(pack) }) {
                                                    Text(strings.cancel, fontSize = 11.sp)
                                                }
                                                isBundled -> Text(pickText(lang, "內建就緒", "Built-in", "同梱済み", "내장됨", "内置就绪"), fontSize = 11.sp, color = Color(0xFF6EE7B7))
                                                isInstalled -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(pickText(lang, "已安裝", "Installed", "導入済み", "설치됨", "已安装"), fontSize = 11.sp, color = Color(0xFF6EE7B7))
                                                    TextButton(onClick = { onDeleteGpuPlugin(pack) }) {
                                                        Text(strings.remove, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                                else -> Button(onClick = { onDownloadGpuPlugin(pack) }) {
                                                    Text("${strings.download} (${LatencyFormatter.formatBytes(pack.approxDownloadBytes)})", fontSize = 11.sp)
                                                }
                                            }
                                        }
                                        if (dp?.isDownloading == true) {
                                            if (dp.isExtracting) {
                                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                            } else {
                                                LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                                            }
                                        } else if (dp?.error != null) {
                                            Text(dp.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        Text(strings.cpuThreadsLabel(numThreads), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Slider(
                            value = numThreads.toFloat(),
                            onValueChange = { onThreadsChanged(it.roundToInt().coerceIn(1, 16)) },
                            valueRange = 1f..16f
                        )
                    }

                    // 4. External Translators (Ollama / LM Studio / Custom API)
                    SectionCard(
                        pickText(
                            lang,
                            "外部翻譯服務（Ollama / LM Studio / 自訂 API）",
                            "External Translators (Ollama / LM Studio / Custom API)",
                            "外部翻訳サービス（Ollama / LM Studio / API）",
                            "외부 번역 서비스 (Ollama / LM Studio / API)",
                            "外部翻译服务（Ollama / LM Studio / 自定义 API）"
                        )
                    ) {
                        Text(
                            pickText(
                                lang,
                                "OPUS-MT、M2M100-418M、MarianMT、NLLB-200/M2M100 ONNX、Hy-MT3、TranslateGemma 與 Apple 離線已整合至「① 語音與翻譯引擎」。此處僅保留需外接服務的選項。",
                                "OPUS-MT, M2M100-418M, MarianMT, NLLB-200/M2M100 ONNX, Hy-MT3, TranslateGemma, and Apple Offline are now directly in ① Speech & Translation. Only external services remain here.",
                                "内蔵エンジンは「① 音声と翻訳エンジン」に統合されました。ここは外部サービス専用です。",
                                "내장 엔진은 ① 음성 및 번역 엔진 탭으로 이동되었습니다. 여기는 외부 서비스 전용입니다.",
                                "内置引擎已整合至「① 语音与翻译引擎」。此处仅保留需外接服务的选项。"
                            ),
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val externalOptions = listOf(
                            DesktopTranslatorBackend.CUSTOM_API,
                            DesktopTranslatorBackend.LOCAL_LLM
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            externalOptions.forEach { opt ->
                                FilterChip(
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                    selected = translatorBackend == opt,
                                    onClick = { onTranslatorBackendChanged(opt) },
                                    label = { Text(opt.displayName(lang), fontSize = 11.5.sp) }
                                )
                            }
                        }

                        when (translatorBackend) {
                            DesktopTranslatorBackend.LOCAL_LLM -> {
                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LocalLlmServiceDetector.recommendedQwenModels(lang).forEach { (tag, label) ->
                                        FilterChip(
                                            modifier = Modifier.align(Alignment.CenterVertically),
                                            selected = localLlmModel.equals(tag, ignoreCase = true),
                                            onClick = {
                                                onLocalLlmModelChanged(tag)
                                                if (localLlmEndpoint.isBlank()) onLocalLlmEndpointChanged(LocalLlmServiceDetector.OLLAMA_CHAT_URL)
                                            },
                                            label = { Text(label, fontSize = 11.sp) }
                                        )
                                    }
                                    OutlinedButton(enabled = !isProbingLlm, onClick = onProbeLocalLlm) {
                                        Text(if (isProbingLlm) strings.llmDetecting else strings.llmDetectBtn, fontSize = 11.5.sp)
                                    }
                                }
                                val discoveredChoices = remember(llmDiscovery) {
                                    llmDiscovery?.services.orEmpty()
                                        .filter { it.isOnline }
                                        .flatMap { svc -> svc.models.map { m -> "${svc.providerName} • $m" to (svc.chatCompletionsUrl to m) } }
                                }
                                if (discoveredChoices.isNotEmpty()) {
                                    DropdownSelector(
                                        label = localLlmModel.ifBlank { strings.llmSelectInstalled },
                                        items = discoveredChoices,
                                        onSelected = { (url, model) ->
                                            onLocalLlmEndpointChanged(url)
                                            onLocalLlmModelChanged(model)
                                        }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = localLlmEndpoint,
                                        onValueChange = onLocalLlmEndpointChanged,
                                        label = { Text(strings.llmEndpointLabel) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.4f)
                                    )
                                    OutlinedTextField(
                                        value = localLlmModel,
                                        onValueChange = onLocalLlmModelChanged,
                                        label = { Text(strings.llmModelLabel) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            DesktopTranslatorBackend.CUSTOM_API -> {
                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                                OutlinedTextField(
                                    value = apiEndpoint,
                                    onValueChange = onApiEndpointChanged,
                                    label = { Text(strings.apiEndpointLabel) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = apiModel,
                                        onValueChange = onApiModelChanged,
                                        label = { Text(strings.apiModelLabel) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = apiKey,
                                        onValueChange = onApiKeyChanged,
                                        label = { Text(strings.apiKeyLabel) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GgufVariantRow(
    variant: EmbeddedGgufModelVariant,
    isSelected: Boolean,
    isRunning: Boolean,
    ggufRevision: Int,
    customGgufPath: String,
    dp: GgufDownloadProgress?,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onUnload: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val downloaded = remember(ggufRevision, customGgufPath, variant) {
        variant.isDownloaded(customPath = customGgufPath)
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(variant.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        variant.subtitle(lang),
                        fontSize = 11.sp,
                        color = if (isRunning) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                when {
                    dp?.isDownloading == true -> OutlinedButton(onClick = onCancel) { Text(strings.cancel, fontSize = 11.5.sp) }
                    !downloaded -> Button(onClick = onDownload) {
                        Text("${strings.download} (${LatencyFormatter.formatBytes(variant.approxBytes)})", fontSize = 11.5.sp)
                    }
                    else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isRunning) {
                            OutlinedButton(onClick = onUnload) { Text(strings.unload, fontSize = 11.5.sp) }
                        } else if (!isSelected) {
                            Button(onClick = onSelect) {
                                Text(pickText(lang, "使用", "Use", "使用", "사용", "使用"), fontSize = 11.5.sp)
                            }
                        } else {
                            Text(
                                pickText(lang, "已就緒", "Ready", "準備完了", "준비됨", "已就绪"),
                                fontSize = 11.5.sp,
                                color = Color(0xFF34D399),
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                        TextButton(onClick = onDelete) {
                            Text(strings.delete, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (dp?.isDownloading == true) {
                LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                val detail = if (dp.statusText.isNotBlank()) dp.statusText else {
                    "${(dp.progressFraction * 100).roundToInt()}% • ${LatencyFormatter.formatBytes(dp.speedBytesPerSec)}/s"
                }
                Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (dp?.error != null) {
                Text(dp.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun Ct2PackRow(
    pack: Ct2ModelPack,
    installed: Boolean,
    dp: Ct2DownloadProgress?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(pack.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    Text(
                        if (installed) "${pack.subtitle(lang)} • ${strings.marianInstalledReady}" else pack.subtitle(lang),
                        fontSize = 11.sp,
                        color = if (installed) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                when {
                    dp?.isDownloading == true -> OutlinedButton(onClick = onCancel) { Text(strings.cancel, fontSize = 11.sp) }
                    !installed -> Button(onClick = onDownload) {
                        Text("${strings.download} (${LatencyFormatter.formatBytes(pack.totalApproxBytes)})", fontSize = 11.sp)
                    }
                    else -> TextButton(onClick = onDelete) {
                        Text(strings.remove, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (dp?.isDownloading == true) {
                LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                Text(
                    "${dp.currentFileName} • ${(dp.progressFraction * 100).roundToInt()}% • ${LatencyFormatter.formatBytes(dp.speedBytesPerSec)}/s",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (dp?.error != null) {
                Text(dp.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}


@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun <T> DropdownSelector(
    label: String,
    items: List<Pair<String, T>>,
    onSelected: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items.forEach { (text, value) ->
                DropdownMenuItem(
                    text = { Text(text, fontSize = 13.sp) },
                    onClick = {
                        expanded = false
                        onSelected(value)
                    }
                )
            }
        }
    }
}

private fun copyToClipboard(text: String) {
    runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }
}

private fun pickFileDialog(title: String): File? {
    return runCatching {
        val fd = FileDialog(null as Frame?, title, FileDialog.LOAD)
        fd.isVisible = true
        val dir = fd.directory ?: return null
        val file = fd.file ?: return null
        File(dir, file)
    }.getOrNull()
}

private fun pickDirectoryDialog(title: String): File? {
    return runCatching {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = title
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }.getOrNull()
}

private fun saveTextFileDialog(title: String, defaultName: String, content: String): File? {
    return runCatching {
        val fd = FileDialog(null as Frame?, title, FileDialog.SAVE)
        fd.file = defaultName
        fd.isVisible = true
        val dir = fd.directory ?: return null
        val name = fd.file ?: return null
        val target = File(dir, name)
        target.writeText(content, Charsets.UTF_8)
        target
    }.getOrNull()
}
