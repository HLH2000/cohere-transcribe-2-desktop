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
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.desktop.audio.AudioDeviceCatalog
import com.cohere.transcribe.desktop.audio.AudioDeviceInfo
import com.cohere.transcribe.desktop.audio.DesktopAudioCapture
import com.cohere.transcribe.desktop.audio.DesktopMediaDecoder
import com.cohere.transcribe.desktop.data.DesktopHistoryItem
import com.cohere.transcribe.desktop.data.DesktopHistoryRepository
import com.cohere.transcribe.desktop.model.DesktopExecutionProvider
import com.cohere.transcribe.desktop.model.DesktopModelVariant
import com.cohere.transcribe.desktop.model.InputMode
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.model.LatencyMeasurement
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.model.ModeLatencyStats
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

private enum class DesktopTab(val label: String) {
    LIVE("即時與轉錄"),
    HISTORY("紀錄與匯出"),
    SETTINGS("模型與設定")
}

@Composable
fun DesktopMainScreen(
    hub: DesktopEngineHub,
    liveController: DesktopLiveController,
    overlayShowOriginal: Boolean,
    overlayFontSizeSp: Float,
    overlayClickThrough: Boolean,
    onOverlayShowOriginalChanged: (Boolean) -> Unit,
    onOverlayClickThroughChanged: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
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

    var selectedTab by remember { mutableStateOf(DesktopTab.LIVE) }
    var activeInputMode by remember { mutableStateOf(InputMode.SYSTEM_AUDIO) }
    var sourceLang by remember { mutableStateOf(hub.prefs.sourceLanguage) }
    var targetLang by remember { mutableStateOf(hub.prefs.targetLanguage) }
    var transcriptMode by remember { mutableStateOf(hub.prefs.transcriptMode) }
    var epMode by remember { mutableStateOf(hub.prefs.executionProvider) }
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
        // Auto-load preferred speech model if already downloaded on disk
        val prefVariant = hub.prefs.selectedModelVariant
        if (engineSnap.activeVariant == null && prefVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir)) {
            hub.loadModel(prefVariant, hub.prefs.executionProvider, hub.prefs.numThreads)
        }
        // Pre-warm MarianMT if packs are installed
        if (hub.marianTranslator.hasAnyInstalledPack) {
            scope.launch(Dispatchers.IO) {
                hub.marianTranslator.warmUp(hub.prefs.sourceLanguage, hub.prefs.targetLanguage, hub.prefs.numThreads)
            }
        }
        // Auto-load preferred NLLB/M2M100 model if already downloaded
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
            modifier = Modifier.width(210.dp).fillMaxHeight(),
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
                                engineSnap.isLoading -> "語音模型載入中..."
                                engineSnap.activeVariant != null -> "● 語音辨識已就緒"
                                else -> "○ 尚未載入語音模型"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (engineSnap.activeVariant != null) Color(0xFF34D399) else Color(0xFFFBBF24)
                        )
                        Text(
                            text = engineSnap.activeVariant?.displayNameZh?.substringAfter("2.0 ") ?: "點此下載／載入",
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
                            !autoTranslate -> "○ 自動翻譯已關閉"
                            localMtSnap.isLoading -> "本機翻譯載入中..."
                            translatorBackend == DesktopTranslatorBackend.MARIAN_MT ->
                                if (installedMarianPacks.isNotEmpty()) "● MarianMT (${installedMarianPacks.size} 語言包)" else "○ 請下載 MarianMT 語言包"
                            translatorBackend == DesktopTranslatorBackend.LOCAL_ONNX ->
                                if (localMtSnap.activeVariant != null) "● ${localMtSnap.activeVariant!!.shortBadgeZh}" else "○ 請下載 NLLB/M2M100"
                            translatorBackend == DesktopTranslatorBackend.LOCAL_LLM ->
                                if (localLlmModel.isNotBlank()) "● Qwen LLM ($localLlmModel)" else "● 本機 Qwen LLM"
                            translatorBackend == DesktopTranslatorBackend.GOOGLE_DIRECT && installedMarianPacks.isNotEmpty() ->
                                "● 智慧直譯 + MarianMT 備援"
                            translatorBackend == DesktopTranslatorBackend.GOOGLE_DIRECT && localMtSnap.activeVariant != null ->
                                "● 智慧直譯 + NLLB 備援"
                            else -> "● ${translatorBackend.shortBadgeZh}"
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
                NavItem(DesktopTab.LIVE, selectedTab == DesktopTab.LIVE, Icons.Rounded.Subtitles) {
                    selectedTab = DesktopTab.LIVE
                }
                NavItem(DesktopTab.HISTORY, selectedTab == DesktopTab.HISTORY, Icons.Rounded.History) {
                    selectedTab = DesktopTab.HISTORY
                }
                NavItem(DesktopTab.SETTINGS, selectedTab == DesktopTab.SETTINGS, Icons.Rounded.Settings) {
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
                        Text("解除穿透鎖定", fontSize = 12.sp)
                    }
                }

                Text(
                    text = "資料路徑：\n${DesktopPlatform.appDataDir.name}",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable {
                        copyToClipboard(DesktopPlatform.appDataDir.absolutePath)
                        bannerMessage = "已複製應用程式資料夾路徑"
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
                        TextButton(onClick = { bannerMessage = null }) { Text("關閉") }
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
                    onGoToModels = { selectedTab = DesktopTab.SETTINGS },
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
                            bannerMessage = "找不到檔案：${path.trim()}"
                            return@LiveAndTranscribePane
                        }
                        if (hub.engine == null) {
                            selectedTab = DesktopTab.SETTINGS
                            bannerMessage = "請先載入 Cohere Transcribe 2.0 模型"
                            return@LiveAndTranscribePane
                        }
                        scope.launch {
                            isProcessingMedia = true
                            mediaOrigText = ""
                            mediaTransText = ""
                            mediaStatus = "正在解碼音軌：${targetFile.name}..."
                            val t0 = System.nanoTime()
                            try {
                                val decoded = DesktopMediaDecoder.decodeFile(targetFile)
                                val decodeMs = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                                mediaStatus = "辨識中（${decoded.backendLabel}）..."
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
                                        ?: "完成 • 總耗時 ${LatencyFormatter.formatMs(totalMs)} • RTF ${LatencyFormatter.formatRtf(res.asrResult.rtf)}"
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
                                mediaStatus = "處理失敗：${e.message}"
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
                        bannerMessage = "已複製至剪貼簿"
                    },
                    onDelete = { hub.deleteHistoryItem(it) },
                    onClearAll = { hub.clearHistory() },
                    onExport = { isSrt ->
                        val ext = if (isSrt) "srt" else "txt"
                        val content = if (isSrt) {
                            DesktopHistoryRepository.exportToSrt(history, includeOriginal = true)
                        } else {
                            DesktopHistoryRepository.exportToTxt(history)
                        }
                        if (content.isBlank()) {
                            bannerMessage = "目前沒有可匯出的紀錄"
                        } else {
                            val saved = saveTextFileDialog("cohere-subtitles.$ext", content)
                            if (saved != null) {
                                bannerMessage = "已匯出：${saved.absolutePath}"
                            }
                        }
                    }
                )

                DesktopTab.SETTINGS -> ModelsAndSettingsPane(
                    modelRevision = modelRevision,
                    engineActive = engineSnap.activeVariant,
                    engineProviderLabel = engineSnap.activeProviderLabel,
                    isLoadingEngine = engineSnap.isLoading,
                    engineLoadError = engineSnap.loadError,
                    downloads = downloads,
                    customModelDir = customModelDir,
                    onPickCustomModelDir = {
                        pickDirectoryDialog()?.let { dir ->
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
                                onSuccess = { "${variant.displayNameZh} 下載完成！" },
                                onFailure = { it.message ?: "下載失敗" }
                            )
                        }
                    },
                    onCancelDownload = { hub.downloadManager.cancelDownload(it) },
                    onDeleteModel = { variant ->
                        hub.downloadManager.deleteVariantFiles(variant)
                        modelRevision++
                        bannerMessage = "已刪除 ${variant.displayNameZh} 本地檔"
                    },
                    onLoadModel = { variant ->
                        scope.launch {
                            val res = hub.loadModel(variant, epMode, numThreads)
                            bannerMessage = res.fold(
                                onSuccess = { (_, notice) -> notice ?: "已載入 ${variant.displayNameZh}" },
                                onFailure = { it.message ?: "模型載入失敗" }
                            )
                        }
                    },
                    onUnloadModel = {
                        scope.launch {
                            hub.unloadModel()
                            bannerMessage = "已卸載模型"
                        }
                    },
                    epMode = epMode,
                    onEpModeChanged = {
                        epMode = it
                        hub.prefs.executionProvider = it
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
                                onSuccess = { "${pack.displayNameZh} 下載完成，已就緒！" },
                                onFailure = { it.message ?: "MarianMT 下載失敗" }
                            )
                        }
                    },
                    onCancelMarianDownload = { hub.marianTranslator.cancelDownload(it) },
                    onDeleteMarianPack = { pack ->
                        scope.launch {
                            hub.marianTranslator.deletePack(pack)
                            bannerMessage = "已移除 ${pack.shortBadgeZh}"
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
                        pickDirectoryDialog()?.let { dir ->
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
                                    bannerMessage = "${variant.displayNameZh} 下載完成，正在自動載入..."
                                    val loadRes = hub.loadTranslationModel(variant, numThreads)
                                    bannerMessage = loadRes.fold(
                                        onSuccess = { "${variant.displayNameZh} 已載入並就緒！" },
                                        onFailure = { it.message ?: "翻譯模型載入失敗" }
                                    )
                                },
                                onFailure = { bannerMessage = it.message ?: "翻譯模型下載失敗" }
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
                            bannerMessage = "已刪除 ${variant.displayNameZh} 本地檔"
                        }
                    },
                    onLoadMtModel = { variant ->
                        scope.launch {
                            val res = hub.loadTranslationModel(variant, numThreads)
                            bannerMessage = res.fold(
                                onSuccess = { "已載入本機翻譯模型：${variant.displayNameZh}" },
                                onFailure = { it.message ?: "本機翻譯模型載入失敗" }
                            )
                        }
                    },
                    onUnloadMtModel = {
                        scope.launch {
                            hub.unloadTranslationModel()
                            bannerMessage = "已卸載本機翻譯模型"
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
                            translationTestStatus = "正在測試翻譯（目標：${targetLang.displayNameZh}）..."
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
                                translationTestStatus = "✓ 測試成功 (${LatencyFormatter.formatMs(ms)} • ${out.usedBackendLabel})：${out.translatedText}"
                            } catch (e: Exception) {
                                translationTestStatus = "✗ 測試失敗：${e.message}"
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
                    overlayFontSizeSp = overlayFontSizeSp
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
                tab.label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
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
    onGoToModels: () -> Unit,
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
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
                    label = { Text(mode.shortLabelZh, fontSize = 13.sp) },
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
                label = sourceLang.displayNameZh,
                items = CohereLanguage.entries.map { it.displayNameZh to it },
                onSelected = onSourceLangSelected
            )
            IconButton(onClick = onSwapLanguages) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = "交換語言")
            }
            DropdownSelector(
                label = targetLang.displayNameZh,
                items = TargetLanguage.entries.map { it.displayNameZh to it },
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
                        ?: if (selectedId == "default") "系統預設裝置" else selectedId
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            if (activeInputMode == InputMode.SYSTEM_AUDIO) "音訊輸出裝置：" else "麥克風裝置：",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        DropdownSelector(
                            label = selectedName,
                            items = listOf("系統預設裝置" to "default") + devices.map {
                                val suffix = if (it.isDefault) "（預設）" else ""
                                "${it.name}$suffix" to it.id
                            },
                            onSelected = { id ->
                                if (activeInputMode == InputMode.SYSTEM_AUDIO) onOutputDeviceSelected(id)
                                else onInputDeviceSelected(id)
                            }
                        )
                        IconButton(onClick = onRefreshDevices) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "重新整理裝置")
                        }
                        Spacer(Modifier.weight(1f))
                        if (!hasActiveModel) {
                            OutlinedButton(onClick = onGoToModels) { Text("前往載入模型") }
                        }
                        if (liveState.isRunning) {
                            OutlinedButton(onClick = onTogglePause) {
                                Text(if (liveState.isPaused) "繼續" else "暫停")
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
                            Text(if (liveState.isRunning) "停止懸浮字幕" else "啟動即時懸浮字幕")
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
                                text = DesktopPlatform.silenceWarningText(),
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
                            label = { Text("影片或音檔路徑（wav / mp4 / m4a / mp3 / mov / mkv）") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = {
                            pickFileDialog()?.let { f -> onMediaPathChanged(f.absolutePath) }
                        }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("選擇檔案")
                        }
                        Button(
                            enabled = !isProcessingMedia && mediaPathInput.isNotBlank(),
                            onClick = { onPickAndTranscribeMedia(mediaPathInput) }
                        ) {
                            if (isProcessingMedia) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("開始轉錄翻譯")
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
                        Text("原文轉錄", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.weight(1f))
                        if (mediaOrigText.isNotBlank()) {
                            IconButton(onClick = {
                                copyToClipboard(mediaOrigText)
                                onCopyNotice("已複製原文")
                            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "複製", modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Text(mediaOrigText.ifBlank { "尚未轉錄" }, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("翻譯結果", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.weight(1f))
                        if (mediaTransText.isNotBlank()) {
                            IconButton(onClick = {
                                copyToClipboard(mediaTransText)
                                onCopyNotice("已複製譯文")
                            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "複製", modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Text(mediaTransText.ifBlank { "尚未翻譯" }, fontSize = 16.sp, color = Color.White)
                }
            } else {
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
                                    Text("即時預覽", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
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
                                        "${line.captureSource.shortLabelZh} • ${LatencyFormatter.formatMs(line.latencyMs)} • RTF ${LatencyFormatter.formatRtf(line.rtf)}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        modifier = Modifier.size(22.dp),
                                        onClick = {
                                            copyToClipboard("${line.originalText}\n${line.translatedText}")
                                            onCopyNotice("已複製雙語句子")
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = "複製", modifier = Modifier.size(14.dp))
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
                                Text("啟動即時懸浮字幕後，雙語結果會同步顯示於此與置頂字幕窗。", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                LatencyBadge("全系統", sysStats, modifier = Modifier.weight(1f))
                LatencyBadge("麥克風", micStats, modifier = Modifier.weight(1f))
                LatencyBadge("影片／音檔", mediaStats, modifier = Modifier.weight(1f))
                TextButton(onClick = onResetStats) { Text("重設", fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun LatencyBadge(title: String, stats: ModeLatencyStats, modifier: Modifier = Modifier) {
    val latest = stats.latest
    Column(modifier = modifier) {
        Text("$title (${stats.sampleCount})", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (latest != null) {
            Text(
                "總 ${LatencyFormatter.formatMs(latest.totalLatencyMs)} • TTFT ${LatencyFormatter.formatMs(latest.firstTokenLatencyMs)} • 譯 ${LatencyFormatter.formatMs(latest.translateLatencyMs)} • RTF ${LatencyFormatter.formatRtf(latest.rtf)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Text("尚無量測", fontSize = 11.sp, color = Color(0xFF64748B))
        }
    }
}

@Composable
private fun HistoryAndExportPane(
    history: List<DesktopHistoryItem>,
    onCopy: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onExport: (Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val sdf = remember { SimpleDateFormat("MM/dd HH:mm:ss", Locale.US) }
    val filtered = remember(history, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) history else history.filter {
            it.transcriptText.lowercase(Locale.ROOT).contains(q) ||
                it.translatedText.lowercase(Locale.ROOT).contains(q)
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("搜尋原文或譯文...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { onExport(true) }) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("匯出 .srt")
            }
            OutlinedButton(onClick = { onExport(false) }) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("匯出 .txt")
            }
            TextButton(onClick = onClearAll, enabled = history.isNotEmpty()) {
                Text("清空", color = MaterialTheme.colorScheme.error)
            }
        }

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
                                "${sdf.format(Date(item.timestampMs))} • ${item.sourceLangCode} → ${item.targetLangCode} • ${LatencyFormatter.formatMs(item.totalLatencyMs)} • ${item.backendLabel}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(modifier = Modifier.size(26.dp), onClick = {
                                onCopy("${item.transcriptText}\n${item.translatedText}")
                            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "複製", modifier = Modifier.size(15.dp)) }
                            IconButton(modifier = Modifier.size(26.dp), onClick = { onDelete(item.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "刪除", modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.error)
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

@Composable
private fun ModelsAndSettingsPane(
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
    overlayFontSizeSp: Float
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Cohere Transcribe 2.0 語音辨識模型管理", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (engineLoadError != null) {
            Text("提示：$engineLoadError", fontSize = 12.sp, color = Color(0xFFFDE68A))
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
                            Text(variant.displayNameZh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (isLoaded) "${variant.subtitleZh} • 目前使用：$engineProviderLabel" else variant.subtitleZh,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!variant.isBuiltInDownload && customModelDir.isNotBlank()) {
                                Text(customModelDir, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (!variant.isBuiltInDownload) {
                            OutlinedButton(onClick = onPickCustomModelDir) { Text("選擇資料夾") }
                            Spacer(Modifier.width(8.dp))
                        } else if (!downloaded && dp?.isDownloading != true) {
                            Button(onClick = { onDownloadModel(variant) }) {
                                Text("下載 (${LatencyFormatter.formatBytes(variant.totalApproxBytes)})")
                            }
                        }
                        if (dp?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelDownload(variant) }) { Text("取消") }
                        }
                        if (downloaded) {
                            if (isLoaded) {
                                OutlinedButton(onClick = onUnloadModel) { Text("卸載") }
                            } else {
                                Button(enabled = !isLoadingEngine, onClick = { onLoadModel(variant) }) {
                                    Text(if (isLoadingEngine) "載入中..." else "載入")
                                }
                            }
                            if (variant.isBuiltInDownload) {
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { onDeleteModel(variant) }) {
                                    Text("刪除", color = MaterialTheme.colorScheme.error)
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
        SectionCard("翻譯引擎設定（主力推薦 MarianMT 極速離線 • 可選 Qwen3.5 高精度 LLM）") {
            SettingSwitch("自動翻譯", autoTranslate, onAutoTranslateChanged)
            SettingSwitch("繁體中文自動套用台灣慣用詞（OpenCC，不影響日文）", convertTw, onConvertTwChanged)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("翻譯引擎：", fontSize = 13.sp)
                Box(Modifier.weight(1f)) {
                    DropdownSelector(
                        label = translatorBackend.displayNameZh,
                        items = DesktopTranslatorBackend.listForHost().map { it.displayNameZh to it },
                        onSelected = onTranslatorBackendChanged
                    )
                }
                OutlinedButton(
                    enabled = !isTestingTranslation,
                    onClick = onTestTranslation
                ) {
                    Text(if (isTestingTranslation) "測試中..." else "測試翻譯", fontSize = 12.sp)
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
                            "● 主力極速離線運作中：已安裝 ${installedMarianPacks.size} 個 MarianMT INT8 語言包（6 層輕量神經網路，毫秒級出字、免網路且支援即時預覽翻譯）。"
                        } else {
                            "⚠ 尚未下載 MarianMT 語言包，請在下方「MarianMT 極速離線翻譯（主力推薦）」先下載「英文 → 中文」與「中文 → 英文」（各約 114 MB）。"
                        },
                        fontSize = 12.sp,
                        color = if (installedMarianPacks.isNotEmpty()) Color(0xFF34D399) else Color(0xFFFBBF24)
                    )
                }

                DesktopTranslatorBackend.GOOGLE_DIRECT -> {
                    Text(
                        text = when {
                            installedMarianPacks.isNotEmpty() ->
                                "● 已啟用雙重保障：Google 線上直譯優先，網路異常或受限時自動無縫切換至「MarianMT INT8」極速離線翻譯。"
                            mtActive != null ->
                                "● 已啟用雙重保障：Google 線上直譯優先，網路異常或受限時自動無縫切換至「${mtActive.displayNameZh}」本機離線翻譯。"
                            else ->
                                "提示：可於下方下載「MarianMT 極速離線語言包」，當網路斷線或 Google 壅塞時將自動接手離線備援。"
                        },
                        fontSize = 12.sp,
                        color = if (installedMarianPacks.isNotEmpty() || mtActive != null) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                DesktopTranslatorBackend.LOCAL_ONNX -> {
                    Text(
                        text = if (mtActive != null) {
                            "● 15 語單包離線模式運作中：${mtActive.displayNameZh}（$mtProviderLabel）• 支援含韓文輸出在內的全部 15 種目標語言。"
                        } else {
                            "⚠ 尚未載入 NLLB / M2M100 模型，請在下方下載並載入（若日常以英／中／日／歐語為主，優先推薦更快的 MarianMT）。"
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
                            text = "⚠ 效能與運算資源提醒：Qwen3.5 LLM 翻譯語意最自然、準確度最高，但推論非常消耗 CPU / GPU 算力與記憶體，筆電使用時風扇噪音與耗電明顯高於 MarianMT。日常極速字幕優先推薦 MarianMT，追求高精度譯文再切換本機 Qwen3.5。",
                            fontSize = 11.5.sp,
                            color = Color(0xFFFDE68A),
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("精選 2 款 Qwen 推薦：", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LocalLlmServiceDetector.RECOMMENDED_QWEN_MODELS.forEach { (modelTag, labelZh) ->
                            FilterChip(
                                selected = localLlmModel.equals(modelTag, ignoreCase = true),
                                onClick = {
                                    onLocalLlmModelChanged(modelTag)
                                    if (localLlmEndpoint.isBlank()) {
                                        onLocalLlmEndpointChanged(LocalLlmServiceDetector.OLLAMA_CHAT_URL)
                                    }
                                },
                                label = { Text(labelZh, fontSize = 11.sp) }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val services = llmDiscovery?.services.orEmpty()
                        if (services.isEmpty()) {
                            Text("尚未掃描本機 LLM 服務", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            services.forEach { svc ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (svc.isOnline) Color(0x2210B981) else Color(0x2264748B)
                                ) {
                                    Text(
                                        text = if (svc.isOnline) {
                                            "● ${svc.providerName} 已連線 (${svc.models.size} 個模型)"
                                        } else {
                                            "○ ${svc.providerName} 未啟動"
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
                            Text(if (isProbingLlm) "偵測中..." else "自動偵測 Ollama / LM Studio", fontSize = 12.sp)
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
                            Text("已偵測本機模型：", fontSize = 12.sp)
                            DropdownSelector(
                                label = localLlmModel.ifBlank { "點此一鍵選擇已安裝模型" },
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
                        }) { Text("套用 Ollama (11434)", fontSize = 12.sp) }
                        OutlinedButton(onClick = {
                            onLocalLlmEndpointChanged(LocalLlmServiceDetector.LM_STUDIO_CHAT_URL)
                        }) { Text("套用 LM Studio (1234)", fontSize = 12.sp) }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = localLlmEndpoint,
                            onValueChange = onLocalLlmEndpointChanged,
                            label = { Text("本機 Endpoint URL") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = localLlmModel,
                            onValueChange = onLocalLlmModelChanged,
                            label = { Text("本機模型名稱（建議 qwen3.5:0.8b 或 qwen3.5:2b）") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                DesktopTranslatorBackend.APPLE_OFFLINE -> {
                    Text(
                        "使用 macOS 原生離線翻譯框架（若系統版本不支援，將自動回退至 MarianMT 或線上直譯）。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                DesktopTranslatorBackend.CUSTOM_API -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onApiEndpointChanged("https://api.openai.com/v1/chat/completions")
                            if (apiModel.isBlank()) onApiModelChanged("gpt-4o-mini")
                        }) { Text("OpenAI 預設", fontSize = 12.sp) }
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
                        label = { Text("API Endpoint（OpenAI 相容 /v1/chat/completions）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = apiModel,
                            onValueChange = onApiModelChanged,
                            label = { Text("模型名稱") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = onApiKeyChanged,
                            label = { Text("API Key（本機服務可留空）") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Promoted Primary Offline Engine: MarianMT INT8 ONNX
        Text(
            "MarianMT 極速離線翻譯（主力推薦 • 6 層 INT8 ONNX、約 110 MB／包、免網路）",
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
                            Text(pack.displayNameZh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (installed) "${pack.subtitleZh} • ● 已安裝就緒（自動常駐熱快取）" else pack.subtitleZh,
                                fontSize = 12.sp,
                                color = if (installed) Color(0xFF34D399) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (dp?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelMarianDownload(pack) }) { Text("取消") }
                        } else if (!installed) {
                            Button(onClick = { onDownloadMarianPack(pack) }) {
                                Text("下載 (${LatencyFormatter.formatBytes(pack.totalApproxBytes)})")
                            }
                        } else {
                            TextButton(onClick = { onDeleteMarianPack(pack) }) {
                                Text("移除", color = MaterialTheme.colorScheme.error)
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
            "進階選用：NLLB-200 / M2M100 全 15 語單包模型（含韓文輸出 • 較佔空間）",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        if (mtLoadError != null) {
            Text("翻譯模型提示：$mtLoadError", fontSize = 12.sp, color = Color(0xFFFDE68A))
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
                            Text(variant.displayNameZh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (isLoaded) "${variant.subtitleZh} • 目前已載入：$mtProviderLabel" else variant.subtitleZh,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!variant.isBuiltInDownload && customMtModelDir.isNotBlank()) {
                                Text(customMtModelDir, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (!variant.isBuiltInDownload) {
                            OutlinedButton(onClick = onPickCustomMtModelDir) { Text("選擇資料夾") }
                            Spacer(Modifier.width(8.dp))
                        } else if (!downloaded && dp?.isDownloading != true) {
                            Button(onClick = { onDownloadMtModel(variant) }) {
                                Text("下載 (${LatencyFormatter.formatBytes(variant.totalApproxBytes)})")
                            }
                        }
                        if (dp?.isDownloading == true) {
                            OutlinedButton(onClick = { onCancelMtDownload(variant) }) { Text("取消") }
                        }
                        if (downloaded) {
                            if (isLoaded) {
                                OutlinedButton(onClick = onUnloadMtModel) { Text("卸載") }
                            } else {
                                Button(enabled = !isLoadingMt, onClick = { onLoadMtModel(variant) }) {
                                    Text(if (isLoadingMt) "載入中..." else "載入")
                                }
                            }
                            if (variant.isBuiltInDownload) {
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { onDeleteMtModel(variant) }) {
                                    Text("刪除", color = MaterialTheme.colorScheme.error)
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

        // Inference & Execution Provider
        SectionCard("推論與硬體加速") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("執行後端：", fontSize = 13.sp)
                DropdownSelector(
                    label = epMode.displayNameZh,
                    items = DesktopExecutionProvider.listForHost().map { it.displayNameZh to it },
                    onSelected = onEpModeChanged
                )
                Spacer(Modifier.width(12.dp))
                Text("轉錄風格：", fontSize = 13.sp)
                DropdownSelector(
                    label = transcriptMode.displayNameZh,
                    items = TranscriptMode.entries.map { it.displayNameZh to it },
                    onSelected = onTranscriptModeChanged
                )
            }
            Text("CPU 執行緒數：$numThreads", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(
                value = numThreads.toFloat(),
                onValueChange = { onThreadsChanged(it.roundToInt().coerceIn(1, 16)) },
                valueRange = 1f..16f
            )
        }

        // VAD & Low-latency Presets + Opt-in Anti-rewrite Toggles
        SectionCard("即時字幕延遲與 VAD 設定（預設最低延遲）") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    onVadHangoverChanged(240); onVadHardSplitChanged(3_000); onLiveInterimChanged(true)
                }) { Text("極速字幕") }
                OutlinedButton(onClick = {
                    onVadHangoverChanged(300); onVadHardSplitChanged(3_800); onLiveInterimChanged(true)
                }) { Text("均衡（預設）") }
                OutlinedButton(onClick = {
                    onVadHangoverChanged(450); onVadHardSplitChanged(5_200); onLiveInterimChanged(false)
                }) { Text("長句穩定") }
            }
            Text("Silero VAD 靈敏度：${String.format(Locale.US, "%.2f", vadThreshold)} | 停頓切句：${vadHangoverMs}ms | 最長強制切句：${vadHardSplitMs}ms", fontSize = 12.sp)
            Slider(value = vadThreshold, onValueChange = onVadThresholdChanged, valueRange = 0.25f..0.75f)
            Slider(value = vadHangoverMs.toFloat(), onValueChange = { onVadHangoverChanged(it.roundToInt()) }, valueRange = 180f..1000f)
            Slider(value = vadHardSplitMs.toFloat(), onValueChange = { onVadHardSplitChanged(it.roundToInt()) }, valueRange = 2500f..9000f)
            SettingSwitch("即時翻譯預覽（講話中即顯示）", liveInterim, onLiveInterimChanged)
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Text("進階過濾選項（全部預設關閉，避免增加延遲或誤改句子）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingSwitch("黏著自動語言鎖定（Sticky AUTO）", stickyAuto, onStickyAutoChanged)
            SettingSwitch("解碼重複詞防護（Repetition Guard）", repGuard, onRepGuardChanged)
            SettingSwitch("轉錄幻覺清洗（Transcript Sanitizer）", sanitizer, onSanitizerChanged)
            SettingSwitch("嚴格能量 VAD 雜訊過濾", strictVad, onStrictVadChanged)
        }

        // Overlay preferences
        SectionCard("懸浮字幕視窗（目前字體 ${overlayFontSizeSp.roundToInt()} sp）") {
            SettingSwitch("懸浮窗顯示原文", overlayShowOriginal, onOverlayShowOriginalChanged)
            SettingSwitch("滑鼠點擊穿透鎖定（啟用後可從左側「解除穿透鎖定」恢復）", overlayClickThrough, onOverlayClickThroughChanged)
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

private fun pickFileDialog(): File? {
    return runCatching {
        val fd = FileDialog(null as Frame?, "選擇影片或音訊檔案", FileDialog.LOAD)
        fd.isVisible = true
        val dir = fd.directory ?: return null
        val file = fd.file ?: return null
        File(dir, file)
    }.getOrNull()
}

private fun pickDirectoryDialog(): File? {
    return runCatching {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "選擇 Cohere Transcribe 2.0 ONNX 模型資料夾"
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }.getOrNull()
}

private fun saveTextFileDialog(defaultName: String, content: String): File? {
    return runCatching {
        val fd = FileDialog(null as Frame?, "匯出字幕檔", FileDialog.SAVE)
        fd.file = defaultName
        fd.isVisible = true
        val dir = fd.directory ?: return null
        val name = fd.file ?: return null
        val target = File(dir, name)
        target.writeText(content, Charsets.UTF_8)
        target
    }.getOrNull()
}
