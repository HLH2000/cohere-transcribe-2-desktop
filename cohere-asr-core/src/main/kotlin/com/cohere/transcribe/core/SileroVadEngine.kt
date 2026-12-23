package com.cohere.transcribe.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Neural Voice Activity Detection engine backed by official Silero VAD v5 ONNX (16 kHz, 512-sample frames).
 *
 * Strictly closes every per-frame [OnnxTensor] and [OrtSession.Result] inside `finally` to prevent
 * native memory leaks during hours of continuous YouTube/speaker live subtitling.
 */
class SileroVadEngine(modelFile: File) : Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val srTensor: OnnxTensor
    private val inputName: String
    private val stateInName: String
    private val srName: String
    private val lock = Any()

    private val context = FloatArray(CONTEXT_SAMPLES)
    private val state = FloatArray(STATE_SIZE)
    private val inputBuf = FloatArray(CONTEXT_SAMPLES + FRAME_SAMPLES)
    private val inputShape = longArrayOf(1L, (CONTEXT_SAMPLES + FRAME_SAMPLES).toLong())
    private val stateShape = longArrayOf(2L, 1L, 128L)

    @Volatile
    private var closed = false

    init {
        require(modelFile.isFile) { "Silero VAD model not found: ${modelFile.absolutePath}" }
        val opts = OrtSession.SessionOptions()
        try {
            opts.setIntraOpNumThreads(1)
            opts.setInterOpNumThreads(1)
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            session = env.createSession(modelFile.absolutePath, opts)
        } finally {
            runCatching { opts.close() }
        }

        val inputNames = session.inputNames.toList()
        inputName = inputNames.firstOrNull { it.contains("input", ignoreCase = true) } ?: inputNames[0]
        stateInName = inputNames.firstOrNull { it.contains("state", ignoreCase = true) } ?: inputNames[1]
        srName = inputNames.firstOrNull { it == "sr" } ?: inputNames[2]

        val srInfo = session.inputInfo[srName]?.info as? TensorInfo
        val srShape = if (srInfo != null && srInfo.shape.isEmpty()) LongArray(0) else longArrayOf(1L)
        srTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(longArrayOf(SAMPLE_RATE.toLong())),
            srShape
        )
    }

    fun reset() {
        synchronized(lock) {
            context.fill(0f)
            state.fill(0f)
        }
    }

    /**
     * Evaluates a 512-sample (32 ms @ 16 kHz) mono float32 frame and returns speech probability in [0, 1].
     */
    fun predictSpeechProbability(frame512: FloatArray, offset: Int = 0): Float = synchronized(lock) {
        check(!closed) { "SileroVadEngine has already been closed" }
        require(offset >= 0 && offset + FRAME_SAMPLES <= frame512.size) {
            "Expected at least $FRAME_SAMPLES samples starting at offset $offset (array size=${frame512.size})"
        }

        System.arraycopy(context, 0, inputBuf, 0, CONTEXT_SAMPLES)
        System.arraycopy(frame512, offset, inputBuf, CONTEXT_SAMPLES, FRAME_SAMPLES)

        var inputTensor: OnnxTensor? = null
        var stateTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(inputBuf), inputShape)
            stateTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(state), stateShape)
            result = session.run(
                mapOf(
                    inputName to inputTensor,
                    stateInName to stateTensor,
                    srName to srTensor
                )
            )
            val probTensor = result.get(0) as OnnxTensor
            val prob = probTensor.floatBuffer.get(0).coerceIn(0f, 1f)

            val newStateTensor = result.get(1) as OnnxTensor
            val stateBuf = newStateTensor.floatBuffer
            stateBuf.rewind()
            stateBuf.get(state, 0, STATE_SIZE)

            System.arraycopy(inputBuf, FRAME_SAMPLES, context, 0, CONTEXT_SAMPLES)
            return prob
        } finally {
            runCatching { result?.close() }
            runCatching { stateTensor?.close() }
            runCatching { inputTensor?.close() }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            runCatching { srTensor.close() }
            runCatching { session.close() }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 512
        const val CONTEXT_SAMPLES = 64
        private const val STATE_SIZE = 2 * 1 * 128
    }
}
