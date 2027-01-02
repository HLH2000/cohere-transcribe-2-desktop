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
import kotlin.math.max
import kotlin.math.min

/**
 * Resolved file paths for a local Cohere Transcribe 2.0 ONNX model directory.
 */
data class ModelPaths(
    val encoderPath: File,
    val decoderPath: File,
    val tokensPath: File,
    val layoutName: String
) {
    fun existsAll(): Boolean = encoderPath.isFile && decoderPath.isFile && tokensPath.isFile

    companion object {
        /**
         * Resolves supported Cohere Transcribe 2.0 ONNX layouts inside [dir]:
         * 1. Official sherpa-onnx Nano INT8 (`cohere-encoder.int8.onnx`, `cohere-decoder.int8.onnx`, `tokens.txt`)
         * 2. hpal007 Full 2B INT8 (`encoder.int8.onnx` + optional `encoder.int8.weights`, `decoder.int8.onnx`, `tokens.txt`)
         * 3. Generic / external-data (`encoder.onnx`, `decoder.onnx`, `tokens.txt`)
         */
        fun resolveFromDirectory(dir: File): ModelPaths? {
            if (!dir.isDirectory) return null
            val tokens = File(dir, "tokens.txt")
            if (!tokens.isFile) return null

            val candidates = listOf(
                Triple("cohere-encoder.int8.onnx", "cohere-decoder.int8.onnx", "sherpa-onnx Nano INT8"),
                Triple("encoder.int8.onnx", "decoder.int8.onnx", "Cohere 2.0 INT8"),
                Triple("cohere-encoder.onnx", "cohere-decoder.onnx", "sherpa-onnx Nano FP32"),
                Triple("encoder.onnx", "decoder.onnx", "Cohere 2.0 ONNX")
            )
            for ((encName, decName, label) in candidates) {
                val enc = File(dir, encName)
                val dec = File(dir, decName)
                if (enc.isFile && dec.isFile) {
                    return ModelPaths(enc, dec, tokens, label)
                }
            }
            return null
        }
    }
}

/**
 * ONNX Runtime session configuration tailored for ARMv9 / Dimensity 9200 or desktop JVM tests.
 */
data class SessionConfig(
    val numThreads: Int = 4,
    val allowSpinning: Boolean = false,
    val providerLabel: String = "CPU",
    val extraSessionOptions: ((OrtSession.SessionOptions) -> Unit)? = null
)

data class ModelMetadataInfo(
    val layoutName: String,
    val encoderInputName: String,
    val crossKOutputName: String,
    val crossVOutputName: String,
    val cacheShape: LongArray,
    val maxSeqLen: Int,
    val vocabSize: Int,
    val providerLabel: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ModelMetadataInfo) return false
        return layoutName == other.layoutName &&
            encoderInputName == other.encoderInputName &&
            crossKOutputName == other.crossKOutputName &&
            crossVOutputName == other.crossVOutputName &&
            cacheShape.contentEquals(other.cacheShape) &&
            maxSeqLen == other.maxSeqLen &&
            vocabSize == other.vocabSize &&
            providerLabel == other.providerLabel
    }

    override fun hashCode(): Int {
        var result = layoutName.hashCode()
        result = 31 * result + encoderInputName.hashCode()
        result = 31 * result + crossKOutputName.hashCode()
        result = 31 * result + crossVOutputName.hashCode()
        result = 31 * result + cacheShape.contentHashCode()
        result = 31 * result + maxSeqLen
        result = 31 * result + vocabSize
        result = 31 * result + providerLabel.hashCode()
        return result
    }
}

data class TranscriptionResult(
    val text: String,
    val audioDurationSec: Double,
    val inferenceTimeMs: Long,
    val rtf: Double,
    val chunkCount: Int,
    val tokenCount: Int,
    val modelInfo: ModelMetadataInfo,
    val featureTimeMs: Long = 0L,
    val encoderTimeMs: Long = 0L,
    val decoderTimeMs: Long = 0L,
    val firstTokenLatencyMs: Long = 0L,
    val avgLogProb: Float = 0f,
    val noSpeechProb: Float = 0f
)

/**
 * Thread-safe on-device inference engine for Cohere Transcribe 2.0 (Nano 450M & Full 2.1B ONNX).
 *
 * Implements the exact encoder -> prefill -> greedy GQA KV-cache decode loop using ONNX Runtime.
 * Every intermediate [OnnxTensor] and [OrtSession.Result] is explicitly closed to prevent
 * native memory leaks on mobile devices.
 */
class CohereTranscribeEngine(
    val modelPaths: ModelPaths,
    sessionConfig: SessionConfig = SessionConfig()
) : Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val encoderSession: OrtSession
    private val decoderSession: OrtSession
    private val tokenizer: CohereTokenizer
    private val featureExtractor = CohereMelFeatureExtractor()
    private val lock = Any()

    @Volatile
    private var closed = false

    val metadata: ModelMetadataInfo

    private val encoderInputName: String
    private val crossKOutName: String
    private val crossVOutName: String

    private val decTokensName: String
    private val decSelfKInName: String
    private val decSelfVInName: String
    private val decCrossKInName: String
    private val decCrossVInName: String
    private val decOffsetInName: String

    private val cacheShape: LongArray
    private val maxSeqLen: Int
    private val zeroCacheBufferSize: Int
    private val zeroCacheDirectBuffer: FloatBuffer
    private var logitsScratch: FloatArray
    private var melDirectBuffer: FloatBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val zeroOffsetDirectBuf: LongBuffer = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asLongBuffer()
    private val singleTokenDirectBuf: LongBuffer = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asLongBuffer()
    private val scalarOffsetDirectBuf: LongBuffer = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asLongBuffer()
    private val singleTokenShape = longArrayOf(1L, 1L)
    private val scalarOffsetShape = LongArray(0)
    private val decInputMap = HashMap<String, OnnxTensor>(8)

    init {
        require(modelPaths.existsAll()) {
            "Missing Cohere model files in ${modelPaths.encoderPath.parent}"
        }
        tokenizer = CohereTokenizer.fromFile(modelPaths.tokensPath)

        var encOpts: OrtSession.SessionOptions? = null
        var decOpts: OrtSession.SessionOptions? = null
        var enc: OrtSession? = null
        var dec: OrtSession? = null
        try {
            encOpts = createSessionOptions(sessionConfig)
            enc = env.createSession(modelPaths.encoderPath.absolutePath, encOpts)

            decOpts = createSessionOptions(sessionConfig)
            dec = env.createSession(modelPaths.decoderPath.absolutePath, decOpts)

            encoderSession = enc
            decoderSession = dec
        } catch (t: Throwable) {
            runCatching { enc?.close() }
            runCatching { dec?.close() }
            throw t
        } finally {
            runCatching { encOpts?.close() }
            runCatching { decOpts?.close() }
        }

        val encInputs = encoderSession.inputNames.toList()
        val encOutputs = encoderSession.outputNames.toList()
        require(encInputs.isNotEmpty()) { "Encoder has no inputs" }
        require(encOutputs.size >= 2) { "Encoder must have >= 2 outputs (cross K/V), got $encOutputs" }
        encoderInputName = encInputs[0]
        crossKOutName = encOutputs.firstOrNull { it.contains("cross_k") } ?: encOutputs[0]
        crossVOutName = encOutputs.firstOrNull { it.contains("cross_v") } ?: encOutputs[1]

        val decInputs = decoderSession.inputNames.toList()
        require(decInputs.size >= 6) {
            "Decoder must have 6 inputs (tokens, self_k, self_v, cross_k, cross_v, offset), got $decInputs"
        }
        decTokensName = decInputs.firstOrNull { it.contains("token") } ?: decInputs[0]
        decSelfKInName = decInputs.firstOrNull { it.contains("self_k") } ?: decInputs[1]
        decSelfVInName = decInputs.firstOrNull { it.contains("self_v") } ?: decInputs[2]
        decCrossKInName = decInputs.firstOrNull { it.contains("cross_k") } ?: decInputs[3]
        decCrossVInName = decInputs.firstOrNull { it.contains("cross_v") } ?: decInputs[4]
        decOffsetInName = decInputs.firstOrNull { it.contains("offset") } ?: decInputs[5]

        val cacheInfo = decoderSession.inputInfo[decSelfKInName]?.info as? TensorInfo
            ?: error("Could not inspect TensorInfo for decoder self K cache input '$decSelfKInName'")
        cacheShape = LongArray(cacheInfo.shape.size) { idx ->
            val dim = cacheInfo.shape[idx]
            if (dim > 0L) dim else 1L
        }
        require(cacheShape.size == 5) {
            "Expected 5D self KV cache shape for Cohere Transcribe 2.0, got ${cacheShape.contentToString()}"
        }
        maxSeqLen = cacheShape[3].toInt()
        val prod = cacheShape.fold(1L) { acc, d -> acc * d }
        require(prod in 1L..Int.MAX_VALUE.toLong()) { "Invalid KV cache buffer size: $prod" }
        zeroCacheBufferSize = prod.toInt()
        zeroCacheDirectBuffer = ByteBuffer
            .allocateDirect(zeroCacheBufferSize * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        logitsScratch = FloatArray(tokenizer.vocabSize.coerceAtLeast(1))

        metadata = ModelMetadataInfo(
            layoutName = modelPaths.layoutName,
            encoderInputName = encoderInputName,
            crossKOutputName = crossKOutName,
            crossVOutputName = crossVOutName,
            cacheShape = cacheShape.clone(),
            maxSeqLen = maxSeqLen,
            vocabSize = tokenizer.vocabSize,
            providerLabel = sessionConfig.providerLabel
        )
    }

    private fun createSessionOptions(config: SessionConfig): OrtSession.SessionOptions {
        return OrtSession.SessionOptions().apply {
            setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            setIntraOpNumThreads(config.numThreads.coerceIn(1, 16))
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setMemoryPatternOptimization(true)
            setCPUArenaAllocator(true)
            addConfigEntry("session.intra_op.allow_spinning", if (config.allowSpinning) "1" else "0")
            addConfigEntry("session.set_denormal_as_zero", "1")
            config.extraSessionOptions?.invoke(this)
        }
    }

    /**
     * Transcribes 16 kHz mono float32 audio samples using Cohere Transcribe 2.0.
     * Supports arbitrary audio length via energy-based chunking and streams partial text.
     */
    fun transcribe(
        audioSamples: FloatArray,
        language: CohereLanguage = CohereLanguage.AUTO,
        mode: TranscriptMode = TranscriptMode.CLEAN,
        onPartialText: ((String) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
        onFirstToken: ((firstTokenLatencyMs: Long) -> Unit)? = null,
        onChunkProgress: ((completedChunks: Int, totalChunks: Int) -> Unit)? = null,
        enableRepetitionGuard: Boolean = false,
        maxTokensCap: Int? = null,
        enableConfidenceGuard: Boolean = true,
        chantMode: Boolean = false
    ): TranscriptionResult = synchronized(lock) {
        check(!closed) { "CohereTranscribeEngine has already been closed" }
        val startNs = System.nanoTime()
        val durationSec = audioSamples.size.toDouble() / featureExtractor.sampleRate

        val chunks = CohereAudioChunker.splitIntoChunks(
            waveform = audioSamples,
            sampleRate = featureExtractor.sampleRate
        )
        if (chunks.isEmpty()) {
            return TranscriptionResult(
                text = "",
                audioDurationSec = durationSec,
                inferenceTimeMs = 0L,
                rtf = 0.0,
                chunkCount = 0,
                tokenCount = 0,
                modelInfo = metadata
            )
        }

        val promptIds = tokenizer.buildV2PromptIds(language, mode)
        val eosId = tokenizer.eosId
        val noSpeechId = tokenizer.noSpeechId
        val chunkTexts = ArrayList<String>(chunks.size)
        var totalTokens = 0
        var featureTimeNs = 0L
        var encoderTimeNs = 0L
        var decoderTimeNs = 0L
        var firstTokenLatencyMs = 0L
        var weightedLogProbSum = 0.0
        var maxNoSpeechProb = 0f

        for ((chunkIdx, chunk) in chunks.withIndex()) {
            if (isCancelled?.invoke() == true) break

            val featStartNs = System.nanoTime()
            val mel = featureExtractor.extractReusingBuffers(chunk)
            featureTimeNs += (System.nanoTime() - featStartNs)
            if (!mel.hasSignal || mel.numFrames < 2) {
                onChunkProgress?.invoke(chunkIdx + 1, chunks.size)
                continue
            }

            val prefix = if (chunkTexts.isEmpty()) "" else chunkTexts.joinToString(" ") + " "
            val chunkMetrics = decodeChunk(
                mel = mel,
                promptIds = promptIds,
                eosId = eosId,
                noSpeechId = noSpeechId,
                transcribeStartNs = startNs,
                captureFirstToken = (firstTokenLatencyMs == 0L),
                onFirstToken = { ttft ->
                    if (firstTokenLatencyMs == 0L) {
                        firstTokenLatencyMs = ttft
                        onFirstToken?.invoke(ttft)
                    }
                },
                onPartialTokens = if (onPartialText != null) {
                    { partialIds ->
                        val partialChunk = tokenizer.decodeIds(partialIds)
                        if (partialChunk.isNotEmpty()) {
                            onPartialText(prefix + partialChunk)
                        }
                    }
                } else {
                    null
                },
                isCancelled = isCancelled,
                enableRepetitionGuard = enableRepetitionGuard,
                maxTokensCap = maxTokensCap,
                enableConfidenceGuard = enableConfidenceGuard,
                chantMode = chantMode
            )

            encoderTimeNs += chunkMetrics.encoderTimeNs
            decoderTimeNs += chunkMetrics.decoderTimeNs
            if (chunkMetrics.noSpeechProb > maxNoSpeechProb) {
                maxNoSpeechProb = chunkMetrics.noSpeechProb
            }
            val tokenCountChunk = chunkMetrics.tokenIds.size
            val rejectedByConfidence = enableConfidenceGuard && shouldRejectChunk(
                tokenCount = tokenCountChunk,
                avgLogProb = chunkMetrics.avgLogProb,
                noSpeechProb = chunkMetrics.noSpeechProb,
                chantMode = chantMode
            )
            if (!rejectedByConfidence && tokenCountChunk > 0) {
                totalTokens += tokenCountChunk
                weightedLogProbSum += chunkMetrics.avgLogProb.toDouble() * tokenCountChunk.toDouble()
                val decoded = tokenizer.decodeIds(chunkMetrics.tokenIds).trim()
                if (decoded.isNotEmpty()) {
                    chunkTexts.add(decoded)
                    onPartialText?.invoke(chunkTexts.joinToString(" "))
                }
            }
            onChunkProgress?.invoke(chunkIdx + 1, chunks.size)
            // Allow cooperative cancellation between chunks
            if (chunkIdx < chunks.lastIndex && isCancelled?.invoke() == true) break
        }

        val elapsedMs = max(1L, (System.nanoTime() - startNs) / 1_000_000L)
        val rtf = if (durationSec > 0.0) (elapsedMs / 1000.0) / durationSec else 0.0
        val featureMs = featureTimeNs / 1_000_000L
        val encoderMs = if (encoderTimeNs > 0L) max(1L, encoderTimeNs / 1_000_000L) else 0L
        val decoderMs = if (decoderTimeNs > 0L) max(1L, decoderTimeNs / 1_000_000L) else 0L
        val overallAvgLogProb = if (totalTokens > 0) (weightedLogProbSum / totalTokens).toFloat() else 0f
        return TranscriptionResult(
            text = chunkTexts.joinToString(" "),
            audioDurationSec = durationSec,
            inferenceTimeMs = elapsedMs,
            rtf = rtf,
            chunkCount = chunks.size,
            tokenCount = totalTokens,
            modelInfo = metadata,
            featureTimeMs = featureMs,
            encoderTimeMs = encoderMs,
            decoderTimeMs = decoderMs,
            firstTokenLatencyMs = firstTokenLatencyMs,
            avgLogProb = overallAvgLogProb,
            noSpeechProb = maxNoSpeechProb
        )
    }

    private data class StepLogitStats(
        val bestId: Int,
        val bestLogProb: Float,
        val noSpeechProb: Float
    )

    private data class ChunkDecodeResult(
        val tokenIds: List<Int>,
        val encoderTimeNs: Long,
        val decoderTimeNs: Long,
        val avgLogProb: Float,
        val noSpeechProb: Float
    )

    private fun decodeChunk(
        mel: MelFeatures,
        promptIds: LongArray,
        eosId: Int,
        noSpeechId: Int?,
        transcribeStartNs: Long,
        captureFirstToken: Boolean,
        onFirstToken: ((Long) -> Unit)?,
        onPartialTokens: ((List<Int>) -> Unit)?,
        isCancelled: (() -> Boolean)?,
        enableRepetitionGuard: Boolean,
        maxTokensCap: Int? = null,
        enableConfidenceGuard: Boolean = true,
        chantMode: Boolean = false
    ): ChunkDecodeResult {
        val melShape = longArrayOf(1L, mel.numMels.toLong(), mel.numFrames.toLong())
        var encResult: OrtSession.Result? = null
        var currentDecResult: OrtSession.Result? = null
        var encoderTimeNs = 0L
        var decoderTimeNs = 0L
        var firstTokenRecorded = !captureFirstToken

        try {
            // 1. Run Encoder once per chunk using reusable direct native buffer (eliminates JNI heap copy)
            val encStartNs = System.nanoTime()
            val melElemCount = mel.numMels * mel.numFrames
            if (melDirectBuffer.capacity() < melElemCount) {
                melDirectBuffer = ByteBuffer
                    .allocateDirect(melElemCount * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer()
            }
            melDirectBuffer.clear()
            melDirectBuffer.put(mel.data, 0, melElemCount)
            melDirectBuffer.flip()
            encResult = OnnxTensor.createTensor(
                env,
                melDirectBuffer,
                melShape
            ).use { melTensor ->
                encoderSession.run(mapOf(encoderInputName to melTensor))
            }
            encoderTimeNs = System.nanoTime() - encStartNs

            val crossK = encResult.get(crossKOutName).orElse(null) as? OnnxTensor
                ?: encResult.get(0) as OnnxTensor
            val crossV = encResult.get(crossVOutName).orElse(null) as? OnnxTensor
                ?: encResult.get(1) as OnnxTensor

            // 2. Prefill decoder with 6-token Cohere v2 prompt and reusable zeroed self KV cache
            val decStartNs = System.nanoTime()

            val prefillTokens = OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(promptIds),
                longArrayOf(1L, promptIds.size.toLong())
            )
            val initKBuf = zeroCacheDirectBuffer.duplicate().apply { clear() }
            val initVBuf = zeroCacheDirectBuffer.duplicate().apply { clear() }
            val initK = OnnxTensor.createTensor(env, initKBuf, cacheShape)
            val initV = OnnxTensor.createTensor(env, initVBuf, cacheShape)
            zeroOffsetDirectBuf.clear()
            zeroOffsetDirectBuf.put(0L)
            zeroOffsetDirectBuf.flip()
            val initOffset = OnnxTensor.createTensor(env, zeroOffsetDirectBuf, scalarOffsetShape)

            try {
                decInputMap.clear()
                decInputMap[decTokensName] = prefillTokens
                decInputMap[decSelfKInName] = initK
                decInputMap[decSelfVInName] = initV
                decInputMap[decCrossKInName] = crossK
                decInputMap[decCrossVInName] = crossV
                decInputMap[decOffsetInName] = initOffset
                currentDecResult = decoderSession.run(decInputMap)
            } finally {
                decInputMap.clear()
                prefillTokens.close()
                initK.close()
                initV.close()
                initOffset.close()
            }

            val prefillLogits = currentDecResult.get(0) as OnnxTensor
            val logitsShape = (prefillLogits.info as TensorInfo).shape
            val seqLen = logitsShape[1].toInt()
            val vocabSize = logitsShape[2].toInt()
            var stepStats = argmaxWithLogProb(prefillLogits.floatBuffer, seqLen - 1, vocabSize, noSpeechId)
            val prefillNoSpeechProb = stepStats.noSpeechProb

            // Abort immediately when the decoder predicts <|nospeech|> at step 0
            val prefillNoSpeechLimit = if (chantMode) 0.78f else 0.60f
            if (noSpeechId != null && (stepStats.bestId == noSpeechId || (enableConfidenceGuard && prefillNoSpeechProb >= prefillNoSpeechLimit))) {
                decoderTimeNs = System.nanoTime() - decStartNs
                return ChunkDecodeResult(
                    tokenIds = emptyList(),
                    encoderTimeNs = encoderTimeNs,
                    decoderTimeNs = decoderTimeNs,
                    avgLogProb = -5f,
                    noSpeechProb = prefillNoSpeechProb
                )
            }

            var nextId = stepStats.bestId

            // Token budget mirrors sherpa-onnx v2 decoder (optionally capped for ultra-fast interim snapshots)
            val rawBudget = max(32, (mel.numFrames / 100.0 * 12.0).toInt())
            val cappedBudget = if (maxTokensCap != null && maxTokensCap > 0) min(rawBudget, maxTokensCap) else rawBudget
            val maxNewTokens = min(cappedBudget, maxSeqLen - promptIds.size).coerceAtLeast(1)

            val outputIds = ArrayList<Int>(min(maxNewTokens, 128))
            var sumLogProb = 0.0
            var currentOffset = promptIds.size.toLong()

            // 3. Greedy autoregressive decode loop (optional repetition guard + confidence accumulation)
            for (step in 0 until maxNewTokens) {
                if (nextId == eosId || (noSpeechId != null && nextId == noSpeechId) || isCancelled?.invoke() == true) break
                if (!firstTokenRecorded) {
                    firstTokenRecorded = true
                    val ttftMs = max(1L, (System.nanoTime() - transcribeStartNs) / 1_000_000L)
                    onFirstToken?.invoke(ttftMs)
                }
                outputIds.add(nextId)
                sumLogProb += stepStats.bestLogProb.toDouble()

                if (enableRepetitionGuard) {
                    val trimLen = DecoderRepetitionGuard.detectLoopTrimLength(
                        tokenIds = outputIds,
                        minNGramRepeats = if (chantMode) 4 else 3
                    )
                    if (trimLen != null) {
                        while (outputIds.size > trimLen) {
                            outputIds.removeAt(outputIds.lastIndex)
                        }
                        break
                    }
                }

                if (onPartialTokens != null && (outputIds.size % 4 == 0 || outputIds.size == 1)) {
                    onPartialTokens(outputIds)
                }

                val prevResult = currentDecResult ?: break
                val selfK = prevResult.get(1) as OnnxTensor
                val selfV = prevResult.get(2) as OnnxTensor

                singleTokenDirectBuf.clear()
                singleTokenDirectBuf.put(nextId.toLong())
                singleTokenDirectBuf.flip()
                scalarOffsetDirectBuf.clear()
                scalarOffsetDirectBuf.put(currentOffset)
                scalarOffsetDirectBuf.flip()

                val stepTokenTensor = OnnxTensor.createTensor(
                    env,
                    singleTokenDirectBuf,
                    singleTokenShape
                )
                val stepOffsetTensor = OnnxTensor.createTensor(
                    env,
                    scalarOffsetDirectBuf,
                    scalarOffsetShape
                )

                val newResult: OrtSession.Result
                try {
                    decInputMap.clear()
                    decInputMap[decTokensName] = stepTokenTensor
                    decInputMap[decSelfKInName] = selfK
                    decInputMap[decSelfVInName] = selfV
                    decInputMap[decCrossKInName] = crossK
                    decInputMap[decCrossVInName] = crossV
                    decInputMap[decOffsetInName] = stepOffsetTensor
                    newResult = decoderSession.run(decInputMap)
                } finally {
                    decInputMap.clear()
                    stepTokenTensor.close()
                    stepOffsetTensor.close()
                }

                // Swap and immediately release previous step's KV cache result
                currentDecResult = newResult
                prevResult.close()
                currentOffset++

                val stepLogits = newResult.get(0) as OnnxTensor
                stepStats = argmaxWithLogProb(stepLogits.floatBuffer, 0, vocabSize, noSpeechId = null)
                nextId = stepStats.bestId
            }
            decoderTimeNs = System.nanoTime() - decStartNs
            val avgLogProb = if (outputIds.isNotEmpty()) (sumLogProb / outputIds.size).toFloat() else 0f

            return ChunkDecodeResult(
                tokenIds = outputIds,
                encoderTimeNs = encoderTimeNs,
                decoderTimeNs = decoderTimeNs,
                avgLogProb = avgLogProb,
                noSpeechProb = prefillNoSpeechProb
            )
        } finally {
            runCatching { currentDecResult?.close() }
            runCatching { encResult?.close() }
        }
    }

    private fun argmaxWithLogProb(
        logitsBuffer: FloatBuffer,
        posIndex: Int,
        vocabSize: Int,
        noSpeechId: Int?
    ): StepLogitStats {
        val base = posIndex * vocabSize
        if (logitsScratch.size < vocabSize) {
            logitsScratch = FloatArray(vocabSize)
        }
        val scratch = logitsScratch
        val view = logitsBuffer.duplicate()
        view.position(base)
        view.get(scratch, 0, vocabSize)

        var bestIdx = 0
        var bestVal = Float.NEGATIVE_INFINITY
        for (v in 0 until vocabSize) {
            val valAtV = scratch[v]
            if (valAtV > bestVal) {
                bestVal = valAtV
                bestIdx = v
            }
        }
        var sumExp = 0.0
        for (v in 0 until vocabSize) {
            sumExp += kotlin.math.exp((scratch[v] - bestVal).toDouble())
        }
        val logSumExp = kotlin.math.ln(sumExp.coerceAtLeast(1e-12))
        val bestLogProb = (-logSumExp).toFloat()
        val noSpeechProb = if (noSpeechId != null && noSpeechId in 0 until vocabSize) {
            val nsDiff = (scratch[noSpeechId] - bestVal).toDouble()
            (kotlin.math.exp(nsDiff) / sumExp.coerceAtLeast(1e-12)).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
        return StepLogitStats(bestId = bestIdx, bestLogProb = bestLogProb, noSpeechProb = noSpeechProb)
    }

    internal fun isZeroCacheIntact(): Boolean = synchronized(lock) {
        val view = zeroCacheDirectBuffer.duplicate().apply { clear() }
        for (i in 0 until zeroCacheBufferSize) {
            if (view.get(i) != 0f) return@synchronized false
        }
        true
    }

    /**
     * Runs a tiny 0.25 s synthetic pass to prime ONNX Runtime CPU arenas / GPU shaders / CoreML
     * graph compilation once before the first live subtitle arrives.
     */
    fun warmUp() = synchronized(lock) {
        if (closed) return@synchronized
        val sampleCount = 4_000
        val sine = FloatArray(sampleCount) { i ->
            (kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * i / featureExtractor.sampleRate) * 0.1).toFloat()
        }
        runCatching {
            transcribe(
                audioSamples = sine,
                language = CohereLanguage.AUTO,
                mode = TranscriptMode.CLEAN,
                enableRepetitionGuard = false,
                maxTokensCap = 1,
                enableConfidenceGuard = false
            )
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            runCatching { decoderSession.close() }
            runCatching { encoderSession.close() }
        }
    }

    companion object {
        internal fun shouldRejectChunk(
            tokenCount: Int,
            avgLogProb: Float,
            noSpeechProb: Float,
            chantMode: Boolean = false
        ): Boolean {
            if (tokenCount <= 0) return true
            if (chantMode) {
                if (noSpeechProb >= 0.78f) return true
                if (avgLogProb < -1.80f) return true
                return false
            }
            if (noSpeechProb >= 0.60f) return true
            if (noSpeechProb >= 0.35f && avgLogProb < -0.95f) return true
            if (avgLogProb < -1.35f) return true
            if (tokenCount <= 3 && (avgLogProb < -1.25f || (avgLogProb < -1.00f && noSpeechProb >= 0.15f))) return true
            return false
        }
    }
}
