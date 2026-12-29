package com.cohere.transcribe.translator.service

import android.content.Context
import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.core.AppUiLanguage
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
import com.cohere.transcribe.translator.data.AppPreferences
import com.cohere.transcribe.translator.data.HistoryItem
import com.cohere.transcribe.translator.data.HistoryRepository
import com.cohere.transcribe.translator.hardware.DimensityHardwareProfile
import com.cohere.transcribe.translator.model.CohereModelVariant
import com.cohere.transcribe.translator.model.ExecutionProviderMode
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.model.LatencyMeasurement
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.model.ModeLatencyStats
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.translate.BergamotMarianTranslator
import com.cohere.transcribe.translator.translate.CustomApiTranslator
import com.cohere.transcribe.translator.translate.GoogleDirectTranslator
import com.cohere.transcribe.translator.translate.LocalQwenTranslator
import com.cohere.transcribe.translator.translate.OpenCcAssetHelper
import com.cohere.transcribe.translator.translate.QwenSessionSnapshot
import com.cohere.transcribe.translator.translate.TargetLanguage
import com.cohere.transcribe.translator.translate.TranslationOutput
import com.cohere.transcribe.translator.translate.TranslatorBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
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
    val isDownloadingNotice: Boolean = false,
    val isTranslatingNotice: Boolean = false,
    val errorMessage: String? = null,
    val noHistoryMode: Boolean = false,
    val recentLines: List<LiveSubtitleLine> = emptyList()
)

enum class AndroidBenchmarkStatus { MEASURED, NOT_INSTALLED, FAILED }

data class AndroidBenchmarkEntry(
    val backend: TranslatorBackend,
    val engineName: String,
    val status: AndroidBenchmarkStatus,
    val avgLatencyMs: Long = 0L,
    val charsPerSec: Double = 0.0,
    val sampleTranslation: String = "",
    val note: String = ""
)

data class AndroidBenchmarkReport(
    val timestampMs: Long = System.currentTimeMillis(),
    val targetLanguage: TargetLanguage,
    val entries: List<AndroidBenchmarkEntry>,
    val recommendedBackend: TranslatorBackend?,
    val recommendationReason: String
)

data class EngineSessionSnapshot(
    val activeVariant: CohereModelVariant? = null,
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
    val detectedConfidence: Float = 1.0f,
    val isDownloadingModel: Boolean = false,
    val statusNotice: String? = null
)

/**
 * Process-wide owner for Cohere Transcribe 2.0, Silero VAD v5, translators, history, and
 * per-mode latency statistics shared safely between [MainViewModel] and [LiveSubtitleService].
 */
class AppEngineHub(context: Context) {
    val appContext: Context = context.applicationContext
    val prefs = AppPreferences(appContext)
    val historyRepo = HistoryRepository(appContext)
    val openCcHelper = OpenCcAssetHelper(appContext)
    val googleDirectTranslator = GoogleDirectTranslator()
    val customApiTranslator = CustomApiTranslator()
    val qwenTranslator = LocalQwenTranslator(appContext)
    val bergamotTranslator = BergamotMarianTranslator(appContext)

    private val engineMutex = Mutex()
    private val historySaveMutex = Mutex()
    private val bgIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    var engine: CohereTranscribeEngine? = null
        private set

    private val _engineSnapshot = MutableStateFlow(EngineSessionSnapshot())
    val engineSnapshot: StateFlow<EngineSessionSnapshot> = _engineSnapshot.asStateFlow()

    val qwenSnapshot: StateFlow<QwenSessionSnapshot>
        get() = qwenTranslator.snapshot

    private val _uiLanguage = MutableStateFlow(prefs.uiLanguage)
    val uiLanguage: StateFlow<AppUiLanguage> = _uiLanguage.asStateFlow()

    private val _noHistoryMode = MutableStateFlow(prefs.noHistoryMode)
    val noHistoryMode: StateFlow<Boolean> = _noHistoryMode.asStateFlow()

    private val _benchmarkReport = MutableStateFlow<AndroidBenchmarkReport?>(null)
    val benchmarkReport: StateFlow<AndroidBenchmarkReport?> = _benchmarkReport.asStateFlow()

    private val _isBenchmarkRunning = MutableStateFlow(false)
    val isBenchmarkRunning: StateFlow<Boolean> = _isBenchmarkRunning.asStateFlow()

    fun setNoHistoryMode(enabled: Boolean) {
        prefs.noHistoryMode = enabled
        _noHistoryMode.value = enabled
        _liveOverlayState.update { it.copy(noHistoryMode = enabled) }
    }

    fun currentStrings(): AppStrings = AppStrings.forLanguage(_uiLanguage.value.resolve())

    fun setUiLanguage(language: AppUiLanguage) {
        prefs.uiLanguage = language
        _uiLanguage.value = language
        val strings = currentStrings()
        _liveOverlayState.update { state ->
            if (!state.isRunning && state.errorMessage == null) {
                state.copy(statusText = strings.statusStandby)
            } else {
                state
            }
        }
    }

    private val _liveOverlayState = MutableStateFlow(
        LiveOverlayState(
            captureSource = prefs.liveCaptureSource,
            noHistoryMode = prefs.noHistoryMode,
            statusText = AppStrings.forLanguage(prefs.uiLanguage.resolve()).statusStandby
        )
    )
    val liveOverlayState: StateFlow<LiveOverlayState> = _liveOverlayState.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryItem>>(emptyList())
    val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()

    private val _systemAudioStats = MutableStateFlow(ModeLatencyStats(InputMode.SYSTEM_AUDIO))
    val systemAudioStats: StateFlow<ModeLatencyStats> = _systemAudioStats.asStateFlow()

    private val _micStats = MutableStateFlow(ModeLatencyStats(InputMode.MICROPHONE))
    val micStats: StateFlow<ModeLatencyStats> = _micStats.asStateFlow()

    private val _mediaFileStats = MutableStateFlow(ModeLatencyStats(InputMode.MEDIA_FILE))
    val mediaFileStats: StateFlow<ModeLatencyStats> = _mediaFileStats.asStateFlow()

    @Volatile
    private var vadModelFile: File? = null

    init {
        bgIoScope.launch {
            bergamotTranslator.refreshInstalledPairs()
        }
    }

    suspend fun loadHistoryAndSeedStats() {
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

    fun appendHistoryAndRecordStats(item: HistoryItem, measurement: LatencyMeasurement) {
        when (measurement.inputMode) {
            InputMode.SYSTEM_AUDIO -> _systemAudioStats.update { it.record(measurement) }
            InputMode.MICROPHONE -> _micStats.update { it.record(measurement) }
            InputMode.MEDIA_FILE -> _mediaFileStats.update { it.record(measurement) }
        }
        if (prefs.noHistoryMode) return
        val updated = listOf(item) + _history.value
        _history.value = updated
        bgIoScope.launch {
            historySaveMutex.withLock {
                historyRepo.saveAll(_history.value)
            }
        }
    }

    suspend fun deleteHistoryItem(id: String) {
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        historySaveMutex.withLock {
            historyRepo.saveAll(updated)
        }
    }

    fun clearLiveDisplayOnly() {
        val strings = currentStrings()
        _liveOverlayState.update { state ->
            state.copy(
                interimOriginal = "",
                interimTranslated = "",
                latestOriginal = "",
                latestTranslated = "",
                recentLines = emptyList(),
                statusText = if (state.isRunning) state.statusText else strings.statusStandby
            )
        }
    }

    suspend fun clearHistoryByCategory(mode: InputMode) {
        val updated = _history.value.filterNot { it.inputModeId == mode.id }
        _history.value = updated
        historySaveMutex.withLock {
            historyRepo.saveAll(updated)
        }
    }

    suspend fun clearHistoryAllIncludingLive() {
        _history.value = emptyList()
        clearLiveDisplayOnly()
        historySaveMutex.withLock {
            historyRepo.saveAll(emptyList())
        }
    }

    suspend fun clearHistory() {
        clearHistoryAllIncludingLive()
    }

    suspend fun runTranslationBenchmark(targetLanguage: TargetLanguage = prefs.targetLanguage): AndroidBenchmarkReport {
        _isBenchmarkRunning.value = true
        val sampleSrc = if (targetLanguage == TargetLanguage.EN) CohereLanguage.ZH else CohereLanguage.EN
        val sampleText = if (targetLanguage == TargetLanguage.EN) {
            "今天的天氣非常適合測試即時離線字幕翻譯速度。"
        } else {
            "Real-time offline subtitle translation is now running smoothly on your device."
        }
        val convertTw = prefs.convertChineseToTraditional
        val wasQwenLoaded = qwenTranslator.isLoaded
        val priorQwenVariant = qwenSnapshot.value.activeVariant
        val entries = mutableListOf<AndroidBenchmarkEntry>()

        try {
            // 1. MarianMT / Bergamot
            val detectedCode = if (sampleSrc == CohereLanguage.ZH) {
                if ("zh-Hant->en" in bergamotTranslator.installedPairs.value) "zh-Hant" else "zh-Hans"
            } else "en"
            val hasMarianRoute = bergamotTranslator.hasLocalRouteInstalled(detectedCode, targetLanguage)
            if (!hasMarianRoute) {
                entries += AndroidBenchmarkEntry(
                    backend = TranslatorBackend.BERGAMOT_MARIAN,
                    engineName = "MarianMT / Bergamot (INT8)",
                    status = AndroidBenchmarkStatus.NOT_INSTALLED,
                    note = "尚未安裝對應語言包，請先點「一鍵全裝」"
                )
            } else {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val t0 = System.nanoTime()
                        val out = bergamotTranslator.translate(
                            text = sampleText,
                            sourceHint = sampleSrc,
                            targetLanguage = targetLanguage,
                            detectedCode = detectedCode,
                            detectedConfidence = 1f,
                            allowDownload = false,
                            convertTraditional = convertTw,
                            toTraditionalFn = openCcHelper::toTraditionalChinese
                        )
                        val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                        out.translatedText to ms
                    }
                }
                entries += res.fold(
                    onSuccess = { (txt, ms) ->
                        AndroidBenchmarkEntry(
                            backend = TranslatorBackend.BERGAMOT_MARIAN,
                            engineName = "MarianMT / Bergamot (INT8)",
                            status = AndroidBenchmarkStatus.MEASURED,
                            avgLatencyMs = ms,
                            charsPerSec = (sampleText.length * 1000.0) / ms.toDouble(),
                            sampleTranslation = txt,
                            note = "0 MB 額外 LLM RAM • 推薦預設"
                        )
                    },
                    onFailure = { err ->
                        AndroidBenchmarkEntry(
                            backend = TranslatorBackend.BERGAMOT_MARIAN,
                            engineName = "MarianMT / Bergamot (INT8)",
                            status = AndroidBenchmarkStatus.FAILED,
                            note = err.message ?: "測試失敗"
                        )
                    }
                )
            }

            // 2. Local Qwen3.5 GGUF (unload temporary load if not previously active)
            val downloadedQwen = QwenLlmModelVariant.entries.firstOrNull { it.isDownloaded(appContext) }
            if (downloadedQwen == null && !wasQwenLoaded) {
                entries += AndroidBenchmarkEntry(
                    backend = TranslatorBackend.LOCAL_QWEN,
                    engineName = "Qwen3.5 Local LLM",
                    status = AndroidBenchmarkStatus.NOT_INSTALLED,
                    note = "尚未下載 Qwen3.5 模型（較吃記憶體與算力）"
                )
            } else {
                val qwenRes = withContext(Dispatchers.IO) {
                    runCatching {
                        if (!wasQwenLoaded && downloadedQwen != null) {
                            qwenTranslator.loadModel(downloadedQwen, prefs.numThreads).getOrThrow()
                        }
                        val t0 = System.nanoTime()
                        val out = qwenTranslator.translate(
                            text = sampleText,
                            sourceHint = sampleSrc,
                            targetLanguage = targetLanguage,
                            isInterim = false
                        )
                        val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                        val formatted = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                            openCcHelper.toTraditionalChinese(out.translatedText)
                        } else out.translatedText
                        formatted to ms
                    }.also {
                        if (!wasQwenLoaded || priorQwenVariant == null) {
                            runCatching { qwenTranslator.unloadModel() }
                        }
                    }
                }
                entries += qwenRes.fold(
                    onSuccess = { (txt, ms) ->
                        AndroidBenchmarkEntry(
                            backend = TranslatorBackend.LOCAL_QWEN,
                            engineName = "Qwen3.5 Local LLM",
                            status = AndroidBenchmarkStatus.MEASURED,
                            avgLatencyMs = ms,
                            charsPerSec = (sampleText.length * 1000.0) / ms.toDouble(),
                            sampleTranslation = txt,
                            note = "語意較準但較吃算力與記憶體"
                        )
                    },
                    onFailure = { err ->
                        AndroidBenchmarkEntry(
                            backend = TranslatorBackend.LOCAL_QWEN,
                            engineName = "Qwen3.5 Local LLM",
                            status = AndroidBenchmarkStatus.FAILED,
                            note = err.message ?: "測試失敗"
                        )
                    }
                )
            }

            // 3. Google Direct online
            val googleRes = withContext(Dispatchers.IO) {
                runCatching {
                    val t0 = System.nanoTime()
                    val out = googleDirectTranslator.translate(
                        text = sampleText,
                        sourceCodeHint = sampleSrc.code,
                        targetLanguage = targetLanguage,
                        isInterim = false
                    )
                    val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                    val formatted = if (targetLanguage == TargetLanguage.ZH_TW) {
                        openCcHelper.toTraditionalChinese(out.translatedText)
                    } else out.translatedText
                    formatted to ms
                }
            }
            entries += googleRes.fold(
                onSuccess = { (txt, ms) ->
                    AndroidBenchmarkEntry(
                        backend = TranslatorBackend.HYBRID_DIRECT,
                        engineName = "Google 線上直譯 / 混合備援",
                        status = AndroidBenchmarkStatus.MEASURED,
                        avgLatencyMs = ms,
                        charsPerSec = (sampleText.length * 1000.0) / ms.toDouble(),
                        sampleTranslation = txt,
                        note = "需網路連線 • 離線時自動備援"
                    )
                },
                onFailure = { err ->
                    AndroidBenchmarkEntry(
                        backend = TranslatorBackend.HYBRID_DIRECT,
                        engineName = "Google 線上直譯 / 混合備援",
                        status = AndroidBenchmarkStatus.FAILED,
                        note = err.message ?: "網路測試失敗"
                    )
                }
            )

            val measured = entries.filter { it.status == AndroidBenchmarkStatus.MEASURED }
            val marianEntry = measured.firstOrNull { it.backend == TranslatorBackend.BERGAMOT_MARIAN }
            val best = marianEntry ?: measured.minByOrNull { it.avgLatencyMs }
            val reason = when {
                marianEntry != null -> "推薦：MarianMT / Bergamot（實測 ${marianEntry.avgLatencyMs} ms，免網路、低耗電且不佔 LLM 記憶體）"
                best != null -> "推薦：${best.engineName}（實測 ${best.avgLatencyMs} ms；若需全離線極速建議安裝 MarianMT 語言包）"
                else -> "建議先一鍵全裝 MarianMT / Bergamot 語言包後再執行實測。"
            }
            val report = AndroidBenchmarkReport(
                targetLanguage = targetLanguage,
                entries = entries,
                recommendedBackend = best?.backend ?: TranslatorBackend.BERGAMOT_MARIAN,
                recommendationReason = reason
            )
            _benchmarkReport.value = report
            return report
        } finally {
            _isBenchmarkRunning.value = false
        }
    }

    fun applyBenchmarkRecommendation(): TranslatorBackend? {
        val rec = _benchmarkReport.value?.recommendedBackend ?: return null
        prefs.translatorBackend = rec
        return rec
    }

    /**
     * One-click smart auto-configuration for Android: selects optimal CPU thread count,
     * fast Cohere Nano INT8 ASR, offline MarianMT / Bergamot translator, adaptive Auto-VAD,
     * live interim preview, and 2-line animated floating subtitles (current + previous).
     */
    fun applySmartAutoConfig(): String {
        val cores = Runtime.getRuntime().availableProcessors()
        val optimalThreads = (cores / 2).coerceIn(4, 6)
        prefs.selectedModelVariant = CohereModelVariant.COHERE_2_NANO_INT8
        prefs.numThreads = optimalThreads
        prefs.translatorBackend = TranslatorBackend.BERGAMOT_MARIAN
        prefs.autoTranslate = true
        prefs.autoVadEnabled = true
        prefs.liveInterimEnabled = true
        prefs.overlayHistoryLines = 1
        val lang = uiLanguage.value.resolve()
        return com.cohere.transcribe.core.pickText(
            lang,
            "已套用自動最佳配置：Nano INT8 ($optimalThreads 執行緒) • MarianMT • 自動 VAD • 雙行字幕",
            "Smart Auto-Config applied: Nano INT8 (${optimalThreads}T) • MarianMT • Auto-VAD • 2-line overlay",
            "自動最適構成を適用: Nano INT8 (${optimalThreads}T) • MarianMT • 自動 VAD • 2行字幕",
            "자동 최적 구성 적용: Nano INT8 (${optimalThreads}T) • MarianMT • 자동 VAD • 2줄 자막",
            "已应用自动最佳配置：Nano INT8 ($optimalThreads 线程) • MarianMT • 自动 VAD • 双行字幕"
        )
    }

    fun resetLatencyStats() {
        _systemAudioStats.update { it.reset() }
        _micStats.update { it.reset() }
        _mediaFileStats.update { it.reset() }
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
            preRollMs = 128,
            interimIntervalMs = 950,
            minInterimMs = 650,
            enableInterim = prefs.liveInterimEnabled,
            enableStrictVadFilter = prefs.enableStrictVadFilter,
            autoVadEnabled = prefs.autoVadEnabled
        )
    }

    /**
     * Extracts bundled `assets/vad/silero_vad.onnx` if needed and creates a fresh [SileroVadEngine]
     * instance, returning null if extraction/init fails so callers fall back to adaptive [EnergyVadDetector].
     */
    suspend fun openSileroVadOrNull(): SileroVadEngine? = withContext(Dispatchers.IO) {
        runCatching {
            val target = vadModelFile?.takeIf { it.isFile && it.length() > 100_000L } ?: run {
                val outDir = File(appContext.filesDir, "vad").apply { mkdirs() }
                val dest = File(outDir, "silero_vad.onnx")
                if (!dest.isFile || dest.length() < 100_000L) {
                    val tmp = File(outDir, "silero_vad.onnx.tmp")
                    appContext.assets.open("vad/silero_vad.onnx").use { input ->
                        FileOutputStream(tmp).use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
                    }
                    if (dest.exists()) dest.delete()
                    check(tmp.renameTo(dest)) { "無法寫入 Silero VAD 模型檔" }
                }
                vadModelFile = dest
                dest
            }
            SileroVadEngine(target)
        }.getOrNull()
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
        variant: CohereModelVariant,
        epMode: ExecutionProviderMode,
        threads: Int
    ): Result<Pair<CohereTranscribeEngine, String?>> = engineMutex.withLock {
        val paths = variant.resolvePaths(appContext)
        if (paths == null || !variant.isDownloaded(appContext)) {
            return Result.failure(IllegalStateException("找不到 ${variant.displayNameZh} 的完整模型檔"))
        }
        _engineSnapshot.update { it.copy(isLoading = true, loadError = null) }
        return try {
            val outcome = withContext(Dispatchers.IO) {
                engine?.close()
                engine = null

                var fallbackNotice: String? = null
                val created = try {
                    CohereTranscribeEngine(paths, buildSessionConfig(epMode, threads))
                } catch (e: Throwable) {
                    if (epMode != ExecutionProviderMode.CPU) {
                        fallbackNotice = "${epMode.displayNameZh} 運算子不兼容（${e.message?.take(80)}），已自動回退至 CPU ARMv9 NEON/i8mm"
                        CohereTranscribeEngine(paths, buildSessionConfig(ExecutionProviderMode.CPU, threads))
                    } else {
                        throw e
                    }
                }
                runCatching { created.warmUp() }
                created to fallbackNotice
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

    private fun buildSessionConfig(mode: ExecutionProviderMode, threads: Int): SessionConfig {
        val spin = prefs.cpuAllowSpinning
        return when (mode) {
            ExecutionProviderMode.CPU -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "CPU ARMv9 (${threads}T${if (spin) " Spin" else ""})"
            )
            ExecutionProviderMode.XNNPACK -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "XNNPACK (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                }
            )
            ExecutionProviderMode.NNAPI -> SessionConfig(
                numThreads = threads,
                allowSpinning = spin,
                providerLabel = "NNAPI APU (${threads}T)",
                extraSessionOptions = { opts ->
                    opts.addNnapi()
                }
            )
        }
    }

    suspend fun loadQwenModel(
        variant: QwenLlmModelVariant = prefs.selectedQwenVariant,
        threads: Int = prefs.numThreads
    ): Result<String?> {
        val hw = DimensityHardwareProfile.inspect(appContext)
        val ramWarning = when {
            variant == QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M && hw.totalRamGb < 7.5 ->
                "提醒：此裝置記憶體為 %.1f GB，Qwen3.5 2B 翻譯準確但很吃運算與記憶體；若卡頓建議改用 MarianMT 或 Qwen3.5 0.8B。".format(hw.totalRamGb)
            variant == QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M &&
                engineSnapshot.value.activeVariant == CohereModelVariant.COHERE_2_FULL_INT8 ->
                "提醒：目前同時載入 Cohere Full 2.1B 與 Qwen3.5 2B（很吃運算與記憶體），建議語音改用 Nano 450M 或翻譯改用 MarianMT。"
            else -> null
        }
        val result = qwenTranslator.loadModel(variant, threads, warningNotice = ramWarning)
        if (result.isSuccess) {
            prefs.selectedQwenVariant = variant
        }
        return result
    }

    suspend fun unloadQwenModel() {
        qwenTranslator.unloadModel()
    }

    suspend fun translateText(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        allowModelDownload: Boolean = true,
        isInterim: Boolean = false,
        bypassOnlineCooldown: Boolean = false,
        onStatus: ((String) -> Unit)? = null,
        onPartialTranslation: ((String) -> Unit)? = null
    ): TranslationOutput {
        val backend = prefs.translatorBackend
        val convertTw = prefs.convertChineseToTraditional
        val cleanText = text.trim()
        val targetBase = targetLanguage.code.lowercase().substringBefore('-').let { if (it == "cmn") "zh" else it }
        return when (backend) {
            TranslatorBackend.BERGAMOT_MARIAN -> {
                if (cleanText.isEmpty()) {
                    return TranslationOutput("", sourceLanguage.code, "MarianMT / Bergamot", 0f)
                }
                if (targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, sourceLanguage)) {
                    val result = if (targetLanguage == TargetLanguage.ZH_TW) {
                        openCcHelper.toTraditionalChinese(cleanText)
                    } else {
                        cleanText
                    }
                    return TranslationOutput(
                        translatedText = result,
                        detectedSourceLanguageCode = "zh",
                        usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                        detectedConfidence = if (sourceLanguage == CohereLanguage.ZH) 1.0f else 0.85f
                    )
                }
                val strongScript = ScriptLanguageResolver.detectByScript(cleanText)
                if (strongScript != null && strongScript.code == targetBase) {
                    return TranslationOutput(
                        translatedText = cleanText,
                        detectedSourceLanguageCode = strongScript.code,
                        usedBackendLabel = "原語言直出",
                        detectedConfidence = strongScript.confidence
                    )
                }
                val detected = openCcHelper.detectLanguageWithConfidence(cleanText, sourceLanguage)
                bergamotTranslator.translate(
                    text = cleanText,
                    sourceHint = sourceLanguage,
                    targetLanguage = targetLanguage,
                    detectedCode = detected.code,
                    detectedConfidence = detected.confidence,
                    allowDownload = allowModelDownload,
                    convertTraditional = convertTw,
                    toTraditionalFn = openCcHelper::toTraditionalChinese,
                    onStatus = onStatus
                )
            }
            TranslatorBackend.LOCAL_QWEN -> {
                if (cleanText.isEmpty()) {
                    return TranslationOutput("", sourceLanguage.code, qwenSnapshot.value.activeVariant?.shortBadgeZh ?: "Qwen3.5", 0f)
                }
                if (targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, sourceLanguage)) {
                    val result = if (targetLanguage == TargetLanguage.ZH_TW) {
                        openCcHelper.toTraditionalChinese(cleanText)
                    } else {
                        cleanText
                    }
                    return TranslationOutput(
                        translatedText = result,
                        detectedSourceLanguageCode = "zh",
                        usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                        detectedConfidence = if (sourceLanguage == CohereLanguage.ZH) 1.0f else 0.85f
                    )
                }
                val strongScript = ScriptLanguageResolver.detectByScript(cleanText)
                if (strongScript != null && strongScript.code == targetBase) {
                    return TranslationOutput(
                        translatedText = cleanText,
                        detectedSourceLanguageCode = strongScript.code,
                        usedBackendLabel = "原語言直出",
                        detectedConfidence = strongScript.confidence
                    )
                }
                val detected = openCcHelper.detectLanguageWithConfidence(cleanText, sourceLanguage)
                if (detected.code == targetBase && detected.confidence >= 0.80f && targetBase != "zh") {
                    return TranslationOutput(
                        translatedText = cleanText,
                        detectedSourceLanguageCode = detected.code,
                        usedBackendLabel = "原語言直出",
                        detectedConfidence = detected.confidence
                    )
                }
                val effectiveHintForQwen = resolveQwenSourceHint(cleanText, sourceLanguage, detected.code, detected.confidence)
                val wrappedPartial: ((String) -> Unit)? = if (onPartialTranslation != null) {
                    { partial ->
                        val formatted = if (targetLanguage == TargetLanguage.ZH_TW) {
                            openCcHelper.toTraditionalChinese(partial)
                        } else {
                            partial
                        }
                        onPartialTranslation(formatted)
                    }
                } else {
                    null
                }
                if (!isInterim) {
                    onStatus?.invoke("${qwenSnapshot.value.activeVariant?.shortBadgeZh ?: "Qwen3.5"} 本機翻譯中...")
                }
                val qwenOut = qwenTranslator.translate(
                    text = cleanText,
                    sourceHint = effectiveHintForQwen,
                    targetLanguage = targetLanguage,
                    isInterim = isInterim,
                    detectedSourceOverride = detected.code,
                    detectedConfidenceOverride = detected.confidence,
                    onPartialTranslation = wrappedPartial
                )
                if (targetLanguage == TargetLanguage.ZH_TW) {
                    qwenOut.copy(translatedText = openCcHelper.toTraditionalChinese(qwenOut.translatedText))
                } else {
                    qwenOut
                }
            }
            TranslatorBackend.CUSTOM_API -> {
                val rawOut = customApiTranslator.translate(
                    text = cleanText,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    endpointUrl = prefs.apiEndpoint,
                    apiKey = prefs.apiKey,
                    modelName = prefs.apiModel
                )
                if (targetLanguage == TargetLanguage.ZH_TW) {
                    rawOut.copy(translatedText = openCcHelper.toTraditionalChinese(rawOut.translatedText))
                } else {
                    rawOut
                }
            }
            TranslatorBackend.HYBRID_DIRECT -> {
                if (cleanText.isEmpty()) {
                    return TranslationOutput("", sourceLanguage.code, "Google 線上直譯", 0f)
                }
                if (targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, sourceLanguage)) {
                    val result = if (targetLanguage == TargetLanguage.ZH_TW) {
                        openCcHelper.toTraditionalChinese(cleanText)
                    } else {
                        cleanText
                    }
                    return TranslationOutput(
                        translatedText = result,
                        detectedSourceLanguageCode = "zh",
                        usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                        detectedConfidence = if (sourceLanguage == CohereLanguage.ZH) 1.0f else 0.85f
                    )
                }

                val strongScript = ScriptLanguageResolver.detectByScript(cleanText)
                if (strongScript != null && strongScript.code == targetBase) {
                    return TranslationOutput(
                        translatedText = cleanText,
                        detectedSourceLanguageCode = strongScript.code,
                        usedBackendLabel = "原語言直出",
                        detectedConfidence = strongScript.confidence
                    )
                }

                var slHint = when {
                    strongScript != null -> strongScript.code
                    sourceLanguage == CohereLanguage.AUTO -> "auto"
                    ScriptLanguageResolver.isPureLatinForNonLatinHint(cleanText, sourceLanguage) -> "auto"
                    else -> sourceLanguage.code
                }
                if (strongScript == null && sourceLanguage != CohereLanguage.AUTO && slHint == targetBase && targetBase != "zh") {
                    val autoDetected = openCcHelper.detectLanguageWithConfidence(cleanText, CohereLanguage.AUTO)
                    if (autoDetected.code == targetBase && autoDetected.confidence >= 0.80f) {
                        return TranslationOutput(
                            translatedText = cleanText,
                            detectedSourceLanguageCode = autoDetected.code,
                            usedBackendLabel = "原語言直出",
                            detectedConfidence = autoDetected.confidence
                        )
                    }
                    slHint = "auto"
                }

                var onlineFailed = false
                if (!googleDirectTranslator.isInCooldown() || bypassOnlineCooldown) {
                    if (!isInterim) {
                        onStatus?.invoke("線上直譯中...")
                    }
                    try {
                        val onlineOut = googleDirectTranslator.translate(
                            text = cleanText,
                            sourceCodeHint = slHint,
                            targetLanguage = targetLanguage,
                            isInterim = isInterim
                        )
                        return if (targetLanguage == TargetLanguage.ZH_TW) {
                            onlineOut.copy(translatedText = openCcHelper.toTraditionalChinese(onlineOut.translatedText))
                        } else {
                            onlineOut
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        onlineFailed = true
                    }
                } else {
                    onlineFailed = true
                }

                // Primary offline fallback: MarianMT / Bergamot (fast, lightweight, zero ML Kit)
                val detectedForOffline = openCcHelper.detectLanguageWithConfidence(cleanText, sourceLanguage)
                try {
                    val bergamotOut = bergamotTranslator.translate(
                        text = cleanText,
                        sourceHint = sourceLanguage,
                        targetLanguage = targetLanguage,
                        detectedCode = detectedForOffline.code,
                        detectedConfidence = detectedForOffline.confidence,
                        allowDownload = allowModelDownload,
                        convertTraditional = convertTw,
                        toTraditionalFn = openCcHelper::toTraditionalChinese,
                        onStatus = onStatus
                    )
                    if (!bergamotOut.isDownloadingModel && bergamotOut.translatedText.isNotBlank()) {
                        return bergamotOut.copy(usedBackendLabel = "${bergamotOut.usedBackendLabel}（離線備援）")
                    }
                    if (bergamotOut.isDownloadingModel && !qwenTranslator.isLoaded) {
                        return bergamotOut
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (bergamotErr: Throwable) {
                    if (!qwenTranslator.isLoaded) {
                        if (onlineFailed) {
                            throw IllegalStateException("線上翻譯暫時無法連線，MarianMT 備援失敗：${bergamotErr.message}", bergamotErr)
                        }
                        throw bergamotErr
                    }
                }

                // Secondary offline fallback: loaded Qwen3.5 LLM (when already resident in RAM)
                if (qwenTranslator.isLoaded && !isInterim) {
                    val effectiveHintForQwen = resolveQwenSourceHint(
                        cleanText, sourceLanguage, detectedForOffline.code, detectedForOffline.confidence
                    )
                    val wrappedPartial: ((String) -> Unit)? = if (onPartialTranslation != null) {
                        { partial ->
                            val formatted = if (targetLanguage == TargetLanguage.ZH_TW) {
                                openCcHelper.toTraditionalChinese(partial)
                            } else {
                                partial
                            }
                            onPartialTranslation(formatted)
                        }
                    } else {
                        null
                    }
                    onStatus?.invoke("${qwenSnapshot.value.activeVariant?.shortBadgeZh ?: "Qwen3.5"} 離線備援翻譯中...")
                    val qwenOut = qwenTranslator.translate(
                        text = cleanText,
                        sourceHint = effectiveHintForQwen,
                        targetLanguage = targetLanguage,
                        isInterim = false,
                        detectedSourceOverride = detectedForOffline.code,
                        detectedConfidenceOverride = detectedForOffline.confidence,
                        onPartialTranslation = wrappedPartial
                    )
                    val finalText = if (targetLanguage == TargetLanguage.ZH_TW) {
                        openCcHelper.toTraditionalChinese(qwenOut.translatedText)
                    } else {
                        qwenOut.translatedText
                    }
                    return qwenOut.copy(
                        translatedText = finalText,
                        usedBackendLabel = "${qwenOut.usedBackendLabel}（離線備援）"
                    )
                }

                throw IllegalStateException("線上翻譯暫時無法連線，且尚未安裝對應的 MarianMT 離線語言包")
            }
        }
    }

    private fun resolveQwenSourceHint(
        cleanText: String,
        sourceLanguage: CohereLanguage,
        detectedCode: String,
        detectedConfidence: Float
    ): CohereLanguage {
        return if (
            sourceLanguage == CohereLanguage.AUTO ||
            ScriptLanguageResolver.isPureLatinForNonLatinHint(cleanText, sourceLanguage)
        ) {
            if (detectedConfidence >= 0.70f) {
                CohereLanguage.entries.firstOrNull { it != CohereLanguage.AUTO && it.code == detectedCode }
                    ?: CohereLanguage.AUTO
            } else {
                CohereLanguage.AUTO
            }
        } else {
            sourceLanguage
        }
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
        val useRepetitionGuard = prefs.enableRepetitionGuard || forceRepetitionGuard
        val useSanitizer = prefs.enableTranscriptSanitizer
        val convertPartialTw = convertTraditional || prefs.targetLanguage == TargetLanguage.ZH_TW
        val wrappedPartial: ((String) -> Unit)? = if (onPartialText != null) {
            { partial ->
                val outPartial = if (
                    partial.isNotEmpty() &&
                    convertPartialTw &&
                    ScriptLanguageResolver.isPureChineseCandidate(partial, sourceLanguage)
                ) {
                    openCcHelper.toTraditionalChinese(partial)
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
                enableRepetitionGuard = useRepetitionGuard,
                maxTokensCap = maxTokensCap
            )
        }
        val cleanRaw = if (useSanitizer) {
            TranscriptSanitizer.clean(asrResult.text)
        } else {
            asrResult.text.trim()
        }
        val displayTranscript = if (
            cleanRaw.isNotEmpty() &&
            convertPartialTw &&
            ScriptLanguageResolver.isPureChineseCandidate(cleanRaw, sourceLanguage)
        ) {
            openCcHelper.toTraditionalChinese(cleanRaw)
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
        allowModelDownload: Boolean = true,
        isInterim: Boolean = false,
        onPartialText: ((String) -> Unit)? = null,
        onFirstToken: ((Long) -> Unit)? = null,
        onChunkProgress: ((Int, Int) -> Unit)? = null,
        onTranslateStatus: ((String) -> Unit)? = null,
        onPartialTranslation: ((String) -> Unit)? = null,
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
        var isDownloading = false
        var statusNotice: String? = null

        if (autoTranslate && isCancelled?.invoke() != true) {
            val txStartNs = System.nanoTime()
            try {
                val out = translateText(
                    text = asrOnly.cleanRawText,
                    sourceLanguage = translationSourceLanguage,
                    targetLanguage = targetLanguage,
                    allowModelDownload = allowModelDownload,
                    isInterim = isInterim,
                    onStatus = onTranslateStatus,
                    onPartialTranslation = onPartialTranslation
                )
                translateMs = max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                translated = out.translatedText
                detected = out.detectedSourceLanguageCode
                detectedConf = out.detectedConfidence
                backendLabel = out.usedBackendLabel
                isDownloading = out.isDownloadingModel
                statusNotice = out.statusNotice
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
            detectedConfidence = detectedConf,
            isDownloadingModel = isDownloading,
            statusNotice = statusNotice
        )
    }

    fun formatForDisplay(text: String, sourceLanguage: CohereLanguage = prefs.sourceLanguage): String {
        return if (
            prefs.convertChineseToTraditional &&
            ScriptLanguageResolver.isPureChineseCandidate(text, sourceLanguage)
        ) {
            openCcHelper.toTraditionalChinese(text)
        } else {
            text
        }
    }

    fun release() {
        runCatching { engine?.close() }
        engine = null
        runCatching { qwenTranslator.close() }
        runCatching { bergamotTranslator.close() }
    }
}
