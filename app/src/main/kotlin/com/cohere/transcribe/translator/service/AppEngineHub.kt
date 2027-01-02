package com.cohere.transcribe.translator.service

import android.content.Context
import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.core.AppThemeMode
import com.cohere.transcribe.core.AppUiLanguage
import com.cohere.transcribe.core.AsrExecutionMode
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
import com.cohere.transcribe.core.SubtitleExporter
import com.cohere.transcribe.core.TimedTranscriptSegment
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

data class AndroidAsrBenchmarkEntry(
    val engineId: String,
    val engineName: String,
    val status: AndroidBenchmarkStatus,
    val asrMs: Long = 0L,
    val ttftMs: Long = 0L,
    val rtf: Double = 0.0,
    val transcript: String = "",
    val note: String = ""
)

data class AndroidBenchmarkEntry(
    val backend: TranslatorBackend,
    val engineName: String,
    val status: AndroidBenchmarkStatus,
    val avgLatencyMs: Long = 0L,
    val charsPerSec: Double = 0.0,
    val sampleTranslation: String = "",
    val note: String = "",
    val e2eLatencyMs: Long = 0L
)

data class AndroidBenchmarkReport(
    val timestampMs: Long = System.currentTimeMillis(),
    val targetLanguage: TargetLanguage,
    val entries: List<AndroidBenchmarkEntry>,
    val recommendedBackend: TranslatorBackend?,
    val recommendationReason: String,
    val audioLabel: String = "",
    val audioDurationSec: Double = 0.0,
    val decodeAndVadMs: Long = 0L,
    val asrResults: List<AndroidAsrBenchmarkEntry> = emptyList(),
    val asrTranscript: String = "",
    val cacheBypassed: Boolean = true,
    val runNumber: Int = 1
)

data class AndroidAsrBenchmarkReport(
    val timestampMs: Long = System.currentTimeMillis(),
    val audioLabel: String,
    val audioDurationSec: Double,
    val decodeAndVadMs: Long,
    val entries: List<AndroidAsrBenchmarkEntry>,
    val recommendedMode: AsrExecutionMode,
    val recommendationReason: String,
    val runNumber: Int = 1
)

data class TimedMediaResult(
    val segments: List<TimedTranscriptSegment>,
    val fullTranscript: String,
    val fullTranslation: String,
    val audioDurationSec: Double,
    val asrLatencyMs: Long,
    val translateLatencyMs: Long,
    val rtf: Double,
    val detectedSourceCode: String,
    val backendLabel: String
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

    @Volatile
    var senseVoiceEngine: com.cohere.transcribe.core.SenseVoiceEngine? = null
        private set

    private val senseVoiceMutex = Mutex()
    private val senseVoiceCancelDownload = java.util.concurrent.atomic.AtomicBoolean(false)
    private val benchmarkRunCounter = java.util.concurrent.atomic.AtomicInteger(0)
    private val asrBenchRunCounter = java.util.concurrent.atomic.AtomicInteger(0)

    data class AndroidSenseVoiceState(
        val isDownloaded: Boolean = false,
        val isLoaded: Boolean = false,
        val isLoading: Boolean = false,
        val isDownloading: Boolean = false,
        val downloadProgress: Float = 0f,
        val error: String? = null
    )

    private val _senseVoiceState = MutableStateFlow(
        AndroidSenseVoiceState(
            isDownloaded = com.cohere.transcribe.translator.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded(appContext)
        )
    )
    val senseVoiceState: StateFlow<AndroidSenseVoiceState> = _senseVoiceState.asStateFlow()

    private val _engineSnapshot = MutableStateFlow(EngineSessionSnapshot())
    val engineSnapshot: StateFlow<EngineSessionSnapshot> = _engineSnapshot.asStateFlow()

    val qwenSnapshot: StateFlow<QwenSessionSnapshot>
        get() = qwenTranslator.snapshot

    private val _uiLanguage = MutableStateFlow(prefs.uiLanguage)
    val uiLanguage: StateFlow<AppUiLanguage> = _uiLanguage.asStateFlow()

    private val _themeMode = MutableStateFlow(prefs.themeMode)
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _noHistoryMode = MutableStateFlow(prefs.noHistoryMode)
    val noHistoryMode: StateFlow<Boolean> = _noHistoryMode.asStateFlow()

    private val _benchmarkReport = MutableStateFlow<AndroidBenchmarkReport?>(null)
    val benchmarkReport: StateFlow<AndroidBenchmarkReport?> = _benchmarkReport.asStateFlow()

    private val _isBenchmarkRunning = MutableStateFlow(false)
    val isBenchmarkRunning: StateFlow<Boolean> = _isBenchmarkRunning.asStateFlow()

    private val _asrBenchmarkReport = MutableStateFlow<AndroidAsrBenchmarkReport?>(null)
    val asrBenchmarkReport: StateFlow<AndroidAsrBenchmarkReport?> = _asrBenchmarkReport.asStateFlow()

    private val _isAsrBenchmarkRunning = MutableStateFlow(false)
    val isAsrBenchmarkRunning: StateFlow<Boolean> = _isAsrBenchmarkRunning.asStateFlow()

    fun setThemeMode(mode: AppThemeMode) {
        prefs.themeMode = mode
        _themeMode.value = mode
    }

    fun isLightThemeNow(): Boolean = when (_themeMode.value) {
        AppThemeMode.LIGHT -> true
        AppThemeMode.DARK -> false
        AppThemeMode.SYSTEM -> {
            val mask = appContext.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
            mask != android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }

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
        val updated = _history.value.map { item ->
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
        if (changed) {
            _history.value = updated
            bgIoScope.launch {
                historySaveMutex.withLock {
                    historyRepo.saveAll(_history.value)
                }
            }
        }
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

    @Volatile private var cachedGlossaryRaw: String = "\u0000"
    @Volatile private var cachedGlossaryEntries: List<com.cohere.transcribe.core.GlossaryEntry> = emptyList()
    @Volatile private var cachedGlossaryHash: String = ""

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

    private fun postProcessTranslation(
        sourceText: String,
        out: TranslationOutput,
        targetLanguage: TargetLanguage,
        entries: List<com.cohere.transcribe.core.GlossaryEntry>
    ): TranslationOutput {
        val aligned = if (entries.isNotEmpty()) {
            com.cohere.transcribe.core.GlossaryBiasing.applyPostTranslationGlossary(sourceText, out.translatedText, entries)
        } else {
            out.translatedText
        }
        return if (targetLanguage == TargetLanguage.ZH_TW) {
            val converted = openCcHelper.toTraditionalChinese(aligned)
            val preserved = if (entries.isNotEmpty()) {
                com.cohere.transcribe.core.GlossaryBiasing.preserveTargetTermsAfterOpenCc(
                    sourceText, converted, entries, openCcHelper::toTraditionalChinese
                )
            } else {
                converted
            }
            out.copy(translatedText = preserved)
        } else {
            if (aligned != out.translatedText) out.copy(translatedText = aligned) else out
        }
    }

    suspend fun downloadSenseVoice(): Result<Unit> = withContext(Dispatchers.IO) {
        val pack = com.cohere.transcribe.translator.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8
        if (pack.isDownloaded(appContext)) {
            _senseVoiceState.update { it.copy(isDownloaded = true, isLoaded = senseVoiceEngine != null) }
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
            val dir = pack.directory(appContext)
            val totalExpected = pack.files.sumOf { it.expectedSizeBytes }.coerceAtLeast(1L)
            var done = 0L
            for (spec in pack.files) {
                val target = File(dir, spec.fileName)
                if (target.isFile && target.length() >= spec.expectedSizeBytes * 95L / 100L) {
                    done += target.length()
                    continue
                }
                val part = File(dir, "${spec.fileName}.part")
                val req = okhttp3.Request.Builder().url(spec.url).build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code} downloading ${spec.fileName}")
                    val body = resp.body ?: error("Empty body")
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
                                val frac = ((done + fileBytes).toFloat() / totalExpected.toFloat()).coerceIn(0f, 0.99f)
                                _senseVoiceState.update { it.copy(downloadProgress = frac) }
                            }
                        }
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    done += fileBytes
                }
            }
            _senseVoiceState.update { it.copy(isDownloaded = true, isDownloading = false, downloadProgress = 1f, error = null) }
            Result.success(Unit)
        } catch (t: Throwable) {
            _senseVoiceState.update {
                it.copy(isDownloading = false, error = if (t is CancellationException) null else (t.message ?: "Download failed"))
            }
            Result.failure(t)
        }
    }

    fun cancelSenseVoiceDownload() { senseVoiceCancelDownload.set(true) }

    suspend fun loadSenseVoice(threads: Int = (prefs.numThreads / 2).coerceIn(2, 4)): Result<Unit> = senseVoiceMutex.withLock {
        if (senseVoiceEngine != null) return@withLock Result.success(Unit)
        val paths = com.cohere.transcribe.translator.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.resolvePaths(appContext)
            ?: return@withLock Result.failure(IllegalStateException("SenseVoice-Small INT8 not downloaded"))
        _senseVoiceState.update { it.copy(isLoading = true, error = null) }
        return@withLock try {
            val created = withContext(Dispatchers.IO) {
                com.cohere.transcribe.core.SenseVoiceEngine(paths, numThreads = threads.coerceIn(1, 4), allowSpinning = false)
            }
            senseVoiceEngine = created
            _senseVoiceState.update { it.copy(isDownloaded = true, isLoaded = true, isLoading = false, error = null) }
            Result.success(Unit)
        } catch (t: Throwable) {
            _senseVoiceState.update { it.copy(isLoading = false, error = t.message ?: "Load failed") }
            Result.failure(t)
        }
    }

    suspend fun unloadSenseVoice() = senseVoiceMutex.withLock {
        val old = senseVoiceEngine
        senseVoiceEngine = null
        runCatching { old?.close() }
        _senseVoiceState.update { it.copy(isLoaded = false, isLoading = false) }
    }

    suspend fun deleteSenseVoice() {
        unloadSenseVoice()
        val dir = File(appContext.filesDir, "models/${com.cohere.transcribe.translator.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.id}")
        withContext(Dispatchers.IO) { runCatching { dir.deleteRecursively() } }
        _senseVoiceState.update { it.copy(isDownloaded = false, isLoaded = false, downloadProgress = 0f, error = null) }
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

    suspend fun runTranslationBenchmark(
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        audioPreset: String = "auto",
        customAudioUri: android.net.Uri? = null
    ): AndroidBenchmarkReport {
        _isBenchmarkRunning.value = true
        val runNumber = benchmarkRunCounter.incrementAndGet()
        val convertTw = prefs.convertChineseToTraditional
        val wasQwenLoaded = qwenTranslator.isLoaded
        val priorQwenVariant = qwenSnapshot.value.activeVariant
        val entries = mutableListOf<AndroidBenchmarkEntry>()
        val asrResults = mutableListOf<AndroidAsrBenchmarkEntry>()

        try {
            val resolvedPreset = when {
                customAudioUri != null -> "custom"
                audioPreset == "en" || audioPreset == "ja" || audioPreset == "zh" -> audioPreset
                prefs.sourceLanguage == CohereLanguage.JA -> "ja"
                targetLanguage == TargetLanguage.EN -> "zh"
                else -> "en"
            }
            val audioLabel = when (resolvedPreset) {
                "custom" -> customAudioUri?.lastPathSegment ?: "custom.wav"
                "ja" -> "內建日文語音 (7.2s)"
                "zh" -> "內建中文語音 (5.6s)"
                else -> "內建英文語音 (7.2s)"
            }
            val decodeStartNs = System.nanoTime()
            val wavSamples: FloatArray
            val audioDurSec: Double
            if (customAudioUri != null) {
                val decoded = com.cohere.transcribe.translator.audio.AndroidMediaAudioDecoder.decodeUriWithMetrics(appContext, customAudioUri)
                wavSamples = decoded.samples
                audioDurSec = decoded.samples.size / 16_000.0
            } else {
                val assetName = when (resolvedPreset) {
                    "ja" -> "benchmark/bench_ja.wav"
                    "zh" -> "benchmark/bench_zh.wav"
                    else -> "benchmark/bench_en.wav"
                }
                val wav = appContext.assets.open(assetName).use {
                    com.cohere.transcribe.core.WavBenchmarkReader.readPcm16MonoFloat(it)
                }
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

            val sampleSrc = when (resolvedPreset) {
                "ja" -> CohereLanguage.JA
                "zh" -> CohereLanguage.ZH
                "en" -> CohereLanguage.EN
                else -> prefs.sourceLanguage
            }
            var svMs = 0L
            var svTranscript = ""
            val hadSvLoaded = senseVoiceEngine != null
            if (hadSvLoaded || com.cohere.transcribe.translator.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded(appContext)) {
                try {
                    if (!hadSvLoaded) loadSenseVoice((prefs.numThreads / 2).coerceIn(2, 4)).getOrThrow()
                    val sv = senseVoiceEngine ?: error("SenseVoice unavailable")
                    val svRes = sv.transcribe(wavSamples, sampleSrc)
                    svMs = svRes.inferenceTimeMs
                    svTranscript = svRes.text.trim()
                    asrResults += AndroidAsrBenchmarkEntry(
                        engineId = "sensevoice_small_int8",
                        engineName = "SenseVoice-Small INT8",
                        status = AndroidBenchmarkStatus.MEASURED,
                        asrMs = svRes.inferenceTimeMs,
                        ttftMs = svRes.inferenceTimeMs,
                        rtf = svRes.rtf,
                        transcript = svTranscript,
                        note = "${svRes.detectedLanguageCode} • ${svRes.eventTag}"
                    )
                } catch (t: Throwable) {
                    asrResults += AndroidAsrBenchmarkEntry(
                        engineId = "sensevoice_small_int8",
                        engineName = "SenseVoice-Small INT8",
                        status = AndroidBenchmarkStatus.FAILED,
                        note = t.message?.take(60).orEmpty()
                    )
                } finally {
                    if (!hadSvLoaded) unloadSenseVoice()
                }
            } else {
                asrResults += AndroidAsrBenchmarkEntry(
                    engineId = "sensevoice_small_int8",
                    engineName = "SenseVoice-Small INT8",
                    status = AndroidBenchmarkStatus.NOT_INSTALLED,
                    note = "未下載 (228 MB)"
                )
            }

            var cohereMs = 0L
            var cohereTranscript = ""
            val curCohere = engine
            if (curCohere != null) {
                try {
                    val cRes = curCohere.transcribe(
                        audioSamples = wavSamples,
                        language = sampleSrc,
                        mode = prefs.transcriptMode,
                        enableRepetitionGuard = true
                    )
                    cohereMs = cRes.inferenceTimeMs
                    cohereTranscript = cRes.text.trim()
                    asrResults += AndroidAsrBenchmarkEntry(
                        engineId = prefs.selectedModelVariant.id,
                        engineName = "Cohere Transcribe 2.0",
                        status = AndroidBenchmarkStatus.MEASURED,
                        asrMs = cRes.inferenceTimeMs,
                        ttftMs = cRes.firstTokenLatencyMs,
                        rtf = cRes.rtf,
                        transcript = cohereTranscript,
                        note = cRes.modelInfo.providerLabel
                    )
                } catch (t: Throwable) {
                    asrResults += AndroidAsrBenchmarkEntry(
                        engineId = prefs.selectedModelVariant.id,
                        engineName = "Cohere Transcribe 2.0",
                        status = AndroidBenchmarkStatus.FAILED,
                        note = t.message?.take(60).orEmpty()
                    )
                }
            } else {
                asrResults += AndroidAsrBenchmarkEntry(
                    engineId = prefs.selectedModelVariant.id,
                    engineName = "Cohere Transcribe 2.0",
                    status = AndroidBenchmarkStatus.NOT_INSTALLED,
                    note = "請先載入 Cohere 模型"
                )
            }

            if (svMs > 0L && cohereMs > 0L) {
                asrResults += AndroidAsrBenchmarkEntry(
                    engineId = "dual_model",
                    engineName = "雙模型 (SV 首句 + Cohere 精修)",
                    status = AndroidBenchmarkStatus.MEASURED,
                    asrMs = svMs,
                    ttftMs = svMs,
                    rtf = if (audioDurSec > 0.0) (svMs / 1000.0) / audioDurSec else 0.0,
                    transcript = cohereTranscript.ifBlank { svTranscript },
                    note = "首句 ${svMs}ms / 精修 ${cohereMs}ms"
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
            val txTarget = if (sampleSrc == CohereLanguage.ZH && targetLanguage == TargetLanguage.ZH_TW) {
                TargetLanguage.EN
            } else {
                targetLanguage
            }

            // 1. MarianMT / Bergamot (bypassCache = true)
            val detectedCode = if (sampleSrc == CohereLanguage.ZH) {
                if ("zh-Hant->en" in bergamotTranslator.installedPairs.value) "zh-Hant" else "zh-Hans"
            } else if (sampleSrc == CohereLanguage.JA) "ja" else "en"
            val hasMarianRoute = bergamotTranslator.hasLocalRouteInstalled(detectedCode, txTarget)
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
                            text = effectiveTranscript,
                            sourceHint = sampleSrc,
                            targetLanguage = txTarget,
                            detectedCode = detectedCode,
                            detectedConfidence = 1f,
                            allowDownload = false,
                            convertTraditional = convertTw,
                            toTraditionalFn = openCcHelper::toTraditionalChinese,
                            bypassCache = true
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
                            charsPerSec = (effectiveTranscript.length * 1000.0) / ms.toDouble(),
                            sampleTranslation = txt,
                            e2eLatencyMs = decodeAndVadMs + primaryAsrMs + ms,
                            note = "無快取實測 • 推薦預設"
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

            // 2. Local Qwen3.5 GGUF (bypassCache = true)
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
                            text = effectiveTranscript,
                            sourceHint = sampleSrc,
                            targetLanguage = txTarget,
                            isInterim = false,
                            bypassCache = true
                        )
                        val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                        val formatted = if (txTarget == TargetLanguage.ZH_TW && convertTw) {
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
                            charsPerSec = (effectiveTranscript.length * 1000.0) / ms.toDouble(),
                            sampleTranslation = txt,
                            e2eLatencyMs = decodeAndVadMs + primaryAsrMs + ms,
                            note = "無快取實測 • 較吃算力與記憶體"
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

            // 3. Google Direct online (bypassCache = true)
            val googleRes = withContext(Dispatchers.IO) {
                runCatching {
                    val t0 = System.nanoTime()
                    val out = googleDirectTranslator.translate(
                        text = effectiveTranscript,
                        sourceCodeHint = sampleSrc.code,
                        targetLanguage = txTarget,
                        isInterim = false,
                        bypassCache = true
                    )
                    val ms = max(1L, (System.nanoTime() - t0) / 1_000_000L)
                    val formatted = if (txTarget == TargetLanguage.ZH_TW) {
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
                        charsPerSec = (effectiveTranscript.length * 1000.0) / ms.toDouble(),
                        sampleTranslation = txt,
                        e2eLatencyMs = decodeAndVadMs + primaryAsrMs + ms,
                        note = "無快取實測 • 需網路連線"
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
                marianEntry != null -> "實測 #$runNumber 推薦：MarianMT / Bergamot（無快取 ${marianEntry.avgLatencyMs} ms • 端到端 ${marianEntry.e2eLatencyMs} ms）"
                best != null -> "實測 #$runNumber 推薦：${best.engineName}（無快取 ${best.avgLatencyMs} ms • 端到端 ${best.e2eLatencyMs} ms）"
                else -> "建議先一鍵全裝 MarianMT / Bergamot 語言包後再執行 E2E 實測。"
            }
            val report = AndroidBenchmarkReport(
                targetLanguage = txTarget,
                entries = entries,
                recommendedBackend = best?.backend ?: TranslatorBackend.BERGAMOT_MARIAN,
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

    suspend fun runAsrBenchmark(
        audioPreset: String = "auto"
    ): AndroidAsrBenchmarkReport {
        _isAsrBenchmarkRunning.value = true
        val runNumber = asrBenchRunCounter.incrementAndGet()
        val entries = mutableListOf<AndroidAsrBenchmarkEntry>()
        try {
            val resolvedPreset = when (audioPreset) {
                "en", "ja", "zh" -> audioPreset
                else -> when {
                    prefs.sourceLanguage == CohereLanguage.JA -> "ja"
                    prefs.targetLanguage == TargetLanguage.EN -> "zh"
                    else -> "en"
                }
            }
            val assetName = when (resolvedPreset) {
                "ja" -> "benchmark/bench_ja.wav"
                "zh" -> "benchmark/bench_zh.wav"
                else -> "benchmark/bench_en.wav"
            }
            val audioLabel = when (resolvedPreset) {
                "ja" -> "內建日文語音 (7.2s)"
                "zh" -> "內建中文語音 (5.6s)"
                else -> "內建英文語音 (7.2s)"
            }
            val sampleSrc = when (resolvedPreset) {
                "ja" -> CohereLanguage.JA
                "zh" -> CohereLanguage.ZH
                else -> CohereLanguage.EN
            }
            val decodeStartNs = System.nanoTime()
            val wav = withContext(Dispatchers.IO) {
                appContext.assets.open(assetName).use {
                    com.cohere.transcribe.core.WavBenchmarkReader.readPcm16MonoFloat(it)
                }
            }
            val vad = openSileroVadOrNull()
            try {
                if (vad != null) {
                    val frame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
                    var pos = 0
                    while (pos + frame.size <= wav.samples.size) {
                        System.arraycopy(wav.samples, pos, frame, 0, frame.size)
                        runCatching { vad.predictSpeechProbability(frame) }
                        pos += frame.size
                    }
                }
            } finally {
                runCatching { vad?.close() }
            }
            val decodeAndVadMs = max(1L, (System.nanoTime() - decodeStartNs) / 1_000_000L)

            var svMs = 0L
            var svTranscript = ""
            val hadSvLoaded = senseVoiceEngine != null
            if (hadSvLoaded || com.cohere.transcribe.translator.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded(appContext)) {
                try {
                    if (!hadSvLoaded) loadSenseVoice((prefs.numThreads / 2).coerceIn(2, 4)).getOrThrow()
                    val sv = senseVoiceEngine ?: error("SenseVoice unavailable")
                    val svRes = withContext(Dispatchers.Default) { sv.transcribe(wav.samples, sampleSrc) }
                    svMs = svRes.inferenceTimeMs
                    svTranscript = svRes.text.trim()
                    entries += AndroidAsrBenchmarkEntry(
                        engineId = "sensevoice_small_int8",
                        engineName = "SenseVoice-Small INT8",
                        status = AndroidBenchmarkStatus.MEASURED,
                        asrMs = svRes.inferenceTimeMs,
                        ttftMs = svRes.inferenceTimeMs,
                        rtf = svRes.rtf,
                        transcript = svTranscript,
                        note = "${svRes.detectedLanguageCode} • ${svRes.eventTag}"
                    )
                } catch (t: Throwable) {
                    entries += AndroidAsrBenchmarkEntry(
                        engineId = "sensevoice_small_int8",
                        engineName = "SenseVoice-Small INT8",
                        status = AndroidBenchmarkStatus.FAILED,
                        note = t.message?.take(60).orEmpty()
                    )
                } finally {
                    if (!hadSvLoaded) unloadSenseVoice()
                }
            } else {
                entries += AndroidAsrBenchmarkEntry(
                    engineId = "sensevoice_small_int8",
                    engineName = "SenseVoice-Small INT8",
                    status = AndroidBenchmarkStatus.NOT_INSTALLED,
                    note = "未下載 (228 MB)"
                )
            }

            var cohereMs = 0L
            var cohereTranscript = ""
            val curCohere = engine
            if (curCohere != null) {
                try {
                    val cRes = withContext(Dispatchers.Default) {
                        curCohere.transcribe(
                            audioSamples = wav.samples,
                            language = sampleSrc,
                            mode = prefs.transcriptMode,
                            enableRepetitionGuard = true
                        )
                    }
                    cohereMs = cRes.inferenceTimeMs
                    cohereTranscript = cRes.text.trim()
                    entries += AndroidAsrBenchmarkEntry(
                        engineId = prefs.selectedModelVariant.id,
                        engineName = "Cohere Transcribe 2.0",
                        status = AndroidBenchmarkStatus.MEASURED,
                        asrMs = cRes.inferenceTimeMs,
                        ttftMs = cRes.firstTokenLatencyMs,
                        rtf = cRes.rtf,
                        transcript = cohereTranscript,
                        note = cRes.modelInfo.providerLabel
                    )
                } catch (t: Throwable) {
                    entries += AndroidAsrBenchmarkEntry(
                        engineId = prefs.selectedModelVariant.id,
                        engineName = "Cohere Transcribe 2.0",
                        status = AndroidBenchmarkStatus.FAILED,
                        note = t.message?.take(60).orEmpty()
                    )
                }
            } else {
                entries += AndroidAsrBenchmarkEntry(
                    engineId = prefs.selectedModelVariant.id,
                    engineName = "Cohere Transcribe 2.0",
                    status = AndroidBenchmarkStatus.NOT_INSTALLED,
                    note = "請先載入 Cohere 模型"
                )
            }

            if (svMs > 0L && cohereMs > 0L) {
                entries += AndroidAsrBenchmarkEntry(
                    engineId = "dual_model",
                    engineName = "雙模型 (SV 首句 + Cohere 精修)",
                    status = AndroidBenchmarkStatus.MEASURED,
                    asrMs = svMs,
                    ttftMs = svMs,
                    rtf = if (wav.durationSec > 0.0) (svMs / 1000.0) / wav.durationSec else 0.0,
                    transcript = cohereTranscript.ifBlank { svTranscript },
                    note = "首句 ${svMs}ms / 精修 ${cohereMs}ms"
                )
            }

            val recMode = when {
                svMs > 0L && cohereMs > 0L -> AsrExecutionMode.DUAL_MODEL
                svMs > 0L -> AsrExecutionMode.FAST_STREAMING
                else -> AsrExecutionMode.COHERE_ONLY
            }
            val reason = when {
                svMs > 0L && cohereMs > 0L -> "實測 #$runNumber 推薦：極速雙模型（SV 首句 ${svMs}ms / Cohere 精修 ${cohereMs}ms）"
                svMs > 0L -> "實測 #$runNumber 推薦：極速 SenseVoice（${svMs}ms • RTF ${"%.3f".format(if (wav.durationSec > 0) (svMs / 1000.0) / wav.durationSec else 0.0)}）"
                cohereMs > 0L -> "實測 #$runNumber 推薦：Cohere 精準（${cohereMs}ms • RTF ${"%.3f".format(if (wav.durationSec > 0) (cohereMs / 1000.0) / wav.durationSec else 0.0)}）"
                else -> "請先下載或載入 SenseVoice / Cohere 模型後再執行實測。"
            }
            val report = AndroidAsrBenchmarkReport(
                audioLabel = audioLabel,
                audioDurationSec = wav.durationSec,
                decodeAndVadMs = decodeAndVadMs,
                entries = entries,
                recommendedMode = recMode,
                recommendationReason = reason,
                runNumber = runNumber
            )
            _asrBenchmarkReport.value = report
            return report
        } finally {
            _isAsrBenchmarkRunning.value = false
        }
    }

    fun applyAsrBenchmarkRecommendation(): AsrExecutionMode? {
        val rec = _asrBenchmarkReport.value?.recommendedMode ?: return null
        prefs.asrExecutionMode = rec
        return rec
    }

    /**
     * One-click smart auto-configuration for Android: selects optimal CPU thread count,
     * fast Cohere Nano INT8 ASR, Turbo Dual-Model (`DUAL_MODEL`), offline MarianMT translator,
     * adaptive Auto-VAD v4.0, live interim preview, and 2-line animated floating subtitles.
     */
    fun applySmartAutoConfig(): String {
        val cores = Runtime.getRuntime().availableProcessors()
        val optimalThreads = (cores / 2).coerceIn(4, 6)
        prefs.selectedModelVariant = CohereModelVariant.COHERE_2_NANO_INT8
        prefs.asrExecutionMode = AsrExecutionMode.DUAL_MODEL
        prefs.numThreads = optimalThreads
        prefs.translatorBackend = TranslatorBackend.BERGAMOT_MARIAN
        prefs.autoTranslate = true
        prefs.autoVadEnabled = true
        prefs.autoVadProfile = com.cohere.transcribe.core.AutoVadProfile.AUTO
        prefs.liveInterimEnabled = true
        prefs.overlayHistoryLines = 1
        val lang = uiLanguage.value.resolve()
        return com.cohere.transcribe.core.pickText(
            lang,
            "已套用自動最佳配置：極速雙模 ($optimalThreads 執行緒) • MarianMT • Auto-VAD v4.0 • 雙行字幕",
            "Smart Auto-Config applied: Turbo Dual (${optimalThreads}T) • MarianMT • Auto-VAD v4.0 • 2-line overlay",
            "自動最適構成を適用: 高速デュアル (${optimalThreads}T) • MarianMT • Auto-VAD v4.0 • 2行字幕",
            "자동 최적 구성 적용: 고속 듀얼 (${optimalThreads}T) • MarianMT • Auto-VAD v4.0 • 2줄 자막",
            "已应用自动最佳配置：极速双模 ($optimalThreads 线程) • MarianMT • Auto-VAD v4.0 • 双行字幕"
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
            preRollMs = 160,
            interimIntervalMs = 950,
            minInterimMs = 650,
            enableInterim = prefs.liveInterimEnabled,
            enableStrictVadFilter = prefs.enableStrictVadFilter,
            autoVadEnabled = prefs.autoVadEnabled,
            autoVadProfile = prefs.autoVadProfile
        )
    }

    class DualVadHandle(
        private val hub: AppEngineHub,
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
                        val target = hub.extractFireRedVadAsset()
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

    private fun extractFireRedVadAsset(): File {
        val outDir = File(appContext.filesDir, "vad").apply { mkdirs() }
        val dest = File(outDir, "firered_vad.onnx")
        if (!dest.isFile || dest.length() < 500_000L) {
            val tmp = File(outDir, "firered_vad.onnx.tmp")
            appContext.assets.open("vad/firered_vad.onnx").use { input ->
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

    suspend fun openFireRedVadOrNull(): FireRedVadEngine? = withContext(Dispatchers.IO) {
        runCatching {
            FireRedVadEngine(extractFireRedVadAsset())
        }.getOrNull()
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

    fun createDualSegmenter(dualVad: DualVadHandle): Pair<LiveSpeechSegmenter, String> {
        val cfg = currentVadConfig()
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
        val glossaryEntries = currentGlossaryEntries()
        val gHash = currentGlossaryHash()
        val targetBase = targetLanguage.code.lowercase().substringBefore('-').let { if (it == "cmn") "zh" else it }
        val chantMode = prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT

        // Tier-1 (<1 ms offline): Sacred chant / liturgical canon exact & phonetic clause alignment
        if (cleanText.isNotEmpty() && (
                chantMode ||
                    sourceLanguage == CohereLanguage.LA ||
                    sourceLanguage == CohereLanguage.IT ||
                    sourceLanguage == CohereLanguage.AUTO
                )
        ) {
            val hit = LiturgicalChantAligner.align(cleanText, chantMode = (chantMode || sourceLanguage == CohereLanguage.LA))
            if (hit != null) {
                val canonOut = LiturgicalChantAligner.translateForTarget(hit, targetLanguage.code)
                if (canonOut != null) {
                    return TranslationOutput(
                        translatedText = canonOut,
                        detectedSourceLanguageCode = hit.detectedLang,
                        usedBackendLabel = if (hit.detectedLang == "it") "禮儀經文對齊 (離線)" else "聖歌經文對齊 (離線)",
                        detectedConfidence = hit.confidence
                    )
                }
            }
        }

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
                if (detected.code == "la" || targetLanguage == TargetLanguage.LA) {
                    // Bergamot has no Latin model: fall back to loaded Qwen LLM -> Google Direct (sl=la)
                    if (qwenTranslator.isLoaded) {
                        runCatching {
                            val qOut = qwenTranslator.translate(
                                text = cleanText,
                                sourceHint = if (detected.code == "la") CohereLanguage.LA else sourceLanguage,
                                targetLanguage = targetLanguage,
                                isInterim = isInterim,
                                detectedSourceOverride = detected.code,
                                detectedConfidenceOverride = detected.confidence,
                                glossaryEntries = glossaryEntries,
                                glossaryHash = gHash
                            )
                            return postProcessTranslation(
                                cleanText,
                                qOut.copy(usedBackendLabel = "${qOut.usedBackendLabel}（拉丁備援）"),
                                targetLanguage,
                                glossaryEntries
                            )
                        }
                    }
                    if (!googleDirectTranslator.isInCooldown()) {
                        runCatching {
                            val gOut = googleDirectTranslator.translate(
                                text = cleanText,
                                sourceCodeHint = if (detected.code == "la") "la" else "auto",
                                targetLanguage = targetLanguage,
                                isInterim = isInterim,
                                glossaryHash = gHash
                            )
                            return postProcessTranslation(
                                cleanText,
                                gOut.copy(usedBackendLabel = "${gOut.usedBackendLabel}（拉丁路由）"),
                                targetLanguage,
                                glossaryEntries
                            )
                        }
                    }
                    return TranslationOutput(
                        translatedText = "",
                        detectedSourceLanguageCode = detected.code,
                        usedBackendLabel = "Bergamot 不支援拉丁文",
                        detectedConfidence = detected.confidence,
                        statusNotice = "非經文拉丁文需連網（Google 直譯）或載入本機 Qwen LLM"
                    )
                }
                val out = bergamotTranslator.translate(
                    text = cleanText,
                    sourceHint = sourceLanguage,
                    targetLanguage = targetLanguage,
                    detectedCode = detected.code,
                    detectedConfidence = detected.confidence,
                    allowDownload = allowModelDownload,
                    convertTraditional = convertTw,
                    toTraditionalFn = openCcHelper::toTraditionalChinese,
                    onStatus = onStatus,
                    glossaryHash = gHash
                )
                postProcessTranslation(cleanText, out, targetLanguage, glossaryEntries)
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
                    onPartialTranslation = wrappedPartial,
                    glossaryEntries = glossaryEntries,
                    glossaryHash = gHash
                )
                postProcessTranslation(cleanText, qwenOut, targetLanguage, glossaryEntries)
            }
            TranslatorBackend.CUSTOM_API -> {
                val rawOut = customApiTranslator.translate(
                    text = cleanText,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    endpointUrl = prefs.apiEndpoint,
                    apiKey = prefs.apiKey,
                    modelName = prefs.apiModel,
                    glossaryEntries = glossaryEntries
                )
                postProcessTranslation(cleanText, rawOut, targetLanguage, glossaryEntries)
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
                            isInterim = isInterim,
                            glossaryHash = gHash
                        )
                        return postProcessTranslation(cleanText, onlineOut, targetLanguage, glossaryEntries)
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
                        onStatus = onStatus,
                        glossaryHash = gHash
                    )
                    if (!bergamotOut.isDownloadingModel && bergamotOut.translatedText.isNotBlank()) {
                        return postProcessTranslation(
                            cleanText,
                            bergamotOut.copy(usedBackendLabel = "${bergamotOut.usedBackendLabel}（離線備援）"),
                            targetLanguage,
                            glossaryEntries
                        )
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
                        onPartialTranslation = wrappedPartial,
                        glossaryEntries = glossaryEntries,
                        glossaryHash = gHash
                    )
                    return postProcessTranslation(
                        cleanText,
                        qwenOut.copy(usedBackendLabel = "${qwenOut.usedBackendLabel}（離線備援）"),
                        targetLanguage,
                        glossaryEntries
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
        isCancelled: (() -> Boolean)? = null,
        chantMode: Boolean = (prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT),
        allowBlankWsolaRetry: Boolean = false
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
                enableRepetitionGuard = useRepetitionGuard,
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
                        enableRepetitionGuard = useRepetitionGuard,
                        maxTokensCap = maxTokensCap,
                        chantMode = true
                    )
                }
            }
        }
        var cleanRaw = if (useSanitizer) {
            TranscriptSanitizer.clean(asrResult.text)
        } else {
            asrResult.text.trim()
        }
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

    suspend fun transcribeMediaSamplesTimed(
        samples: FloatArray,
        sourceLanguage: CohereLanguage = prefs.sourceLanguage,
        translationSourceLanguage: CohereLanguage = sourceLanguage,
        targetLanguage: TargetLanguage = prefs.targetLanguage,
        transcriptMode: TranscriptMode = prefs.transcriptMode,
        autoTranslate: Boolean = prefs.autoTranslate,
        convertTraditional: Boolean = prefs.convertChineseToTraditional,
        onSegmentReady: ((TimedTranscriptSegment, List<TimedTranscriptSegment>) -> Unit)? = null,
        onChunkProgress: ((Int, Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null
    ): TimedMediaResult? {
        val hasCohere = engine != null
        val hasSv = senseVoiceEngine != null
        if (!hasCohere && !hasSv) return null
        val chantMode = prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
        val useSvPrimary = hasSv && (
            !hasCohere || (
                !chantMode &&
                    sourceLanguage != CohereLanguage.IT &&
                    sourceLanguage != CohereLanguage.LA && (
                        prefs.asrExecutionMode == AsrExecutionMode.FAST_STREAMING ||
                            (
                                prefs.asrExecutionMode == AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL &&
                                    sourceLanguage == CohereLanguage.ZH
                                )
                        )
                )
            )
        val sileroVad = if (chantMode) null else openSileroVadOrNull()
        val fireRedVad = if (chantMode) openFireRedVadOrNull() else null
        val slices = try {
            val probFn: ((FloatArray) -> Float)? = when {
                fireRedVad != null -> { frame -> fireRedVad.predictSpeechProbability(frame) }
                sileroVad != null -> { frame -> sileroVad.predictSpeechProbability(frame) }
                else -> null
            }
            SubtitleExporter.sliceAudioByVad(
                samples = samples,
                sampleRate = 16_000,
                speechProbProvider = probFn,
                chantMode = chantMode
            )
        } finally {
            runCatching { sileroVad?.close() }
            runCatching { fireRedVad?.close() }
        }
        if (slices.isEmpty()) {
            return TimedMediaResult(
                segments = emptyList(),
                fullTranscript = "",
                fullTranslation = "",
                audioDurationSec = samples.size / 16_000.0,
                asrLatencyMs = 0L,
                translateLatencyMs = 0L,
                rtf = 0.0,
                detectedSourceCode = sourceLanguage.code,
                backendLabel = ""
            )
        }

        val results = mutableListOf<TimedTranscriptSegment>()
        var totalAsrMs = 0L
        var totalTxMs = 0L
        var lastDetected = translationSourceLanguage.code
        var lastBackend = ""
        val audioDurSec = samples.size / 16_000.0

        for ((idx, slice) in slices.withIndex()) {
            if (isCancelled?.invoke() == true) break
            onChunkProgress?.invoke(idx + 1, slices.size)
            val sliceStartNs = System.nanoTime()
            val rawText: String
            val asrMs: Long
            if (useSvPrimary && senseVoiceEngine != null) {
                val svLang = if (com.cohere.transcribe.core.SenseVoiceEngine.isSupportedLanguage(sourceLanguage)) {
                    sourceLanguage
                } else {
                    CohereLanguage.AUTO
                }
                val svRes = withContext(Dispatchers.Default) {
                    senseVoiceEngine?.transcribe(slice.samples, svLang)
                }
                if (svRes == null) continue
                rawText = if (prefs.enableTranscriptSanitizer) TranscriptSanitizer.clean(svRes.text) else svRes.text.trim()
                asrMs = svRes.inferenceTimeMs
                if (svRes.detectedLanguageCode.isNotBlank()) lastDetected = svRes.detectedLanguageCode
                if (lastBackend.isBlank()) lastBackend = "SenseVoice-Small"
            } else {
                val asrOnly = transcribeOnly(
                    samples = slice.samples,
                    sourceLanguage = sourceLanguage,
                    transcriptMode = transcriptMode,
                    convertTraditional = convertTraditional,
                    forceRepetitionGuard = true,
                    isCancelled = isCancelled
                ) ?: break
                rawText = asrOnly.cleanRawText
                asrMs = asrOnly.asrResult.inferenceTimeMs
            }
            totalAsrMs += asrMs
            if (rawText.isBlank()) continue
            val aligned = applyGlossaryToTranscript(rawText)
            val origDisplay = if (
                convertTraditional &&
                ScriptLanguageResolver.isPureChineseCandidate(aligned, sourceLanguage)
            ) {
                openCcHelper.toTraditionalChinese(aligned)
            } else {
                aligned
            }

            var translated = ""
            if (autoTranslate && isCancelled?.invoke() != true) {
                val txStartNs = System.nanoTime()
                val txOut = runCatching {
                    translateText(
                        text = aligned,
                        sourceLanguage = translationSourceLanguage,
                        targetLanguage = targetLanguage,
                        allowModelDownload = true,
                        isInterim = false
                    )
                }.getOrNull()
                totalTxMs += max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                if (txOut != null) {
                    translated = txOut.translatedText
                    if (txOut.detectedSourceLanguageCode.isNotBlank()) lastDetected = txOut.detectedSourceLanguageCode
                    if (txOut.usedBackendLabel.isNotBlank()) lastBackend = txOut.usedBackendLabel
                }
            }
            val seg = TimedTranscriptSegment(
                index = results.size + 1,
                startMs = slice.startMs,
                endMs = slice.endMs,
                originalText = origDisplay,
                translatedText = translated
            )
            results += seg
            onSegmentReady?.invoke(seg, results.toList())
        }

        val fullOrig = results.joinToString("\n") { it.originalText }
        val fullTrans = results.mapNotNull { it.translatedText.takeIf(String::isNotBlank) }.joinToString("\n")
        val rtf = if (audioDurSec > 0.0) (totalAsrMs / 1000.0) / audioDurSec else 0.0
        return TimedMediaResult(
            segments = results,
            fullTranscript = fullOrig,
            fullTranslation = fullTrans,
            audioDurationSec = audioDurSec,
            asrLatencyMs = totalAsrMs,
            translateLatencyMs = totalTxMs,
            rtf = rtf,
            detectedSourceCode = lastDetected,
            backendLabel = lastBackend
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
        runCatching { senseVoiceEngine?.close() }
        senseVoiceEngine = null
        runCatching { qwenTranslator.close() }
        runCatching { bergamotTranslator.close() }
    }
}
