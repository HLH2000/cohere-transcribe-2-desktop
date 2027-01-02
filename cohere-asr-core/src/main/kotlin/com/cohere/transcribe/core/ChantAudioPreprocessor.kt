package com.cohere.transcribe.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lightweight DSP preprocessor for sacred chants and church/cathedral recordings:
 * - 1-pole 120 Hz High-Pass Filter to attenuate organ pedal rumble and reverberant bass buildup
 * - Gentle RMS normalization (target ~0.08, gain clamped to [0.5, 3.0])
 * - Pitch-preserving WSOLA time-scale compression (e.g. 1.35x) used strictly as a single retry
 *   when Cohere returns a blank transcript on slow sustained vocal phrases.
 */
object ChantAudioPreprocessor {
    private const val HPF_CUTOFF_HZ = 120.0
    private const val TARGET_RMS = 0.08f
    private const val MIN_GAIN = 0.5f
    private const val MAX_GAIN = 3.0f
    private const val SILENCE_RMS_FLOOR = 1e-5f
    private const val PEAK_LIMIT = 0.95f

    fun preprocessForChant(samples: FloatArray, sampleRate: Int = 16_000): FloatArray {
        if (samples.isEmpty()) return samples
        val rc = 1.0 / (2.0 * PI * HPF_CUTOFF_HZ)
        val dt = 1.0 / max(1, sampleRate).toDouble()
        val alpha = (rc / (rc + dt)).toFloat()

        val filtered = FloatArray(samples.size)
        var prevX = samples[0]
        var prevY = 0f
        filtered[0] = prevX
        var sumSq = (prevX.toDouble() * prevX.toDouble())
        for (i in 1 until samples.size) {
            val x = samples[i]
            val y = alpha * (prevY + x - prevX)
            filtered[i] = y
            prevX = x
            prevY = y
            sumSq += y.toDouble() * y.toDouble()
        }

        val rms = sqrt(sumSq / samples.size).toFloat()
        if (!rms.isFinite() || rms < SILENCE_RMS_FLOOR) {
            return filtered
        }
        val gain = (TARGET_RMS / rms).coerceIn(MIN_GAIN, MAX_GAIN)
        for (i in filtered.indices) {
            filtered[i] = (filtered[i] * gain).coerceIn(-PEAK_LIMIT, PEAK_LIMIT)
        }
        return filtered
    }

    /**
     * Pitch-preserving WSOLA time-scale compression.
     * `rate = 1.35f` compresses audio duration to ~`1 / 1.35` (making drawn-out chants sound
     * closer to natural speech cadence without shifting vocal pitch/formants).
     */
    fun timeCompressWsola(
        samples: FloatArray,
        rate: Float = 1.35f,
        sampleRate: Int = 16_000
    ): FloatArray {
        val winSize = (sampleRate * 0.025).roundToInt().coerceAtLeast(128) // 25 ms = 400 @ 16 kHz
        if (samples.size < winSize * 3 || rate <= 1.02f || !rate.isFinite()) {
            return samples
        }
        val hs = winSize / 2 // 12.5 ms synthesis hop = 200 @ 16 kHz
        val ha = (hs * rate).roundToInt().coerceAtLeast(hs + 1) // ~270 @ 1.35x
        val searchRadius = (sampleRate * 0.004).roundToInt().coerceAtLeast(16) // ±64 samples

        val hann = FloatArray(winSize) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / (winSize - 1))).toFloat()
        }
        val estFrames = ((samples.size - winSize) / ha) + 2
        val outLen = max(winSize, estFrames * hs + winSize)
        val out = FloatArray(outLen)
        val weight = FloatArray(outLen)

        // First frame anchored at index 0
        for (i in 0 until winSize) {
            out[i] = samples[i] * hann[i]
            weight[i] = hann[i]
        }

        var prevInputPos = 0
        var outPos = hs
        var nominalInPos = ha
        var writtenEnd = winSize

        while (nominalInPos + winSize <= samples.size && outPos + winSize <= out.size) {
            val naturalRef = prevInputPos + hs
            val minCand = max(0, nominalInPos - searchRadius)
            val maxCand = min(samples.size - winSize, nominalInPos + searchRadius)

            var bestPos = nominalInPos.coerceIn(minCand, maxCand)
            if (naturalRef + hs <= samples.size) {
                var bestScore = Float.NEGATIVE_INFINITY
                for (cand in minCand..maxCand) {
                    var dot = 0f
                    var normA = 1e-8f
                    var normB = 1e-8f
                    // Check overlap half (`hs` samples) against natural continuation of previous grain
                    var k = 0
                    while (k < hs) {
                        val a = samples[naturalRef + k]
                        val b = samples[cand + k]
                        dot += a * b
                        normA += a * a
                        normB += b * b
                        k += 2
                    }
                    val score = dot / sqrt(normA * normB)
                    if (score > bestScore) {
                        bestScore = score
                        bestPos = cand
                    }
                }
            }

            for (i in 0 until winSize) {
                val w = hann[i]
                out[outPos + i] += samples[bestPos + i] * w
                weight[outPos + i] += w
            }
            writtenEnd = outPos + winSize
            prevInputPos = bestPos
            outPos += hs
            nominalInPos += ha
        }

        val finalLen = writtenEnd.coerceIn(1, out.size)
        val trimmed = FloatArray(finalLen)
        for (i in 0 until finalLen) {
            val w = weight[i]
            val v = if (w > 1e-4f) out[i] / w else out[i]
            trimmed[i] = if (v.isFinite()) v.coerceIn(-PEAK_LIMIT, PEAK_LIMIT) else 0f
        }
        return trimmed
    }
}
