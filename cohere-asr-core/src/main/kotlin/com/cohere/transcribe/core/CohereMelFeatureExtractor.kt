package com.cohere.transcribe.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Output of [CohereMelFeatureExtractor]: normalized log-mel spectrogram in [1, 128, numFrames]
 * channel-major layout, matching Cohere Transcribe 2.0's encoder input tensor `mel`.
 */
data class MelFeatures(
    val data: FloatArray,
    val numMels: Int,
    val numFrames: Int,
    val hasSignal: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MelFeatures) return false
        return numMels == other.numMels &&
            numFrames == other.numFrames &&
            hasSignal == other.hasSignal &&
            data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + numMels
        result = 31 * result + numFrames
        result = 31 * result + hasSignal.hashCode()
        return result
    }
}

/**
 * Exact NeMo/librosa 128-bin log-mel feature extractor for Cohere Transcribe 2.0.
 *
 * Mirrors HuggingFace `CohereAsrFeatureExtractor` and sherpa-onnx `OnlineNemoFbank`:
 * - 16 kHz mono float32 audio
 * - Pre-emphasis 0.97 (y[0] = x[0], y[i] = x[i] - 0.97 * x[i-1])
 * - Centered zero-padded STFT (pad = nFft / 2 = 256)
 * - Symmetric Hann window (winLength = 400, centered in nFft = 512 at offset 56)
 * - Hop length = 160 (10 ms)
 * - 128 Slaney-normalized Slaney-scale mel filters covering [0, 8000] Hz
 * - Natural log with guard 2^-24
 * - Double-precision reference-centered per-feature mean & sample-variance normalization
 * - Silence guard matching sherpa-onnx `kCohereSilenceFeatureAbsMax = 1.0f`
 */
class CohereMelFeatureExtractor(
    val sampleRate: Int = 16_000,
    val nFft: Int = 512,
    val winLength: Int = 400,
    val hopLength: Int = 160,
    val numMelBins: Int = 128,
    val preemphasis: Float = 0.97f
) {
    private val numFreqBins = nFft / 2 + 1
    private val padWidth = nFft / 2
    private val winOffset = (nFft - winLength) / 2
    private val logZeroGuard = 1.0 / 16_777_216.0 // 2^-24
    private val normEpsilon = 1e-5

    // Symmetric Hann window (periodic=False), matching torch.hann_window(400, periodic=False)
    private val window = DoubleArray(winLength) { n ->
        0.5 * (1.0 - cos(2.0 * PI * n / (winLength - 1)))
    }

    // Slaney mel filterbank flattened into contiguous sparse arrays for L1-cache-friendly inner loops
    private val melFilters: Array<DoubleArray>
    private val melStartBin = IntArray(numMelBins)
    private val melEndBin = IntArray(numMelBins)
    private val melFlatOffset = IntArray(numMelBins)
    private val melFlatWeights: DoubleArray

    // Precomputed radix-2 Cooley-Tukey tables for nFft = 512
    private val bitReverse = IntArray(nFft)
    private val twiddleCos = DoubleArray(nFft / 2)
    private val twiddleSin = DoubleArray(nFft / 2)

    // Reusable scratch buffers when called single-threaded inside CohereTranscribeEngine
    private val scratchRe = DoubleArray(nFft)
    private val scratchIm = DoubleArray(nFft)
    private val scratchPower = DoubleArray(numFreqBins)
    private var scratchPreemph = FloatArray(0)
    private var scratchLogMel = DoubleArray(0)
    private var scratchOut = FloatArray(0)

    init {
        require(nFft > 0 && (nFft and (nFft - 1)) == 0) { "nFft must be a power of 2" }
        require(winLength <= nFft) { "winLength must be <= nFft" }
        melFilters = buildSlaneyMelFilterbank(
            numMels = numMelBins,
            numFreqs = numFreqBins,
            minFreq = 0.0,
            maxFreq = sampleRate / 2.0
        )
        var totalNonZero = 0
        for (m in 0 until numMelBins) {
            val row = melFilters[m]
            var start = -1
            var end = -1
            for (k in 0 until numFreqBins) {
                if (row[k] > 0.0) {
                    if (start == -1) start = k
                    end = k + 1
                }
            }
            val s = if (start == -1) 0 else start
            val e = if (end == -1) 0 else end
            melStartBin[m] = s
            melEndBin[m] = e
            melFlatOffset[m] = totalNonZero
            totalNonZero += (e - s)
        }
        melFlatWeights = DoubleArray(totalNonZero)
        for (m in 0 until numMelBins) {
            val row = melFilters[m]
            val s = melStartBin[m]
            val e = melEndBin[m]
            var dst = melFlatOffset[m]
            for (k in s until e) {
                melFlatWeights[dst++] = row[k]
            }
        }
        initFftTables()
    }

    private fun initFftTables() {
        val logN = Integer.numberOfTrailingZeros(nFft)
        for (i in 0 until nFft) {
            bitReverse[i] = Integer.reverse(i) ushr (32 - logN)
        }
        for (k in 0 until nFft / 2) {
            val angle = -2.0 * PI * k / nFft
            twiddleCos[k] = cos(angle)
            twiddleSin[k] = sin(angle)
        }
    }

    fun extract(rawAudio: FloatArray): MelFeatures = extractInternal(rawAudio, reuseBuffers = false)

    internal fun extractReusingBuffers(rawAudio: FloatArray): MelFeatures = extractInternal(rawAudio, reuseBuffers = true)

    private fun extractInternal(rawAudio: FloatArray, reuseBuffers: Boolean): MelFeatures {
        val numFrames = rawAudio.size / hopLength
        if (numFrames < 2) {
            return MelFeatures(FloatArray(0), numMelBins, 0, hasSignal = false)
        }

        // Fast raw RMS silence check
        var rawSumSq = 0.0
        for (s in rawAudio) {
            val d = s.toDouble()
            rawSumSq += d * d
        }
        val rawRms = sqrt(rawSumSq / rawAudio.size)
        if (rawRms < RAW_SILENCE_RMS_THRESHOLD) {
            return MelFeatures(FloatArray(numMelBins * numFrames), numMelBins, numFrames, hasSignal = false)
        }

        // Pre-emphasis: y[0] = x[0], y[i] = x[i] - 0.97 * x[i-1]
        val preemph = if (reuseBuffers) {
            if (scratchPreemph.size < rawAudio.size) {
                scratchPreemph = FloatArray(rawAudio.size)
            }
            scratchPreemph
        } else {
            FloatArray(rawAudio.size)
        }
        val audioLen = rawAudio.size
        preemph[0] = rawAudio[0]
        if (preemphasis != 0f) {
            val pe = preemphasis
            for (i in 1 until audioLen) {
                preemph[i] = rawAudio[i] - pe * rawAudio[i - 1]
            }
        } else {
            System.arraycopy(rawAudio, 0, preemph, 0, audioLen)
        }

        // Channel-major [numMelBins, numFrames] in double precision prior to final cast
        val melSize = numMelBins * numFrames
        val logMel = if (reuseBuffers) {
            if (scratchLogMel.size < melSize) {
                scratchLogMel = DoubleArray(melSize)
            }
            scratchLogMel
        } else {
            DoubleArray(melSize)
        }
        val re = if (reuseBuffers) scratchRe else DoubleArray(nFft)
        val im = if (reuseBuffers) scratchIm else DoubleArray(nFft)
        val power = if (reuseBuffers) scratchPower else DoubleArray(numFreqBins)
        val winEnd = winOffset + winLength
        val weights = melFlatWeights

        for (t in 0 until numFrames) {
            re.fill(0.0, 0, winOffset)
            re.fill(0.0, winEnd, nFft)
            im.fill(0.0)

            // Centered zero-padded frame starts at (t * hopLength - padWidth).
            // Window sits inside [winOffset, winOffset + winLength).
            val baseSrc = t * hopLength - padWidth + winOffset
            if (baseSrc >= 0 && baseSrc + winLength <= audioLen) {
                for (n in 0 until winLength) {
                    re[winOffset + n] = preemph[baseSrc + n].toDouble() * window[n]
                }
            } else {
                for (n in 0 until winLength) {
                    val srcIdx = baseSrc + n
                    re[winOffset + n] = if (srcIdx in 0 until audioLen) {
                        preemph[srcIdx].toDouble() * window[n]
                    } else {
                        0.0
                    }
                }
            }

            fftInPlace(re, im)

            for (k in 0 until numFreqBins) {
                val r = re[k]
                val imag = im[k]
                power[k] = r * r + imag * imag
            }

            for (m in 0 until numMelBins) {
                val kStart = melStartBin[m]
                val kEnd = melEndBin[m]
                var wIdx = melFlatOffset[m]
                var energy = 0.0
                for (k in kStart until kEnd) {
                    energy += weights[wIdx++] * power[k]
                }
                logMel[m * numFrames + t] = ln(energy + logZeroGuard)
            }
        }

        // Reference-centered per-feature mean and sample-variance normalization in Double
        // prevents catastrophic cancellation on constant log-floor mel bins.
        val out = if (reuseBuffers) {
            if (scratchOut.size < melSize) {
                scratchOut = FloatArray(melSize)
            }
            scratchOut
        } else {
            FloatArray(melSize)
        }
        var absMax = 0f
        val denom = (numFrames - 1).toDouble()

        for (m in 0 until numMelBins) {
            val rowOffset = m * numFrames
            val f0 = logMel[rowOffset]
            var deltaSum = 0.0
            for (t in 0 until numFrames) {
                deltaSum += logMel[rowOffset + t] - f0
            }
            val mean = f0 + deltaSum / numFrames

            var varSum = 0.0
            for (t in 0 until numFrames) {
                val diff = logMel[rowOffset + t] - mean
                varSum += diff * diff
            }
            val invStd = 1.0 / (sqrt(varSum / denom) + normEpsilon)

            for (t in 0 until numFrames) {
                val v = ((logMel[rowOffset + t] - mean) * invStd).toFloat()
                out[rowOffset + t] = v
                val a = abs(v)
                if (a > absMax) absMax = a
            }
        }

        val hasSignal = absMax > SILENCE_FEATURE_ABS_MAX
        return MelFeatures(out, numMelBins, numFrames, hasSignal = hasSignal)
    }

    private fun fftInPlace(re: DoubleArray, im: DoubleArray) {
        val n = nFft
        for (i in 0 until n) {
            val j = bitReverse[i]
            if (j > i) {
                val tmpR = re[i]
                re[i] = re[j]
                re[j] = tmpR
                val tmpI = im[i]
                im[i] = im[j]
                im[j] = tmpI
            }
        }

        var len = 2
        while (len <= n) {
            val halfLen = len ushr 1
            val step = n / len
            var i = 0
            while (i < n) {
                var twIdx = 0
                for (j in 0 until halfLen) {
                    val wr = twiddleCos[twIdx]
                    val wi = twiddleSin[twIdx]
                    val u = i + j
                    val v = u + halfLen
                    val tr = re[v] * wr - im[v] * wi
                    val ti = re[v] * wi + im[v] * wr
                    re[v] = re[u] - tr
                    im[v] = im[u] - ti
                    re[u] += tr
                    im[u] += ti
                    twIdx += step
                }
                i += len
            }
            len = len shl 1
        }
    }

    companion object {
        const val SILENCE_FEATURE_ABS_MAX = 1.0f
        const val RAW_SILENCE_RMS_THRESHOLD = 1e-4

        private const val MIN_LOG_HZ = 1000.0
        private const val F_SP = 200.0 / 3.0
        private const val MIN_LOG_MEL = 15.0 // MIN_LOG_HZ / F_SP
        private val LOG_STEP = ln(6.4) / 27.0

        private fun hzToMelSlaney(freq: Double): Double {
            return if (freq >= MIN_LOG_HZ) {
                MIN_LOG_MEL + ln(freq / MIN_LOG_HZ) / LOG_STEP
            } else {
                freq / F_SP
            }
        }

        private fun melToHzSlaney(mel: Double): Double {
            return if (mel >= MIN_LOG_MEL) {
                MIN_LOG_HZ * exp((mel - MIN_LOG_MEL) * LOG_STEP)
            } else {
                mel * F_SP
            }
        }

        internal fun buildSlaneyMelFilterbank(
            numMels: Int,
            numFreqs: Int,
            minFreq: Double,
            maxFreq: Double
        ): Array<DoubleArray> {
            val melMin = hzToMelSlaney(minFreq)
            val melMax = hzToMelSlaney(maxFreq)
            val numPoints = numMels + 2
            val filterFreqs = DoubleArray(numPoints) { i ->
                val mel = melMin + (melMax - melMin) * i / (numPoints - 1)
                melToHzSlaney(mel)
            }
            val fftFreqs = DoubleArray(numFreqs) { k ->
                maxFreq * k / (numFreqs - 1)
            }

            return Array(numMels) { m ->
                val fLeft = filterFreqs[m]
                val fCenter = filterFreqs[m + 1]
                val fRight = filterFreqs[m + 2]
                val downSlopeDenom = fCenter - fLeft
                val upSlopeDenom = fRight - fCenter
                val enorm = 2.0 / (fRight - fLeft)

                DoubleArray(numFreqs) { k ->
                    val f = fftFreqs[k]
                    val lower = (f - fLeft) / downSlopeDenom
                    val upper = (fRight - f) / upSlopeDenom
                    max(0.0, min(lower, upper)) * enorm
                }
            }
        }
    }
}
