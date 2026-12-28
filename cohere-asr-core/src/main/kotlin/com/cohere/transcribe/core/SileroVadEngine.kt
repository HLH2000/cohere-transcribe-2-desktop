package com.cohere.transcribe.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.abs

/**
 * Neural Voice Activity Detection engine backed by official Silero VAD v5 ONNX (16 kHz, 512-sample frames).
 *
 * Strictly closes every per-frame [OnnxTensor] and [OrtSession.Result] inside `finally` to prevent
 * native memory leaks during hours of continuous YouTube/speaker live subtitling.
 * Uses zero-spin single-threaded execution, reusable direct native buffers, and pure digital-silence
 * bypass to minimize idle CPU consumption.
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
    private val inputDirectBuf: FloatBuffer = ByteBuffer
        .allocateDirect((CONTEXT_SAMPLES + FRAME_SAMPLES) * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val stateDirectBuf: FloatBuffer = ByteBuffer
        .allocateDirect(STATE_SIZE * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val runInputs = HashMap<String, OnnxTensor>(4)
    private val inputShape = longArrayOf(1L, (CONTEXT_SAMPLES + FRAME_SAMPLES).toLong())
    private val stateShape = longArrayOf(2L, 1L, 128L)
    private var consecutiveDigitalSilenceFrames = 0

    @Volatile
    private var closed = false

    init {
        require(modelFile.isFile) { "Silero VAD model not found: ${modelFile.absolutePath}" }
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
            consecutiveDigitalSilenceFrames = 0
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
                    context.fill(0f)
                }
                return 0f
            }
        } else {
            consecutiveDigitalSilenceFrames = 0
        }

        System.arraycopy(context, 0, inputBuf, 0, CONTEXT_SAMPLES)
        System.arraycopy(frame512, offset, inputBuf, CONTEXT_SAMPLES, FRAME_SAMPLES)

        inputDirectBuf.clear()
        inputDirectBuf.put(inputBuf)
        inputDirectBuf.flip()

        stateDirectBuf.clear()
        stateDirectBuf.put(state)
        stateDirectBuf.flip()

        var inputTensor: OnnxTensor? = null
        var stateTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            inputTensor = OnnxTensor.createTensor(env, inputDirectBuf, inputShape)
            stateTensor = OnnxTensor.createTensor(env, stateDirectBuf, stateShape)
            runInputs.clear()
            runInputs[inputName] = inputTensor
            runInputs[stateInName] = stateTensor
            runInputs[srName] = srTensor
            result = session.run(runInputs)
            val probTensor = result.get(0) as OnnxTensor
            val prob = probTensor.floatBuffer.get(0).coerceIn(0f, 1f)

            val newStateTensor = result.get(1) as OnnxTensor
            val stateBuf = newStateTensor.floatBuffer
            stateBuf.rewind()
            stateBuf.get(state, 0, STATE_SIZE)

            System.arraycopy(inputBuf, FRAME_SAMPLES, context, 0, CONTEXT_SAMPLES)
            return prob
        } finally {
            runInputs.clear()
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
        const val DIGITAL_SILENCE_THRESHOLD = 0.0005f
        const val DIGITAL_SILENCE_DRAIN_FRAMES = 8
        private const val STATE_SIZE = 2 * 1 * 128
    }
}
