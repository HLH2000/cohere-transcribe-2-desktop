package com.cohere.transcribe.translator.service

import android.content.Context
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
import com.cohere.transcribe.translator.translate.MlKitOfflineTranslator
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
    val mlKitTranslator = MlKitOfflineTranslator(appContext)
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

    private val _liveOverlayState = MutableStateFlow(LiveOverlayState(captureSource = prefs.liveCaptureSource))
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
            mlKitTranslator.refreshDownloadedModels()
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
        val updated = listOf(item) + _history.value
        _history.value = updated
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

    suspend fun deleteHistoryItem(id: String) {
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        historySaveMutex.withLock {
            historyRepo.saveAll(updated)
        }
    }

    suspend fun clearHistory() {
        _history.value = emptyList()
        historySaveMutex.withLock {
            historyRepo.saveAll(emptyList())
        }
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
            preRollMs = 192,
            interimIntervalMs = 1_000,
            minInterimMs = 800,
            enableInterim = prefs.liveInterimEnabled,
            enableStrictVadFilter = prefs.enableStrictVadFilter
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
            variant == QwenLlmModelVariant.QWEN_3_5_4B_Q4_K_M && hw.totalRamGb < 10.5 ->
                "提示：此裝置記憶體為 %.1f GB，Qwen3.5 4B 同時搭配語音辨識可能較吃緊；若閃退建議改用 2B 或 0.8B。".format(hw.totalRamGb)
            variant == QwenLlmModelVariant.QWEN_3_5_4B_Q4_K_M &&
                engineSnapshot.value.activeVariant == CohereModelVariant.COHERE_2_FULL_INT8 ->
                "提示：目前同時載入 Cohere Full 2.1B 與 Qwen3.5 4B，建議將語音模型切回 Nano 450M 以保留足夠記憶體。"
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
            TranslatorBackend.LOCAL_QWEN -> {
                if (cleanText.isEmpty()) {
                    return TranslationOutput("", sourceLanguage.code, qwenSnapshot.value.activeVariant?.shortBadgeZh ?: "Qwen3.5", 0f)
                }
                if (targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, sourceLanguage)) {
                    val result = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                        mlKitTranslator.toTraditionalChinese(cleanText)
                    } else {
                        cleanText
                    }
                    return TranslationOutput(
                        translatedText = result,
                        detectedSourceLanguageCode = "zh",
                        usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) "OpenCC 繁中轉換" else "原語言直出",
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
                val detected = mlKitTranslator.detectLanguageWithConfidence(cleanText, sourceLanguage)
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
                        val formatted = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                            mlKitTranslator.toTraditionalChinese(partial)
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
                if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                    qwenOut.copy(translatedText = mlKitTranslator.toTraditionalChinese(qwenOut.translatedText))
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
                if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                    rawOut.copy(translatedText = mlKitTranslator.toTraditionalChinese(rawOut.translatedText))
                } else {
                    rawOut
                }
            }
            TranslatorBackend.HYBRID_DIRECT -> {
                if (cleanText.isEmpty()) {
                    return TranslationOutput("", sourceLanguage.code, "Google 線上直譯", 0f)
                }
                if (targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, sourceLanguage)) {
                    val result = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                        mlKitTranslator.toTraditionalChinese(cleanText)
                    } else {
                        cleanText
                    }
                    return TranslationOutput(
                        translatedText = result,
                        detectedSourceLanguageCode = "zh",
                        usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) "OpenCC 繁中轉換" else "原語言直出",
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
                    val autoDetected = mlKitTranslator.detectLanguageWithConfidence(cleanText, CohereLanguage.AUTO)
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
                        return if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                            onlineOut.copy(translatedText = mlKitTranslator.toTraditionalChinese(onlineOut.translatedText))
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

                if (qwenTranslator.isLoaded && !isInterim) {
                    try {
                        val detected = mlKitTranslator.detectLanguageWithConfidence(cleanText, sourceLanguage)
                        val effectiveHintForQwen = resolveQwenSourceHint(cleanText, sourceLanguage, detected.code, detected.confidence)
                        val wrappedPartial: ((String) -> Unit)? = if (onPartialTranslation != null) {
                            { partial ->
                                val formatted = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                                    mlKitTranslator.toTraditionalChinese(partial)
                                } else {
                                    partial
                                }
                                onPartialTranslation(formatted)
                            }
                        } else {
                            null
                        }
                        onStatus?.invoke("${qwenSnapshot.value.activeVariant?.shortBadgeZh ?: "本機 LLM"} 離線備援翻譯中...")
                        val qwenOut = qwenTranslator.translate(
                            text = cleanText,
                            sourceHint = effectiveHintForQwen,
                            targetLanguage = targetLanguage,
                            isInterim = false,
                            detectedSourceOverride = detected.code,
                            detectedConfidenceOverride = detected.confidence,
                            onPartialTranslation = wrappedPartial
                        )
                        val finalText = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                            mlKitTranslator.toTraditionalChinese(qwenOut.translatedText)
                        } else {
                            qwenOut.translatedText
                        }
                        return qwenOut.copy(
                            translatedText = finalText,
                            usedBackendLabel = "${qwenOut.usedBackendLabel}（離線備援）"
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Fall through to Bergamot / ML Kit Offline backup
                    }
                }

                // Prefer already-installed Bergamot/MarianMT route (zero download, instant local NMT)
                try {
                    val detectedForBergamot = mlKitTranslator.detectLanguageWithConfidence(cleanText, sourceLanguage)
                    if (bergamotTranslator.hasLocalRouteInstalled(detectedForBergamot.code, targetLanguage)) {
                        val bergamotOut = bergamotTranslator.translate(
                            text = cleanText,
                            sourceHint = sourceLanguage,
                            targetLanguage = targetLanguage,
                            detectedCode = detectedForBergamot.code,
                            detectedConfidence = detectedForBergamot.confidence,
                            allowDownload = false,
                            convertTraditional = convertTw,
                            toTraditionalFn = mlKitTranslator::toTraditionalChinese,
                            onStatus = onStatus
                        )
                        if (!bergamotOut.isDownloadingModel && bergamotOut.translatedText.isNotBlank()) {
                            return bergamotOut.copy(usedBackendLabel = "${bergamotOut.usedBackendLabel}（離線備援）")
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Fall through to ML Kit Offline backup
                }

                try {
                    val offlineOut = mlKitTranslator.translate(
                        text = cleanText,
                        sourceHint = sourceLanguage,
                        targetLanguage = targetLanguage,
                        allowDownload = allowModelDownload,
                        onStatus = onStatus
                    )
                    if (!offlineOut.isDownloadingModel) {
                        offlineOut.copy(usedBackendLabel = "${offlineOut.usedBackendLabel}（離線備援）")
                    } else {
                        offlineOut
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (offlineErr: Throwable) {
                    if (onlineFailed) {
                        throw IllegalStateException("線上翻譯暫時無法連線，離線備援失敗：${offlineErr.message}", offlineErr)
                    }
                    throw offlineErr
                }
            }
            TranslatorBackend.BERGAMOT_MARIAN -> {
                if (cleanText.isEmpty()) {
                    return TranslationOutput("", sourceLanguage.code, "MarianMT / Bergamot", 0f)
                }
                if (targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, sourceLanguage)) {
                    val result = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) {
                        mlKitTranslator.toTraditionalChinese(cleanText)
                    } else {
                        cleanText
                    }
                    return TranslationOutput(
                        translatedText = result,
                        detectedSourceLanguageCode = "zh",
                        usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW && convertTw) "OpenCC 繁中轉換" else "原語言直出",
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
                val detected = mlKitTranslator.detectLanguageWithConfidence(cleanText, sourceLanguage)
                bergamotTranslator.translate(
                    text = cleanText,
                    sourceHint = sourceLanguage,
                    targetLanguage = targetLanguage,
                    detectedCode = detected.code,
                    detectedConfidence = detected.confidence,
                    allowDownload = allowModelDownload,
                    convertTraditional = convertTw,
                    toTraditionalFn = mlKitTranslator::toTraditionalChinese,
                    onStatus = onStatus
                )
            }
            TranslatorBackend.MLKIT_OFFLINE -> {
                mlKitTranslator.translate(
                    text = cleanText,
                    sourceHint = sourceLanguage,
                    targetLanguage = targetLanguage,
                    allowDownload = allowModelDownload,
                    onStatus = onStatus
                )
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
        onPartialText: ((String) -> Unit)? = null,
        onFirstToken: ((Long) -> Unit)? = null,
        onChunkProgress: ((Int, Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null
    ): AsrOnlyResult? {
        val currentEngine = engine ?: return null
        val useRepetitionGuard = prefs.enableRepetitionGuard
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
                enableRepetitionGuard = useRepetitionGuard
            )
        }
        val cleanRaw = if (useSanitizer) {
            TranscriptSanitizer.clean(asrResult.text)
        } else {
            asrResult.text.trim()
        }
        val displayTranscript = if (
            cleanRaw.isNotEmpty() &&
            convertTraditional &&
            ScriptLanguageResolver.isPureChineseCandidate(cleanRaw, sourceLanguage)
        ) {
            mlKitTranslator.toTraditionalChinese(cleanRaw)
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
            mlKitTranslator.toTraditionalChinese(text)
        } else {
            text
        }
    }

    fun release() {
        runCatching { engine?.close() }
        engine = null
        runCatching { qwenTranslator.close() }
        runCatching { bergamotTranslator.close() }
        mlKitTranslator.close()
    }
}
