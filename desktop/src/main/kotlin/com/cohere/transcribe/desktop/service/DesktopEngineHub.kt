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
import com.cohere.transcribe.desktop.model.DesktopModelDownloadManager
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

data class LiveOverlayState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val captureSource: LiveCaptureSource = LiveCaptureSource.SYSTEM_PLAYBACK,
    val vadBackendName: String = "Silero VAD v5",
    val audioBackendName: String = "",
    val vadSpeechProb: Float = 0f,
    val isVadSpeaking: Boolean = false,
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

    private val _liveOverlayState = MutableStateFlow(LiveOverlayState(captureSource = prefs.liveCaptureSource))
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

    fun appendHistoryAndRecordStats(item: DesktopHistoryItem, measurement: LatencyMeasurement) {
        _history.update { listOf(item) + it }
        when (measurement.inputMode) {
            InputMode.SYSTEM_AUDIO -> _systemAudioStats.update { it.record(measurement) }
            InputMode.MICROPHONE -> _micStats.update { it.record(measurement) }
            InputMode.MEDIA_FILE -> _mediaFileStats.update { it.record(measurement) }
        }
        bgIoScope.launch {
            historySaveMutex.withLock {
                historyRepo.saveAll(_history.value)
            }
        }
    }

    fun deleteHistoryItem(id: String) {
        _history.update { list -> list.filterNot { it.id == id } }
        bgIoScope.launch {
            historySaveMutex.withLock { historyRepo.saveAll(_history.value) }
        }
    }

    fun clearHistory() {
        _history.value = emptyList()
        bgIoScope.launch {
            historySaveMutex.withLock { historyRepo.saveAll(emptyList()) }
        }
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

    fun clearLiveRecentLines() {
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

    fun updateLiveOverlayState(transform: (LiveOverlayState) -> LiveOverlayState) {
        _liveOverlayState.update(transform)
    }

    fun currentVadConfig(): VadConfig {
        val start = prefs.vadThreshold
        val end = (start - 0.17f).coerceAtLeast(0.15f)
        val hardSplit = prefs.vadHardSplitMs
        val softSplit = (hardSplit - 1_600).coerceAtLeast(1_600)
        return VadConfig(
            startThreshold = start,
            endThreshold = end,
            minSpeechStartFrames = 2,
            hangoverSilenceMs = prefs.vadHangoverMs,
            minSpeechMs = 260,
            softSplitMs = softSplit,
            hardSplitMs = hardSplit,
            preRollMs = 192,
            interimIntervalMs = 750,
            minInterimMs = 600,
            enableInterim = prefs.liveInterimEnabled,
            enableStrictVadFilter = prefs.enableStrictVadFilter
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
                config = currentVadConfig(),
                speechProbProvider = { frame -> sileroVad.predictSpeechProbability(frame) }
            ) to "Silero VAD v5"
        } else {
            val fallback = EnergyVadDetector(sampleRate = 16_000)
            LiveSpeechSegmenter(
                config = currentVadConfig(),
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
        epMode: DesktopExecutionProvider,
        preferredAdapterKey: String,
        preferredCudaMajor: Int,
        detectedGpus: List<DetectedGpuAdapter>,
        cudaInfo: SystemCudaRuntimeInfo
    ): List<SessionAttempt> {
        val attempts = ArrayList<SessionAttempt>()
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
                        when (topVendor) {
                            GpuVendor.NVIDIA -> {
                                addCudaAttempts(requireInstalledAndRuntime = true)
                                addWebGpuAttempt(onlyIfInstalled = true)
                                addOpenVinoAttempt(onlyIfInstalled = true)
                            }
                            GpuVendor.INTEL -> {
                                addOpenVinoAttempt(onlyIfInstalled = true)
                                addWebGpuAttempt(onlyIfInstalled = true)
                            }
                            GpuVendor.AMD -> {
                                addWebGpuAttempt(onlyIfInstalled = true)
                            }
                            else -> {
                                addCudaAttempts(requireInstalledAndRuntime = true)
                                addOpenVinoAttempt(onlyIfInstalled = true)
                                addWebGpuAttempt(onlyIfInstalled = true)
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
        bypassOnlineCooldown: Boolean = false
    ): TranslationOutput {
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
                bypassOnlineCooldown = bypassOnlineCooldown,
                numThreads = prefs.numThreads
            )
        )
        lastTranslatorUsedMs = System.currentTimeMillis()
        refreshMemorySnapshot()
        return out
    }

    suspend fun transcribeOnly(
        samples: FloatArray,
        sourceLanguage: CohereLanguage = prefs.sourceLanguage,
        transcriptMode: TranscriptMode = prefs.transcriptMode,
        convertTraditional: Boolean = prefs.convertChineseToTraditional,
        maxTokensCap: Int? = null,
        onPartialText: ((String) -> Unit)? = null,
        onFirstToken: ((Long) -> Unit)? = null,
        onChunkProgress: ((Int, Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null
    ): AsrOnlyResult? {
        val currentEngine = engine ?: return null
        lastAsrUsedMs = System.currentTimeMillis()
        val useRepGuard = prefs.enableRepetitionGuard
        val useSanitizer = prefs.enableTranscriptSanitizer
        val asrResult = withContext(Dispatchers.Default) {
            currentEngine.transcribe(
                audioSamples = samples,
                language = sourceLanguage,
                mode = transcriptMode,
                onPartialText = onPartialText,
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
            convertTraditional &&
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

    override fun close() {
        runCatching { engine?.close() }
        engine = null
        translationRouter.close()
        bgIoScope.cancel()
    }
}
