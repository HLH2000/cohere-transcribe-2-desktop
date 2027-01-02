package com.cohere.transcribe.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Streaming neural Voice Activity Detection engine backed by Apache-2.0 FireRedVAD ONNX
 * (`istupakov/firered-vad-onnx`, 2.3 MB) specialized for sacred chants, polyphonic choirs,
 * and heavy cathedral reverberation where Silero VAD v5 drops to 0% recall.
 *
 * NOTE: CMVN is baked into the ONNX graph; do NOT apply external mean/variance normalization.
 * Feeds 512-sample (32 ms @ 16 kHz) mono float32 frames into an incremental 100-frame (1.0 s)
 * Kaldi 80-dim log-mel fbank ring buffer, invoking ONNX Runtime once every 5 calls (160 ms hop)
 * and averaging the trailing 16 output probabilities.
 */
class FireRedVadEngine(modelFile: File) : Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val featuresInputName: String
    private val lengthsInputName: String
    private val outputName: String
    private val lock = Any()

    // Kaldi 80-dim fbank constants (matches SenseVoiceFbankExtractor)
    private val frameLength = 400
    private val frameShift = 160
    private val nFft = 512
    private val numFftBins = nFft / 2
    private val numMelBins = 80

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

    // Streaming PCM tail & circular 100-frame x 80-dim fbank ring
    private val pcmTail = FloatArray(frameLength + FRAME_SAMPLES * 2)
    private var pcmTailLen = 0

    private val fbankRing = FloatArray(RING_FRAMES * numMelBins)
    private var fbankWriteIdx = 0
    private var fbankCount = 0

    private val featuresDirectBuf: FloatBuffer = ByteBuffer
        .allocateDirect(RING_FRAMES * numMelBins * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val lengthsDirectBuf: LongBuffer = ByteBuffer
        .allocateDirect(8)
        .order(ByteOrder.nativeOrder())
        .asLongBuffer()
    private val runInputs = HashMap<String, OnnxTensor>(4)
    private val lengthsShape = longArrayOf(1L)

    private var framesSinceInfer = 0
    private var hasInferredOnce = false
    private var lastProb = 0f
    private var consecutiveDigitalSilenceFrames = 0

    @Volatile
    private var closed = false

    init {
        require(modelFile.isFile) { "FireRedVAD model not found: ${modelFile.absolutePath}" }
        val opts = OrtSession.SessionOptions()
        try {
            opts.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            opts.setIntraOpNumThreads(1)
            opts.setInterOpNumThreads(1)
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setMemoryPatternOptimization(true)
            opts.setCPUArenaAllocator(true)
            opts.addConfigEntry("session.intra_op.allow_spinning", "0")
            opts.addConfigEntry("session.set_denormal_as_zero", "1")
            session = env.createSession(modelFile.absolutePath, opts)
        } finally {
            runCatching { opts.close() }
        }

        val inputNames = session.inputNames.toList()
        featuresInputName = inputNames.firstOrNull {
            it.contains("feature", ignoreCase = true) || it.contains("feat", ignoreCase = true)
        } ?: inputNames[0]
        lengthsInputName = inputNames.firstOrNull {
            it.contains("length", ignoreCase = true) || it.contains("len", ignoreCase = true)
        } ?: inputNames.getOrElse(1) { inputNames[0] }

        val outputNames = session.outputNames.toList()
        outputName = outputNames.firstOrNull {
            it.contains("prob", ignoreCase = true)
        } ?: outputNames[0]

        val bank = SenseVoiceFbankExtractor.buildKaldiMelBank(
            numBins = numMelBins,
            nFft = nFft,
            sampleRate = SAMPLE_RATE,
            lowFreq = 20.0,
            highFreq = 8000.0
        )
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

    fun reset() {
        synchronized(lock) {
            pcmTailLen = 0
            fbankWriteIdx = 0
            fbankCount = 0
            framesSinceInfer = 0
            hasInferredOnce = false
            lastProb = 0f
            consecutiveDigitalSilenceFrames = 0
            fbankRing.fill(0f)
        }
    }

    /**
     * Evaluates a 512-sample (32 ms @ 16 kHz) mono float32 frame and returns smoothed chant/speech
     * probability in [0, 1].
     */
    fun predictSpeechProbability(frame512: FloatArray, offset: Int = 0): Float = synchronized(lock) {
        check(!closed) { "FireRedVadEngine has already been closed" }
        require(offset >= 0 && offset + FRAME_SAMPLES <= frame512.size) {
            "Expected at least $FRAME_SAMPLES samples starting at offset $offset (array size=${frame512.size})"
        }

        var maxAbs = 0f
        val end = offset + FRAME_SAMPLES
        for (i in offset until end) {
            val a = abs(frame512[i])
            if (a > maxAbs) maxAbs = a
        }

        if (maxAbs < DIGITAL_SILENCE_THRESHOLD) {
            consecutiveDigitalSilenceFrames++
            if (consecutiveDigitalSilenceFrames > DIGITAL_SILENCE_DRAIN_FRAMES) {
                if (consecutiveDigitalSilenceFrames == DIGITAL_SILENCE_DRAIN_FRAMES + 1) {
                    pcmTailLen = 0
                    fbankWriteIdx = 0
                    fbankCount = 0
                    framesSinceInfer = 0
                    hasInferredOnce = false
                    lastProb = 0f
                    fbankRing.fill(0f)
                }
                return 0f
            }
        } else {
            consecutiveDigitalSilenceFrames = 0
        }

        // Append new 512 samples to PCM tail buffer
        if (pcmTailLen + FRAME_SAMPLES > pcmTail.size) {
            val drop = (pcmTailLen + FRAME_SAMPLES) - pcmTail.size
            val keep = (pcmTailLen - drop).coerceAtLeast(0)
            if (keep > 0) System.arraycopy(pcmTail, drop, pcmTail, 0, keep)
            pcmTailLen = keep
        }
        System.arraycopy(frame512, offset, pcmTail, pcmTailLen, FRAME_SAMPLES)
        pcmTailLen += FRAME_SAMPLES

        // Extract every available 400-sample / 160-shift Kaldi 80-dim log-mel fbank frame
        var consumed = 0
        while (pcmTailLen - consumed >= frameLength) {
            computeFbankFrame(pcmTail, consumed, fbankWriteIdx * numMelBins)
            fbankWriteIdx = (fbankWriteIdx + 1) % RING_FRAMES
            if (fbankCount < RING_FRAMES) fbankCount++
            consumed += frameShift
        }
        if (consumed > 0) {
            val remaining = pcmTailLen - consumed
            if (remaining > 0) {
                System.arraycopy(pcmTail, consumed, pcmTail, 0, remaining)
            }
            pcmTailLen = remaining
        }

        framesSinceInfer++
        if (fbankCount < MIN_INFER_FRAMES) {
            return 0f
        }
        if (hasInferredOnce && framesSinceInfer < INFER_HOP_FRAMES) {
            return lastProb
        }

        framesSinceInfer = 0
        hasInferredOnce = true
        lastProb = runInferenceLocked()
        return lastProb
    }

    private fun runInferenceLocked(): Float {
        val tLen = min(fbankCount, RING_FRAMES)
        val startIdx = (fbankWriteIdx - tLen + RING_FRAMES) % RING_FRAMES
        featuresDirectBuf.clear()
        for (t in 0 until tLen) {
            val slot = (startIdx + t) % RING_FRAMES
            featuresDirectBuf.put(fbankRing, slot * numMelBins, numMelBins)
        }
        featuresDirectBuf.flip()

        lengthsDirectBuf.clear()
        lengthsDirectBuf.put(tLen.toLong())
        lengthsDirectBuf.flip()

        var featuresTensor: OnnxTensor? = null
        var lengthsTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            val featuresShape = longArrayOf(1L, tLen.toLong(), numMelBins.toLong())
            featuresTensor = OnnxTensor.createTensor(env, featuresDirectBuf, featuresShape)
            lengthsTensor = OnnxTensor.createTensor(env, lengthsDirectBuf, lengthsShape)
            runInputs.clear()
            runInputs[featuresInputName] = featuresTensor
            runInputs[lengthsInputName] = lengthsTensor
            result = session.run(runInputs)

            val outTensor = (result.get(outputName).orElse(null) as? OnnxTensor)
                ?: (result.get(0) as OnnxTensor)
            val probBuf = outTensor.floatBuffer
            val outLen = probBuf.remaining()
            if (outLen <= 0) return 0f

            val avgCount = min(TAIL_AVG_FRAMES, outLen)
            val startPos = probBuf.position() + (outLen - avgCount)
            var sum = 0f
            for (i in 0 until avgCount) {
                val v = probBuf.get(startPos + i)
                sum += if (v.isFinite()) v else 0f
            }
            return (sum / avgCount).coerceIn(0f, 1f)
        } finally {
            runInputs.clear()
            runCatching { result?.close() }
            runCatching { lengthsTensor?.close() }
            runCatching { featuresTensor?.close() }
        }
    }

    private fun computeFbankFrame(src: FloatArray, srcOffset: Int, ringOffset: Int) {
        var sum = 0.0
        for (i in 0 until frameLength) {
            val v = src[srcOffset + i] * 32768.0f
            scratchFrame[i] = v
            sum += v
        }
        val mean = (sum / frameLength).toFloat()
        for (i in 0 until frameLength) {
            scratchFrame[i] -= mean
        }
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

        for (b in 0 until numMelBins) {
            val kStart = melStartBin[b]
            val kEnd = melEndBin[b]
            var wIdx = melFlatOffset[b]
            var energy = 0f
            for (k in kStart until kEnd) {
                energy += melFlatWeights[wIdx++] * scratchPower[k]
            }
            fbankRing[ringOffset + b] = ln(max(energy, LOG_FLOOR))
        }
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = nFft
        for (i in 0 until n) {
            val j = bitReverse[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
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

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            runCatching { session.close() }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 512
        const val DIGITAL_SILENCE_THRESHOLD = 0.0005f
        const val DIGITAL_SILENCE_DRAIN_FRAMES = 8
        const val RING_FRAMES = 100
        const val INFER_HOP_FRAMES = 5
        const val TAIL_AVG_FRAMES = 16
        private const val MIN_INFER_FRAMES = 16
        private const val PREEMPHASIS = 0.97f
        private const val LOG_FLOOR = 1.1920929e-7f
    }
}
