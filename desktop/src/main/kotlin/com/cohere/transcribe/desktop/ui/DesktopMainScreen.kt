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
import com.cohere.transcribe.core.AppThemeMode
import com.cohere.transcribe.core.AppUiLanguage
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.LocalizedLanguageNames
import com.cohere.transcribe.core.SubtitleExportFormat
import com.cohere.transcribe.core.SubtitleExporter
import com.cohere.transcribe.core.SubtitleTrackMode
import com.cohere.transcribe.core.TimedTranscriptSegment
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import com.cohere.transcribe.desktop.service.DesktopAsrBenchmarkReport
import com.cohere.transcribe.desktop.service.DesktopBenchmarkEntry
import com.cohere.transcribe.desktop.service.DesktopBenchmarkReport
import com.cohere.transcribe.desktop.service.DesktopBenchmarkStatus
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.service.DesktopLiveController
import com.cohere.transcribe.desktop.service.DesktopMemorySnapshot
import com.cohere.transcribe.desktop.service.EngineSessionSnapshot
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
import com.cohere.transcribe.desktop.translate.LocalMtEngineSnapshot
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
    STEP1_COHERE_ASR,
    STEP2_TRANSLATION,
    STEP3_SUBTITLE_VAD,
    STEP4_ADVANCED
}

@Composable
fun DesktopMainScreen(
    hub: DesktopEngineHub,
    liveController: DesktopLiveController,
    overlayShowOriginal: Boolean,
    overlayFontSizeSp: Float,
    overlayClickThrough: Boolean,
    overlayWidthPreset: String,
    overlayHistoryLines: Int,
    onOverlayShowOriginalChanged: (Boolean) -> Unit,
    onOverlayClickThroughChanged: (Boolean) -> Unit,
    onOverlayWidthPresetChanged: (String) -> Unit,
    onOverlayHistoryLinesChanged: (Int) -> Unit,
    onResetOverlayPosition: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val uiLanguage by hub.uiLanguage.collectAsState()
    val themeMode by hub.themeMode.collectAsState()
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current

    val engineSnap by hub.engineSnapshot.collectAsState()
    val memorySnap by hub.memorySnapshot.collectAsState()
    val ggufSnap by hub.embeddedGguf.snapshot.collectAsState()
    val ct2Snap by hub.ctranslate2.snapshot.collectAsState()
    val installedCt2Packs by hub.ctranslate2.installedPacks.collectAsState()
    val ct2BatchDownload by hub.ctranslate2.batchDownloadState.collectAsState()
    val localMtSnap by hub.localMtSnapshot.collectAsState()
    val installedMarianPacks by hub.marianTranslator.installedPacks.collectAsState()
    val liveState by hub.liveOverlayState.collectAsState()
    val noHistoryMode by hub.noHistoryMode.collectAsState()
    val clearLiveSignal by hub.clearLiveSignal.collectAsState()
    val senseVoiceState by hub.senseVoiceState.collectAsState()
    val history by hub.history.collectAsState()
    val sysStats by hub.systemAudioStats.collectAsState()
    val micStats by hub.micStats.collectAsState()
    val mediaStats by hub.mediaFileStats.collectAsState()

    var selectedTab by remember { mutableStateOf(DesktopTab.LIVE) }
    var onboardingDismissed by remember { mutableStateOf(hub.prefs.onboardingDismissed) }
    var activeInputMode by remember { mutableStateOf(InputMode.SYSTEM_AUDIO) }
    var sourceLang by remember { mutableStateOf(hub.prefs.sourceLanguage) }
    var targetLang by remember { mutableStateOf(hub.prefs.targetLanguage) }
    var transcriptMode by remember { mutableStateOf(hub.prefs.transcriptMode) }
    var epMode by remember { mutableStateOf(hub.prefs.executionProvider) }
    var numThreads by remember { mutableStateOf(hub.prefs.numThreads) }
    var autoTranslate by remember { mutableStateOf(hub.prefs.autoTranslate) }
    var convertTw by remember { mutableStateOf(hub.prefs.convertChineseToTraditional) }
    var translatorBackend by remember { mutableStateOf(hub.prefs.translatorBackend) }
    var ggufVariant by remember { mutableStateOf(hub.prefs.selectedGgufModelVariant) }
    var customGgufPath by remember { mutableStateOf(hub.prefs.customGgufModelPath) }
    var ggufRevision by remember { mutableStateOf(0) }
    var ct2PreferredMode by remember { mutableStateOf(hub.prefs.ct2PreferredMode) }
    var customCt2ModelDir by remember { mutableStateOf(hub.prefs.customCt2ModelDir) }
    var localLlmModel by remember { mutableStateOf(hub.prefs.localLlmModel) }
    var llmDiscovery by remember { mutableStateOf<LocalLlmDiscoveryReport?>(null) }
    var customModelDir by remember { mutableStateOf(hub.prefs.customModelDir) }

    var autoVadEnabled by remember { mutableStateOf(hub.prefs.autoVadEnabled) }
    var autoVadProfile by remember { mutableStateOf(hub.prefs.autoVadProfile) }
    var liveInterim by remember { mutableStateOf(hub.prefs.liveInterimEnabled) }

    var outputDeviceId by remember { mutableStateOf(hub.prefs.preferredOutputDeviceId) }
    var inputDeviceId by remember { mutableStateOf(hub.prefs.preferredInputDeviceId) }
    var deviceCatalog by remember { mutableStateOf(AudioDeviceCatalog()) }
    var modelRevision by remember { mutableStateOf(0) }
    var mediaPathInput by remember { mutableStateOf("") }
    var mediaStatus by remember { mutableStateOf("") }
    var isProcessingMedia by remember { mutableStateOf(false) }
    var mediaOrigText by remember { mutableStateOf("") }
    var mediaTransText by remember { mutableStateOf("") }
    var mediaSegments by remember { mutableStateOf<List<TimedTranscriptSegment>>(emptyList()) }
    var mediaSourceFileStem by remember { mutableStateOf("cohere-subtitles") }
    var mediaExportFormat by remember { mutableStateOf(SubtitleExportFormat.SRT) }
    var mediaExportTrack by remember { mutableStateOf(SubtitleTrackMode.BILINGUAL) }
    var historyExportFormat by remember { mutableStateOf(SubtitleExportFormat.SRT) }
    var historyExportTrack by remember { mutableStateOf(SubtitleTrackMode.BILINGUAL) }
    var bannerMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(clearLiveSignal) {
        if (clearLiveSignal > 0L) {
            mediaOrigText = ""
            mediaTransText = ""
            mediaSegments = emptyList()
            mediaSourceFileStem = "cohere-subtitles"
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

    LaunchedEffect(Unit) {
        refreshDevices()
        hub.ctranslate2.refreshInstalledPacks()
        hub.marianTranslator.refreshInstalledPacks()
        hub.refreshMemorySnapshot()
        if (hub.prefs.translatorBackend == DesktopTranslatorBackend.LOCAL_LLM) {
            scope.launch {
                val report = LocalLlmServiceDetector.discoverAll()
                llmDiscovery = report
                val pref = report.preferredService
                if (pref != null && pref.isOnline && !pref.recommendedModel.isNullOrBlank() && localLlmModel.isBlank()) {
                    localLlmModel = pref.recommendedModel
                    hub.prefs.localLlmEndpoint = pref.chatCompletionsUrl
                    hub.prefs.localLlmModel = localLlmModel
                }
            }
        }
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
        DesktopLeftRail(
            selectedTab = selectedTab,
            onSelectTab = { selectedTab = it },
            translatorBackend = translatorBackend,
            ggufVariant = ggufVariant,
            customGgufPath = customGgufPath,
            installedCt2Packs = installedCt2Packs,
            customCt2ModelDir = customCt2ModelDir,
            installedMarianPacks = installedMarianPacks,
            localMtSnap = localMtSnap,
            localLlmModel = localLlmModel,
            llmDiscovery = llmDiscovery,
            autoTranslate = autoTranslate,
            ggufSnap = ggufSnap,
            ct2Snap = ct2Snap,
            engineSnap = engineSnap,
            senseVoiceIsLoaded = senseVoiceState.isLoaded,
            memorySnap = memorySnap,
            overlayClickThrough = overlayClickThrough,
            onOverlayClickThroughChanged = onOverlayClickThroughChanged,
            themeMode = themeMode,
            onCycleThemeMode = { hub.setThemeMode(themeMode.next()) },
            uiLanguage = uiLanguage,
            onSelectUiLanguage = { hub.setUiLanguage(it) },
            onReleaseAllMemory = {
                scope.launch {
                    hub.releaseAllUnusedMemory(includeAsr = true)
                    bannerMessage = pickText(lang, "已釋放記憶體與顯存", "Released RAM & VRAM", "メモリを解放しました", "메모리 해제됨", "已释放内存与显存")
                }
            }
        )

        // Main workspace
        Column(modifier = Modifier.weight(1f).fillMaxHeight().padding(20.dp)) {
            AnimatedVisibility(visible = bannerMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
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
                    audioMeterFlow = hub.audioMeterState,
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
                    hasActiveModel = engineSnap.activeVariant != null || senseVoiceState.isLoaded ||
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
                    onExportLiveTxt = {
                        val segs = if (liveState.recentLines.isNotEmpty()) {
                            liveState.recentLines.reversed().mapIndexed { idx, line ->
                                TimedTranscriptSegment(
                                    index = idx + 1,
                                    startMs = (idx * 3_000L),
                                    endMs = (idx * 3_000L + 2_800L),
                                    originalText = line.originalText,
                                    translatedText = line.translatedText
                                )
                            }
                        } else if (liveState.latestOriginal.isNotBlank() || liveState.latestTranslated.isNotBlank()) {
                            listOf(
                                TimedTranscriptSegment(
                                    index = 1,
                                    startMs = 0L,
                                    endMs = 3_000L,
                                    originalText = liveState.latestOriginal,
                                    translatedText = liveState.latestTranslated
                                )
                            )
                        } else {
                            emptyList()
                        }
                        val content = SubtitleExporter.export(segs, SubtitleExportFormat.TXT, SubtitleTrackMode.BILINGUAL)
                        if (content.isBlank()) {
                            bannerMessage = strings.noExportRecords
                        } else {
                            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                            val saved = saveTextFileDialog(
                                title = strings.dialogExportSubtitle,
                                defaultName = "cohere-live-$stamp.txt",
                                content = content,
                                format = SubtitleExportFormat.TXT
                            )
                            if (saved != null) {
                                bannerMessage = strings.exportedTo(saved.absolutePath)
                            }
                        }
                    },
                    onClearMediaDisplay = {
                        mediaOrigText = ""
                        mediaTransText = ""
                        mediaSegments = emptyList()
                        mediaSourceFileStem = "cohere-subtitles"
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
                    mediaSegments = mediaSegments,
                    mediaExportFormat = mediaExportFormat,
                    mediaExportTrack = mediaExportTrack,
                    onMediaExportFormatChanged = { mediaExportFormat = it },
                    onMediaExportTrackChanged = { mediaExportTrack = it },
                    onExportMediaSubtitles = { format, track ->
                        val content = if (mediaSegments.isNotEmpty()) {
                            SubtitleExporter.export(mediaSegments, format, track, title = mediaSourceFileStem)
                        } else if (mediaOrigText.isNotBlank() || mediaTransText.isNotBlank()) {
                            SubtitleExporter.export(
                                listOf(
                                    TimedTranscriptSegment(
                                        index = 1,
                                        startMs = 0L,
                                        endMs = 5_000L,
                                        originalText = mediaOrigText,
                                        translatedText = mediaTransText
                                    )
                                ),
                                format,
                                track,
                                title = mediaSourceFileStem
                            )
                        } else {
                            ""
                        }
                        if (content.isBlank()) {
                            bannerMessage = strings.noExportRecords
                        } else {
                            val defaultName = "${mediaSourceFileStem.ifBlank { "cohere-subtitles" }}.${format.extension}"
                            val saved = saveTextFileDialog(strings.dialogExportSubtitle, defaultName, content, format)
                            if (saved != null) {
                                bannerMessage = strings.exportedTo(saved.absolutePath)
                            }
                        }
                    },
                    onPickAndTranscribeMedia = { path ->
                        val targetFile = File(path.trim())
                        if (!targetFile.isFile) {
                            bannerMessage = strings.fileNotFound(path.trim())
                            return@LiveAndTranscribePane
                        }
                        val hasAnyAsr = hub.engine != null ||
                            hub.prefs.selectedModelVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir) ||
                            senseVoiceState.isLoaded || senseVoiceState.isDownloaded
                        if (!hasAnyAsr) {
                            selectedTab = DesktopTab.SETTINGS
                            bannerMessage = strings.pleaseLoadModelFirst
                            return@LiveAndTranscribePane
                        }
                        scope.launch {
                            isProcessingMedia = true
                            mediaOrigText = ""
                            mediaTransText = ""
                            mediaSegments = emptyList()
                            mediaSourceFileStem = targetFile.nameWithoutExtension.ifBlank { "cohere-subtitles" }
                            mediaStatus = if (hub.engine == null && !senseVoiceState.isLoaded) strings.statusSpeechLoading else strings.decodingAudio(targetFile.name)
                            try {
                                val res = hub.transcribeMediaFileTimed(
                                    file = targetFile,
                                    sourceLanguage = sourceLang,
                                    targetLanguage = targetLang,
                                    transcriptMode = transcriptMode,
                                    autoTranslate = autoTranslate,
                                    convertTraditional = convertTw,
                                    onProgress = { status, segs ->
                                        mediaStatus = status
                                        mediaSegments = segs
                                        if (segs.isNotEmpty()) {
                                            mediaOrigText = segs.joinToString("\n") { it.originalText }
                                            mediaTransText = segs.mapNotNull { it.translatedText.takeIf(String::isNotBlank) }.joinToString("\n")
                                        }
                                    }
                                )
                                mediaSegments = res.segments
                                mediaOrigText = res.fullOriginalText
                                mediaTransText = res.fullTranslatedText
                                mediaStatus = strings.doneTotalRtf(LatencyFormatter.formatMs(res.totalLatencyMs), LatencyFormatter.formatRtf(res.rtf)) +
                                    " • ${res.segments.size} cues"
                                val m = LatencyMeasurement(
                                    inputMode = InputMode.MEDIA_FILE,
                                    sourceLabel = targetFile.name,
                                    audioDurationSec = res.audioDurationSec,
                                    captureOrDecodeLatencyMs = res.decodeLatencyMs,
                                    featureLatencyMs = 0L,
                                    encoderLatencyMs = 0L,
                                    firstTokenLatencyMs = 0L,
                                    asrLatencyMs = res.asrLatencyMs,
                                    translateLatencyMs = res.translateLatencyMs,
                                    totalLatencyMs = res.totalLatencyMs,
                                    rtf = res.rtf,
                                    chunkCount = res.segments.size,
                                    tokenCount = res.fullOriginalText.length
                                )
                                hub.appendHistoryAndRecordStats(
                                    DesktopHistoryItem(
                                        sourceLangCode = res.detectedSourceCode,
                                        targetLangCode = targetLang.code,
                                        transcriptText = res.fullOriginalText,
                                        translatedText = res.fullTranslatedText,
                                        audioDurationSec = res.audioDurationSec,
                                        inferenceTimeMs = res.asrLatencyMs,
                                        rtf = res.rtf,
                                        backendLabel = res.backendLabel,
                                        inputModeId = InputMode.MEDIA_FILE.id,
                                        sourceLabel = targetFile.name,
                                        decodeLatencyMs = res.decodeLatencyMs,
                                        firstTokenLatencyMs = 0L,
                                        translateLatencyMs = res.translateLatencyMs,
                                        totalLatencyMs = res.totalLatencyMs
                                    ),
                                    m
                                )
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
                    exportFormat = historyExportFormat,
                    exportTrack = historyExportTrack,
                    onExportFormatChanged = { historyExportFormat = it },
                    onExportTrackChanged = { historyExportTrack = it },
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
                        mediaSegments = emptyList()
                        mediaSourceFileStem = "cohere-subtitles"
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
                    onExport = { itemsToExport, format, track ->
                        val content = DesktopHistoryRepository.exportWithFormat(itemsToExport, format, track)
                        if (content.isBlank()) {
                            bannerMessage = strings.noExportRecords
                        } else {
                            val saved = saveTextFileDialog(strings.dialogExportSubtitle, "cohere-subtitles.${format.extension}", content, format)
                            if (saved != null) {
                                bannerMessage = strings.exportedTo(saved.absolutePath)
                            }
                        }
                    }
                )

                DesktopTab.SETTINGS -> DesktopSettingsTabHost(
                    hub = hub,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    epMode = epMode,
                    onEpModeChanged = { epMode = it },
                    numThreads = numThreads,
                    onNumThreadsChanged = { numThreads = it },
                    autoTranslate = autoTranslate,
                    onAutoTranslateChanged = { autoTranslate = it },
                    convertTw = convertTw,
                    onConvertTwChanged = { convertTw = it },
                    transcriptMode = transcriptMode,
                    onTranscriptModeChanged = { transcriptMode = it },
                    translatorBackend = translatorBackend,
                    onTranslatorBackendChanged = { translatorBackend = it },
                    ggufVariant = ggufVariant,
                    onGgufVariantChanged = { ggufVariant = it },
                    customGgufPath = customGgufPath,
                    onCustomGgufPathChanged = { customGgufPath = it },
                    onGgufRevisionBump = { ggufRevision++ },
                    ggufRevision = ggufRevision,
                    ct2PreferredMode = ct2PreferredMode,
                    onCt2PreferredModeChanged = { ct2PreferredMode = it },
                    customCt2ModelDir = customCt2ModelDir,
                    onCustomCt2ModelDirChanged = { customCt2ModelDir = it },
                    localLlmModel = localLlmModel,
                    onLocalLlmModelChanged = { localLlmModel = it },
                    llmDiscovery = llmDiscovery,
                    onLlmDiscoveryChanged = { llmDiscovery = it },
                    autoVadEnabled = autoVadEnabled,
                    onAutoVadEnabledChanged = { autoVadEnabled = it },
                    autoVadProfile = autoVadProfile,
                    onAutoVadProfileChanged = { autoVadProfile = it },
                    liveInterim = liveInterim,
                    onLiveInterimChanged = { liveInterim = it },
                    customModelDir = customModelDir,
                    onCustomModelDirChanged = { customModelDir = it },
                    modelRevision = modelRevision,
                    onModelRevisionBump = { modelRevision++ },
                    overlayShowOriginal = overlayShowOriginal,
                    onOverlayShowOriginalChanged = onOverlayShowOriginalChanged,
                    overlayClickThrough = overlayClickThrough,
                    onOverlayClickThroughChanged = onOverlayClickThroughChanged,
                    overlayFontSizeSp = overlayFontSizeSp,
                    overlayWidthPreset = overlayWidthPreset,
                    onOverlayWidthPresetChanged = onOverlayWidthPresetChanged,
                    overlayHistoryLines = overlayHistoryLines,
                    onOverlayHistoryLinesChanged = onOverlayHistoryLinesChanged,
                    onResetOverlayPosition = onResetOverlayPosition,
                    onStartLiveNow = { selectedTab = DesktopTab.LIVE },
                    onBanner = { bannerMessage = it }
                )
            }
        }
    }
}

@Composable
private fun DesktopSettingsTabHost(
    hub: DesktopEngineHub,
    sourceLang: CohereLanguage,
    targetLang: TargetLanguage,
    epMode: DesktopExecutionProvider,
    onEpModeChanged: (DesktopExecutionProvider) -> Unit,
    numThreads: Int,
    onNumThreadsChanged: (Int) -> Unit,
    autoTranslate: Boolean,
    onAutoTranslateChanged: (Boolean) -> Unit,
    convertTw: Boolean,
    onConvertTwChanged: (Boolean) -> Unit,
    transcriptMode: TranscriptMode,
    onTranscriptModeChanged: (TranscriptMode) -> Unit,
    translatorBackend: DesktopTranslatorBackend,
    onTranslatorBackendChanged: (DesktopTranslatorBackend) -> Unit,
    ggufVariant: EmbeddedGgufModelVariant,
    onGgufVariantChanged: (EmbeddedGgufModelVariant) -> Unit,
    customGgufPath: String,
    onCustomGgufPathChanged: (String) -> Unit,
    onGgufRevisionBump: () -> Unit,
    ggufRevision: Int,
    ct2PreferredMode: String,
    onCt2PreferredModeChanged: (String) -> Unit,
    customCt2ModelDir: String,
    onCustomCt2ModelDirChanged: (String) -> Unit,
    localLlmModel: String,
    onLocalLlmModelChanged: (String) -> Unit,
    llmDiscovery: LocalLlmDiscoveryReport?,
    onLlmDiscoveryChanged: (LocalLlmDiscoveryReport?) -> Unit,
    autoVadEnabled: Boolean,
    onAutoVadEnabledChanged: (Boolean) -> Unit,
    autoVadProfile: com.cohere.transcribe.core.AutoVadProfile,
    onAutoVadProfileChanged: (com.cohere.transcribe.core.AutoVadProfile) -> Unit,
    liveInterim: Boolean,
    onLiveInterimChanged: (Boolean) -> Unit,
    customModelDir: String,
    onCustomModelDirChanged: (String) -> Unit,
    modelRevision: Int,
    onModelRevisionBump: () -> Unit,
    overlayShowOriginal: Boolean,
    onOverlayShowOriginalChanged: (Boolean) -> Unit,
    overlayClickThrough: Boolean,
    onOverlayClickThroughChanged: (Boolean) -> Unit,
    overlayFontSizeSp: Float,
    overlayWidthPreset: String,
    onOverlayWidthPresetChanged: (String) -> Unit,
    overlayHistoryLines: Int,
    onOverlayHistoryLinesChanged: (Int) -> Unit,
    onResetOverlayPosition: () -> Unit,
    onStartLiveNow: () -> Unit,
    onBanner: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current

    val uiLanguage by hub.uiLanguage.collectAsState()
    val themeMode by hub.themeMode.collectAsState()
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
    val benchmarkReport by hub.benchmarkReport.collectAsState()
    val isBenchmarkRunning by hub.isBenchmarkRunning.collectAsState()
    val asrBenchmarkReport by hub.asrBenchmarkReport.collectAsState()
    val isAsrBenchmarkRunning by hub.isAsrBenchmarkRunning.collectAsState()
    val senseVoiceState by hub.senseVoiceState.collectAsState()
    val downloads by hub.downloadManager.progress.collectAsState()
    val mtDownloads by hub.translationDownloadManager.progress.collectAsState()
    val detectedGpus by hub.detectedGpus.collectAsState()
    val systemCudaInfo by hub.systemCudaInfo.collectAsState()
    val gpuPluginDownloads by hub.gpuPluginDownloadManager.progress.collectAsState()
    val userGlossaryText by hub.glossaryTextFlow.collectAsState()

    var asrExecutionMode by remember { mutableStateOf(hub.prefs.asrExecutionMode) }
    var benchAudioPreset by remember { mutableStateOf("auto") }
    var benchCustomAudioFile by remember { mutableStateOf<File?>(null) }
    var asrBenchAudioPreset by remember { mutableStateOf("auto") }
    var asrBenchCustomAudioFile by remember { mutableStateOf<File?>(null) }
    var preferredGpuAdapterKey by remember { mutableStateOf(hub.prefs.preferredGpuAdapterKey) }
    var gpuPluginRevision by remember { mutableStateOf(0) }
    var ggufUseGpu by remember { mutableStateOf(hub.prefs.ggufUseGpu) }
    var autoUnloadIdleMinutes by remember { mutableStateOf(hub.prefs.autoUnloadIdleMinutes) }
    var localLlmEndpoint by remember { mutableStateOf(hub.prefs.localLlmEndpoint) }
    var isProbingLlm by remember { mutableStateOf(false) }
    var isTestingTranslation by remember { mutableStateOf(false) }
    var translationTestStatus by remember { mutableStateOf<String?>(null) }
    var apiEndpoint by remember { mutableStateOf(hub.prefs.apiEndpoint) }
    var apiKey by remember { mutableStateOf(hub.prefs.apiKey) }
    var apiModel by remember { mutableStateOf(hub.prefs.apiModel) }
    var customMtModelDir by remember { mutableStateOf(hub.prefs.customTranslationModelDir) }
    var vadThreshold by remember { mutableStateOf(hub.prefs.vadThreshold) }
    var vadHangoverMs by remember { mutableStateOf(hub.prefs.vadHangoverMs) }
    var vadHardSplitMs by remember { mutableStateOf(hub.prefs.vadHardSplitMs) }
    var stickyAuto by remember { mutableStateOf(hub.prefs.enableStickyAutoLanguage) }
    var repGuard by remember { mutableStateOf(hub.prefs.enableRepetitionGuard) }
    var sanitizer by remember { mutableStateOf(hub.prefs.enableTranscriptSanitizer) }
    var strictVad by remember { mutableStateOf(hub.prefs.enableStrictVadFilter) }
    var mtModelRevision by remember { mutableStateOf(0) }

    fun probeLocalLlmServices(autoBindIfEmpty: Boolean = false) {
        scope.launch {
            isProbingLlm = true
            try {
                val report = LocalLlmServiceDetector.discoverAll()
                onLlmDiscoveryChanged(report)
                val pref = report.preferredService
                if (pref != null && pref.isOnline && !pref.recommendedModel.isNullOrBlank()) {
                    if (autoBindIfEmpty && localLlmModel.isBlank()) {
                        localLlmEndpoint = pref.chatCompletionsUrl
                        onLocalLlmModelChanged(pref.recommendedModel)
                        hub.prefs.localLlmEndpoint = localLlmEndpoint
                        hub.prefs.localLlmModel = pref.recommendedModel
                    }
                }
            } finally {
                isProbingLlm = false
            }
        }
    }

    ModelsAndSettingsPane(
        uiLanguage = uiLanguage,
        onUiLanguageSelected = { hub.setUiLanguage(it) },
        themeMode = themeMode,
        onThemeModeSelected = { hub.setThemeMode(it) },
        asrBenchmarkReport = asrBenchmarkReport,
        isAsrBenchmarkRunning = isAsrBenchmarkRunning,
        asrBenchAudioPreset = asrBenchAudioPreset,
        asrBenchCustomAudioFileName = asrBenchCustomAudioFile?.name,
        onAsrBenchAudioPresetChanged = {
            asrBenchAudioPreset = it
            if (it != "custom") asrBenchCustomAudioFile = null
        },
        onPickAsrBenchCustomAudio = {
            pickFileDialog(pickText(lang, "選擇語音模型實測音檔", "Select ASR Benchmark Audio", "ASR ベンチマーク音声選択", "ASR 벤치마크 오디오 선택", "选择语音模型实测音频"))?.let { f ->
                asrBenchCustomAudioFile = f
                asrBenchAudioPreset = "custom"
            }
        },
        onRunAsrBenchmark = {
            scope.launch {
                val rep = hub.runAsrBenchmark(
                    audioPreset = asrBenchAudioPreset,
                    customAudioFile = asrBenchCustomAudioFile
                )
                onBanner(rep.recommendationReason)
            }
        },
        onApplyAsrRecommendation = { mode ->
            asrExecutionMode = mode
            hub.prefs.asrExecutionMode = mode
            onBanner(pickText(lang, "已套用推薦辨識模式", "Applied recommended ASR mode", "推奨認識モードを適用", "권장 인식 모드 적용됨", "已应用推荐识别模式"))
        },
        memorySnap = memorySnap,
        autoUnloadIdleMinutes = autoUnloadIdleMinutes,
        onAutoUnloadIdleMinutesChanged = { mins ->
            autoUnloadIdleMinutes = mins
            hub.prefs.autoUnloadIdleMinutes = mins
        },
        onReleaseAllMemory = {
            scope.launch {
                hub.releaseAllUnusedMemory(includeAsr = true)
                onBanner(pickText(lang, "已立即釋放未使用的記憶體與顯存", "Released unused RAM & VRAM", "未使用のメモリと VRAM を解放しました", "미사용 메모리 및 VRAM을 해제했습니다", "已立即释放未使用的内存与显存"))
            }
        },
        onApplySmartAutoConfig = {
            val msg = hub.applySmartAutoConfig()
            onEpModeChanged(hub.prefs.executionProvider)
            asrExecutionMode = hub.prefs.asrExecutionMode
            ggufUseGpu = hub.prefs.ggufUseGpu
            onNumThreadsChanged(hub.prefs.numThreads)
            onTranslatorBackendChanged(hub.prefs.translatorBackend)
            onCt2PreferredModeChanged(hub.prefs.ct2PreferredMode)
            onAutoVadEnabledChanged(hub.prefs.autoVadEnabled)
            onAutoVadProfileChanged(hub.prefs.autoVadProfile)
            onLiveInterimChanged(hub.prefs.liveInterimEnabled)
            autoUnloadIdleMinutes = hub.prefs.autoUnloadIdleMinutes
            onOverlayHistoryLinesChanged(hub.prefs.overlayHistoryLines)
            onBanner(msg)
        },
        onStartLiveNow = onStartLiveNow,
        liveAutoVadStatus = liveState.autoVadStatus,
        audioMeterFlow = hub.audioMeterState,
        isLiveRunning = liveState.isRunning,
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
            onEpModeChanged(nextEp)
            hub.prefs.executionProvider = nextEp
            scope.launch {
                if (hub.embeddedGguf.isRunning) {
                    hub.embeddedGguf.unload()
                }
                val active = engineSnap.activeVariant
                if (active != null) {
                    val res = hub.loadModel(active, nextEp, numThreads)
                    onBanner(res.fold(
                        onSuccess = { (eng, notice) -> notice ?: "✓ ${eng.metadata.providerLabel}" },
                        onFailure = { it.message ?: strings.processFailed("") }
                    ))
                } else {
                    onBanner(if (enableGpu) {
                        pickText(lang, "已開啟自動 GPU 加速", "Auto GPU acceleration enabled", "自動 GPU 加速を有効化", "자동 GPU 가속 켜짐", "已开启自动 GPU 加速")
                    } else {
                        pickText(lang, "已切換為僅 CPU 模式", "Switched to CPU-only mode", "CPU のみモードに切替", "CPU 전용 모드로 전환됨", "已切换为仅 CPU 模式")
                    })
                }
            }
        },
        onSelectGgufVariant = { variant ->
            onGgufVariantChanged(variant)
            scope.launch {
                hub.selectGgufVariant(variant)
                hub.selectTranslatorBackend(DesktopTranslatorBackend.EMBEDDED_GGUF)
                onTranslatorBackendChanged(DesktopTranslatorBackend.EMBEDDED_GGUF)
                translationTestStatus = null
            }
        },
        onPickCustomGgufFile = {
            pickFileDialog(pickText(lang, "選擇本機 .gguf 翻譯模型", "Select local .gguf translation model", ".gguf モデルファイルを選択", "로컬 .gguf 파일 선택", "选择本地 .gguf 翻译模型"))?.let { f ->
                if (f.name.endsWith(".gguf", ignoreCase = true)) {
                    onCustomGgufPathChanged(f.absolutePath)
                    hub.prefs.customGgufModelPath = f.absolutePath
                    onGgufVariantChanged(EmbeddedGgufModelVariant.CUSTOM_GGUF)
                    hub.prefs.selectedGgufModelVariant = EmbeddedGgufModelVariant.CUSTOM_GGUF
                    onGgufRevisionBump()
                    scope.launch {
                        hub.selectGgufVariant(EmbeddedGgufModelVariant.CUSTOM_GGUF)
                        hub.selectTranslatorBackend(DesktopTranslatorBackend.EMBEDDED_GGUF)
                        onTranslatorBackendChanged(DesktopTranslatorBackend.EMBEDDED_GGUF)
                    }
                } else {
                    onBanner(pickText(lang, "請選擇 .gguf 檔案", "Please select a .gguf file", ".gguf ファイルを選択してください", ".gguf 파일을 선택하세요", "请选择 .gguf 文件"))
                }
            }
        },
        onDownloadGguf = { variant ->
            scope.launch {
                val res = hub.embeddedGguf.downloadVariant(variant)
                onGgufRevisionBump()
                onBanner(res.fold(
                    onSuccess = {
                        onGgufVariantChanged(variant)
                        hub.selectGgufVariant(variant)
                        "✓ ${variant.shortBadge(lang)}"
                    },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onCancelGguf = { hub.embeddedGguf.cancelDownload(it) },
        onDeleteGguf = { variant ->
            scope.launch {
                hub.embeddedGguf.deleteVariantFiles(variant)
                onGgufRevisionBump()
                hub.refreshMemorySnapshot()
                onBanner("${strings.delete}: ${variant.shortBadge(lang)}")
            }
        },
        onUnloadGguf = {
            scope.launch {
                hub.embeddedGguf.unload()
                hub.refreshMemorySnapshot()
                onBanner(strings.unload)
            }
        },
        ct2PreferredMode = ct2PreferredMode,
        onCt2PreferredModeChanged = { mode ->
            onCt2PreferredModeChanged(mode)
            hub.prefs.ct2PreferredMode = mode
        },
        customCt2ModelDir = customCt2ModelDir,
        onPickCustomCt2Dir = {
            pickDirectoryDialog(strings.dialogPickModelDir)?.let { dir ->
                onCustomCt2ModelDirChanged(dir.absolutePath)
                hub.prefs.customCt2ModelDir = dir.absolutePath
                scope.launch {
                    hub.selectTranslatorBackend(DesktopTranslatorBackend.CTRANSLATE2)
                    onTranslatorBackendChanged(DesktopTranslatorBackend.CTRANSLATE2)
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
                onBanner(res.fold(
                    onSuccess = { count -> "✓ OPUS-MT ($count/${Ct2ModelPack.opusQuickPacks.size})" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onCancelAllOpusDownloads = { hub.ctranslate2.cancelAllOpusDownloads() },
        onDeleteAllOpusPacks = {
            scope.launch {
                val removed = hub.ctranslate2.deleteAllOpusPacks()
                hub.refreshMemorySnapshot()
                onBanner("${strings.remove}: OPUS-MT ($removed)")
            }
        },
        marianBatchDownload = marianBatchDownload,
        onDownloadAllMarianPacks = {
            scope.launch {
                val res = hub.marianTranslator.downloadAllPacks()
                onBanner(res.fold(
                    onSuccess = { count -> "✓ MarianMT ($count/${MarianModelPack.entries.size})" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onCancelAllMarianDownloads = { hub.marianTranslator.cancelAllDownloads() },
        onDeleteAllMarianPacks = {
            scope.launch {
                val removed = hub.marianTranslator.deleteAllPacks()
                hub.refreshMemorySnapshot()
                onBanner("${strings.remove}: MarianMT ($removed)")
            }
        },
        benchmarkReport = benchmarkReport,
        isBenchmarkRunning = isBenchmarkRunning,
        benchAudioPreset = benchAudioPreset,
        benchCustomAudioFileName = benchCustomAudioFile?.name,
        onBenchAudioPresetChanged = { benchAudioPreset = it; if (it != "custom") benchCustomAudioFile = null },
        onPickBenchCustomAudio = {
            pickFileDialog(pickText(lang, "選擇 Benchmark 測試音檔", "Select Benchmark Audio File", "ベンチマーク音声ファイル選択", "벤치마크 오디오 파일 선택", "选择 Benchmark 测试音频"))?.let { f ->
                benchCustomAudioFile = f
                benchAudioPreset = "custom"
            }
        },
        onRunBenchmark = {
            scope.launch {
                val report = hub.runTranslationBenchmark(
                    targetLanguage = targetLang,
                    includeOnline = true,
                    audioPreset = benchAudioPreset,
                    customAudioFile = benchCustomAudioFile
                )
                onBanner(report.recommendationReason)
            }
        },
        asrExecutionMode = asrExecutionMode,
        onAsrExecutionModeChanged = { mode ->
            asrExecutionMode = mode
            hub.prefs.asrExecutionMode = mode
        },
        userGlossaryText = userGlossaryText,
        onUserGlossaryTextChanged = { raw ->
            hub.setUserGlossaryText(raw)
        },
        senseVoiceState = senseVoiceState,
        onDownloadSenseVoice = {
            scope.launch {
                val res = hub.downloadSenseVoice()
                if (res.isSuccess) {
                    hub.loadSenseVoice()
                } else {
                    onBanner(res.exceptionOrNull()?.message ?: strings.processFailed("SenseVoice"))
                }
            }
        },
        onCancelSenseVoiceDownload = { hub.cancelSenseVoiceDownload() },
        onLoadSenseVoice = { scope.launch { hub.loadSenseVoice() } },
        onUnloadSenseVoice = { scope.launch { hub.unloadSenseVoice() } },
        onDeleteSenseVoice = { scope.launch { hub.deleteSenseVoice() } },
        onApplyBenchmarkRecommendation = { recId ->
            scope.launch {
                hub.applyBenchmarkRecommendation(recId)
                onTranslatorBackendChanged(hub.prefs.translatorBackend)
                onCt2PreferredModeChanged(hub.prefs.ct2PreferredMode)
                onGgufVariantChanged(hub.prefs.selectedGgufModelVariant)
                onBanner("✓ ${DesktopModelGuideCatalog.engineGuide(recId, lang).title}")
            }
        },
        onDownloadCt2Pack = { pack ->
            scope.launch {
                val res = hub.ctranslate2.downloadPack(pack)
                onBanner(res.fold(
                    onSuccess = { "✓ ${pack.shortBadgeZh}" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onCancelCt2Download = { hub.ctranslate2.cancelDownload(it) },
        onDeleteCt2Pack = { pack ->
            scope.launch {
                hub.ctranslate2.deletePack(pack)
                hub.refreshMemorySnapshot()
                onBanner("${strings.remove}: ${pack.shortBadgeZh}")
            }
        },
        onUnloadCt2 = {
            scope.launch {
                hub.ctranslate2.unload()
                hub.refreshMemorySnapshot()
                onBanner(strings.unload)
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
                onCustomModelDirChanged(dir.absolutePath)
                hub.prefs.customModelDir = dir.absolutePath
                onModelRevisionBump()
            }
        },
        onDownloadModel = { variant ->
            scope.launch {
                val res = hub.downloadManager.downloadVariant(variant)
                onModelRevisionBump()
                onBanner(res.fold(
                    onSuccess = { "✓ ${variant.displayName(lang)}" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onCancelDownload = { hub.downloadManager.cancelDownload(it) },
        onDeleteModel = { variant ->
            hub.downloadManager.deleteVariantFiles(variant)
            onModelRevisionBump()
            onBanner("${strings.delete}: ${variant.displayName(lang)}")
        },
        onLoadModel = { variant ->
            scope.launch {
                val res = hub.loadModel(variant, epMode, numThreads)
                onBanner(res.fold(
                    onSuccess = { (_, notice) -> notice ?: "✓ ${variant.displayName(lang)}" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onUnloadModel = {
            scope.launch {
                hub.unloadModel()
                onBanner(strings.unload)
            }
        },
        epMode = epMode,
        onEpModeChanged = {
            onEpModeChanged(it)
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
                    onBanner(res.fold(
                        onSuccess = { (eng, notice) -> notice ?: "✓ ${eng.metadata.providerLabel}" },
                        onFailure = { it.message ?: strings.processFailed("") }
                    ))
                }
            }
        },
        gpuPluginDownloads = gpuPluginDownloads,
        gpuPluginRevision = gpuPluginRevision,
        onDownloadGpuPlugin = { pack ->
            scope.launch {
                val res = hub.gpuPluginDownloadManager.downloadAndInstall(pack)
                gpuPluginRevision++
                onBanner(res.fold(
                    onSuccess = { "✓ ${pack.id}" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onCancelGpuPlugin = { hub.gpuPluginDownloadManager.cancelDownload(it) },
        onDeleteGpuPlugin = { pack ->
            hub.gpuPluginDownloadManager.deletePlugin(pack)
            gpuPluginRevision++
            onBanner("${strings.remove}: ${pack.id}")
        },
        numThreads = numThreads,
        onThreadsChanged = {
            onNumThreadsChanged(it)
            hub.prefs.numThreads = it
        },
        transcriptMode = transcriptMode,
        onTranscriptModeChanged = {
            onTranscriptModeChanged(it)
            hub.prefs.transcriptMode = it
        },
        autoTranslate = autoTranslate,
        onAutoTranslateChanged = {
            onAutoTranslateChanged(it)
            hub.setAutoTranslate(it)
        },
        convertTw = convertTw,
        onConvertTwChanged = {
            onConvertTwChanged(it)
            hub.prefs.convertChineseToTraditional = it
        },
        translatorBackend = translatorBackend,
        onTranslatorBackendChanged = {
            onTranslatorBackendChanged(it)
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
                onBanner(res.fold(
                    onSuccess = { "✓ ${pack.displayName(lang)}" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onCancelMarianDownload = { hub.marianTranslator.cancelDownload(it) },
        onDeleteMarianPack = { pack ->
            scope.launch {
                hub.marianTranslator.deletePack(pack)
                onBanner("${strings.remove}: ${pack.shortBadge(lang)}")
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
                        onBanner("✓ ${variant.displayName(lang)} — ${strings.loading}")
                        val loadRes = hub.loadTranslationModel(variant, numThreads)
                        onBanner(loadRes.fold(
                            onSuccess = { "✓ ${variant.displayName(lang)}" },
                            onFailure = { it.message ?: strings.processFailed("") }
                        ))
                    },
                    onFailure = { onBanner(it.message ?: strings.processFailed("")) }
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
                onBanner("${strings.delete}: ${variant.displayName(lang)}")
            }
        },
        onLoadMtModel = { variant ->
            scope.launch {
                val res = hub.loadTranslationModel(variant, numThreads)
                onBanner(res.fold(
                    onSuccess = { "✓ ${variant.displayName(lang)}" },
                    onFailure = { it.message ?: strings.processFailed("") }
                ))
            }
        },
        onUnloadMtModel = {
            scope.launch {
                hub.unloadTranslationModel()
                onBanner(strings.unload)
            }
        },
        localLlmEndpoint = localLlmEndpoint,
        onLocalLlmEndpointChanged = {
            localLlmEndpoint = it
            hub.prefs.localLlmEndpoint = it
        },
        localLlmModel = localLlmModel,
        onLocalLlmModelChanged = {
            onLocalLlmModelChanged(it)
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
        autoVadEnabled = autoVadEnabled,
        onAutoVadEnabledChanged = {
            onAutoVadEnabledChanged(it)
            hub.prefs.autoVadEnabled = it
            hub.invalidateVadConfigCache()
        },
        autoVadProfile = autoVadProfile,
        onAutoVadProfileChanged = {
            onAutoVadProfileChanged(it)
            hub.prefs.autoVadProfile = it
            if (it == com.cohere.transcribe.core.AutoVadProfile.CHANT && !autoVadEnabled) {
                onAutoVadEnabledChanged(true)
                hub.prefs.autoVadEnabled = true
            }
            hub.invalidateVadConfigCache()
        },
        vadThreshold = vadThreshold,
        onVadThresholdChanged = {
            vadThreshold = it
            hub.prefs.vadThreshold = it
            hub.invalidateVadConfigCache()
        },
        vadHangoverMs = vadHangoverMs,
        onVadHangoverChanged = {
            vadHangoverMs = it
            hub.prefs.vadHangoverMs = it
            hub.invalidateVadConfigCache()
        },
        vadHardSplitMs = vadHardSplitMs,
        onVadHardSplitChanged = {
            vadHardSplitMs = it
            hub.prefs.vadHardSplitMs = it
            hub.invalidateVadConfigCache()
        },
        liveInterim = liveInterim,
        onLiveInterimChanged = {
            onLiveInterimChanged(it)
            hub.prefs.liveInterimEnabled = it
            hub.invalidateVadConfigCache()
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
            hub.invalidateVadConfigCache()
        },
        overlayShowOriginal = overlayShowOriginal,
        onOverlayShowOriginalChanged = onOverlayShowOriginalChanged,
        overlayClickThrough = overlayClickThrough,
        onOverlayClickThroughChanged = onOverlayClickThroughChanged,
        overlayFontSizeSp = overlayFontSizeSp,
        overlayWidthPreset = overlayWidthPreset,
        onOverlayWidthPresetChanged = onOverlayWidthPresetChanged,
        overlayHistoryLines = overlayHistoryLines,
        onOverlayHistoryLinesChanged = onOverlayHistoryLinesChanged,
        onResetOverlayPosition = {
            onResetOverlayPosition()
            onBanner(strings.overlayPositionResetNotice)
        }
    )
}

@Composable
private fun DesktopLeftRail(
    selectedTab: DesktopTab,
    onSelectTab: (DesktopTab) -> Unit,
    translatorBackend: DesktopTranslatorBackend,
    ggufVariant: EmbeddedGgufModelVariant,
    customGgufPath: String,
    installedCt2Packs: Set<Ct2ModelPack>,
    customCt2ModelDir: String,
    installedMarianPacks: Set<MarianModelPack>,
    localMtSnap: LocalMtEngineSnapshot,
    localLlmModel: String,
    llmDiscovery: LocalLlmDiscoveryReport?,
    autoTranslate: Boolean,
    ggufSnap: EmbeddedGgufSnapshot,
    ct2Snap: Ct2EngineSnapshot,
    engineSnap: EngineSessionSnapshot,
    senseVoiceIsLoaded: Boolean,
    memorySnap: DesktopMemorySnapshot,
    overlayClickThrough: Boolean,
    onOverlayClickThroughChanged: (Boolean) -> Unit,
    themeMode: AppThemeMode,
    onCycleThemeMode: () -> Unit,
    uiLanguage: AppUiLanguage,
    onSelectUiLanguage: (AppUiLanguage) -> Unit,
    onReleaseAllMemory: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val sem = LocalDesktopSemanticColors.current
    var langMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.width(220.dp).fillMaxHeight(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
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

            val txReady = when (translatorBackend) {
                DesktopTranslatorBackend.EMBEDDED_GGUF -> ggufVariant.isDownloaded(customPath = customGgufPath)
                DesktopTranslatorBackend.CTRANSLATE2 -> installedCt2Packs.isNotEmpty() || customCt2ModelDir.isNotBlank()
                DesktopTranslatorBackend.MARIAN_MT -> installedMarianPacks.isNotEmpty()
                DesktopTranslatorBackend.LOCAL_ONNX -> localMtSnap.activeVariant != null
                DesktopTranslatorBackend.LOCAL_LLM -> localLlmModel.isNotBlank() || llmDiscovery?.anyOnline == true
                else -> autoTranslate
            }
            val asrReady = engineSnap.activeVariant != null || senseVoiceIsLoaded
            val txBadgeTitle = when {
                !autoTranslate -> strings.statusAutoTxOff
                ggufSnap.isStarting -> pickText(lang, "⏳ 啟動 GGUF…", "⏳ Starting GGUF…", "⏳ GGUF 起動中…", "⏳ GGUF 시작 중…", "⏳ 启动 GGUF…")
                localMtSnap.isLoading -> strings.statusLocalMtLoading
                translatorBackend == DesktopTranslatorBackend.EMBEDDED_GGUF -> when {
                    ggufSnap.isRunning -> "● ${ggufSnap.activeBackendLabel}"
                    ggufVariant.isDownloaded(customPath = customGgufPath) -> "○ ${ggufVariant.shortBadge(lang)}"
                    else -> pickText(lang, "未下載 ${ggufVariant.shortBadge(lang)}", "Get ${ggufVariant.shortBadge(lang)}", "${ggufVariant.shortBadge(lang)} 未取得", "${ggufVariant.shortBadge(lang)} 미설치", "未下载 ${ggufVariant.shortBadge(lang)}")
                }
                translatorBackend == DesktopTranslatorBackend.CTRANSLATE2 -> when {
                    ct2Snap.isRunning -> "● ${ct2Snap.loadedPack?.shortBadgeZh ?: "CTranslate2"}"
                    installedCt2Packs.isNotEmpty() -> "○ CTranslate2 (${installedCt2Packs.size})"
                    else -> pickText(lang, "未下載 CT2", "Get CT2", "CT2 未取得", "CT2 미설치", "未下载 CT2")
                }
                translatorBackend == DesktopTranslatorBackend.MARIAN_MT ->
                    if (installedMarianPacks.isNotEmpty()) strings.statusMarianPacks(installedMarianPacks.size) else strings.statusNeedMarian
                translatorBackend == DesktopTranslatorBackend.LOCAL_ONNX ->
                    if (localMtSnap.activeVariant != null) "● ${localMtSnap.activeVariant!!.shortBadge(lang)}" else strings.statusNeedNllb
                translatorBackend == DesktopTranslatorBackend.LOCAL_LLM ->
                    if (localLlmModel.isNotBlank()) "● Qwen ($localLlmModel)" else "● Qwen LLM"
                else -> "● ${translatorBackend.shortBadge(lang)}"
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().clickable { onSelectTab(DesktopTab.SETTINGS) }
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (asrReady) sem.successFg else sem.warningFg))
                        Text(
                            text = when {
                                engineSnap.isLoading -> strings.statusSpeechLoading
                                engineSnap.activeVariant != null -> engineSnap.activeVariant!!.displayName(lang).substringAfter("2.0 ")
                                senseVoiceIsLoaded -> "SenseVoice-Small"
                                else -> strings.statusSpeechMissing
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (txReady) sem.infoFg else sem.vadIdleDot))
                        Text(
                            text = txBadgeTitle,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            NavItem(DesktopTab.LIVE, selectedTab == DesktopTab.LIVE, Icons.Rounded.Subtitles, strings) {
                onSelectTab(DesktopTab.LIVE)
            }
            NavItem(DesktopTab.HISTORY, selectedTab == DesktopTab.HISTORY, Icons.Rounded.History, strings) {
                onSelectTab(DesktopTab.HISTORY)
            }
            NavItem(DesktopTab.SETTINGS, selectedTab == DesktopTab.SETTINGS, Icons.Rounded.Settings, strings) {
                onSelectTab(DesktopTab.SETTINGS)
            }

            Spacer(Modifier.weight(1f))

            val hasLoadedAny = memorySnap.asrLoadedLabel.isNotBlank() || memorySnap.translatorLoadedLabel.isNotBlank()
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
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
                        tint = if (hasLoadedAny) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant,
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
                            color = if (hasLoadedAny) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant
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
                            onClick = onReleaseAllMemory,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(pickText(lang, "釋放", "Free", "解放", "해제", "释放"), fontSize = 10.sp, color = sem.warningFg)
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clickable { onCycleThemeMode() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = when (themeMode) {
                                AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                                AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                AppThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                            },
                            contentDescription = themeMode.displayName(lang),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = themeMode.shortLabel(lang),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().clickable { langMenuExpanded = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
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
                                    onSelectUiLanguage(option)
                                }
                            )
                        }
                    }
                }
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
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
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
    audioMeterFlow: kotlinx.coroutines.flow.StateFlow<com.cohere.transcribe.desktop.service.AudioMeterState>,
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
    onExportLiveTxt: () -> Unit,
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
    mediaSegments: List<TimedTranscriptSegment>,
    mediaExportFormat: SubtitleExportFormat,
    mediaExportTrack: SubtitleTrackMode,
    onMediaExportFormatChanged: (SubtitleExportFormat) -> Unit,
    onMediaExportTrackChanged: (SubtitleTrackMode) -> Unit,
    onExportMediaSubtitles: (SubtitleExportFormat, SubtitleTrackMode) -> Unit,
    onPickAndTranscribeMedia: (String) -> Unit,
    sysStats: ModeLatencyStats,
    micStats: ModeLatencyStats,
    mediaStats: ModeLatencyStats,
    onResetStats: () -> Unit,
    onCopyNotice: (String) -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val sem = LocalDesktopSemanticColors.current
    var showLatencyDetails by remember { mutableStateOf(false) }

    val needsSetup = !hasActiveModel || needsMarianPack || translatorSetupHint != null
    val showQuickSetupStrip = needsSetup && (!onboardingDismissed || ct2BatchDownload.isDownloading)

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Compact 1-row setup strip (automatically hidden once ASR & translator are ready)
        AnimatedVisibility(visible = showQuickSetupStrip) {
            Surface(
                color = sem.warningBg,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, sem.warningBorder),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val summary = when {
                                !hasActiveModel -> strings.quickStartNeedModel
                                needsMarianPack -> strings.quickStartNeedMarian
                                translatorSetupHint != null -> translatorSetupHint
                                else -> ""
                            }
                            Text(
                                text = summary,
                                fontSize = 12.sp,
                                color = sem.warningFg,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (translatorSetupHint != null && opusInstalledCount < opusTotalCount) {
                            if (ct2BatchDownload.isDownloading) {
                                OutlinedButton(onClick = onCancelAllOpusDownloads) { Text(strings.cancel, fontSize = 11.5.sp) }
                            } else {
                                Button(onClick = onDownloadAllOpusPacks) {
                                    Text(pickText(lang, "一鍵全裝 OPUS", "Install OPUS", "OPUS 一括", "OPUS 설치", "一键全装 OPUS"), fontSize = 11.5.sp)
                                }
                            }
                        }
                        OutlinedButton(onClick = onGoToModels) {
                            Text(strings.quickStartGoSettings, fontSize = 11.5.sp)
                        }
                        TextButton(onClick = onDismissOnboarding) {
                            Text(pickText(lang, "隱藏", "Hide", "非表示", "숨기기", "隐藏"), fontSize = 11.sp)
                        }
                    }
                    if (ct2BatchDownload.isDownloading) {
                        LinearProgressIndicator(progress = { ct2BatchDownload.progressFraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${ct2BatchDownload.completedCount}/${ct2BatchDownload.totalCount} • ${(ct2BatchDownload.progressFraction * 100).roundToInt()}% • ${LatencyFormatter.formatBytes(ct2BatchDownload.speedBytesPerSec)}/s",
                            fontSize = 11.sp,
                            color = sem.infoFg
                        )
                    }
                }
            }
        }

        // Unified Clean Control Card (Source, Languages, Device/File, Start/Stop, VAD Status)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Row 1: Input Mode + Languages
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InputMode.entries.forEach { mode ->
                        FilterChip(
                            selected = activeInputMode == mode,
                            onClick = { onInputModeSelected(mode) },
                            label = { Text(mode.shortLabel(lang), fontSize = 12.sp) },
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
                    IconButton(onClick = onSwapLanguages, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = strings.swapLanguages, modifier = Modifier.size(17.dp))
                    }
                    DropdownSelector(
                        label = targetLang.displayName(lang),
                        items = TargetLanguage.entries.map { it.displayName(lang) to it },
                        onSelected = onTargetLangSelected
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                // Row 2: Device / File + Actions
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
                        IconButton(onClick = onRefreshDevices, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshDevices, modifier = Modifier.size(16.dp))
                        }

                        FilterChip(
                            selected = noHistoryMode,
                            onClick = { onNoHistoryModeChanged(!noHistoryMode) },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = {
                                Text(
                                    pickText(lang, "無紀錄", "No-History", "履歴オフ", "기록안함", "无记录"),
                                    fontSize = 11.5.sp
                                )
                            }
                        )

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.primary,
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
                                Text(if (liveState.isPaused) strings.resume else strings.pause, fontSize = 12.sp)
                            }
                        }
                        Button(
                            onClick = onStartOrStopLive,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (liveState.isRunning) Color(0xFFDC2626) else MaterialTheme.colorScheme.primary,
                                contentColor = if (liveState.isRunning) Color.White else MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                if (liveState.isRunning) Icons.Rounded.Stop else Icons.Rounded.Subtitles,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (liveState.isRunning) strings.stopLiveOverlay else strings.startLiveOverlay, fontSize = 12.5.sp)
                        }
                    }

                    // Level & VAD status strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val dotColor = when {
                            !liveState.isRunning -> sem.vadIdleDot
                            liveState.isPaused -> Color(0xFFF59E0B)
                            liveState.isVadSpeaking -> Color(0xFF10B981)
                            else -> sem.vadIdleDot
                        }
                        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                        Text(
                            text = "${liveState.vadBackendName} • ${liveState.statusText}",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (liveState.isRunning) {
                            LiveAudioMeterBadge(audioMeterFlow = audioMeterFlow)
                        }
                        if (noHistoryMode) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = sem.warningBg,
                                contentColor = sem.warningFg
                            ) {
                                Text(
                                    pickText(lang, "無紀錄模式", "No-History ON", "履歴オフ", "기록 안 함", "无记录"),
                                    fontSize = 10.sp,
                                    color = sem.warningFg,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        LiveAudioMeterBar(audioMeterFlow = audioMeterFlow)
                    }

                    if (liveState.drmSilenceWarning) {
                        Surface(
                            color = sem.warningBg,
                            contentColor = sem.warningFg,
                            border = BorderStroke(1.dp, sem.warningBorder),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable { onSwitchToMic() }
                        ) {
                            Text(
                                text = DesktopPlatform.silenceWarningText(strings),
                                color = sem.warningFg,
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
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = { Text(pickText(lang, "無紀錄", "No-History", "履歴オフ", "기록안함", "无记录"), fontSize = 11.5.sp) }
                        )
                        OutlinedButton(onClick = {
                            pickFileDialog(strings.dialogPickMedia)?.let { f -> onMediaPathChanged(f.absolutePath) }
                        }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(strings.chooseFile, fontSize = 12.sp)
                        }
                        Button(
                            enabled = !isProcessingMedia && mediaPathInput.isNotBlank(),
                            onClick = { onPickAndTranscribeMedia(mediaPathInput) }
                        ) {
                            if (isProcessingMedia) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Text(strings.startMediaTranscribe, fontSize = 12.sp)
                            }
                        }
                    }
                    if (mediaStatus.isNotBlank()) {
                        Text(mediaStatus, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Main Feed / Timed Media Result Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (activeInputMode == InputMode.MEDIA_FILE) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header + Export Bar
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (mediaSegments.isNotEmpty()) {
                                "${pickText(lang, "時間軸字幕結果", "Timed Transcript", "タイムスタンプ字幕", "타임스탬프 자막", "时间轴字幕结果")} (${mediaSegments.size})"
                            } else {
                                strings.originalTranscript
                            },
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        Spacer(Modifier.weight(1f))
                        val hasExportable = mediaSegments.isNotEmpty() || mediaOrigText.isNotBlank() || mediaTransText.isNotBlank()
                        DropdownSelector(
                            label = mediaExportFormat.displayName(lang),
                            items = SubtitleExportFormat.entries.map { it.displayName(lang) to it },
                            onSelected = onMediaExportFormatChanged
                        )
                        DropdownSelector(
                            label = mediaExportTrack.displayName(lang),
                            items = SubtitleTrackMode.entries.map { it.displayName(lang) to it },
                            onSelected = onMediaExportTrackChanged
                        )
                        Button(
                            enabled = hasExportable && !isProcessingMedia,
                            onClick = { onExportMediaSubtitles(mediaExportFormat, mediaExportTrack) }
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(pickText(lang, "匯出檔案", "Export", "書き出し", "내보내기", "导出文件"), fontSize = 11.5.sp)
                        }
                        if (mediaExportFormat != SubtitleExportFormat.TXT) {
                            OutlinedButton(
                                enabled = hasExportable && !isProcessingMedia,
                                onClick = { onExportMediaSubtitles(SubtitleExportFormat.TXT, mediaExportTrack) }
                            ) {
                                Text(pickText(lang, "匯出 .TXT", "Export .TXT", ".TXT 出力", ".TXT 내보내기", "导出 .TXT"), fontSize = 11.5.sp)
                            }
                        }
                        if (hasExportable) {
                            IconButton(
                                modifier = Modifier.size(32.dp),
                                onClick = {
                                    val txt = if (mediaTransText.isNotBlank()) "$mediaOrigText\n\n$mediaTransText" else mediaOrigText
                                    copyToClipboard(txt)
                                    onCopyNotice(strings.copiedBilingual)
                                }
                            ) { Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(16.dp)) }
                            TextButton(onClick = onClearMediaDisplay) {
                                Text(pickText(lang, "清空", "Clear", "クリア", "비우기", "清空"), fontSize = 11.5.sp)
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (mediaSegments.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(mediaSegments, key = { "${it.index}_${it.startMs}" }) { seg ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "#${seg.index}  ${SubtitleExporter.formatCompactTime(seg.startMs)} → ${SubtitleExporter.formatCompactTime(seg.endMs)}",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (seg.originalText.isNotBlank()) {
                                            Text(seg.originalText, fontSize = 13.sp, color = sem.transcriptSecondary)
                                        }
                                        if (seg.translatedText.isNotBlank() && seg.translatedText != seg.originalText) {
                                            Text(seg.translatedText, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = sem.transcriptPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(mediaOrigText.ifBlank { strings.notTranscribedYet }, fontSize = 14.sp, color = sem.transcriptSecondary)
                            if (mediaTransText.isNotBlank()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(mediaTransText, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, color = sem.transcriptPrimary)
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            strings.liveSubtitlesLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.weight(1f))
                        if (liveState.recentLines.isNotEmpty() || liveState.latestOriginal.isNotBlank() || liveState.latestTranslated.isNotBlank()) {
                            OutlinedButton(onClick = onExportLiveTxt) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    pickText(lang, "匯出 .TXT", "Export .TXT", ".TXT 出力", ".TXT 내보내기", "导出 .TXT"),
                                    fontSize = 11.5.sp
                                )
                            }
                            TextButton(onClick = onClearFeed) {
                                Text(
                                    pickText(lang, "清空畫面", "Clear Screen", "画面クリア", "화면 비우기", "清空画面"),
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (liveState.interimOriginal.isNotBlank() || liveState.interimTranslated.isNotBlank()) {
                            item(key = "interim") {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = sem.infoBg,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, sem.infoBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(strings.livePreviewLabel, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = sem.infoFg)
                                        if (liveState.interimOriginal.isNotBlank()) {
                                            Text(
                                                liveState.interimOriginal,
                                                fontSize = 13.sp,
                                                fontStyle = FontStyle.Italic,
                                                color = sem.transcriptSecondary
                                            )
                                        }
                                        if (liveState.interimTranslated.isNotBlank()) {
                                            Text(
                                                liveState.interimTranslated,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = sem.transcriptPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        items(liveState.recentLines, key = { it.id }) { line ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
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
                                    Text(line.originalText, fontSize = 13.sp, color = sem.transcriptSecondary)
                                    if (line.translatedText.isNotBlank() && line.translatedText != line.originalText) {
                                        Text(line.translatedText, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = sem.transcriptPrimary)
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

        // Sleek 1-line collapsible latency bar
        val activeStats = when (activeInputMode) {
            InputMode.SYSTEM_AUDIO -> sysStats
            InputMode.MICROPHONE -> micStats
            InputMode.MEDIA_FILE -> mediaStats
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showLatencyDetails = !showLatencyDetails },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    val latest = activeStats.latest
                    Text(
                        text = if (latest != null) {
                            "${activeInputMode.shortLabel(lang)} (${activeStats.sampleCount}) • ${strings.metricTotalShort} ${LatencyFormatter.formatMs(latest.totalLatencyMs)} • ${strings.metricTranslateShort} ${LatencyFormatter.formatMs(latest.translateLatencyMs)} • RTF ${LatencyFormatter.formatRtf(latest.rtf)}"
                        } else {
                            "${activeInputMode.shortLabel(lang)} • ${strings.metricNoData}"
                        },
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onResetStats,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) { Text(strings.reset, fontSize = 11.sp) }
                    Icon(
                        if (showLatencyDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                AnimatedVisibility(visible = showLatencyDetails) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        LatencyBadge(strings.overlaySourceSystem, sysStats, modifier = Modifier.weight(1f))
                        LatencyBadge(strings.overlaySourceMic, micStats, modifier = Modifier.weight(1f))
                        LatencyBadge(strings.modeMediaShort, mediaStats, modifier = Modifier.weight(1f))
                    }
                }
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
            Text(strings.metricNoData, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelGuideInfoCard(spec: ModelGuideSpec) {
    val lang = LocalUiLanguage.current
    val sem = LocalDesktopSemanticColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = sem.infoBg,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, sem.infoBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = sem.infoFg, modifier = Modifier.size(15.dp))
                    Text(spec.title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text(spec.badge, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                }
                Text(
                    "${pickText(lang, "速度", "Speed", "速度", "속도", "速度")} ${spec.speedRating}  •  ${pickText(lang, "品質", "Quality", "品質", "품질", "质量")} ${spec.qualityRating}",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
            Text(
                "${pickText(lang, "主流支援語言", "Mainstream languages", "対応主要言語", "주요 지원 언어", "主流支持语言")}：${spec.supportedMainstreamLanguages}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 16.sp
            )
            Text(
                "${spec.hardwarePath}  •  ${spec.memoryFootprint}  •  ${pickText(lang, "適合", "Best for", "推奨", "추천", "适合")}：${spec.recommendedFor}",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 15.sp
            )
            Text(spec.expertNote, fontSize = 10.5.sp, color = sem.infoFg, lineHeight = 15.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AsrBenchmarkPanelCard(
    report: DesktopAsrBenchmarkReport?,
    isRunning: Boolean,
    audioPreset: String,
    customAudioFileName: String?,
    onAudioPresetChanged: (String) -> Unit,
    onPickCustomAudio: () -> Unit,
    onRunBenchmark: () -> Unit,
    onApplyRecommendation: (com.cohere.transcribe.core.AsrExecutionMode) -> Unit,
    embeddedInCard: Boolean = true
) {
    val lang = LocalUiLanguage.current
    val sem = LocalDesktopSemanticColors.current
    val content: @Composable () -> Unit = {
        Column(
            modifier = if (embeddedInCard) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!embeddedInCard) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(
                        pickText(lang, "語音辨識模型（ASR）效能實測", "Speech Model (ASR) Benchmark", "音声モデル (ASR) ベンチマーク", "음성 모델 (ASR) 벤치마크", "语音识别模型（ASR）效能实测"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Button(enabled = !isRunning, onClick = onRunBenchmark) {
                        if (isRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"), fontSize = 11.5.sp)
                        } else {
                            Text(pickText(lang, "執行語音實測", "Run ASR Test", "ASR 実測", "ASR 측정", "执行语音实测"), fontSize = 11.5.sp)
                        }
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    "auto" to pickText(lang, "自動音檔", "Auto", "自動", "자동", "自动音频"),
                    "en" to pickText(lang, "內建英文 (7.2s)", "EN (7.2s)", "英語 (7.2s)", "영어 (7.2s)", "内置英文 (7.2s)"),
                    "ja" to pickText(lang, "內建日文 (7.2s)", "JA (7.2s)", "日本語 (7.2s)", "일본어 (7.2s)", "内置日文 (7.2s)"),
                    "zh" to pickText(lang, "內建中文 (5.6s)", "ZH (5.6s)", "中国語 (5.6s)", "중국어 (5.6s)", "内置中文 (5.6s)")
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = audioPreset == key,
                        onClick = { onAudioPresetChanged(key) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
                FilterChip(
                    selected = audioPreset == "custom",
                    onClick = onPickCustomAudio,
                    label = {
                        Text(
                            customAudioFileName?.take(18) ?: pickText(lang, "選擇自訂音檔…", "Custom Audio…", "音声選択…", "파일 선택…", "选择自定义音频…"),
                            fontSize = 11.sp
                        )
                    }
                )
            }
            if (report != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = sem.successBg,
                    contentColor = sem.successFg,
                    border = BorderStroke(1.dp, sem.successBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${pickText(lang, "實測", "Run", "実測", "측정", "实测")} #${report.runNumber} • ${report.audioLabel} • VAD ${report.decodeAndVadMs} ms",
                                fontSize = 10.5.sp,
                                color = sem.successFg
                            )
                            Text(
                                report.recommendationReason,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = sem.successFg,
                                lineHeight = 16.sp
                            )
                        }
                        OutlinedButton(onClick = { onApplyRecommendation(report.recommendedMode) }) {
                            Text(pickText(lang, "套用推薦模式", "Apply Mode", "推奨を適用", "권장 적용", "应用推荐模式"), fontSize = 11.sp)
                        }
                    }
                }
                report.entries.forEach { entry ->
                    val (statusBg, statusFg, statusLabel) = when (entry.status) {
                        DesktopBenchmarkStatus.MEASURED -> when {
                            entry.rtf < 0.15 -> Triple(sem.successBg, sem.successFg, pickText(lang, "極速", "Ultra Fast", "超高速", "초고속", "极速"))
                            entry.rtf < 0.40 -> Triple(sem.infoBg, sem.infoFg, pickText(lang, "流暢", "Smooth", "快適", "쾌적", "流畅"))
                            entry.rtf < 0.80 -> Triple(sem.warningBg, sem.warningFg, pickText(lang, "中等", "Moderate", "普通", "보통", "中等"))
                            else -> Triple(sem.dangerBg, sem.dangerFg, pickText(lang, "偏慢", "Heavy", "やや遅い", "느림", "偏慢"))
                        }
                        DesktopBenchmarkStatus.NOT_INSTALLED -> Triple(sem.mutedBadgeBg, sem.mutedBadgeFg, pickText(lang, "未安裝", "Not Installed", "未導入", "미설치", "未安装"))
                        DesktopBenchmarkStatus.FAILED -> Triple(sem.dangerBg, sem.dangerFg, pickText(lang, "測試失敗", "Failed", "失敗", "실패", "测试失败"))
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = entry.engineName,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(shape = RoundedCornerShape(6.dp), color = statusBg, contentColor = statusFg) {
                                    Text(
                                        text = statusLabel,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = statusFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (entry.status == DesktopBenchmarkStatus.MEASURED) {
                                Text(
                                    text = "ASR ${entry.asrMs} ms  •  TTFT ${entry.ttftMs} ms  •  RTF ${"%.3f".format(entry.rtf)}  •  ${entry.note}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            } else if (entry.note.isNotBlank()) {
                                Text(text = entry.note, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (entry.transcript.isNotBlank()) {
                                Text(
                                    text = "↳ ${entry.transcript}",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (embeddedInCard) {
        content()
    } else {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BenchmarkPanelCard(
    report: DesktopBenchmarkReport?,
    isRunning: Boolean,
    audioPreset: String,
    customAudioFileName: String?,
    onAudioPresetChanged: (String) -> Unit,
    onPickCustomAudio: () -> Unit,
    onRunBenchmark: () -> Unit,
    onApplyRecommendation: (DesktopGuideEngineId) -> Unit,
    embeddedInCard: Boolean = false
) {
    val lang = LocalUiLanguage.current
    val sem = LocalDesktopSemanticColors.current
    val content: @Composable () -> Unit = {
        Column(
            modifier = if (embeddedInCard) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!embeddedInCard) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            pickText(lang, "端到端音檔＋語音辨識＋無快取翻譯實測", "End-to-End Audio + ASR + Uncached MT Benchmark", "音声＋ASR＋非キャッシュ翻訳 E2E 実測", "오디오+ASR+비캐시 번역 E2E 벤치마크", "端到端音频＋语音识别＋无缓存翻译实测"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            pickText(lang, "每次皆繞過 LRU 快取重跑完整音檔 → VAD → ASR → 翻譯，絕不出現假 1ms", "Always bypasses LRU cache and runs real Audio → VAD → ASR → MT", "毎回キャッシュを無効化し実音声から E2E 計測します", "매번 캐시를 우회해 실제 오디오 → VAD → ASR → 번역을 측정합니다", "每次均绕过 LRU 缓存重跑真实音频 → VAD → ASR → 翻译，绝不出现假 1ms"),
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 15.sp
                        )
                    }
                    Button(enabled = !isRunning, onClick = onRunBenchmark) {
                        if (isRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"), fontSize = 11.5.sp)
                        } else {
                            Text(pickText(lang, "執行 E2E 實測", "Run E2E Test", "E2E 実測", "E2E 측정", "执行 E2E 实测"), fontSize = 11.5.sp)
                        }
                    }
                }
            } else {
                Text(
                    pickText(lang, "繞過 LRU 快取重跑真實音檔 → VAD → ASR → 翻譯（杜絕假 1ms）", "Bypasses LRU cache on real Audio → VAD → ASR → MT", "キャッシュ無効化で実音声から E2E 計測", "캐시 우회 실제 오디오 E2E 측정", "绕过 LRU 缓存重跑真实音频 → VAD → ASR → 翻译"),
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    "auto" to pickText(lang, "自動音檔", "Auto", "自動", "자동", "自动音频"),
                    "en" to pickText(lang, "內建英文 (7.2s)", "EN (7.2s)", "英語 (7.2s)", "영어 (7.2s)", "内置英文 (7.2s)"),
                    "ja" to pickText(lang, "內建日文 (7.2s)", "JA (7.2s)", "日本語 (7.2s)", "일본어 (7.2s)", "内置日文 (7.2s)"),
                    "zh" to pickText(lang, "內建中文 (5.6s)", "ZH (5.6s)", "中国語 (5.6s)", "중국어 (5.6s)", "内置中文 (5.6s)")
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = audioPreset == key,
                        onClick = { onAudioPresetChanged(key) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
                FilterChip(
                    selected = audioPreset == "custom",
                    onClick = onPickCustomAudio,
                    label = {
                        Text(
                            customAudioFileName?.take(18) ?: pickText(lang, "選擇自訂音檔…", "Custom Audio…", "音声選択…", "파일 선택…", "选择自定义音频…"),
                            fontSize = 11.sp
                        )
                    }
                )
            }
            if (report != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = sem.successBg,
                    contentColor = sem.successFg,
                    border = BorderStroke(1.dp, sem.successBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${pickText(lang, "無快取實測", "Uncached", "非キャッシュ", "비캐시", "无缓存")} #${report.runNumber} • ${report.audioLabel} • VAD ${report.decodeAndVadMs} ms",
                                fontSize = 10.5.sp,
                                color = sem.successFg
                            )
                            Text(
                                report.recommendationReason,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = sem.successFg,
                                lineHeight = 16.sp
                            )
                        }
                        val recId = report.recommendedEngineId
                        if (recId != null) {
                            OutlinedButton(onClick = { onApplyRecommendation(recId) }) {
                                Text(pickText(lang, "套用推薦引擎", "Apply Recommended", "推奨を適用", "추천 적용", "应用推荐引擎"), fontSize = 11.sp)
                            }
                        }
                    }
                }
                if (report.asrResults.isNotEmpty()) {
                    val asrSummary = report.asrResults.filter { it.status == DesktopBenchmarkStatus.MEASURED }
                        .joinToString(" • ") { "${it.engineName.substringBefore(" ")} ${it.asrMs}ms" }
                    if (asrSummary.isNotBlank()) {
                        Text(
                            "${pickText(lang, "參考 ASR", "ASR ref", "ASR 参考", "ASR 참고", "参考 ASR")}：$asrSummary",
                            fontSize = 10.5.sp,
                            color = sem.infoFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                report.entries.forEach { entry ->
                    val (statusBg, statusFg, statusLabel) = when (entry.status) {
                        DesktopBenchmarkStatus.MEASURED -> when {
                            entry.avgLatencyMs < 150L -> Triple(sem.successBg, sem.successFg, pickText(lang, "極速", "Ultra Fast", "超高速", "초고속", "极速"))
                            entry.avgLatencyMs < 450L -> Triple(sem.infoBg, sem.infoFg, pickText(lang, "流暢", "Smooth", "快適", "쾌적", "流畅"))
                            entry.avgLatencyMs < 900L -> Triple(sem.warningBg, sem.warningFg, pickText(lang, "中等", "Moderate", "普通", "보통", "中等"))
                            else -> Triple(sem.dangerBg, sem.dangerFg, pickText(lang, "偏慢", "Heavy", "やや遅い", "느림", "偏慢"))
                        }
                        DesktopBenchmarkStatus.NOT_INSTALLED -> Triple(sem.mutedBadgeBg, sem.mutedBadgeFg, pickText(lang, "未安裝", "Not Installed", "未導入", "미설치", "未安装"))
                        DesktopBenchmarkStatus.FAILED -> Triple(sem.dangerBg, sem.dangerFg, pickText(lang, "測試失敗", "Failed", "失敗", "실패", "测试失败"))
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = entry.engineName,
                                    fontSize = 12.sp,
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
                                        text = statusLabel,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = statusFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (entry.status == DesktopBenchmarkStatus.MEASURED) {
                                Text(
                                    text = "MT ${entry.avgLatencyMs} ms  •  E2E ${entry.e2eLatencyMs} ms  •  ${"%.1f".format(entry.charsPerSec)} chars/s  •  ${entry.note}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    lineHeight = 15.sp
                                )
                            } else if (entry.note.isNotBlank()) {
                                Text(
                                    text = entry.note,
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 15.sp
                                )
                            }
                            if (entry.sampleTranslation.isNotBlank()) {
                                Text(
                                    text = "↳ ${entry.sampleTranslation}",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (embeddedInCard) {
        content()
    } else {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

@Composable
private fun HistoryAndExportPane(
    history: List<DesktopHistoryItem>,
    exportFormat: SubtitleExportFormat,
    exportTrack: SubtitleTrackMode,
    onExportFormatChanged: (SubtitleExportFormat) -> Unit,
    onExportTrackChanged: (SubtitleTrackMode) -> Unit,
    onCopy: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearCategory: (InputMode) -> Unit,
    onClearAll: () -> Unit,
    onExport: (List<DesktopHistoryItem>, SubtitleExportFormat, SubtitleTrackMode) -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val sem = LocalDesktopSemanticColors.current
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
            DropdownSelector(
                label = exportFormat.displayName(lang),
                items = SubtitleExportFormat.entries.map { it.displayName(lang) to it },
                onSelected = onExportFormatChanged
            )
            DropdownSelector(
                label = exportTrack.displayName(lang),
                items = SubtitleTrackMode.entries.map { it.displayName(lang) to it },
                onSelected = onExportTrackChanged
            )
            Button(
                onClick = { onExport(filtered, exportFormat, exportTrack) },
                enabled = filtered.isNotEmpty()
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(pickText(lang, "匯出", "Export", "書き出し", "내보내기", "导出"), fontSize = 12.sp)
            }
            if (exportFormat != SubtitleExportFormat.TXT) {
                OutlinedButton(
                    onClick = { onExport(filtered, SubtitleExportFormat.TXT, exportTrack) },
                    enabled = filtered.isNotEmpty()
                ) {
                    Text(pickText(lang, "匯出 .TXT", "Export .TXT", ".TXT 出力", ".TXT 내보내기", "导出 .TXT"), fontSize = 12.sp)
                }
            }
            Box {
                OutlinedButton(onClick = { categoryMenuExpanded = true }, enabled = history.isNotEmpty()) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(pickText(lang, "分類清除", "Category", "カテゴリ", "카테고리", "分类清除"), fontSize = 12.sp)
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
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                            Text(item.transcriptText, fontSize = 13.sp, color = sem.transcriptSecondary)
                            if (item.translatedText.isNotBlank()) {
                                Text(item.translatedText, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = sem.transcriptPrimary)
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
    themeMode: AppThemeMode,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    asrBenchmarkReport: DesktopAsrBenchmarkReport?,
    isAsrBenchmarkRunning: Boolean,
    asrBenchAudioPreset: String,
    asrBenchCustomAudioFileName: String?,
    onAsrBenchAudioPresetChanged: (String) -> Unit,
    onPickAsrBenchCustomAudio: () -> Unit,
    onRunAsrBenchmark: () -> Unit,
    onApplyAsrRecommendation: (com.cohere.transcribe.core.AsrExecutionMode) -> Unit,
    memorySnap: DesktopMemorySnapshot,
    autoUnloadIdleMinutes: Int,
    onAutoUnloadIdleMinutesChanged: (Int) -> Unit,
    onReleaseAllMemory: () -> Unit,
    onApplySmartAutoConfig: () -> Unit,
    onStartLiveNow: () -> Unit,
    liveAutoVadStatus: String,
    audioMeterFlow: kotlinx.coroutines.flow.StateFlow<com.cohere.transcribe.desktop.service.AudioMeterState>,
    isLiveRunning: Boolean,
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
    benchAudioPreset: String,
    benchCustomAudioFileName: String?,
    onBenchAudioPresetChanged: (String) -> Unit,
    onPickBenchCustomAudio: () -> Unit,
    onRunBenchmark: () -> Unit,
    asrExecutionMode: com.cohere.transcribe.core.AsrExecutionMode,
    onAsrExecutionModeChanged: (com.cohere.transcribe.core.AsrExecutionMode) -> Unit,
    userGlossaryText: String,
    onUserGlossaryTextChanged: (String) -> Unit,
    senseVoiceState: DesktopEngineHub.DesktopSenseVoiceState,
    onDownloadSenseVoice: () -> Unit,
    onCancelSenseVoiceDownload: () -> Unit,
    onLoadSenseVoice: () -> Unit,
    onUnloadSenseVoice: () -> Unit,
    onDeleteSenseVoice: () -> Unit,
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
    autoVadEnabled: Boolean,
    onAutoVadEnabledChanged: (Boolean) -> Unit,
    autoVadProfile: com.cohere.transcribe.core.AutoVadProfile,
    onAutoVadProfileChanged: (com.cohere.transcribe.core.AutoVadProfile) -> Unit,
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
    overlayHistoryLines: Int,
    onOverlayHistoryLinesChanged: (Int) -> Unit,
    onResetOverlayPosition: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    val sem = LocalDesktopSemanticColors.current
    val isWindows = DesktopPlatform.currentOs == DesktopOs.WINDOWS
    val isMac = DesktopPlatform.currentOs == DesktopOs.MACOS
    val physicalGpus = remember(detectedGpus) { detectedGpus.filter { !it.isSoftware } }

    var selectedSubTab by remember { mutableStateOf(SettingsSubTab.STEP1_COHERE_ASR) }
    var inspectedAsrVariant by remember(engineActive) {
        mutableStateOf(engineActive ?: DesktopModelVariant.COHERE_2_NANO_INT8)
    }
    var showAsrGuide by remember { mutableStateOf(false) }
    var showTxGuide by remember { mutableStateOf(false) }
    var showOpusPacks by remember { mutableStateOf(false) }
    var showMarianPacks by remember { mutableStateOf(false) }
    var showAsrBenchmark by remember(asrBenchmarkReport) { mutableStateOf(asrBenchmarkReport != null) }
    var showBenchmark by remember(benchmarkReport) { mutableStateOf(benchmarkReport != null) }
    var showManualVad by remember { mutableStateOf(false) }

    val step1Done = engineActive != null || senseVoiceState.isLoaded ||
        DesktopModelVariant.entries.any { it.isDownloaded(customDirOverride = customModelDir) }
    val step2Done = !autoTranslate || when (translatorBackend) {
        DesktopTranslatorBackend.CTRANSLATE2 -> installedCt2Packs.isNotEmpty()
        DesktopTranslatorBackend.MARIAN_MT -> installedMarianPacks.isNotEmpty()
        DesktopTranslatorBackend.LOCAL_ONNX -> LocalTranslationModelVariant.entries.any { it.isDownloaded(customDirOverride = customMtModelDir) }
        DesktopTranslatorBackend.EMBEDDED_GGUF -> ggufVariant.isDownloaded(customPath = customGgufPath)
        else -> true
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Guided 1 → 2 → 3 → 4 Stepper Bar + Compact Smart Auto-Configure button
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GuidedStepTabPill(
                label = pickText(lang, "1 語音 (Cohere)", "1 Speech (Cohere)", "1 音声 (Cohere)", "1 음성 (Cohere)", "1 语音 (Cohere)"),
                selected = selectedSubTab == SettingsSubTab.STEP1_COHERE_ASR,
                completed = step1Done,
                onClick = { selectedSubTab = SettingsSubTab.STEP1_COHERE_ASR }
            )
            GuidedStepTabPill(
                label = pickText(lang, "2 翻譯引擎", "2 Translation", "2 翻訳エンジン", "2 번역 엔진", "2 翻译引擎"),
                selected = selectedSubTab == SettingsSubTab.STEP2_TRANSLATION,
                completed = step2Done,
                onClick = { selectedSubTab = SettingsSubTab.STEP2_TRANSLATION }
            )
            GuidedStepTabPill(
                label = pickText(lang, "3 字幕與自動 VAD", "3 Subtitles & Auto-VAD", "3 字幕と自動 VAD", "3 자막 및 자동 VAD", "3 字幕与自动 VAD"),
                selected = selectedSubTab == SettingsSubTab.STEP3_SUBTITLE_VAD,
                completed = autoVadEnabled,
                onClick = { selectedSubTab = SettingsSubTab.STEP3_SUBTITLE_VAD }
            )
            GuidedStepTabPill(
                label = pickText(lang, "4 進階與外接", "4 Advanced", "4 詳細・外部", "4 고급 및 외부", "4 进阶与外接"),
                selected = selectedSubTab == SettingsSubTab.STEP4_ADVANCED,
                completed = false,
                onClick = { selectedSubTab = SettingsSubTab.STEP4_ADVANCED }
            )
            OutlinedButton(
                onClick = onApplySmartAutoConfig,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(pickText(lang, "✨ 一鍵自動配置", "Auto-Configure", "自動設定", "자동 설정", "一键自动配置"), fontSize = 11.5.sp)
            }
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedSubTab) {
                // ─────────────────────────────────────────────────────────────
                // STEP 1: COHERE TRANSCRIBE 2.0 (FIRST!)
                // ─────────────────────────────────────────────────────────────
                SettingsSubTab.STEP1_COHERE_ASR -> {
                    SectionCard(
                        pickText(
                            lang,
                            "步驟 1A：辨識模式與 SenseVoice-Small 極速串流引擎（228 MB）",
                            "Step 1A: ASR Mode & SenseVoice-Small Fast Engine (228 MB)",
                            "ステップ 1A：認識モード・SenseVoice-Small 高速エンジン (228 MB)",
                            "단계 1A: 인식 모드 및 SenseVoice-Small 고속 엔진 (228 MB)",
                            "步骤 1A：识别模式与 SenseVoice-Small 极速流式引擎（228 MB）"
                        )
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            com.cohere.transcribe.core.AsrExecutionMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = asrExecutionMode == mode,
                                    onClick = { onAsrExecutionModeChanged(mode) },
                                    label = {
                                        Text(
                                            when (mode) {
                                                com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL -> pickText(lang, "極速雙模型 (推薦預設)", "Turbo Dual (Recommended)", "高速デュアル (推奨既定)", "고속 듀얼 (권장 기본)", "极速双模型 (推荐默认)")
                                                com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL -> pickText(lang, "穩準雙模型 (零改字)", "Stable Dual (Zero-Rewrite)", "安定デュアル (書換なし)", "안정 듀얼 (재작성 없음)", "稳准双模型 (零改字)")
                                                com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING -> pickText(lang, "極速 SenseVoice", "Fast SenseVoice", "高速 SenseVoice", "초고속 SenseVoice", "极速 SenseVoice")
                                                com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY -> pickText(lang, "高精度 Cohere", "Cohere Only", "高精度 Cohere", "고정밀 Cohere", "高精度 Cohere")
                                            },
                                            fontSize = 12.sp
                                        )
                                    }
                                )
                            }
                        }
                        Text(
                            when (asrExecutionMode) {
                                com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL -> pickText(lang, "推薦預設：SenseVoice 秒出穩定草稿與首句，Cohere 背景非阻塞精修同格取代（內建低干擾閘門與中文抗 BGM 保護；日／英自動走 Cohere 精修）。", "Recommended: SenseVoice delivers instant stable drafts & commits; Cohere refines asynchronously with low-churn gating & ZH BGM protection.", "推奨既定：SenseVoice が先行表示し、Cohere が背景で低干渉精修（中国語 BGM 保護付き）。", "권장 기본: SenseVoice가 즉시 초안을 표시하고 Cohere가 백그라운드에서 저간섭 보정합니다 (중국어 BGM 보호).", "推荐默认：SenseVoice 秒出稳定草稿与首句，Cohere 后台非阻塞精修（低干扰闸门与中文抗 BGM 保护）。")
                                com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL -> pickText(lang, "SenseVoice 負責即時預覽；終稿依語言自動路由一次出句（中/粵用 SenseVoice、日/英用 Cohere），零改字閃爍。", "SenseVoice drives live previews; each final line commits once via the best engine per language (zero rewrite flash).", "SenseVoice がリアルタイム下書きを担当し、確定文は言語別最適エンジンで1回のみ出力（書換なし）。", "SenseVoice가 실시간 초안을 담당하고 확정 문장은 언어별 최적 엔진으로 한 번만 출력.", "SenseVoice 负责实时预览；终稿按语言自动路由一次出句（中/粤用 SenseVoice、日/英用 Cohere），零改字闪烁。")
                                com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING -> pickText(lang, "僅用 SenseVoice-Small INT8（RTF ~0.06，耗電最低），適合中／英／日／韓／粵即時串流。", "Standalone SenseVoice-Small INT8 (RTF ~0.06, lowest load) for ZH/EN/JA/KO/YUE.", "SenseVoice-Small 単体（RTF 約 0.06・最軽量）日中英韓広東語向け。", "SenseVoice-Small 단독 (RTF 약 0.06, 최저 부하) 중/영/일/한/광둥어.", "仅用 SenseVoice-Small INT8（RTF ~0.06，最低负载），支持中/英/日/韩/粤。")
                                com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY -> pickText(lang, "單模 Cohere Transcribe 2.0：完整 14 語自動偵測與最高日／歐語標點精準度。", "Single-model Cohere 2.0: full 14-language support with best JA/EN/EU punctuation accuracy.", "Cohere 2.0 単体：14 言語完全対応・日英欧最高精度。", "Cohere 2.0 단독: 14개 언어 전체 지원 · 일/영/유럽어 최고 정확도.", "单模 Cohere Transcribe 2.0：完整 14 语自动检测与最高日/欧语标点精度。")
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val svStatus = when {
                                senseVoiceState.isLoaded -> pickText(lang, "● 已載入 SenseVoice", "● SenseVoice Loaded", "● 読込済", "● 로드됨", "● 已加载 SenseVoice")
                                senseVoiceState.isLoading -> pickText(lang, "載入中…", "Loading…", "読込中…", "로드 중…", "加载中…")
                                senseVoiceState.isDownloading -> "${(senseVoiceState.downloadProgress * 100).toInt()}%"
                                senseVoiceState.isDownloaded -> pickText(lang, "✓ 已下載 (228 MB)", "✓ Downloaded (228 MB)", "✓ 導入済 (228 MB)", "✓ 다운로드됨 (228 MB)", "✓ 已下载 (228 MB)")
                                else -> pickText(lang, "未下載 (228 MB)", "Not installed (228 MB)", "未導入 (228 MB)", "미설치 (228 MB)", "未下载 (228 MB)")
                            }
                            Text(
                                "SenseVoice-Small INT8 • $svStatus",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (senseVoiceState.isLoaded) sem.successFg else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            when {
                                senseVoiceState.isDownloading -> {
                                    OutlinedButton(onClick = onCancelSenseVoiceDownload) { Text(strings.cancel, fontSize = 11.sp) }
                                }
                                !senseVoiceState.isDownloaded -> {
                                    Button(onClick = onDownloadSenseVoice) {
                                        Text(pickText(lang, "一鍵下載", "Download", "ダウンロード", "다운로드", "一键下载"), fontSize = 11.5.sp)
                                    }
                                }
                                senseVoiceState.isLoaded -> {
                                    OutlinedButton(onClick = onUnloadSenseVoice) { Text(pickText(lang, "卸載", "Unload", "解放", "언로드", "卸载"), fontSize = 11.sp) }
                                    TextButton(onClick = onDeleteSenseVoice) { Text(strings.remove, fontSize = 11.sp) }
                                }
                                else -> {
                                    Button(onClick = onLoadSenseVoice, enabled = !senseVoiceState.isLoading) {
                                        Text(pickText(lang, "載入", "Load", "読込", "로드", "加载"), fontSize = 11.5.sp)
                                    }
                                    TextButton(onClick = onDeleteSenseVoice) { Text(strings.remove, fontSize = 11.sp) }
                                }
                            }
                        }
                        if (senseVoiceState.isDownloading) {
                            LinearProgressIndicator(
                                progress = { senseVoiceState.downloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                            )
                        }
                        senseVoiceState.error?.let { err ->
                            Text("⚠ $err", fontSize = 11.sp, color = sem.dangerFg)
                        }
                    }

                    SectionCard(
                        pickText(
                            lang,
                            "步驟 1B：選擇並下載 Cohere Transcribe 2.0 語音辨識模型",
                            "Step 1B: Choose & Download Cohere Transcribe 2.0 Speech Model",
                            "ステップ 1B：Cohere Transcribe 2.0 音声認識モデル",
                            "단계 1B: Cohere Transcribe 2.0 음성 인식 모델 선택",
                            "步骤 1B：选择并下载 Cohere Transcribe 2.0 语音识别模型"
                        )
                    ) {
                        if (engineLoadError != null) {
                            Text("⚠ $engineLoadError", fontSize = 12.sp, color = sem.warningFg)
                        }

                        val variant = inspectedAsrVariant
                        val downloaded = remember(modelRevision, customModelDir, variant) {
                            variant.isDownloaded(customDirOverride = customModelDir)
                        }
                        val dp = downloads[variant]
                        val isLoaded = engineActive == variant

                        val asrPickerItems = DesktopModelVariant.entries.map { v ->
                            val vDl = remember(modelRevision, customModelDir, v) { v.isDownloaded(customDirOverride = customModelDir) }
                            val vLoaded = engineActive == v
                            val badge = when {
                                vLoaded -> pickText(lang, "● 使用中", "● Loaded", "● 使用中", "● 사용 중", "● 使用中")
                                vDl -> pickText(lang, "✓ 已下載", "✓ Ready", "✓ 導入済", "✓ 준비됨", "✓ 已下载")
                                else -> if (v.totalApproxBytes > 0L) LatencyFormatter.formatBytes(v.totalApproxBytes) else pickText(lang, "本機", "Local", "ローカル", "로컬", "本地")
                            }
                            PickerOption(
                                value = v,
                                title = v.displayName(lang),
                                subtitle = v.subtitle(lang),
                                badge = badge,
                                badgeHighlight = vLoaded || vDl
                            )
                        }

                        val selectedAsrOption = asrPickerItems.firstOrNull { it.value == variant } ?: asrPickerItems.first()
                        ModelDropdownPicker(
                            headerLabel = pickText(lang, "目前選擇模型", "Selected Model", "選択中のモデル", "선택된 모델", "当前选择模型"),
                            selected = selectedAsrOption,
                            options = asrPickerItems,
                            onSelected = { inspectedAsrVariant = it }
                        )

                        // Clean action surface for selected ASR model
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (isLoaded) {
                                        "${variant.subtitle(lang)} • ${strings.inUse}: $engineProviderLabel"
                                    } else {
                                        variant.subtitle(lang)
                                    },
                                    fontSize = 12.sp,
                                    color = if (isLoaded) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!variant.isBuiltInDownload && customModelDir.isNotBlank()) {
                                    Text(customModelDir, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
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

                        // Collapsible guide card (主流支援語言)
                        val asrGuideSpec = DesktopModelGuideCatalog.asrGuide(variant, lang)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showAsrGuide = !showAsrGuide }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                pickText(
                                    lang,
                                    "說明與主流支援語言（${asrGuideSpec.supportedMainstreamLanguages.take(28)}…）",
                                    "Guide & Mainstream Languages",
                                    "説明と主要対応言語",
                                    "설명 및 주요 지원 언어",
                                    "说明与主流支持语言"
                                ),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                if (showAsrGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        AnimatedVisibility(visible = showAsrGuide) {
                            ModelGuideInfoCard(spec = asrGuideSpec)
                        }
                    }

                    // Compact Hardware & Memory Card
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
                                selected = ggufUseGpu,
                                onClick = { onToggleAutoGpu(true) },
                                label = { Text(pickText(lang, "自動 GPU 加速", "Auto GPU", "自動 GPU", "자동 GPU", "自动 GPU 加速"), fontSize = 12.sp) }
                            )
                            FilterChip(
                                selected = !ggufUseGpu,
                                onClick = { onToggleAutoGpu(false) },
                                label = { Text(pickText(lang, "僅 CPU", "CPU Only", "CPU のみ", "CPU 전용", "仅 CPU"), fontSize = 12.sp) }
                            )
                            OutlinedButton(onClick = onReleaseAllMemory) {
                                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(pickText(lang, "立即釋放記憶體", "Release Memory", "メモリ即時解放", "메모리 즉시 해제", "立即释放内存"), fontSize = 12.sp)
                            }
                        }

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
                            Text("● ${memorySnap.lastAutoUnloadNotice}", fontSize = 11.5.sp, color = sem.successFg)
                        }
                    }

                    // Collapsible Step 1 Dedicated ASR Benchmark Card (single header + single Run button)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { showAsrBenchmark = !showAsrBenchmark },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Text(
                                    pickText(lang, "語音辨識模型（ASR）效能實測", "Speech Model (ASR) Benchmark", "音声モデル (ASR) ベンチマーク", "음성 모델 (ASR) 벤치마크", "语音识别模型（ASR）效能实测"),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(enabled = !isAsrBenchmarkRunning, onClick = {
                                    showAsrBenchmark = true
                                    onRunAsrBenchmark()
                                }) {
                                    if (isAsrBenchmarkRunning) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                        Spacer(Modifier.width(6.dp))
                                        Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"), fontSize = 11.5.sp)
                                    } else {
                                        Text(pickText(lang, "執行語音實測", "Run ASR Test", "ASR 実測", "ASR 측정", "执行语音实测"), fontSize = 11.5.sp)
                                    }
                                }
                                Icon(if (showAsrBenchmark) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            AnimatedVisibility(visible = showAsrBenchmark) {
                                AsrBenchmarkPanelCard(
                                    report = asrBenchmarkReport,
                                    isRunning = isAsrBenchmarkRunning,
                                    audioPreset = asrBenchAudioPreset,
                                    customAudioFileName = asrBenchCustomAudioFileName,
                                    onAudioPresetChanged = onAsrBenchAudioPresetChanged,
                                    onPickCustomAudio = onPickAsrBenchCustomAudio,
                                    onRunBenchmark = onRunAsrBenchmark,
                                    onApplyRecommendation = onApplyAsrRecommendation,
                                    embeddedInCard = true
                                )
                            }
                        }
                    }
                }

                // ─────────────────────────────────────────────────────────────
                // STEP 2: TRANSLATION ENGINE (SECOND!)
                // ─────────────────────────────────────────────────────────────
                SettingsSubTab.STEP2_TRANSLATION -> {
                    var glossaryExpanded by remember { mutableStateOf(userGlossaryText.isNotBlank()) }
                    val parsedGlossaryCount = remember(userGlossaryText) {
                        com.cohere.transcribe.core.GlossaryBiasing.parse(userGlossaryText).size
                    }
                    SectionCard(
                        pickText(
                            lang,
                            "熱詞／專名詞表（Glossary • 已設定 $parsedGlossaryCount 條）",
                            "Glossary / Hotwords ($parsedGlossaryCount entries)",
                            "用語集・ホットワード（$parsedGlossaryCount 件）",
                            "용어집 / 핫워드 (${parsedGlossaryCount}개)",
                            "热词/专名词表（Glossary • 已设置 $parsedGlossaryCount 条）"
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
                                    "ASR 詞彙對齊 + Hy-MT3 官方術語干預模板（也支援 TranslateGemma／LLM／NMT）",
                                    "ASR alignment + official Hy-MT3 Terminology Intervention (also TranslateGemma/LLM/NMT)",
                                    "ASR 補正＋Hy-MT3 公式用語介入テンプレート",
                                    "ASR 정렬 + Hy-MT3 공식 용어 개입 템플릿",
                                    "ASR 词汇对齐 + Hy-MT3 官方术语干预模板（也支持 TranslateGemma/LLM/NMT）"
                                ),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { glossaryExpanded = !glossaryExpanded }) {
                                Text(
                                    if (glossaryExpanded) {
                                        pickText(lang, "收合 ▲", "Collapse ▲", "閉じる ▲", "접기 ▲", "收起 ▲")
                                    } else {
                                        pickText(lang, "展開編輯 ▼", "Edit ▼", "編集 ▼", "편집 ▼", "展开编辑 ▼")
                                    },
                                    fontSize = 11.sp
                                )
                            }
                        }
                        if (glossaryExpanded) {
                            Text(
                                pickText(
                                    lang,
                                    "每行一條：誤聽1|誤聽2 => 正確詞、原文 -> 譯文、誤聽 => 原文 -> 譯文，或直接填專有名詞。",
                                    "One per line: alias1|alias2 => canonical, src -> tgt, alias => src -> tgt, or plain hotword.",
                                    "1行1件：誤認識 => 正解、原文 -> 訳語、または固有名詞。",
                                    "줄당 1개: 오인식 => 정답, 원문 -> 번역, 또는 고유명사.",
                                    "每行一条：误听1|误听2 => 正确词、原文 -> 译文、误听 => 原文 -> 译文，或直接填专有名词。"
                                ),
                                fontSize = 10.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = userGlossaryText,
                                onValueChange = onUserGlossaryTextChanged,
                                modifier = Modifier.fillMaxWidth().height(118.dp),
                                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                                placeholder = {
                                    Text(
                                        "クライエント => クライアント -> 客戶端\n三菱酸线肝 => 三磷酸腺苷 -> ATP\nWi-Fi",
                                        fontSize = 11.sp
                                    )
                                }
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(onClick = {
                                    val next = listOf(userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_VTUBER_ANIME)
                                        .filter { it.isNotEmpty() }.joinToString("\n\n")
                                    onUserGlossaryTextChanged(next)
                                }) {
                                    Text(pickText(lang, "+ VTuber / 動畫", "+ VTuber/Anime", "+ VTuber/アニメ", "+ 버튜버/애니", "+ VTuber/动画"), fontSize = 11.sp)
                                }
                                OutlinedButton(onClick = {
                                    val next = listOf(userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_GAMING)
                                        .filter { it.isNotEmpty() }.joinToString("\n\n")
                                    onUserGlossaryTextChanged(next)
                                }) {
                                    Text(pickText(lang, "+ 遊戲術語", "+ Gaming", "+ ゲーム", "+ 게임", "+ 游戏术语"), fontSize = 11.sp)
                                }
                                OutlinedButton(onClick = {
                                    val next = listOf(userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_TECH_TERMS)
                                        .filter { it.isNotEmpty() }.joinToString("\n\n")
                                    onUserGlossaryTextChanged(next)
                                }) {
                                    Text(pickText(lang, "+ 技術 / 專有名詞", "+ Tech/Terms", "+ 技術用語", "+ 기술/전문어", "+ 技术/专有名词"), fontSize = 11.sp)
                                }
                                OutlinedButton(onClick = {
                                    val next = listOf(userGlossaryText.trim(), com.cohere.transcribe.core.GlossaryBiasing.PRESET_LITURGICAL_CHANT)
                                        .filter { it.isNotEmpty() }.joinToString("\n\n")
                                    onUserGlossaryTextChanged(next)
                                }) {
                                    Text(pickText(lang, "+ 天主教聖歌禮儀詞表", "+ Sacred Chant", "+ 聖歌・典礼用語", "+ 성가/전례 용어", "+ 天主教圣歌礼仪词表"), fontSize = 11.sp)
                                }
                                if (userGlossaryText.isNotBlank()) {
                                    TextButton(onClick = { onUserGlossaryTextChanged("") }) {
                                        Text(pickText(lang, "清空詞表", "Clear", "消去", "비우기", "清空词表"), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }

                    SectionCard(strings.sectionTranslationEngine) {
                        SettingSwitch(strings.autoTranslateLabel, autoTranslate, onAutoTranslateChanged)
                        SettingSwitch(strings.convertTraditionalDesktop, convertTw, onConvertTwChanged)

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

                        val opusInstalled = Ct2ModelPack.opusQuickPacks.count { it in installedCt2Packs }
                        val marianInstalled = MarianModelPack.entries.count { it in installedMarianPacks }
                        val onnxReady = LocalTranslationModelVariant.entries.any { it.isDownloaded(customDirOverride = customMtModelDir) }
                        val hyReady = EmbeddedGgufModelVariant.hyMt3BuiltIn.any { it.isDownloaded() }
                        val gemmaReady = EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M.isDownloaded()

                        val engineOptions = buildList {
                            add(PickerOption(DesktopGuideEngineId.OPUS_MT_CT2, "OPUS-MT / tc-big (CTranslate2)", pickText(lang, "預設極速 • 0 MB 顯存 • 16 組雙語包", "Default Fast • 0 MB VRAM • 16 pairs", "標準高速・VRAM 0 MB・16パック", "기본 고속 • 0 MB VRAM • 16팩", "默认极速 • 0 MB 显存 • 16 组双语包"), "$opusInstalled/16", opusInstalled > 0))
                            add(PickerOption(DesktopGuideEngineId.M2M100_CT2, "M2M100-418M (CTranslate2 INT8)", pickText(lang, "單包 15 語直譯 • 0 MB 顯存", "15-lang single pack • 0 MB VRAM", "15言語単一パック・VRAM 0 MB", "15개 언어 단일 팩 • 0 MB VRAM", "单包 15 语直译 • 0 MB 显存"), if (Ct2ModelPack.M2M100_418M in installedCt2Packs) "✓" else "CT2", Ct2ModelPack.M2M100_418M in installedCt2Packs))
                            add(PickerOption(DesktopGuideEngineId.MARIAN_ONNX, "MarianMT (INT8 ONNX)", pickText(lang, "輕量 6 層神經翻譯 • 6 組語言包", "Lightweight 6-layer ONNX • 6 packs", "軽量 6層 ONNX・6パック", "경량 6계층 ONNX • 6팩", "轻量 6 层神经翻译 • 6 组语言包"), "$marianInstalled/6", marianInstalled > 0))
                            add(PickerOption(DesktopGuideEngineId.NLLB_M2M_ONNX, "NLLB-200 / M2M100 (ONNX)", pickText(lang, "200 語廣覆蓋（適合冷門語對）", "200-language coverage", "200言語対応", "200개 언어 지원", "200 语广覆盖"), if (onnxReady) "✓" else "ONNX", onnxReady))
                            add(PickerOption(DesktopGuideEngineId.HY_MT3_GGUF, "Hy-MT3 1.8B (GPU GGUF)", pickText(lang, "內建 Vulkan/Metal • 102 語高語意品質", "Built-in Vulkan/Metal • 102 langs", "内蔵 Vulkan/Metal・102言語", "내장 Vulkan/Metal • 102개 언어", "内置 Vulkan/Metal • 102 语高语义质量"), if (hyReady) "✓" else "GGUF", hyReady))
                            add(PickerOption(DesktopGuideEngineId.TRANSLATEGEMMA_GGUF, "TranslateGemma 4B (GPU GGUF)", pickText(lang, "Google 55 語專精（建議 6–10GB+ VRAM）", "Google 55-lang specialist (6–10GB+ VRAM)", "Google 55言語特化", "Google 55개 언어 특화", "Google 55 语专精"), if (gemmaReady) "✓" else "4B", gemmaReady))
                            add(PickerOption(DesktopGuideEngineId.GOOGLE_DIRECT, pickText(lang, "Google 線上直譯", "Google Direct", "Google 直訳", "Google 직역", "Google 在线直译"), pickText(lang, "0 MB • 需網路，斷線自動回退", "0 MB • Online with offline fallback", "0 MB・オンライン", "0 MB • 온라인", "0 MB • 需网络"), pickText(lang, "線上", "Online", "Web", "온라인", "在线"), true))
                            if (isMac) {
                                add(PickerOption(DesktopGuideEngineId.APPLE_OFFLINE, pickText(lang, "Apple 離線翻譯", "Apple Offline", "Apple オフライン", "Apple 오프라인", "Apple 离线翻译"), pickText(lang, "macOS 內建系統翻譯", "Built-in macOS Translation", "macOS 内蔵翻訳", "macOS 내장 번역", "macOS 内置系统翻译"), "macOS", true))
                            }
                        }

                        val selectedEngineOption = engineOptions.firstOrNull { it.value == activeGuideId } ?: engineOptions.first()
                        ModelDropdownPicker(
                            headerLabel = pickText(lang, "翻譯引擎（下拉切換）", "Translation Engine", "翻訳エンジン", "번역 엔진", "翻译引擎（下拉切换）"),
                            selected = selectedEngineOption,
                            options = engineOptions,
                            onSelected = { engineId ->
                                when (engineId) {
                                    DesktopGuideEngineId.OPUS_MT_CT2 -> {
                                        onCt2PreferredModeChanged("opus_mt")
                                        onTranslatorBackendChanged(DesktopTranslatorBackend.CTRANSLATE2)
                                    }
                                    DesktopGuideEngineId.M2M100_CT2 -> {
                                        onCt2PreferredModeChanged("m2m100")
                                        onTranslatorBackendChanged(DesktopTranslatorBackend.CTRANSLATE2)
                                    }
                                    DesktopGuideEngineId.MARIAN_ONNX -> onTranslatorBackendChanged(DesktopTranslatorBackend.MARIAN_MT)
                                    DesktopGuideEngineId.NLLB_M2M_ONNX -> onTranslatorBackendChanged(DesktopTranslatorBackend.LOCAL_ONNX)
                                    DesktopGuideEngineId.HY_MT3_GGUF -> {
                                        val next = if (ggufVariant == EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0) {
                                            EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0
                                        } else {
                                            EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M
                                        }
                                        onSelectGgufVariant(next)
                                    }
                                    DesktopGuideEngineId.TRANSLATEGEMMA_GGUF -> onSelectGgufVariant(EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M)
                                    DesktopGuideEngineId.GOOGLE_DIRECT -> onTranslatorBackendChanged(DesktopTranslatorBackend.GOOGLE_DIRECT)
                                    DesktopGuideEngineId.APPLE_OFFLINE -> onTranslatorBackendChanged(DesktopTranslatorBackend.APPLE_OFFLINE)
                                    DesktopGuideEngineId.EXTERNAL_QWEN_LLM -> onTranslatorBackendChanged(DesktopTranslatorBackend.LOCAL_LLM)
                                }
                            }
                        )

                        // Non-overlapping action row for Test Translation + Guide toggle
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(enabled = !isTestingTranslation, onClick = onTestTranslation) {
                                Text(if (isTestingTranslation) strings.testingTranslation else strings.testTranslation, fontSize = 12.sp)
                            }
                            TextButton(onClick = { showTxGuide = !showTxGuide }) {
                                Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (showTxGuide) pickText(lang, "隱藏支援語言說明", "Hide Language Guide", "言語説明を閉じる", "언어 설명 닫기", "隐藏支持语言说明")
                                    else pickText(lang, "檢視支援語言與說明", "Show Language Guide", "対応言語と説明", "지원 언어 및 설명", "查看支持语言与说明"),
                                    fontSize = 12.sp
                                )
                            }
                        }

                        if (translationTestStatus != null) {
                            val isErr = translationTestStatus.startsWith("✗")
                            Text(
                                text = translationTestStatus,
                                fontSize = 12.sp,
                                color = if (isErr) MaterialTheme.colorScheme.error else sem.successFg
                            )
                        }

                        AnimatedVisibility(visible = showTxGuide) {
                            ModelGuideInfoCard(spec = DesktopModelGuideCatalog.engineGuide(activeGuideId, lang))
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        when {
                            isOpusSelected -> {
                                if (ct2Snap.isRunning || ct2Snap.lastError != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (ct2Snap.lastError != null) "⚠ ${ct2Snap.lastError}" else "● ${ct2Snap.loadedPack?.shortBadgeZh ?: "OPUS-MT CT2"} (0 MB VRAM)",
                                            fontSize = 12.sp,
                                            color = if (ct2Snap.lastError != null) sem.warningFg else sem.successFg,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (ct2Snap.isRunning) {
                                            OutlinedButton(onClick = onUnloadCt2) { Text(strings.unload, fontSize = 11.sp) }
                                        }
                                    }
                                }

                                val totalOpus = Ct2ModelPack.opusQuickPacks.size
                                val allOpusInstalled = opusInstalled == totalOpus
                                val opusBundleApproxBytes = remember { Ct2ModelPack.opusQuickPacks.sumOf { it.totalApproxBytes } }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    pickText(
                                                        lang,
                                                        "一鍵全裝全部 $totalOpus 組 OPUS-MT 語言包（$opusInstalled / $totalOpus 已安裝）",
                                                        "One-Click Full Bundle: All $totalOpus OPUS-MT Packs ($opusInstalled / $totalOpus)",
                                                        "全 $totalOpus 件 OPUS-MT 一括導入（$opusInstalled / $totalOpus）",
                                                        "OPUS-MT 전체 $totalOpus 개 일괄 설치 ($opusInstalled / $totalOpus)",
                                                        "一键全装全部 $totalOpus 组 OPUS-MT 语言包（$opusInstalled / $totalOpus 已安装）"
                                                    ),
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                                Text(
                                                    pickText(
                                                        lang,
                                                        "合計約 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 中/英/日/韓/歐/越/阿主流雙語，2 槽 LRU 快取",
                                                        "Total ~${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • ZH/EN/JA/KO/EU/VI/AR pairs, 2-slot LRU cache",
                                                        "合計約 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 主要語系を一括カバー",
                                                        "합계 약 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 주요 언어 일괄 지원",
                                                        "合计约 ${LatencyFormatter.formatBytes(opusBundleApproxBytes)} • 中/英/日/韩/欧/越/阿主流双语"
                                                    ),
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            when {
                                                ct2BatchDownload.isDownloading -> OutlinedButton(onClick = onCancelAllOpusDownloads) { Text(strings.cancel, fontSize = 11.5.sp) }
                                                !allOpusInstalled -> Button(onClick = onDownloadAllOpusPacks) { Text(pickText(lang, "一鍵全裝", "Install All", "一括導入", "일괄 설치", "一键全装"), fontSize = 11.5.sp) }
                                                else -> Text(pickText(lang, "✓ 全部已就緒", "✓ All Ready", "✓ 全件完了", "✓ 모두 준비됨", "✓ 全部已就绪"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sem.successFg)
                                            }
                                            if (opusInstalled > 0 && !ct2BatchDownload.isDownloading) {
                                                TextButton(onClick = onDeleteAllOpusPacks) {
                                                    Text(pickText(lang, "移除全部", "Delete All", "全削除", "모두 삭제", "移除全部"), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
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
                                        pickText(lang, "檢視 $totalOpus 組語言包明細", "Inspect $totalOpus Individual Packs", "$totalOpus パックの詳細", "$totalOpus 개 팩 상세", "查看 $totalOpus 组语言包明细"),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(if (showOpusPacks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        if (customCt2ModelDir.isNotBlank()) customCt2ModelDir else pickText(lang, "免裝 Python • 原生 C++ cohere-ct2-worker v2.0.0", "Zero Python • Native C++ cohere-ct2-worker v2.0.0", "Python 不要・ネイティブ C++ v2.0.0", "Python 불필요 • 네이티브 C++ v2.0.0", "免装 Python • 原生 C++ v2.0.0"),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomCt2Dir) {
                                        Text(pickText(lang, "自訂 CT2 資料夾…", "Custom CT2 Folder…", "CT2 フォルダ…", "CT2 폴더…", "自定义 CT2 文件夹…"), fontSize = 11.5.sp)
                                    }
                                }
                            }

                            isM2mCt2Selected -> {
                                if (ct2Snap.isRunning || ct2Snap.lastError != null) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = if (ct2Snap.lastError != null) "⚠ ${ct2Snap.lastError}" else "● ${ct2Snap.loadedPack?.shortBadgeZh ?: "M2M100 CT2"} (0 MB VRAM)",
                                            fontSize = 12.sp,
                                            color = if (ct2Snap.lastError != null) sem.warningFg else sem.successFg,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (ct2Snap.isRunning) OutlinedButton(onClick = onUnloadCt2) { Text(strings.unload, fontSize = 11.sp) }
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
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        if (customCt2ModelDir.isNotBlank()) customCt2ModelDir else pickText(lang, "單包支援 15 語直譯 • 免裝 Python", "15-language direct single pack • Zero Python", "15言語単一パック", "15개 언어 단일 팩", "单包支持 15 语直译"),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomCt2Dir) {
                                        Text(pickText(lang, "自訂 CT2 資料夾…", "Custom CT2 Folder…", "CT2 フォルダ…", "CT2 폴더…", "自定义 CT2 文件夹…"), fontSize = 11.5.sp)
                                    }
                                }
                            }

                            isMarianSelected -> {
                                val totalMarian = MarianModelPack.entries.size
                                val allMarianInstalled = marianInstalled == totalMarian
                                val marianApproxBytes = remember { MarianModelPack.entries.sumOf { it.totalApproxBytes } }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    pickText(lang, "一鍵全裝全部 $totalMarian 組 MarianMT 語言包（$marianInstalled / $totalMarian）", "One-Click Bundle: All $totalMarian MarianMT Packs ($marianInstalled / $totalMarian)", "全 $totalMarian 件 MarianMT 一括導入", "MarianMT 전체 $totalMarian 개 일괄 설치", "一键全装全部 $totalMarian 组 MarianMT 语言包"),
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                                Text(
                                                    pickText(lang, "合計約 ${LatencyFormatter.formatBytes(marianApproxBytes)} • 輕量 6 層 INT8 ONNX、0 MB 顯存", "Total ~${LatencyFormatter.formatBytes(marianApproxBytes)} • 6-layer INT8 ONNX", "合計約 ${LatencyFormatter.formatBytes(marianApproxBytes)}", "합계 약 ${LatencyFormatter.formatBytes(marianApproxBytes)}", "合计约 ${LatencyFormatter.formatBytes(marianApproxBytes)}"),
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            when {
                                                marianBatchDownload.isDownloading -> OutlinedButton(onClick = onCancelAllMarianDownloads) { Text(strings.cancel, fontSize = 11.5.sp) }
                                                !allMarianInstalled -> Button(onClick = onDownloadAllMarianPacks) { Text(pickText(lang, "一鍵全裝", "Install All", "一括導入", "일괄 설치", "一键全装"), fontSize = 11.5.sp) }
                                                else -> Text(pickText(lang, "✓ 全部已就緒", "✓ All Ready", "✓ 全件完了", "✓ 모두 준비됨", "✓ 全部已就绪"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = sem.successFg)
                                            }
                                            if (marianInstalled > 0 && !marianBatchDownload.isDownloading) {
                                                TextButton(onClick = onDeleteAllMarianPacks) {
                                                    Text(pickText(lang, "移除全部", "Delete All", "全削除", "모두 삭제", "移除全部"), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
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
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { showMarianPacks = !showMarianPacks }.padding(vertical = 4.dp, horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        pickText(lang, "檢視 $totalMarian 組 MarianMT 語言包明細", "Inspect $totalMarian MarianMT Packs", "$totalMarian パックの詳細", "$totalMarian 개 팩 상세", "查看 $totalMarian 组语言包明细"),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(if (showMarianPacks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                                AnimatedVisibility(visible = showMarianPacks) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MarianModelPack.entries.forEach { pack ->
                                            val installed = pack in installedMarianPacks
                                            val dp = marianDownloads[pack]
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            ) {
                                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Column(Modifier.fillMaxWidth(0.7f)) {
                                                            Text(pack.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface)
                                                            Text(
                                                                if (installed) "${pack.subtitle(lang)} • ${strings.marianInstalledReady}" else pack.subtitle(lang),
                                                                fontSize = 11.sp,
                                                                color = if (installed) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant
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
                                if (mtLoadError != null) Text("⚠ $mtLoadError", fontSize = 11.5.sp, color = sem.warningFg)
                                LocalTranslationModelVariant.entries.forEach { variant ->
                                    val downloaded = remember(mtModelRevision, customMtModelDir, variant) { variant.isDownloaded(customDirOverride = customMtModelDir) }
                                    val dp = mtDownloads[variant]
                                    val isLoaded = mtActive == variant
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ) {
                                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(variant.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface)
                                            Text(
                                                if (isLoaded) "${variant.subtitle(lang)} • $mtProviderLabel" else variant.subtitle(lang),
                                                fontSize = 11.sp,
                                                color = if (isLoaded) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                if (!variant.isBuiltInDownload) {
                                                    OutlinedButton(onClick = onPickCustomMtModelDir) { Text(strings.chooseFolder, fontSize = 11.sp) }
                                                } else if (!downloaded && dp?.isDownloading != true) {
                                                    Button(onClick = { onDownloadMtModel(variant) }) { Text("${strings.download} (${LatencyFormatter.formatBytes(variant.totalApproxBytes)})", fontSize = 11.sp) }
                                                }
                                                if (dp?.isDownloading == true) OutlinedButton(onClick = { onCancelMtDownload(variant) }) { Text(strings.cancel, fontSize = 11.sp) }
                                                if (downloaded) {
                                                    if (isLoaded) OutlinedButton(onClick = onUnloadMtModel) { Text(strings.unload, fontSize = 11.sp) }
                                                    else Button(enabled = !isLoadingMt, onClick = { onLoadMtModel(variant) }) { Text(if (isLoadingMt) strings.loading else strings.load, fontSize = 11.sp) }
                                                    if (variant.isBuiltInDownload) TextButton(onClick = { onDeleteMtModel(variant) }) { Text(strings.delete, fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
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
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(statusText, fontSize = 12.sp, color = if (ggufSnap.lastError != null) sem.warningFg else sem.successFg, modifier = Modifier.weight(1f))
                                        if (ggufSnap.isRunning) OutlinedButton(onClick = onUnloadGguf) { Text(strings.unload, fontSize = 11.sp) }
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
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        if (ggufVariant == EmbeddedGgufModelVariant.CUSTOM_GGUF && customGgufPath.isNotBlank()) customGgufPath
                                        else pickText(lang, "免裝 Ollama • 自動使用 Vulkan / Metal GPU", "No Ollama required • Auto Vulkan / Metal GPU", "Ollama 不要・Vulkan / Metal 自動", "Ollama 불필요 • Vulkan / Metal 자동", "免装 Ollama • 自动使用 Vulkan / Metal GPU"),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomGgufFile) {
                                        Text(pickText(lang, "匯入本機 .gguf…", "Import .gguf…", ".gguf 読込…", ".gguf 불러오기…", "导入本地 .gguf…"), fontSize = 11.5.sp)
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
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(statusText, fontSize = 12.sp, color = if (ggufSnap.lastError != null) sem.warningFg else sem.successFg, modifier = Modifier.weight(1f))
                                        if (ggufSnap.isRunning) OutlinedButton(onClick = onUnloadGguf) { Text(strings.unload, fontSize = 11.sp) }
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
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        if (ggufVariant == EmbeddedGgufModelVariant.CUSTOM_GGUF && customGgufPath.isNotBlank()) customGgufPath
                                        else pickText(lang, "原生 Gemma 3 翻譯模板 • 適合 6–10 GB+ VRAM GPU", "Native Gemma 3 prompt • Best on 6–10 GB+ VRAM", "Gemma 3 テンプレート・VRAM 6–10 GB+ 推奨", "Gemma 3 템플릿 • 6–10 GB+ VRAM 권장", "原生 Gemma 3 翻译模板"),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onPickCustomGgufFile) {
                                        Text(pickText(lang, "匯入本機 .gguf…", "Import .gguf…", ".gguf 読込…", ".gguf 불러오기…", "导入本地 .gguf…"), fontSize = 11.5.sp)
                                    }
                                }
                            }

                            isGoogleSelected -> {
                                Text(
                                    pickText(lang, "● 0 MB 記憶體／顯存佔用，透過 Google 線上直譯快速輸出；斷線時自動回退至已下載的離線引擎。", "● 0 MB RAM/VRAM footprint using Google Direct online; falls back to downloaded offline engines if unavailable.", "● RAM/VRAM 消費 0 MB。障害時はオフラインエンジンへ自動切替。", "● RAM/VRAM 0 MB 사용. 오류 시 오프라인 엔진으로 자동 전환.", "● 0 MB 内存占用，使用 Google 在线直译；断线自动回退离线引擎。"),
                                    fontSize = 12.sp,
                                    color = sem.successFg
                                )
                            }

                            isAppleSelected -> {
                                Text(strings.appleOfflineDescMac, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            isExternalBackend -> {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        pickText(lang, "目前使用外部引擎：${translatorBackend.displayName(lang)}", "Using external engine: ${translatorBackend.displayName(lang)}", "外部エンジン使用中：${translatorBackend.displayName(lang)}", "외부 엔진 사용 중: ${translatorBackend.displayName(lang)}", "当前使用外部引擎：${translatorBackend.displayName(lang)}"),
                                        fontSize = 12.sp
                                    )
                                    OutlinedButton(onClick = { selectedSubTab = SettingsSubTab.STEP4_ADVANCED }) {
                                        Text(pickText(lang, "前往 4 進階與外接", "Open 4 Advanced", "4 詳細設定へ", "4 고급 설정 열기", "前往 4 进阶与外接"), fontSize = 11.5.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Collapsible Benchmark Card (always bright & crisp contrast)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { showBenchmark = !showBenchmark },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Text(
                                    pickText(lang, "本機翻譯效能實測（Benchmark）與推薦指引", "On-Device Translation Benchmark & Recommendation", "ローカル翻訳ベンチマーク・推奨ガイド", "로컬 번역 벤치마크 및 추천 가이드", "本机翻译效能实测（Benchmark）与推荐指引"),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(enabled = !isBenchmarkRunning, onClick = {
                                    showBenchmark = true
                                    onRunBenchmark()
                                }) {
                                    if (isBenchmarkRunning) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                        Spacer(Modifier.width(6.dp))
                                        Text(pickText(lang, "實測中…", "Testing…", "計測中…", "측정 중…", "实测中…"), fontSize = 11.5.sp)
                                    } else {
                                        Text(pickText(lang, "執行效能實測", "Run Benchmark", "ベンチマーク実行", "벤치마크 실행", "执行效能实测"), fontSize = 11.5.sp)
                                    }
                                }
                                Icon(if (showBenchmark) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            AnimatedVisibility(visible = showBenchmark) {
                                BenchmarkPanelCard(
                                    report = benchmarkReport,
                                    isRunning = isBenchmarkRunning,
                                    audioPreset = benchAudioPreset,
                                    customAudioFileName = benchCustomAudioFileName,
                                    onAudioPresetChanged = onBenchAudioPresetChanged,
                                    onPickCustomAudio = onPickBenchCustomAudio,
                                    onRunBenchmark = onRunBenchmark,
                                    onApplyRecommendation = onApplyBenchmarkRecommendation,
                                    embeddedInCard = true
                                )
                            }
                        }
                    }
                }

                // ─────────────────────────────────────────────────────────────
                // STEP 3: SUBTITLES & ADAPTIVE AUTO-VAD (THIRD!)
                // ─────────────────────────────────────────────────────────────
                SettingsSubTab.STEP3_SUBTITLE_VAD -> {
                    SectionCard(strings.overlaySectionTitle(overlayFontSizeSp.roundToInt())) {
                        SettingSwitch(strings.overlayShowOriginalTitle, overlayShowOriginal, onOverlayShowOriginalChanged)
                        SettingSwitch(strings.overlayClickThroughTitle, overlayClickThrough, onOverlayClickThroughChanged)

                        // Multi-line subtitle history selector
                        Text(
                            pickText(lang, "懸浮字幕顯示句數（含平滑換句動畫）", "Floating Caption History Lines (Animated Slide)", "字幕表示行数（スライド切替アニメ）", "자막 표시 줄 수 (슬라이드 전환 애니메이션)", "悬浮字幕显示句数（含平滑换句动画）"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                0 to pickText(lang, "1 句（僅當前）", "1 Line (Current)", "1行（現在のみ）", "1줄 (현재만)", "1 句（仅当前）"),
                                1 to pickText(lang, "2 句（含上一句 • 推薦）", "2 Lines (+ Prev • Default)", "2行（1つ前を表示・推奨）", "2줄 (이전 문장 • 권장)", "2 句（含上一句 • 推荐）"),
                                2 to pickText(lang, "3 句（含上兩句）", "3 Lines (+ Prev 2)", "3行（2つ前まで表示）", "3줄 (이전 2문장)", "3 句（含上两句）")
                            ).forEach { (lines, label) ->
                                FilterChip(
                                    selected = overlayHistoryLines == lines,
                                    onClick = { onOverlayHistoryLinesChanged(lines) },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(strings.overlayWidthLabel, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(selected = overlayWidthPreset == "compact", onClick = { onOverlayWidthPresetChanged("compact") }, label = { Text(strings.overlayWidthCompact, fontSize = 12.sp) })
                            FilterChip(selected = overlayWidthPreset == "wide", onClick = { onOverlayWidthPresetChanged("wide") }, label = { Text(strings.overlayWidthWide, fontSize = 12.sp) })
                            FilterChip(selected = overlayWidthPreset == "ultra_wide", onClick = { onOverlayWidthPresetChanged("ultra_wide") }, label = { Text(strings.overlayWidthUltraWide, fontSize = 12.sp) })
                            OutlinedButton(onClick = onResetOverlayPosition) {
                                Text(strings.overlayResetPosition, fontSize = 12.sp)
                            }
                        }
                    }

                    // Optimized Adaptive Auto-VAD Card
                    SectionCard(
                        pickText(lang, "智慧自動 VAD 與語音切句", "Adaptive Auto-VAD & Speech Chunking", "スマート自動 VAD と音声区切り", "스마트 자동 VAD 및 음성 분할", "智能自动 VAD 与语音切句")
                    ) {
                        SettingSwitch(
                            label = pickText(
                                lang,
                                "自動智慧 VAD（推薦：即時追蹤背景噪音／BGM 與語速，自動調整切句時機）",
                                "Adaptive Auto-VAD (Recommended: tracks ambient/BGM noise & speaking pace live)",
                                "自動スマート VAD（推奨：BGM・雑音と話速をリアルタイム自動適応）",
                                "자동 스마트 VAD (권장: 배경음/BGM 및 말 속도에 실시간 자동 적응)",
                                "自动智能 VAD（推荐：实时追踪背景噪音/BGM 与语速，自动调整切句时机）"
                            ),
                            checked = autoVadEnabled,
                            onCheckedChange = onAutoVadEnabledChanged
                        )

                        AutoVadLiveStatusBanner(
                            lang = lang,
                            autoVadEnabled = autoVadEnabled,
                            isLiveRunning = isLiveRunning,
                            audioMeterFlow = audioMeterFlow
                        )

                        if (autoVadEnabled) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                com.cohere.transcribe.core.AutoVadProfile.entries.forEach { profile ->
                                    FilterChip(
                                        selected = autoVadProfile == profile,
                                        onClick = { onAutoVadProfileChanged(profile) },
                                        label = {
                                            Text(
                                                when (profile) {
                                                    com.cohere.transcribe.core.AutoVadProfile.AUTO -> pickText(lang, "自動偵測（推薦）", "Auto Adaptive (Recommended)", "自動判定（推奨）", "자동 감지 (권장)", "自动检测（推荐）")
                                                    com.cohere.transcribe.core.AutoVadProfile.DELIBERATE -> pickText(lang, "長輩慢速演講", "Deliberate / Elder", "ゆっくり・講演", "느린 말/연설", "长辈慢速演讲")
                                                    com.cohere.transcribe.core.AutoVadProfile.NORMAL -> pickText(lang, "標準對話", "Normal Conversation", "標準会話", "표준 대화", "标准对话")
                                                    com.cohere.transcribe.core.AutoVadProfile.FAST -> pickText(lang, "快速直播", "Fast / Stream", "早口・配信", "빠른 말/방송", "快速直播")
                                                    com.cohere.transcribe.core.AutoVadProfile.CHANT -> pickText(lang, "聖歌／合唱模式", "Chant / Choir", "聖歌・合唱", "성가/합창", "圣歌／合唱模式")
                                                },
                                                fontSize = 11.5.sp
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(strings.transcriptStyleLabel, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically))
                            DropdownSelector(
                                label = transcriptMode.displayName(lang),
                                items = TranscriptMode.entries.map { it.displayName(lang) to it },
                                onSelected = onTranscriptModeChanged
                            )
                        }
                        SettingSwitch(strings.liveInterimTitle, liveInterim, onLiveInterimChanged)

                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { showManualVad = !showManualVad }.padding(vertical = 4.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                pickText(lang, "手動微調與進階過濾（專家模式）", "Manual Tuning & Filters (Expert Mode)", "手動調整・詳細フィルタ（エキスパート）", "수동 미세 조정 및 필터 (전문가)", "手动微调与进阶过滤（专家模式）"),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(if (showManualVad) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }

                        AnimatedVisibility(visible = showManualVad) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (autoVadEnabled) {
                                    Text(
                                        pickText(lang, "提示：點選預設或關閉「自動智慧 VAD」後，手動滑桿才會生效。", "Tip: Pick a preset or disable Auto-VAD above for manual sliders to take effect.", "ヒント：プリセット選択または自動 VAD オフで手動値が適用されます。", "팁: 프리셋 선택 또는 자동 VAD 해제 시 수동 슬라이더가 적용됩니다.", "提示：选择预设或关闭「自动智能 VAD」后，手动滑块才会生效。"),
                                        fontSize = 11.5.sp,
                                        color = sem.warningFg
                                    )
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = {
                                        onAutoVadEnabledChanged(false)
                                        onVadHangoverChanged(240); onVadHardSplitChanged(3_000); onLiveInterimChanged(true)
                                    }) { Text(strings.presetUltraFast) }
                                    OutlinedButton(onClick = {
                                        onAutoVadEnabledChanged(false)
                                        onVadHangoverChanged(300); onVadHardSplitChanged(3_800); onLiveInterimChanged(true)
                                    }) { Text(strings.presetBalanced) }
                                    OutlinedButton(onClick = {
                                        onAutoVadEnabledChanged(false)
                                        onVadHangoverChanged(450); onVadHardSplitChanged(5_200); onLiveInterimChanged(false)
                                    }) { Text(strings.presetStable) }
                                }
                                val thStr = String.format(Locale.US, "%.2f", vadThreshold)
                                Text(
                                    pickText(lang, "Silero VAD 靈敏度：$thStr | 停頓切句：${vadHangoverMs}ms | 最長強制切句：${vadHardSplitMs}ms", "Silero VAD threshold: $thStr | Pause split: ${vadHangoverMs}ms | Hard split: ${vadHardSplitMs}ms", "Silero VAD 感度: $thStr | 無音区切り: ${vadHangoverMs}ms | 最大分割: ${vadHardSplitMs}ms", "Silero VAD 민감도: $thStr | 정지 분할: ${vadHangoverMs}ms | 최대 강제 분할: ${vadHardSplitMs}ms", "Silero VAD 灵敏度：$thStr | 停顿切句：${vadHangoverMs}ms | 最长强制切句：${vadHardSplitMs}ms"),
                                    fontSize = 12.sp,
                                    color = if (autoVadEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                                )
                                Slider(enabled = !autoVadEnabled, value = vadThreshold, onValueChange = onVadThresholdChanged, valueRange = 0.25f..0.75f)
                                Slider(enabled = !autoVadEnabled, value = vadHangoverMs.toFloat(), onValueChange = { onVadHangoverChanged(it.roundToInt()) }, valueRange = 180f..1000f)
                                Slider(enabled = !autoVadEnabled, value = vadHardSplitMs.toFloat(), onValueChange = { onVadHardSplitChanged(it.roundToInt()) }, valueRange = 2500f..9000f)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(strings.advancedFiltersNote, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                SettingSwitch(strings.stickyAutoTitle, stickyAuto, onStickyAutoChanged)
                                SettingSwitch(strings.repGuardTitle, repGuard, onRepGuardChanged)
                                SettingSwitch(strings.sanitizerTitle, sanitizer, onSanitizerChanged)
                                SettingSwitch(strings.strictVadTitle, strictVad, onStrictVadChanged)
                            }
                        }
                    }
                }

                // ─────────────────────────────────────────────────────────────
                // STEP 4: ADVANCED & EXTERNAL (FOURTH!)
                // ─────────────────────────────────────────────────────────────
                SettingsSubTab.STEP4_ADVANCED -> {
                    SectionCard(pickText(lang, "外觀主題", "Appearance Theme", "外観テーマ", "화면 테마", "外观主题")) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppThemeMode.entries.forEach { option ->
                                FilterChip(
                                    selected = themeMode == option,
                                    onClick = { onThemeModeSelected(option) },
                                    label = { Text(option.displayName(lang), fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    SectionCard(strings.uiLanguageLabel) {
                        Text(strings.uiLanguageSubtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppUiLanguage.entries.forEach { option ->
                                FilterChip(selected = uiLanguage == option, onClick = { onUiLanguageSelected(option) }, label = { Text(option.nativeName, fontSize = 12.sp) })
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                                copyToClipboard(DesktopPlatform.appDataDir.absolutePath)
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Text(
                                "${strings.dataPathLabel}：${DesktopPlatform.appDataDir.absolutePath}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(strings.copy, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    SectionCard(pickText(lang, "閒置自動卸載逾時", "Idle Auto-Unload Timeout", "アイドル自動解放タイムアウト", "유휴 자동 해제 대기 시간", "闲置自动卸载超时")) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1, 3, 5, 10, 0).forEach { mins ->
                                val label = if (mins == 0) pickText(lang, "關閉", "Off", "オフ", "꺼짐", "关闭")
                                else pickText(lang, "${mins} 分鐘", "${mins} min", "${mins}分", "${mins}분", "${mins} 分钟")
                                FilterChip(selected = autoUnloadIdleMinutes == mins, onClick = { onAutoUnloadIdleMinutesChanged(mins) }, label = { Text(label, fontSize = 12.sp) })
                            }
                        }
                        Text(
                            pickText(lang, "閒置後會先卸載翻譯模型釋放 VRAM/RAM；語音模型則於約 2 倍時間後自動卸載，下次開始辨識會自動重載。", "Translators unload first when idle to free VRAM/RAM; speech ASR unloads after ~2x timeout and reloads transparently.", "翻訳モデルが先に解放され、音声モデルは約2倍後に解放されます。", "번역 모델이 먼저 해제되며 음성 모델은 약 2배 시간 후 해제됩니다.", "闲置后先卸载翻译模型释放显存/内存；语音模型约 2 倍时间后自动卸载。"),
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    SectionCard(strings.sectionInference) {
                        if (isWindows) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(pickText(lang, "偵測到的顯示卡（AMD / NVIDIA / Intel）", "Detected GPUs (AMD / NVIDIA / Intel)", "検出 GPU", "감지된 GPU", "检测到的显卡"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                OutlinedButton(onClick = onRefreshGpus) { Text(pickText(lang, "重新偵測", "Refresh", "再検出", "다시 감지", "重新检测"), fontSize = 12.sp) }
                            }
                            if (physicalGpus.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    physicalGpus.forEach { gpu ->
                                        val badgeColor = when (gpu.vendor) {
                                            GpuVendor.AMD -> Color(0xFFEF4444)
                                            GpuVendor.NVIDIA -> Color(0xFF22C55E)
                                            GpuVendor.INTEL -> Color(0xFF38BDF8)
                                            else -> Color(0xFF94A3B8)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = badgeColor.copy(alpha = 0.16f),
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                                        ) {
                                            Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Surface(shape = RoundedCornerShape(4.dp), color = badgeColor.copy(alpha = 0.9f), contentColor = Color.White) {
                                                    Text(gpu.vendor.label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                                }
                                                Text(gpu.displayLabel(), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(strings.executionBackendLabel, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically))
                            DropdownSelector(
                                label = epMode.displayName(lang),
                                items = DesktopExecutionProvider.listForHost().map { it.displayName(lang) to it },
                                onSelected = onEpModeChanged
                            )
                        }
                        Text(epMode.description(lang), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        if (isWindows && epMode != DesktopExecutionProvider.CPU && physicalGpus.isNotEmpty()) {
                            val autoAdapterLabel = pickText(lang, "自動選擇（優先獨立顯卡）", "Auto (Prefer Discrete GPU)", "自動選択（外部 GPU 優先）", "자동 선택 (외장 GPU 우선)", "自动选择（优先独立显卡）")
                            val selectedGpuLabel = if (preferredGpuAdapterKey == "auto") autoAdapterLabel
                            else physicalGpus.firstOrNull { it.adapterKey == preferredGpuAdapterKey }?.displayLabel() ?: autoAdapterLabel
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(pickText(lang, "指定顯卡", "Preferred GPU", "使用 GPU", "선호 GPU", "指定显卡"), fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically))
                                DropdownSelector(
                                    label = selectedGpuLabel,
                                    items = listOf(autoAdapterLabel to "auto") + physicalGpus.map { it.displayLabel() to it.adapterKey },
                                    onSelected = onPreferredGpuAdapterChanged
                                )
                            }
                        }

                        if (engineActive != null) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(enabled = !isLoadingEngine, onClick = onReloadActiveModel) {
                                    Text(if (isLoadingEngine) strings.loading else pickText(lang, "套用並重新載入目前模型", "Apply & Reload Model", "適用して再読込", "적용 및 다시 불러오기", "应用并重新加载当前模型"), fontSize = 12.sp)
                                }
                                Text("${strings.inUse}: $engineProviderLabel", fontSize = 12.sp, color = sem.successFg, modifier = Modifier.align(Alignment.CenterVertically))
                            }
                        }

                        if (isWindows) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            val cudaParts = buildList {
                                if (systemCudaInfo.hasCuda13) add("CUDA 13 ✓")
                                if (systemCudaInfo.hasCuda12) add("CUDA 12 ✓")
                                if (systemCudaInfo.hasCudnn9) add("cuDNN 9 ✓")
                            }
                            Text(
                                if (cudaParts.isEmpty()) pickText(lang, "系統 CUDA Toolkit：未偵測到（WebGPU 與 Hy-MT3 Vulkan 仍可免裝驅動直接使用）", "System CUDA Toolkit: Not detected (WebGPU & Vulkan work out of the box)", "CUDA Toolkit: 未検出（WebGPU / Vulkan はそのまま動作）", "시스템 CUDA Toolkit: 감지되지 않음", "系统 CUDA Toolkit：未检测到")
                                else "Detected: ${cudaParts.joinToString(" • ")}",
                                fontSize = 11.5.sp,
                                color = if (systemCudaInfo.hasAnyCuda) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            listOf(DesktopGpuPluginPack.WEBGPU, DesktopGpuPluginPack.OPENVINO, DesktopGpuPluginPack.CUDA_13, DesktopGpuPluginPack.CUDA_12).forEach { pack ->
                                val isBundled = remember(gpuPluginRevision, pack) { DesktopGpuRuntimeManager.isPluginBundled(pack) }
                                val isInstalled = remember(gpuPluginRevision, pack) { DesktopGpuRuntimeManager.isPluginInstalled(pack) }
                                val dp = gpuPluginDownloads[pack]
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                when (pack) {
                                                    DesktopGpuPluginPack.WEBGPU -> "WebGPU 0.6.0 (AMD / NVIDIA / Intel)"
                                                    DesktopGpuPluginPack.OPENVINO -> "Intel OpenVINO™ 1.9.0"
                                                    DesktopGpuPluginPack.CUDA_13 -> "NVIDIA CUDA 13 Plugin EP 0.4.0"
                                                    DesktopGpuPluginPack.CUDA_12 -> "NVIDIA CUDA 12 Plugin EP 0.4.0"
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            when {
                                                dp?.isDownloading == true -> OutlinedButton(onClick = { onCancelGpuPlugin(pack) }) { Text(strings.cancel, fontSize = 11.sp) }
                                                isBundled -> Text(pickText(lang, "內建就緒", "Built-in", "同梱済み", "내장됨", "内置就绪"), fontSize = 11.sp, color = sem.successFg)
                                                isInstalled -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(pickText(lang, "已安裝", "Installed", "導入済み", "설치됨", "已安装"), fontSize = 11.sp, color = sem.successFg)
                                                    TextButton(onClick = { onDeleteGpuPlugin(pack) }) { Text(strings.remove, fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                                                }
                                                else -> Button(onClick = { onDownloadGpuPlugin(pack) }) { Text("${strings.download} (${LatencyFormatter.formatBytes(pack.approxDownloadBytes)})", fontSize = 11.sp) }
                                            }
                                        }
                                        if (dp?.isDownloading == true) {
                                            if (dp.isExtracting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                            else LinearProgressIndicator(progress = { dp.progressFraction }, modifier = Modifier.fillMaxWidth())
                                        } else if (dp?.error != null) {
                                            Text(dp.error, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(strings.cpuThreadsLabel(numThreads), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Slider(value = numThreads.toFloat(), onValueChange = { onThreadsChanged(it.roundToInt().coerceIn(1, 16)) }, valueRange = 1f..16f)
                    }

                    SectionCard(pickText(lang, "外部翻譯服務（Ollama / LM Studio / 自訂 API）", "External Translators (Ollama / LM Studio / Custom API)", "外部翻訳サービス（Ollama / LM Studio / API）", "외부 번역 서비스 (Ollama / LM Studio / API)", "外部翻译服务（Ollama / LM Studio / 自定义 API）")) {
                        Text(
                            pickText(lang, "OPUS-MT、M2M100-418M、MarianMT、NLLB-200/M2M100 ONNX、Hy-MT3、TranslateGemma 與 Apple 離線已整合至「2 翻譯引擎」。此處僅保留需外接服務的選項。", "Built-in engines are in Step 2 (Translation). Only external services remain here.", "内蔵エンジンは「2 翻訳エンジン」に統合されました。", "내장 엔진은 2 번역 엔진 탭에 있습니다.", "内置引擎已整合至「2 翻译引擎」。"),
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val externalOptions = listOf(DesktopTranslatorBackend.CUSTOM_API, DesktopTranslatorBackend.LOCAL_LLM)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            externalOptions.forEach { opt ->
                                FilterChip(selected = translatorBackend == opt, onClick = { onTranslatorBackendChanged(opt) }, label = { Text(opt.displayName(lang), fontSize = 11.5.sp) })
                            }
                        }

                        when (translatorBackend) {
                            DesktopTranslatorBackend.LOCAL_LLM -> {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LocalLlmServiceDetector.recommendedQwenModels(lang).forEach { (tag, label) ->
                                        FilterChip(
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
                                    llmDiscovery?.services.orEmpty().filter { it.isOnline }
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
                                    OutlinedTextField(value = localLlmEndpoint, onValueChange = onLocalLlmEndpointChanged, label = { Text(strings.llmEndpointLabel) }, singleLine = true, modifier = Modifier.weight(1.4f))
                                    OutlinedTextField(value = localLlmModel, onValueChange = onLocalLlmModelChanged, label = { Text(strings.llmModelLabel) }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                            }

                            DesktopTranslatorBackend.CUSTOM_API -> {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                OutlinedTextField(value = apiEndpoint, onValueChange = onApiEndpointChanged, label = { Text(strings.apiEndpointLabel) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(value = apiModel, onValueChange = onApiModelChanged, label = { Text(strings.apiModelLabel) }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = apiKey, onValueChange = onApiKeyChanged, label = { Text(strings.apiKeyLabel) }, singleLine = true, modifier = Modifier.weight(1f))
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

private data class PickerOption<T>(
    val value: T,
    val title: String,
    val subtitle: String,
    val badge: String,
    val badgeHighlight: Boolean = false
)

@Composable
private fun GuidedStepTabPill(
    label: String,
    selected: Boolean,
    completed: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalDesktopSemanticColors.current
    val bg = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        completed -> sem.successBg
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = when {
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        completed -> sem.successFg
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = when {
        selected -> MaterialTheme.colorScheme.primary
        completed -> sem.successBorder
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (completed && !selected) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = sem.successFg, modifier = Modifier.size(15.dp))
            }
            Text(label, fontSize = 12.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = fg)
        }
    }
}

@Composable
private fun <T> ModelDropdownPicker(
    headerLabel: String,
    selected: PickerOption<T>,
    options: List<PickerOption<T>>,
    onSelected: (T) -> Unit
) {
    val sem = LocalDesktopSemanticColors.current
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth().clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(headerLabel, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(selected.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(selected.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (selected.badgeHighlight) sem.successBg else MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = if (selected.badgeHighlight) sem.successFg else MaterialTheme.colorScheme.onSurface
                ) {
                    Text(selected.badge, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (selected.badgeHighlight) sem.successFg else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                }
                Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(0.75f)
        ) {
            options.forEach { opt ->
                val isCurrent = opt.value == selected.value
                DropdownMenuItem(
                    text = {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(opt.title, fontSize = 13.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium, color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                Text(opt.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(opt.badge, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (opt.badgeHighlight) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant)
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
    val sem = LocalDesktopSemanticColors.current
    val downloaded = remember(ggufRevision, customGgufPath, variant) {
        variant.isDownloaded(customPath = customGgufPath)
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(variant.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        variant.subtitle(lang),
                        fontSize = 11.sp,
                        color = if (isRunning) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant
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
                                color = sem.successFg,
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
    val sem = LocalDesktopSemanticColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(pack.displayName(lang), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        if (installed) "${pack.subtitle(lang)} • ${strings.marianInstalledReady}" else pack.subtitle(lang),
                        fontSize = 11.sp,
                        color = if (installed) sem.successFg else MaterialTheme.colorScheme.onSurfaceVariant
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
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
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
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            items.forEach { (text, value) ->
                DropdownMenuItem(
                    text = { Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface) },
                    onClick = {
                        expanded = false
                        onSelected(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun LiveAudioMeterBadge(
    audioMeterFlow: kotlinx.coroutines.flow.StateFlow<com.cohere.transcribe.desktop.service.AudioMeterState>
) {
    val meter by audioMeterFlow.collectAsState()
    if (meter.autoVadStatus.isNotBlank()) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ) {
            Text(
                text = meter.autoVadStatus,
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun LiveAudioMeterBar(
    audioMeterFlow: kotlinx.coroutines.flow.StateFlow<com.cohere.transcribe.desktop.service.AudioMeterState>
) {
    val meter by audioMeterFlow.collectAsState()
    LinearProgressIndicator(
        progress = { meter.audioLevel },
        modifier = Modifier.width(120.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
    )
}

@Composable
private fun AutoVadLiveStatusBanner(
    lang: com.cohere.transcribe.core.ResolvedUiLanguage,
    autoVadEnabled: Boolean,
    isLiveRunning: Boolean,
    audioMeterFlow: kotlinx.coroutines.flow.StateFlow<com.cohere.transcribe.desktop.service.AudioMeterState>
) {
    val meter by audioMeterFlow.collectAsState()
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (autoVadEnabled) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (autoVadEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = when {
                isLiveRunning && meter.autoVadStatus.isNotBlank() -> "● ${meter.autoVadStatus}"
                autoVadEnabled -> pickText(
                    lang,
                    "● 待機中（Auto-VAD v4.0）：四子演算法融合（語速／音節率自適應、子音防誤切、ASR 語意斷點守衛、硬切 288ms 重疊縫合）。",
                    "● Standby (Auto-VAD v4.0): 4-sub-algorithm fusion (cadence/syllabic-rate profiling, prosodic consonant guard, ASR semantic endpointing, 288ms overlap stitching).",
                    "● 待機中（Auto-VAD v4.0）：4要素統合（話速/音節率自動適応・子音誤分割防止・意味エンドポイント判定・288ms 重複結合）。",
                    "● 대기 중 (Auto-VAD v4.0): 4중 알고리즘 융합 (화속/음절률 자동 적응, 자음 오분할 방지, ASR 의미 경계 보호, 288ms 중복 봉합).",
                    "● 待机中（Auto-VAD v4.0）：四子算法融合（语速/音节率自适应、辅音防误切、ASR 语义断点守卫、硬切 288ms 重叠缝合）。"
                )
                else -> pickText(lang, "目前為手動 VAD 模式（可於下方微調滑桿）", "Manual VAD mode active (adjust sliders below)", "手動 VAD モード", "수동 VAD 모드", "当前为手动 VAD 模式")
            },
            fontSize = 11.5.sp,
            color = if (autoVadEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(10.dp)
        )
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

private fun saveTextFileDialog(
    title: String,
    defaultName: String,
    content: String,
    format: SubtitleExportFormat? = null
): File? {
    return runCatching {
        val fd = FileDialog(null as Frame?, title, FileDialog.SAVE)
        fd.file = defaultName
        fd.isVisible = true
        val dir = fd.directory ?: return null
        val rawName = fd.file ?: return null
        val finalName = if (format != null) {
            SubtitleExporter.ensureExtension(rawName, format)
        } else if (defaultName.lowercase().endsWith(".txt") && !rawName.lowercase().endsWith(".txt")) {
            "$rawName.txt"
        } else {
            rawName
        }
        val target = File(dir, finalName)
        if (format != null) {
            target.writeBytes(SubtitleExporter.encodeForFile(content, format))
        } else if (finalName.lowercase().endsWith(".txt")) {
            target.writeBytes(SubtitleExporter.encodeForFile(content, SubtitleExportFormat.TXT))
        } else {
            target.writeText(content, Charsets.UTF_8)
        }
        target
    }.getOrNull()
}
