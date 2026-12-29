package com.cohere.transcribe.desktop.service

import ai.onnxruntime.OrtProvider
import ai.onnxruntime.providers.CoreMLFlags
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.CohereTranscribeEngine
import com.cohere.transcribe.core.EnergyVadDetector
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

data class DesktopBenchmarkEntry(
    val engineId: DesktopGuideEngineId,
    val engineName: String,
    val status: DesktopBenchmarkStatus,
    val avgLatencyMs: Long = 0L,
    val charsPerSec: Double = 0.0,
    val sampleTranslation: String = "",
    val note: String = ""
)

data class DesktopBenchmarkReport(
    val targetLanguage: TargetLanguage,
    val entries: List<DesktopBenchmarkEntry>,
    val recommendedEngineId: DesktopGuideEngineId?,
    val recommendationReason: String,
    val timestampMs: Long = System.currentTimeMillis()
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

    private val _benchmarkReport = MutableStateFlow<DesktopBenchmarkReport?>(null)
    val benchmarkReport: StateFlow<DesktopBenchmarkReport?> = _benchmarkReport.asStateFlow()

    private val _isBenchmarkRunning = MutableStateFlow(false)
    val isBenchmarkRunning: StateFlow<Boolean> = _isBenchmarkRunning.asStateFlow()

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
        _history.value = loaded
        _systemAudioStats.value = sysStats
        _micStats.value = micStats
        _mediaFileStats.value = mediaStats
    }

    fun setNoHistoryMode(enabled: Boolean) {
        prefs.noHistoryMode = enabled
        _noHistoryMode.value = enabled
        _liveOverlayState.update { it.copy(noHistoryMode = enabled) }
    }

    fun appendHistoryAndRecordStats(item: DesktopHistoryItem, measurement: LatencyMeasurement) {
        when (measurement.inputMode) {
            InputMode.SYSTEM_AUDIO -> _systemAudioStats.update { it.record(measurement) }
            InputMode.MICROPHONE -> _micStats.update { it.record(measurement) }
            InputMode.MEDIA_FILE -> _mediaFileStats.update { it.record(measurement) }
        }
        if (prefs.noHistoryMode) return
        _history.update { listOf(item) + it }
        scheduleHistorySave()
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
        _history.update { list -> list.filterNot { it.id == id } }
        pendingHistorySaveJob?.cancel()
        bgIoScope.launch {
            historySaveMutex.withLock { historyRepo.saveAll(_history.value) }
        }
    }

    fun clearHistoryByCategory(mode: InputMode) {
        _history.update { list -> list.filterNot { it.inputModeId == mode.id } }
        pendingHistorySaveJob?.cancel()
        bgIoScope.launch {
            historySaveMutex.withLock { historyRepo.saveAll(_history.value) }
        }
    }

    fun clearHistoryAllIncludingLive() {
        _history.value = emptyList()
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
            preRollMs = 128,
            interimIntervalMs = 950,
            minInterimMs = 650,
            enableInterim = prefs.liveInterimEnabled,
            enableStrictVadFilter = prefs.enableStrictVadFilter,
            autoVadEnabled = prefs.autoVadEnabled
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
        prefs.translatorBackend = DesktopTranslatorBackend.CTRANSLATE2
        prefs.ct2PreferredMode = "opus_mt"
        prefs.autoTranslate = true
        prefs.autoVadEnabled = true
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
            "已套用智慧配置：$asrShort • OPUS-MT 預設 • $computeLabel • ${threads}T • 自動 VAD • 雙句字幕",
            "Smart config applied: $asrShort • OPUS-MT • $computeLabel • ${threads}T • Auto-VAD • 2-line captions",
            "スマート設定を適用：$asrShort • OPUS-MT • $computeLabel • ${threads}T • 自動 VAD • 2行字幕",
            "스마트 설정 적용: $asrShort • OPUS-MT • $computeLabel • ${threads}T • 자동 VAD • 2줄 자막",
            "已应用智能配置：$asrShort • OPUS-MT 默认 • $computeLabel • ${threads}T • 自动 VAD • 双句字幕"
        )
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
        bypassOnlineCooldown: Boolean = false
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
                numThreads = txThreads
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
        isCancelled: (() -> Boolean)? = null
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
        val asrResult = withContext(Dispatchers.Default) {
            currentEngine.transcribe(
                audioSamples = samples,
                language = sourceLanguage,
                mode = transcriptMode,
                onPartialText = wrappedPartial,
                isCancelled = isCancelled,
                onFirstToken = onFirstToken,
                onChunkProgress = onChunkProgress,
                enableRepetitionGuard = useRepGuard,
                maxTokensCap = maxTokensCap
            )
        }
        val cleanRaw = if (useSanitizer) TranscriptSanitizer.clean(asrResult.text) else asrResult.text.trim()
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
     * Runs a real on-device steady-state translation benchmark across all installed/available engines,
     * unloads temporary benchmark engines afterward, and recommends the best engine for this machine.
     */
    suspend fun runTranslationBenchmark(
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        includeOnline: Boolean = true
    ): DesktopBenchmarkReport = withContext(Dispatchers.IO) {
        _isBenchmarkRunning.value = true
        val lang = _uiLanguage.value.resolve()
        val activeBackend = prefs.translatorBackend
        val activeCt2Mode = prefs.ct2PreferredMode
        val activeGgufVariant = prefs.selectedGgufModelVariant
        val threads = prefs.numThreads
        val convertTw = prefs.convertChineseToTraditional
        val useGpu = prefs.ggufUseGpu
        val entries = ArrayList<DesktopBenchmarkEntry>()

        val warmupSrc: CohereLanguage
        val warmupText: String
        val samples: List<Pair<CohereLanguage, String>>
        if (targetLanguage == TargetLanguage.EN) {
            warmupSrc = CohereLanguage.ZH
            warmupText = "你好。"
            samples = listOf(
                CohereLanguage.ZH to "今天我們來測試離線即時雙語字幕的翻譯速度與準確度。",
                CohereLanguage.JA to "このソフトウェアは無料で高速なリアルタイム字幕を提供します。"
            )
        } else {
            warmupSrc = CohereLanguage.EN
            warmupText = "Hello."
            samples = listOf(
                CohereLanguage.EN to "Today we are testing real-time offline subtitle translation speed and quality.",
                CohereLanguage.JA to "このソフトウェアは無料で高速なリアルタイム字幕を提供します。"
            )
        }

        suspend fun measureEngine(
            id: DesktopGuideEngineId,
            block: suspend (CohereLanguage, String) -> TranslationOutput,
            cleanup: suspend () -> Unit = {}
        ): DesktopBenchmarkEntry {
            val guide = DesktopModelGuideCatalog.engineGuide(id, lang)
            return try {
                runCatching { block(warmupSrc, warmupText) }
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
                DesktopBenchmarkEntry(
                    engineId = id,
                    engineName = guide.title,
                    status = DesktopBenchmarkStatus.MEASURED,
                    avgLatencyMs = avgMs,
                    charsPerSec = charsPerSec,
                    sampleTranslation = lastSample,
                    note = when {
                        avgMs < 150L -> pickText(lang, "極速 (<150ms)", "Ultra Fast", "超高速", "초고속", "极速 (<150ms)")
                        avgMs < 450L -> pickText(lang, "流暢 (150–450ms)", "Smooth", "快適", "쾌적", "流畅 (150–450ms)")
                        avgMs < 900L -> pickText(lang, "一般 (450–900ms)", "Moderate", "標準", "보통", "一般 (450–900ms)")
                        else -> pickText(lang, "偏慢 (>900ms)", "Heavy", "やや遅い", "다소 느림", "偏慢 (>900ms)")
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
                        note = pickText(lang, "請點擊「一鍵全裝 16 組 OPUS-MT 語言包」", "Install the 16-pack OPUS-MT bundle first", "16パック一括導入を実行してください", "OPUS-MT 16개 일괄 설치 필요", "请点击「一键全装 16 组 OPUS-MT」")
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
                                targetLanguage = targetLanguage,
                                preferredMode = "opus_mt",
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                numThreads = threads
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
                                targetLanguage = targetLanguage,
                                preferredMode = "m2m100",
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                numThreads = threads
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
                                targetLanguage = targetLanguage,
                                convertChineseToTraditional = convertTw,
                                isInterim = false,
                                numThreads = threads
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
                                targetLanguage = targetLanguage,
                                convertChineseToTraditional = convertTw,
                                isInterim = false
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
                                targetLanguage = targetLanguage,
                                variant = downloadedHy,
                                useGpu = useGpu,
                                numThreads = threads,
                                convertChineseToTraditional = convertTw,
                                isInterim = false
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
                                targetLanguage = targetLanguage,
                                variant = gemmaVariant,
                                useGpu = useGpu,
                                numThreads = threads,
                                convertChineseToTraditional = convertTw,
                                isInterim = false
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
                                targetLanguage = targetLanguage,
                                isInterim = false
                            )
                        }
                    )
                )
            }

            // Pick best recommendation (favor measured offline <= 450ms, then fastest measured)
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
                    "實測推薦：${fastOffline.engineName}（平均 ${fastOffline.avgLatencyMs} ms，極速離線且穩定）",
                    "Recommended: ${fastOffline.engineName} (${fastOffline.avgLatencyMs} ms avg, fast offline)",
                    "推奨：${fastOffline.engineName}（平均 ${fastOffline.avgLatencyMs} ms・高速オフライン）",
                    "추천: ${fastOffline.engineName} (평균 ${fastOffline.avgLatencyMs} ms, 빠른 오프라인)",
                    "实测推荐：${fastOffline.engineName}（平均 ${fastOffline.avgLatencyMs} ms，极速离线且稳定）"
                )
                best != null && best.status == DesktopBenchmarkStatus.MEASURED -> pickText(
                    lang,
                    "實測最快：${best.engineName}（平均 ${best.avgLatencyMs} ms）；若希望免網路極速字幕，建議一鍵全裝 OPUS-MT 全套語言包。",
                    "Fastest measured: ${best.engineName} (${best.avgLatencyMs} ms). Install the OPUS-MT 16-pack bundle for fastest offline subtitles.",
                    "最速実測：${best.engineName}（平均 ${best.avgLatencyMs} ms）。オフライン最速は OPUS-MT 全パックを推奨。",
                    "최고 속도: ${best.engineName} (평균 ${best.avgLatencyMs} ms). 오프라인은 OPUS-MT 일괄 설치를 권장합니다.",
                    "实测最快：${best.engineName}（平均 ${best.avgLatencyMs} ms）；若需离线极速字幕，建议一键全装 OPUS-MT。"
                )
                else -> pickText(
                    lang,
                    "尚未偵測到已安裝的離線翻譯包，預設推薦點擊「一鍵全裝全部 16 組 OPUS-MT 語言包」（0 MB 顯存、即時字幕最流暢）。",
                    "No offline packs installed yet. Recommended default: install the 16-pack OPUS-MT bundle (0 MB VRAM, lowest latency).",
                    "オフライン翻訳パックが未導入です。既定推奨の OPUS-MT 全 16 パック導入をおすすめします。",
                    "설치된 오프라인 팩이 없습니다. 기본 추천인 OPUS-MT 16개 일괄 설치를 권장합니다.",
                    "尚未安装离线翻译包，默认推荐点击「一键全装全部 16 组 OPUS-MT」（0 MB 显存、实时最流畅）。"
                )
            }

            val report = DesktopBenchmarkReport(
                targetLanguage = targetLanguage,
                entries = entries.sortedWith(
                    compareBy<DesktopBenchmarkEntry> { it.status != DesktopBenchmarkStatus.MEASURED }
                        .thenBy { if (it.status == DesktopBenchmarkStatus.MEASURED) it.avgLatencyMs else Long.MAX_VALUE }
                ),
                recommendedEngineId = best?.engineId,
                recommendationReason = reason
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

    override fun close() {
        flushHistoryNow()
        runCatching { engine?.close() }
        engine = null
        translationRouter.close()
        bgIoScope.cancel()
    }
}
