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
    val enableStrictVadFilter: Boolean = false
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
        val reason: String
    ) : SegmenterEvent() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is FinalSegment) return false
            return reason == other.reason && samples.contentEquals(other.samples)
        }

        override fun hashCode(): Int {
            return 31 * samples.contentHashCode() + reason.hashCode()
        }
    }
}

/**
 * Low-latency streaming speech segmenter built for 512-sample (32 ms @ 16 kHz) VAD frames.
 *
 * Designed for YouTube/speaker live subtitles and continuous conversation:
 * - Pre-roll ring buffer prevents clipping initial syllables.
 * - Dual-threshold hysteresis rejects brief noise spikes.
 * - Pause endpointing commits promptly after short silences (default 380 ms) with an active-speech check.
 * - Soft-split breaks at natural micro-pauses (~128 ms dip) after ~2.8 s of continuous speech.
 * - Hard-split breaks at the smoothed 3-frame probability + RMS valley in the trailing 1.6 s window
 *   at ~4.8 s and preserves suffix frames as the start of the next utterance (zero dropped speech!).
 * - Optional periodic interim snapshots (disabled by default to eliminate sentence rewriting flicker).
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

    private val preRollFrames = ArrayDeque<FloatArray>()
    private val speechFrames = ArrayList<FloatArray>(256)
    private val speechFrameProbs = ArrayList<Float>(256)
    private val speechFrameRms = ArrayList<Float>(256)

    private var inSpeech = false
    private var consecutiveStartFrames = 0
    private var trailingSilenceFrames = 0
    private var framesSinceLastInterim = 0

    var lastSpeechProb: Float = 0f
        private set

    val isSpeaking: Boolean
        get() = inSpeech

    fun reset() {
        pendingLen = 0
        preRollFrames.clear()
        clearSpeechBuffers()
        inSpeech = false
        consecutiveStartFrames = 0
        trailingSilenceFrames = 0
        framesSinceLastInterim = 0
        lastSpeechProb = 0f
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
        val frameMs = frameSamples * 1000.0 / sampleRate
        val prob = speechProbProvider(frame).coerceIn(0f, 1f)
        lastSpeechProb = prob
        val rms = EnergyVadDetector.computeRms(frame, frameSamples)

        val maxPreRollFrames = max(1, (cfg.preRollMs / frameMs).toInt())
        val hangoverFrames = max(1, (cfg.hangoverSilenceMs / frameMs).toInt())
        val minSpeechFrames = max(1, (cfg.minSpeechMs / frameMs).toInt())
        val softSplitFrames = max(minSpeechFrames + 1, (cfg.softSplitMs / frameMs).toInt())
        val hardSplitFrames = max(softSplitFrames + 1, (cfg.hardSplitMs / frameMs).toInt())
        val interimIntervalFrames = max(1, (cfg.interimIntervalMs / frameMs).toInt())
        val minInterimFrames = max(1, (cfg.minInterimMs / frameMs).toInt())
        val interimSuppressTailFrames = max(1, (450.0 / frameMs).toInt())
        val softDipFrames = max(1, (96.0 / frameMs).toInt())
        val tailKeepFrames = max(1, (64.0 / frameMs).toInt())
        val hardSearchFrames = max(1, (1_200.0 / frameMs).toInt())

        val copyFrame = frame.copyOf()

        if (!inSpeech) {
            if (prob >= cfg.startThreshold) {
                consecutiveStartFrames++
                if (preRollFrames.size >= maxPreRollFrames) {
                    preRollFrames.removeFirst()
                }
                preRollFrames.addLast(copyFrame)

                if (consecutiveStartFrames >= max(1, cfg.minSpeechStartFrames)) {
                    inSpeech = true
                    trailingSilenceFrames = 0
                    framesSinceLastInterim = 0
                    clearSpeechBuffers()
                    for (pre in preRollFrames) {
                        speechFrames.add(pre)
                        speechFrameProbs.add(prob)
                        speechFrameRms.add(EnergyVadDetector.computeRms(pre, pre.size))
                    }
                    preRollFrames.clear()
                    consecutiveStartFrames = 0
                }
            } else {
                consecutiveStartFrames = 0
                if (preRollFrames.size >= maxPreRollFrames) {
                    preRollFrames.removeFirst()
                }
                preRollFrames.addLast(copyFrame)
            }
            return
        }

        // Currently in speech
        speechFrames.add(copyFrame)
        speechFrameProbs.add(prob)
        speechFrameRms.add(rms)
        framesSinceLastInterim++

        if (prob >= cfg.endThreshold) {
            trailingSilenceFrames = 0
        } else {
            trailingSilenceFrames++
        }

        val currentCount = speechFrames.size

        // 1. Natural pause endpointing (optional active-speech quality filter)
        if (trailingSilenceFrames >= hangoverFrames) {
            val dropTail = (trailingSilenceFrames - tailKeepFrames).coerceAtLeast(0)
            val endExclusive = (currentCount - dropTail).coerceAtLeast(0)
            val emit = if (cfg.enableStrictVadFilter) {
                val minActiveFrames = max(3, minSpeechFrames / 2)
                var activeFrames = 0
                for (i in 0 until endExclusive) {
                    if (speechFrameProbs[i] >= cfg.endThreshold) {
                        activeFrames++
                        if (activeFrames >= minActiveFrames) break
                    }
                }
                endExclusive >= minSpeechFrames && activeFrames >= minActiveFrames
            } else {
                endExclusive >= minSpeechFrames
            }
            if (emit) {
                events.add(SegmenterEvent.FinalSegment(flattenFrames(0, endExclusive), "pause"))
            }
            inSpeech = false
            trailingSilenceFrames = 0
            framesSinceLastInterim = 0
            clearSpeechBuffers()
            return
        }

        // 2. Soft-split on brief dip once speech exceeds softSplitMs (~2.2 s)
        if (currentCount >= softSplitFrames && trailingSilenceFrames >= softDipFrames) {
            val dropTail = (trailingSilenceFrames - tailKeepFrames / 2).coerceAtLeast(0)
            val endExclusive = (currentCount - dropTail).coerceAtLeast(minSpeechFrames)
            events.add(SegmenterEvent.FinalSegment(flattenFrames(0, endExclusive), "soft_split"))
            keepSuffixAsNextUtterance(endExclusive)
            trailingSilenceFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 3. Hard-split within trailing 1.2 s window (smoothed valley if strict VAD filter enabled)
        if (currentCount >= hardSplitFrames) {
            val searchStart = (currentCount - hardSearchFrames).coerceAtLeast(minSpeechFrames)
            var bestIdx = currentCount - 1
            if (cfg.enableStrictVadFilter) {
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
                    val score = smoothedProb + 0.30f * min(1f, smoothedRms * 8f)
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
            events.add(SegmenterEvent.FinalSegment(flattenFrames(0, splitExclusive), "hard_split"))
            keepSuffixAsNextUtterance(splitExclusive)
            trailingSilenceFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 4. Periodic interim preview snapshot (suppressed right before hard_split so final never stalls)
        if (
            cfg.enableInterim &&
            currentCount >= minInterimFrames &&
            framesSinceLastInterim >= interimIntervalFrames &&
            (hardSplitFrames - currentCount) > interimSuppressTailFrames
        ) {
            framesSinceLastInterim = 0
            events.add(SegmenterEvent.InterimSnapshot(flattenFrames(0, currentCount), prob))
        }
    }

    fun flush(): SegmenterEvent.FinalSegment? {
        val frameMs = frameSamples * 1000.0 / sampleRate
        val minSpeechFrames = max(1, (config.minSpeechMs / frameMs).toInt())
        val result = if (inSpeech && speechFrames.size >= minSpeechFrames) {
            SegmenterEvent.FinalSegment(flattenFrames(0, speechFrames.size), "flush")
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
        clearSpeechBuffers()
        speechFrames.addAll(remainingFrames)
        speechFrameProbs.addAll(remainingProbs)
        speechFrameRms.addAll(remainingRms)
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
    }
}
