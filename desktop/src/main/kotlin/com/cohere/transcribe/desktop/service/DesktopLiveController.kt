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
        val reason: String
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val isPaused = AtomicBoolean(false)
    private val stopFlag = AtomicBoolean(false)
    private val pendingInterim = AtomicReference<SegmenterEvent.InterimSnapshot?>(null)
    private val stickyTracker = StickyLanguageTracker()
    private val stickyLock = Any()

    private var lastConfiguredSource: CohereLanguage = CohereLanguage.AUTO
    private var activeSource: LiveCaptureSource = LiveCaptureSource.SYSTEM_PLAYBACK
    private var activeStream: PcmFrameStream? = null
    private var activeVad: SileroVadEngine? = null
    @Volatile private var activeSegmenter: com.cohere.transcribe.core.LiveSpeechSegmenter? = null
    @Volatile private var asrRtfEma: Double = 0.25
    private var readerJob: Job? = null
    private var workerJob: Job? = null
    private var translationJob: Job? = null
    private var interimTranslationJob: Job? = null

    private val finalChannel = Channel<Pair<SegmenterEvent.FinalSegment, Long>>(
        capacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val translationChannel = Channel<PendingTranslation>(
        capacity = 2,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val workerSignal = Channel<Unit>(capacity = Channel.CONFLATED)

    fun start(source: LiveCaptureSource) {
        if (hub.engine == null && !hub.prefs.selectedModelVariant.isDownloaded(customDirOverride = hub.prefs.customModelDir)) {
            val lang = hub.uiLanguage.value.resolve()
            hub.updateLiveOverlayState {
                it.copy(
                    isRunning = false,
                    errorMessage = com.cohere.transcribe.core.pickText(
                        lang,
                        "請先在「設定 → 1 語音 (Cohere)」下載 Cohere Transcribe 2.0 模型",
                        "Please download a Cohere Transcribe 2.0 model in Settings first",
                        "設定画面で Cohere Transcribe 2.0 モデルをダウンロードしてください",
                        "설정에서 Cohere Transcribe 2.0 모델을 먼저 다운로드하세요",
                        "请先在「设置 → 1 语音 (Cohere)」下载 Cohere Transcribe 2.0 模型"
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
        translationJob = scope.launch(Dispatchers.IO) { runTranslationWorker() }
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
                if (hub.engine == null) {
                    val loadRes = hub.ensureAsrModelLoaded()
                    if (loadRes.isFailure) {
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
                                interimTranslationJob?.cancel()
                                interimTranslationJob = null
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

        // Cap interim ASR window to trailing 2.2 s (35,200 samples @ 16 kHz) to prevent growing quadratic thrashing.
        val rawSamples = snapshot.samples
        val trimmedSamples = if (rawSamples.size > MAX_INTERIM_SAMPLES) {
            rawSamples.copyOfRange(rawSamples.size - MAX_INTERIM_SAMPLES, rawSamples.size)
        } else {
            rawSamples
        }

        val asrOnly = hub.transcribeOnly(
            samples = trimmedSamples,
            sourceLanguage = effectiveSource,
            maxTokensCap = 24,
            forceRepetitionGuard = true,
            isCancelled = { stopFlag.get() || isPaused.get() || !finalChannel.isEmpty }
        ) ?: return

        val filteredInterim = com.cohere.transcribe.core.TranscriptSanitizer.filterLiveTranscript(
            raw = asrOnly.displayTranscript,
            avgLogProb = asrOnly.asrResult.avgLogProb,
            noSpeechProb = asrOnly.asrResult.noSpeechProb,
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
            interimTranslationJob?.cancel()
            val cleanRaw = filteredInterim
            interimTranslationJob = scope.launch(Dispatchers.IO) {
                try {
                    val out = hub.translateText(
                        text = cleanRaw,
                        sourceLanguage = configuredSource,
                        targetLanguage = hub.prefs.targetLanguage,
                        isInterim = true,
                        lowLatencyMode = true
                    )
                    if (isActive && !stopFlag.get() && !isPaused.get() && finalChannel.isEmpty) {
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

        // Adaptive RTF-driven interim throttling keeps finalized subtitles snappy under heavy CPU/GPU load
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

        // Immediately surface finalized original transcript while translation runs in parallel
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
                reason = segment.reason
            )
        )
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
                // Keep any displayed interim translation visible while translating final text to avoid blank-then-pop flashing
                hub.updateLiveOverlayState {
                    it.copy(
                        interimOriginal = pending.displayTranscript,
                        statusText = hub.currentStrings().statusTranslating
                    )
                }
                val txStartNs = System.nanoTime()
                try {
                    val out = hub.translateText(
                        text = pending.cleanRawText,
                        sourceLanguage = pending.configuredSource,
                        targetLanguage = hub.prefs.targetLanguage,
                        lowLatencyMode = true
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
        while (finalChannel.tryReceive().isSuccess) Unit
        while (translationChannel.tryReceive().isSuccess) Unit
        synchronized(stickyLock) { stickyTracker.reset() }
        readerJob?.cancel()
        workerJob?.cancel()
        translationJob?.cancel()
        readerJob = null
        workerJob = null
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
