package com.cohere.transcribe.desktop.service

import com.cohere.transcribe.core.AutoVadNoiseLevel
import com.cohere.transcribe.core.AutoVadPace
import com.cohere.transcribe.core.AutoVadRegime
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.SegmenterEvent
import com.cohere.transcribe.core.SileroVadEngine
import com.cohere.transcribe.core.StickyLanguageTracker
import com.cohere.transcribe.core.TranscriptionResult
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.desktop.audio.DesktopAudioCapture
import com.cohere.transcribe.desktop.audio.PcmFrameStream
import com.cohere.transcribe.desktop.data.DesktopHistoryItem
import com.cohere.transcribe.desktop.model.InputMode
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.model.LatencyMeasurement
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.TargetLanguage
import com.cohere.transcribe.desktop.translate.TranslationOutput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pipelined real-time audio capture -> Silero VAD v5 -> Cohere ASR -> parallel Translation loop.
 * Decouples ASR sticky language lock from translation source hint (matching Android v1.6.0).
 */
class DesktopLiveController(
    private val hub: DesktopEngineHub
) : Closeable {
    private data class PendingTranslation(
        val asrResult: TranscriptionResult,
        val cleanRawText: String,
        val displayTranscript: String,
        val configuredSource: CohereLanguage,
        val readyNs: Long,
        val queueWaitMs: Long,
        val inputMode: InputMode,
        val captureSource: LiveCaptureSource,
        val reason: String,
        val itemId: String = java.util.UUID.randomUUID().toString(),
        val seq: Long = 0L
    )

    private data class PendingRefine(
        val itemId: String,
        val samples: FloatArray,
        val draftText: String,
        val draftIsSpeech: Boolean,
        val configuredSource: CohereLanguage,
        val effectiveSource: CohereLanguage,
        val readyNs: Long,
        val speechConfidence: Float,
        val snrDb: Float
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val isPaused = AtomicBoolean(false)
    private val stopFlag = AtomicBoolean(false)
    private val pendingInterim = AtomicReference<SegmenterEvent.InterimSnapshot?>(null)
    private val stickyTracker = StickyLanguageTracker()
    private val stickyLock = Any()
    private val agreementStabilizer = com.cohere.transcribe.core.LocalAgreementStabilizer()
    private val clauseTranslator = com.cohere.transcribe.core.IncrementalClauseTranslator()
    private val utteranceSeq = java.util.concurrent.atomic.AtomicLong(0L)

    private var lastConfiguredSource: CohereLanguage = CohereLanguage.AUTO
    private var activeSource: LiveCaptureSource = LiveCaptureSource.SYSTEM_PLAYBACK
    private var activeStream: PcmFrameStream? = null
    private var activeVad: SileroVadEngine? = null
    @Volatile private var activeSegmenter: com.cohere.transcribe.core.LiveSpeechSegmenter? = null
    @Volatile private var asrRtfEma: Double = 0.25
    private var readerJob: Job? = null
    private var workerJob: Job? = null
    private var refineJob: Job? = null
    private var translationJob: Job? = null
    private var interimTranslationJob: Job? = null

    private val finalChannel = Channel<Pair<SegmenterEvent.FinalSegment, Long>>(
        capacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val refineChannel = Channel<PendingRefine>(
        capacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val translationChannel = Channel<PendingTranslation>(
        capacity = 2,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val workerSignal = Channel<Unit>(capacity = Channel.CONFLATED)

    fun start(source: LiveCaptureSource) {
        val hasCohere = hub.engine != null || hub.prefs.selectedModelVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir)
        val hasSv = hub.senseVoiceEngine != null || com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded()
        if (!hasCohere && !hasSv) {
            val lang = hub.uiLanguage.value.resolve()
            hub.updateLiveOverlayState {
                it.copy(
                    isRunning = false,
                    errorMessage = com.cohere.transcribe.core.pickText(
                        lang,
                        "請先在「設定 → 1 語音」下載 Cohere Transcribe 2.0 或 SenseVoice-Small 模型",
                        "Please download Cohere Transcribe 2.0 or SenseVoice-Small in Settings first",
                        "設定画面で Cohere Transcribe 2.0 または SenseVoice-Small をダウンロードしてください",
                        "설정에서 Cohere 2.0 또는 SenseVoice-Small 모델을 먼저 다운로드하세요",
                        "请先在「设置 → 1 语音」下载 Cohere Transcribe 2.0 或 SenseVoice-Small 模型"
                    )
                )
            }
            return
        }
        stopWorkersAndStream()
        activeSource = source
        hub.prefs.liveCaptureSource = source
        isPaused.set(false)
        stopFlag.set(false)
        asrRtfEma = 0.25
        agreementStabilizer.reset()
        clauseTranslator.clear()

        val deviceId = if (source == LiveCaptureSource.SYSTEM_PLAYBACK) {
            hub.prefs.preferredOutputDeviceId
        } else {
            hub.prefs.preferredInputDeviceId
        }

        val startStrings = hub.currentStrings()
        hub.updateAudioMeterState(AudioMeterState())
        hub.updateLiveOverlayState {
            LiveOverlayState(
                isRunning = true,
                isPaused = false,
                noHistoryMode = hub.prefs.noHistoryMode,
                captureSource = source,
                statusText = if (hub.engine == null) {
                    startStrings.statusSpeechLoading
                } else if (source == LiveCaptureSource.SYSTEM_PLAYBACK) {
                    startStrings.statusStartingSystem
                } else {
                    startStrings.statusStartingMic
                }
            )
        }

        workerJob = scope.launch(Dispatchers.Default) { runInferenceWorker() }
        refineJob = scope.launch(Dispatchers.Default) { runRefineWorker() }
        translationJob = scope.launch(Dispatchers.IO) { runTranslationWorker() }
        if (hub.prefs.asrExecutionMode != com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY &&
            hub.senseVoiceEngine == null &&
            com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded()
        ) {
            scope.launch(Dispatchers.IO) { hub.ensureSenseVoiceLoaded() }
        }
        when (hub.prefs.translatorBackend) {
            DesktopTranslatorBackend.CTRANSLATE2 -> if (hub.ctranslate2.hasAnyInstalledPack) {
                scope.launch(Dispatchers.IO) {
                    hub.ctranslate2.warmUp(
                        sourceHint = hub.prefs.sourceLanguage,
                        targetLanguage = hub.prefs.targetLanguage,
                        preferredMode = hub.prefs.ct2PreferredMode,
                        numThreads = (hub.prefs.numThreads / 2).coerceIn(2, 4)
                    )
                }
            }
            DesktopTranslatorBackend.MARIAN_MT -> {
                scope.launch(Dispatchers.IO) {
                    hub.marianTranslator.warmUp(
                        hub.prefs.sourceLanguage,
                        hub.prefs.targetLanguage,
                        (hub.prefs.numThreads / 2).coerceIn(2, 4)
                    )
                }
            }
            DesktopTranslatorBackend.EMBEDDED_GGUF -> {
                val variant = hub.prefs.selectedGgufModelVariant
                val customPath = hub.prefs.customGgufModelPath
                if (variant.isDownloaded(customPath = customPath)) {
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            hub.embeddedGguf.ensureLoaded(
                                variant = variant,
                                useGpu = hub.prefs.ggufUseGpu,
                                numThreads = (hub.prefs.numThreads / 2).coerceIn(2, 4),
                                customGgufPath = customPath
                            )
                        }
                    }
                }
            }
            else -> Unit
        }

        readerJob = scope.launch(Dispatchers.IO) {
            var stream: PcmFrameStream? = null
            var vad: SileroVadEngine? = null
            try {
                val needCohere = hub.prefs.asrExecutionMode != com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING ||
                    (hub.senseVoiceEngine == null && !com.cohere.transcribe.desktop.model.SenseVoiceModelPack.SENSEVOICE_SMALL_INT8.isDownloaded())
                if (needCohere && hub.engine == null && hub.prefs.selectedModelVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir)) {
                    val loadRes = hub.ensureAsrModelLoaded()
                    if (loadRes.isFailure && hub.senseVoiceEngine == null) {
                        val errMsg = loadRes.exceptionOrNull()?.message ?: hub.currentStrings().processFailed("")
                        hub.updateLiveOverlayState {
                            it.copy(
                                isRunning = false,
                                errorMessage = errMsg,
                                statusText = hub.currentStrings().statusStopped
                            )
                        }
                        return@launch
                    }
                }
                if (stopFlag.get()) return@launch
                stream = DesktopAudioCapture.openStream(source, deviceId) { line ->
                    if (line.startsWith("@ERROR")) {
                        hub.updateLiveOverlayState {
                            it.copy(errorMessage = line.removePrefix("@ERROR").trim())
                        }
                    } else if (line.startsWith("@DEVICE")) {
                        val devName = line.removePrefix("@DEVICE").trim()
                        if (devName.isNotBlank()) {
                            hub.updateLiveOverlayState { it.copy(statusText = "${hub.currentStrings().statusListening} • $devName") }
                        }
                    }
                }
                activeStream = stream

                vad = hub.openSileroVadOrNull()
                activeVad = vad
                val (segmenter, vadName) = hub.createSegmenter(vad)
                activeSegmenter = segmenter

                hub.updateLiveOverlayState {
                    it.copy(
                        vadBackendName = vadName,
                        audioBackendName = stream.backendLabel,
                        statusText = "${hub.currentStrings().statusListening} (${stream.backendLabel})"
                    )
                }

                val frameBuf = FloatArray(DesktopAudioCapture.FRAME_SAMPLES)
                var silentFrames = 0
                var lastUiPushNs = 0L
                var lastVadSyncNs = System.nanoTime()
                var lastPushedSpeaking = false
                var lastPushedDrmWarn = false

                while (isActive && !stopFlag.get()) {
                    val readCount = stream.readFrames(frameBuf)
                    if (readCount <= 0) break

                    if (isPaused.get()) {
                        silentFrames = 0
                        continue
                    }

                    var sumSq = 0.0
                    var peak = 0f
                    for (i in 0 until readCount) {
                        val v = frameBuf[i]
                        sumSq += (v * v).toDouble()
                        val a = abs(v)
                        if (a > peak) peak = a
                    }
                    val rms = sqrt(sumSq / readCount).toFloat()
                    val level = (rms * 5.0f).coerceIn(0f, 1f)

                    if (source == LiveCaptureSource.SYSTEM_PLAYBACK && peak < 1e-4f) {
                        silentFrames++
                    } else {
                        silentFrames = 0
                    }
                    val drmWarn = shouldWarnSilence(source, silentFrames)

                    val events = segmenter.processSamples(frameBuf, readCount)
                    for (ev in events) {
                        when (ev) {
                            is SegmenterEvent.InterimSnapshot -> {
                                if (hub.prefs.liveInterimEnabled) {
                                    pendingInterim.set(ev)
                                    workerSignal.trySend(Unit)
                                }
                            }
                            is SegmenterEvent.FinalSegment -> {
                                pendingInterim.set(null)
                                utteranceSeq.incrementAndGet()
                                agreementStabilizer.reset()
                                finalChannel.trySend(ev to System.nanoTime())
                                workerSignal.trySend(Unit)
                            }
                        }
                    }

                    val nowNs = System.nanoTime()
                    if (nowNs - lastVadSyncNs >= 1_000_000_000L) {
                        lastVadSyncNs = nowNs
                        segmenter.config = hub.currentVadConfig()
                    }

                    if (nowNs - lastUiPushNs >= 200_000_000L) {
                        lastUiPushNs = nowNs
                        val tel = segmenter.autoVadTelemetry()
                        val lang = hub.uiLanguage.value.resolve()
                        val autoStatus = if (tel.enabled) {
                            val regimeLabel = when (tel.regime) {
                                AutoVadRegime.STUDIO_CLEAN -> pickText(lang, "棚內清晰", "Studio", "スタジオ", "스튜디오", "棚内清晰")
                                AutoVadRegime.BGM_MUSIC -> pickText(lang, "BGM音樂", "BGM", "BGM", "BGM", "BGM音乐")
                                AutoVadRegime.REVERB_CROWD -> pickText(lang, "混響人潮", "Reverb/Crowd", "残響/歓声", "잔향/군중", "混响人潮")
                                AutoVadRegime.DYNAMIC_NOISY -> pickText(lang, "高動態噪音", "Dynamic", "高ダイナミック", "고다이나믹", "高动态噪音")
                            }
                            val paceLabel = when (tel.speechPace) {
                                AutoVadPace.FAST -> pickText(lang, "快語速", "Fast", "早口", "빠름", "快语速")
                                AutoVadPace.NORMAL -> pickText(lang, "一般語速", "Normal", "標準速度", "보통 속도", "一般语速")
                                AutoVadPace.DELIBERATE -> pickText(lang, "慢語速", "Slow", "ゆっくり", "느림", "慢语速")
                            }
                            val thText = String.format(java.util.Locale.US, "%.2f", tel.effectiveStartThreshold)
                            val interimTag = if (segmenter.dynamicInterimCooldownMs < 0) " • 省電模式" else ""
                            pickText(
                                lang,
                                "自動 VAD v3 • $regimeLabel • $paceLabel • 閾值 $thText • ${tel.effectiveHangoverMs}ms$interimTag",
                                "Auto-VAD v3 • $regimeLabel • $paceLabel • th $thText • ${tel.effectiveHangoverMs}ms",
                                "自動 VAD v3 • $regimeLabel • $paceLabel • 閾値 $thText • ${tel.effectiveHangoverMs}ms",
                                "자동 VAD v3 • $regimeLabel • $paceLabel • 임계 $thText • ${tel.effectiveHangoverMs}ms",
                                "自动 VAD v3 • $regimeLabel • $paceLabel • 阈值 $thText • ${tel.effectiveHangoverMs}ms"
                            )
                        } else {
                            ""
                        }
                        hub.updateAudioMeterState(
                            AudioMeterState(
                                audioLevel = level,
                                vadSpeechProb = segmenter.lastSpeechProb,
                                autoVadStatus = autoStatus
                            )
                        )
                        val speakingNow = segmenter.isSpeaking
                        if (speakingNow != lastPushedSpeaking || drmWarn != lastPushedDrmWarn) {
                            lastPushedSpeaking = speakingNow
                            lastPushedDrmWarn = drmWarn
                            hub.updateLiveOverlayState {
                                it.copy(
                                    isVadSpeaking = speakingNow,
                                    drmSilenceWarning = drmWarn
                                )
                            }
                        }
                    }
                }

                segmenter.flush()?.let { tail ->
                    finalChannel.trySend(tail to System.nanoTime())
                    workerSignal.trySend(Unit)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val errStrings = hub.currentStrings()
                hub.updateLiveOverlayState {
                    it.copy(
                        isRunning = false,
                        isVadSpeaking = false,
                        errorMessage = e.message ?: errStrings.processFailed(""),
                        statusText = errStrings.statusStopped
                    )
                }
            } finally {
                activeSegmenter = null
                runCatching { stream?.close() }
                if (activeStream === stream) activeStream = null
                runCatching { vad?.close() }
                if (activeVad === vad) activeVad = null
            }
        }
    }

    fun toggleCaptureSource() {
        val next = if (activeSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
            LiveCaptureSource.MICROPHONE
        } else {
            LiveCaptureSource.SYSTEM_PLAYBACK
        }
        start(next)
    }

    fun switchToMicrophone() {
        if (activeSource != LiveCaptureSource.MICROPHONE || !hub.liveOverlayState.value.isRunning) {
            start(LiveCaptureSource.MICROPHONE)
        }
    }

    fun togglePause() {
        val next = !isPaused.get()
        isPaused.set(next)
        if (next) {
            pendingInterim.set(null)
            interimTranslationJob?.cancel()
            interimTranslationJob = null
        }
        val strings = hub.currentStrings()
        hub.updateLiveOverlayState {
            it.copy(
                isPaused = next,
                isVadSpeaking = if (next) false else it.isVadSpeaking,
                vadSpeechProb = if (next) 0f else it.vadSpeechProb,
                statusText = if (next) strings.statusPausedRecognition else strings.statusListeningDots
            )
        }
    }

    fun stop() {
        stopWorkersAndStream()
        hub.updateAudioMeterState(AudioMeterState())
        val strings = hub.currentStrings()
        hub.updateLiveOverlayState {
            it.copy(
                isRunning = false,
                isPaused = false,
                isVadSpeaking = false,
                vadSpeechProb = 0f,
                autoVadStatus = "",
                audioLevel = 0f,
                drmSilenceWarning = false,
                interimOriginal = "",
                interimTranslated = "",
                statusText = strings.statusStoppedLive
            )
        }
    }

    private fun resolveEffectiveSource(): Pair<CohereLanguage, CohereLanguage> {
        val configured = hub.prefs.sourceLanguage
        if (!hub.prefs.enableStickyAutoLanguage) {
            synchronized(stickyLock) {
                stickyTracker.reset()
                lastConfiguredSource = configured
            }
            return configured to configured
        }
        val effective = synchronized(stickyLock) {
            if (configured != lastConfiguredSource) {
                stickyTracker.reset()
                lastConfiguredSource = configured
            }
            stickyTracker.effectiveLanguage(configured)
        }
        return configured to effective
    }

    private suspend fun runInferenceWorker() {
        val inputMode = if (activeSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
            InputMode.SYSTEM_AUDIO
        } else {
            InputMode.MICROPHONE
        }

        while (!stopFlag.get()) {
            val finalItem = finalChannel.tryReceive().getOrNull()
            if (finalItem != null) {
                val (seg, readyNs) = finalItem
                val queueWaitMs = max(0L, (System.nanoTime() - readyNs) / 1_000_000L)
                processFinalSegment(seg, readyNs, queueWaitMs, inputMode)
                continue
            }

            val interim = pendingInterim.getAndSet(null)
            if (interim != null && !isPaused.get() && hub.prefs.liveInterimEnabled) {
                processInterimSnapshot(interim)
                continue
            }

            val sig = workerSignal.receiveCatching()
            if (sig.isClosed) break
        }
    }

    private suspend fun translateWithClauseCache(
        text: String,
        configuredSource: CohereLanguage,
        targetLanguage: TargetLanguage,
        isInterim: Boolean
    ): TranslationOutput {
        val backendTag = hub.prefs.translatorBackend.id
        val srcKey = configuredSource.code
        val tgtKey = targetLanguage.code
        val fullKey = clauseTranslator.makeClauseKey(srcKey, tgtKey, backendTag, text.trim())
        clauseTranslator.getClause(fullKey)?.let { cached ->
            return TranslationOutput(cached, srcKey, "快取重用", 0.9f)
        }
        val clauses = com.cohere.transcribe.core.IncrementalClauseTranslator.splitIntoClauses(text)
        if (clauses.size <= 1) {
            val out = hub.translateText(
                text = text,
                sourceLanguage = configuredSource,
                targetLanguage = targetLanguage,
                isInterim = isInterim,
                lowLatencyMode = true
            )
            if (out.translatedText.isNotBlank() && (!isInterim || clauseTranslator.isClauseBoundaryEnded(text))) {
                clauseTranslator.putClause(fullKey, out.translatedText)
            }
            return out
        }
        val parts = ArrayList<String>(clauses.size)
        var lastOut: TranslationOutput? = null
        var reused = 0
        for (clause in clauses) {
            val cKey = clauseTranslator.makeClauseKey(srcKey, tgtKey, backendTag, clause)
            val hit = clauseTranslator.getClause(cKey)
            if (hit != null) {
                parts.add(hit)
                reused++
            } else {
                val out = hub.translateText(
                    text = clause,
                    sourceLanguage = configuredSource,
                    targetLanguage = targetLanguage,
                    isInterim = isInterim,
                    lowLatencyMode = true
                )
                lastOut = out
                if (out.translatedText.isNotBlank()) {
                    parts.add(out.translatedText)
                    if (!isInterim || clauseTranslator.isClauseBoundaryEnded(clause)) {
                        clauseTranslator.putClause(cKey, out.translatedText)
                    }
                }
            }
        }
        val joined = clauseTranslator.joinClauses(parts, tgtKey)
        if (!isInterim && joined.isNotBlank()) {
            clauseTranslator.putClause(fullKey, joined)
        }
        val baseLabel = lastOut?.usedBackendLabel ?: backendTag
        val badge = if (reused > 0) "$baseLabel • 重用$reused/${clauses.size}句" else baseLabel
        return TranslationOutput(
            translatedText = joined,
            detectedSourceLanguageCode = lastOut?.detectedSourceLanguageCode ?: srcKey,
            usedBackendLabel = badge,
            detectedConfidence = lastOut?.detectedConfidence ?: 0.9f
        )
    }

    private fun shouldUseSenseVoiceFor(configuredSource: CohereLanguage): Boolean {
        val mode = hub.prefs.asrExecutionMode
        if (mode == com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY) return false
        return hub.senseVoiceEngine != null &&
            com.cohere.transcribe.core.SenseVoiceEngine.isSupportedLanguage(configuredSource)
    }

    private suspend fun processInterimSnapshot(snapshot: SegmenterEvent.InterimSnapshot) {
        if (stopFlag.get() || isPaused.get() || !finalChannel.isEmpty) return
        val (configuredSource, effectiveSource) = resolveEffectiveSource()
        val backend = hub.prefs.translatorBackend
        val canTranslate = hub.prefs.autoTranslate &&
            !stopFlag.get() &&
            !isPaused.get() &&
            finalChannel.isEmpty && (
                backend == DesktopTranslatorBackend.GOOGLE_DIRECT ||
                    backend == DesktopTranslatorBackend.APPLE_OFFLINE ||
                    (backend == DesktopTranslatorBackend.CTRANSLATE2 && hub.ctranslate2.hasAnyInstalledPack) ||
                    (backend == DesktopTranslatorBackend.MARIAN_MT && hub.marianTranslator.hasAnyInstalledPack)
                )

        // Cap interim ASR window to trailing 2.2 s (35,200 samples @ 16 kHz)
        val rawSamples = snapshot.samples
        val trimmedSamples = if (rawSamples.size > MAX_INTERIM_SAMPLES) {
            rawSamples.copyOfRange(rawSamples.size - MAX_INTERIM_SAMPLES, rawSamples.size)
        } else {
            rawSamples
        }

        val rawInterimText: String
        val avgLogProb: Float
        val noSpeechProb: Float
        val sv = hub.senseVoiceEngine
        if (shouldUseSenseVoiceFor(configuredSource) && sv != null) {
            val svRes = runCatching { sv.transcribe(trimmedSamples, configuredSource) }.getOrNull() ?: return
            if (!svRes.isSpeechEvent && svRes.text.length < 4) return
            val convTw = hub.prefs.convertChineseToTraditional || hub.prefs.targetLanguage == TargetLanguage.ZH_TW
            val localized = if (convTw && com.cohere.transcribe.core.ScriptLanguageResolver.isPureChineseCandidate(svRes.text, configuredSource)) {
                com.cohere.transcribe.desktop.translate.OpenCcResourceLoader.toTraditional(svRes.text)
            } else {
                svRes.text
            }
            rawInterimText = agreementStabilizer.observe(localized).displayText
            avgLogProb = -0.25f
            noSpeechProb = if (svRes.isSpeechEvent) 0.05f else 0.85f
        } else {
            val asrOnly = hub.transcribeOnly(
                samples = trimmedSamples,
                sourceLanguage = effectiveSource,
                maxTokensCap = 24,
                forceRepetitionGuard = true,
                isCancelled = { stopFlag.get() || isPaused.get() || !finalChannel.isEmpty }
            ) ?: return
            rawInterimText = agreementStabilizer.observe(asrOnly.displayTranscript).displayText
            avgLogProb = asrOnly.asrResult.avgLogProb
            noSpeechProb = asrOnly.asrResult.noSpeechProb
        }

        val filteredInterim = com.cohere.transcribe.core.TranscriptSanitizer.filterLiveTranscript(
            raw = rawInterimText,
            avgLogProb = avgLogProb,
            noSpeechProb = noSpeechProb,
            speechConfidence = snapshot.speechProb,
            snrDb = activeSegmenter?.autoVadTelemetry()?.snrDb ?: 15f,
            expectedSource = configuredSource,
            lockedLanguage = synchronized(stickyLock) { stickyTracker.lockedLanguage }
        )
        if (filteredInterim.isBlank() || stopFlag.get() || isPaused.get() || !finalChannel.isEmpty) return

        hub.updateLiveOverlayState { cur ->
            if (cur.interimOriginal == filteredInterim) cur
            else cur.copy(
                interimOriginal = filteredInterim,
                statusText = hub.currentStrings().statusTranscribing
            )
        }

        if (canTranslate) {
            val mySeq = utteranceSeq.get()
            val cleanRaw = filteredInterim
            val targetLang = hub.prefs.targetLanguage
            interimTranslationJob = scope.launch(Dispatchers.IO) {
                try {
                    val out = translateWithClauseCache(
                        text = cleanRaw,
                        configuredSource = configuredSource,
                        targetLanguage = targetLang,
                        isInterim = true
                    )
                    // Only apply to UI if this utterance is still current (cache stays warm even if FinalSegment arrived!)
                    if (isActive && !stopFlag.get() && !isPaused.get() && utteranceSeq.get() == mySeq) {
                        hub.updateLiveOverlayState { cur ->
                            if (cur.interimOriginal.isBlank()) cur
                            else cur.copy(
                                interimTranslated = out.translatedText,
                                errorMessage = null
                            )
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Interim translation failures are silent; finalized subtitle path reports real errors.
                }
            }
        }
    }

    private suspend fun processFinalSegment(
        segment: SegmenterEvent.FinalSegment,
        readyNs: Long,
        queueWaitMs: Long,
        inputMode: InputMode
    ) {
        val (configuredSource, effectiveSource) = resolveEffectiveSource()
        val sv = hub.senseVoiceEngine
        val useSvFast = shouldUseSenseVoiceFor(configuredSource) && sv != null
        val mode = hub.prefs.asrExecutionMode

        if (useSvFast && sv != null) {
            val svRes = runCatching { sv.transcribe(segment.samples, configuredSource) }.getOrNull()
            if (svRes != null) {
                val convTw = hub.prefs.convertChineseToTraditional || hub.prefs.targetLanguage == TargetLanguage.ZH_TW
                val localized = if (convTw && com.cohere.transcribe.core.ScriptLanguageResolver.isPureChineseCandidate(svRes.text, configuredSource)) {
                    com.cohere.transcribe.desktop.translate.OpenCcResourceLoader.toTraditional(svRes.text)
                } else {
                    svRes.text
                }
                val filteredDraft = com.cohere.transcribe.core.TranscriptSanitizer.filterLiveTranscript(
                    raw = localized,
                    avgLogProb = -0.25f,
                    noSpeechProb = if (svRes.isSpeechEvent) 0.05f else 0.85f,
                    speechConfidence = segment.speechConfidence,
                    snrDb = segment.snrDb,
                    expectedSource = configuredSource,
                    lockedLanguage = synchronized(stickyLock) { stickyTracker.lockedLanguage }
                )
                if (filteredDraft.isBlank() && !svRes.isSpeechEvent) {
                    hub.updateLiveOverlayState { cur ->
                        if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                        else cur.copy(interimOriginal = "", interimTranslated = "")
                    }
                    return
                }
                if (filteredDraft.isNotBlank()) {
                    val itemId = java.util.UUID.randomUUID().toString()
                    val pseudoMeta = com.cohere.transcribe.core.ModelMetadataInfo(
                        layoutName = "SenseVoice-Small INT8",
                        encoderInputName = "x",
                        crossKOutputName = "",
                        crossVOutputName = "",
                        cacheShape = LongArray(0),
                        maxSeqLen = 0,
                        vocabSize = 25055,
                        providerLabel = if (mode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL && hub.engine != null) {
                            "Dual • SV 先行"
                        } else {
                            "SenseVoice CPU"
                        }
                    )
                    val svAsrResult = TranscriptionResult(
                        text = filteredDraft,
                        audioDurationSec = svRes.audioDurationSec,
                        inferenceTimeMs = svRes.inferenceTimeMs,
                        rtf = svRes.rtf,
                        chunkCount = 1,
                        tokenCount = filteredDraft.length,
                        modelInfo = pseudoMeta,
                        featureTimeMs = svRes.featureTimeMs,
                        firstTokenLatencyMs = svRes.inferenceTimeMs
                    )
                    hub.updateLiveOverlayState {
                        it.copy(
                            interimOriginal = filteredDraft,
                            statusText = if (hub.prefs.autoTranslate) hub.currentStrings().statusTranslating else it.statusText
                        )
                    }
                    translationChannel.trySend(
                        PendingTranslation(
                            asrResult = svAsrResult,
                            cleanRawText = filteredDraft,
                            displayTranscript = filteredDraft,
                            configuredSource = configuredSource,
                            readyNs = readyNs,
                            queueWaitMs = queueWaitMs,
                            inputMode = inputMode,
                            captureSource = activeSource,
                            reason = if (mode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL && hub.engine != null) {
                                "${segment.reason} • SV"
                            } else {
                                segment.reason
                            },
                            itemId = itemId,
                            seq = utteranceSeq.get()
                        )
                    )
                    // Cross-stage dual-model refinement: Cohere refines the SAME itemId asynchronously!
                    if (mode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL && hub.engine != null) {
                        refineChannel.trySend(
                            PendingRefine(
                                itemId = itemId,
                                samples = segment.samples,
                                draftText = filteredDraft,
                                draftIsSpeech = svRes.isSpeechEvent,
                                configuredSource = configuredSource,
                                effectiveSource = effectiveSource,
                                readyNs = readyNs,
                                speechConfidence = segment.speechConfidence,
                                snrDb = segment.snrDb
                            )
                        )
                    }
                    return
                }
            }
        }

        // Fallback / COHERE_ONLY precision path
        var lastPartialPushNs = 0L
        var lastPartialText = ""
        val asrOnly = hub.transcribeOnly(
            samples = segment.samples,
            sourceLanguage = effectiveSource,
            forceRepetitionGuard = true,
            onPartialText = { partial ->
                val trimmed = partial.trim()
                val nowNs = System.nanoTime()
                if (trimmed.isNotEmpty() && trimmed != lastPartialText && nowNs - lastPartialPushNs >= 150_000_000L) {
                    lastPartialPushNs = nowNs
                    lastPartialText = trimmed
                    hub.updateLiveOverlayState { it.copy(interimOriginal = trimmed) }
                }
            },
            onFirstToken = { ttft ->
                hub.updateLiveOverlayState { it.copy(latestTtftMs = ttft) }
            },
            isCancelled = { stopFlag.get() }
        ) ?: return

        val segRtf = asrOnly.asrResult.rtf.coerceIn(0.02, 3.0)
        asrRtfEma = 0.65 * asrRtfEma + 0.35 * segRtf
        activeSegmenter?.dynamicInterimCooldownMs = when {
            asrRtfEma > 0.75 -> -1
            asrRtfEma > 0.45 -> 1_800
            else -> 950
        }

        val lockedLang = synchronized(stickyLock) { stickyTracker.lockedLanguage }
        val filteredFinal = com.cohere.transcribe.core.TranscriptSanitizer.filterLiveTranscript(
            raw = asrOnly.displayTranscript,
            avgLogProb = asrOnly.asrResult.avgLogProb,
            noSpeechProb = asrOnly.asrResult.noSpeechProb,
            speechConfidence = segment.speechConfidence,
            snrDb = segment.snrDb,
            expectedSource = configuredSource,
            lockedLanguage = lockedLang
        )
        if (filteredFinal.isBlank()) {
            hub.updateLiveOverlayState { cur ->
                if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                else cur.copy(interimOriginal = "", interimTranslated = "")
            }
            if (hub.prefs.enableStickyAutoLanguage) {
                val cleared = synchronized(stickyLock) {
                    val before = stickyTracker.lockedLanguage
                    stickyTracker.onEmptyOrBlankResult()
                    before != null && stickyTracker.lockedLanguage == null
                }
                if (cleared) {
                    hub.updateLiveOverlayState { it.copy(stickyAutoLangCode = "") }
                }
            }
            return
        }

        hub.updateLiveOverlayState {
            it.copy(
                interimOriginal = filteredFinal,
                statusText = if (hub.prefs.autoTranslate) hub.currentStrings().statusTranslating else it.statusText
            )
        }

        translationChannel.trySend(
            PendingTranslation(
                asrResult = asrOnly.asrResult,
                cleanRawText = filteredFinal,
                displayTranscript = filteredFinal,
                configuredSource = configuredSource,
                readyNs = readyNs,
                queueWaitMs = queueWaitMs,
                inputMode = inputMode,
                captureSource = activeSource,
                reason = segment.reason,
                seq = utteranceSeq.get()
            )
        )
    }

    private suspend fun runRefineWorker() {
        for (req in refineChannel) {
            if (stopFlag.get()) break
            if (hub.engine == null) continue
            val coRes = runCatching {
                hub.transcribeOnly(
                    samples = req.samples,
                    sourceLanguage = req.effectiveSource,
                    forceRepetitionGuard = true,
                    isCancelled = { stopFlag.get() }
                )
            }.getOrNull() ?: continue

            val filteredRefined = com.cohere.transcribe.core.TranscriptSanitizer.filterLiveTranscript(
                raw = coRes.displayTranscript,
                avgLogProb = coRes.asrResult.avgLogProb,
                noSpeechProb = coRes.asrResult.noSpeechProb,
                speechConfidence = req.speechConfidence,
                snrDb = req.snrDb,
                expectedSource = req.configuredSource,
                lockedLanguage = synchronized(stickyLock) { stickyTracker.lockedLanguage }
            )
            val outcome = com.cohere.transcribe.core.DualModelReconciler.reconcile(
                draftText = req.draftText,
                draftIsSpeech = req.draftIsSpeech,
                cohereText = filteredRefined,
                cohereAvgLogProb = coRes.asrResult.avgLogProb,
                cohereNoSpeechProb = coRes.asrResult.noSpeechProb
            )
            if (!outcome.shouldUpdateDisplay || outcome.finalText.isBlank()) continue

            var refinedTx: String? = null
            var refinedLabel: String? = null
            if (outcome.shouldRetranslate && hub.prefs.autoTranslate && !stopFlag.get()) {
                val txOut = runCatching {
                    translateWithClauseCache(
                        text = outcome.finalText,
                        configuredSource = req.configuredSource,
                        targetLanguage = hub.prefs.targetLanguage,
                        isInterim = false
                    )
                }.getOrNull()
                if (txOut != null && txOut.translatedText.isNotBlank()) {
                    refinedTx = txOut.translatedText
                    refinedLabel = "${txOut.usedBackendLabel} • ${outcome.sourceBadge}"
                }
            }
            val refinedMs = max(1L, (System.nanoTime() - req.readyNs) / 1_000_000L)
            hub.updateLiveLineById(
                id = req.itemId,
                originalText = outcome.finalText,
                translatedText = refinedTx,
                latencyMs = refinedMs,
                rtf = coRes.asrResult.rtf,
                reason = outcome.sourceBadge
            )
            hub.updateHistoryItemById(
                id = req.itemId,
                transcriptText = outcome.finalText,
                translatedText = refinedTx,
                inferenceTimeMs = coRes.asrResult.inferenceTimeMs,
                rtf = coRes.asrResult.rtf,
                backendLabel = refinedLabel,
                totalLatencyMs = refinedMs
            )
        }
    }

    private suspend fun runTranslationWorker() {
        for (pending in translationChannel) {
            if (stopFlag.get()) break

            var translated = ""
            var detectedCode = pending.configuredSource.code
            var detectedConfidence = if (pending.configuredSource != CohereLanguage.AUTO) 1.0f else 0f
            var backendLabel = ""
            var translateMs = 0L
            var txError: String? = null

            if (hub.prefs.autoTranslate && !stopFlag.get()) {
                hub.updateLiveOverlayState {
                    it.copy(
                        interimOriginal = pending.displayTranscript,
                        statusText = hub.currentStrings().statusTranslating
                    )
                }
                val txStartNs = System.nanoTime()
                try {
                    val out = translateWithClauseCache(
                        text = pending.cleanRawText,
                        configuredSource = pending.configuredSource,
                        targetLanguage = hub.prefs.targetLanguage,
                        isInterim = false
                    )
                    translateMs = max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                    translated = out.translatedText
                    detectedCode = out.detectedSourceLanguageCode
                    detectedConfidence = out.detectedConfidence
                    backendLabel = out.usedBackendLabel
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    translateMs = max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                    txError = e.message ?: hub.currentStrings().processFailed("")
                }
            }

            if (stopFlag.get()) break

            val lockedCode = if (hub.prefs.enableStickyAutoLanguage) {
                synchronized(stickyLock) {
                    stickyTracker.observe(
                        configured = pending.configuredSource,
                        detectedCode = detectedCode,
                        confidence = detectedConfidence,
                        textLength = pending.cleanRawText.length
                    )?.code.orEmpty()
                }
            } else {
                ""
            }

            val totalLatencyMs = max(1L, (System.nanoTime() - pending.readyNs) / 1_000_000L)
            val s = hub.currentStrings()
            val sourceLabel = if (pending.captureSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                "${s.sourceSystemPill} (${pending.reason})"
            } else {
                "${s.sourceMicPill} (${pending.reason})"
            }

            val line = LiveSubtitleLine(
                id = pending.itemId,
                originalText = pending.displayTranscript,
                translatedText = translated,
                latencyMs = totalLatencyMs,
                rtf = pending.asrResult.rtf,
                captureSource = pending.captureSource,
                reason = pending.reason
            )

            hub.updateLiveOverlayState { cur ->
                cur.copy(
                    interimOriginal = "",
                    interimTranslated = "",
                    latestOriginal = pending.displayTranscript,
                    latestTranslated = translated,
                    stickyAutoLangCode = if (hub.prefs.enableStickyAutoLanguage && pending.configuredSource == CohereLanguage.AUTO) {
                        lockedCode
                    } else {
                        ""
                    },
                    latestLatencyMs = totalLatencyMs,
                    latestTtftMs = pending.asrResult.firstTokenLatencyMs,
                    latestRtf = pending.asrResult.rtf,
                    errorMessage = txError,
                    statusText = "${s.metricLatency} ${LatencyFormatter.formatMs(totalLatencyMs)} • RTF ${LatencyFormatter.formatRtf(pending.asrResult.rtf)}",
                    recentLines = (listOf(line) + cur.recentLines).take(50)
                )
            }

            val measurement = LatencyMeasurement(
                inputMode = pending.inputMode,
                sourceLabel = sourceLabel,
                audioDurationSec = pending.asrResult.audioDurationSec,
                captureOrDecodeLatencyMs = pending.queueWaitMs,
                featureLatencyMs = pending.asrResult.featureTimeMs,
                encoderLatencyMs = pending.asrResult.encoderTimeMs,
                firstTokenLatencyMs = pending.asrResult.firstTokenLatencyMs,
                asrLatencyMs = pending.asrResult.inferenceTimeMs,
                translateLatencyMs = translateMs,
                totalLatencyMs = totalLatencyMs,
                rtf = pending.asrResult.rtf,
                chunkCount = pending.asrResult.chunkCount,
                tokenCount = pending.asrResult.tokenCount
            )
            val historyItem = DesktopHistoryItem(
                id = pending.itemId,
                sourceLangCode = detectedCode,
                targetLangCode = hub.prefs.targetLanguage.code,
                transcriptText = pending.displayTranscript,
                translatedText = translated,
                audioDurationSec = pending.asrResult.audioDurationSec,
                inferenceTimeMs = pending.asrResult.inferenceTimeMs,
                rtf = pending.asrResult.rtf,
                backendLabel = backendLabel,
                inputModeId = pending.inputMode.id,
                sourceLabel = sourceLabel,
                decodeLatencyMs = pending.queueWaitMs,
                firstTokenLatencyMs = pending.asrResult.firstTokenLatencyMs,
                translateLatencyMs = translateMs,
                totalLatencyMs = totalLatencyMs
            )
            hub.appendHistoryAndRecordStats(historyItem, measurement)
        }
    }

    private fun stopWorkersAndStream() {
        stopFlag.set(true)
        pendingInterim.set(null)
        interimTranslationJob?.cancel()
        interimTranslationJob = null
        activeSegmenter = null
        agreementStabilizer.reset()
        clauseTranslator.clear()
        while (finalChannel.tryReceive().isSuccess) Unit
        while (refineChannel.tryReceive().isSuccess) Unit
        while (translationChannel.tryReceive().isSuccess) Unit
        synchronized(stickyLock) { stickyTracker.reset() }
        readerJob?.cancel()
        workerJob?.cancel()
        refineJob?.cancel()
        translationJob?.cancel()
        readerJob = null
        workerJob = null
        refineJob = null
        translationJob = null
        runCatching { activeStream?.close() }
        activeStream = null
        runCatching { activeVad?.close() }
        activeVad = null
    }

    override fun close() {
        stopWorkersAndStream()
        scope.cancel()
    }

    companion object {
        // Trailing 2.2 s @ 16 kHz max window for interim ASR snapshots
        const val MAX_INTERIM_SAMPLES = 35_200

        // 110 frames * 32 ms (~3.5 seconds) of continuous exact zero PCM triggers guidance warning
        const val SILENCE_WARNING_FRAMES = 110

        fun shouldWarnSilence(source: LiveCaptureSource, consecutiveSilentFrames: Int): Boolean {
            return source == LiveCaptureSource.SYSTEM_PLAYBACK && consecutiveSilentFrames >= SILENCE_WARNING_FRAMES
        }
    }
}
