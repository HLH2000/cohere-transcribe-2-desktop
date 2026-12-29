package com.cohere.transcribe.core

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Extracted LFR-stacked, CMVN-normalized 560-dim Kaldi fbank features for SenseVoice-Small ONNX.
 */
data class SenseVoiceFeatures(
    val data: FloatArray,
    val numFrames: Int,
    val featureDim: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SenseVoiceFeatures) return false
        return numFrames == other.numFrames &&
            featureDim == other.featureDim &&
            data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + numFrames
        result = 31 * result + featureDim
        return result
    }
}

/**
 * Exact pure-Kotlin Kaldi 80-dim fbank + LFR(7, 6) + CMVN feature extractor matching
 * `csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17`.
 */
class SenseVoiceFbankExtractor(
    private val negMean: FloatArray,
    private val invStddev: FloatArray,
    private val lfrWindowSize: Int = 7,
    private val lfrWindowShift: Int = 6,
    private val normalizeSamples: Int = 0,
    val sampleRate: Int = 16_000,
    private val frameLength: Int = 400,
    private val frameShift: Int = 160,
    private val nFft: Int = 512,
    private val numMelBins: Int = 80
) {
    private val numFftBins = nFft / 2
    private val featureDim = lfrWindowSize * numMelBins

    // Povey window: Hamming/Hann^0.85 matching verified Phase 1 Python extractor
    private val poveyWindow = FloatArray(frameLength) { n ->
        val h = 0.5 - 0.5 * cos(2.0 * PI * n / (frameLength - 1))
        h.pow(0.85).toFloat()
    }

    private val melStartBin = IntArray(numMelBins)
    private val melEndBin = IntArray(numMelBins)
    private val melFlatOffset = IntArray(numMelBins)
    private val melFlatWeights: FloatArray

    private val bitReverse = IntArray(nFft)
    private val twiddleCos = FloatArray(nFft / 2)
    private val twiddleSin = FloatArray(nFft / 2)

    private val scratchFrame = FloatArray(frameLength)
    private val scratchRe = FloatArray(nFft)
    private val scratchIm = FloatArray(nFft)
    private val scratchPower = FloatArray(numFftBins + 1)

    init {
        require(negMean.size == featureDim) {
            "Expected neg_mean len=$featureDim, got ${negMean.size}"
        }
        require(invStddev.size == featureDim) {
            "Expected inv_stddev len=$featureDim, got ${invStddev.size}"
        }
        require(nFft > 0 && (nFft and (nFft - 1)) == 0) { "nFft must be power of 2" }

        val bank = buildKaldiMelBank(numMelBins, nFft, sampleRate, lowFreq = 20.0, highFreq = 8000.0)
        var totalNz = 0
        for (b in 0 until numMelBins) {
            val row = bank[b]
            var s = -1
            var e = -1
            for (k in 0..numFftBins) {
                if (row[k] > 0f) {
                    if (s == -1) s = k
                    e = k + 1
                }
            }
            melStartBin[b] = if (s == -1) 0 else s
            melEndBin[b] = if (e == -1) 0 else e
            melFlatOffset[b] = totalNz
            totalNz += (melEndBin[b] - melStartBin[b])
        }
        melFlatWeights = FloatArray(totalNz)
        for (b in 0 until numMelBins) {
            val row = bank[b]
            var dst = melFlatOffset[b]
            for (k in melStartBin[b] until melEndBin[b]) {
                melFlatWeights[dst++] = row[k]
            }
        }

        val logN = Integer.numberOfTrailingZeros(nFft)
        for (i in 0 until nFft) {
            bitReverse[i] = Integer.reverse(i) ushr (32 - logN)
        }
        for (k in 0 until nFft / 2) {
            val angle = -2.0 * PI * k / nFft
            twiddleCos[k] = cos(angle).toFloat()
            twiddleSin[k] = sin(angle).toFloat()
        }
    }

    /**
     * Extracts LFR + CMVN features from 16 kHz mono float samples normalized in `[-1f, 1f]`.
     */
    fun extract(normalizedAudio: FloatArray): SenseVoiceFeatures {
        val n = normalizedAudio.size
        if (n < frameLength) {
            return SenseVoiceFeatures(FloatArray(0), 0, featureDim)
        }
        val scale = if (normalizeSamples == 0) 32768.0f else 1.0f
        val numFrames = 1 + (n - frameLength) / frameShift
        val mel = FloatArray(numFrames * numMelBins)

        for (t in 0 until numFrames) {
            val base = t * frameShift
            var sum = 0.0
            for (i in 0 until frameLength) {
                val v = normalizedAudio[base + i] * scale
                scratchFrame[i] = v
                sum += v
            }
            val mean = (sum / frameLength).toFloat()
            for (i in 0 until frameLength) {
                scratchFrame[i] -= mean
            }
            // Kaldi per-frame preemphasis with prev[0] = frame[0]
            for (i in frameLength - 1 downTo 1) {
                scratchFrame[i] = scratchFrame[i] - PREEMPHASIS * scratchFrame[i - 1]
            }
            scratchFrame[0] = scratchFrame[0] * (1.0f - PREEMPHASIS)

            scratchRe.fill(0f)
            scratchIm.fill(0f)
            for (i in 0 until frameLength) {
                scratchRe[i] = scratchFrame[i] * poveyWindow[i]
            }
            fftInPlace(scratchRe, scratchIm)

            for (k in 0..numFftBins) {
                val r = scratchRe[k]
                val im = scratchIm[k]
                scratchPower[k] = r * r + im * im
            }

            val rowOut = t * numMelBins
            for (b in 0 until numMelBins) {
                val kStart = melStartBin[b]
                val kEnd = melEndBin[b]
                var wIdx = melFlatOffset[b]
                var energy = 0f
                for (k in kStart until kEnd) {
                    energy += melFlatWeights[wIdx++] * scratchPower[k]
                }
                mel[rowOut + b] = ln(max(energy, LOG_FLOOR))
            }
        }

        // LFR stacking (left pad = (m - 1) / 2 copies of frame 0; clamp right end to last frame)
        val leftPad = (lfrWindowSize - 1) / 2
        val paddedFrames = numFrames + leftPad
        val numLfr = ceil(numFrames.toDouble() / lfrWindowShift.toDouble()).toInt()
        val out = FloatArray(numLfr * featureDim)

        for (i in 0 until numLfr) {
            val startPadded = i * lfrWindowShift
            val outBase = i * featureDim
            for (w in 0 until lfrWindowSize) {
                val paddedIdx = (startPadded + w).coerceAtMost(paddedFrames - 1)
                val srcFrame = (paddedIdx - leftPad).coerceIn(0, numFrames - 1)
                val srcBase = srcFrame * numMelBins
                val dimBase = w * numMelBins
                for (b in 0 until numMelBins) {
                    val d = dimBase + b
                    out[outBase + d] = (mel[srcBase + b] + negMean[d]) * invStddev[d]
                }
            }
        }

        return SenseVoiceFeatures(out, numLfr, featureDim)
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = nFft
        for (i in 0 until n) {
            val j = bitReverse[i]
            if (j > i) {
                val tr = re[i]
                re[i] = re[j]
                re[j] = tr
                val ti = im[i]
                im[i] = im[j]
                im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val halfLen = len ushr 1
            val step = n / len
            var i = 0
            while (i < n) {
                var tw = 0
                for (j in 0 until halfLen) {
                    val wr = twiddleCos[tw]
                    val wi = twiddleSin[tw]
                    val u = i + j
                    val v = u + halfLen
                    val tr = re[v] * wr - im[v] * wi
                    val ti = re[v] * wi + im[v] * wr
                    re[v] = re[u] - tr
                    im[v] = im[u] - ti
                    re[u] += tr
                    im[u] += ti
                    tw += step
                }
                i += len
            }
            len = len shl 1
        }
    }

    companion object {
        private const val PREEMPHASIS = 0.97f
        private const val LOG_FLOOR = 1.1920929e-7f

        private fun hzToMelKaldi(hz: Double): Double = 1127.0 * ln(1.0 + hz / 700.0)

        internal fun buildKaldiMelBank(
            numBins: Int,
            nFft: Int,
            sampleRate: Int,
            lowFreq: Double,
            highFreq: Double
        ): Array<FloatArray> {
            val numFftBins = nFft / 2
            val fftBinWidth = sampleRate.toDouble() / nFft.toDouble()
            val melLow = hzToMelKaldi(lowFreq)
            val melHigh = hzToMelKaldi(highFreq)
            val melDelta = (melHigh - melLow) / (numBins + 1)
            return Array(numBins) { b ->
                val leftMel = melLow + b * melDelta
                val centerMel = melLow + (b + 1) * melDelta
                val rightMel = melLow + (b + 2) * melDelta
                FloatArray(numFftBins + 1) { k ->
                    if (k == numFftBins) return@FloatArray 0f
                    val mel = hzToMelKaldi(fftBinWidth * k)
                    if (mel > leftMel && mel < rightMel) {
                        val w = if (mel <= centerMel) {
                            (mel - leftMel) / (centerMel - leftMel)
                        } else {
                            (rightMel - mel) / (rightMel - centerMel)
                        }
                        w.toFloat()
                    } else {
                        0f
                    }
                }
            }
        }
    }
}
