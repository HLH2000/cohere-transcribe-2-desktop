package com.cohere.transcribe.translator.ui

import android.app.Application
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.core.AppThemeMode
import com.cohere.transcribe.core.AppUiLanguage
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.core.SegmenterEvent
import com.cohere.transcribe.core.SileroVadEngine
import com.cohere.transcribe.core.StickyLanguageTracker
import com.cohere.transcribe.core.SubtitleExportFormat
import com.cohere.transcribe.core.SubtitleExporter
import com.cohere.transcribe.core.SubtitleTrackMode
import com.cohere.transcribe.core.TimedTranscriptSegment
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.translator.CohereTranslateApp
import com.cohere.transcribe.translator.audio.AndroidMediaAudioDecoder
import com.cohere.transcribe.translator.audio.AudioRecorderManager
import com.cohere.transcribe.translator.data.HistoryItem
import com.cohere.transcribe.translator.hardware.DimensityHardwareProfile
import com.cohere.transcribe.translator.model.CohereModelVariant
import com.cohere.transcribe.translator.model.DownloadProgress
import com.cohere.transcribe.translator.model.ExecutionProviderMode
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.model.LatencyFormatter
import com.cohere.transcribe.translator.model.LatencyMeasurement
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.model.ModeLatencyStats
import com.cohere.transcribe.translator.model.ModelDownloadManager
import com.cohere.transcribe.translator.model.QwenDownloadProgress
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.model.QwenModelDownloadManager
import com.cohere.transcribe.translator.service.AndroidAsrBenchmarkReport
import com.cohere.transcribe.translator.service.AndroidBenchmarkReport
import com.cohere.transcribe.translator.service.AppEngineHub
import com.cohere.transcribe.translator.service.LiveOverlayState
import com.cohere.transcribe.translator.translate.BergamotBatchDownloadState
import com.cohere.transcribe.translator.translate.TargetLanguage
import com.cohere.transcribe.translator.translate.TranslatorBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

enum class LatencyPreset(
    val labelZh: String,
    val hangoverMs: Int,
    val hardSplitMs: Int,
    val enableInterim: Boolean
) {
    ULTRA_FAST("極速即時", 300, 3_800, true),
    BALANCED("平衡", 450, 5_400, true),
    COMPLETE_SENTENCE("完整句", 600, 7_000, false);

    fun label(lang: ResolvedUiLanguage): String = when (this) {
        ULTRA_FAST -> pickText(lang, "極速即時", "Ultra Fast", "超高速", "초고속", "极速实时")
        BALANCED -> pickText(lang, "平衡", "Balanced", "バランス", "균형", "平衡")
        COMPLETE_SENTENCE -> pickText(lang, "完整句", "Complete", "長文安定", "긴 문장", "完整句")
    }
}

data class MainUiState(
    val uiLanguage: AppUiLanguage = AppUiLanguage.SYSTEM,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val hardwareProfile: DimensityHardwareProfile,
    val selectedVariant: CohereModelVariant = CohereModelVariant.COHERE_2_NANO_INT8,
    val downloadedVariants: Set<CohereModelVariant> = emptySet(),
    val activeLoadedVariant: CohereModelVariant? = null,
    val activeProviderLabel: String = "",
    val isLoadingModel: Boolean = false,
    val modelLoadError: String? = null,
    val sourceLanguage: CohereLanguage = CohereLanguage.AUTO,
    val targetLanguage: TargetLanguage = TargetLanguage.ZH_TW,
    val transcriptMode: TranscriptMode = TranscriptMode.CLEAN,
    val executionProvider: ExecutionProviderMode = ExecutionProviderMode.CPU,
    val numThreads: Int = 4,
    val cpuAllowSpinning: Boolean = false,
    val autoTranslate: Boolean = true,
    val convertChineseToTraditional: Boolean = true,
    val continuousVadMode: Boolean = true,
    val translatorBackend: TranslatorBackend = TranslatorBackend.HYBRID_DIRECT,
    val apiEndpoint: String = "https://api.openai.com/v1/chat/completions",
    val apiKey: String = "",
    val apiModel: String = "gpt-4o-mini",
    // VAD & Live Subtitle settings
    val liveCaptureSource: LiveCaptureSource = LiveCaptureSource.SYSTEM_PLAYBACK,
    val autoVadEnabled: Boolean = true,
    val autoVadProfile: com.cohere.transcribe.core.AutoVadProfile = com.cohere.transcribe.core.AutoVadProfile.AUTO,
    val autoVadStatus: String = "",
    val overlayHistoryLines: Int = 1,
    val vadThreshold: Float = 0.45f,
    val vadHangoverMs: Int = 300,
    val vadHardSplitMs: Int = 3_800,
    val liveInterimEnabled: Boolean = true,
    val enableStickyAutoLanguage: Boolean = false,
    val enableRepetitionGuard: Boolean = false,
    val enableTranscriptSanitizer: Boolean = false,
    val enableStrictVadFilter: Boolean = false,
    val stickyMicAutoLangCode: String = "",
    val inAppVadBackendName: String = "Silero VAD v5",
    val inAppVadProb: Float = 0f,
    val inAppVadSpeaking: Boolean = false,
    val liveOverlayState: LiveOverlayState = LiveOverlayState(),
    // Runtime state
    val isRecording: Boolean = false,
    val isDecodingMedia: Boolean = false,
    val isTranscribing: Boolean = false,
    val isTranslating: Boolean = false,
    val activeInputMode: InputMode = InputMode.SYSTEM_AUDIO,
    val activeMediaFileName: String = "",
    val mediaSegments: List<TimedTranscriptSegment> = emptyList(),
    val mediaSourceFileStem: String = "",
    val mediaExportFormat: SubtitleExportFormat = SubtitleExportFormat.SRT,
    val mediaExportTrack: SubtitleTrackMode = SubtitleTrackMode.BILINGUAL,
    val liveElapsedLatencyMs: Long = 0L,
    val liveFirstTokenLatencyMs: Long = 0L,
    val liveChunkProgress: Pair<Int, Int>? = null,
    val systemAudioLatencyStats: ModeLatencyStats = ModeLatencyStats(InputMode.SYSTEM_AUDIO),
    val micLatencyStats: ModeLatencyStats = ModeLatencyStats(InputMode.MICROPHONE),
    val mediaFileLatencyStats: ModeLatencyStats = ModeLatencyStats(InputMode.MEDIA_FILE),
    val recordingDurationSec: Double = 0.0,
    val liveAmplitude: Float = 0f,
    val currentTranscript: String = "",
    val currentTranslation: String = "",
    val lastDetectedSourceCode: String = "",
    val lastAudioDurationSec: Double = 0.0,
    val lastInferenceTimeMs: Long = 0L,
    val lastRtf: Double = 0.0,
    val lastBackendLabel: String = "",
    val statusMessage: String = "請先下載或載入 Cohere Transcribe 2.0 模型",
    val errorBanner: String? = null,
    val availableStorageBytes: Long = 0L,
    val downloadProgressMap: Map<CohereModelVariant, DownloadProgress> = emptyMap(),
    val selectedQwenVariant: QwenLlmModelVariant = QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M,
    val downloadedQwenVariants: Set<QwenLlmModelVariant> = emptySet(),
    val activeLoadedQwenVariant: QwenLlmModelVariant? = null,
    val activeQwenLabel: String = "",
    val isLoadingQwenModel: Boolean = false,
    val qwenLoadError: String? = null,
    val qwenDownloadProgressMap: Map<QwenLlmModelVariant, QwenDownloadProgress> = emptyMap(),
    val isTestingQwen: Boolean = false,
    val qwenTestResult: String? = null,
    val installedBergamotPairs: Set<String> = emptySet(),
    val downloadingBergamotPairs: Map<String, String> = emptyMap(),
    val bergamotBatchDownload: BergamotBatchDownloadState = BergamotBatchDownloadState(),
    val isTestingBergamot: Boolean = false,
    val bergamotTestResult: String? = null,
    val noHistoryMode: Boolean = false,
    val onboardingDismissed: Boolean = false,
    val benchmarkReport: AndroidBenchmarkReport? = null,
    val isBenchmarkRunning: Boolean = false,
    val benchAudioPreset: String = "auto",
    val asrBenchmarkReport: AndroidAsrBenchmarkReport? = null,
    val isAsrBenchmarkRunning: Boolean = false,
    val asrBenchAudioPreset: String = "auto",
    val asrExecutionMode: com.cohere.transcribe.core.AsrExecutionMode = com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL,
    val userGlossaryText: String = "",
    val senseVoiceState: com.cohere.transcribe.translator.service.AppEngineHub.AndroidSenseVoiceState = com.cohere.transcribe.translator.service.AppEngineHub.AndroidSenseVoiceState(),
    val history: List<HistoryItem> = emptyList()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val hub = (application as CohereTranslateApp).engineHub
    private val prefs = hub.prefs
    private val downloadManager = ModelDownloadManager(appContext)
    private val qwenDownloadManager = QwenModelDownloadManager(appContext)
    private val recorder = AudioRecorderManager()
    private val hardwareProfile = DimensityHardwareProfile.inspect(appContext)

    private val cancelInferenceFlag = AtomicBoolean(false)
    private var recordJob: Job? = null
    private var inferenceJob: Job? = null
    private var vadConsumerJob: Job? = null
    private var latencyTickerJob: Job? = null
    private var inAppDualVad: AppEngineHub.DualVadHandle? = null
    private var vadFinalChannel: Channel<Pair<SegmenterEvent.FinalSegment, Long>>? = null
    private var vadSignal: Channel<Unit>? = null
    private val pendingMicInterim = AtomicReference<SegmenterEvent.InterimSnapshot?>(null)
    private val micStickyTracker = StickyLanguageTracker()

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    private val _uiState = MutableStateFlow(
        MainUiState(
            uiLanguage = prefs.uiLanguage,
            themeMode = prefs.themeMode,
            hardwareProfile = hardwareProfile,
            selectedVariant = prefs.selectedModelVariant,
            selectedQwenVariant = prefs.selectedQwenVariant,
            sourceLanguage = prefs.sourceLanguage,
            targetLanguage = prefs.targetLanguage,
            transcriptMode = prefs.transcriptMode,
            executionProvider = prefs.executionProvider,
            numThreads = prefs.numThreads,
            cpuAllowSpinning = prefs.cpuAllowSpinning,
            autoTranslate = prefs.autoTranslate,
            convertChineseToTraditional = prefs.convertChineseToTraditional,
            translatorBackend = prefs.translatorBackend,
            apiEndpoint = prefs.apiEndpoint,
            apiKey = prefs.apiKey,
            apiModel = prefs.apiModel,
            liveCaptureSource = prefs.liveCaptureSource,
            autoVadEnabled = prefs.autoVadEnabled,
            autoVadProfile = prefs.autoVadProfile,
            overlayHistoryLines = prefs.overlayHistoryLines,
            vadThreshold = prefs.vadThreshold,
            vadHangoverMs = prefs.vadHangoverMs,
            vadHardSplitMs = prefs.vadHardSplitMs,
            liveInterimEnabled = prefs.liveInterimEnabled,
            enableStickyAutoLanguage = prefs.enableStickyAutoLanguage,
            enableRepetitionGuard = prefs.enableRepetitionGuard,
            enableTranscriptSanitizer = prefs.enableTranscriptSanitizer,
            enableStrictVadFilter = prefs.enableStrictVadFilter,
            noHistoryMode = prefs.noHistoryMode,
            onboardingDismissed = prefs.onboardingDismissed,
            asrExecutionMode = prefs.asrExecutionMode,
            userGlossaryText = prefs.userGlossaryText,
            statusMessage = AppStrings.forLanguage(prefs.uiLanguage.resolve()).pleaseLoadModelFirst,
            availableStorageBytes = downloadManager.getAvailableStorageBytes(appContext.filesDir)
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    fun setUiLanguage(language: AppUiLanguage) {
        hub.setUiLanguage(language)
        val strings = AppStrings.forLanguage(language.resolve())
        _uiState.update { cur ->
            val updatedStatus = if (cur.activeLoadedVariant == null) strings.pleaseLoadModelFirst else cur.statusMessage
            cur.copy(uiLanguage = language, statusMessage = updatedStatus)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        hub.setThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun cycleThemeMode() {
        setThemeMode(_uiState.value.themeMode.next())
    }

    init {
        initTts()
        refreshDownloadedState()

        viewModelScope.launch {
            hub.uiLanguage.collect { lang ->
                _uiState.update { it.copy(uiLanguage = lang) }
            }
        }
        viewModelScope.launch {
            hub.themeMode.collect { mode ->
                _uiState.update { it.copy(themeMode = mode) }
            }
        }
        viewModelScope.launch {
            hub.noHistoryMode.collect { enabled ->
                _uiState.update { it.copy(noHistoryMode = enabled) }
            }
        }
        viewModelScope.launch {
            hub.benchmarkReport.collect { report ->
                _uiState.update { it.copy(benchmarkReport = report) }
            }
        }
        viewModelScope.launch {
            hub.isBenchmarkRunning.collect { running ->
                _uiState.update { it.copy(isBenchmarkRunning = running) }
            }
        }
        viewModelScope.launch {
            hub.asrBenchmarkReport.collect { report ->
                _uiState.update { it.copy(asrBenchmarkReport = report) }
            }
        }
        viewModelScope.launch {
            hub.isAsrBenchmarkRunning.collect { running ->
                _uiState.update { it.copy(isAsrBenchmarkRunning = running) }
            }
        }
        viewModelScope.launch {
            hub.senseVoiceState.collect { sv ->
                _uiState.update { it.copy(senseVoiceState = sv) }
            }
        }

        viewModelScope.launch {
            hub.engineSnapshot.collect { snap ->
                _uiState.update {
                    it.copy(
                        activeLoadedVariant = snap.activeVariant,
                        activeProviderLabel = snap.activeProviderLabel,
                        isLoadingModel = snap.isLoading,
                        modelLoadError = snap.loadError
                    )
                }
            }
        }
        viewModelScope.launch {
            hub.qwenSnapshot.collect { snap ->
                _uiState.update {
                    it.copy(
                        activeLoadedQwenVariant = snap.activeVariant,
                        activeQwenLabel = snap.activeLabel,
                        isLoadingQwenModel = snap.isLoading,
                        qwenLoadError = snap.loadError
                    )
                }
            }
        }
        viewModelScope.launch {
            hub.liveOverlayState.collect { live ->
                _uiState.update {
                    it.copy(
                        liveOverlayState = live,
                        liveCaptureSource = if (live.isRunning) live.captureSource else it.liveCaptureSource
                    )
                }
            }
        }
        viewModelScope.launch {
            hub.history.collect { list ->
                _uiState.update { it.copy(history = list) }
            }
        }
        viewModelScope.launch {
            hub.systemAudioStats.collect { s ->
                _uiState.update { it.copy(systemAudioLatencyStats = s) }
            }
        }
        viewModelScope.launch {
            hub.micStats.collect { s ->
                _uiState.update { it.copy(micLatencyStats = s) }
            }
        }
        viewModelScope.launch {
            hub.mediaFileStats.collect { s ->
                _uiState.update { it.copy(mediaFileLatencyStats = s) }
            }
        }
        viewModelScope.launch {
            downloadManager.progress.collect { map ->
                _uiState.update { it.copy(downloadProgressMap = map) }
            }
        }
        viewModelScope.launch {
            qwenDownloadManager.progress.collect { map ->
                _uiState.update { it.copy(qwenDownloadProgressMap = map) }
            }
        }
        viewModelScope.launch {
            hub.loadHistoryAndSeedStats()
        }
        viewModelScope.launch {
            hub.bergamotTranslator.installedPairs.collect { pairs ->
                _uiState.update { it.copy(installedBergamotPairs = pairs) }
            }
        }
        viewModelScope.launch {
            hub.bergamotTranslator.downloadingPairs.collect { map ->
                _uiState.update { it.copy(downloadingBergamotPairs = map) }
            }
        }
        viewModelScope.launch {
            hub.bergamotTranslator.batchDownloadState.collect { batch ->
                _uiState.update { it.copy(bergamotBatchDownload = batch) }
            }
        }
        viewModelScope.launch {
            refreshBergamotPairs()
        }

        // Automatically load selected model if already downloaded and not already loaded
        if (hub.engine == null) {
            val initialVariant = prefs.selectedModelVariant
            if (initialVariant.isDownloaded(appContext)) {
                loadModel(initialVariant)
            } else {
                val fallback = CohereModelVariant.entries.firstOrNull { it.isDownloaded(appContext) }
                if (fallback != null) {
                    loadModel(fallback)
                }
            }
        }

        // Only auto-load Qwen3.5 at startup when user actively chose LOCAL_QWEN mode
        if (prefs.translatorBackend == TranslatorBackend.LOCAL_QWEN && !hub.qwenTranslator.isLoaded) {
            val qwenPref = prefs.selectedQwenVariant
            if (qwenPref.isDownloaded(appContext)) {
                loadQwenModel(qwenPref)
            }
        }
    }

    private fun initTts() {
        tts = TextToSpeech(appContext) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
        }
    }

    fun refreshDownloadedState() {
        val downloaded = CohereModelVariant.entries.filter { it.isDownloaded(appContext) }.toSet()
        val downloadedQwen = QwenLlmModelVariant.entries.filter { it.isDownloaded(appContext) }.toSet()
        _uiState.update {
            it.copy(
                downloadedVariants = downloaded,
                downloadedQwenVariants = downloadedQwen,
                availableStorageBytes = downloadManager.getAvailableStorageBytes(appContext.filesDir)
            )
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorBanner = null, modelLoadError = null) }
    }

    fun setSourceLanguage(lang: CohereLanguage) {
        prefs.sourceLanguage = lang
        micStickyTracker.reset()
        _uiState.update { it.copy(sourceLanguage = lang, stickyMicAutoLangCode = "") }
        if (prefs.translatorBackend == TranslatorBackend.BERGAMOT_MARIAN || prefs.translatorBackend == TranslatorBackend.HYBRID_DIRECT) {
            viewModelScope.launch {
                hub.bergamotTranslator.warmUp(lang, prefs.targetLanguage)
            }
        }
    }

    fun setTargetLanguage(lang: TargetLanguage) {
        prefs.targetLanguage = lang
        _uiState.update { it.copy(targetLanguage = lang) }
        if (prefs.translatorBackend == TranslatorBackend.BERGAMOT_MARIAN || prefs.translatorBackend == TranslatorBackend.HYBRID_DIRECT) {
            viewModelScope.launch {
                hub.bergamotTranslator.warmUp(prefs.sourceLanguage, lang)
            }
        }
    }

    fun swapLanguages() {
        val current = _uiState.value
        val newTarget = if (current.sourceLanguage != CohereLanguage.AUTO) {
            TargetLanguage.entries.firstOrNull { it.toCohereLanguage() == current.sourceLanguage }
                ?: current.targetLanguage
        } else {
            current.targetLanguage
        }
        val newSource = current.targetLanguage.toCohereLanguage()
        setSourceLanguage(newSource)
        setTargetLanguage(newTarget)
    }

    fun setTranscriptMode(mode: TranscriptMode) {
        prefs.transcriptMode = mode
        _uiState.update { it.copy(transcriptMode = mode) }
    }

    fun setContinuousVadMode(enabled: Boolean) {
        if (_uiState.value.isRecording) stopRecording()
        _uiState.update { it.copy(continuousVadMode = enabled) }
    }

    fun setAutoTranslate(enabled: Boolean) {
        prefs.autoTranslate = enabled
        _uiState.update { it.copy(autoTranslate = enabled) }
    }

    fun setConvertChineseToTraditional(enabled: Boolean) {
        prefs.convertChineseToTraditional = enabled
        _uiState.update { it.copy(convertChineseToTraditional = enabled) }
    }

    fun setLiveCaptureSource(source: LiveCaptureSource) {
        prefs.liveCaptureSource = source
        _uiState.update { it.copy(liveCaptureSource = source) }
    }

    fun setAutoVadEnabled(enabled: Boolean) {
        prefs.autoVadEnabled = enabled
        _uiState.update { it.copy(autoVadEnabled = enabled) }
    }

    fun setAutoVadProfile(profile: com.cohere.transcribe.core.AutoVadProfile) {
        prefs.autoVadProfile = profile
        val enableAuto = if (profile == com.cohere.transcribe.core.AutoVadProfile.CHANT) true else prefs.autoVadEnabled
        if (enableAuto != prefs.autoVadEnabled) {
            prefs.autoVadEnabled = enableAuto
        }
        _uiState.update { it.copy(autoVadProfile = profile, autoVadEnabled = enableAuto) }
    }

    fun setOverlayHistoryLines(lines: Int) {
        val clamped = lines.coerceIn(0, 2)
        prefs.overlayHistoryLines = clamped
        _uiState.update { it.copy(overlayHistoryLines = clamped) }
    }

    fun applySmartAutoConfig() {
        val msg = hub.applySmartAutoConfig()
        _uiState.update {
            it.copy(
                selectedVariant = prefs.selectedModelVariant,
                asrExecutionMode = prefs.asrExecutionMode,
                numThreads = prefs.numThreads,
                translatorBackend = prefs.translatorBackend,
                autoTranslate = prefs.autoTranslate,
                autoVadEnabled = prefs.autoVadEnabled,
                autoVadProfile = prefs.autoVadProfile,
                liveInterimEnabled = prefs.liveInterimEnabled,
                overlayHistoryLines = prefs.overlayHistoryLines,
                statusMessage = msg
            )
        }
    }

    fun buildLiveTxtExportContent(): Pair<String, String> {
        val live = hub.liveOverlayState.value
        val segs = if (live.recentLines.isNotEmpty()) {
            live.recentLines.reversed().mapIndexed { idx, line ->
                com.cohere.transcribe.core.TimedTranscriptSegment(
                    index = idx + 1,
                    startMs = idx * 3_000L,
                    endMs = idx * 3_000L + 2_800L,
                    originalText = line.originalText,
                    translatedText = line.translatedText
                )
            }
        } else if (live.latestOriginal.isNotBlank() || live.latestTranslated.isNotBlank()) {
            listOf(
                com.cohere.transcribe.core.TimedTranscriptSegment(
                    index = 1,
                    startMs = 0L,
                    endMs = 3_000L,
                    originalText = live.latestOriginal,
                    translatedText = live.latestTranslated
                )
            )
        } else {
            emptyList()
        }
        val content = com.cohere.transcribe.core.SubtitleExporter.export(
            segs,
            com.cohere.transcribe.core.SubtitleExportFormat.TXT,
            com.cohere.transcribe.core.SubtitleTrackMode.BILINGUAL
        )
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        return "cohere-live-$stamp.txt" to content
    }

    fun setVadThreshold(value: Float) {
        val clamped = value.coerceIn(0.25f, 0.75f)
        prefs.vadThreshold = clamped
        _uiState.update { it.copy(vadThreshold = clamped) }
    }

    fun setVadHangoverMs(ms: Int) {
        val clamped = ms.coerceIn(180, 1_000)
        prefs.vadHangoverMs = clamped
        _uiState.update { it.copy(vadHangoverMs = clamped) }
    }

    fun setVadHardSplitMs(ms: Int) {
        val clamped = ms.coerceIn(2_500, 9_000)
        prefs.vadHardSplitMs = clamped
        _uiState.update { it.copy(vadHardSplitMs = clamped) }
    }

    fun setLiveInterimEnabled(enabled: Boolean) {
        prefs.liveInterimEnabled = enabled
        _uiState.update { it.copy(liveInterimEnabled = enabled) }
    }

    fun setStickyAutoLanguageEnabled(enabled: Boolean) {
        prefs.enableStickyAutoLanguage = enabled
        if (!enabled) {
            micStickyTracker.reset()
            hub.updateLiveOverlayState { it.copy(stickyAutoLangCode = "") }
        }
        _uiState.update {
            it.copy(
                enableStickyAutoLanguage = enabled,
                stickyMicAutoLangCode = if (enabled) it.stickyMicAutoLangCode else ""
            )
        }
    }

    fun setRepetitionGuardEnabled(enabled: Boolean) {
        prefs.enableRepetitionGuard = enabled
        _uiState.update { it.copy(enableRepetitionGuard = enabled) }
    }

    fun setTranscriptSanitizerEnabled(enabled: Boolean) {
        prefs.enableTranscriptSanitizer = enabled
        _uiState.update { it.copy(enableTranscriptSanitizer = enabled) }
    }

    fun setStrictVadFilterEnabled(enabled: Boolean) {
        prefs.enableStrictVadFilter = enabled
        _uiState.update { it.copy(enableStrictVadFilter = enabled) }
    }

    fun setCpuAllowSpinning(enabled: Boolean) {
        prefs.cpuAllowSpinning = enabled
        _uiState.update { it.copy(cpuAllowSpinning = enabled) }
        val active = _uiState.value.activeLoadedVariant
        if (active != null && !_uiState.value.isTranscribing) {
            loadModel(active)
        }
    }

    fun applyLatencyPreset(preset: LatencyPreset) {
        prefs.vadHangoverMs = preset.hangoverMs
        prefs.vadHardSplitMs = preset.hardSplitMs
        prefs.liveInterimEnabled = preset.enableInterim
        _uiState.update {
            it.copy(
                vadHangoverMs = preset.hangoverMs,
                vadHardSplitMs = preset.hardSplitMs,
                liveInterimEnabled = preset.enableInterim,
                statusMessage = "已套用「${preset.labelZh}」預設參數"
            )
        }
    }

    fun disableAllAntiRewriteFilters() {
        prefs.enableStickyAutoLanguage = false
        prefs.enableRepetitionGuard = false
        prefs.enableTranscriptSanitizer = false
        prefs.enableStrictVadFilter = false
        prefs.liveInterimEnabled = true
        micStickyTracker.reset()
        hub.updateLiveOverlayState { it.copy(stickyAutoLangCode = "") }
        _uiState.update {
            it.copy(
                enableStickyAutoLanguage = false,
                enableRepetitionGuard = false,
                enableTranscriptSanitizer = false,
                enableStrictVadFilter = false,
                liveInterimEnabled = true,
                stickyMicAutoLangCode = "",
                statusMessage = "已關閉全部防誤判過濾並開啟即時預覽"
            )
        }
    }

    fun setExecutionProvider(mode: ExecutionProviderMode) {
        prefs.executionProvider = mode
        _uiState.update { it.copy(executionProvider = mode) }
        val active = _uiState.value.activeLoadedVariant
        if (active != null && !_uiState.value.isTranscribing) {
            loadModel(active)
        }
    }

    fun setNumThreads(threads: Int) {
        val clamped = threads.coerceIn(1, 8)
        prefs.numThreads = clamped
        _uiState.update { it.copy(numThreads = clamped) }
    }

    fun applyThreadReload() {
        val active = _uiState.value.activeLoadedVariant
        if (active != null && !_uiState.value.isTranscribing) {
            loadModel(active)
        }
        val activeQwen = _uiState.value.activeLoadedQwenVariant
        if (activeQwen != null && !_uiState.value.isLoadingQwenModel) {
            loadQwenModel(activeQwen)
        }
    }

    fun downloadQwenModel(variant: QwenLlmModelVariant) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "正在下載 ${variant.displayNameZh}...", errorBanner = null) }
            val result = qwenDownloadManager.downloadVariant(variant)
            refreshDownloadedState()
            result.onSuccess {
                _uiState.update { it.copy(statusMessage = "${variant.displayNameZh} 下載完成，正在自動載入...") }
                loadQwenModel(variant)
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _uiState.update {
                        it.copy(
                            statusMessage = "${variant.shortBadgeZh} 模型下載失敗",
                            errorBanner = err.message ?: "${variant.shortBadgeZh} 模型下載失敗"
                        )
                    }
                } else {
                    _uiState.update { it.copy(statusMessage = "下載已暫停，可隨時續傳") }
                }
            }
        }
    }

    fun cancelQwenDownload(variant: QwenLlmModelVariant) {
        qwenDownloadManager.cancelDownload(variant)
    }

    fun loadQwenModel(variant: QwenLlmModelVariant) {
        if (_uiState.value.isLoadingQwenModel) return
        val threads = _uiState.value.numThreads
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedQwenVariant = variant,
                    qwenTestResult = null,
                    errorBanner = null,
                    statusMessage = "正在載入 ${variant.shortBadgeZh}（${threads}T CPU）..."
                )
            }
            val result = hub.loadQwenModel(variant, threads)
            result.onSuccess { notice ->
                _uiState.update {
                    it.copy(
                        statusMessage = notice ?: "已載入本機翻譯模型：${variant.shortBadgeZh}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        errorBanner = "${variant.shortBadgeZh} 載入失敗：${err.message}",
                        statusMessage = "${variant.shortBadgeZh} 載入失敗"
                    )
                }
            }
        }
    }

    fun unloadQwenModel() {
        viewModelScope.launch {
            hub.unloadQwenModel()
            _uiState.update {
                it.copy(
                    qwenTestResult = null,
                    statusMessage = "已卸載本機 LLM 模型並釋放記憶體"
                )
            }
        }
    }

    fun deleteQwenModel(variant: QwenLlmModelVariant) {
        viewModelScope.launch {
            if (_uiState.value.activeLoadedQwenVariant == variant) {
                hub.unloadQwenModel()
            }
            withContext(Dispatchers.IO) {
                qwenDownloadManager.deleteVariant(variant)
            }
            refreshDownloadedState()
            _uiState.update {
                it.copy(
                    qwenTestResult = null,
                    statusMessage = "已刪除 ${variant.displayNameZh}"
                )
            }
        }
    }

    fun importLocalQwenGguf(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "正在驗證並匯入本地 GGUF 模型...", errorBanner = null) }
            val result = qwenDownloadManager.importLocalGguf(uri)
            refreshDownloadedState()
            result.onSuccess {
                _uiState.update { it.copy(statusMessage = "GGUF 匯入完成，正在載入...") }
                loadQwenModel(QwenLlmModelVariant.CUSTOM_GGUF)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        statusMessage = "GGUF 匯入失敗",
                        errorBanner = err.message ?: "無法匯入所選 GGUF 檔案"
                    )
                }
            }
        }
    }

    fun testQwenTranslation() {
        val active = hub.qwenSnapshot.value.activeVariant
        if (!hub.qwenTranslator.isLoaded || active == null) {
            _uiState.update { it.copy(qwenTestResult = "✗ 請先下載並載入任一款本機 LLM 模型") }
            return
        }
        val state = _uiState.value
        val sampleSrc = if (state.targetLanguage == TargetLanguage.EN) CohereLanguage.ZH else CohereLanguage.EN
        val sampleText = if (state.targetLanguage == TargetLanguage.EN) {
            "今天天氣很好，本機即時字幕翻譯測試成功。"
        } else {
            "The president says he's not so"
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingQwen = true, qwenTestResult = "${active.shortBadgeZh} 翻譯測試中...") }
            val t0 = System.nanoTime()
            try {
                val out = hub.qwenTranslator.translate(
                    text = sampleText,
                    sourceHint = sampleSrc,
                    targetLanguage = state.targetLanguage,
                    isInterim = false
                )
                val finalText = if (state.targetLanguage == TargetLanguage.ZH_TW && state.convertChineseToTraditional) {
                    hub.openCcHelper.toTraditionalChinese(out.translatedText)
                } else {
                    out.translatedText
                }
                val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                _uiState.update {
                    it.copy(
                        isTestingQwen = false,
                        qwenTestResult = "✓ 測試成功 (${LatencyFormatter.formatMs(ms)} • ${out.usedBackendLabel})：$finalText"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isTestingQwen = false,
                        qwenTestResult = "✗ 測試失敗：${e.message}"
                    )
                }
            }
        }
    }

    fun refreshBergamotPairs() {
        viewModelScope.launch {
            val pairs = hub.bergamotTranslator.refreshInstalledPairs()
            _uiState.update { it.copy(installedBergamotPairs = pairs) }
        }
    }

    fun downloadBergamotPair(source: String, target: String) {
        val label = com.cohere.transcribe.translator.translate.BergamotLanguageRouter.displayLabel(source, target)
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "正在下載 MarianMT / Bergamot ($label)...", errorBanner = null) }
            val result = hub.bergamotTranslator.downloadPair(source, target)
            result.onSuccess {
                _uiState.update { it.copy(statusMessage = "MarianMT / Bergamot ($label) 已就緒") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        statusMessage = "Bergamot 模型下載失敗",
                        errorBanner = err.message ?: "Bergamot 模型下載失敗"
                    )
                }
            }
        }
    }

    fun deleteBergamotPair(source: String, target: String) {
        viewModelScope.launch {
            val ok = hub.bergamotTranslator.deletePair(source, target)
            if (ok) {
                _uiState.update { it.copy(statusMessage = "已移除 Bergamot 語言包：$source → $target") }
            }
        }
    }

    fun testBergamotTranslation() {
        val state = _uiState.value
        val sampleSrc = if (state.targetLanguage == TargetLanguage.EN) CohereLanguage.ZH else CohereLanguage.EN
        val detectedCode = if (sampleSrc == CohereLanguage.ZH) {
            if ("zh-Hant->en" in state.installedBergamotPairs) "zh-Hant" else "zh-Hans"
        } else {
            "en"
        }
        val sampleText = if (state.targetLanguage == TargetLanguage.EN) {
            "今天天氣很好，MarianMT 離線翻譯測試成功。"
        } else {
            "The president says he's not so"
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingBergamot = true, bergamotTestResult = "MarianMT / Bergamot 測試中（首次可能需下載語言包）...") }
            val t0 = System.nanoTime()
            try {
                val out = hub.bergamotTranslator.translate(
                    text = sampleText,
                    sourceHint = sampleSrc,
                    targetLanguage = state.targetLanguage,
                    detectedCode = detectedCode,
                    detectedConfidence = 1.0f,
                    allowDownload = true,
                    convertTraditional = state.convertChineseToTraditional,
                    toTraditionalFn = hub.openCcHelper::toTraditionalChinese
                )
                val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                _uiState.update {
                    it.copy(
                        isTestingBergamot = false,
                        bergamotTestResult = "✓ 測試成功 (${LatencyFormatter.formatMs(ms)} • ${out.usedBackendLabel})：${out.translatedText}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isTestingBergamot = false,
                        bergamotTestResult = "✗ 測試失敗：${e.message}"
                    )
                }
            }
        }
    }

    fun setTranslatorBackend(backend: TranslatorBackend) {
        prefs.translatorBackend = backend
        _uiState.update { it.copy(translatorBackend = backend) }
    }

    fun updateApiConfig(endpoint: String, apiKey: String, model: String) {
        prefs.apiEndpoint = endpoint
        prefs.apiKey = apiKey
        prefs.apiModel = model
        _uiState.update {
            it.copy(
                apiEndpoint = endpoint,
                apiKey = apiKey,
                apiModel = model
            )
        }
    }

    fun setActiveInputMode(mode: InputMode) {
        if (_uiState.value.activeInputMode == mode) return
        if (mode != InputMode.MICROPHONE && _uiState.value.isRecording) {
            stopRecording()
        }
        _uiState.update { it.copy(activeInputMode = mode, errorBanner = null) }
    }

    fun resetLatencyStats() {
        hub.resetLatencyStats()
        _uiState.update {
            it.copy(
                liveElapsedLatencyMs = 0L,
                liveFirstTokenLatencyMs = 0L,
                liveChunkProgress = null,
                statusMessage = "已重設三模式延遲統計數據"
            )
        }
    }

    fun reportUiError(message: String) {
        _uiState.update { it.copy(errorBanner = message) }
    }

    fun downloadModel(variant: CohereModelVariant) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "正在下載 ${variant.displayNameZh}...", errorBanner = null) }
            val result = downloadManager.downloadVariant(variant)
            refreshDownloadedState()
            result.onSuccess {
                _uiState.update { it.copy(statusMessage = "${variant.displayNameZh} 下載完成，準備載入...") }
                loadModel(variant)
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _uiState.update {
                        it.copy(
                            statusMessage = "模型下載失敗",
                            errorBanner = err.message ?: "模型下載失敗"
                        )
                    }
                } else {
                    _uiState.update { it.copy(statusMessage = "下載已暫停，可隨時續傳") }
                }
            }
        }
    }

    fun cancelDownload(variant: CohereModelVariant) {
        downloadManager.cancelDownload(variant)
    }

    fun deleteModel(variant: CohereModelVariant) {
        viewModelScope.launch {
            if (_uiState.value.activeLoadedVariant == variant) {
                cancelInferenceFlag.set(true)
                inferenceJob?.cancel()
                hub.unloadModel()
            }
            withContext(Dispatchers.IO) {
                downloadManager.deleteVariant(variant)
            }
            refreshDownloadedState()
            _uiState.update { it.copy(statusMessage = "已刪除 ${variant.displayNameZh}") }
        }
    }

    fun importLocalFolder(treeUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "正在匯入本地模型資料夾...", errorBanner = null) }
            val result = downloadManager.importLocalFolder(treeUri)
            refreshDownloadedState()
            result.onSuccess {
                _uiState.update { it.copy(statusMessage = "本地模型匯入完成，正在載入...") }
                loadModel(CohereModelVariant.CUSTOM_LOCAL)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        statusMessage = "匯入失敗",
                        errorBanner = err.message ?: "無法匯入所選資料夾"
                    )
                }
            }
        }
    }

    fun loadModel(variant: CohereModelVariant) {
        if (_uiState.value.isLoadingModel) return
        if (_uiState.value.isRecording) stopRecording()
        cancelInferenceFlag.set(true)
        inferenceJob?.cancel()

        val epMode = _uiState.value.executionProvider
        val threads = _uiState.value.numThreads

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedVariant = variant,
                    errorBanner = null,
                    statusMessage = "正在載入 ${variant.displayNameZh}（${epMode.displayNameZh} / ${threads}T）..."
                )
            }
            val result = hub.loadModel(variant, epMode, threads)
            result.onSuccess { (newEngine, notice) ->
                _uiState.update {
                    it.copy(
                        statusMessage = notice ?: "已就緒：${variant.displayNameZh} • ${newEngine.metadata.providerLabel}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        errorBanner = "模型載入失敗：${err.message}",
                        statusMessage = "模型載入失敗"
                    )
                }
            }
        }
    }

    private fun startLatencyTicker(startNs: Long) {
        latencyTickerJob?.cancel()
        latencyTickerJob = viewModelScope.launch {
            while (isActive) {
                val elapsedMs = max(0L, (System.nanoTime() - startNs) / 1_000_000L)
                _uiState.update { it.copy(liveElapsedLatencyMs = elapsedMs) }
                delay(100L)
            }
        }
    }

    private fun stopLatencyTicker() {
        latencyTickerJob?.cancel()
        latencyTickerJob = null
    }

    fun toggleRecording() {
        if (_uiState.value.isRecording) {
            stopRecording()
        } else {
            startRecording()
        }
    }

    private fun startRecording() {
        if (hub.engine == null) {
            _uiState.update { it.copy(errorBanner = "請先在「模型與效能」下載並載入 Cohere Transcribe 2.0 模型") }
            return
        }
        cancelRecordingJobs()
        cancelInferenceFlag.set(false)
        _uiState.update { it.copy(activeInputMode = InputMode.MICROPHONE) }

        if (_uiState.value.continuousVadMode) {
            startContinuousVadRecording()
        } else {
            startSingleUtteranceRecording()
        }
    }

    private fun startSingleUtteranceRecording() {
        _uiState.update {
            it.copy(
                isRecording = true,
                recordingDurationSec = 0.0,
                currentTranscript = "",
                currentTranslation = "",
                inAppVadProb = 0f,
                inAppVadSpeaking = false,
                liveElapsedLatencyMs = 0L,
                liveFirstTokenLatencyMs = 0L,
                liveChunkProgress = null,
                errorBanner = null,
                statusMessage = "正在錄音中...說完請點擊停止"
            )
        }
        recordJob = viewModelScope.launch {
            try {
                val samples = recorder.recordSingleUtterance(
                    onAmplitude = { amp -> _uiState.update { it.copy(liveAmplitude = amp) } },
                    onDurationSec = { dur -> _uiState.update { it.copy(recordingDurationSec = dur) } }
                )
                val readyNs = System.nanoTime()
                _uiState.update { it.copy(isRecording = false, liveAmplitude = 0f) }
                if (samples.size < 3_200) {
                    _uiState.update { it.copy(statusMessage = "錄音時間過短，請再試一次") }
                    return@launch
                }
                transcribeAndTranslate(
                    samples = samples,
                    appendToExisting = false,
                    inputMode = InputMode.MICROPHONE,
                    sourceLabel = "單次麥克風收音",
                    pipelineStartNs = readyNs,
                    decodeOrQueueLatencyMs = 0L
                )
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isRecording = false, liveAmplitude = 0f) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRecording = false,
                        liveAmplitude = 0f,
                        errorBanner = e.message ?: "錄音失敗",
                        statusMessage = "錄音發生錯誤"
                    )
                }
            }
        }
    }

    private fun startContinuousVadRecording() {
        val finalChannel = Channel<Pair<SegmenterEvent.FinalSegment, Long>>(
            capacity = 2,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        val signal = Channel<Unit>(capacity = Channel.CONFLATED)
        pendingMicInterim.set(null)
        micStickyTracker.reset()
        vadFinalChannel = finalChannel
        vadSignal = signal

        _uiState.update {
            it.copy(
                isRecording = true,
                currentTranscript = "",
                currentTranslation = "",
                stickyMicAutoLangCode = "",
                inAppVadProb = 0f,
                inAppVadSpeaking = false,
                liveElapsedLatencyMs = 0L,
                liveFirstTokenLatencyMs = 0L,
                liveChunkProgress = null,
                errorBanner = null,
                statusMessage = "啟動 Silero VAD v5 連續對話監聽中..."
            )
        }

        vadConsumerJob = viewModelScope.launch {
            while (isActive) {
                val finalItem = finalChannel.tryReceive().getOrNull()
                if (finalItem != null) {
                    val (segment, readyNs) = finalItem
                    val queueWaitMs = max(0L, (System.nanoTime() - readyNs) / 1_000_000L)
                    transcribeAndTranslate(
                        samples = segment.samples,
                        appendToExisting = true,
                        inputMode = InputMode.MICROPHONE,
                        sourceLabel = "Silero VAD 連續收音 (${segment.reason})",
                        pipelineStartNs = readyNs,
                        decodeOrQueueLatencyMs = queueWaitMs
                    )
                    continue
                }
                val interim = pendingMicInterim.getAndSet(null)
                if (interim != null && _uiState.value.isRecording && _uiState.value.liveInterimEnabled) {
                    runMicInterimPreview(interim)
                    continue
                }
                val res = signal.receiveCatching()
                if (res.isClosed) break
            }
        }

        recordJob = viewModelScope.launch {
            val initChant = hub.prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
            val silero = hub.openSileroVadOrNull()
            val fireRed = if (initChant) hub.openFireRedVadOrNull() else null
            val dualVad = AppEngineHub.DualVadHandle(hub, silero, fireRed)
            inAppDualVad = dualVad
            val (segmenter, vadName) = hub.createDualSegmenter(dualVad)
            _uiState.update {
                it.copy(
                    inAppVadBackendName = vadName,
                    statusMessage = "連續對話監聽中（$vadName）..."
                )
            }
            try {
                recorder.recordContinuousWithSegmenter(
                    segmenter = segmenter,
                    onAmplitude = { amp -> _uiState.update { it.copy(liveAmplitude = amp) } },
                    onVadState = { prob, speaking ->
                        segmenter.config = hub.currentVadConfig()
                        val tel = segmenter.autoVadTelemetry()
                        val lang = hub.uiLanguage.value.resolve()
                        val autoStatus = if (tel.enabled) {
                            val noiseLabel = when (tel.noiseLevel) {
                                com.cohere.transcribe.core.AutoVadNoiseLevel.QUIET -> pickText(lang, "安靜", "Quiet", "静か", "조용함", "安静")
                                com.cohere.transcribe.core.AutoVadNoiseLevel.MODERATE -> pickText(lang, "中等", "Moderate", "標準", "보통", "中等")
                                com.cohere.transcribe.core.AutoVadNoiseLevel.BGM_NOISY -> pickText(lang, "BGM/吵雜", "BGM/Noisy", "BGM/騒音", "BGM/소음", "BGM/嘈杂")
                            }
                            val paceLabel = when (tel.speechPace) {
                                com.cohere.transcribe.core.AutoVadPace.FAST -> pickText(lang, "快語速", "Fast", "早口", "빠름", "快语速")
                                com.cohere.transcribe.core.AutoVadPace.NORMAL -> pickText(lang, "一般語速", "Normal", "標準速度", "보통 속도", "一般语速")
                                com.cohere.transcribe.core.AutoVadPace.DELIBERATE -> pickText(lang, "慢語速", "Slow", "ゆっくり", "느림", "慢语速")
                            }
                            val thText = String.format(Locale.US, "%.2f", tel.effectiveStartThreshold)
                            pickText(
                                lang,
                                "自動 VAD • $noiseLabel • $paceLabel • 閾值 $thText • ${tel.effectiveHangoverMs}ms",
                                "Auto-VAD • $noiseLabel • $paceLabel • th $thText • ${tel.effectiveHangoverMs}ms",
                                "自動 VAD • $noiseLabel • $paceLabel • 閾値 $thText • ${tel.effectiveHangoverMs}ms",
                                "자동 VAD • $noiseLabel • $paceLabel • 임계 $thText • ${tel.effectiveHangoverMs}ms",
                                "自动 VAD • $noiseLabel • $paceLabel • 阈值 $thText • ${tel.effectiveHangoverMs}ms"
                            )
                        } else {
                            ""
                        }
                        _uiState.update {
                            it.copy(
                                inAppVadProb = prob,
                                inAppVadSpeaking = speaking,
                                autoVadStatus = autoStatus
                            )
                        }
                    },
                    onSegmenterEvent = { ev ->
                        when (ev) {
                            is SegmenterEvent.InterimSnapshot -> {
                                pendingMicInterim.set(ev)
                                signal.trySend(Unit)
                            }
                            is SegmenterEvent.FinalSegment -> {
                                pendingMicInterim.set(null)
                                finalChannel.trySend(ev to System.nanoTime())
                                signal.trySend(Unit)
                            }
                        }
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorBanner = e.message ?: "連續錄音發生錯誤",
                        statusMessage = "連續對話已停止"
                    )
                }
            } finally {
                finalChannel.close()
                signal.close()
                runCatching { dualVad.close() }
                if (inAppDualVad === dualVad) inAppDualVad = null
                micStickyTracker.reset()
                _uiState.update {
                    it.copy(
                        isRecording = false,
                        liveAmplitude = 0f,
                        inAppVadProb = 0f,
                        inAppVadSpeaking = false,
                        autoVadStatus = "",
                        stickyMicAutoLangCode = ""
                    )
                }
            }
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun runMicInterimPreview(snapshot: SegmenterEvent.InterimSnapshot) {
        val state = _uiState.value
        val effectiveLang = if (state.enableStickyAutoLanguage) {
            micStickyTracker.effectiveLanguage(state.sourceLanguage)
        } else {
            state.sourceLanguage
        }
        val result = hub.transcribeOnly(
            samples = snapshot.samples,
            sourceLanguage = effectiveLang,
            transcriptMode = state.transcriptMode,
            convertTraditional = state.convertChineseToTraditional,
            isCancelled = { cancelInferenceFlag.get() || vadFinalChannel?.isEmpty == false }
        ) ?: return
        if (result.displayTranscript.isNotBlank()) {
            _uiState.update { it.copy(statusMessage = "即時偵測：${result.displayTranscript}") }
        }
    }

    private fun cancelRecordingJobs() {
        recorder.stop()
        pendingMicInterim.set(null)
        micStickyTracker.reset()
        vadFinalChannel?.close()
        vadSignal?.close()
        vadFinalChannel = null
        vadSignal = null
        recordJob?.cancel()
        vadConsumerJob?.cancel()
        recordJob = null
        vadConsumerJob = null
        runCatching { inAppDualVad?.close() }
        inAppDualVad = null
    }

    fun stopRecording() {
        recorder.stop()
        pendingMicInterim.set(null)
        micStickyTracker.reset()
        vadSignal?.close()
        vadConsumerJob?.cancel()
        vadConsumerJob = null
        _uiState.update {
            it.copy(
                isRecording = false,
                liveAmplitude = 0f,
                inAppVadProb = 0f,
                inAppVadSpeaking = false,
                stickyMicAutoLangCode = ""
            )
        }
    }

    fun cancelInference() {
        cancelInferenceFlag.set(true)
        inferenceJob?.cancel()
        stopLatencyTicker()
        _uiState.update {
            it.copy(
                isDecodingMedia = false,
                isTranscribing = false,
                isTranslating = false,
                liveChunkProgress = null,
                statusMessage = "已取消辨識"
            )
        }
    }

    fun importMediaFile(uri: Uri) {
        if (hub.engine == null && hub.senseVoiceEngine == null) {
            _uiState.update { it.copy(errorBanner = "請先下載並載入 Cohere Transcribe 2.0 或 SenseVoice-Small 模型") }
            return
        }
        if (_uiState.value.isRecording) stopRecording()
        cancelInferenceFlag.set(false)
        inferenceJob?.cancel()

        val pipelineStartNs = System.nanoTime()
        inferenceJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeInputMode = InputMode.MEDIA_FILE,
                    isDecodingMedia = true,
                    isTranscribing = false,
                    isTranslating = false,
                    activeMediaFileName = "讀取中...",
                    mediaSegments = emptyList(),
                    mediaSourceFileStem = "",
                    liveElapsedLatencyMs = 0L,
                    liveFirstTokenLatencyMs = 0L,
                    liveChunkProgress = null,
                    currentTranscript = "",
                    currentTranslation = "",
                    errorBanner = null,
                    statusMessage = "正在解碼影片／音檔音軌..."
                )
            }
            startLatencyTicker(pipelineStartNs)
            try {
                val decoded = AndroidMediaAudioDecoder.decodeUriWithMetrics(appContext, uri)
                val kindLabel = if (decoded.isVideo) "影片" else "音檔"
                val stem = decoded.displayName.substringBeforeLast('.').ifBlank { "cohere-subtitles" }
                _uiState.update {
                    it.copy(
                        isDecodingMedia = false,
                        isTranscribing = true,
                        activeMediaFileName = "${decoded.displayName} ($kindLabel)",
                        mediaSourceFileStem = stem,
                        statusMessage = "正在進行 VAD 分段辨識與時間軸字幕產生..."
                    )
                }
                if (decoded.samples.isEmpty()) {
                    stopLatencyTicker()
                    _uiState.update { it.copy(isTranscribing = false, errorBanner = "媒體檔案音軌為空") }
                    return@launch
                }
                val state = _uiState.value
                val timed = hub.transcribeMediaSamplesTimed(
                    samples = decoded.samples,
                    sourceLanguage = state.sourceLanguage,
                    translationSourceLanguage = state.sourceLanguage,
                    targetLanguage = state.targetLanguage,
                    transcriptMode = state.transcriptMode,
                    autoTranslate = state.autoTranslate,
                    convertTraditional = state.convertChineseToTraditional,
                    onSegmentReady = { _, allSegs ->
                        _uiState.update { cur ->
                            cur.copy(
                                mediaSegments = allSegs,
                                currentTranscript = allSegs.joinToString("\n") { it.originalText },
                                currentTranslation = allSegs.mapNotNull { it.translatedText.takeIf(String::isNotBlank) }.joinToString("\n")
                            )
                        }
                    },
                    onChunkProgress = { completed, total ->
                        _uiState.update { it.copy(liveChunkProgress = completed to total) }
                    },
                    isCancelled = { cancelInferenceFlag.get() }
                )
                stopLatencyTicker()
                if (timed == null) {
                    _uiState.update { it.copy(isTranscribing = false, errorBanner = "尚未載入語音模型") }
                    return@launch
                }
                val totalLatencyMs = max(1L, (System.nanoTime() - pipelineStartNs) / 1_000_000L)
                if (timed.fullTranscript.isNotBlank()) {
                    val measurement = LatencyMeasurement(
                        inputMode = InputMode.MEDIA_FILE,
                        sourceLabel = "${decoded.displayName} ($kindLabel)",
                        audioDurationSec = timed.audioDurationSec,
                        captureOrDecodeLatencyMs = decoded.decodeLatencyMs,
                        featureLatencyMs = 0L,
                        encoderLatencyMs = 0L,
                        firstTokenLatencyMs = 0L,
                        asrLatencyMs = timed.asrLatencyMs,
                        translateLatencyMs = timed.translateLatencyMs,
                        totalLatencyMs = totalLatencyMs,
                        rtf = timed.rtf,
                        chunkCount = timed.segments.size,
                        tokenCount = timed.fullTranscript.length
                    )
                    val historyItem = HistoryItem(
                        sourceLangCode = timed.detectedSourceCode,
                        targetLangCode = state.targetLanguage.code,
                        transcriptText = timed.fullTranscript,
                        translatedText = timed.fullTranslation,
                        audioDurationSec = timed.audioDurationSec,
                        inferenceTimeMs = timed.asrLatencyMs,
                        rtf = timed.rtf,
                        backendLabel = timed.backendLabel,
                        inputModeId = InputMode.MEDIA_FILE.id,
                        sourceLabel = "${decoded.displayName} ($kindLabel)",
                        decodeLatencyMs = decoded.decodeLatencyMs,
                        firstTokenLatencyMs = 0L,
                        translateLatencyMs = timed.translateLatencyMs,
                        totalLatencyMs = totalLatencyMs
                    )
                    hub.appendHistoryAndRecordStats(historyItem, measurement)
                }
                _uiState.update { cur ->
                    cur.copy(
                        isDecodingMedia = false,
                        isTranscribing = false,
                        isTranslating = false,
                        mediaSegments = timed.segments,
                        currentTranscript = timed.fullTranscript,
                        currentTranslation = timed.fullTranslation,
                        lastDetectedSourceCode = timed.detectedSourceCode,
                        lastAudioDurationSec = timed.audioDurationSec,
                        lastInferenceTimeMs = timed.asrLatencyMs,
                        lastRtf = timed.rtf,
                        lastBackendLabel = timed.backendLabel,
                        liveElapsedLatencyMs = totalLatencyMs,
                        liveChunkProgress = null,
                        statusMessage = if (timed.segments.isEmpty()) {
                            "未偵測到有效語音（已自動防止幻覺）"
                        } else {
                            "影音檔完成（${timed.segments.size} 段字幕）• 總延遲 ${LatencyFormatter.formatMs(totalLatencyMs)} • RTF ${LatencyFormatter.formatRtf(timed.rtf)}"
                        }
                    )
                }
            } catch (ce: CancellationException) {
                stopLatencyTicker()
                _uiState.update {
                    it.copy(
                        isDecodingMedia = false,
                        isTranscribing = false,
                        isTranslating = false,
                        liveChunkProgress = null
                    )
                }
                throw ce
            } catch (e: Exception) {
                stopLatencyTicker()
                _uiState.update {
                    it.copy(
                        isDecodingMedia = false,
                        isTranscribing = false,
                        isTranslating = false,
                        liveChunkProgress = null,
                        errorBanner = "媒體解碼失敗：${e.message}",
                        statusMessage = "匯入影片／音檔失敗"
                    )
                }
            }
        }
    }

    private suspend fun transcribeAndTranslate(
        samples: FloatArray,
        appendToExisting: Boolean,
        inputMode: InputMode,
        sourceLabel: String,
        pipelineStartNs: Long,
        decodeOrQueueLatencyMs: Long
    ) {
        if (hub.engine == null) {
            stopLatencyTicker()
            _uiState.update { it.copy(isTranscribing = false, errorBanner = "尚未載入語音模型") }
            return
        }
        val state = _uiState.value
        val existingTranscript = if (appendToExisting) state.currentTranscript else ""
        val existingTranslation = if (appendToExisting) state.currentTranslation else ""
        val effectiveSource = if (appendToExisting && inputMode == InputMode.MICROPHONE && state.enableStickyAutoLanguage) {
            micStickyTracker.effectiveLanguage(state.sourceLanguage)
        } else {
            state.sourceLanguage
        }
        cancelInferenceFlag.set(false)

        if (latencyTickerJob?.isActive != true) {
            startLatencyTicker(pipelineStartNs)
        }
        _uiState.update {
            it.copy(
                isTranscribing = true,
                liveFirstTokenLatencyMs = 0L,
                liveChunkProgress = null,
                statusMessage = "Cohere Transcribe 2.0 辨識中..."
            )
        }

        val pipelineResult = try {
            hub.transcribeAndTranslateDirect(
                samples = samples,
                sourceLanguage = effectiveSource,
                translationSourceLanguage = state.sourceLanguage,
                targetLanguage = state.targetLanguage,
                transcriptMode = state.transcriptMode,
                autoTranslate = state.autoTranslate,
                convertTraditional = state.convertChineseToTraditional,
                onPartialText = { partial ->
                    val formatted = hub.formatForDisplay(partial, effectiveSource)
                    val combined = if (existingTranscript.isNotBlank()) {
                        "$existingTranscript\n$formatted"
                    } else {
                        formatted
                    }
                    _uiState.update { it.copy(currentTranscript = combined) }
                },
                onFirstToken = { ttftMs ->
                    val displayTtft = if (inputMode == InputMode.MEDIA_FILE) {
                        decodeOrQueueLatencyMs + ttftMs
                    } else {
                        ttftMs
                    }
                    _uiState.update { it.copy(liveFirstTokenLatencyMs = displayTtft) }
                },
                onChunkProgress = { completed, total ->
                    _uiState.update { it.copy(liveChunkProgress = completed to total) }
                },
                onTranslateStatus = { msg ->
                    _uiState.update { it.copy(isTranscribing = false, isTranslating = true, statusMessage = msg) }
                },
                onPartialTranslation = { partial ->
                    if (!cancelInferenceFlag.get() && partial.isNotBlank()) {
                        val combined = if (existingTranslation.isNotBlank()) {
                            "$existingTranslation\n$partial"
                        } else {
                            partial
                        }
                        _uiState.update {
                            it.copy(
                                isTranscribing = false,
                                isTranslating = true,
                                currentTranslation = combined
                            )
                        }
                    }
                },
                isCancelled = { cancelInferenceFlag.get() }
            )
        } catch (ce: CancellationException) {
            stopLatencyTicker()
            _uiState.update {
                it.copy(
                    isTranscribing = false,
                    isTranslating = false,
                    liveChunkProgress = null
                )
            }
            throw ce
        } catch (t: Throwable) {
            stopLatencyTicker()
            _uiState.update {
                it.copy(
                    isTranscribing = false,
                    isTranslating = false,
                    liveChunkProgress = null,
                    errorBanner = "辨識失敗：${t.message}",
                    statusMessage = "辨識發生錯誤"
                )
            }
            return
        } ?: run {
            stopLatencyTicker()
            _uiState.update { it.copy(isTranscribing = false, errorBanner = "尚未載入語音模型") }
            return
        }

        val asrResult = pipelineResult.asrResult
        if (pipelineResult.displayTranscript.isBlank()) {
            if (appendToExisting && inputMode == InputMode.MICROPHONE && state.enableStickyAutoLanguage) {
                micStickyTracker.onEmptyOrBlankResult()
            }
            stopLatencyTicker()
            _uiState.update {
                it.copy(
                    isTranscribing = false,
                    isTranslating = false,
                    liveChunkProgress = null,
                    stickyMicAutoLangCode = if (state.enableStickyAutoLanguage && state.sourceLanguage == CohereLanguage.AUTO) {
                        micStickyTracker.lockedLanguage?.code.orEmpty()
                    } else {
                        ""
                    },
                    statusMessage = if (appendToExisting) "偵測為靜音片段，持續監聽中..." else "未偵測到有效語音（已自動防止幻覺）"
                )
            }
            return
        }

        val lockedMicCode = if (appendToExisting && inputMode == InputMode.MICROPHONE && state.enableStickyAutoLanguage) {
            micStickyTracker.observe(
                configured = state.sourceLanguage,
                detectedCode = pipelineResult.detectedSourceCode,
                confidence = pipelineResult.detectedConfidence,
                textLength = pipelineResult.displayTranscript.length
            )?.code.orEmpty()
        } else {
            ""
        }

        val totalLatencyMs = max(1L, (System.nanoTime() - pipelineStartNs) / 1_000_000L)
        stopLatencyTicker()

        val mergedTranscript = if (existingTranscript.isNotBlank()) {
            "$existingTranscript\n${pipelineResult.displayTranscript}"
        } else {
            pipelineResult.displayTranscript
        }
        val mergedTranslation = when {
            pipelineResult.translatedText.isBlank() -> existingTranslation
            existingTranslation.isNotBlank() -> "$existingTranslation\n${pipelineResult.translatedText}"
            else -> pipelineResult.translatedText
        }

        val measurement = LatencyMeasurement(
            inputMode = inputMode,
            sourceLabel = sourceLabel,
            audioDurationSec = asrResult.audioDurationSec,
            captureOrDecodeLatencyMs = decodeOrQueueLatencyMs,
            featureLatencyMs = asrResult.featureTimeMs,
            encoderLatencyMs = asrResult.encoderTimeMs,
            firstTokenLatencyMs = asrResult.firstTokenLatencyMs,
            asrLatencyMs = asrResult.inferenceTimeMs,
            translateLatencyMs = pipelineResult.translateLatencyMs,
            totalLatencyMs = totalLatencyMs,
            rtf = asrResult.rtf,
            chunkCount = asrResult.chunkCount,
            tokenCount = asrResult.tokenCount
        )
        val historyItem = HistoryItem(
            sourceLangCode = pipelineResult.detectedSourceCode,
            targetLangCode = state.targetLanguage.code,
            transcriptText = pipelineResult.displayTranscript,
            translatedText = pipelineResult.translatedText,
            audioDurationSec = asrResult.audioDurationSec,
            inferenceTimeMs = asrResult.inferenceTimeMs,
            rtf = asrResult.rtf,
            backendLabel = pipelineResult.backendLabel,
            inputModeId = inputMode.id,
            sourceLabel = sourceLabel,
            decodeLatencyMs = decodeOrQueueLatencyMs,
            firstTokenLatencyMs = asrResult.firstTokenLatencyMs,
            translateLatencyMs = pipelineResult.translateLatencyMs,
            totalLatencyMs = totalLatencyMs
        )
        hub.appendHistoryAndRecordStats(historyItem, measurement)

        _uiState.update { current ->
            current.copy(
                isDecodingMedia = false,
                isTranscribing = false,
                isTranslating = false,
                liveElapsedLatencyMs = totalLatencyMs,
                liveFirstTokenLatencyMs = asrResult.firstTokenLatencyMs,
                liveChunkProgress = null,
                stickyMicAutoLangCode = if (state.sourceLanguage == CohereLanguage.AUTO) lockedMicCode else "",
                currentTranscript = mergedTranscript,
                currentTranslation = mergedTranslation,
                lastAudioDurationSec = asrResult.audioDurationSec,
                lastInferenceTimeMs = asrResult.inferenceTimeMs,
                lastRtf = asrResult.rtf,
                lastDetectedSourceCode = pipelineResult.detectedSourceCode,
                lastBackendLabel = pipelineResult.backendLabel,
                errorBanner = pipelineResult.translationError?.let { "翻譯失敗：$it" },
                statusMessage = if (appendToExisting && current.isRecording) {
                    "連續監聽中 • 上句延遲 ${LatencyFormatter.formatMs(totalLatencyMs)} • RTF ${LatencyFormatter.formatRtf(asrResult.rtf)}"
                } else {
                    "${inputMode.shortLabelZh}完成 • 總延遲 ${LatencyFormatter.formatMs(totalLatencyMs)} • RTF ${LatencyFormatter.formatRtf(asrResult.rtf)}"
                }
            )
        }
    }

    fun retranslateCurrent() {
        val text = _uiState.value.currentTranscript.trim()
        if (text.isEmpty()) return
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isTranslating = true, statusMessage = "重新翻譯中...", errorBanner = null) }
            try {
                val txOut = hub.translateText(
                    text = text,
                    sourceLanguage = state.sourceLanguage,
                    targetLanguage = state.targetLanguage,
                    bypassOnlineCooldown = true,
                    onStatus = { msg -> _uiState.update { it.copy(statusMessage = msg) } },
                    onPartialTranslation = { partial ->
                        if (partial.isNotBlank()) {
                            _uiState.update { it.copy(currentTranslation = partial) }
                        }
                    }
                )
                _uiState.update {
                    it.copy(
                        isTranslating = false,
                        currentTranslation = txOut.translatedText,
                        lastDetectedSourceCode = txOut.detectedSourceLanguageCode,
                        lastBackendLabel = txOut.usedBackendLabel,
                        statusMessage = "重新翻譯完成（${txOut.usedBackendLabel}）"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isTranslating = false,
                        errorBanner = "翻譯失敗：${e.message}",
                        statusMessage = "翻譯失敗"
                    )
                }
            }
        }
    }

    fun speakText(text: String, locale: Locale) {
        val engineTts = tts ?: return
        if (!ttsReady || text.isBlank()) {
            _uiState.update { it.copy(errorBanner = "系統語音合成 (TTS) 尚未就緒") }
            return
        }
        engineTts.language = locale
        engineTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "cohere_tts_${System.currentTimeMillis()}")
    }

    fun deleteHistoryItem(id: String) {
        viewModelScope.launch { hub.deleteHistoryItem(id) }
    }

    fun setNoHistoryMode(enabled: Boolean) {
        hub.setNoHistoryMode(enabled)
        _uiState.update { it.copy(noHistoryMode = enabled) }
    }

    fun setOnboardingDismissed(dismissed: Boolean) {
        prefs.onboardingDismissed = dismissed
        _uiState.update { it.copy(onboardingDismissed = dismissed) }
    }

    fun downloadAllBergamotPairs() {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "正在一鍵全裝 MarianMT / Bergamot 語言包...", errorBanner = null) }
            val result = hub.bergamotTranslator.downloadAllCuratedPairs()
            result.onSuccess { count ->
                _uiState.update {
                    it.copy(statusMessage = "MarianMT / Bergamot 批次安裝完成（$count/${com.cohere.transcribe.translator.translate.BergamotLanguageRouter.CURATED_PAIRS.size}）")
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        statusMessage = "MarianMT / Bergamot 批次下載失敗",
                        errorBanner = err.message ?: "批次下載失敗"
                    )
                }
            }
        }
    }

    fun cancelAllBergamotDownloads() {
        hub.bergamotTranslator.cancelAllBatchDownloads()
    }

    fun deleteAllBergamotPairs() {
        viewModelScope.launch {
            val removed = hub.bergamotTranslator.deleteAllInstalledPairs()
            _uiState.update { it.copy(statusMessage = "已移除 $removed 組 MarianMT / Bergamot 語言包") }
        }
    }

    fun setAsrExecutionMode(mode: com.cohere.transcribe.core.AsrExecutionMode) {
        prefs.asrExecutionMode = mode
        _uiState.update {
            it.copy(
                asrExecutionMode = mode,
                statusMessage = "已切換辨識架構：${mode.name}"
            )
        }
    }

    fun setUserGlossaryText(raw: String) {
        prefs.userGlossaryText = raw
        _uiState.update { it.copy(userGlossaryText = raw) }
    }

    fun setBenchAudioPreset(preset: String) {
        _uiState.update { it.copy(benchAudioPreset = preset) }
    }

    fun downloadSenseVoice() {
        viewModelScope.launch {
            val res = hub.downloadSenseVoice()
            _uiState.update {
                it.copy(
                    statusMessage = if (res.isSuccess) "SenseVoice-Small INT8 已下載完成" else "下載失敗：${res.exceptionOrNull()?.message}"
                )
            }
        }
    }

    fun cancelSenseVoiceDownload() {
        hub.cancelSenseVoiceDownload()
    }

    fun loadSenseVoice() {
        viewModelScope.launch {
            val res = hub.loadSenseVoice()
            _uiState.update {
                it.copy(
                    statusMessage = if (res.isSuccess) "SenseVoice-Small INT8 已載入" else "載入失敗：${res.exceptionOrNull()?.message}"
                )
            }
        }
    }

    fun unloadSenseVoice() {
        viewModelScope.launch {
            hub.unloadSenseVoice()
            _uiState.update { it.copy(statusMessage = "已卸載 SenseVoice-Small INT8 釋放記憶體") }
        }
    }

    fun deleteSenseVoice() {
        viewModelScope.launch {
            hub.deleteSenseVoice()
            _uiState.update { it.copy(statusMessage = "已刪除 SenseVoice-Small INT8 模型") }
        }
    }

    fun runTranslationBenchmark() {
        viewModelScope.launch {
            val report = hub.runTranslationBenchmark(
                targetLanguage = _uiState.value.targetLanguage,
                audioPreset = _uiState.value.benchAudioPreset
            )
            _uiState.update { it.copy(statusMessage = report.recommendationReason) }
        }
    }

    fun applyBenchmarkRecommendation() {
        val applied = hub.applyBenchmarkRecommendation() ?: return
        _uiState.update {
            it.copy(
                translatorBackend = applied,
                statusMessage = "已套用推薦翻譯引擎：${applied.displayNameZh}"
            )
        }
    }

    fun setAsrBenchAudioPreset(preset: String) {
        _uiState.update { it.copy(asrBenchAudioPreset = preset) }
    }

    fun runAsrBenchmark() {
        viewModelScope.launch {
            val report = hub.runAsrBenchmark(audioPreset = _uiState.value.asrBenchAudioPreset)
            _uiState.update { it.copy(statusMessage = report.recommendationReason) }
        }
    }

    fun applyAsrBenchmarkRecommendation() {
        val applied = hub.applyAsrBenchmarkRecommendation() ?: return
        _uiState.update {
            it.copy(
                asrExecutionMode = applied,
                statusMessage = "已套用推薦語音辨識模式"
            )
        }
    }

    fun setMediaExportFormat(format: SubtitleExportFormat) {
        _uiState.update { it.copy(mediaExportFormat = format) }
    }

    fun setMediaExportTrack(track: SubtitleTrackMode) {
        _uiState.update { it.copy(mediaExportTrack = track) }
    }

    fun buildMediaExportContent(
        format: SubtitleExportFormat = _uiState.value.mediaExportFormat,
        track: SubtitleTrackMode = _uiState.value.mediaExportTrack
    ): Pair<String, String> {
        val state = _uiState.value
        val stem = state.mediaSourceFileStem.ifBlank { "cohere-subtitles" }
        val content = if (state.mediaSegments.isNotEmpty()) {
            SubtitleExporter.export(state.mediaSegments, format, track, title = stem)
        } else if (state.currentTranscript.isNotBlank() || state.currentTranslation.isNotBlank()) {
            SubtitleExporter.export(
                listOf(
                    TimedTranscriptSegment(
                        index = 1,
                        startMs = 0L,
                        endMs = 5_000L,
                        originalText = state.currentTranscript,
                        translatedText = state.currentTranslation
                    )
                ),
                format,
                track,
                title = stem
            )
        } else {
            ""
        }
        return "$stem.${format.extension}" to content
    }

    fun clearLiveDisplayOnly() {
        hub.clearLiveDisplayOnly()
        _uiState.update {
            it.copy(
                currentTranscript = "",
                currentTranslation = "",
                mediaSegments = emptyList(),
                mediaSourceFileStem = "",
                lastDetectedSourceCode = "",
                statusMessage = "已清空目前畫面（不影響紀錄與匯出頁面）"
            )
        }
    }

    fun clearHistoryByCategory(mode: InputMode) {
        viewModelScope.launch {
            hub.clearHistoryByCategory(mode)
            _uiState.update { it.copy(statusMessage = "已清除「${mode.shortLabelZh}」類別紀錄") }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            hub.clearHistoryAllIncludingLive()
            _uiState.update {
                it.copy(
                    currentTranscript = "",
                    currentTranslation = "",
                    mediaSegments = emptyList(),
                    mediaSourceFileStem = "",
                    lastDetectedSourceCode = "",
                    statusMessage = "已全部清除（涵蓋即時轉錄與紀錄頁面）"
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cancelRecordingJobs()
        cancelInferenceFlag.set(true)
        stopLatencyTicker()
        inferenceJob?.cancel()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        // NOTE: Do NOT close hub.engine here so LiveSubtitleService keeps running seamlessly over YouTube!
    }
}
