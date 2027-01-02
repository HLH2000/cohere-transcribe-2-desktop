package com.cohere.transcribe.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lightweight DSP preprocessor for sacred chants and church/cathedral recordings:
 * - 1-pole 120 Hz High-Pass Filter to attenuate organ pedal rumble and reverberant bass buildup
 * - 50 ms sliding-window Soft-Knee Local DRC (noise-gated) to lift quiet distant congregation
 *   responses without clipping close-mic leaders or pumping silence
 * - Pitch-preserving WSOLA time-scale compression (e.g. 1.35x) used strictly as a single retry
 *   when Cohere returns a blank transcript on slow sustained vocal phrases.
 */
object ChantAudioPreprocessor {
    private const val HPF_CUTOFF_HZ = 120.0
    private const val TARGET_RMS = 0.08f
    private const val DRC_NOISE_GATE = 0.003f
    private const val DRC_KNEE_END = 0.008f
    private const val DRC_EXPONENT = 0.65
    private const val DRC_MIN_GAIN = 0.45f
    private const val DRC_MAX_GAIN = 3.5f
    private const val DRC_ATTACK_ALPHA = 0.25f
    private const val DRC_RELEASE_ALPHA = 0.08f
    private const val SILENCE_RMS_FLOOR = 1e-5f
    private const val PEAK_LIMIT = 0.95f

    fun preprocessForChant(samples: FloatArray, sampleRate: Int = 16_000): FloatArray {
        if (samples.isEmpty()) return samples
        val sr = max(1, sampleRate)
        val rc = 1.0 / (2.0 * PI * HPF_CUTOFF_HZ)
        val dt = 1.0 / sr.toDouble()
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

        val overallRms = sqrt(sumSq / samples.size).toFloat()
        if (!overallRms.isFinite() || overallRms < SILENCE_RMS_FLOOR) {
            return filtered
        }

        // 50 ms sliding-window Soft-Knee Local DRC (hop = 25 ms)
        val win = (sr * 0.050).roundToInt().coerceAtLeast(64)
        val hop = (win / 2).coerceAtLeast(32)
        val n = filtered.size
        if (n <= hop) {
            val gain = computeDrcGain(overallRms)
            for (i in 0 until n) {
                filtered[i] = (filtered[i] * gain).coerceIn(-PEAK_LIMIT, PEAK_LIMIT)
            }
            return filtered
        }

        val numBlocks = (n + hop - 1) / hop
        val blockRms = FloatArray(numBlocks)
        var firstNonSilent = -1
        for (b in 0 until numBlocks) {
            val start = b * hop
            val winStart = (start - hop / 2).coerceAtLeast(0)
            val winEnd = (winStart + win).coerceAtMost(n)
            var bSumSq = 0.0
            for (i in winStart until winEnd) {
                val v = filtered[i].toDouble()
                bSumSq += v * v
            }
            val count = (winEnd - winStart).coerceAtLeast(1)
            val r = sqrt(bSumSq / count).toFloat()
            val safeR = if (r.isFinite()) r else 0f
            blockRms[b] = safeR
            if (firstNonSilent == -1 && safeR > DRC_NOISE_GATE) {
                firstNonSilent = b
            }
        }

        var env = if (firstNonSilent >= 0) blockRms[firstNonSilent] else blockRms[0]
        val blockGains = FloatArray(numBlocks)
        for (b in 0 until numBlocks) {
            val r = blockRms[b]
            val emaAlpha = if (r > env) DRC_ATTACK_ALPHA else DRC_RELEASE_ALPHA
            env += emaAlpha * (r - env)
            blockGains[b] = computeDrcGain(env)
        }

        for (i in 0 until n) {
            val pos = (i - hop / 2).toFloat() / hop.toFloat()
            val gain = when {
                pos <= 0f -> blockGains[0]
                pos >= (numBlocks - 1).toFloat() -> blockGains[numBlocks - 1]
                else -> {
                    val idx = pos.toInt()
                    val frac = pos - idx
                    blockGains[idx] + frac * (blockGains[idx + 1] - blockGains[idx])
                }
            }
            val v = filtered[i] * gain
            filtered[i] = if (v.isFinite()) v.coerceIn(-PEAK_LIMIT, PEAK_LIMIT) else 0f
        }
        return filtered
    }

    private fun computeDrcGain(env: Float): Float {
        if (!env.isFinite() || env <= DRC_NOISE_GATE) return 1.0f
        val rawGain = (TARGET_RMS / env).toDouble().pow(DRC_EXPONENT).toFloat()
            .coerceIn(DRC_MIN_GAIN, DRC_MAX_GAIN)
        if (env >= DRC_KNEE_END) return rawGain
        val t = ((env - DRC_NOISE_GATE) / (DRC_KNEE_END - DRC_NOISE_GATE)).coerceIn(0f, 1f)
        return 1.0f + t * (rawGain - 1.0f)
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
