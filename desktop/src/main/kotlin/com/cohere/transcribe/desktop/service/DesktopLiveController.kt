package com.cohere.transcribe.desktop.service

import com.cohere.transcribe.core.AutoVadNoiseLevel
import com.cohere.transcribe.core.AutoVadPace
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
    private var readerJob: Job? = null
    private var workerJob: Job? = null
    private var translationJob: Job? = null

    private val finalChannel = Channel<Pair<SegmenterEvent.FinalSegment, Long>>(
        capacity = 2,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val translationChannel = Channel<PendingTranslation>(
        capacity = 4,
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

        val deviceId = if (source == LiveCaptureSource.SYSTEM_PLAYBACK) {
            hub.prefs.preferredOutputDeviceId
        } else {
            hub.prefs.preferredInputDeviceId
        }

        val startStrings = hub.currentStrings()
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
        if (hub.prefs.translatorBackend == DesktopTranslatorBackend.CTRANSLATE2 && hub.ctranslate2.hasAnyInstalledPack) {
            scope.launch(Dispatchers.IO) {
                hub.ctranslate2.warmUp(
                    sourceHint = hub.prefs.sourceLanguage,
                    targetLanguage = hub.prefs.targetLanguage,
                    preferredMode = hub.prefs.ct2PreferredMode,
                    numThreads = hub.prefs.numThreads
                )
            }
        } else if (hub.prefs.translatorBackend == DesktopTranslatorBackend.MARIAN_MT) {
            scope.launch(Dispatchers.IO) {
                hub.marianTranslator.warmUp(hub.prefs.sourceLanguage, hub.prefs.targetLanguage, hub.prefs.numThreads)
            }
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
                                finalChannel.trySend(ev to System.nanoTime())
                                workerSignal.trySend(Unit)
                            }
                        }
                    }

                    val nowNs = System.nanoTime()
                    if (nowNs - lastUiPushNs >= 125_000_000L) {
                        lastUiPushNs = nowNs
                        segmenter.config = hub.currentVadConfig()
                        val tel = segmenter.autoVadTelemetry()
                        val lang = hub.uiLanguage.value.resolve()
                        val autoStatus = if (tel.enabled) {
                            val noiseLabel = when (tel.noiseLevel) {
                                AutoVadNoiseLevel.QUIET -> pickText(lang, "安靜", "Quiet", "静か", "조용함", "安静")
                                AutoVadNoiseLevel.MODERATE -> pickText(lang, "中等", "Moderate", "標準", "보통", "中等")
                                AutoVadNoiseLevel.BGM_NOISY -> pickText(lang, "BGM/吵雜", "BGM/Noisy", "BGM/騒音", "BGM/소음", "BGM/嘈杂")
                            }
                            val paceLabel = when (tel.speechPace) {
                                AutoVadPace.FAST -> pickText(lang, "快語速", "Fast", "早口", "빠름", "快语速")
                                AutoVadPace.NORMAL -> pickText(lang, "一般語速", "Normal", "標準速度", "보통 속도", "一般语速")
                                AutoVadPace.DELIBERATE -> pickText(lang, "慢語速", "Slow", "ゆっくり", "느림", "慢语速")
                            }
                            val thText = String.format(java.util.Locale.US, "%.2f", tel.effectiveStartThreshold)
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
                        hub.updateLiveOverlayState {
                            it.copy(
                                vadSpeechProb = segmenter.lastSpeechProb,
                                isVadSpeaking = segmenter.isSpeaking,
                                autoVadStatus = autoStatus,
                                audioLevel = level,
                                drmSilenceWarning = drmWarn
                            )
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
        if (next) pendingInterim.set(null)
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
        val strings = hub.currentStrings()
        hub.updateLiveOverlayState {
            it.copy(
                isRunning = false,
                isPaused = false,
                isVadSpeaking = false,
                vadSpeechProb = 0f,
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
        val res = hub.transcribeAndTranslateDirect(
            samples = snapshot.samples,
            sourceLanguage = effectiveSource,
            translationSourceLanguage = configuredSource,
            autoTranslate = canTranslate,
            isInterim = true,
            isCancelled = { stopFlag.get() || isPaused.get() || !finalChannel.isEmpty }
        ) ?: return

        if (res.displayTranscript.isBlank() || stopFlag.get() || isPaused.get() || !finalChannel.isEmpty) return

        hub.updateLiveOverlayState {
            it.copy(
                interimOriginal = res.displayTranscript,
                interimTranslated = res.translatedText,
                errorMessage = res.translationError,
                statusText = hub.currentStrings().statusTranscribing
            )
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
        val asrOnly = hub.transcribeOnly(
            samples = segment.samples,
            sourceLanguage = effectiveSource,
            onPartialText = { partial ->
                val nowNs = System.nanoTime()
                if (partial.isNotBlank() && nowNs - lastPartialPushNs >= 80_000_000L) {
                    lastPartialPushNs = nowNs
                    hub.updateLiveOverlayState { it.copy(interimOriginal = partial.trim()) }
                }
            },
            onFirstToken = { ttft ->
                hub.updateLiveOverlayState { it.copy(latestTtftMs = ttft) }
            },
            isCancelled = { stopFlag.get() }
        ) ?: return

        if (asrOnly.cleanRawText.isBlank()) {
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
                interimOriginal = asrOnly.displayTranscript,
                statusText = if (hub.prefs.autoTranslate) hub.currentStrings().statusTranslating else it.statusText
            )
        }

        translationChannel.trySend(
            PendingTranslation(
                asrResult = asrOnly.asrResult,
                cleanRawText = asrOnly.cleanRawText,
                displayTranscript = asrOnly.displayTranscript,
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
                // Display recognized original transcript immediately while online/local translation runs
                hub.updateLiveOverlayState {
                    it.copy(
                        interimOriginal = pending.displayTranscript,
                        interimTranslated = "",
                        statusText = hub.currentStrings().statusTranslating
                    )
                }
                val txStartNs = System.nanoTime()
                try {
                    val out = hub.translateText(
                        text = pending.cleanRawText,
                        sourceLanguage = pending.configuredSource,
                        targetLanguage = hub.prefs.targetLanguage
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
        // 110 frames * 32 ms (~3.5 seconds) of continuous exact zero PCM triggers guidance warning
        const val SILENCE_WARNING_FRAMES = 110

        fun shouldWarnSilence(source: LiveCaptureSource, consecutiveSilentFrames: Int): Boolean {
            return source == LiveCaptureSource.SYSTEM_PLAYBACK && consecutiveSilentFrames >= SILENCE_WARNING_FRAMES
        }
    }
}
