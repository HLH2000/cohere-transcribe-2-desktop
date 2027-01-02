package com.cohere.transcribe.desktop.service

import ai.onnxruntime.OrtProvider
import ai.onnxruntime.providers.CoreMLFlags
import com.cohere.transcribe.core.ChantAudioPreprocessor
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.CohereTranscribeEngine
import com.cohere.transcribe.core.EnergyVadDetector
import com.cohere.transcribe.core.FireRedVadEngine
import com.cohere.transcribe.core.LiturgicalChantAligner
import com.cohere.transcribe.core.LiveSpeechSegmenter
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.SessionConfig
import com.cohere.transcribe.core.SileroVadEngine
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.core.TranscriptSanitizer
import com.cohere.transcribe.core.TranscriptionResult
import com.cohere.transcribe.core.VadConfig
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.desktop.data.DesktopHistoryItem
import com.cohere.transcribe.desktop.data.DesktopHistoryRepository
import com.cohere.transcribe.desktop.data.DesktopPreferences
import com.cohere.transcribe.desktop.gpu.DesktopGpuPluginDownloadManager
import com.cohere.transcribe.desktop.gpu.DesktopGpuPluginPack
import com.cohere.transcribe.desktop.gpu.DesktopGpuRuntimeManager
import com.cohere.transcribe.desktop.gpu.DetectedGpuAdapter
import com.cohere.transcribe.desktop.gpu.GpuVendor
import com.cohere.transcribe.desktop.gpu.SystemCudaRuntimeInfo
import com.cohere.transcribe.desktop.model.DesktopExecutionProvider
import com.cohere.transcribe.desktop.model.DesktopGuideEngineId
import com.cohere.transcribe.desktop.model.DesktopModelDownloadManager
import com.cohere.transcribe.desktop.model.DesktopModelGuideCatalog
import com.cohere.transcribe.desktop.model.DesktopModelVariant
import com.cohere.transcribe.desktop.model.InputMode
import com.cohere.transcribe.desktop.model.LatencyMeasurement
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.model.ModeLatencyStats
import com.cohere.transcribe.desktop.model.displayName
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import com.cohere.transcribe.desktop.translate.Ct2ModelPack
import com.cohere.transcribe.desktop.translate.DesktopTranslationRouter
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.EmbeddedGgufModelVariant
import com.cohere.transcribe.desktop.translate.LocalMtEngineSnapshot
import com.cohere.transcribe.desktop.translate.LocalOnnxTranslationEngine
import com.cohere.transcribe.desktop.translate.LocalTranslationModelDownloadManager
import com.cohere.transcribe.desktop.translate.LocalTranslationModelVariant
import com.cohere.transcribe.desktop.translate.OpenCcResourceLoader
import com.cohere.transcribe.desktop.translate.TargetLanguage
import com.cohere.transcribe.desktop.translate.TranslationOutput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.EnumSet
import java.util.UUID
import kotlin.math.max

data class LiveSubtitleLine(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val originalText: String,
    val translatedText: String,
    val latencyMs: Long,
    val rtf: Double,
    val captureSource: LiveCaptureSource,
    val reason: String
)

data class AudioMeterState(
    val audioLevel: Float = 0f,
    val vadSpeechProb: Float = 0f,
    val autoVadStatus: String = ""
)

data class LiveOverlayState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val noHistoryMode: Boolean = false,
    val captureSource: LiveCaptureSource = LiveCaptureSource.SYSTEM_PLAYBACK,
    val vadBackendName: String = "Silero VAD v5",
    val audioBackendName: String = "",
    val vadSpeechProb: Float = 0f,
    val isVadSpeaking: Boolean = false,
    val autoVadStatus: String = "",
    val audioLevel: Float = 0f,
    val drmSilenceWarning: Boolean = false,
    val stickyAutoLangCode: String = "",
    val interimOriginal: String = "",
    val interimStablePrefix: String = "",
    val interimTranslated: String = "",
    val latestOriginal: String = "",
    val latestTranslated: String = "",
    val latestLatencyMs: Long = 0L,
    val latestTtftMs: Long = 0L,
    val latestRtf: Double = 0.0,
    val statusText: String = "待命中",
    val errorMessage: String? = null,
    val recentLines: List<LiveSubtitleLine> = emptyList()
)

enum class DesktopBenchmarkStatus {
    MEASURED,
    NOT_INSTALLED,
    FAILED
}

data class DesktopAsrBenchmarkEntry(
    val engineId: String,
    val engineName: String,
    val status: DesktopBenchmarkStatus,
    val asrMs: Long = 0L,
    val ttftMs: Long = 0L,
    val rtf: Double = 0.0,
    val transcript: String = "",
    val note: String = ""
)

data class DesktopBenchmarkEntry(
    val engineId: DesktopGuideEngineId,
    val engineName: String,
    val status: DesktopBenchmarkStatus,
    val avgLatencyMs: Long = 0L,
    val charsPerSec: Double = 0.0,
    val sampleTranslation: String = "",
    val note: String = "",
    val e2eLatencyMs: Long = 0L
)

data class DesktopAsrBenchmarkReport(
    val audioLabel: String,
    val audioDurationSec: Double,
    val decodeAndVadMs: Long,
    val entries: List<DesktopAsrBenchmarkEntry>,
    val recommendedMode: com.cohere.transcribe.core.AsrExecutionMode,
    val recommendationReason: String,
    val runNumber: Int = 1,
    val timestampMs: Long = System.currentTimeMillis()
)

data class TimedMediaResult(
    val segments: List<com.cohere.transcribe.core.TimedTranscriptSegment>,
    val fullOriginalText: String,
    val fullTranslatedText: String,
    val audioDurationSec: Double,
    val decodeLatencyMs: Long,
    val asrLatencyMs: Long,
    val translateLatencyMs: Long,
    val totalLatencyMs: Long,
    val rtf: Double,
    val detectedSourceCode: String,
    val backendLabel: String
)

data class DesktopBenchmarkReport(
    val targetLanguage: TargetLanguage,
    val entries: List<DesktopBenchmarkEntry>,
    val recommendedEngineId: DesktopGuideEngineId?,
    val recommendationReason: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val audioLabel: String = "",
    val audioDurationSec: Double = 0.0,
    val decodeAndVadMs: Long = 0L,
    val asrResults: List<DesktopAsrBenchmarkEntry> = emptyList(),
    val asrTranscript: String = "",
    val cacheBypassed: Boolean = true,
    val runNumber: Int = 1
)

data class DesktopMemorySnapshot(
    val asrLoadedLabel: String = "",
    val translatorLoadedLabel: String = "",
    val heapUsedMb: Long = 0L,
    val lastAutoUnloadNotice: String? = null
)

data class EngineSessionSnapshot(
    val activeVariant: DesktopModelVariant? = null,
    val activeProviderLabel: String = "",
    val isLoading: Boolean = false,
    val loadError: String? = null
)

data class AsrOnlyResult(
    val asrResult: TranscriptionResult,
    val cleanRawText: String,
    val displayTranscript: String
)

data class DirectPipelineResult(
    val asrResult: TranscriptionResult,
    val displayTranscript: String,
    val translatedText: String,
    val detectedSourceCode: String,
    val backendLabel: String,
    val translateLatencyMs: Long,
    val translationError: String?,
    val detectedConfidence: Float = 1.0f
)

class DesktopEngineHub(
    val prefs: DesktopPreferences = DesktopPreferences(),
    val historyRepo: DesktopHistoryRepository = DesktopHistoryRepository(),
    val downloadManager: DesktopModelDownloadManager = DesktopModelDownloadManager(),
    val translationDownloadManager: LocalTranslationModelDownloadManager = LocalTranslationModelDownloadManager(),
    val translationRouter: DesktopTranslationRouter = DesktopTranslationRouter(),
    val gpuPluginDownloadManager: DesktopGpuPluginDownloadManager = DesktopGpuPluginDownloadManager()
) : Closeable {
    private val engineMutex = Mutex()
    private val historySaveMutex = Mutex()
    private val historyStateLock = Any()

    @Volatile
    private var historyExplicitlyCleared: Boolean = false
    private val bgIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var pendingHistorySaveJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var lastNotifiedTxLabel: String = ""

    @Volatile
    private var cachedVadConfig: VadConfig? = null

    @Volatile
    var engine: CohereTranscribeEngine? = null
        private set

    @Volatile
    var senseVoiceEngine: com.cohere.transcribe.core.SenseVoiceEngine? = null
        private set

    private val senseVoiceMutex = Mutex()
    private val benchmarkRunCounter = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    private var senseVoiceCancelDownload = java.util.concurrent.atomic.AtomicBoolean(false)

    data class DesktopSenseVoiceState(
        val isDownloaded: Boolean = com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded(),
        val isLoaded: Boolean = false,
        val isLoading: Boolean = false,
        val isDownloading: Boolean = false,
        val downloadProgress: Float = 0f,
        val error: String? = null
    )

    private val _senseVoiceState = MutableStateFlow(DesktopSenseVoiceState())
    val senseVoiceState: StateFlow<DesktopSenseVoiceState> = _senseVoiceState.asStateFlow()

    @Volatile
    private var vadModelFile: File? = null

    @Volatile
    private var lastAsrUsedMs: Long = 0L

    @Volatile
    private var lastTranslatorUsedMs: Long = 0L

    private val _engineSnapshot = MutableStateFlow(EngineSessionSnapshot())
    val engineSnapshot: StateFlow<EngineSessionSnapshot> = _engineSnapshot.asStateFlow()

    private val _memorySnapshot = MutableStateFlow(DesktopMemorySnapshot())
    val memorySnapshot: StateFlow<DesktopMemorySnapshot> = _memorySnapshot.asStateFlow()

    private val _audioMeterState = MutableStateFlow(AudioMeterState())
    val audioMeterState: StateFlow<AudioMeterState> = _audioMeterState.asStateFlow()

    private val _detectedGpus = MutableStateFlow<List<DetectedGpuAdapter>>(emptyList())
    val detectedGpus: StateFlow<List<DetectedGpuAdapter>> = _detectedGpus.asStateFlow()

    private val _systemCudaInfo = MutableStateFlow(SystemCudaRuntimeInfo())
    val systemCudaInfo: StateFlow<SystemCudaRuntimeInfo> = _systemCudaInfo.asStateFlow()

    private val _autoTranslateFlow = MutableStateFlow(prefs.autoTranslate)
    val autoTranslateFlow: StateFlow<Boolean> = _autoTranslateFlow.asStateFlow()

    private val _glossaryTextFlow = MutableStateFlow(prefs.userGlossaryText)
    val glossaryTextFlow: StateFlow<String> = _glossaryTextFlow.asStateFlow()

    @Volatile
    private var cachedGlossaryRaw: String = "\u0000"

    @Volatile
    private var cachedGlossaryEntries: List<com.cohere.transcribe.core.GlossaryEntry> = emptyList()

    @Volatile
    private var cachedGlossaryHash: String = ""

    val embeddedGguf
        get() = translationRouter.embeddedGguf

    val ctranslate2
        get() = translationRouter.ctranslate2

    val localMtSnapshot: StateFlow<LocalMtEngineSnapshot>
        get() = translationRouter.localOnnx.snapshot

    val marianTranslator
        get() = translationRouter.marianTranslator

    private val _noHistoryMode = MutableStateFlow(prefs.noHistoryMode)
    val noHistoryMode: StateFlow<Boolean> = _noHistoryMode.asStateFlow()

    private val _clearLiveSignal = MutableStateFlow(0L)
    val clearLiveSignal: StateFlow<Long> = _clearLiveSignal.asStateFlow()

    private val _themeMode = MutableStateFlow(prefs.themeMode)
    val themeMode: StateFlow<com.cohere.transcribe.core.AppThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: com.cohere.transcribe.core.AppThemeMode) {
        prefs.themeMode = mode
        _themeMode.value = mode
    }

    private val _benchmarkReport = MutableStateFlow<DesktopBenchmarkReport?>(null)
    val benchmarkReport: StateFlow<DesktopBenchmarkReport?> = _benchmarkReport.asStateFlow()

    private val _isBenchmarkRunning = MutableStateFlow(false)
    val isBenchmarkRunning: StateFlow<Boolean> = _isBenchmarkRunning.asStateFlow()

    private val _asrBenchmarkReport = MutableStateFlow<DesktopAsrBenchmarkReport?>(null)
    val asrBenchmarkReport: StateFlow<DesktopAsrBenchmarkReport?> = _asrBenchmarkReport.asStateFlow()

    private val _isAsrBenchmarkRunning = MutableStateFlow(false)
    val isAsrBenchmarkRunning: StateFlow<Boolean> = _isAsrBenchmarkRunning.asStateFlow()

    private val asrBenchmarkRunCounter = java.util.concurrent.atomic.AtomicInteger(0)

    private val _liveOverlayState = MutableStateFlow(
        LiveOverlayState(
            noHistoryMode = prefs.noHistoryMode,
            captureSource = prefs.liveCaptureSource
        )
    )
    val liveOverlayState: StateFlow<LiveOverlayState> = _liveOverlayState.asStateFlow()

    private val _history = MutableStateFlow<List<DesktopHistoryItem>>(emptyList())
    val history: StateFlow<List<DesktopHistoryItem>> = _history.asStateFlow()

    private val _systemAudioStats = MutableStateFlow(ModeLatencyStats(InputMode.SYSTEM_AUDIO))
    val systemAudioStats: StateFlow<ModeLatencyStats> = _systemAudioStats.asStateFlow()

    private val _micStats = MutableStateFlow(ModeLatencyStats(InputMode.MICROPHONE))
    val micStats: StateFlow<ModeLatencyStats> = _micStats.asStateFlow()

    private val _mediaFileStats = MutableStateFlow(ModeLatencyStats(InputMode.MEDIA_FILE))
    val mediaFileStats: StateFlow<ModeLatencyStats> = _mediaFileStats.asStateFlow()

    init {
        bgIoScope.launch {
            loadHistoryAndSeedStats()
        }
        bgIoScope.launch {
            refreshGpuHardwareInternal(force = false)
        }
        bgIoScope.launch {
            runIdleMemoryWatchdog()
        }
    }

    private suspend fun runIdleMemoryWatchdog() {
        while (bgIoScope.isActive) {
            delay(15_000L)
            val idleMins = prefs.autoUnloadIdleMinutes
            if (idleMins > 0) {
                val live = _liveOverlayState.value
                val isActivelyCapturing = live.isRunning && !live.isPaused
                if (!isActivelyCapturing) {
                    val now = System.currentTimeMillis()
                    val txIdleLimitMs = idleMins * 60_000L
                    val asrIdleLimitMs = max(idleMins * 2, 5) * 60_000L

                    val anyTxLoaded = hasAnyLoadedTranslator()
                    val txRefMs = max(lastTranslatorUsedMs, max(embeddedGguf.lastUsedMs, ctranslate2.lastUsedMs))
                    if (anyTxLoaded && txRefMs > 0L && now - txRefMs >= txIdleLimitMs) {
                        unloadAllTranslators()
                        val lang = _uiLanguage.value.resolve()
                        refreshMemorySnapshot(
                            notice = pickText(
                                lang,
                                "閒置 ${idleMins} 分鐘，已自動卸載翻譯模型釋放記憶體",
                                "Auto-unloaded idle translator after ${idleMins}m",
                                "${idleMins}分間アイドル状態のため翻訳モデルを自動解放しました",
                                "${idleMins}분 유휴 상태로 번역 모델을 자동 해제했습니다",
                                "闲置 ${idleMins} 分钟，已自动卸载翻译模型释放内存"
                            )
                        )
                    }

                    if (engine != null && lastAsrUsedMs > 0L && now - lastAsrUsedMs >= asrIdleLimitMs) {
                        unloadModel()
                        val lang = _uiLanguage.value.resolve()
                        val asrMins = max(idleMins * 2, 5)
                        refreshMemorySnapshot(
                            notice = pickText(
                                lang,
                                "閒置 ${asrMins} 分鐘，已自動卸載語音模型釋放記憶體",
                                "Auto-unloaded idle speech model after ${asrMins}m",
                                "${asrMins}分間アイドル状態のため音声モデルを自動解放しました",
                                "${asrMins}분 유휴 상태로 음성 모델을 자동 해제했습니다",
                                "闲置 ${asrMins} 分钟，已自动卸载语音模型释放内存"
                            )
                        )
                    }
                }
            }
            refreshMemorySnapshot()
        }
    }

    private fun hasAnyLoadedTranslator(): Boolean {
        return embeddedGguf.isRunning ||
            ctranslate2.isRunning ||
            translationRouter.localOnnx.isLoaded ||
            marianTranslator.hasLoadedSessions
    }

    private suspend fun unloadAllTranslators() {
        runCatching { embeddedGguf.unload() }
        runCatching { ctranslate2.unload() }
        runCatching { translationRouter.localOnnx.unloadModel() }
        runCatching { marianTranslator.unload() }
        runCatching { translationRouter.appleOffline.close() }
        lastTranslatorUsedMs = 0L
    }

    /**
     * Switches translator backend cleanly while immediately unloading all inactive engines
     * so RAM and VRAM never stack across Hy-MT3 / TranslateGemma / CTranslate2 / ONNX.
     */
    suspend fun selectTranslatorBackend(backend: DesktopTranslatorBackend) {
        prefs.translatorBackend = backend
        if (backend != DesktopTranslatorBackend.EMBEDDED_GGUF) {
            runCatching { embeddedGguf.unload() }
        }
        if (backend != DesktopTranslatorBackend.CTRANSLATE2) {
            runCatching { ctranslate2.unload() }
        }
        if (backend != DesktopTranslatorBackend.LOCAL_ONNX) {
            runCatching { translationRouter.localOnnx.unloadModel() }
        }
        if (backend != DesktopTranslatorBackend.MARIAN_MT) {
            runCatching { marianTranslator.unload() }
        }
        if (backend != DesktopTranslatorBackend.APPLE_OFFLINE) {
            runCatching { translationRouter.appleOffline.close() }
        }
        refreshMemorySnapshot()
    }

    /**
     * Selects a GGUF variant and immediately releases any other loaded translator/GGUF process.
     */
    suspend fun selectGgufVariant(variant: EmbeddedGgufModelVariant) {
        val prev = prefs.selectedGgufModelVariant
        prefs.selectedGgufModelVariant = variant
        if (prev != variant || embeddedGguf.snapshot.value.activeVariant != variant) {
            runCatching { embeddedGguf.unload() }
        }
        runCatching { ctranslate2.unload() }
        runCatching { translationRouter.localOnnx.unloadModel() }
        runCatching { marianTranslator.unload() }
        refreshMemorySnapshot()
    }

    /**
     * Manually releases all idle/loaded translation engines (and optionally the ASR engine if not capturing).
     */
    suspend fun releaseAllUnusedMemory(includeAsr: Boolean = true) {
        unloadAllTranslators()
        val liveActive = _liveOverlayState.value.isRunning && !_liveOverlayState.value.isPaused
        if (includeAsr && !liveActive && engine != null) {
            unloadModel()
        }
        runCatching { System.gc() }
        val lang = _uiLanguage.value.resolve()
        refreshMemorySnapshot(
            notice = pickText(
                lang,
                "已立即釋放未使用的記憶體與顯存",
                "Released unused RAM & VRAM",
                "未使用のメモリと VRAM を解放しました",
                "미사용 메모리 및 VRAM을 해제했습니다",
                "已立即释放未使用的内存与显存"
            )
        )
    }

    fun refreshMemorySnapshot(notice: String? = _memorySnapshot.value.lastAutoUnloadNotice) {
        val rt = Runtime.getRuntime()
        val heapMb = ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).coerceAtLeast(1L)
        val asrLabel = _engineSnapshot.value.activeVariant?.let {
            "${it.id} (${_engineSnapshot.value.activeProviderLabel.ifBlank { "ready" }})"
        }.orEmpty()
        val txLabel = when {
            embeddedGguf.isRunning -> embeddedGguf.snapshot.value.activeBackendLabel
            ctranslate2.isRunning -> ctranslate2.snapshot.value.loadedPack?.shortBadgeZh ?: "CTranslate2"
            translationRouter.localOnnx.isLoaded -> translationRouter.localOnnx.snapshot.value.activeLabel
            marianTranslator.hasLoadedSessions -> "MarianMT ONNX"
            else -> ""
        }
        _memorySnapshot.value = DesktopMemorySnapshot(
            asrLoadedLabel = asrLabel,
            translatorLoadedLabel = txLabel,
            heapUsedMb = heapMb,
            lastAutoUnloadNotice = notice
        )
    }

    suspend fun ensureAsrModelLoaded(): Result<CohereTranscribeEngine> {
        engine?.let {
            lastAsrUsedMs = System.currentTimeMillis()
            return Result.success(it)
        }
        val pref = prefs.selectedModelVariant
        if (!pref.isDownloaded(customDirOverride = prefs.customModelDir)) {
            val lang = _uiLanguage.value.resolve()
            return Result.failure(
                IllegalStateException(
                    pickText(
                        lang,
                        "請先至設定頁下載語音辨識模型",
                        "Please download a speech recognition model in Settings first",
                        "設定画面で音声認識モデルをダウンロードしてください",
                        "설정에서 음성 인식 모델을 먼저 다운로드하세요",
                        "请先至设置页下载语音识别模型"
                    )
                )
            )
        }
        return loadModel(pref, prefs.executionProvider, prefs.numThreads).map { it.first }
    }

    fun refreshGpuHardware() {
        bgIoScope.launch {
            refreshGpuHardwareInternal(force = true)
        }
    }

    private fun refreshGpuHardwareInternal(force: Boolean) {
        if (DesktopPlatform.currentOs == DesktopOs.WINDOWS) {
            _detectedGpus.value = DesktopGpuRuntimeManager.detectHostGpus(forceRefresh = force)
            _systemCudaInfo.value = DesktopGpuRuntimeManager.detectSystemCudaRuntime()
        }
    }

    fun loadHistoryAndSeedStats() {
        val loaded = historyRepo.loadAll()
        if (loaded.isEmpty()) return
        var sysStats = ModeLatencyStats(InputMode.SYSTEM_AUDIO)
        var micStats = ModeLatencyStats(InputMode.MICROPHONE)
        var mediaStats = ModeLatencyStats(InputMode.MEDIA_FILE)
        loaded.asReversed().forEach { item ->
            val mode = InputMode.fromId(item.inputModeId)
            val m = LatencyMeasurement(
                inputMode = mode,
                timestampMs = item.timestampMs,
                sourceLabel = item.sourceLabel.ifBlank { mode.displayNameZh },
                audioDurationSec = item.audioDurationSec,
                captureOrDecodeLatencyMs = item.decodeLatencyMs,
                firstTokenLatencyMs = item.firstTokenLatencyMs,
                asrLatencyMs = item.inferenceTimeMs,
                translateLatencyMs = item.translateLatencyMs,
                totalLatencyMs = if (item.totalLatencyMs > 0L) item.totalLatencyMs else item.inferenceTimeMs,
                rtf = item.rtf
            )
            when (mode) {
                InputMode.SYSTEM_AUDIO -> sysStats = sysStats.record(m)
                InputMode.MICROPHONE -> micStats = micStats.record(m)
                InputMode.MEDIA_FILE -> mediaStats = mediaStats.record(m)
            }
        }
        synchronized(historyStateLock) {
            if (historyExplicitlyCleared) return
            val liveItems = _history.value
            if (liveItems.isEmpty()) {
                _history.value = loaded
            } else {
                val liveIds = liveItems.mapTo(HashSet(liveItems.size)) { it.id }
                _history.value = liveItems + loaded.filterNot { it.id in liveIds }
            }
            if (_systemAudioStats.value.latest == null && sysStats.latest != null) {
                _systemAudioStats.value = sysStats
            }
            if (_micStats.value.latest == null && micStats.latest != null) {
                _micStats.value = micStats
            }
            if (_mediaFileStats.value.latest == null && mediaStats.latest != null) {
                _mediaFileStats.value = mediaStats
            }
        }
    }

    fun setNoHistoryMode(enabled: Boolean) {
        prefs.noHistoryMode = enabled
        _noHistoryMode.value = enabled
        _liveOverlayState.update { it.copy(noHistoryMode = enabled) }
    }

    fun appendHistoryAndRecordStats(item: DesktopHistoryItem, measurement: LatencyMeasurement) {
        var shouldSave = false
        synchronized(historyStateLock) {
            when (measurement.inputMode) {
                InputMode.SYSTEM_AUDIO -> _systemAudioStats.update { it.record(measurement) }
                InputMode.MICROPHONE -> _micStats.update { it.record(measurement) }
                InputMode.MEDIA_FILE -> _mediaFileStats.update { it.record(measurement) }
            }
            if (!prefs.noHistoryMode) {
                _history.update { listOf(item) + it }
                shouldSave = true
            }
        }
        if (shouldSave) scheduleHistorySave()
    }

    fun updateHistoryItemById(
        id: String,
        transcriptText: String,
        translatedText: String? = null,
        inferenceTimeMs: Long? = null,
        rtf: Double? = null,
        backendLabel: String? = null,
        totalLatencyMs: Long? = null
    ) {
        if (prefs.noHistoryMode) return
        var changed = false
        synchronized(historyStateLock) {
            _history.update { list ->
                list.map { item ->
                    if (item.id == id) {
                        changed = true
                        item.copy(
                            transcriptText = transcriptText,
                            translatedText = translatedText ?: item.translatedText,
                            inferenceTimeMs = inferenceTimeMs ?: item.inferenceTimeMs,
                            rtf = rtf ?: item.rtf,
                            backendLabel = backendLabel ?: item.backendLabel,
                            totalLatencyMs = totalLatencyMs ?: item.totalLatencyMs
                        )
                    } else {
                        item
                    }
                }
            }
        }
        if (changed) scheduleHistorySave()
    }

    fun updateLiveLineById(
        id: String,
        originalText: String,
        translatedText: String? = null,
        latencyMs: Long? = null,
        rtf: Double? = null,
        reason: String? = null
    ) {
        _liveOverlayState.update { cur ->
            val updated = cur.recentLines.map { line ->
                if (line.id == id) {
                    line.copy(
                        originalText = originalText,
                        translatedText = translatedText ?: line.translatedText,
                        latencyMs = latencyMs ?: line.latencyMs,
                        rtf = rtf ?: line.rtf,
                        reason = reason ?: line.reason
                    )
                } else {
                    line
                }
            }
            val latestMatches = cur.recentLines.firstOrNull()?.id == id
            cur.copy(
                recentLines = updated,
                latestOriginal = if (latestMatches) originalText else cur.latestOriginal,
                latestTranslated = if (latestMatches && translatedText != null) translatedText else cur.latestTranslated
            )
        }
    }

    fun removeLiveLineById(id: String) {
        _liveOverlayState.update { cur ->
            val filtered = cur.recentLines.filterNot { it.id == id }
            if (filtered.size == cur.recentLines.size) return@update cur
            val nextLatest = filtered.firstOrNull()
            cur.copy(
                recentLines = filtered,
                latestOriginal = nextLatest?.originalText.orEmpty(),
                latestTranslated = nextLatest?.translatedText.orEmpty()
            )
        }
    }

    fun setAutoTranslate(enabled: Boolean) {
        prefs.autoTranslate = enabled
        _autoTranslateFlow.value = enabled
    }

    fun setUserGlossaryText(raw: String) {
        prefs.userGlossaryText = raw
        _glossaryTextFlow.value = raw
        val parsed = com.cohere.transcribe.core.GlossaryBiasing.parse(raw)
        cachedGlossaryRaw = raw
        cachedGlossaryEntries = parsed
        cachedGlossaryHash = com.cohere.transcribe.core.GlossaryBiasing.glossaryHash(parsed)
    }

    fun currentGlossaryEntries(): List<com.cohere.transcribe.core.GlossaryEntry> {
        val raw = prefs.userGlossaryText
        if (raw != cachedGlossaryRaw) {
            val parsed = com.cohere.transcribe.core.GlossaryBiasing.parse(raw)
            cachedGlossaryRaw = raw
            cachedGlossaryEntries = parsed
            cachedGlossaryHash = com.cohere.transcribe.core.GlossaryBiasing.glossaryHash(parsed)
        }
        return cachedGlossaryEntries
    }

    fun currentGlossaryHash(): String {
        val raw = prefs.userGlossaryText
        if (raw != cachedGlossaryRaw) {
            currentGlossaryEntries()
        }
        return cachedGlossaryHash
    }

    fun applyGlossaryToTranscript(text: String): String {
        val entries = currentGlossaryEntries()
        if (entries.isEmpty() || text.isEmpty()) return text
        return com.cohere.transcribe.core.GlossaryBiasing.applyAsrAlignment(text, entries)
    }

    private fun scheduleHistorySave() {
        pendingHistorySaveJob?.cancel()
        pendingHistorySaveJob = bgIoScope.launch {
            delay(1_500L)
            historySaveMutex.withLock {
                historyRepo.saveAll(_history.value)
            }
        }
    }

    fun flushHistoryNow() {
        pendingHistorySaveJob?.cancel()
        pendingHistorySaveJob = null
        runCatching { historyRepo.saveAll(_history.value) }
    }

    fun deleteHistoryItem(id: String) {
        synchronized(historyStateLock) {
            _history.update { list -> list.filterNot { it.id == id } }
        }
        pendingHistorySaveJob?.cancel()
        bgIoScope.launch {
            historySaveMutex.withLock { historyRepo.saveAll(_history.value) }
        }
    }

    fun clearHistoryByCategory(mode: InputMode) {
        synchronized(historyStateLock) {
            _history.update { list -> list.filterNot { it.inputModeId == mode.id } }
        }
        pendingHistorySaveJob?.cancel()
        bgIoScope.launch {
            historySaveMutex.withLock { historyRepo.saveAll(_history.value) }
        }
    }

    fun clearHistoryAllIncludingLive() {
        synchronized(historyStateLock) {
            historyExplicitlyCleared = true
            _history.value = emptyList()
        }
        clearLiveDisplayOnly()
        _clearLiveSignal.update { it + 1L }
        pendingHistorySaveJob?.cancel()
        bgIoScope.launch {
            historySaveMutex.withLock { historyRepo.saveAll(emptyList()) }
        }
    }

    fun clearHistory() {
        clearHistoryAllIncludingLive()
    }

    fun resetLatencyStats() {
        _systemAudioStats.update { it.reset() }
        _micStats.update { it.reset() }
        _mediaFileStats.update { it.reset() }
    }

    private val _uiLanguage = MutableStateFlow(prefs.uiLanguage)
    val uiLanguage: StateFlow<com.cohere.transcribe.core.AppUiLanguage> = _uiLanguage.asStateFlow()

    fun setUiLanguage(lang: com.cohere.transcribe.core.AppUiLanguage) {
        prefs.uiLanguage = lang
        _uiLanguage.value = lang
    }

    fun currentStrings(): com.cohere.transcribe.core.AppStrings {
        return com.cohere.transcribe.core.AppStrings.forLanguage(_uiLanguage.value.resolve())
    }

    fun clearLiveDisplayOnly() {
        _liveOverlayState.update {
            it.copy(
                recentLines = emptyList(),
                latestOriginal = "",
                latestTranslated = "",
                interimOriginal = "",
                interimTranslated = ""
            )
        }
    }

    fun clearLiveRecentLines() {
        clearLiveDisplayOnly()
    }

    fun updateLiveOverlayState(transform: (LiveOverlayState) -> LiveOverlayState) {
        _liveOverlayState.update(transform)
    }

    fun updateAudioMeterState(next: AudioMeterState) {
        val prev = _audioMeterState.value
        if (kotlin.math.abs(prev.audioLevel - next.audioLevel) >= 0.015f ||
            kotlin.math.abs(prev.vadSpeechProb - next.vadSpeechProb) >= 0.02f ||
            prev.autoVadStatus != next.autoVadStatus
        ) {
            _audioMeterState.value = next
        }
    }

    fun invalidateVadConfigCache() {
        cachedVadConfig = null
    }

    fun currentVadConfig(forceRefresh: Boolean = false): VadConfig {
        if (!forceRefresh) {
            cachedVadConfig?.let { return it }
        }
        val start = prefs.vadThreshold
        val end = (start - 0.17f).coerceAtLeast(0.15f)
        val hardSplit = prefs.vadHardSplitMs
        val softSplit = (hardSplit - 1_600).coerceAtLeast(1_600)
        val cfg = VadConfig(
            startThreshold = start,
            endThreshold = end,
            minSpeechStartFrames = 2,
            hangoverSilenceMs = prefs.vadHangoverMs,
            minSpeechMs = 260,
            softSplitMs = softSplit,
            hardSplitMs = hardSplit,
            preRollMs = 160,
            interimIntervalMs = 950,
            minInterimMs = 650,
            enableInterim = prefs.liveInterimEnabled,
            enableStrictVadFilter = prefs.enableStrictVadFilter,
            autoVadEnabled = prefs.autoVadEnabled,
            autoVadProfile = prefs.autoVadProfile
        )
        cachedVadConfig = cfg
        return cfg
    }

    fun applySmartAutoConfig(): String {
        val lang = _uiLanguage.value.resolve()
        val isMac = DesktopPlatform.currentOs == DesktopOs.MACOS
        val isWin = DesktopPlatform.currentOs == DesktopOs.WINDOWS
        val physicalGpus = _detectedGpus.value.filter { !it.isSoftware }
        val hasGpu = isMac || physicalGpus.isNotEmpty()
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(4, 8)
        val hasGpuPlugin = isWin && (
            DesktopGpuRuntimeManager.isPluginBundled(DesktopGpuPluginPack.WEBGPU) ||
                DesktopGpuRuntimeManager.isPluginInstalled(DesktopGpuPluginPack.WEBGPU) ||
                DesktopGpuRuntimeManager.isPluginInstalled(DesktopGpuPluginPack.CUDA_13) ||
                DesktopGpuRuntimeManager.isPluginInstalled(DesktopGpuPluginPack.CUDA_12)
            )
        val recommendedAsr = if (isWin && physicalGpus.isNotEmpty() && hasGpuPlugin) {
            DesktopModelVariant.COHERE_2_NANO_FP32
        } else {
            DesktopModelVariant.COHERE_2_NANO_INT8
        }

        prefs.numThreads = threads
        prefs.ggufUseGpu = hasGpu
        prefs.executionProvider = if (hasGpu) DesktopExecutionProvider.GPU_AUTO else DesktopExecutionProvider.CPU
        prefs.selectedModelVariant = recommendedAsr
        prefs.asrExecutionMode = com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL
        prefs.translatorBackend = DesktopTranslatorBackend.CTRANSLATE2
        prefs.ct2PreferredMode = "opus_mt"
        prefs.autoTranslate = true
        _autoTranslateFlow.value = true
        prefs.autoVadEnabled = true
        prefs.autoVadProfile = com.cohere.transcribe.core.AutoVadProfile.AUTO
        prefs.liveInterimEnabled = true
        prefs.overlayHistoryLines = 1
        prefs.autoUnloadIdleMinutes = 3
        invalidateVadConfigCache()

        val asrShort = if (recommendedAsr == DesktopModelVariant.COHERE_2_NANO_FP32) "Nano FP32 GPU" else "Nano INT8"
        val computeLabel = if (hasGpu) {
            if (isMac) "Metal/CoreML" else "Auto GPU"
        } else {
            "CPU ${threads}T"
        }
        return pickText(
            lang,
            "已套用智慧配置：極速雙模 ($asrShort) • OPUS-MT • $computeLabel • ${threads}T • Auto-VAD v4.0",
            "Smart config applied: Turbo Dual ($asrShort) • OPUS-MT • $computeLabel • ${threads}T • Auto-VAD v4.0",
            "スマート設定を適用：高速デュアル ($asrShort) • OPUS-MT • $computeLabel • ${threads}T • Auto-VAD v4.0",
            "스마트 설정 적용: 고속 듀얼 ($asrShort) • OPUS-MT • $computeLabel • ${threads}T • Auto-VAD v4.0",
            "已应用智能配置：极速双模 ($asrShort) • OPUS-MT • $computeLabel • ${threads}T • Auto-VAD v4.0"
        )
    }

    class DualVadHandle(
        private val hub: DesktopEngineHub,
        private val sileroVad: SileroVadEngine?,
        @Volatile private var fireRedVad: FireRedVadEngine? = null
    ) : java.io.Closeable {
        private val energyFallback by lazy { EnergyVadDetector(sampleRate = 16_000) }
        private val switchLock = Any()
        @Volatile private var lastWasChant = false
        @Volatile private var fireRedLoadFailed = false

        fun activeLabel(isChant: Boolean): String = when {
            isChant && !fireRedLoadFailed -> "FireRedVAD (聖歌/合唱)"
            isChant -> "自適應能量 VAD (FireRed 失敗)"
            sileroVad != null -> "Silero VAD v5"
            else -> "自適應能量 VAD"
        }

        fun predict(frame: FloatArray, isChant: Boolean): Float {
            if (isChant) {
                val fr = synchronized(switchLock) {
                    if (!lastWasChant) {
                        lastWasChant = true
                        fireRedVad?.reset()
                    }
                    fireRedVad ?: if (fireRedLoadFailed) null else runCatching {
                        val target = hub.extractFireRedVadResource()
                        FireRedVadEngine(target).also { fireRedVad = it }
                    }.onFailure {
                        fireRedLoadFailed = true
                    }.getOrNull()
                }
                return fr?.predictSpeechProbability(frame) ?: energyFallback.adaptiveSpeechProbability(frame)
            }
            synchronized(switchLock) {
                if (lastWasChant) {
                    lastWasChant = false
                    sileroVad?.reset()
                }
            }
            return sileroVad?.predictSpeechProbability(frame) ?: energyFallback.adaptiveSpeechProbability(frame)
        }

        override fun close() {
            synchronized(switchLock) {
                runCatching { fireRedVad?.close() }
                fireRedVad = null
            }
            runCatching { sileroVad?.close() }
        }
    }

    suspend fun openFireRedVadOrNull(): FireRedVadEngine? = withContext(Dispatchers.IO) {
        runCatching {
            val target = extractFireRedVadResource()
            FireRedVadEngine(target)
        }.getOrNull()
    }

    fun extractFireRedVadResource(targetDir: File = DesktopPlatform.vadDir()): File {
        targetDir.mkdirs()
        val dest = File(targetDir, "firered_vad.onnx")
        if (!dest.isFile || dest.length() < 500_000L) {
            val tmp = File(targetDir, "firered_vad.onnx.tmp")
            val stream = DesktopEngineHub::class.java.classLoader.getResourceAsStream("vad/firered_vad.onnx")
                ?: error("Missing classpath resource vad/firered_vad.onnx")
            stream.use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }
        return dest
    }

    suspend fun openSileroVadOrNull(): SileroVadEngine? = withContext(Dispatchers.IO) {
        runCatching {
            val target = extractSileroVadResource()
            SileroVadEngine(target)
        }.getOrNull()
    }

    fun extractSileroVadResource(targetDir: File = DesktopPlatform.vadDir()): File {
        val cached = vadModelFile
        if (cached != null && cached.isFile && cached.length() > 100_000L && cached.parentFile == targetDir) {
            return cached
        }
        targetDir.mkdirs()
        val dest = File(targetDir, "silero_vad.onnx")
        if (!dest.isFile || dest.length() < 100_000L) {
            val tmp = File(targetDir, "silero_vad.onnx.tmp")
            val stream = DesktopEngineHub::class.java.classLoader.getResourceAsStream("vad/silero_vad.onnx")
                ?: error("Missing classpath resource vad/silero_vad.onnx")
            stream.use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }
        vadModelFile = dest
        return dest
    }

    fun createDualSegmenter(dualVad: DualVadHandle): Pair<LiveSpeechSegmenter, String> {
        val cfg = currentVadConfig(forceRefresh = true)
        val isChantInit = cfg.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
        lateinit var seg: LiveSpeechSegmenter
        seg = LiveSpeechSegmenter(
            config = cfg,
            speechProbProvider = { frame ->
                val isChantNow = seg.config.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
                dualVad.predict(frame, isChantNow)
            }
        )
        return seg to dualVad.activeLabel(isChantInit)
    }

    fun createSegmenter(sileroVad: SileroVadEngine?): Pair<LiveSpeechSegmenter, String> {
        return if (sileroVad != null) {
            LiveSpeechSegmenter(
                config = currentVadConfig(forceRefresh = true),
                speechProbProvider = { frame -> sileroVad.predictSpeechProbability(frame) }
            ) to "Silero VAD v5"
        } else {
            val fallback = EnergyVadDetector(sampleRate = 16_000)
            LiveSpeechSegmenter(
                config = currentVadConfig(forceRefresh = true),
                speechProbProvider = { frame -> fallback.adaptiveSpeechProbability(frame) }
            ) to "自適應能量 VAD"
        }
    }

    private sealed interface SessionAttempt {
        val displayLabel: String

        data class Cpu(override val displayLabel: String) : SessionAttempt
        data class CoreMl(override val displayLabel: String) : SessionAttempt
        data class LegacyDirectMl(override val displayLabel: String) : SessionAttempt
        data class LegacyCuda(override val displayLabel: String) : SessionAttempt
        data class Plugin(
            val pack: DesktopGpuPluginPack,
            val enableCudnn: Boolean = true,
            override val displayLabel: String
        ) : SessionAttempt
    }

    private fun buildSessionAttempts(
        variant: DesktopModelVariant,
        epMode: DesktopExecutionProvider,
        preferredAdapterKey: String,
        preferredCudaMajor: Int,
        detectedGpus: List<DetectedGpuAdapter>,
        cudaInfo: SystemCudaRuntimeInfo
    ): List<SessionAttempt> {
        val attempts = ArrayList<SessionAttempt>()
        val isInt8Model = variant == DesktopModelVariant.COHERE_2_NANO_INT8 ||
            variant == DesktopModelVariant.COHERE_2_FULL_INT8
        val preferredAdapter = if (preferredAdapterKey != "auto") {
            detectedGpus.firstOrNull { it.adapterKey == preferredAdapterKey }
        } else {
            null
        }
        val topVendor = preferredAdapter?.vendor
            ?: DesktopGpuRuntimeManager.sortAndRankAdapters(detectedGpus)
                .firstOrNull { !it.isSoftware }?.vendor

        fun addCudaAttempts(requireInstalledAndRuntime: Boolean) {
            val orderedPacks = when (preferredCudaMajor) {
                12 -> listOf(DesktopGpuPluginPack.CUDA_12, DesktopGpuPluginPack.CUDA_13)
                13 -> listOf(DesktopGpuPluginPack.CUDA_13, DesktopGpuPluginPack.CUDA_12)
                else -> when {
                    cudaInfo.hasCuda13 -> listOf(DesktopGpuPluginPack.CUDA_13, DesktopGpuPluginPack.CUDA_12)
                    else -> listOf(DesktopGpuPluginPack.CUDA_12, DesktopGpuPluginPack.CUDA_13)
                }
            }
            for (pack in orderedPacks) {
                val installed = DesktopGpuRuntimeManager.isPluginInstalled(pack)
                val runtimeOk = if (pack == DesktopGpuPluginPack.CUDA_13) cudaInfo.hasCuda13 else cudaInfo.hasCuda12
                if (requireInstalledAndRuntime && (!installed || !runtimeOk)) continue
                if (!installed) continue
                if (cudaInfo.hasCudnn9) {
                    attempts.add(SessionAttempt.Plugin(pack, enableCudnn = true, displayLabel = "${pack.id.uppercase()} (cuDNN 9)"))
                    attempts.add(SessionAttempt.Plugin(pack, enableCudnn = false, displayLabel = "${pack.id.uppercase()} (No cuDNN)"))
                } else {
                    attempts.add(SessionAttempt.Plugin(pack, enableCudnn = false, displayLabel = "${pack.id.uppercase()} (No cuDNN)"))
                }
            }
            if (DesktopPlatform.availableOrtProviders.contains(OrtProvider.CUDA)) {
                attempts.add(SessionAttempt.LegacyCuda("CUDA"))
            }
        }

        fun addOpenVinoAttempt(onlyIfInstalled: Boolean) {
            if (!onlyIfInstalled || DesktopGpuRuntimeManager.isPluginInstalled(DesktopGpuPluginPack.OPENVINO)) {
                attempts.add(SessionAttempt.Plugin(DesktopGpuPluginPack.OPENVINO, displayLabel = "Intel OpenVINO"))
            }
        }

        fun addWebGpuAttempt(onlyIfInstalled: Boolean) {
            if (!onlyIfInstalled || DesktopGpuRuntimeManager.isPluginInstalled(DesktopGpuPluginPack.WEBGPU)) {
                attempts.add(SessionAttempt.Plugin(DesktopGpuPluginPack.WEBGPU, displayLabel = "WebGPU (DX12)"))
            }
        }

        when (epMode) {
            DesktopExecutionProvider.CPU -> Unit
            DesktopExecutionProvider.COREML -> attempts.add(SessionAttempt.CoreMl("CoreML"))
            DesktopExecutionProvider.DIRECTML -> attempts.add(SessionAttempt.LegacyDirectMl("DirectML"))
            DesktopExecutionProvider.WEBGPU -> addWebGpuAttempt(onlyIfInstalled = false)
            DesktopExecutionProvider.OPENVINO_GPU -> {
                addOpenVinoAttempt(onlyIfInstalled = false)
                addWebGpuAttempt(onlyIfInstalled = true)
            }
            DesktopExecutionProvider.CUDA -> {
                addCudaAttempts(requireInstalledAndRuntime = false)
                if (DesktopPlatform.currentOs == DesktopOs.WINDOWS) {
                    addWebGpuAttempt(onlyIfInstalled = true)
                }
            }
            DesktopExecutionProvider.GPU_AUTO -> {
                when (DesktopPlatform.currentOs) {
                    DesktopOs.MACOS -> attempts.add(SessionAttempt.CoreMl("CoreML"))
                    DesktopOs.WINDOWS -> {
                        // INT8 quantized models ping-pong heavily across PCIe on WebGPU; prefer CUDA/OpenVINO or fast AVX2/VNNI CPU.
                        when (topVendor) {
                            GpuVendor.NVIDIA -> {
                                addCudaAttempts(requireInstalledAndRuntime = true)
                                if (!isInt8Model) addWebGpuAttempt(onlyIfInstalled = true)
                                addOpenVinoAttempt(onlyIfInstalled = true)
                            }
                            GpuVendor.INTEL -> {
                                addOpenVinoAttempt(onlyIfInstalled = true)
                                if (!isInt8Model) addWebGpuAttempt(onlyIfInstalled = true)
                            }
                            GpuVendor.AMD -> {
                                if (!isInt8Model) addWebGpuAttempt(onlyIfInstalled = true)
                            }
                            else -> {
                                addCudaAttempts(requireInstalledAndRuntime = true)
                                addOpenVinoAttempt(onlyIfInstalled = true)
                                if (!isInt8Model) addWebGpuAttempt(onlyIfInstalled = true)
                            }
                        }
                    }
                    DesktopOs.LINUX -> {
                        if (DesktopPlatform.availableOrtProviders.contains(OrtProvider.CUDA)) {
                            attempts.add(SessionAttempt.LegacyCuda("CUDA"))
                        }
                    }
                }
            }
        }
        attempts.add(SessionAttempt.Cpu("CPU"))
        return attempts
    }

    suspend fun loadModel(
        variant: DesktopModelVariant,
        epMode: DesktopExecutionProvider,
        threads: Int
    ): Result<Pair<CohereTranscribeEngine, String?>> = engineMutex.withLock {
        val lang = _uiLanguage.value.resolve()
        val paths = variant.resolvePaths(customDirOverride = prefs.customModelDir)
        if (paths == null || !variant.isDownloaded(customDirOverride = prefs.customModelDir)) {
            return Result.failure(
                IllegalStateException(
                    pickText(
                        lang,
                        "找不到 ${variant.displayName(lang)} 的完整模型檔案",
                        "Incomplete model files for ${variant.displayName(lang)}",
                        "${variant.displayName(lang)} のモデルファイルが不完全です",
                        "${variant.displayName(lang)}의 모델 파일이 완전하지 않습니다",
                        "找不到 ${variant.displayName(lang)} 的完整模型文件"
                    )
                )
            )
        }
        _engineSnapshot.update { it.copy(isLoading = true, loadError = null) }
        return try {
            val outcome = withContext(Dispatchers.IO) {
                engine?.close()
                engine = null

                if (DesktopPlatform.currentOs == DesktopOs.WINDOWS) {
                    if (_detectedGpus.value.isEmpty()) {
                        _detectedGpus.value = DesktopGpuRuntimeManager.detectHostGpus(forceRefresh = false)
                    }
                    _systemCudaInfo.value = DesktopGpuRuntimeManager.detectSystemCudaRuntime()
                }

                val detectedGpus = _detectedGpus.value
                val cudaInfo = _systemCudaInfo.value
                val preferredAdapterKey = prefs.preferredGpuAdapterKey
                val attempts = buildSessionAttempts(
                    variant = variant,
                    epMode = epMode,
                    preferredAdapterKey = preferredAdapterKey,
                    preferredCudaMajor = prefs.preferredCudaMajor,
                    detectedGpus = detectedGpus,
                    cudaInfo = cudaInfo
                )

                var createdEngine: CohereTranscribeEngine? = null
                var usedAttempt: SessionAttempt? = null
                var firstFailureReason: String? = null

                for (attempt in attempts) {
                    try {
                        val cfg = buildSessionConfigForAttempt(
                            attempt = attempt,
                            threads = threads,
                            preferredAdapterKey = preferredAdapterKey,
                            detectedGpus = detectedGpus
                        )
                        createdEngine = CohereTranscribeEngine(paths, cfg)
                        usedAttempt = attempt
                        break
                    } catch (t: Throwable) {
                        if (attempt is SessionAttempt.Cpu) {
                            throw t
                        }
                        if (firstFailureReason == null) {
                            firstFailureReason = "${attempt.displayLabel}: ${t.message?.take(90).orEmpty()}"
                        }
                    }
                }

                val finalEngine = createdEngine ?: error("Failed to initialize any inference backend")
                runCatching { finalEngine.warmUp() }
                val used = usedAttempt ?: SessionAttempt.Cpu("CPU")

                val notice = when {
                    epMode != DesktopExecutionProvider.CPU && used is SessionAttempt.Cpu && firstFailureReason != null -> {
                        pickText(
                            lang,
                            "${epMode.displayName(lang)} 無法啟用（$firstFailureReason），已自動回退 CPU",
                            "${epMode.displayName(lang)} unavailable ($firstFailureReason); fell back to CPU",
                            "${epMode.displayName(lang)} を利用できません（$firstFailureReason）。CPU に切り替えました",
                            "${epMode.displayName(lang)} 사용 불가 ($firstFailureReason) — CPU로 전환됨",
                            "${epMode.displayName(lang)} 无法启用（$firstFailureReason），已自动回退 CPU"
                        )
                    }
                    epMode != DesktopExecutionProvider.CPU && used is SessionAttempt.Cpu -> {
                        pickText(
                            lang,
                            "${epMode.displayName(lang)} 尚未就緒（請先在設定下載對應 GPU 插件），已自動使用 CPU",
                            "${epMode.displayName(lang)} not ready (download plugin in Settings); using CPU",
                            "${epMode.displayName(lang)} が未準備です（設定からプラグインを取得）。CPU で起動しました",
                            "${epMode.displayName(lang)} 준비되지 않음 (설정에서 플러그인 다운로드) — CPU 사용 중",
                            "${epMode.displayName(lang)} 尚未就绪（请先在设置下载对应 GPU 插件），已自动使用 CPU"
                        )
                    }
                    used is SessionAttempt.Plugin && used.pack == DesktopGpuPluginPack.WEBGPU &&
                        (variant == DesktopModelVariant.COHERE_2_NANO_INT8 || variant == DesktopModelVariant.COHERE_2_FULL_INT8) -> {
                        pickText(
                            lang,
                            "已啟用 WebGPU 加速；提示：INT8 模型部分算子會回退 CPU，改下載 Nano 450M FP32 (GPU) 可獲最佳顯卡加速。",
                            "WebGPU enabled. Tip: INT8 models partially fall back to CPU — download Nano 450M FP32 (GPU) for full GPU speedup.",
                            "WebGPU 有効。ヒント：INT8 は一部 CPU に戻るため、Nano 450M FP32 (GPU) 推奨です。",
                            "WebGPU 활성화됨. 팁: INT8 모델은 일부 CPU로 폴백되므로 Nano 450M FP32 (GPU)를 권장합니다.",
                            "已启用 WebGPU 加速；提示：INT8 模型部分算子会回退 CPU，改下载 Nano 450M FP32 (GPU) 可获最佳显卡加速。"
                        )
                    }
                    firstFailureReason != null && used !is SessionAttempt.Cpu -> {
                        pickText(
                            lang,
                            "已切換至 ${finalEngine.metadata.providerLabel}（前一個後端失敗：$firstFailureReason）",
                            "Switched to ${finalEngine.metadata.providerLabel} (previous failed: $firstFailureReason)",
                            "${finalEngine.metadata.providerLabel} に切り替えました（前のバックエンド失敗: $firstFailureReason）",
                            "${finalEngine.metadata.providerLabel}(으)로 전환됨 (이전 실패: $firstFailureReason)",
                            "已切换至 ${finalEngine.metadata.providerLabel}（前一个后端失败：$firstFailureReason）"
                        )
                    }
                    else -> null
                }
                finalEngine to notice
            }
            val (newEngine, notice) = outcome
            engine = newEngine
            lastAsrUsedMs = System.currentTimeMillis()
            prefs.selectedModelVariant = variant
            _engineSnapshot.value = EngineSessionSnapshot(
                activeVariant = variant,
                activeProviderLabel = newEngine.metadata.providerLabel,
                isLoading = false,
                loadError = notice
            )
            refreshMemorySnapshot()
            Result.success(outcome)
        } catch (t: Throwable) {
            _engineSnapshot.value = EngineSessionSnapshot(
                activeVariant = null,
                activeProviderLabel = "",
                isLoading = false,
                loadError = t.message ?: "Model load failed"
            )
            refreshMemorySnapshot()
            Result.failure(t)
        }
    }

    suspend fun unloadModel() = engineMutex.withLock {
        withContext(Dispatchers.IO) {
            engine?.close()
            engine = null
            lastAsrUsedMs = 0L
        }
        _engineSnapshot.value = EngineSessionSnapshot()
        refreshMemorySnapshot()
    }

    private fun buildSessionConfigForAttempt(
        attempt: SessionAttempt,
        threads: Int,
        preferredAdapterKey: String,
        detectedGpus: List<DetectedGpuAdapter>
    ): SessionConfig {
        val spin = prefs.cpuAllowSpinning
        return when (attempt) {
            is SessionAttempt.Cpu -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "CPU (${threads}T${if (spin) " Spin" else ""})"
            )
            is SessionAttempt.CoreMl -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "CoreML ANE/GPU (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.addCoreML(EnumSet.of(CoreMLFlags.CPU_AND_GPU))
                }
            )
            is SessionAttempt.LegacyDirectMl -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "DirectML GPU (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.setMemoryPatternOptimization(false)
                    opts.addDirectML(0)
                }
            )
            is SessionAttempt.LegacyCuda -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "CUDA GPU (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.setMemoryPatternOptimization(false)
                    opts.addCUDA(0)
                }
            )
            is SessionAttempt.Plugin -> {
                val devices = DesktopGpuRuntimeManager.ensurePluginRegistered(attempt.pack).getOrThrow()
                val selectedDevice = DesktopGpuRuntimeManager.selectBestEpDevice(
                    epDevices = devices,
                    pack = attempt.pack,
                    preferredAdapterKey = preferredAdapterKey,
                    detectedGpus = detectedGpus,
                    allowSoftwareFallback = false
                ) ?: error("No hardware GPU device exposed by ${attempt.pack.epName}")

                val adapterLabel = DesktopGpuRuntimeManager.resolveAdapterLabelForEpDevice(selectedDevice, detectedGpus)
                val prefix = when (attempt.pack) {
                    DesktopGpuPluginPack.WEBGPU -> "WebGPU"
                    DesktopGpuPluginPack.OPENVINO -> "OpenVINO GPU"
                    DesktopGpuPluginPack.CUDA_12 -> if (attempt.enableCudnn) "CUDA 12" else "CUDA 12 (No cuDNN)"
                    DesktopGpuPluginPack.CUDA_13 -> if (attempt.enableCudnn) "CUDA 13" else "CUDA 13 (No cuDNN)"
                }
                val epOptions = DesktopGpuRuntimeManager.buildProviderOptions(attempt.pack, enableCudnn = attempt.enableCudnn)
                SessionConfig(
                    numThreads = threads,
                    allowSpinning = spin,
                    providerLabel = "$prefix • $adapterLabel",
                    extraSessionOptions = { opts ->
                        opts.setMemoryPatternOptimization(false)
                        opts.addExecutionProvider(listOf(selectedDevice), epOptions)
                    }
                )
            }
        }
    }

    suspend fun loadTranslationModel(
        variant: LocalTranslationModelVariant = prefs.selectedTranslationModelVariant,
        threads: Int = prefs.numThreads
    ): Result<LocalOnnxTranslationEngine> {
        val result = translationRouter.localOnnx.loadModel(
            variant = variant,
            numThreads = threads,
            customDirOverride = prefs.customTranslationModelDir
        )
        if (result.isSuccess) {
            prefs.selectedTranslationModelVariant = variant
            lastTranslatorUsedMs = System.currentTimeMillis()
        }
        refreshMemorySnapshot()
        return result
    }

    suspend fun unloadTranslationModel() {
        translationRouter.localOnnx.unloadModel()
        refreshMemorySnapshot()
    }

    suspend fun translateText(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        isInterim: Boolean = false,
        lowLatencyMode: Boolean = false,
        bypassOnlineCooldown: Boolean = false,
        bypassCache: Boolean = false
    ): TranslationOutput {
        val txThreads = if (lowLatencyMode) (prefs.numThreads / 2).coerceIn(2, 4) else prefs.numThreads
        val out = translationRouter.translate(
            DesktopTranslationRouter.RouteRequest(
                text = text,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                backend = prefs.translatorBackend,
                convertChineseToTraditional = prefs.convertChineseToTraditional,
                ggufVariant = prefs.selectedGgufModelVariant,
                customGgufPath = prefs.customGgufModelPath,
                ggufUseGpu = prefs.ggufUseGpu,
                ct2PreferredMode = prefs.ct2PreferredMode,
                customCt2ModelDir = prefs.customCt2ModelDir,
                localLlmEndpoint = prefs.localLlmEndpoint,
                localLlmModel = prefs.localLlmModel,
                apiEndpoint = prefs.apiEndpoint,
                apiKey = prefs.apiKey,
                apiModel = prefs.apiModel,
                isInterim = isInterim,
                lowLatencyMode = lowLatencyMode,
                bypassOnlineCooldown = bypassOnlineCooldown,
                numThreads = txThreads,
                bypassCache = bypassCache,
                glossaryEntries = currentGlossaryEntries(),
                glossaryHash = currentGlossaryHash(),
                chantMode = (prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT)
            )
        )
        lastTranslatorUsedMs = System.currentTimeMillis()
        val curTxLabel = currentLoadedTranslatorLabel()
        if (curTxLabel != lastNotifiedTxLabel) {
            lastNotifiedTxLabel = curTxLabel
            refreshMemorySnapshot()
        }
        return out
    }

    fun refreshSenseVoiceState() {
        val downloaded = com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded()
        _senseVoiceState.update { it.copy(isDownloaded = downloaded, isLoaded = senseVoiceEngine != null) }
    }

    suspend fun downloadSenseVoice(): Result<Unit> = withContext(Dispatchers.IO) {
        val pack = com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8
        if (pack.isDownloaded()) {
            refreshSenseVoiceState()
            return@withContext Result.success(Unit)
        }
        senseVoiceCancelDownload.set(false)
        _senseVoiceState.update { it.copy(isDownloading = true, downloadProgress = 0f, error = null) }
        val http = okhttp3.OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
        try {
            val dir = pack.directory()
            val totalExpected = pack.files.sumOf { it.expectedSizeBytes }.coerceAtLeast(1L)
            var completedBytes = 0L
            for (spec in pack.files) {
                val target = File(dir, spec.fileName)
                if (target.isFile && target.length() >= spec.expectedSizeBytes * 95L / 100L) {
                    completedBytes += target.length()
                    continue
                }
                val part = File(dir, "${spec.fileName}.part")
                val req = okhttp3.Request.Builder().url(spec.url).build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code} downloading ${spec.fileName}")
                    val body = resp.body ?: error("Empty body downloading ${spec.fileName}")
                    val buf = ByteArray(64 * 1024)
                    var fileBytes = 0L
                    FileOutputStream(part).use { out ->
                        body.byteStream().use { inp ->
                            while (true) {
                                if (senseVoiceCancelDownload.get()) throw CancellationException("Cancelled")
                                val n = inp.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                fileBytes += n
                                val frac = ((completedBytes + fileBytes).toFloat() / totalExpected.toFloat()).coerceIn(0f, 0.99f)
                                _senseVoiceState.update { it.copy(downloadProgress = frac) }
                            }
                        }
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    completedBytes += fileBytes
                }
            }
            _senseVoiceState.update {
                it.copy(isDownloaded = true, isDownloading = false, downloadProgress = 1f, error = null)
            }
            Result.success(Unit)
        } catch (t: Throwable) {
            _senseVoiceState.update {
                it.copy(isDownloading = false, error = if (t is CancellationException) null else (t.message ?: "Download failed"))
            }
            Result.failure(t)
        }
    }

    fun cancelSenseVoiceDownload() {
        senseVoiceCancelDownload.set(true)
    }

    suspend fun loadSenseVoice(threads: Int = (prefs.numThreads / 2).coerceIn(2, 4)): Result<Unit> = senseVoiceMutex.withLock {
        if (senseVoiceEngine != null) return@withLock Result.success(Unit)
        val paths = com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.resolvePaths()
            ?: return@withLock Result.failure(IllegalStateException("SenseVoice-Small INT8 not downloaded"))
        _senseVoiceState.update { it.copy(isLoading = true, error = null) }
        return@withLock try {
            val created = withContext(Dispatchers.IO) {
                com.cohere.transcribe.core.SenseVoiceEngine(
                    modelPaths = paths,
                    numThreads = threads.coerceIn(1, 4),
                    allowSpinning = false
                )
            }
            senseVoiceEngine = created
            _senseVoiceState.update { it.copy(isDownloaded = true, isLoaded = true, isLoading = false, error = null) }
            refreshMemorySnapshot()
            Result.success(Unit)
        } catch (t: Throwable) {
            _senseVoiceState.update { it.copy(isLoading = false, error = t.message ?: "Load failed") }
            Result.failure(t)
        }
    }

    suspend fun ensureSenseVoiceLoaded(): Result<Unit> = loadSenseVoice()

    suspend fun unloadSenseVoice() = senseVoiceMutex.withLock {
        val old = senseVoiceEngine
        senseVoiceEngine = null
        runCatching { old?.close() }
        _senseVoiceState.update { it.copy(isLoaded = false, isLoading = false) }
        refreshMemorySnapshot()
    }

    suspend fun deleteSenseVoice() {
        unloadSenseVoice()
        val dir = File(DesktopPlatform.modelsRootDir(), com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.id)
        withContext(Dispatchers.IO) { runCatching { dir.deleteRecursively() } }
        _senseVoiceState.update { it.copy(isDownloaded = false, isLoaded = false, downloadProgress = 0f, error = null) }
    }

    private fun currentLoadedTranslatorLabel(): String = when {
        embeddedGguf.isRunning -> embeddedGguf.snapshot.value.activeBackendLabel
        ctranslate2.isRunning -> ctranslate2.snapshot.value.loadedPack?.shortBadgeZh ?: "CTranslate2"
        translationRouter.localOnnx.isLoaded -> translationRouter.localOnnx.snapshot.value.activeLabel
        marianTranslator.hasLoadedSessions -> "MarianMT ONNX"
        else -> ""
    }

    suspend fun transcribeOnly(
        samples: FloatArray,
        sourceLanguage: CohereLanguage = prefs.sourceLanguage,
        transcriptMode: TranscriptMode = prefs.transcriptMode,
        convertTraditional: Boolean = prefs.convertChineseToTraditional,
        maxTokensCap: Int? = null,
        forceRepetitionGuard: Boolean = false,
        onPartialText: ((String) -> Unit)? = null,
        onFirstToken: ((Long) -> Unit)? = null,
        onChunkProgress: ((Int, Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
        chantMode: Boolean = (prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT),
        allowBlankWsolaRetry: Boolean = false
    ): AsrOnlyResult? {
        val currentEngine = engine ?: return null
        lastAsrUsedMs = System.currentTimeMillis()
        val useRepGuard = prefs.enableRepetitionGuard || forceRepetitionGuard
        val useSanitizer = prefs.enableTranscriptSanitizer
        val convertPartialTw = convertTraditional || prefs.targetLanguage == TargetLanguage.ZH_TW
        val wrappedPartial: ((String) -> Unit)? = if (onPartialText != null) {
            { partial ->
                val outPartial = if (
                    partial.isNotEmpty() &&
                    convertPartialTw &&
                    ScriptLanguageResolver.isPureChineseCandidate(partial, sourceLanguage)
                ) {
                    OpenCcResourceLoader.toTraditional(partial)
                } else {
                    partial
                }
                onPartialText(outPartial)
            }
        } else {
            null
        }
        val effectiveSamples = if (chantMode) {
            ChantAudioPreprocessor.preprocessForChant(samples)
        } else {
            samples
        }
        var asrResult = withContext(Dispatchers.Default) {
            currentEngine.transcribe(
                audioSamples = effectiveSamples,
                language = sourceLanguage,
                mode = transcriptMode,
                onPartialText = wrappedPartial,
                isCancelled = isCancelled,
                onFirstToken = onFirstToken,
                onChunkProgress = onChunkProgress,
                enableRepetitionGuard = useRepGuard,
                maxTokensCap = maxTokensCap,
                chantMode = chantMode
            )
        }
        if (chantMode && allowBlankWsolaRetry && asrResult.text.isBlank() && isCancelled?.invoke() != true) {
            val compressed = ChantAudioPreprocessor.timeCompressWsola(effectiveSamples, rate = 1.35f)
            if (compressed !== effectiveSamples) {
                asrResult = withContext(Dispatchers.Default) {
                    currentEngine.transcribe(
                        audioSamples = compressed,
                        language = sourceLanguage,
                        mode = transcriptMode,
                        onPartialText = wrappedPartial,
                        isCancelled = isCancelled,
                        onFirstToken = onFirstToken,
                        onChunkProgress = onChunkProgress,
                        enableRepetitionGuard = useRepGuard,
                        maxTokensCap = maxTokensCap,
                        chantMode = true
                    )
                }
            }
        }
        var cleanRaw = if (useSanitizer) TranscriptSanitizer.clean(asrResult.text) else asrResult.text.trim()
        if (cleanRaw.isNotEmpty() && (
                chantMode ||
                    sourceLanguage == CohereLanguage.LA ||
                    sourceLanguage == CohereLanguage.IT ||
                    sourceLanguage == CohereLanguage.AUTO
                )
        ) {
            LiturgicalChantAligner.align(cleanRaw, chantMode = (chantMode || sourceLanguage == CohereLanguage.LA))?.let { hit ->
                cleanRaw = hit.canonicalLatin
            }
        }
        val displayTranscript = if (
            cleanRaw.isNotEmpty() &&
            convertPartialTw &&
            ScriptLanguageResolver.isPureChineseCandidate(cleanRaw, sourceLanguage)
        ) {
            OpenCcResourceLoader.toTraditional(cleanRaw)
        } else {
            cleanRaw
        }
        return AsrOnlyResult(
            asrResult = asrResult,
            cleanRawText = cleanRaw,
            displayTranscript = displayTranscript
        )
    }

    suspend fun transcribeAndTranslateDirect(
        samples: FloatArray,
        sourceLanguage: CohereLanguage = prefs.sourceLanguage,
        translationSourceLanguage: CohereLanguage = sourceLanguage,
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        transcriptMode: TranscriptMode = prefs.transcriptMode,
        autoTranslate: Boolean = prefs.autoTranslate,
        convertTraditional: Boolean = prefs.convertChineseToTraditional,
        isInterim: Boolean = false,
        onPartialText: ((String) -> Unit)? = null,
        onFirstToken: ((Long) -> Unit)? = null,
        onChunkProgress: ((Int, Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null
    ): DirectPipelineResult? {
        val asrOnly = transcribeOnly(
            samples = samples,
            sourceLanguage = sourceLanguage,
            transcriptMode = transcriptMode,
            convertTraditional = convertTraditional,
            maxTokensCap = if (isInterim) 48 else null,
            onPartialText = onPartialText,
            onFirstToken = onFirstToken,
            onChunkProgress = onChunkProgress,
            isCancelled = isCancelled
        ) ?: return null

        val asrResult = asrOnly.asrResult
        if (asrOnly.cleanRawText.isBlank()) {
            return DirectPipelineResult(
                asrResult = asrResult,
                displayTranscript = "",
                translatedText = "",
                detectedSourceCode = translationSourceLanguage.code,
                backendLabel = "",
                translateLatencyMs = 0L,
                translationError = null,
                detectedConfidence = 0f
            )
        }

        var translated = ""
        var detected = translationSourceLanguage.code
        var detectedConf = if (translationSourceLanguage != CohereLanguage.AUTO) 1.0f else 0f
        var backendLabel = ""
        var translateMs = 0L
        var txError: String? = null

        if (autoTranslate && isCancelled?.invoke() != true) {
            val txStartNs = System.nanoTime()
            try {
                val out = translateText(
                    text = asrOnly.cleanRawText,
                    sourceLanguage = translationSourceLanguage,
                    targetLanguage = targetLanguage,
                    isInterim = isInterim
                )
                translateMs = max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                translated = out.translatedText
                detected = out.detectedSourceLanguageCode
                detectedConf = out.detectedConfidence
                backendLabel = out.usedBackendLabel
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                translateMs = max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                txError = e.message ?: "翻譯失敗"
            }
        }

        return DirectPipelineResult(
            asrResult = asrResult,
            displayTranscript = asrOnly.displayTranscript,
            translatedText = translated,
            detectedSourceCode = detected,
            backendLabel = backendLabel,
            translateLatencyMs = translateMs,
            translationError = txError,
            detectedConfidence = detectedConf
        )
    }

    /**
     * Runs a realistic end-to-end on-device benchmark:
     * Real Audio Decode -> Silero VAD -> ASR (SenseVoice / Cohere / Dual-Model) -> Cache-Bypassed Translation.
     * Always passes `bypassCache = true` so repeated runs NEVER report fake 1ms cache hits.
     */
    suspend fun runTranslationBenchmark(
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        includeOnline: Boolean = true,
        audioPreset: String = "auto",
        customAudioFile: File? = null
    ): DesktopBenchmarkReport = withContext(Dispatchers.IO) {
        _isBenchmarkRunning.value = true
        val runNumber = benchmarkRunCounter.incrementAndGet()
        val lang = _uiLanguage.value.resolve()
        val activeBackend = prefs.translatorBackend
        val activeCt2Mode = prefs.ct2PreferredMode
        val activeGgufVariant = prefs.selectedGgufModelVariant
        val threads = prefs.numThreads
        val convertTw = prefs.convertChineseToTraditional
        val useGpu = prefs.ggufUseGpu
        val entries = ArrayList<DesktopBenchmarkEntry>()
        val asrResults = ArrayList<DesktopAsrBenchmarkEntry>()

        // Stage 1: Real audio load/decode + Silero VAD pass
        val resolvedPreset = when {
            customAudioFile != null -> "custom"
            audioPreset == "en" || audioPreset == "ja" || audioPreset == "zh" -> audioPreset
            prefs.sourceLanguage == CohereLanguage.JA -> "ja"
            targetLanguage == TargetLanguage.EN -> "zh"
            else -> "en"
        }
        val audioLabel = when (resolvedPreset) {
            "custom" -> customAudioFile?.name ?: "custom.wav"
            "ja" -> pickText(lang, "內建日文語音 (7.2s)", "Built-in JA Speech (7.2s)", "内蔵日本語音声 (7.2s)", "내장 일본어 (7.2s)", "内置日文语音 (7.2s)")
            "zh" -> pickText(lang, "內建中文語音 (5.6s)", "Built-in ZH Speech (5.6s)", "内蔵中国語音声 (5.6s)", "내장 중국어 (5.6s)", "内置中文语音 (5.6s)")
            else -> pickText(lang, "內建英文語音 (7.2s)", "Built-in EN Speech (7.2s)", "内蔵英語音声 (7.2s)", "내장 영어 (7.2s)", "内置英文语音 (7.2s)")
        }
        val decodeStartNs = System.nanoTime()
        val wavSamples: FloatArray
        val audioDurSec: Double
        if (customAudioFile != null && customAudioFile.isFile) {
            val decoded = com.cohere.transcribe.desktop.audio.DesktopMediaDecoder.decodeFile(customAudioFile)
            wavSamples = decoded.samples
            audioDurSec = decoded.samples.size / 16_000.0
        } else {
            val wav = com.cohere.transcribe.core.WavBenchmarkReader.readBundledPreset(resolvedPreset)
            wavSamples = wav.samples
            audioDurSec = wav.durationSec
        }
        // Run real Silero VAD pass over 512-sample frames so decode+VAD time is genuinely measured
        val vad = openSileroVadOrNull()
        try {
            if (vad != null) {
                val frame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
                var pos = 0
                while (pos + frame.size <= wavSamples.size) {
                    System.arraycopy(wavSamples, pos, frame, 0, frame.size)
                    runCatching { vad.predictSpeechProbability(frame) }
                    pos += frame.size
                }
            }
        } finally {
            runCatching { vad?.close() }
        }
        val decodeAndVadMs = max(1L, (System.nanoTime() - decodeStartNs) / 1_000_000L)

        // Stage 2: Real ASR (SenseVoice-Small INT8 + Cohere Transcribe 2.0)
        val srcForAsr = when (resolvedPreset) {
            "ja" -> CohereLanguage.JA
            "zh" -> CohereLanguage.ZH
            "en" -> CohereLanguage.EN
            else -> prefs.sourceLanguage
        }
        var svMs = 0L
        var svTranscript = ""
        val hadSvLoaded = senseVoiceEngine != null
        if (hadSvLoaded || com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded()) {
            try {
                if (!hadSvLoaded) loadSenseVoice((threads / 2).coerceIn(2, 4)).getOrThrow()
                val sv = senseVoiceEngine ?: error("SenseVoice unavailable")
                val svRes = sv.transcribe(wavSamples, srcForAsr)
                svMs = svRes.inferenceTimeMs
                svTranscript = svRes.text.trim()
                asrResults.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = "sensevoice_small_int8",
                        engineName = "SenseVoice-Small INT8",
                        status = DesktopBenchmarkStatus.MEASURED,
                        asrMs = svRes.inferenceTimeMs,
                        ttftMs = svRes.inferenceTimeMs,
                        rtf = svRes.rtf,
                        transcript = svTranscript,
                        note = "${svRes.detectedLanguageCode} • ${svRes.eventTag}"
                    )
                )
            } catch (t: Throwable) {
                asrResults.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = "sensevoice_small_int8",
                        engineName = "SenseVoice-Small INT8",
                        status = DesktopBenchmarkStatus.FAILED,
                        note = t.message?.take(60).orEmpty()
                    )
                )
            } finally {
                if (!hadSvLoaded) unloadSenseVoice()
            }
        } else {
            asrResults.add(
                DesktopAsrBenchmarkEntry(
                    engineId = "sensevoice_small_int8",
                    engineName = "SenseVoice-Small INT8",
                    status = DesktopBenchmarkStatus.NOT_INSTALLED,
                    note = pickText(lang, "未下載 (228 MB)", "Not installed (228 MB)", "未導入 (228 MB)", "미설치 (228 MB)", "未下载 (228 MB)")
                )
            )
        }

        var cohereMs = 0L
        var cohereTranscript = ""
        val curCohere = engine
        if (curCohere != null) {
            try {
                val cRes = curCohere.transcribe(
                    audioSamples = wavSamples,
                    language = srcForAsr,
                    mode = prefs.transcriptMode,
                    enableRepetitionGuard = true
                )
                cohereMs = cRes.inferenceTimeMs
                cohereTranscript = cRes.text.trim()
                asrResults.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = prefs.selectedModelVariant.id,
                        engineName = prefs.selectedModelVariant.displayName(lang),
                        status = DesktopBenchmarkStatus.MEASURED,
                        asrMs = cRes.inferenceTimeMs,
                        ttftMs = cRes.firstTokenLatencyMs,
                        rtf = cRes.rtf,
                        transcript = cohereTranscript,
                        note = cRes.modelInfo.providerLabel
                    )
                )
            } catch (t: Throwable) {
                asrResults.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = prefs.selectedModelVariant.id,
                        engineName = prefs.selectedModelVariant.displayName(lang),
                        status = DesktopBenchmarkStatus.FAILED,
                        note = t.message?.take(60).orEmpty()
                    )
                )
            }
        } else {
            asrResults.add(
                DesktopAsrBenchmarkEntry(
                    engineId = prefs.selectedModelVariant.id,
                    engineName = "Cohere Transcribe 2.0",
                    status = DesktopBenchmarkStatus.NOT_INSTALLED,
                    note = pickText(lang, "請先載入 Cohere 模型", "Load Cohere model first", "先に Cohere を読込", "Cohere 모델 먼저 로드", "请先加载 Cohere 模型")
                )
            )
        }

        if (svMs > 0L && cohereMs > 0L) {
            asrResults.add(
                DesktopAsrBenchmarkEntry(
                    engineId = "dual_model",
                    engineName = pickText(lang, "雙模型 (SV 首句 + Cohere 精修)", "Dual-Model (SV Draft + Cohere)", "デュアル (SV 先行 + Cohere)", "이중 모델 (SV 초안 + Cohere)", "双模型 (SV 首句 + Cohere 精修)"),
                    status = DesktopBenchmarkStatus.MEASURED,
                    asrMs = svMs,
                    ttftMs = svMs,
                    rtf = if (audioDurSec > 0.0) (svMs / 1000.0) / audioDurSec else 0.0,
                    transcript = cohereTranscript.ifBlank { svTranscript },
                    note = "首句 ${svMs}ms / 精修 ${cohereMs}ms"
                )
            )
        }

        val primaryAsrMs = when {
            prefs.asrExecutionMode == com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING && svMs > 0L -> svMs
            prefs.asrExecutionMode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL && svMs > 0L -> svMs
            prefs.asrExecutionMode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL && svMs > 0L -> svMs
            cohereMs > 0L -> cohereMs
            svMs > 0L -> svMs
            else -> 0L
        }
        val effectiveTranscript = when {
            cohereTranscript.isNotBlank() -> cohereTranscript
            svTranscript.isNotBlank() -> svTranscript
            resolvedPreset == "ja" -> "うちの中学は弁当制で、持っていけない場合は、50円の学校販売のパンを買う。"
            resolvedPreset == "zh" -> "開飯時間早上9點至下午5點。"
            else -> "The tribal chieftain called for the boy, and presented him with fifty pieces of gold."
        }
        val sampleSrc = when (resolvedPreset) {
            "ja" -> CohereLanguage.JA
            "zh" -> CohereLanguage.ZH
            "en" -> CohereLanguage.EN
            else -> CohereLanguage.AUTO
        }
        val txTarget = if (sampleSrc == CohereLanguage.ZH && targetLanguage == TargetLanguage.ZH_TW) {
            TargetLanguage.EN
        } else {
            targetLanguage
        }
        val samples = listOf(sampleSrc to effectiveTranscript)

        suspend fun measureEngine(
            id: DesktopGuideEngineId,
            block: suspend (CohereLanguage, String) -> TranslationOutput,
            cleanup: suspend () -> Unit = {}
        ): DesktopBenchmarkEntry {
            val guide = DesktopModelGuideCatalog.engineGuide(id, lang)
            return try {
                // Warmup uses a distinct token with bypassCache=true so real sentence is ALWAYS cold-translated!
                runCatching { block(sampleSrc, if (sampleSrc == CohereLanguage.JA) "テスト。" else if (sampleSrc == CohereLanguage.ZH) "你好。" else "Ready.") }
                var totalMs = 0L
                var totalChars = 0
                var lastSample = ""
                for ((src, text) in samples) {
                    val t0 = System.nanoTime()
                    val out = block(src, text)
                    val elapsedMs = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                    totalMs += elapsedMs
                    totalChars += out.translatedText.length.coerceAtLeast(1)
                    if (lastSample.isBlank()) lastSample = out.translatedText
                }
                val avgMs = (totalMs / samples.size).coerceAtLeast(1L)
                val charsPerSec = totalChars / (totalMs.coerceAtLeast(1L) / 1000.0)
                val e2eMs = decodeAndVadMs + primaryAsrMs + avgMs
                DesktopBenchmarkEntry(
                    engineId = id,
                    engineName = guide.title,
                    status = DesktopBenchmarkStatus.MEASURED,
                    avgLatencyMs = avgMs,
                    charsPerSec = charsPerSec,
                    sampleTranslation = lastSample,
                    e2eLatencyMs = e2eMs,
                    note = when {
                        avgMs < 150L -> pickText(lang, "極速 (<150ms • 無快取)", "Ultra Fast (uncached)", "超高速 (非キャッシュ)", "초고속 (비캐시)", "极速 (<150ms • 无缓存)")
                        avgMs < 450L -> pickText(lang, "流暢 (150–450ms • 無快取)", "Smooth (uncached)", "快適 (非キャッシュ)", "쾌적 (비캐시)", "流畅 (150–450ms • 无缓存)")
                        avgMs < 900L -> pickText(lang, "一般 (450–900ms • 無快取)", "Moderate (uncached)", "標準 (非キャッシュ)", "보통 (비캐시)", "一般 (450–900ms • 无缓存)")
                        else -> pickText(lang, "偏慢 (>900ms • 無快取)", "Heavy (uncached)", "やや遅い (非キャッシュ)", "다소 느림 (비캐시)", "偏慢 (>900ms • 无缓存)")
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DesktopBenchmarkEntry(
                    engineId = id,
                    engineName = guide.title,
                    status = DesktopBenchmarkStatus.FAILED,
                    note = e.message?.take(80).orEmpty()
                )
            } finally {
                runCatching { cleanup() }
            }
        }

        try {
            // 1. OPUS-MT (CTranslate2)
            val opusGuide = DesktopModelGuideCatalog.engineGuide(DesktopGuideEngineId.OPUS_MT_CT2, lang)
            val opusReady = ctranslate2.installedPacks.value.any { !it.isMultilingual }
            if (!opusReady) {
                entries.add(
                    DesktopBenchmarkEntry(
                        engineId = DesktopGuideEngineId.OPUS_MT_CT2,
                        engineName = opusGuide.title,
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "請點擊「一鍵全裝 17 組 OPUS-MT 語言包」", "Install the 17-pack OPUS-MT bundle first", "17パック一括導入を実行してください", "OPUS-MT 17개 일괄 설치 필요", "请点击「一键全装 17 组 OPUS-MT」")
                    )
                )
            } else {
                val keepCt2 = activeBackend == DesktopTranslatorBackend.CTRANSLATE2
                entries.add(
                    measureEngine(
                        id = DesktopGuideEngineId.OPUS_MT_CT2,
                        block = { src, text ->
                            ctranslate2.translate(
                                text = text,
                                sourceLanguage = src,
                                targetLanguage = txTarget,
                                preferredMode = "opus_mt",
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                numThreads = threads,
                                bypassCache = true
                            )
                        },
                        cleanup = { if (!keepCt2) ctranslate2.unload() }
                    )
                )
            }

            // 2. M2M100-418M (CTranslate2)
            val m2mGuide = DesktopModelGuideCatalog.engineGuide(DesktopGuideEngineId.M2M100_CT2, lang)
            val m2mReady = Ct2ModelPack.M2M100_418M in ctranslate2.installedPacks.value
            if (!m2mReady) {
                entries.add(
                    DesktopBenchmarkEntry(
                        engineId = DesktopGuideEngineId.M2M100_CT2,
                        engineName = m2mGuide.title,
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "尚未下載 M2M100-418M (CT2)", "Download M2M100-418M (CT2)", "M2M100-418M 未導入", "M2M100-418M 미설치", "尚未下载 M2M100-418M (CT2)")
                    )
                )
            } else {
                val keepCt2 = activeBackend == DesktopTranslatorBackend.CTRANSLATE2 && activeCt2Mode == "m2m100"
                entries.add(
                    measureEngine(
                        id = DesktopGuideEngineId.M2M100_CT2,
                        block = { src, text ->
                            ctranslate2.translate(
                                text = text,
                                sourceLanguage = src,
                                targetLanguage = txTarget,
                                preferredMode = "m2m100",
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                numThreads = threads,
                                bypassCache = true
                            )
                        },
                        cleanup = { if (!keepCt2) ctranslate2.unload() }
                    )
                )
            }

            // 3. MarianMT (INT8 ONNX)
            val marianGuide = DesktopModelGuideCatalog.engineGuide(DesktopGuideEngineId.MARIAN_ONNX, lang)
            if (!marianTranslator.hasAnyInstalledPack) {
                entries.add(
                    DesktopBenchmarkEntry(
                        engineId = DesktopGuideEngineId.MARIAN_ONNX,
                        engineName = marianGuide.title,
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "尚未安裝 MarianMT 語言包", "Install MarianMT packs first", "MarianMT 未導入", "MarianMT 미설치", "尚未安装 MarianMT 语言包")
                    )
                )
            } else {
                val keepMarian = activeBackend == DesktopTranslatorBackend.MARIAN_MT
                entries.add(
                    measureEngine(
                        id = DesktopGuideEngineId.MARIAN_ONNX,
                        block = { src, text ->
                            marianTranslator.translate(
                                text = text,
                                sourceLanguage = src,
                                targetLanguage = txTarget,
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                numThreads = threads,
                                bypassCache = true
                            )
                        },
                        cleanup = { if (!keepMarian) marianTranslator.unload() }
                    )
                )
            }

            // 4. NLLB-200 / M2M100 (ONNX)
            val onnxGuide = DesktopModelGuideCatalog.engineGuide(DesktopGuideEngineId.NLLB_M2M_ONNX, lang)
            val downloadedOnnx = LocalTranslationModelVariant.entries.firstOrNull {
                it.isDownloaded(customDirOverride = prefs.customTranslationModelDir)
            }
            if (downloadedOnnx == null) {
                entries.add(
                    DesktopBenchmarkEntry(
                        engineId = DesktopGuideEngineId.NLLB_M2M_ONNX,
                        engineName = onnxGuide.title,
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "尚未下載 NLLB-200 / M2M100 ONNX", "Download NLLB-200 / M2M100 ONNX", "NLLB / M2M100 ONNX 未導入", "NLLB / M2M100 ONNX 미설치", "尚未下载 NLLB-200 / M2M100 ONNX")
                    )
                )
            } else {
                val keepOnnx = activeBackend == DesktopTranslatorBackend.LOCAL_ONNX
                entries.add(
                    measureEngine(
                        id = DesktopGuideEngineId.NLLB_M2M_ONNX,
                        block = { src, text ->
                            if (!translationRouter.localOnnx.isLoaded) {
                                val loadRes = translationRouter.localOnnx.loadModel(
                                    variant = downloadedOnnx,
                                    numThreads = threads,
                                    customDirOverride = prefs.customTranslationModelDir
                                )
                                loadRes.getOrThrow()
                            }
                            translationRouter.localOnnx.translate(
                                text = text,
                                sourceLanguage = src,
                                targetLanguage = txTarget,
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                bypassCache = true
                            )
                        },
                        cleanup = { if (!keepOnnx) translationRouter.localOnnx.unloadModel() }
                    )
                )
            }

            // 5. Hy-MT3 1.8B (GGUF)
            val hyGuide = DesktopModelGuideCatalog.engineGuide(DesktopGuideEngineId.HY_MT3_GGUF, lang)
            val downloadedHy = EmbeddedGgufModelVariant.hyMt3BuiltIn.firstOrNull { it.isDownloaded() }
            if (downloadedHy == null) {
                entries.add(
                    DesktopBenchmarkEntry(
                        engineId = DesktopGuideEngineId.HY_MT3_GGUF,
                        engineName = hyGuide.title,
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "尚未下載 Hy-MT3 1.8B GGUF", "Download Hy-MT3 1.8B GGUF", "Hy-MT3 1.8B 未導入", "Hy-MT3 1.8B 미설치", "尚未下载 Hy-MT3 1.8B GGUF")
                    )
                )
            } else {
                val keepHy = activeBackend == DesktopTranslatorBackend.EMBEDDED_GGUF && activeGgufVariant == downloadedHy
                entries.add(
                    measureEngine(
                        id = DesktopGuideEngineId.HY_MT3_GGUF,
                        block = { src, text ->
                            embeddedGguf.translate(
                                text = text,
                                sourceLanguage = src,
                                targetLanguage = txTarget,
                                variant = downloadedHy,
                                useGpu = useGpu,
                                numThreads = threads,
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                bypassCache = true
                            )
                        },
                        cleanup = { if (!keepHy) embeddedGguf.unload() }
                    )
                )
            }

            // 6. TranslateGemma 4B (GGUF)
            val gemmaGuide = DesktopModelGuideCatalog.engineGuide(DesktopGuideEngineId.TRANSLATEGEMMA_GGUF, lang)
            val gemmaVariant = EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M
            if (!gemmaVariant.isDownloaded()) {
                entries.add(
                    DesktopBenchmarkEntry(
                        engineId = DesktopGuideEngineId.TRANSLATEGEMMA_GGUF,
                        engineName = gemmaGuide.title,
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "尚未下載 TranslateGemma 4B GGUF", "Download TranslateGemma 4B GGUF", "TranslateGemma 4B 未導入", "TranslateGemma 4B 미설치", "尚未下载 TranslateGemma 4B GGUF")
                    )
                )
            } else {
                val keepGemma = activeBackend == DesktopTranslatorBackend.EMBEDDED_GGUF && activeGgufVariant == gemmaVariant
                entries.add(
                    measureEngine(
                        id = DesktopGuideEngineId.TRANSLATEGEMMA_GGUF,
                        block = { src, text ->
                            embeddedGguf.translate(
                                text = text,
                                sourceLanguage = src,
                                targetLanguage = txTarget,
                                variant = gemmaVariant,
                                useGpu = useGpu,
                                numThreads = threads,
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                bypassCache = true
                            )
                        },
                        cleanup = { if (!keepGemma) embeddedGguf.unload() }
                    )
                )
            }

            // 7. Google Online Direct
            if (includeOnline) {
                entries.add(
                    measureEngine(
                        id = DesktopGuideEngineId.GOOGLE_DIRECT,
                        block = { src, text ->
                            translationRouter.googleDirect.translate(
                                text = text,
                                sourceCodeHint = src.code,
                                targetLanguage = txTarget,
                                isInterim = false,
                                bypassCache = true
                            )
                        }
                    )
                )
            }

            val measured = entries.filter { it.status == DesktopBenchmarkStatus.MEASURED }
            val fastOffline = measured
                .filter { it.engineId != DesktopGuideEngineId.GOOGLE_DIRECT && it.avgLatencyMs <= 450L }
                .minByOrNull { it.avgLatencyMs }
            val best = fastOffline ?: measured.minByOrNull { it.avgLatencyMs } ?: entries.firstOrNull {
                it.engineId == DesktopGuideEngineId.OPUS_MT_CT2
            }
            val reason = when {
                fastOffline != null -> pickText(
                    lang,
                    "實測 #$runNumber 推薦：${fastOffline.engineName}（無快取翻譯 ${fastOffline.avgLatencyMs} ms • 端到端 ${fastOffline.e2eLatencyMs} ms）",
                    "Run #$runNumber recommended: ${fastOffline.engineName} (uncached MT ${fastOffline.avgLatencyMs} ms • E2E ${fastOffline.e2eLatencyMs} ms)",
                    "実測 #$runNumber 推奨：${fastOffline.engineName}（非キャッシュ ${fastOffline.avgLatencyMs} ms・E2E ${fastOffline.e2eLatencyMs} ms）",
                    "실측 #$runNumber 추천: ${fastOffline.engineName} (비캐시 ${fastOffline.avgLatencyMs} ms · E2E ${fastOffline.e2eLatencyMs} ms)",
                    "实测 #$runNumber 推荐：${fastOffline.engineName}（无缓存翻译 ${fastOffline.avgLatencyMs} ms • 端到端 ${fastOffline.e2eLatencyMs} ms）"
                )
                best != null && best.status == DesktopBenchmarkStatus.MEASURED -> pickText(
                    lang,
                    "實測 #$runNumber 最快：${best.engineName}（無快取翻譯 ${best.avgLatencyMs} ms • 端到端 ${best.e2eLatencyMs} ms）",
                    "Run #$runNumber fastest: ${best.engineName} (uncached MT ${best.avgLatencyMs} ms • E2E ${best.e2eLatencyMs} ms)",
                    "実測 #$runNumber 最速：${best.engineName}（非キャッシュ ${best.avgLatencyMs} ms・E2E ${best.e2eLatencyMs} ms）",
                    "실측 #$runNumber 최고: ${best.engineName} (비캐시 ${best.avgLatencyMs} ms · E2E ${best.e2eLatencyMs} ms)",
                    "实测 #$runNumber 最快：${best.engineName}（无缓存翻译 ${best.avgLatencyMs} ms • 端到端 ${best.e2eLatencyMs} ms）"
                )
                else -> pickText(
                    lang,
                    "尚未偵測到已安裝的離線翻譯包，預設推薦點擊「一鍵全裝全部 17 組 OPUS-MT 語言包」（0 MB 顯存、含日→中單跳直譯）。",
                    "No offline packs installed yet. Recommended: install the 17-pack OPUS-MT bundle (incl. direct JA→ZH).",
                    "オフライン翻訳パック未導入。既定推奨の OPUS-MT 全 17 パック導入をおすすめします。",
                    "설치된 오프라인 팩이 없습니다. OPUS-MT 17개 일괄 설치를 권장합니다.",
                    "尚未安装离线翻译包，推荐点击「一键全装全部 17 组 OPUS-MT」（含日→中单跳直译）。"
                )
            }

            val report = DesktopBenchmarkReport(
                targetLanguage = txTarget,
                entries = entries.sortedWith(
                    compareBy<DesktopBenchmarkEntry> { it.status != DesktopBenchmarkStatus.MEASURED }
                        .thenBy { if (it.status == DesktopBenchmarkStatus.MEASURED) it.avgLatencyMs else Long.MAX_VALUE }
                ),
                recommendedEngineId = best?.engineId,
                recommendationReason = reason,
                audioLabel = audioLabel,
                audioDurationSec = audioDurSec,
                decodeAndVadMs = decodeAndVadMs,
                asrResults = asrResults,
                asrTranscript = effectiveTranscript,
                cacheBypassed = true,
                runNumber = runNumber
            )
            _benchmarkReport.value = report
            refreshMemorySnapshot()
            report
        } finally {
            _isBenchmarkRunning.value = false
        }
    }

    suspend fun applyBenchmarkRecommendation(engineId: DesktopGuideEngineId) {
        when (engineId) {
            DesktopGuideEngineId.OPUS_MT_CT2 -> {
                prefs.ct2PreferredMode = "opus_mt"
                selectTranslatorBackend(DesktopTranslatorBackend.CTRANSLATE2)
            }
            DesktopGuideEngineId.M2M100_CT2 -> {
                prefs.ct2PreferredMode = "m2m100"
                selectTranslatorBackend(DesktopTranslatorBackend.CTRANSLATE2)
            }
            DesktopGuideEngineId.MARIAN_ONNX -> selectTranslatorBackend(DesktopTranslatorBackend.MARIAN_MT)
            DesktopGuideEngineId.NLLB_M2M_ONNX -> selectTranslatorBackend(DesktopTranslatorBackend.LOCAL_ONNX)
            DesktopGuideEngineId.HY_MT3_GGUF -> {
                selectGgufVariant(EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M)
                selectTranslatorBackend(DesktopTranslatorBackend.EMBEDDED_GGUF)
            }
            DesktopGuideEngineId.TRANSLATEGEMMA_GGUF -> {
                selectGgufVariant(EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M)
                selectTranslatorBackend(DesktopTranslatorBackend.EMBEDDED_GGUF)
            }
            DesktopGuideEngineId.GOOGLE_DIRECT -> selectTranslatorBackend(DesktopTranslatorBackend.GOOGLE_DIRECT)
            DesktopGuideEngineId.APPLE_OFFLINE -> selectTranslatorBackend(DesktopTranslatorBackend.APPLE_OFFLINE)
            DesktopGuideEngineId.EXTERNAL_QWEN_LLM -> selectTranslatorBackend(DesktopTranslatorBackend.LOCAL_LLM)
        }
    }

    /**
     * Dedicated Step 1 ASR benchmark: compares SenseVoice-Small INT8, loaded Cohere 2.0,
     * Steady Dual, and Turbo Dual on bundled or custom WAV audio.
     */
    suspend fun runAsrBenchmark(
        audioPreset: String = "auto",
        customAudioFile: File? = null
    ): DesktopAsrBenchmarkReport = withContext(Dispatchers.IO) {
        _isAsrBenchmarkRunning.value = true
        val runNumber = asrBenchmarkRunCounter.incrementAndGet()
        val lang = _uiLanguage.value.resolve()
        val threads = prefs.numThreads
        val results = ArrayList<DesktopAsrBenchmarkEntry>()
        try {
            val resolvedPreset = when {
                customAudioFile != null -> "custom"
                audioPreset == "en" || audioPreset == "ja" || audioPreset == "zh" -> audioPreset
                prefs.sourceLanguage == CohereLanguage.JA -> "ja"
                prefs.targetLanguage == TargetLanguage.EN -> "zh"
                else -> "en"
            }
            val audioLabel = when (resolvedPreset) {
                "custom" -> customAudioFile?.name ?: "custom.wav"
                "ja" -> pickText(lang, "內建日文 (7.2s)", "EN/JA Sample (7.2s)", "内蔵日本語 (7.2s)", "내장 일본어 (7.2s)", "内置日文 (7.2s)")
                "zh" -> pickText(lang, "內建中文 (5.6s)", "ZH Sample (5.6s)", "内蔵中国語 (5.6s)", "내장 중국어 (5.6s)", "内置中文 (5.6s)")
                else -> pickText(lang, "內建英文 (7.2s)", "EN Sample (7.2s)", "内蔵英語 (7.2s)", "내장 영어 (7.2s)", "内置英文 (7.2s)")
            }
            val decodeStartNs = System.nanoTime()
            val wavSamples: FloatArray
            val audioDurSec: Double
            if (customAudioFile != null && customAudioFile.isFile) {
                val decoded = com.cohere.transcribe.desktop.audio.DesktopMediaDecoder.decodeFile(customAudioFile)
                wavSamples = decoded.samples
                audioDurSec = decoded.samples.size / 16_000.0
            } else {
                val wav = com.cohere.transcribe.core.WavBenchmarkReader.readBundledPreset(resolvedPreset)
                wavSamples = wav.samples
                audioDurSec = wav.durationSec
            }
            val vad = openSileroVadOrNull()
            try {
                if (vad != null) {
                    val frame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
                    var pos = 0
                    while (pos + frame.size <= wavSamples.size) {
                        System.arraycopy(wavSamples, pos, frame, 0, frame.size)
                        runCatching { vad.predictSpeechProbability(frame) }
                        pos += frame.size
                    }
                }
            } finally {
                runCatching { vad?.close() }
            }
            val decodeAndVadMs = max(1L, (System.nanoTime() - decodeStartNs) / 1_000_000L)
            val srcForAsr = when (resolvedPreset) {
                "ja" -> CohereLanguage.JA
                "zh" -> CohereLanguage.ZH
                "en" -> CohereLanguage.EN
                else -> prefs.sourceLanguage
            }

            var svMs = 0L
            var svRtf = 0.0
            var svTranscript = ""
            val hadSvLoaded = senseVoiceEngine != null
            if (hadSvLoaded || com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded()) {
                try {
                    if (!hadSvLoaded) loadSenseVoice((threads / 2).coerceIn(2, 4)).getOrThrow()
                    val sv = senseVoiceEngine ?: error("SenseVoice unavailable")
                    val svRes = sv.transcribe(wavSamples, srcForAsr)
                    svMs = svRes.inferenceTimeMs
                    svRtf = svRes.rtf
                    svTranscript = svRes.text.trim()
                    results.add(
                        DesktopAsrBenchmarkEntry(
                            engineId = "sensevoice_small_int8",
                            engineName = "SenseVoice-Small INT8",
                            status = DesktopBenchmarkStatus.MEASURED,
                            asrMs = svRes.inferenceTimeMs,
                            ttftMs = svRes.inferenceTimeMs,
                            rtf = svRes.rtf,
                            transcript = svTranscript,
                            note = "${svRes.detectedLanguageCode} • ${svRes.eventTag}"
                        )
                    )
                } catch (t: Throwable) {
                    results.add(
                        DesktopAsrBenchmarkEntry(
                            engineId = "sensevoice_small_int8",
                            engineName = "SenseVoice-Small INT8",
                            status = DesktopBenchmarkStatus.FAILED,
                            note = t.message?.take(60).orEmpty()
                        )
                    )
                } finally {
                    if (!hadSvLoaded) unloadSenseVoice()
                }
            } else {
                results.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = "sensevoice_small_int8",
                        engineName = "SenseVoice-Small INT8",
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "未下載 (228 MB)", "Not installed (228 MB)", "未導入 (228 MB)", "미설치 (228 MB)", "未下载 (228 MB)")
                    )
                )
            }

            var cohereMs = 0L
            var cohereRtf = 0.0
            var cohereTranscript = ""
            val curCohere = engine
            if (curCohere != null) {
                try {
                    val cRes = curCohere.transcribe(
                        audioSamples = wavSamples,
                        language = srcForAsr,
                        mode = prefs.transcriptMode,
                        enableRepetitionGuard = true
                    )
                    cohereMs = cRes.inferenceTimeMs
                    cohereRtf = cRes.rtf
                    cohereTranscript = cRes.text.trim()
                    results.add(
                        DesktopAsrBenchmarkEntry(
                            engineId = prefs.selectedModelVariant.id,
                            engineName = prefs.selectedModelVariant.displayName(lang),
                            status = DesktopBenchmarkStatus.MEASURED,
                            asrMs = cRes.inferenceTimeMs,
                            ttftMs = cRes.firstTokenLatencyMs,
                            rtf = cRes.rtf,
                            transcript = cohereTranscript,
                            note = cRes.modelInfo.providerLabel
                        )
                    )
                } catch (t: Throwable) {
                    results.add(
                        DesktopAsrBenchmarkEntry(
                            engineId = prefs.selectedModelVariant.id,
                            engineName = prefs.selectedModelVariant.displayName(lang),
                            status = DesktopBenchmarkStatus.FAILED,
                            note = t.message?.take(60).orEmpty()
                        )
                    )
                }
            } else {
                results.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = prefs.selectedModelVariant.id,
                        engineName = "Cohere Transcribe 2.0",
                        status = DesktopBenchmarkStatus.NOT_INSTALLED,
                        note = pickText(lang, "請先載入 Cohere 模型", "Load Cohere model first", "Cohere を先に読込", "Cohere 모델 먼저 로드", "请先加载 Cohere 模型")
                    )
                )
            }

            if (svMs > 0L && cohereMs > 0L) {
                val steadyLatency = if (srcForAsr == CohereLanguage.ZH) svMs else cohereMs
                val steadyRtf = if (srcForAsr == CohereLanguage.ZH) svRtf else cohereRtf
                results.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = "dual_preview_cohere_final",
                        engineName = pickText(lang, "穩準雙模型 (SV 預覽 + 語言路由定稿)", "Steady Dual (SV Preview + Smart Final)", "安定デュアル", "안정 듀얼", "稳准双模型"),
                        status = DesktopBenchmarkStatus.MEASURED,
                        asrMs = steadyLatency,
                        ttftMs = svMs,
                        rtf = steadyRtf,
                        transcript = if (srcForAsr == CohereLanguage.ZH) svTranscript else cohereTranscript,
                        note = pickText(lang, "預覽 ${svMs}ms • 終稿 ${steadyLatency}ms", "Preview ${svMs}ms • Final ${steadyLatency}ms", "下書 ${svMs}ms • 確定 ${steadyLatency}ms", "초안 ${svMs}ms • 확정 ${steadyLatency}ms", "预览 ${svMs}ms • 终稿 ${steadyLatency}ms")
                    )
                )
                results.add(
                    DesktopAsrBenchmarkEntry(
                        engineId = "dual_model",
                        engineName = pickText(lang, "極速雙模型 (SV 先行 + Cohere 精修)", "Turbo Dual (SV Draft + Cohere Refine)", "高速デュアル", "고속 듀얼", "极速双模型"),
                        status = DesktopBenchmarkStatus.MEASURED,
                        asrMs = svMs,
                        ttftMs = svMs,
                        rtf = svRtf,
                        transcript = cohereTranscript.ifBlank { svTranscript },
                        note = "首句 ${svMs}ms / 精修 ${cohereMs}ms"
                    )
                )
            }

            val recommendedMode = when {
                svMs > 0L && cohereMs > 0L -> com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL
                svMs > 0L -> com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING
                else -> com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY
            }
            val reason = when {
                svMs > 0L && cohereMs > 0L -> pickText(
                    lang,
                    "實測 #$runNumber 推薦：極速雙模型（SV 首句 ${svMs}ms / Cohere 精修 ${cohereMs}ms）",
                    "Run #$runNumber recommended: Turbo Dual (SV ${svMs}ms / Cohere ${cohereMs}ms)",
                    "実測 #$runNumber 推奨：高速デュアル（SV ${svMs}ms / Cohere ${cohereMs}ms）",
                    "실측 #$runNumber 추천: 고속 듀얼 (SV ${svMs}ms / Cohere ${cohereMs}ms)",
                    "实测 #$runNumber 推荐：极速双模型（SV 首句 ${svMs}ms / Cohere 精修 ${cohereMs}ms）"
                )
                svMs > 0L -> pickText(
                    lang,
                    "實測 #$runNumber：SenseVoice ${svMs}ms（RTF ${"%.3f".format(svRtf)}）",
                    "Run #$runNumber: SenseVoice ${svMs}ms (RTF ${"%.3f".format(svRtf)})",
                    "実測 #$runNumber：SenseVoice ${svMs}ms",
                    "실측 #$runNumber: SenseVoice ${svMs}ms",
                    "实测 #$runNumber：SenseVoice ${svMs}ms"
                )
                cohereMs > 0L -> pickText(
                    lang,
                    "實測 #$runNumber：Cohere ${cohereMs}ms（TTFT / RTF ${"%.3f".format(cohereRtf)}）",
                    "Run #$runNumber: Cohere ${cohereMs}ms (RTF ${"%.3f".format(cohereRtf)})",
                    "実測 #$runNumber：Cohere ${cohereMs}ms",
                    "실측 #$runNumber: Cohere ${cohereMs}ms",
                    "实测 #$runNumber：Cohere ${cohereMs}ms"
                )
                else -> pickText(
                    lang,
                    "尚未載入任何語音模型，請先下載 SenseVoice 或 Cohere 模型。",
                    "No ASR model loaded yet. Download SenseVoice or Cohere first.",
                    "音声モデルが未読込です。",
                    "음성 모델이 로드되지 않았습니다.",
                    "尚未加载任何语音模型。"
                )
            }
            val report = DesktopAsrBenchmarkReport(
                audioLabel = audioLabel,
                audioDurationSec = audioDurSec,
                decodeAndVadMs = decodeAndVadMs,
                entries = results,
                recommendedMode = recommendedMode,
                recommendationReason = reason,
                runNumber = runNumber
            )
            _asrBenchmarkReport.value = report
            report
        } finally {
            _isAsrBenchmarkRunning.value = false
        }
    }

    /**
     * Decodes a video/audio file, slices it into real VAD-timestamped cues, transcribes via active
     * Cohere or SenseVoice engine, and translates each cue for multi-format subtitle export.
     */
    suspend fun transcribeMediaFileTimed(
        file: File,
        sourceLanguage: CohereLanguage = prefs.sourceLanguage,
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        transcriptMode: TranscriptMode = prefs.transcriptMode,
        autoTranslate: Boolean = prefs.autoTranslate,
        convertTraditional: Boolean = prefs.convertChineseToTraditional,
        onProgress: (String, List<com.cohere.transcribe.core.TimedTranscriptSegment>) -> Unit = { _, _ -> }
    ): TimedMediaResult = withContext(Dispatchers.IO) {
        val lang = _uiLanguage.value.resolve()
        val t0 = System.nanoTime()
        val decoded = com.cohere.transcribe.desktop.audio.DesktopMediaDecoder.decodeFile(file)
        val decodeMs = max(1L, (System.nanoTime() - t0) / 1_000_000L)
        val audioDurSec = decoded.samples.size / 16_000.0
        val chantMode = prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
        val useSvOnly = engine == null && senseVoiceEngine != null
        val sileroVad = if (chantMode) null else openSileroVadOrNull()
        val fireRedVad = if (chantMode) openFireRedVadOrNull() else null
        val slices = try {
            val probFn: ((FloatArray) -> Float)? = when {
                fireRedVad != null -> { f -> fireRedVad.predictSpeechProbability(f) }
                sileroVad != null -> { f -> sileroVad.predictSpeechProbability(f) }
                else -> null
            }
            com.cohere.transcribe.core.SubtitleExporter.sliceAudioByVad(
                samples = decoded.samples,
                sampleRate = 16_000,
                speechProbProvider = probFn,
                chantMode = chantMode
            )
        } finally {
            runCatching { sileroVad?.close() }
            runCatching { fireRedVad?.close() }
        }

        val convTw = convertTraditional || targetLanguage == TargetLanguage.ZH_TW
        val segments = ArrayList<com.cohere.transcribe.core.TimedTranscriptSegment>(slices.size)
        var totalAsrMs = 0L
        var totalTxMs = 0L
        var detectedCode = sourceLanguage.code
        var backendLabel = if (useSvOnly) "SenseVoice CPU" else (_engineSnapshot.value.activeProviderLabel.ifBlank { "Cohere" })

        for ((idx, slice) in slices.withIndex()) {
            val statusMsg = pickText(
                lang,
                "轉錄分段 ${idx + 1}/${slices.size}（${com.cohere.transcribe.core.SubtitleExporter.formatCompactTime(slice.startMs)}）…",
                "Transcribing ${idx + 1}/${slices.size} (${com.cohere.transcribe.core.SubtitleExporter.formatCompactTime(slice.startMs)})…",
                "認識中 ${idx + 1}/${slices.size}…",
                "전사 중 ${idx + 1}/${slices.size}…",
                "转录分段 ${idx + 1}/${slices.size}…"
            )
            onProgress(statusMsg, segments.toList())

            val asrStart = System.nanoTime()
            val rawOrig: String
            if (useSvOnly) {
                val sv = senseVoiceEngine ?: error("No ASR engine loaded")
                val svRes = sv.transcribe(slice.samples, sourceLanguage)
                rawOrig = svRes.text.trim()
                if (svRes.detectedLanguageCode.isNotBlank() && sourceLanguage == CohereLanguage.AUTO) {
                    detectedCode = svRes.detectedLanguageCode
                }
            } else {
                val asrOnly = transcribeOnly(
                    samples = slice.samples,
                    sourceLanguage = sourceLanguage,
                    transcriptMode = transcriptMode,
                    convertTraditional = convertTraditional,
                    forceRepetitionGuard = true
                )
                rawOrig = asrOnly?.displayTranscript.orEmpty().trim()
            }
            totalAsrMs += max(1L, (System.nanoTime() - asrStart) / 1_000_000L)

            val aligned = applyGlossaryToTranscript(rawOrig)
            val displayOrig = if (
                aligned.isNotEmpty() && convTw &&
                ScriptLanguageResolver.isPureChineseCandidate(aligned, sourceLanguage)
            ) {
                OpenCcResourceLoader.toTraditional(aligned)
            } else {
                aligned
            }
            if (displayOrig.isBlank()) continue

            var translated = ""
            if (autoTranslate) {
                val txStart = System.nanoTime()
                val txOut = runCatching {
                    translateText(
                        text = displayOrig,
                        sourceLanguage = sourceLanguage,
                        targetLanguage = targetLanguage,
                        isInterim = false
                    )
                }.getOrNull()
                totalTxMs += max(1L, (System.nanoTime() - txStart) / 1_000_000L)
                if (txOut != null) {
                    translated = txOut.translatedText.trim()
                    if (txOut.detectedSourceLanguageCode.isNotBlank()) detectedCode = txOut.detectedSourceLanguageCode
                    if (txOut.usedBackendLabel.isNotBlank()) backendLabel = txOut.usedBackendLabel
                }
            }

            segments.add(
                com.cohere.transcribe.core.TimedTranscriptSegment(
                    index = segments.size + 1,
                    startMs = slice.startMs,
                    endMs = slice.endMs,
                    originalText = displayOrig,
                    translatedText = translated
                )
            )
            onProgress(statusMsg, segments.toList())
        }

        val totalMs = max(1L, (System.nanoTime() - t0) / 1_000_000L)
        val rtf = if (audioDurSec > 0.0) (totalAsrMs / 1000.0) / audioDurSec else 0.0
        val fullOrig = segments.joinToString("\n") { it.originalText }
        val fullTrans = segments.mapNotNull { it.translatedText.takeIf(String::isNotBlank) }.joinToString("\n")
        TimedMediaResult(
            segments = segments,
            fullOriginalText = fullOrig,
            fullTranslatedText = fullTrans,
            audioDurationSec = audioDurSec,
            decodeLatencyMs = decodeMs,
            asrLatencyMs = totalAsrMs,
            translateLatencyMs = totalTxMs,
            totalLatencyMs = totalMs,
            rtf = rtf,
            detectedSourceCode = detectedCode,
            backendLabel = backendLabel
        )
    }

    override fun close() {
        flushHistoryNow()
        runCatching { engine?.close() }
        engine = null
        runCatching { senseVoiceEngine?.close() }
        senseVoiceEngine = null
        translationRouter.close()
        bgIoScope.cancel()
    }
}
