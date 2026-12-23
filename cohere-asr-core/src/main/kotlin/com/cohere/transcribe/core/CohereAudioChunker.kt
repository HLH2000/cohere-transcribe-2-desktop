package com.cohere.transcribe.core

import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Energy-based audio chunker mirroring HuggingFace CohereAsrFeatureExtractor._split_audio_chunks_energy.
 * Audio longer than (maxAudioClipS - overlapChunkSecond) = 30s is split at the quietest 100ms window
 * within the 5s search interval before the 35s boundary.
 */
object CohereAudioChunker {
    const val DEFAULT_SAMPLE_RATE = 16_000
    const val DEFAULT_MAX_AUDIO_CLIP_S = 35.0
    const val DEFAULT_OVERLAP_CHUNK_S = 5.0
    const val DEFAULT_MIN_ENERGY_WINDOW_SAMPLES = 1_600

    fun splitIntoChunks(
        waveform: FloatArray,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        maxAudioClipS: Double = DEFAULT_MAX_AUDIO_CLIP_S,
        overlapChunkSecond: Double = DEFAULT_OVERLAP_CHUNK_S,
        minEnergyWindowSamples: Int = DEFAULT_MIN_ENERGY_WINDOW_SAMPLES
    ): List<FloatArray> {
        if (waveform.isEmpty()) return emptyList()
        val fastPathThresholdSamples =
            ((maxAudioClipS - overlapChunkSecond).coerceAtLeast(0.0) * sampleRate).roundToInt()
        if (waveform.size <= fastPathThresholdSamples) {
            return listOf(waveform)
        }

        val chunkSize = (maxAudioClipS * sampleRate).roundToInt().coerceAtLeast(1)
        val boundaryContextSize = (overlapChunkSecond * sampleRate).roundToInt().coerceAtLeast(1)
        val totalSamples = waveform.size

        val chunks = ArrayList<FloatArray>()
        var idx = 0
        while (idx < totalSamples) {
            if (idx + chunkSize >= totalSamples) {
                chunks.add(waveform.copyOfRange(idx, totalSamples))
                break
            }

            val searchStart = (idx + chunkSize - boundaryContextSize).coerceAtLeast(idx)
            val searchEnd = min(idx + chunkSize, totalSamples)
            val rawSplit = if (searchEnd <= searchStart) {
                idx + chunkSize
            } else {
                findSplitPointEnergy(waveform, searchStart, searchEnd, minEnergyWindowSamples)
            }
            val splitPoint = rawSplit.coerceIn(idx + 1, totalSamples)
            chunks.add(waveform.copyOfRange(idx, splitPoint))
            idx = splitPoint
        }
        return chunks
    }

    private fun findSplitPointEnergy(
        waveform: FloatArray,
        startIdx: Int,
        endIdx: Int,
        minEnergyWindowSamples: Int
    ): Int {
        val segmentLen = endIdx - startIdx
        if (segmentLen <= minEnergyWindowSamples || minEnergyWindowSamples <= 0) {
            return (startIdx + endIdx) / 2
        }

        var minEnergy = Double.POSITIVE_INFINITY
        var quietestIdx = startIdx
        val upper = segmentLen - minEnergyWindowSamples
        var i = 0
        while (i < upper) {
            var sumSq = 0.0
            val base = startIdx + i
            for (j in 0 until minEnergyWindowSamples) {
                val v = waveform[base + j].toDouble()
                sumSq += v * v
            }
            val rms = sqrt(sumSq / minEnergyWindowSamples)
            if (rms < minEnergy) {
                minEnergy = rms
                quietestIdx = base
            }
            i += minEnergyWindowSamples
        }
        return quietestIdx
    }
}

/**
 * Stateful frame-level adaptive-noise-floor RMS Voice Activity Detector with dual-threshold hysteresis.
 * Serves as an automatic fallback when neural Silero VAD v5 is unavailable.
 */
class EnergyVadDetector(
    private val sampleRate: Int = 16_000,
    private val speechThresholdRms: Float = 0.018f,
    private val hangoverSilenceMs: Int = 600,
    private val minSpeechMs: Int = 320,
    private val maxSegmentMs: Int = 7_000,
    private val preRollMs: Int = 300
) {
    private val preRollSamples = sampleRate * preRollMs / 1000
    private val minSpeechSamples = sampleRate * minSpeechMs / 1000
    private val maxSegmentSamples = sampleRate * maxSegmentMs / 1000
    private val hangoverSamples = sampleRate * hangoverSilenceMs / 1000

    private var inSpeech = false
    private var trailingSilenceSamples = 0
    private var segmentBuffer = FloatArray(maxSegmentSamples + sampleRate)
    private var segmentLength = 0
    private var preRollRing = FloatArray(preRollSamples.coerceAtLeast(1))
    private var preRollPos = 0
    private var preRollCount = 0

    // Adaptive ambient noise floor tracker (prevents locking into permanent speech under constant noise)
    private var noiseFloorRms = speechThresholdRms * 0.35f
    private var highEnergyFrames = 0

    fun reset() {
        inSpeech = false
        trailingSilenceSamples = 0
        segmentLength = 0
        preRollPos = 0
        preRollCount = 0
        noiseFloorRms = speechThresholdRms * 0.35f
        highEnergyFrames = 0
    }

    /**
     * Maps a frame's RMS relative to the adaptive ambient noise floor into a pseudo-probability [0, 1]
     * so [LiveSpeechSegmenter] can seamlessly use this detector as a fallback for Silero VAD.
     */
    fun adaptiveSpeechProbability(frame: FloatArray, length: Int = frame.size): Float {
        if (length <= 0) return 0f
        val rms = computeRms(frame, length)
        val startThresh = maxOf(speechThresholdRms, noiseFloorRms * 2.8f)
        val endThresh = maxOf(speechThresholdRms * 0.55f, noiseFloorRms * 1.6f)

        val prob = when {
            rms >= startThresh * 1.4f -> 0.92f
            rms >= startThresh -> 0.65f + 0.25f * ((rms - startThresh) / (startThresh * 0.4f).coerceAtLeast(1e-4f))
            rms >= endThresh -> 0.25f + 0.40f * ((rms - endThresh) / (startThresh - endThresh).coerceAtLeast(1e-4f))
            else -> (rms / endThresh.coerceAtLeast(1e-4f)) * 0.20f
        }.coerceIn(0f, 1f)

        updateNoiseFloor(rms, isCandidateSpeech = rms >= startThresh)
        return prob
    }

    private fun updateNoiseFloor(rms: Float, isCandidateSpeech: Boolean) {
        if (!isCandidateSpeech) {
            highEnergyFrames = 0
            // Track quieter background quickly, drift slightly upward when ambient room noise rises
            val alpha = if (rms < noiseFloorRms) 0.15f else 0.05f
            noiseFloorRms = noiseFloorRms * (1f - alpha) + rms * alpha
        } else {
            highEnergyFrames++
            // If elevated constant sound persists without modulation (> ~1.8s), slowly adapt noise floor
            if (highEnergyFrames > 55) {
                noiseFloorRms = noiseFloorRms * 0.96f + rms * 0.04f
            }
        }
        noiseFloorRms = noiseFloorRms.coerceIn(0.002f, 0.25f)
    }

    /**
     * Feeds a mono float32 audio chunk and returns a completed utterance when silence hangover
     * or max segment length is reached.
     */
    fun processChunk(samples: FloatArray, length: Int = samples.size): FloatArray? {
        if (length <= 0) return null
        val rms = computeRms(samples, length)
        val startThresh = maxOf(speechThresholdRms, noiseFloorRms * 2.8f)
        val endThresh = maxOf(speechThresholdRms * 0.55f, noiseFloorRms * 1.6f)

        if (!inSpeech) {
            if (rms >= startThresh) {
                inSpeech = true
                trailingSilenceSamples = 0
                segmentLength = 0
                copyPreRollIntoSegment()
                appendToSegment(samples, length)
                updateNoiseFloor(rms, isCandidateSpeech = true)
            } else {
                appendToPreRoll(samples, length)
                updateNoiseFloor(rms, isCandidateSpeech = false)
            }
            return null
        }

        appendToSegment(samples, length)
        if (rms >= endThresh) {
            trailingSilenceSamples = 0
            updateNoiseFloor(rms, isCandidateSpeech = true)
        } else {
            trailingSilenceSamples += length
            updateNoiseFloor(rms, isCandidateSpeech = false)
        }

        val reachedHangover = trailingSilenceSamples >= hangoverSamples
        val reachedMaxLen = segmentLength >= maxSegmentSamples
        if (reachedHangover || reachedMaxLen) {
            val activeLen = if (reachedHangover) {
                (segmentLength - (trailingSilenceSamples - (sampleRate * 160 / 1000))).coerceAtLeast(0)
            } else {
                segmentLength
            }
            val result = if (activeLen >= minSpeechSamples) {
                segmentBuffer.copyOfRange(0, activeLen)
            } else {
                null
            }
            inSpeech = false
            trailingSilenceSamples = 0
            segmentLength = 0
            preRollPos = 0
            preRollCount = 0
            return result
        }

        return null
    }

    /**
     * Flushes any in-progress speech segment (e.g., when user stops continuous mode).
     */
    fun flush(): FloatArray? {
        val result = if (inSpeech && segmentLength >= minSpeechSamples) {
            segmentBuffer.copyOfRange(0, segmentLength)
        } else {
            null
        }
        reset()
        return result
    }

    private fun appendToPreRoll(samples: FloatArray, length: Int) {
        val cap = preRollRing.size
        for (i in 0 until length) {
            preRollRing[preRollPos] = samples[i]
            preRollPos = (preRollPos + 1) % cap
            if (preRollCount < cap) preRollCount++
        }
    }

    private fun copyPreRollIntoSegment() {
        val cap = preRollRing.size
        val start = if (preRollCount == cap) preRollPos else 0
        for (i in 0 until preRollCount) {
            if (segmentLength < segmentBuffer.size) {
                segmentBuffer[segmentLength++] = preRollRing[(start + i) % cap]
            }
        }
        preRollPos = 0
        preRollCount = 0
    }

    private fun appendToSegment(samples: FloatArray, length: Int) {
        val remaining = segmentBuffer.size - segmentLength
        val toCopy = min(remaining, length)
        if (toCopy > 0) {
            System.arraycopy(samples, 0, segmentBuffer, segmentLength, toCopy)
            segmentLength += toCopy
        }
    }

    companion object {
        fun computeRms(samples: FloatArray, length: Int = samples.size): Float {
            if (length <= 0) return 0f
            var sumSq = 0.0
            for (i in 0 until length) {
                val v = samples[i].toDouble()
                sumSq += v * v
            }
            return sqrt(sumSq / length).toFloat()
        }
    }
}
