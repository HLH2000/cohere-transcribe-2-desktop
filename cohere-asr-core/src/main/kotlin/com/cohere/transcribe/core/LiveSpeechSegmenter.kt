package com.cohere.transcribe.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class VadConfig(
    val startThreshold: Float = 0.45f,
    val endThreshold: Float = 0.28f,
    val minSpeechStartFrames: Int = 2,
    val hangoverSilenceMs: Int = 300,
    val minSpeechMs: Int = 260,
    val softSplitMs: Int = 2_200,
    val hardSplitMs: Int = 3_800,
    val preRollMs: Int = 192,
    val interimIntervalMs: Int = 1_000,
    val minInterimMs: Int = 800,
    val enableInterim: Boolean = true,
    val enableStrictVadFilter: Boolean = false,
    val autoVadEnabled: Boolean = false
)

enum class AutoVadNoiseLevel { QUIET, MODERATE, BGM_NOISY }

enum class AutoVadPace { FAST, NORMAL, DELIBERATE }

data class AutoVadTelemetry(
    val enabled: Boolean,
    val effectiveStartThreshold: Float,
    val effectiveEndThreshold: Float,
    val effectiveHangoverMs: Int,
    val effectiveSoftSplitMs: Int,
    val effectiveHardSplitMs: Int,
    val ambientProbEma: Float,
    val ambientRmsEma: Float,
    val noiseLevel: AutoVadNoiseLevel,
    val speechPace: AutoVadPace,
    val regime: AutoVadRegime = AutoVadRegime.STUDIO_CLEAN,
    val snrDb: Float = 0f
)

sealed class SegmenterEvent {
    data class InterimSnapshot(
        val samples: FloatArray,
        val speechProb: Float
    ) : SegmenterEvent() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is InterimSnapshot) return false
            return speechProb == other.speechProb && samples.contentEquals(other.samples)
        }

        override fun hashCode(): Int {
            return 31 * samples.contentHashCode() + speechProb.hashCode()
        }
    }

    data class FinalSegment(
        val samples: FloatArray,
        val reason: String,
        val speechConfidence: Float = 1.0f,
        val snrDb: Float = 15.0f
    ) : SegmenterEvent() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is FinalSegment) return false
            return reason == other.reason &&
                speechConfidence == other.speechConfidence &&
                snrDb == other.snrDb &&
                samples.contentEquals(other.samples)
        }

        override fun hashCode(): Int {
            var result = samples.contentHashCode()
            result = 31 * result + reason.hashCode()
            result = 31 * result + speechConfidence.hashCode()
            result = 31 * result + snrDb.hashCode()
            return result
        }
    }
}

/**
 * Low-latency streaming speech segmenter built for 512-sample (32 ms @ 16 kHz) VAD frames.
 *
 * Designed for YouTube/speaker live subtitles and continuous conversation:
 * - Pre-roll ring buffer prevents clipping initial syllables.
 * - Dual-threshold hysteresis rejects brief noise spikes.
 * - Optional adaptive Auto-VAD tracks ambient/BGM noise floor and speaking pace online via EMA.
 * - Pause endpointing commits promptly after short silences (default 300 ms) with an active-speech check.
 * - Soft-split breaks at natural micro-pauses (~96 ms dip) after ~2.2 s of continuous speech.
 * - Hard-split breaks at the smoothed 3-frame probability + RMS valley in the trailing 1.2 s window
 *   and preserves suffix frames as the start of the next utterance (zero dropped speech!).
 */
class LiveSpeechSegmenter(
    val sampleRate: Int = 16_000,
    val frameSamples: Int = SileroVadEngine.FRAME_SAMPLES,
    @Volatile var config: VadConfig = VadConfig(),
    private val speechProbProvider: (FloatArray) -> Float
) {
    private val pending = FloatArray(frameSamples * 2)
    private var pendingLen = 0
    private val frameScratch = FloatArray(frameSamples)

    // Zero-allocation circular pre-roll ring (only copies out when speech starts)
    private var preRollRing = Array(16) { FloatArray(frameSamples) }
    private var preRollProb = FloatArray(16)
    private var preRollRms = FloatArray(16)
    private var preRollFlatness = FloatArray(16)
    private var preRollTonal = FloatArray(16)
    private var preRollSnr = FloatArray(16)
    private var preRollSpeechBand = FloatArray(16)
    private var preRollValidSpec = BooleanArray(16)
    private var preRollWriteIdx = 0
    private var preRollCount = 0

    private val speechFrames = ArrayList<FloatArray>(256)
    private val speechFrameProbs = ArrayList<Float>(256)
    private val speechFrameRms = ArrayList<Float>(256)
    private val speechFrameFlatness = ArrayList<Float>(256)
    private val speechFrameTonal = ArrayList<Float>(256)
    private val speechFrameSnr = ArrayList<Float>(256)
    private val speechFrameSpeechBand = ArrayList<Float>(256)
    private val speechFrameValidSpec = ArrayList<Boolean>(256)

    private val acousticAnalyzer = AcousticSpeechAnalyzer(sampleRate = sampleRate, frameSamples = frameSamples)

    private var inSpeech = false
    private var consecutiveStartFrames = 0
    private var trailingSilenceFrames = 0
    private var framesSinceLastInterim = 0

    // Cached config-derived frame counts (recomputed only when config reference changes)
    private val frameMs: Double = frameSamples * 1000.0 / sampleRate
    private var cachedConfigRef: VadConfig? = null
    private var cachedMaxPreRollFrames = 4
    private var cachedMinSpeechFrames = 8
    private var cachedManualHangoverFrames = 10
    private var cachedManualSoftSplitFrames = 68
    private var cachedManualHardSplitFrames = 118
    private var cachedInterimIntervalFrames = 30
    private var cachedMinInterimFrames = 20
    private val softDipFrames = max(1, (96.0 / frameMs).toInt())
    private val tailKeepFrames = max(1, (64.0 / frameMs).toInt())
    private val hardSearchFrames = max(1, (1_200.0 / frameMs).toInt())
    private val manualInterimSuppressTailFrames = max(1, (450.0 / frameMs).toInt())
    private val autoInterimSuppressTailFrames = max(1, (650.0 / frameMs).toInt())

    // Adaptive Auto-VAD v3.6 online state
    @Volatile private var ambientProbEma = 0.05f
    @Volatile private var ambientRmsEma = 0.004f
    @Volatile private var activeSpeechRmsEma = 0.05f
    @Volatile private var utteranceDurationEmaMs = 2_400f
    @Volatile private var interPauseEmaMs = 550f
    @Volatile private var recentHardSplitRatio = 0f
    @Volatile private var lastSnrDb = 0f
    private var framesSinceLastEmission = 0
    private var microDipFrames = 0

    /**
     * Optional controller-driven interim cooldown override based on live ASR RTF.
     * - `> 0`: minimum interval between interim snapshots in ms
     * - `< 0`: suppress interim snapshots while overloaded
     * - `0`: use config default (min 950 ms when Auto-VAD is enabled)
     */
    @Volatile var dynamicInterimCooldownMs: Int = 0

    var lastSpeechProb: Float = 0f
        private set

    var lastFrameRms: Float = 0f
        private set

    val isSpeaking: Boolean
        get() = inSpeech

    private fun ensureConfigCache(cfg: VadConfig) {
        if (cfg === cachedConfigRef) return
        cachedConfigRef = cfg
        cachedMaxPreRollFrames = max(1, (cfg.preRollMs / frameMs).toInt())
        if (preRollRing.size < cachedMaxPreRollFrames) {
            preRollRing = Array(cachedMaxPreRollFrames) { FloatArray(frameSamples) }
            preRollProb = FloatArray(cachedMaxPreRollFrames)
            preRollRms = FloatArray(cachedMaxPreRollFrames)
            preRollFlatness = FloatArray(cachedMaxPreRollFrames)
            preRollTonal = FloatArray(cachedMaxPreRollFrames)
            preRollSnr = FloatArray(cachedMaxPreRollFrames)
            preRollSpeechBand = FloatArray(cachedMaxPreRollFrames)
            preRollValidSpec = BooleanArray(cachedMaxPreRollFrames)
            preRollWriteIdx = 0
            preRollCount = 0
        }
        cachedMinSpeechFrames = max(1, (cfg.minSpeechMs / frameMs).toInt())
        cachedManualHangoverFrames = max(1, (cfg.hangoverSilenceMs / frameMs).toInt())
        cachedManualSoftSplitFrames = max(cachedMinSpeechFrames + 1, (cfg.softSplitMs / frameMs).toInt())
        cachedManualHardSplitFrames = max(cachedManualSoftSplitFrames + 1, (cfg.hardSplitMs / frameMs).toInt())
        cachedInterimIntervalFrames = max(1, (cfg.interimIntervalMs / frameMs).toInt())
        cachedMinInterimFrames = max(1, (cfg.minInterimMs / frameMs).toInt())
    }

    fun autoVadTelemetry(): AutoVadTelemetry {
        val cfg = config
        val noise = when {
            ambientProbEma < 0.09f -> AutoVadNoiseLevel.QUIET
            ambientProbEma < 0.18f -> AutoVadNoiseLevel.MODERATE
            else -> AutoVadNoiseLevel.BGM_NOISY
        }
        val pace = resolveSpeechPace()
        val regime = acousticAnalyzer.classifyRegime(ambientProbEma, ambientRmsEma)
        if (!cfg.autoVadEnabled) {
            return AutoVadTelemetry(
                enabled = false,
                effectiveStartThreshold = cfg.startThreshold,
                effectiveEndThreshold = cfg.endThreshold,
                effectiveHangoverMs = cfg.hangoverSilenceMs,
                effectiveSoftSplitMs = cfg.softSplitMs,
                effectiveHardSplitMs = cfg.hardSplitMs,
                ambientProbEma = ambientProbEma,
                ambientRmsEma = ambientRmsEma,
                noiseLevel = noise,
                speechPace = pace,
                regime = regime,
                snrDb = lastSnrDb
            )
        }
        val effStart = resolveAutoStartThreshold(regime)
        val effEnd = resolveAutoEndThreshold(effStart)
        return AutoVadTelemetry(
            enabled = true,
            effectiveStartThreshold = effStart,
            effectiveEndThreshold = effEnd,
            effectiveHangoverMs = resolveAutoHangoverMs(pace, regime),
            effectiveSoftSplitMs = resolveAutoSoftSplitMs(pace),
            effectiveHardSplitMs = resolveAutoHardSplitMs(pace),
            ambientProbEma = ambientProbEma,
            ambientRmsEma = ambientRmsEma,
            noiseLevel = noise,
            speechPace = pace,
            regime = regime,
            snrDb = lastSnrDb
        )
    }

    private fun resolveAutoStartThreshold(regime: AutoVadRegime): Float {
        val regimeOffset = if (
            acousticAnalyzer.hasRealAcousticStats &&
            (regime == AutoVadRegime.BGM_MUSIC || regime == AutoVadRegime.REVERB_CROWD)
        ) {
            0.05f
        } else {
            0f
        }
        return (0.42f + ambientProbEma * 0.95f + regimeOffset).coerceIn(0.40f, 0.75f)
    }

    private fun resolveAutoEndThreshold(effectiveStart: Float): Float {
        return (effectiveStart * 0.64f).coerceIn(0.24f, 0.48f)
    }

    private fun resolveSpeechPace(): AutoVadPace = when {
        utteranceDurationEmaMs > 3_000f || recentHardSplitRatio > 0.35f || interPauseEmaMs < 350f -> AutoVadPace.FAST
        utteranceDurationEmaMs < 1_500f && interPauseEmaMs > 700f -> AutoVadPace.DELIBERATE
        else -> AutoVadPace.NORMAL
    }

    private fun resolveAutoHangoverMs(pace: AutoVadPace, regime: AutoVadRegime): Int {
        val base = when (pace) {
            AutoVadPace.FAST -> 200
            AutoVadPace.DELIBERATE -> 400
            AutoVadPace.NORMAL -> 240
        }
        if (!acousticAnalyzer.hasRealAcousticStats || regime != AutoVadRegime.REVERB_CROWD) return base
        return when (pace) {
            AutoVadPace.DELIBERATE -> base + 60
            AutoVadPace.NORMAL -> base + 40
            AutoVadPace.FAST -> base
        }
    }

    private fun resolveAutoSoftSplitMs(pace: AutoVadPace): Int = when (pace) {
        AutoVadPace.FAST -> 1_350
        AutoVadPace.DELIBERATE -> 2_200
        AutoVadPace.NORMAL -> 1_600
    }

    private fun resolveAutoHardSplitMs(pace: AutoVadPace): Int = when (pace) {
        AutoVadPace.FAST -> 2_600
        AutoVadPace.DELIBERATE -> 4_100
        AutoVadPace.NORMAL -> 3_100
    }

    private fun recordEmittedSegment(segmentFrames: Int, isHardSplit: Boolean) {
        val segMs = (segmentFrames * frameMs).toFloat()
        utteranceDurationEmaMs = (0.78f * utteranceDurationEmaMs + 0.22f * segMs).coerceIn(400f, 8_000f)
        recentHardSplitRatio = if (isHardSplit) {
            (recentHardSplitRatio + 0.35f).coerceAtMost(1f)
        } else {
            (recentHardSplitRatio * 0.72f).coerceAtLeast(0f)
        }
    }

    private data class SegmentQuality(
        val accepted: Boolean,
        val confidence: Float,
        val snrDb: Float
    )

    private fun evaluateSegmentQuality(
        endExclusive: Int,
        effectiveEnd: Float,
        minSpeechFrames: Int,
        useStrictFilter: Boolean
    ): SegmentQuality {
        if (endExclusive < minSpeechFrames) {
            return SegmentQuality(accepted = false, confidence = 0f, snrDb = -40f)
        }
        var activeFrames = 0
        var activeProbSum = 0f
        var peakFusedProb = 0f
        var validSpecFrames = 0
        var flatnessSum = 0f
        var tonalSum = 0f
        var speechBandSum = 0f
        var maxSnr = -40f

        for (i in 0 until endExclusive) {
            val p = speechFrameProbs[i]
            if (p > peakFusedProb) peakFusedProb = p
            if (p >= effectiveEnd) {
                activeFrames++
                activeProbSum += p
                if (speechFrameValidSpec[i]) {
                    validSpecFrames++
                    flatnessSum += speechFrameFlatness[i]
                    tonalSum += speechFrameTonal[i]
                    speechBandSum += speechFrameSpeechBand[i]
                    val s = speechFrameSnr[i]
                    if (s > maxSnr) maxSnr = s
                }
            }
        }

        val meanActiveProb = if (activeFrames > 0) activeProbSum / activeFrames else peakFusedProb
        val effSnr = if (validSpecFrames > 0) maxSnr else 15.0f

        if (!useStrictFilter) {
            return SegmentQuality(accepted = true, confidence = meanActiveProb, snrDb = effSnr)
        }
        val minActiveFrames = max(3, minSpeechFrames / 2)
        if (activeFrames < minActiveFrames) {
            return SegmentQuality(accepted = false, confidence = meanActiveProb, snrDb = effSnr)
        }
        val meanFlatness = if (validSpecFrames > 0) flatnessSum / validSpecFrames else 0f
        val meanTonal = if (validSpecFrames > 0) tonalSum / validSpecFrames else 0f
        val meanSpeechBand = if (validSpecFrames > 0) speechBandSum / validSpecFrames else 1f
        val gatePassed = AcousticSpeechAnalyzer.validateSpeechSegment(
            validSpecFrames = validSpecFrames,
            meanFlatness = meanFlatness,
            meanTonal = meanTonal,
            maxSnrDb = effSnr,
            peakFusedProb = peakFusedProb,
            meanActiveFusedProb = meanActiveProb,
            meanSpeechBand = meanSpeechBand
        )
        return SegmentQuality(accepted = gatePassed, confidence = meanActiveProb, snrDb = effSnr)
    }

    private fun pushPreRollFrame(
        frame: FloatArray,
        maxFrames: Int,
        prob: Float,
        rms: Float,
        metrics: FrameAcousticMetrics
    ) {
        val slot = preRollRing[preRollWriteIdx]
        System.arraycopy(frame, 0, slot, 0, frameSamples)
        preRollProb[preRollWriteIdx] = prob
        preRollRms[preRollWriteIdx] = rms
        preRollFlatness[preRollWriteIdx] = metrics.spectralFlatness
        preRollTonal[preRollWriteIdx] = metrics.tonalPeakRatio
        preRollSnr[preRollWriteIdx] = metrics.snrDb
        preRollSpeechBand[preRollWriteIdx] = metrics.speechBandRatio
        preRollValidSpec[preRollWriteIdx] = metrics.isValidSpectrum
        preRollWriteIdx++
        if (preRollWriteIdx >= maxFrames) preRollWriteIdx = 0
        if (preRollCount < maxFrames) preRollCount++
    }

    fun reset() {
        pendingLen = 0
        preRollWriteIdx = 0
        preRollCount = 0
        clearSpeechBuffers()
        acousticAnalyzer.reset()
        inSpeech = false
        consecutiveStartFrames = 0
        trailingSilenceFrames = 0
        framesSinceLastInterim = 0
        ambientProbEma = 0.05f
        ambientRmsEma = 0.004f
        activeSpeechRmsEma = 0.05f
        utteranceDurationEmaMs = 2_400f
        interPauseEmaMs = 550f
        recentHardSplitRatio = 0f
        lastSnrDb = 0f
        framesSinceLastEmission = 0
        microDipFrames = 0
        lastSpeechProb = 0f
        lastFrameRms = 0f
    }

    /**
     * Feeds arbitrary-sized 16 kHz mono PCM samples and returns any emitted interim/final events.
     */
    fun processSamples(samples: FloatArray, length: Int = samples.size): List<SegmenterEvent> {
        if (length <= 0) return emptyList()
        val events = ArrayList<SegmenterEvent>()
        var offset = 0
        while (offset < length) {
            val need = frameSamples - pendingLen
            val copyCount = min(need, length - offset)
            System.arraycopy(samples, offset, pending, pendingLen, copyCount)
            pendingLen += copyCount
            offset += copyCount

            if (pendingLen == frameSamples) {
                System.arraycopy(pending, 0, frameScratch, 0, frameSamples)
                pendingLen = 0
                processExactFrame(frameScratch, events)
            }
        }
        return events
    }

    private fun processExactFrame(frame: FloatArray, events: MutableList<SegmenterEvent>) {
        val cfg = config
        ensureConfigCache(cfg)

        val rawProb = speechProbProvider(frame).coerceIn(0f, 1f)
        val rms = EnergyVadDetector.computeRms(frame, frameSamples)
        lastFrameRms = rms

        val autoVad = cfg.autoVadEnabled
        val metrics = acousticAnalyzer.analyzeFrame(frame, frameSamples, rms)
        lastSnrDb = metrics.snrDb
        val prob = acousticAnalyzer.fuseSpeechProbability(rawProb, metrics, autoVad)
        lastSpeechProb = prob

        val regime = acousticAnalyzer.classifyRegime(ambientProbEma, ambientRmsEma)
        val effectiveStart: Float
        val effectiveEnd: Float
        val hangoverFrames: Int
        val minSpeechFrames = cachedMinSpeechFrames
        val softSplitFrames: Int
        val hardSplitFrames: Int
        if (autoVad) {
            val pace = resolveSpeechPace()
            effectiveStart = resolveAutoStartThreshold(regime)
            effectiveEnd = resolveAutoEndThreshold(effectiveStart)
            hangoverFrames = max(1, (resolveAutoHangoverMs(pace, regime) / frameMs).toInt())
            softSplitFrames = max(minSpeechFrames + 1, (resolveAutoSoftSplitMs(pace) / frameMs).toInt())
            hardSplitFrames = max(softSplitFrames + 1, (resolveAutoHardSplitMs(pace) / frameMs).toInt())
        } else {
            effectiveStart = cfg.startThreshold
            effectiveEnd = cfg.endThreshold
            hangoverFrames = cachedManualHangoverFrames
            softSplitFrames = cachedManualSoftSplitFrames
            hardSplitFrames = cachedManualHardSplitFrames
        }
        val useStrictFilter = cfg.enableStrictVadFilter || autoVad
        val maxPreRollFrames = cachedMaxPreRollFrames

        if (!inSpeech) {
            framesSinceLastEmission++
            if (autoVad && rawProb < 0.55f && prob < effectiveStart) {
                val probAlpha = if (rawProb < ambientProbEma && ambientProbEma > 0.11f) 0.07f else 0.02f
                ambientProbEma += probAlpha * (rawProb - ambientProbEma)
                if (rms > 1e-6f) {
                    val rmsAlpha = if (rms < ambientRmsEma && ambientRmsEma > 0.010f) 0.08f else 0.02f
                    ambientRmsEma += rmsAlpha * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics, rawProb, isSpeechActive = false)
            }

            val energyGuardPassed = !autoVad || ambientRmsEma <= 0.015f ||
                rms >= ambientRmsEma * 1.15f || prob >= effectiveStart + 0.12f ||
                (metrics.isValidSpectrum && metrics.speechBandRatio >= 0.58f && metrics.spectralFlatness < 0.35f && rawProb >= 0.52f)
            val reqStartFrames = if (
                autoVad &&
                metrics.isValidSpectrum &&
                (regime == AutoVadRegime.BGM_MUSIC || regime == AutoVadRegime.REVERB_CROWD)
            ) {
                max(cfg.minSpeechStartFrames, 3)
            } else {
                max(1, cfg.minSpeechStartFrames)
            }

            if (prob >= effectiveStart && energyGuardPassed) {
                consecutiveStartFrames++
                pushPreRollFrame(frame, maxPreRollFrames, prob, rms, metrics)

                if (consecutiveStartFrames >= reqStartFrames) {
                    if (autoVad) {
                        val pauseMs = framesSinceLastEmission * frameMs
                        if (pauseMs in 120.0..5_000.0) {
                            interPauseEmaMs = (0.80f * interPauseEmaMs + 0.20f * pauseMs.toFloat()).coerceIn(120f, 3_000f)
                        }
                        framesSinceLastEmission = 0
                    }
                    inSpeech = true
                    trailingSilenceFrames = 0
                    microDipFrames = 0
                    framesSinceLastInterim = 0
                    clearSpeechBuffers()
                    val count = preRollCount.coerceAtMost(maxPreRollFrames)
                    val startIdx = (preRollWriteIdx - count + maxPreRollFrames) % maxPreRollFrames
                    for (i in 0 until count) {
                        val ringIdx = (startIdx + i) % maxPreRollFrames
                        val copied = preRollRing[ringIdx].copyOf()
                        speechFrames.add(copied)
                        speechFrameProbs.add(preRollProb[ringIdx])
                        speechFrameRms.add(preRollRms[ringIdx])
                        speechFrameFlatness.add(preRollFlatness[ringIdx])
                        speechFrameTonal.add(preRollTonal[ringIdx])
                        speechFrameSnr.add(preRollSnr[ringIdx])
                        speechFrameSpeechBand.add(preRollSpeechBand[ringIdx])
                        speechFrameValidSpec.add(preRollValidSpec[ringIdx])
                    }
                    preRollWriteIdx = 0
                    preRollCount = 0
                    consecutiveStartFrames = 0
                }
            } else {
                consecutiveStartFrames = 0
                pushPreRollFrame(frame, maxPreRollFrames, prob, rms, metrics)
            }
            return
        }

        // Currently in speech: allocate copy only while actively recording an utterance
        speechFrames.add(frame.copyOf())
        speechFrameProbs.add(prob)
        speechFrameRms.add(rms)
        speechFrameFlatness.add(metrics.spectralFlatness)
        speechFrameTonal.add(metrics.tonalPeakRatio)
        speechFrameSnr.add(metrics.snrDb)
        speechFrameSpeechBand.add(metrics.speechBandRatio)
        speechFrameValidSpec.add(metrics.isValidSpectrum)
        framesSinceLastInterim++

        if (autoVad && prob >= effectiveStart) {
            activeSpeechRmsEma = (0.90f * activeSpeechRmsEma + 0.10f * rms).coerceIn(0.005f, 0.5f)
        }
        if (prob < effectiveStart * 0.85f && (prob < effectiveEnd || (rms > 1e-6f && rms < activeSpeechRmsEma * 0.42f))) {
            microDipFrames++
        } else {
            microDipFrames = 0
        }

        if (prob >= effectiveEnd) {
            trailingSilenceFrames = 0
            if (autoVad) {
                acousticAnalyzer.updateAmbientStats(metrics, rawProb, isSpeechActive = true)
            }
        } else {
            trailingSilenceFrames++
            if (autoVad && trailingSilenceFrames >= 2 && prob < effectiveStart * 0.85f) {
                ambientProbEma += 0.008f * (rawProb - ambientProbEma)
                if (rms > 1e-6f) {
                    ambientRmsEma += 0.008f * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics, rawProb, isSpeechActive = false)
            }
        }

        val currentCount = speechFrames.size

        // 1. Natural pause endpointing (with Auto-VAD v3 pre-ASR acoustic speech gate)
        if (trailingSilenceFrames >= hangoverFrames) {
            val dropTail = (trailingSilenceFrames - tailKeepFrames).coerceAtLeast(0)
            val endExclusive = (currentCount - dropTail).coerceAtLeast(0)
            val quality = evaluateSegmentQuality(endExclusive, effectiveEnd, minSpeechFrames, useStrictFilter)
            if (quality.accepted) {
                if (autoVad) recordEmittedSegment(endExclusive, isHardSplit = false)
                events.add(
                    SegmenterEvent.FinalSegment(
                        samples = flattenFrames(0, endExclusive),
                        reason = "pause",
                        speechConfidence = quality.confidence,
                        snrDb = quality.snrDb
                    )
                )
            } else if (autoVad && endExclusive >= minSpeechFrames) {
                // False-alarm BGM/applause/bell burst rejected by quality gate: nudge ambient floor up immediately
                ambientProbEma = min(0.35f, ambientProbEma + 0.04f)
            }
            inSpeech = false
            trailingSilenceFrames = 0
            microDipFrames = 0
            framesSinceLastInterim = 0
            framesSinceLastEmission = 0
            clearSpeechBuffers()
            return
        }

        // 2. Soft-split on brief dip once speech exceeds softSplitMs (catches AGC-compressed breath dips)
        val softDipTriggered = if (autoVad) {
            trailingSilenceFrames >= 3 || microDipFrames >= 2
        } else {
            trailingSilenceFrames >= softDipFrames
        }
        if (currentCount >= softSplitFrames && softDipTriggered) {
            val activeDip = max(trailingSilenceFrames, microDipFrames)
            val dropTail = (activeDip - tailKeepFrames / 2).coerceAtLeast(0)
            val endExclusive = (currentCount - dropTail).coerceAtLeast(minSpeechFrames)
            val quality = evaluateSegmentQuality(endExclusive, effectiveEnd, minSpeechFrames, useStrictFilter)
            if (quality.accepted) {
                if (autoVad) recordEmittedSegment(endExclusive, isHardSplit = false)
                events.add(
                    SegmenterEvent.FinalSegment(
                        samples = flattenFrames(0, endExclusive),
                        reason = "soft_split",
                        speechConfidence = quality.confidence,
                        snrDb = quality.snrDb
                    )
                )
            }
            keepSuffixAsNextUtterance(endExclusive)
            trailingSilenceFrames = 0
            microDipFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 3. Hard-split within trailing 1.2 s window (segment-normalized RMS valley if strict/Auto-VAD enabled)
        if (currentCount >= hardSplitFrames) {
            val searchStart = (currentCount - hardSearchFrames).coerceAtLeast(minSpeechFrames)
            var bestIdx = currentCount - 1
            if (useStrictFilter) {
                var maxSegRms = 0.02f
                for (i in searchStart until currentCount) {
                    val prevIdx = (i - 1).coerceAtLeast(0)
                    val nextIdx = (i + 1).coerceAtMost(currentCount - 1)
                    val sr = 0.25f * speechFrameRms[prevIdx] + 0.50f * speechFrameRms[i] + 0.25f * speechFrameRms[nextIdx]
                    if (sr > maxSegRms) maxSegRms = sr
                }
                var bestScore = Float.POSITIVE_INFINITY
                for (i in searchStart until currentCount) {
                    val prevIdx = (i - 1).coerceAtLeast(0)
                    val nextIdx = (i + 1).coerceAtMost(currentCount - 1)
                    val smoothedProb =
                        0.25f * speechFrameProbs[prevIdx] +
                            0.50f * speechFrameProbs[i] +
                            0.25f * speechFrameProbs[nextIdx]
                    val smoothedRms =
                        0.25f * speechFrameRms[prevIdx] +
                            0.50f * speechFrameRms[i] +
                            0.25f * speechFrameRms[nextIdx]
                    val normRms = (smoothedRms / maxSegRms).coerceIn(0f, 1f)
                    val score = smoothedProb + 0.30f * normRms
                    if (score < bestScore) {
                        bestScore = score
                        bestIdx = i
                    }
                }
            } else {
                var bestProb = Float.POSITIVE_INFINITY
                var bestRms = Float.POSITIVE_INFINITY
                for (i in searchStart until currentCount) {
                    val p = speechFrameProbs[i]
                    val r = speechFrameRms[i]
                    if (p < bestProb - 1e-4f || (kotlin.math.abs(p - bestProb) <= 1e-4f && r < bestRms)) {
                        bestProb = p
                        bestRms = r
                        bestIdx = i
                    }
                }
            }
            val splitExclusive = (bestIdx + 1).coerceIn(minSpeechFrames, currentCount)
            val quality = evaluateSegmentQuality(splitExclusive, effectiveEnd, minSpeechFrames, useStrictFilter)
            if (quality.accepted) {
                if (autoVad) recordEmittedSegment(splitExclusive, isHardSplit = true)
                events.add(
                    SegmenterEvent.FinalSegment(
                        samples = flattenFrames(0, splitExclusive),
                        reason = "hard_split",
                        speechConfidence = quality.confidence,
                        snrDb = quality.snrDb
                    )
                )
            }
            keepSuffixAsNextUtterance(splitExclusive)
            trailingSilenceFrames = 0
            microDipFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 4. Periodic interim preview snapshot (allows fast ASR <600ms cadence or load throttling)
        val cooldownOverride = dynamicInterimCooldownMs
        if (cfg.enableInterim && cooldownOverride >= 0) {
            val effInterimIntervalMs = when {
                cooldownOverride > 0 -> cooldownOverride
                autoVad -> max(cfg.interimIntervalMs, 950)
                else -> cfg.interimIntervalMs
            }
            val interimIntervalFrames = if (effInterimIntervalMs == cfg.interimIntervalMs) {
                cachedInterimIntervalFrames
            } else {
                max(1, (effInterimIntervalMs / frameMs).toInt())
            }
            val effMinInterimFrames = if (cooldownOverride in 1..600) {
                min(cachedMinInterimFrames, max(1, (cooldownOverride / frameMs).toInt()))
            } else {
                cachedMinInterimFrames
            }
            val suppressTailFrames = when {
                cooldownOverride in 1..550 -> max(1, (300.0 / frameMs).toInt())
                autoVad -> autoInterimSuppressTailFrames
                else -> manualInterimSuppressTailFrames
            }
            if (
                currentCount >= effMinInterimFrames &&
                framesSinceLastInterim >= interimIntervalFrames &&
                (hardSplitFrames - currentCount) > suppressTailFrames
            ) {
                val quality = evaluateSegmentQuality(currentCount, effectiveEnd, minSpeechFrames, useStrictFilter)
                framesSinceLastInterim = 0
                if (quality.accepted) {
                    events.add(SegmenterEvent.InterimSnapshot(flattenFrames(0, currentCount), prob))
                }
            }
        }
    }

    fun flush(): SegmenterEvent.FinalSegment? {
        val cfg = config
        val minSpeechFrames = max(1, (cfg.minSpeechMs / frameMs).toInt())
        val useStrictFilter = cfg.enableStrictVadFilter || cfg.autoVadEnabled
        val result = if (inSpeech && speechFrames.size >= minSpeechFrames) {
            val effEnd = if (cfg.autoVadEnabled) {
                resolveAutoEndThreshold(resolveAutoStartThreshold(acousticAnalyzer.classifyRegime(ambientProbEma, ambientRmsEma)))
            } else {
                cfg.endThreshold
            }
            val quality = evaluateSegmentQuality(speechFrames.size, effEnd, minSpeechFrames, useStrictFilter)
            if (quality.accepted) {
                SegmenterEvent.FinalSegment(
                    samples = flattenFrames(0, speechFrames.size),
                    reason = "flush",
                    speechConfidence = quality.confidence,
                    snrDb = quality.snrDb
                )
            } else {
                null
            }
        } else {
            null
        }
        reset()
        return result
    }

    private fun keepSuffixAsNextUtterance(splitExclusive: Int) {
        if (splitExclusive >= speechFrames.size) {
            clearSpeechBuffers()
            inSpeech = false
            return
        }
        val remainingFrames = ArrayList(speechFrames.subList(splitExclusive, speechFrames.size))
        val remainingProbs = ArrayList(speechFrameProbs.subList(splitExclusive, speechFrameProbs.size))
        val remainingRms = ArrayList(speechFrameRms.subList(splitExclusive, speechFrameRms.size))
        val remainingFlat = ArrayList(speechFrameFlatness.subList(splitExclusive, speechFrameFlatness.size))
        val remainingTonal = ArrayList(speechFrameTonal.subList(splitExclusive, speechFrameTonal.size))
        val remainingSnr = ArrayList(speechFrameSnr.subList(splitExclusive, speechFrameSnr.size))
        val remainingSpeechBand = ArrayList(speechFrameSpeechBand.subList(splitExclusive, speechFrameSpeechBand.size))
        val remainingValid = ArrayList(speechFrameValidSpec.subList(splitExclusive, speechFrameValidSpec.size))
        clearSpeechBuffers()
        speechFrames.addAll(remainingFrames)
        speechFrameProbs.addAll(remainingProbs)
        speechFrameRms.addAll(remainingRms)
        speechFrameFlatness.addAll(remainingFlat)
        speechFrameTonal.addAll(remainingTonal)
        speechFrameSnr.addAll(remainingSnr)
        speechFrameSpeechBand.addAll(remainingSpeechBand)
        speechFrameValidSpec.addAll(remainingValid)
        inSpeech = true
    }

    private fun flattenFrames(fromIdx: Int, toExclusive: Int): FloatArray {
        val frameCount = (toExclusive - fromIdx).coerceAtLeast(0)
        val out = FloatArray(frameCount * frameSamples)
        var dst = 0
        for (i in fromIdx until toExclusive) {
            val f = speechFrames[i]
            System.arraycopy(f, 0, out, dst, f.size)
            dst += f.size
        }
        return out
    }

    private fun clearSpeechBuffers() {
        speechFrames.clear()
        speechFrameProbs.clear()
        speechFrameRms.clear()
        speechFrameFlatness.clear()
        speechFrameTonal.clear()
        speechFrameSnr.clear()
        speechFrameSpeechBand.clear()
        speechFrameValidSpec.clear()
    }
}
