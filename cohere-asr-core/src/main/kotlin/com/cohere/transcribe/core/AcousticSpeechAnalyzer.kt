package com.cohere.transcribe.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Online acoustic environment regime classified from ambient spectral features,
 * SNR dynamics, and Silero posterior statistics (covering CNN studio, Japanese BGM vlog,
 * Vatican reverberant crowd/bells, and AP dynamic press conference Q&A).
 */
enum class AutoVadRegime {
    STUDIO_CLEAN,
    BGM_MUSIC,
    REVERB_CROWD,
    DYNAMIC_NOISY
}

data class FrameAcousticMetrics(
    val rms: Float,
    val zcr: Float,
    val speechBandRatio: Float,
    val spectralFlatness: Float,
    val tonalPeakRatio: Float,
    val highFreqRatio: Float,
    val syllabicModStd: Float,
    val snrDb: Float,
    val isValidSpectrum: Boolean
)

/**
 * Zero-allocation 512-point Hann-windowed radix-2 FFT acoustic feature analyzer with
 * dual-timescale Minimum-Statistics noise floor tracking and Bayesian log-odds fusion.
 *
 * Designed for 32 ms frames @ 16 kHz (512 samples, 31.25 Hz bin spacing):
 * - Rejects broadband applause/crowd/hiss (high Wiener entropy + high >3.8 kHz ratio).
 * - Rejects narrowband bells/chimes/pure tones (high 3-bin tonal peak + flat syllabic envelope).
 * - Suppresses stationary low-SNR BGM and HVAC murmur while boosting quiet off-mic clear speech.
 * - Preserves `isValidSpectrum = false` for synthetic DC or Nyquist square-wave test signals.
 */
class AcousticSpeechAnalyzer(
    private val sampleRate: Int = 16_000,
    private val frameSamples: Int = 512
) {
    private val fftSize = 512
    private val halfBins = fftSize / 2
    private val binHz = sampleRate.toDouble() / fftSize.toDouble()

    // Frequency bin boundaries (computed from sampleRate so unit tests with other rates stay consistent)
    private val acStartBin = 2
    private val speechLowBin = max(acStartBin, (300.0 / binHz).toInt())        // ~9 -> 281 Hz
    private val speechHighBin = min(halfBins - 1, (3400.0 / binHz).toInt())  // ~108 -> 3375 Hz
    private val sfmLowBin = max(acStartBin, (250.0 / binHz).toInt())         // ~8 -> 250 Hz
    private val sfmHighBin = min(halfBins - 1, (6000.0 / binHz).toInt())     // ~192 -> 6000 Hz
    private val highFreqStartBin = max(speechHighBin + 1, (3800.0 / binHz).toInt()) // ~121 -> 3781 Hz

    // Precomputed FFT & Hann window tables
    private val hann = DoubleArray(fftSize) { n ->
        0.5 * (1.0 - cos(2.0 * PI * n / (fftSize - 1)))
    }
    private val bitReverse = IntArray(fftSize)
    private val twiddleCos = DoubleArray(fftSize / 2)
    private val twiddleSin = DoubleArray(fftSize / 2)

    // Preallocated scratch buffers (zero heap allocation per frame)
    private val re = DoubleArray(fftSize)
    private val im = DoubleArray(fftSize)
    private val power = DoubleArray(halfBins + 1)

    // Rolling 16-frame (~512 ms) speech-band log-energy ring for 3-8 Hz syllabic modulation proxy
    private val modRing = FloatArray(MOD_RING_SIZE)
    private var modIdx = 0
    private var modCount = 0

    // Dual-timescale Minimum-Statistics noise floor (4 sub-windows x 25 frames = 3.2 s)
    private val subWinMins = FloatArray(SUB_WIN_COUNT) { INITIAL_NOISE_RMS }
    private var currentSubWinMin = Float.MAX_VALUE
    private var currentSubWinFrames = 0
    private var subWinIdx = 0
    private var hasSeededNoiseFloor = false

    @Volatile var noiseRmsFloor: Float = INITIAL_NOISE_RMS
        private set

    @Volatile var noiseProbFloor: Float = 0.05f
        private set

    @Volatile var ambientFlatnessEma: Float = 0.22f
        private set

    @Volatile var ambientSpeechBandEma: Float = 0.62f
        private set

    @Volatile var peakSpeechRmsEma: Float = 0.06f
        private set

    @Volatile var syllabicRateHz: Float = 4.0f
        private set

    @Volatile var hasRealAcousticStats: Boolean = false
        private set

    init {
        val logN = Integer.numberOfTrailingZeros(fftSize)
        for (i in 0 until fftSize) {
            bitReverse[i] = Integer.reverse(i) ushr (32 - logN)
        }
        for (k in 0 until fftSize / 2) {
            val angle = -2.0 * PI * k / fftSize
            twiddleCos[k] = cos(angle)
            twiddleSin[k] = sin(angle)
        }
    }

    fun reset() {
        modRing.fill(0f)
        modIdx = 0
        modCount = 0
        subWinMins.fill(INITIAL_NOISE_RMS)
        currentSubWinMin = Float.MAX_VALUE
        currentSubWinFrames = 0
        subWinIdx = 0
        hasSeededNoiseFloor = false
        noiseRmsFloor = INITIAL_NOISE_RMS
        noiseProbFloor = 0.05f
        ambientFlatnessEma = 0.22f
        ambientSpeechBandEma = 0.62f
        peakSpeechRmsEma = 0.06f
        syllabicRateHz = 4.0f
        hasRealAcousticStats = false
    }

    fun analyzeFrame(frame: FloatArray, len: Int = frame.size, rms: Float): FrameAcousticMetrics {
        if (len <= 0 || rms < 1e-6f) {
            return FrameAcousticMetrics(
                rms = rms,
                zcr = 0f,
                speechBandRatio = 0f,
                spectralFlatness = 0f,
                tonalPeakRatio = 0f,
                highFreqRatio = 0f,
                syllabicModStd = 0f,
                snrDb = -40f,
                isValidSpectrum = false
            )
        }

        // Zero-crossing rate
        var crossings = 0
        var prev = frame[0]
        for (i in 1 until len) {
            val cur = frame[i]
            if ((cur >= 0f && prev < 0f) || (cur < 0f && prev >= 0f)) crossings++
            prev = cur
        }
        val zcr = if (len > 1) crossings.toFloat() / (len - 1) else 0f

        // Window into FFT buffer (zero-pad if frameSamples < 512)
        val copyLen = min(len, fftSize)
        for (i in 0 until copyLen) {
            re[i] = frame[i].toDouble() * hann[i]
            im[i] = 0.0
        }
        for (i in copyLen until fftSize) {
            re[i] = 0.0
            im[i] = 0.0
        }

        fftInPlace(re, im)

        for (k in 0..halfBins) {
            val rv = re[k]
            val iv = im[k]
            power[k] = rv * rv + iv * iv
        }

        var totalAcPower = 0.0
        var speechPower = 0.0
        var highPower = 0.0
        var sfmLogSum = 0.0
        var sfmLinSum = 0.0
        var sfmCount = 0
        var maxThreeBinPower = 0.0

        val acEndBin = halfBins - 2
        for (k in acStartBin..acEndBin) {
            val p = power[k]
            totalAcPower += p
            if (k in speechLowBin..speechHighBin) speechPower += p
            if (k >= highFreqStartBin) highPower += p
            if (k in sfmLowBin..sfmHighBin) {
                sfmLogSum += ln(p + 1e-12)
                sfmLinSum += p + 1e-12
                sfmCount++
            }
            if (k < acEndBin) {
                val threeBin = power[k - 1] + p + power[k + 1]
                if (threeBin > maxThreeBinPower) maxThreeBinPower = threeBin
            }
        }

        // Guard against synthetic DC constant frames and Nyquist (+A/-A) square-wave test frames
        val minAcExpected = rms.toDouble() * rms.toDouble() * fftSize.toDouble() * copyLen.toDouble() * 0.01
        val isValidSpectrum = totalAcPower > minAcExpected && totalAcPower > 1e-9

        val speechBandRatio: Float
        val highFreqRatio: Float
        val tonalPeakRatio: Float
        val spectralFlatness: Float
        if (isValidSpectrum) {
            speechBandRatio = (speechPower / totalAcPower).toFloat().coerceIn(0f, 1f)
            highFreqRatio = (highPower / totalAcPower).toFloat().coerceIn(0f, 1f)
            tonalPeakRatio = (maxThreeBinPower / totalAcPower).toFloat().coerceIn(0f, 1f)
            spectralFlatness = if (sfmCount > 0 && sfmLinSum > 0.0) {
                val geom = exp(sfmLogSum / sfmCount)
                val arith = sfmLinSum / sfmCount
                (geom / arith).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
            hasRealAcousticStats = true
        } else {
            speechBandRatio = 0f
            highFreqRatio = 0f
            tonalPeakRatio = 0f
            spectralFlatness = 0f
        }

        // Update 16-frame speech-band log-energy modulation ring
        val speechLogE = ln(max(speechPower, 1e-10)).toFloat()
        modRing[modIdx] = speechLogE
        modIdx = (modIdx + 1) % MOD_RING_SIZE
        if (modCount < MOD_RING_SIZE) modCount++

        var syllabicModStd = 0f
        if (modCount >= 6) {
            var sum = 0.0
            for (i in 0 until modCount) sum += modRing[i]
            val mean = sum / modCount
            var varSum = 0.0
            for (i in 0 until modCount) {
                val d = modRing[i] - mean
                varSum += d * d
            }
            syllabicModStd = sqrt(varSum / modCount).toFloat()

            // Count chronological syllabic modulation peaks above mean + 0.35 * std (>= 3-frame / ~96 ms spacing)
            if (isValidSpectrum && modCount >= 10 && syllabicModStd > 0.25f) {
                val threshold = mean + 0.35 * syllabicModStd
                val startChron = if (modCount == MOD_RING_SIZE) modIdx else 0
                var peaks = 0
                var lastPeakPos = -4
                for (k in 1 until modCount - 1) {
                    val prevV = modRing[(startChron + k - 1) % MOD_RING_SIZE]
                    val curV = modRing[(startChron + k) % MOD_RING_SIZE]
                    val nextV = modRing[(startChron + k + 1) % MOD_RING_SIZE]
                    if (curV >= threshold && curV >= prevV && curV > nextV && (k - lastPeakPos) >= 3) {
                        peaks++
                        lastPeakPos = k
                    }
                }
                val windowSec = ((modCount - 2) * frameSamples).toDouble() / sampleRate.toDouble()
                if (windowSec > 0.15 && peaks > 0) {
                    val instRate = (peaks.toDouble() / windowSec).toFloat().coerceIn(1.0f, 9.0f)
                    syllabicRateHz = (0.85f * syllabicRateHz + 0.15f * instRate).coerceIn(1.0f, 9.0f)
                }
            }
        }

        val effFloor = max(noiseRmsFloor, MIN_NOISE_RMS_FLOOR)
        val snrDb = (20.0 * log10((rms.toDouble() + 1e-6) / (effFloor.toDouble() + 1e-6))).toFloat()
            .coerceIn(-40f, 60f)

        return FrameAcousticMetrics(
            rms = rms,
            zcr = zcr,
            speechBandRatio = speechBandRatio,
            spectralFlatness = spectralFlatness,
            tonalPeakRatio = tonalPeakRatio,
            highFreqRatio = highFreqRatio,
            syllabicModStd = syllabicModStd,
            snrDb = snrDb,
            isValidSpectrum = isValidSpectrum
        )
    }

    /**
     * Dual-timescale Minimum-Statistics noise floor update on non-speech / low-posterior frames.
     * Attacks downward quickly when quiet pauses arrive (press conference Q&A), and rises
     * slowly toward the sliding sub-window minimum when continuous BGM or crowd noise enters.
     */
    fun updateAmbientStats(
        metrics: FrameAcousticMetrics,
        rawSileroProb: Float,
        isSpeechActive: Boolean
    ) {
        if (!isSpeechActive) {
            if (metrics.rms > 1e-6f) {
                if (!hasSeededNoiseFloor) {
                    noiseRmsFloor = metrics.rms.coerceIn(MIN_NOISE_RMS_FLOOR, 0.25f)
                    subWinMins.fill(noiseRmsFloor)
                    hasSeededNoiseFloor = true
                }
                if (metrics.rms < currentSubWinMin) currentSubWinMin = metrics.rms
                currentSubWinFrames++
                if (currentSubWinFrames >= SUB_WIN_FRAMES) {
                    subWinMins[subWinIdx] = currentSubWinMin
                    subWinIdx = (subWinIdx + 1) % SUB_WIN_COUNT
                    currentSubWinMin = Float.MAX_VALUE
                    currentSubWinFrames = 0
                }
                var minAcross = currentSubWinMin
                for (m in subWinMins) {
                    if (m < minAcross) minAcross = m
                }
                val targetFloor = minAcross.coerceIn(MIN_NOISE_RMS_FLOOR, 0.25f)
                val alpha = if (metrics.rms < noiseRmsFloor) 0.12f else 0.025f
                noiseRmsFloor = (noiseRmsFloor + alpha * (targetFloor - noiseRmsFloor))
                    .coerceIn(MIN_NOISE_RMS_FLOOR, 0.25f)
            }
            noiseProbFloor = (noiseProbFloor + 0.025f * (rawSileroProb - noiseProbFloor)).coerceIn(0f, 0.6f)
            if (metrics.isValidSpectrum) {
                ambientFlatnessEma += 0.04f * (metrics.spectralFlatness - ambientFlatnessEma)
                ambientSpeechBandEma += 0.04f * (metrics.speechBandRatio - ambientSpeechBandEma)
            }
        } else if (metrics.rms > peakSpeechRmsEma * 0.4f) {
            val alpha = if (metrics.rms > peakSpeechRmsEma) 0.08f else 0.01f
            peakSpeechRmsEma = (peakSpeechRmsEma + alpha * (metrics.rms - peakSpeechRmsEma)).coerceIn(0.01f, 0.9f)
        }
    }

    /**
     * Bayesian log-odds fusion combining Silero VAD v5 posterior with spectral & SNR cues.
     */
    fun fuseSpeechProbability(
        sileroProb: Float,
        metrics: FrameAcousticMetrics,
        autoVadEnabled: Boolean,
        chantMode: Boolean = false
    ): Float {
        if (chantMode) {
            // Only activate static bell / pure-tone suppression once the modulation ring has warmed up,
            // so opening chant frames (where syllabicModStd == 0f) are never falsely attenuated.
            if (modCount >= 8 && metrics.isValidSpectrum && metrics.syllabicModStd < 0.12f && metrics.tonalPeakRatio > 0.55f) {
                return (sileroProb * 0.18f).coerceIn(0f, 1f)
            }
            if (metrics.isValidSpectrum && ((metrics.spectralFlatness > 0.46f && metrics.highFreqRatio > 0.28f) || metrics.spectralFlatness > 0.58f)) {
                return (sileroProb * 0.22f).coerceIn(0f, 1f)
            }
            return sileroProb.coerceIn(0f, 1f)
        }
        if (!autoVadEnabled || !metrics.isValidSpectrum) return sileroProb.coerceIn(0f, 1f)
        val p = sileroProb.coerceIn(0.001f, 0.999f)
        val l0 = ln(p / (1f - p))
        var deltaL = 0f

        // Smooth scale factor so overwhelmingly confident real speech (e.g. >0.88) isn't suppressed aggressively
        val highConfEase = if (sileroProb > 0.88f) {
            ((1f - sileroProb) / 0.12f).coerceIn(0.25f, 1f)
        } else {
            1f
        }

        // 1. Broadband applause / crowd cheering / white noise
        if ((metrics.spectralFlatness > 0.50f && metrics.highFreqRatio > 0.28f) || metrics.spectralFlatness > 0.60f) {
            deltaL -= 1.80f * highConfEase
        }

        // 2. Narrowband bell / chime / pure tone without syllabic modulation
        if (metrics.tonalPeakRatio > 0.66f && metrics.syllabicModStd < 0.38f) {
            deltaL -= 1.80f * highConfEase
        }

        // 3. Stationary low-SNR BGM / room HVAC murmur
        if (
            noiseRmsFloor > 0.009f &&
            metrics.snrDb < 2.5f &&
            metrics.speechBandRatio < 0.56f &&
            metrics.syllabicModStd < 0.34f
        ) {
            deltaL -= 1.35f * highConfEase
        }

        // 3b. Sudden out-of-band / bass-heavy music, rock trailer, or wind rumble (even when SNR is temporarily high)
        if (metrics.speechBandRatio < 0.20f || (metrics.speechBandRatio < 0.36f && metrics.syllabicModStd < 0.38f)) {
            deltaL -= 1.45f * highConfEase
        }

        // 4. Quiet off-mic & gravelly elderly soft speech rescue (AP press conference Q&A, Miyazaki/Kitano interviews)
        if (
            metrics.rms in 0.0035f..0.032f &&
            metrics.snrDb >= 3.5f &&
            metrics.speechBandRatio >= 0.46f &&
            metrics.spectralFlatness <= 0.40f &&
            metrics.tonalPeakRatio < 0.65f &&
            sileroProb >= 0.26f
        ) {
            deltaL += 0.50f
        }

        val fusedLogit = (l0 + deltaL.coerceIn(-2.2f, 0.5f)).coerceIn(-10f, 10f)
        return (1f / (1f + exp(-fusedLogit))).coerceIn(0f, 1f)
    }

    fun classifyRegime(ambientProbEma: Float, ambientRmsEma: Float): AutoVadRegime {
        if (!hasRealAcousticStats) {
            return when {
                ambientProbEma >= 0.18f -> AutoVadRegime.BGM_MUSIC
                ambientProbEma >= 0.09f || ambientRmsEma > 0.015f -> AutoVadRegime.DYNAMIC_NOISY
                else -> AutoVadRegime.STUDIO_CLEAN
            }
        }
        val dynamicRangeDb = 20.0 * log10((peakSpeechRmsEma.toDouble() + 1e-5) / (max(noiseRmsFloor, MIN_NOISE_RMS_FLOOR).toDouble() + 1e-5))
        return when {
            ambientFlatnessEma >= 0.42f && (ambientRmsEma >= 0.008f || ambientProbEma >= 0.10f) -> AutoVadRegime.REVERB_CROWD
            ambientProbEma >= 0.16f || (noiseRmsFloor >= 0.010f && ambientSpeechBandEma < 0.58f) -> AutoVadRegime.BGM_MUSIC
            dynamicRangeDb >= 24.0 && noiseRmsFloor >= 0.0035f -> AutoVadRegime.DYNAMIC_NOISY
            ambientProbEma >= 0.10f || ambientRmsEma >= 0.012f -> AutoVadRegime.DYNAMIC_NOISY
            else -> AutoVadRegime.STUDIO_CLEAN
        }
    }

    private fun fftInPlace(re: DoubleArray, im: DoubleArray) {
        val n = fftSize
        for (i in 0 until n) {
            val j = bitReverse[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val step = n / len
            var start = 0
            while (start < n) {
                var twIdx = 0
                for (k in 0 until half) {
                    val wr = twiddleCos[twIdx]
                    val wi = twiddleSin[twIdx]
                    val even = start + k
                    val odd = even + half
                    val tr = wr * re[odd] - wi * im[odd]
                    val ti = wr * im[odd] + wi * re[odd]
                    re[odd] = re[even] - tr
                    im[odd] = im[even] - ti
                    re[even] += tr
                    im[even] += ti
                    twIdx += step
                }
                start += len
            }
            len = len shl 1
        }
    }

    companion object {
        private const val MOD_RING_SIZE = 16
        private const val SUB_WIN_COUNT = 4
        private const val SUB_WIN_FRAMES = 25
        private const val INITIAL_NOISE_RMS = 0.004f
        private const val MIN_NOISE_RMS_FLOOR = 0.0012f

        /**
         * Pre-ASR segment speech quality gate rejecting applause/crowd bursts, narrowband chimes/bells,
         * and stationary low-SNR BGM segments before they ever reach Cohere ASR.
         */
        fun validateSpeechSegment(
            validSpecFrames: Int,
            meanFlatness: Float,
            meanTonal: Float,
            maxSnrDb: Float,
            peakFusedProb: Float,
            meanActiveFusedProb: Float,
            meanSpeechBand: Float = 1f,
            chantMode: Boolean = false
        ): Boolean {
            if (validSpecFrames < 3) return true
            if (chantMode) {
                if (meanSpeechBand < 0.14f) return false
                if (meanFlatness > 0.56f) return false
                if (meanFlatness > 0.48f && peakFusedProb < 0.86f) return false
                if (meanTonal > 0.85f && peakFusedProb < 0.40f) return false
                return true
            }
            if (meanSpeechBand < 0.20f) return false
            if (meanFlatness > 0.55f && peakFusedProb < 0.84f) return false
            if (meanTonal > 0.66f && peakFusedProb < 0.92f) return false
            if (meanSpeechBand < 0.34f && peakFusedProb < 0.93f) return false
            if (maxSnrDb < 2.2f && meanActiveFusedProb < 0.72f) return false
            return true
        }
    }
}
