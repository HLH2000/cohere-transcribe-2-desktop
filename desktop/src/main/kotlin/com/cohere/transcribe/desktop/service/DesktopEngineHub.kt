package com.cohere.transcribe.desktop.service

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
import com.cohere.transcribe.desktop.data.DesktopHistoryItem
import com.cohere.transcribe.desktop.data.DesktopHistoryRepository
import com.cohere.transcribe.desktop.data.DesktopPreferences
import com.cohere.transcribe.desktop.model.DesktopExecutionProvider
import com.cohere.transcribe.desktop.model.DesktopModelDownloadManager
import com.cohere.transcribe.desktop.model.DesktopModelVariant
import com.cohere.transcribe.desktop.model.InputMode
import com.cohere.transcribe.desktop.model.LatencyMeasurement
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.model.ModeLatencyStats
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import com.cohere.transcribe.desktop.translate.DesktopTranslationRouter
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    val translationRouter: DesktopTranslationRouter = DesktopTranslationRouter()
) : Closeable {
    private val engineMutex = Mutex()
    private val historySaveMutex = Mutex()
    private val bgIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var engine: CohereTranscribeEngine? = null
        private set

    @Volatile
    private var vadModelFile: File? = null

    private val _engineSnapshot = MutableStateFlow(EngineSessionSnapshot())
    val engineSnapshot: StateFlow<EngineSessionSnapshot> = _engineSnapshot.asStateFlow()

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

    suspend fun loadModel(
        variant: DesktopModelVariant,
        epMode: DesktopExecutionProvider,
        threads: Int
    ): Result<Pair<CohereTranscribeEngine, String?>> = engineMutex.withLock {
        val paths = variant.resolvePaths(customDirOverride = prefs.customModelDir)
        if (paths == null || !variant.isDownloaded(customDirOverride = prefs.customModelDir)) {
            return Result.failure(IllegalStateException("找不到 ${variant.displayNameZh} 的完整模型檔案"))
        }
        _engineSnapshot.update { it.copy(isLoading = true, loadError = null) }
        return try {
            val outcome = withContext(Dispatchers.IO) {
                engine?.close()
                engine = null

                var notice: String? = null
                val created = try {
                    CohereTranscribeEngine(paths, buildSessionConfig(epMode, threads))
                } catch (e: Throwable) {
                    if (epMode != DesktopExecutionProvider.CPU) {
                        notice = "${epMode.displayNameZh} 無法啟用（${e.message?.take(80)}），已自動回退 CPU"
                        CohereTranscribeEngine(paths, buildSessionConfig(DesktopExecutionProvider.CPU, threads))
                    } else {
                        throw e
                    }
                }
                created to notice
            }
            val (newEngine, notice) = outcome
            engine = newEngine
            prefs.selectedModelVariant = variant
            _engineSnapshot.value = EngineSessionSnapshot(
                activeVariant = variant,
                activeProviderLabel = newEngine.metadata.providerLabel,
                isLoading = false,
                loadError = notice
            )
            Result.success(outcome)
        } catch (t: Throwable) {
            _engineSnapshot.value = EngineSessionSnapshot(
                activeVariant = null,
                activeProviderLabel = "",
                isLoading = false,
                loadError = t.message ?: "模型載入失敗"
            )
            Result.failure(t)
        }
    }

    suspend fun unloadModel() = engineMutex.withLock {
        withContext(Dispatchers.IO) {
            engine?.close()
            engine = null
        }
        _engineSnapshot.value = EngineSessionSnapshot()
    }

    private fun buildSessionConfig(mode: DesktopExecutionProvider, threads: Int): SessionConfig {
        val spin = prefs.cpuAllowSpinning
        return when (mode) {
            DesktopExecutionProvider.CPU -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "CPU (${threads}T${if (spin) " Spin" else ""})"
            )
            DesktopExecutionProvider.COREML -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "CoreML ANE/GPU (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.addCoreML(EnumSet.of(CoreMLFlags.CPU_AND_GPU))
                }
            )
            DesktopExecutionProvider.DIRECTML -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "DirectML GPU (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.addDirectML(0)
                }
            )
            DesktopExecutionProvider.CUDA -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "CUDA GPU (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.addCUDA(0)
                }
            )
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
        }
        return result
    }

    suspend fun unloadTranslationModel() {
        translationRouter.localOnnx.unloadModel()
    }

    suspend fun translateText(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        isInterim: Boolean = false,
        bypassOnlineCooldown: Boolean = false
    ): TranslationOutput {
        return translationRouter.translate(
            DesktopTranslationRouter.RouteRequest(
                text = text,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                backend = prefs.translatorBackend,
                convertChineseToTraditional = prefs.convertChineseToTraditional,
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
