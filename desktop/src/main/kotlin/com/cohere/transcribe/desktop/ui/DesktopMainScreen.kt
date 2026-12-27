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
import com.cohere.transcribe.desktop.model.DesktopModelVariant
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
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.service.DesktopLiveController
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.LocalLlmDiscoveryReport
import com.cohere.transcribe.desktop.translate.LocalLlmServiceDetector
import com.cohere.transcribe.desktop.translate.LocalTranslationDownloadProgress
import com.cohere.transcribe.desktop.translate.LocalTranslationModelVariant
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
    val localMtSnap by hub.localMtSnapshot.collectAsState()
    val installedMarianPacks by hub.marianTranslator.installedPacks.collectAsState()
    val marianDownloads by hub.marianTranslator.downloadProgress.collectAsState()
    val liveState by hub.liveOverlayState.collectAsState()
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
        probeLocalLlmServices(autoBindIfEmpty = true)
        hub.marianTranslator.refreshInstalledPacks()
        val prefVariant = hub.prefs.selectedModelVariant
        if (engineSnap.activeVariant == null && prefVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir)) {
            hub.loadModel(prefVariant, hub.prefs.executionProvider, hub.prefs.numThreads)
        }
        if (hub.marianTranslator.hasAnyInstalledPack) {
            scope.launch(Dispatchers.IO) {
                hub.marianTranslator.warmUp(hub.prefs.sourceLanguage, hub.prefs.targetLanguage, hub.prefs.numThreads)
            }
        }
        val prefMtVariant = hub.prefs.selectedTranslationModelVariant
        if (localMtSnap.activeVariant == null && prefMtVariant.isDownloaded(customDirOverride = hub.prefs.customTranslationModelDir)) {
            hub.loadTranslationModel(prefMtVariant, hub.prefs.numThreads)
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
                            localMtSnap.isLoading -> strings.statusLocalMtLoading
                            translatorBackend == DesktopTranslatorBackend.MARIAN_MT ->
                                if (installedMarianPacks.isNotEmpty()) strings.statusMarianPacks(installedMarianPacks.size) else strings.statusNeedMarian
                            translatorBackend == DesktopTranslatorBackend.LOCAL_ONNX ->
                                if (localMtSnap.activeVariant != null) "● ${localMtSnap.activeVariant!!.shortBadge(lang)}" else strings.statusNeedNllb
                            translatorBackend == DesktopTranslatorBackend.LOCAL_LLM ->
                                if (localLlmModel.isNotBlank()) "● Qwen LLM ($localLlmModel)" else "● Qwen LLM"
                            translatorBackend == DesktopTranslatorBackend.GOOGLE_DIRECT && installedMarianPacks.isNotEmpty() ->
                                strings.statusHybridMarian
                            translatorBackend == DesktopTranslatorBackend.GOOGLE_DIRECT && localMtSnap.activeVariant != null ->
                                strings.statusHybridNllb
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

                Spacer(Modifier.height(8.dp))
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
                    hasActiveModel = engineSnap.activeVariant != null,
                    needsMarianPack = autoTranslate && translatorBackend == DesktopTranslatorBackend.MARIAN_MT && installedMarianPacks.isEmpty(),
                    onGoToModels = { selectedTab = DesktopTab.SETTINGS },
                    onClearFeed = { hub.clearLiveRecentLines() },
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
                        if (hub.engine == null) {
                            selectedTab = DesktopTab.SETTINGS
                            bannerMessage = strings.pleaseLoadModelFirst
                            return@LiveAndTranscribePane
                        }
                        scope.launch {
                            isProcessingMedia = true
                            mediaOrigText = ""
                            mediaTransText = ""
                            mediaStatus = strings.decodingAudio(targetFile.name)
                            val t0 = System.nanoTime()
                            try {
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
                    onClearAll = { hub.clearHistory() },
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
                        hub.prefs.translatorBackend = it
                        translationTestStatus = null
                        if (it == DesktopTranslatorBackend.LOCAL_LLM) {
                            probeLocalLlmServices(autoBindIfEmpty = true)
                        } else if (it == DesktopTranslatorBackend.MARIAN_MT) {
                            scope.launch(Dispatchers.IO) {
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
    onGoToModels: () -> Unit,
    onClearFeed: () -> Unit,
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

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Contextual Quick-Start Setup Card
        AnimatedVisibility(visible = !hasActiveModel || needsMarianPack) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0x22F59E0B)),
                border = BorderStroke(1.dp, Color(0x55F59E0B)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            strings.quickStartTitle,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color(0xFFFDE68A)
                        )
                        if (!hasActiveModel) {
                            Text(strings.quickStartNeedModel, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                        if (needsMarianPack) {
                            Text(strings.quickStartNeedMarian, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Button(onClick = onGoToModels) {
                        Text(strings.quickStartGoSettings, fontSize = 12.sp)
                    }
                }
            }
        }

        // Mode selector + Language row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            InputMode.entries.forEach { mode ->
                FilterChip(
                    selected = activeInputMode == mode,
                    onClick = { onInputModeSelected(mode) },
                    label = { Text(mode.shortLabel(lang), fontSize = 13.sp) },
                    leadingIcon = {
                        val icon = when (mode) {
                            InputMode.SYSTEM_AUDIO -> Icons.Rounded.GraphicEq
                            InputMode.MICROPHONE -> Icons.Rounded.Mic
                            InputMode.MEDIA_FILE -> Icons.Rounded.VideoFile
                        }
                        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
            }
            Spacer(Modifier.weight(1f))
            DropdownSelector(
                label = sourceLang.displayName(lang),
                items = CohereLanguage.entries.map { it.displayName(lang) to it },
                onSelected = onSourceLangSelected
            )
            IconButton(onClick = onSwapLanguages) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = strings.swapLanguages)
            }
            DropdownSelector(
                label = targetLang.displayName(lang),
                items = TargetLanguage.entries.map { it.displayName(lang) to it },
                onSelected = onTargetLangSelected
            )
        }

        // Control card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (activeInputMode != InputMode.MEDIA_FILE) {
                    val devices = if (activeInputMode == InputMode.SYSTEM_AUDIO) deviceCatalog.outputs else deviceCatalog.inputs
                    val selectedId = if (activeInputMode == InputMode.SYSTEM_AUDIO) outputDeviceId else inputDeviceId
                    val selectedName = devices.firstOrNull { it.id == selectedId }?.name
                        ?: if (selectedId == "default") strings.systemDefaultDevice else selectedId
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            if (activeInputMode == InputMode.SYSTEM_AUDIO) strings.outputDeviceLabel else strings.micDeviceLabel,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                        IconButton(onClick = onRefreshDevices) {
                            Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshDevices)
                        }
                        Spacer(Modifier.weight(1f))
                        if (!hasActiveModel) {
                            OutlinedButton(onClick = onGoToModels) { Text(strings.goToLoadModel) }
                        }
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
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = mediaPathInput,
                            onValueChange = onMediaPathChanged,
                            label = { Text(strings.mediaPathLabel) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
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

        // Live feed / media result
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(strings.originalTranscript, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.weight(1f))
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
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            strings.liveSubtitlesLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.weight(1f))
                        if (liveState.recentLines.isNotEmpty()) {
                            TextButton(onClick = onClearFeed) {
                                Text(strings.clearFeed, fontSize = 12.sp)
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
private fun HistoryAndExportPane(
    history: List<DesktopHistoryItem>,
    onCopy: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onExport: (List<DesktopHistoryItem>, Boolean) -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    var query by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf<InputMode?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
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
            title = { Text(strings.clearHistoryDialogTitle) },
            text = { Text(strings.clearHistoryDialogBody) },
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

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                Spacer(Modifier.width(6.dp))
                Text(strings.exportSrt)
            }
            OutlinedButton(onClick = { onExport(filtered, false) }, enabled = filtered.isNotEmpty()) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.exportTxt)
            }
            TextButton(onClick = { showClearConfirm = true }, enabled = history.isNotEmpty()) {
                Text(strings.clearAll, color = MaterialTheme.colorScheme.error)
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
                    label = { Text(mode.shortLabel(lang), fontSize = 12.sp) }
                )
            }
            Spacer(Modifier.weight(1f))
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

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Interface Language Section
        SectionCard(strings.uiLanguageLabel) {
            Text(
                strings.uiLanguageSubtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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

        Text(strings.sectionSpeechModels, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (engineLoadError != null) {
            Text("⚠ $engineLoadError", fontSize = 12.sp, color = Color(0xFFFDE68A))
        }

        DesktopModelVariant.entries.forEach { variant ->
            val downloaded = remember(modelRevision, customModelDir) {
                variant.isDownloaded(customDirOverride = customModelDir)
            }
            val dp = downloads[variant]
            val isLoaded = engineActive == variant
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(variant.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (isLoaded) "${variant.subtitle(lang)} • ${strings.inUse}: $engineProviderLabel" else variant.subtitle(lang),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!variant.isBuiltInDownload && customModelDir.isNotBlank()) {
                                Text(customModelDir, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (!variant.isBuiltInDownload) {
                            OutlinedButton(onClick = onPickCustomModelDir) { Text(strings.chooseFolder) }
                            Spacer(Modifier.width(8.dp))
                        } else if (!downloaded && dp?.isDownloading != true) {
                            Button(onClick = { onDownloadModel(variant) }) {
                                Text("${strings.download} (${LatencyFormatter.formatBytes(variant.totalApproxBytes)})")
                            }
                        }
                        if (dp?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelDownload(variant) }) { Text(strings.cancel) }
                        }
                        if (downloaded) {
                            if (isLoaded) {
                                OutlinedButton(onClick = onUnloadModel) { Text(strings.unload) }
                            } else {
                                Button(enabled = !isLoadingEngine, onClick = { onLoadModel(variant) }) {
                                    Text(if (isLoadingEngine) strings.loading else strings.load)
                                }
                            }
                            if (variant.isBuiltInDownload) {
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { onDeleteModel(variant) }) {
                                    Text(strings.delete, color = MaterialTheme.colorScheme.error)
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

        // Translation Backend + Local LLM + Test
        SectionCard(strings.sectionTranslationEngine) {
            SettingSwitch(strings.autoTranslateLabel, autoTranslate, onAutoTranslateChanged)
            SettingSwitch(strings.convertTraditionalDesktop, convertTw, onConvertTwChanged)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(strings.translatorEngineLabel, fontSize = 13.sp)
                Box(Modifier.weight(1f)) {
                    DropdownSelector(
                        label = translatorBackend.displayName(lang),
                        items = DesktopTranslatorBackend.listForHost().map { it.displayName(lang) to it },
                        onSelected = onTranslatorBackendChanged
                    )
                }
                OutlinedButton(
                    enabled = !isTestingTranslation,
                    onClick = onTestTranslation
                ) {
                    Text(if (isTestingTranslation) strings.testingTranslation else strings.testTranslation, fontSize = 12.sp)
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

            when (translatorBackend) {
                DesktopTranslatorBackend.MARIAN_MT -> {
                    Text(
                        text = if (installedMarianPacks.isNotEmpty()) {
                            "${strings.marianReadyBannerPrefix} ${installedMarianPacks.size} ${strings.marianReadyBannerSuffix}"
                        } else {
                            strings.marianMissingBanner
                        },
                        fontSize = 12.sp,
                        color = if (installedMarianPacks.isNotEmpty()) Color(0xFF34D399) else Color(0xFFFBBF24)
                    )
                }

                DesktopTranslatorBackend.GOOGLE_DIRECT -> {
                    Text(
                        text = when {
                            installedMarianPacks.isNotEmpty() -> pickText(
                                lang,
                                "● 已啟用雙重保障：Google 線上直譯優先，網路異常或受限時自動無縫切換至「MarianMT INT8」極速離線翻譯。",
                                "● Hybrid fallback active: Google Direct online first, automatically switching to offline MarianMT INT8 if unavailable.",
                                "● ハイブリッド有効: Google オンライン直訳を優先し、障害時は MarianMT INT8 へ自動切替。",
                                "● 이중 보호 활성: Google 온라인 직역 우선, 네트워크 오류 시 MarianMT INT8으로 자동 전환.",
                                "● 已启用双重保障：Google 在线直译优先，网络异常或受限时自动切换至「MarianMT INT8」极速离线翻译。"
                            )
                            mtActive != null -> pickText(
                                lang,
                                "● 已啟用雙重保障：Google 線上直譯優先，網路異常時自動切換至「${mtActive.displayName(lang)}」。",
                                "● Hybrid fallback active: Google Direct first, falling back to ${mtActive.displayName(lang)}.",
                                "● ハイブリッド有効: Google 優先、障害時は「${mtActive.displayName(lang)}」へ自動切替。",
                                "● 이중 보호 활성: Google 우선, 오류 시 ${mtActive.displayName(lang)} 모델로 전환.",
                                "● 已启用双重保障：Google 在线直译优先，网络异常时自动切换至「${mtActive.displayName(lang)}」。"
                            )
                            else -> pickText(
                                lang,
                                "提示：可於下方下載 MarianMT 離線語言包，斷線或受限時將自動接手備援。",
                                "Tip: Download a MarianMT pack below for automatic offline fallback if Google Direct is unavailable.",
                                "ヒント: 下で MarianMT パックを取得すると、オフライン時に自動バックアップします。",
                                "팁: 아래에서 MarianMT 팩을 다운로드하면 오프라인 시 자동 백업됩니다.",
                                "提示：可在下方下载 MarianMT 离线语言包，断线或受限时将自动接手备用。"
                            )
                        },
                        fontSize = 12.sp,
                        color = if (installedMarianPacks.isNotEmpty() || mtActive != null) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                DesktopTranslatorBackend.LOCAL_ONNX -> {
                    Text(
                        text = if (mtActive != null) {
                            pickText(
                                lang,
                                "● 15 語單包離線運作中：${mtActive.displayName(lang)}（$mtProviderLabel）",
                                "● 15-language single-pack active: ${mtActive.displayName(lang)} ($mtProviderLabel)",
                                "● 15言語単一パック動作中: ${mtActive.displayName(lang)} ($mtProviderLabel)",
                                "● 15개 언어 단일 팩 활성: ${mtActive.displayName(lang)} ($mtProviderLabel)",
                                "● 15 语单包离线运行中：${mtActive.displayName(lang)}（$mtProviderLabel）"
                            )
                        } else {
                            strings.statusNeedNllb
                        },
                        fontSize = 12.sp,
                        color = if (mtActive != null) Color(0xFF34D399) else Color(0xFFFBBF24)
                    )
                }

                DesktopTranslatorBackend.LOCAL_LLM -> {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0x28F59E0B),
                        border = BorderStroke(1.dp, Color(0x66F59E0B)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.qwenWarningDesktop,
                            fontSize = 11.5.sp,
                            color = Color(0xFFFDE68A),
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            strings.qwenRecommendedPair,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        LocalLlmServiceDetector.recommendedQwenModels(lang).forEach { (modelTag, label) ->
                            FilterChip(
                                selected = localLlmModel.equals(modelTag, ignoreCase = true),
                                onClick = {
                                    onLocalLlmModelChanged(modelTag)
                                    if (localLlmEndpoint.isBlank()) {
                                        onLocalLlmEndpointChanged(LocalLlmServiceDetector.OLLAMA_CHAT_URL)
                                    }
                                },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val services = llmDiscovery?.services.orEmpty()
                        if (services.isEmpty()) {
                            Text(strings.llmNotScanned, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            services.forEach { svc ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (svc.isOnline) Color(0x2210B981) else Color(0x2264748B)
                                ) {
                                    Text(
                                        text = if (svc.isOnline) {
                                            "● ${svc.providerName} (${svc.models.size})"
                                        } else {
                                            "○ ${svc.providerName}"
                                        },
                                        fontSize = 11.sp,
                                        color = if (svc.isOnline) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(enabled = !isProbingLlm, onClick = onProbeLocalLlm) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isProbingLlm) strings.llmDetecting else strings.llmDetectBtn, fontSize = 12.sp)
                        }
                    }

                    val discoveredModelChoices = remember(llmDiscovery) {
                        llmDiscovery?.services.orEmpty()
                            .filter { it.isOnline }
                            .flatMap { svc ->
                                svc.models.map { model ->
                                    "${svc.providerName} • $model" to (svc.chatCompletionsUrl to model)
                                }
                            }
                    }

                    if (discoveredModelChoices.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(strings.llmDetectedModels, fontSize = 12.sp)
                            DropdownSelector(
                                label = localLlmModel.ifBlank { strings.llmSelectInstalled },
                                items = discoveredModelChoices,
                                onSelected = { (url, model) ->
                                    onLocalLlmEndpointChanged(url)
                                    onLocalLlmModelChanged(model)
                                }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onLocalLlmEndpointChanged(LocalLlmServiceDetector.OLLAMA_CHAT_URL)
                        }) { Text("Ollama (11434)", fontSize = 12.sp) }
                        OutlinedButton(onClick = {
                            onLocalLlmEndpointChanged(LocalLlmServiceDetector.LM_STUDIO_CHAT_URL)
                        }) { Text("LM Studio (1234)", fontSize = 12.sp) }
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

                DesktopTranslatorBackend.APPLE_OFFLINE -> {
                    Text(
                        strings.appleOfflineDescMac,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                DesktopTranslatorBackend.CUSTOM_API -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onApiEndpointChanged("https://api.openai.com/v1/chat/completions")
                            if (apiModel.isBlank()) onApiModelChanged("gpt-4o-mini")
                        }) { Text("OpenAI", fontSize = 12.sp) }
                        OutlinedButton(onClick = {
                            onApiEndpointChanged(LocalLlmServiceDetector.OLLAMA_CHAT_URL)
                        }) { Text("Ollama 11434", fontSize = 12.sp) }
                        OutlinedButton(onClick = {
                            onApiEndpointChanged(LocalLlmServiceDetector.LM_STUDIO_CHAT_URL)
                        }) { Text("LM Studio 1234", fontSize = 12.sp) }
                    }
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
            }
        }

        // Promoted Primary Offline Engine: MarianMT INT8 ONNX
        Text(
            strings.marianSectionTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        MarianModelPack.entries.forEach { pack ->
            val installed = pack in installedMarianPacks
            val dp = marianDownloads[pack]
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pack.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (installed) "${pack.subtitle(lang)} • ${strings.marianInstalledReady}" else pack.subtitle(lang),
                                fontSize = 12.sp,
                                color = if (installed) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (dp?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelMarianDownload(pack) }) { Text(strings.cancel) }
                        } else if (!installed) {
                            Button(onClick = { onDownloadMarianPack(pack) }) {
                                Text("${strings.download} (${LatencyFormatter.formatBytes(pack.totalApproxBytes)})")
                            }
                        } else {
                            TextButton(onClick = { onDeleteMarianPack(pack) }) {
                                Text(strings.remove, color = MaterialTheme.colorScheme.error)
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

        // Optional Full 15-Language Single-Pack Local ONNX Translation Model Management (NLLB / M2M100)
        Text(
            strings.nllbSectionTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        if (mtLoadError != null) {
            Text("⚠ $mtLoadError", fontSize = 12.sp, color = Color(0xFFFDE68A))
        }

        LocalTranslationModelVariant.entries.forEach { variant ->
            val downloaded = remember(mtModelRevision, customMtModelDir) {
                variant.isDownloaded(customDirOverride = customMtModelDir)
            }
            val dp = mtDownloads[variant]
            val isLoaded = mtActive == variant
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(variant.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (isLoaded) "${variant.subtitle(lang)} • ${strings.inUse}: $mtProviderLabel" else variant.subtitle(lang),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!variant.isBuiltInDownload && customMtModelDir.isNotBlank()) {
                                Text(customMtModelDir, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (!variant.isBuiltInDownload) {
                            OutlinedButton(onClick = onPickCustomMtModelDir) { Text(strings.chooseFolder) }
                            Spacer(Modifier.width(8.dp))
                        } else if (!downloaded && dp?.isDownloading != true) {
                            Button(onClick = { onDownloadMtModel(variant) }) {
                                Text("${strings.download} (${LatencyFormatter.formatBytes(variant.totalApproxBytes)})")
                            }
                        }
                        if (dp?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelMtDownload(variant) }) { Text(strings.cancel) }
                        }
                        if (downloaded) {
                            if (isLoaded) {
                                OutlinedButton(onClick = onUnloadMtModel) { Text(strings.unload) }
                            } else {
                                Button(enabled = !isLoadingMt, onClick = { onLoadMtModel(variant) }) {
                                    Text(if (isLoadingMt) strings.loading else strings.load)
                                }
                            }
                            if (variant.isBuiltInDownload) {
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { onDeleteMtModel(variant) }) {
                                    Text(strings.delete, color = MaterialTheme.colorScheme.error)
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

        // Inference & Execution Provider (AMD / NVIDIA / Intel GPU Acceleration)
        SectionCard(strings.sectionInference) {
            val isWindows = DesktopPlatform.currentOs == DesktopOs.WINDOWS
            val physicalGpus = remember(detectedGpus) { detectedGpus.filter { !it.isSoftware } }

            if (isWindows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        pickText(
                            lang,
                            "偵測到的顯示卡（AMD / NVIDIA / Intel）",
                            "Detected GPUs (AMD / NVIDIA / Intel)",
                            "検出された GPU（AMD / NVIDIA / Intel）",
                            "감지된 GPU (AMD / NVIDIA / Intel)",
                            "检测到的显卡（AMD / NVIDIA / Intel）"
                        ),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onRefreshGpus) {
                        Text(
                            pickText(lang, "重新偵測", "Refresh", "再検出", "다시 감지", "重新检测"),
                            fontSize = 12.sp
                        )
                    }
                }

                if (physicalGpus.isEmpty()) {
                    Text(
                        pickText(
                            lang,
                            "尚未偵測到硬體加速顯示卡（仍可使用 CPU 或手動點擊「重新偵測」）。",
                            "No hardware GPU detected yet (CPU remains available; click Refresh to re-scan).",
                            "ハードウェア GPU が未検出です（CPU は利用可能、「再検出」を試してください）。",
                            "하드웨어 GPU가 감지되지 않았습니다 (CPU 사용 가능, 다시 감지를 눌러보세요).",
                            "尚未检测到硬件加速显卡（仍可使用 CPU 或手动点击「重新检测」）。"
                        ),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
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
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = badgeColor.copy(alpha = 0.85f)
                                    ) {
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

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.executionBackendLabel, fontSize = 13.sp)
                    DropdownSelector(
                        label = epMode.displayName(lang),
                        items = DesktopExecutionProvider.listForHost().map { it.displayName(lang) to it },
                        onSelected = onEpModeChanged
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.transcriptStyleLabel, fontSize = 13.sp)
                    DropdownSelector(
                        label = transcriptMode.displayName(lang),
                        items = TranscriptMode.entries.map { it.displayName(lang) to it },
                        onSelected = onTranscriptModeChanged
                    )
                }
            }

            Text(
                epMode.description(lang),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isWindows && epMode != DesktopExecutionProvider.CPU && physicalGpus.isNotEmpty()) {
                val autoAdapterLabel = pickText(
                    lang,
                    "自動選擇（優先獨立顯卡）",
                    "Auto (Prefer Discrete GPU)",
                    "自動選択（外部 GPU 優先）",
                    "자동 선택 (외장 GPU 우선)",
                    "自动选择（优先独立显卡）"
                )
                val selectedGpuLabel = if (preferredGpuAdapterKey == "auto") {
                    autoAdapterLabel
                } else {
                    physicalGpus.firstOrNull { it.adapterKey == preferredGpuAdapterKey }?.displayLabel()
                        ?: autoAdapterLabel
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        pickText(lang, "指定顯卡", "Preferred GPU", "使用 GPU", "선호 GPU", "指定显卡"),
                        fontSize = 13.sp
                    )
                    DropdownSelector(
                        label = selectedGpuLabel,
                        items = listOf(autoAdapterLabel to "auto") + physicalGpus.map { it.displayLabel() to it.adapterKey },
                        onSelected = onPreferredGpuAdapterChanged
                    )
                }
            }

            if (engineActive != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        enabled = !isLoadingEngine,
                        onClick = onReloadActiveModel
                    ) {
                        Text(
                            if (isLoadingEngine) {
                                strings.loading
                            } else {
                                pickText(
                                    lang,
                                    "套用並重新載入目前模型",
                                    "Apply & Reload Model",
                                    "適用してモデルを再読込",
                                    "적용 및 모델 다시 불러오기",
                                    "应用并重新加载当前模型"
                                )
                            },
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        "${strings.inUse}: $engineProviderLabel",
                        fontSize = 12.sp,
                        color = Color(0xFF34D399)
                    )
                }
            }

            if (isWindows &&
                (epMode == DesktopExecutionProvider.GPU_AUTO || epMode == DesktopExecutionProvider.WEBGPU) &&
                (engineActive == null ||
                    engineActive == DesktopModelVariant.COHERE_2_NANO_INT8 ||
                    engineActive == DesktopModelVariant.COHERE_2_FULL_INT8)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF0EA5E9).copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.45f))
                ) {
                    Text(
                        pickText(
                            lang,
                            "效能提示：WebGPU（AMD / NVIDIA / Intel）對 FP32 模型相容度最佳；INT8 動態量化模型部分算子會回退 CPU。建議於上方下載「Cohere Transcribe 2.0 Nano (450M FP32 • GPU 加速推薦)」。",
                            "Performance tip: WebGPU (AMD / NVIDIA / Intel) runs FP32 models natively on GPU, whereas dynamic INT8 models partially fall back to CPU. Download 'Nano (450M FP32 • GPU Recommended)' above for best speed.",
                            "性能ヒント：WebGPU は FP32 モデルで最大限の GPU 加速を発揮します（INT8 は一部 CPU へ）。上部の「Nano 450M FP32 (GPU 推奨)」を推奨します。",
                            "성능 팁: WebGPU는 FP32 모델을 GPU에서 네이티브 실행합니다(INT8은 일부 CPU 폴백). 상단의 'Nano 450M FP32 (GPU 권장)' 모델을 권장합니다.",
                            "性能提示：WebGPU（AMD / NVIDIA / Intel）对 FP32 模型兼容性最佳；INT8 动态量化模型部分算子会回退 CPU。建议在上方下载「Cohere Transcribe 2.0 Nano (450M FP32 • GPU 加速推荐)」。"
                        ),
                        fontSize = 12.sp,
                        color = Color(0xFFBAE6FD),
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (isWindows) {
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Text(
                    pickText(
                        lang,
                        "Windows 顯卡加速插件（ONNX Runtime 1.32.0 Plugin EP）",
                        "Windows GPU Acceleration Plugins (ONNX Runtime 1.32.0 Plugin EP)",
                        "Windows GPU 高速化プラグイン（ONNX Runtime 1.32.0 Plugin EP）",
                        "Windows GPU 가속 플러그인 (ONNX Runtime 1.32.0 Plugin EP)",
                        "Windows 显卡加速插件（ONNX Runtime 1.32.0 Plugin EP）"
                    ),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )

                val cudaStatusText = buildString {
                    val parts = ArrayList<String>()
                    if (systemCudaInfo.hasCuda13) parts.add("CUDA 13 ✓")
                    if (systemCudaInfo.hasCuda12) parts.add("CUDA 12 ✓")
                    if (systemCudaInfo.hasCudnn9) parts.add("cuDNN 9 ✓")
                    if (parts.isEmpty()) {
                        append(
                            pickText(
                                lang,
                                "系統 CUDA Toolkit：未偵測到（NVIDIA 顯卡仍可直接使用內建 WebGPU 加速）",
                                "System CUDA Toolkit: Not detected (NVIDIA GPUs still work out-of-the-box via built-in WebGPU)",
                                "システム CUDA Toolkit：未検出（内蔵 WebGPU で NVIDIA GPU もすぐ使えます）",
                                "시스템 CUDA Toolkit: 감지되지 않음 (내장 WebGPU로 NVIDIA GPU 바로 사용 가능)",
                                "系统 CUDA Toolkit：未检测到（NVIDIA 显卡仍可直接使用内置 WebGPU 加速）"
                            )
                        )
                    } else {
                        append(
                            pickText(
                                lang,
                                "系統偵測：${parts.joinToString(" • ")}",
                                "Detected: ${parts.joinToString(" • ")}",
                                "検出済み：${parts.joinToString(" • ")}",
                                "감지됨: ${parts.joinToString(" • ")}",
                                "系统检测：${parts.joinToString(" • ")}"
                            )
                        )
                    }
                }
                Text(
                    cudaStatusText,
                    fontSize = 11.sp,
                    color = if (systemCudaInfo.hasAnyCuda) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                )

                val pluginOrder = listOf(
                    DesktopGpuPluginPack.WEBGPU,
                    DesktopGpuPluginPack.OPENVINO,
                    DesktopGpuPluginPack.CUDA_13,
                    DesktopGpuPluginPack.CUDA_12
                )
                pluginOrder.forEach { pack ->
                    val isBundled = remember(gpuPluginRevision, pack) { DesktopGpuRuntimeManager.isPluginBundled(pack) }
                    val isInstalled = remember(gpuPluginRevision, pack) { DesktopGpuRuntimeManager.isPluginInstalled(pack) }
                    val dp = gpuPluginDownloads[pack]

                    val title = when (pack) {
                        DesktopGpuPluginPack.WEBGPU -> pickText(
                            lang,
                            "WebGPU 0.6.0（AMD / NVIDIA / Intel 通用）",
                            "WebGPU 0.6.0 (AMD / NVIDIA / Intel Universal)",
                            "WebGPU 0.6.0（AMD / NVIDIA / Intel 汎用）",
                            "WebGPU 0.6.0 (AMD / NVIDIA / Intel 범용)",
                            "WebGPU 0.6.0（AMD / NVIDIA / Intel 通用）"
                        )
                        DesktopGpuPluginPack.OPENVINO -> pickText(
                            lang,
                            "Intel OpenVINO™ 1.9.0（Arc / Iris Xe / UHD / NPU）",
                            "Intel OpenVINO™ 1.9.0 (Arc / Iris Xe / UHD / NPU)",
                            "Intel OpenVINO™ 1.9.0（Arc / Iris Xe / UHD / NPU）",
                            "Intel OpenVINO™ 1.9.0 (Arc / Iris Xe / UHD / NPU)",
                            "Intel OpenVINO™ 1.9.0（Arc / Iris Xe / UHD / NPU）"
                        )
                        DesktopGpuPluginPack.CUDA_13 -> pickText(
                            lang,
                            "NVIDIA CUDA 13 Plugin EP 0.4.0（RTX / GTX）",
                            "NVIDIA CUDA 13 Plugin EP 0.4.0 (RTX / GTX)",
                            "NVIDIA CUDA 13 Plugin EP 0.4.0（RTX / GTX）",
                            "NVIDIA CUDA 13 Plugin EP 0.4.0 (RTX / GTX)",
                            "NVIDIA CUDA 13 Plugin EP 0.4.0（RTX / GTX）"
                        )
                        DesktopGpuPluginPack.CUDA_12 -> pickText(
                            lang,
                            "NVIDIA CUDA 12 Plugin EP 0.4.0（RTX / GTX）",
                            "NVIDIA CUDA 12 Plugin EP 0.4.0 (RTX / GTX)",
                            "NVIDIA CUDA 12 Plugin EP 0.4.0（RTX / GTX）",
                            "NVIDIA CUDA 12 Plugin EP 0.4.0 (RTX / GTX)",
                            "NVIDIA CUDA 12 Plugin EP 0.4.0（RTX / GTX）"
                        )
                    }
                    val subtitle = when (pack) {
                        DesktopGpuPluginPack.WEBGPU -> pickText(
                            lang,
                            "免裝驅動 SDK • DirectX 12（隨 Windows 版內建）",
                            "Zero SDK setup • DirectX 12 (bundled in Windows releases)",
                            "SDK 不要 • DirectX 12（Windows 版に同梱）",
                            "SDK 설치 불필요 • DirectX 12 (Windows 기본 내장)",
                            "免装 SDK • DirectX 12（随 Windows 版内置）"
                        )
                        DesktopGpuPluginPack.OPENVINO -> pickText(
                            lang,
                            "內含完整 OpenVINO 執行庫 • 支援 INT8 與 FP32",
                            "Self-contained OpenVINO runtime • Supports INT8 & FP32",
                            "OpenVINO ランタイム同梱 • INT8 / FP32 対応",
                            "자체 OpenVINO 런타임 포함 • INT8 / FP32 지원",
                            "内含完整 OpenVINO 运行库 • 支持 INT8 与 FP32"
                        )
                        DesktopGpuPluginPack.CUDA_13 -> pickText(
                            lang,
                            "搭配系統 CUDA 13 + cuDNN 9 取得最佳 NVIDIA 速度",
                            "Pairs with system CUDA 13 + cuDNN 9 for peak NVIDIA speed",
                            "システム CUDA 13 + cuDNN 9 と組み合わせて最高速化",
                            "시스템 CUDA 13 + cuDNN 9과 함께 최고 속도 제공",
                            "搭配系统 CUDA 13 + cuDNN 9 获得最佳 NVIDIA 速度"
                        )
                        DesktopGpuPluginPack.CUDA_12 -> pickText(
                            lang,
                            "搭配系統 CUDA 12 + cuDNN 9（舊版工具鏈相容）",
                            "Pairs with system CUDA 12 + cuDNN 9 (legacy toolkit compatibility)",
                            "システム CUDA 12 + cuDNN 9 対応（互換用）",
                            "시스템 CUDA 12 + cuDNN 9 호환용",
                            "搭配系统 CUDA 12 + cuDNN 9（旧版工具链兼容）"
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        subtitle,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (dp?.isDownloading == true) {
                                    OutlinedButton(onClick = { onCancelGpuPlugin(pack) }) {
                                        Text(strings.cancel, fontSize = 11.sp)
                                    }
                                } else if (isBundled) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF065F46)
                                    ) {
                                        Text(
                                            pickText(lang, "內建就緒", "Built-in Ready", "同梱済み", "기본 내장됨", "内置就绪"),
                                            fontSize = 11.sp,
                                            color = Color(0xFF6EE7B7),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                } else if (isInstalled) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color(0xFF065F46)
                                        ) {
                                            Text(
                                                pickText(lang, "已安裝", "Installed", "導入済み", "설치됨", "已安装"),
                                                fontSize = 11.sp,
                                                color = Color(0xFF6EE7B7),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        TextButton(onClick = { onDeleteGpuPlugin(pack) }) {
                                            Text(strings.remove, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                } else {
                                    Button(onClick = { onDownloadGpuPlugin(pack) }) {
                                        Text(
                                            "${strings.download} (${LatencyFormatter.formatBytes(pack.approxDownloadBytes)})",
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                            if (dp?.isDownloading == true) {
                                if (dp.isExtracting) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Text(
                                        pickText(lang, "正在解壓縮安裝…", "Extracting & installing…", "展開・インストール中…", "압축 해제 및 설치 중…", "正在解压安装…"),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                                    Text(
                                        "${(dp.progressFraction * 100).roundToInt()}% • ${LatencyFormatter.formatBytes(dp.speedBytesPerSec)}/s",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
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

        // VAD & Low-latency Presets + Opt-in Anti-rewrite Toggles
        SectionCard(strings.sectionVadDesktop) {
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
            SettingSwitch(strings.liveInterimTitle, liveInterim, onLiveInterimChanged)
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Text(strings.advancedFiltersNote, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingSwitch(strings.stickyAutoTitle, stickyAuto, onStickyAutoChanged)
            SettingSwitch(strings.repGuardTitle, repGuard, onRepGuardChanged)
            SettingSwitch(strings.sanitizerTitle, sanitizer, onSanitizerChanged)
            SettingSwitch(strings.strictVadTitle, strictVad, onStrictVadChanged)
        }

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
