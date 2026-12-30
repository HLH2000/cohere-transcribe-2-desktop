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
import java.nio.IntBuffer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * File layout for `csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17`.
 */
data class SenseVoiceModelPaths(
    val modelPath: File,
    val tokensPath: File
) {
    fun existsAll(): Boolean = modelPath.isFile && tokensPath.isFile

    companion object {
        fun resolveFromDirectory(dir: File): SenseVoiceModelPaths? {
            if (!dir.isDirectory) return null
            val tokens = File(dir, "tokens.txt")
            if (!tokens.isFile) return null
            for (name in listOf("model.int8.onnx", "model.onnx")) {
                val model = File(dir, name)
                if (model.isFile && model.length() > 10_000_000L) {
                    return SenseVoiceModelPaths(model, tokens)
                }
            }
            return null
        }
    }
}

data class SenseVoiceResult(
    val text: String,
    val detectedLanguageCode: String,
    val emotionTag: String,
    val eventTag: String,
    val isSpeechEvent: Boolean,
    val audioDurationSec: Double,
    val featureTimeMs: Long,
    val inferenceTimeMs: Long,
    val rtf: Double,
    val avgLogProb: Float = -0.25f,
    val avgMargin: Float = 2.0f
)

/**
 * Thread-safe non-autoregressive CTC ONNX engine for SenseVoice-Small INT8.
 * Uses its own independent lock so it NEVER blocks [CohereTranscribeEngine].
 */
class SenseVoiceEngine(
    val modelPaths: SenseVoiceModelPaths,
    numThreads: Int = 2,
    allowSpinning: Boolean = false
) : Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val idToToken: Array<String>
    private val extractor: SenseVoiceFbankExtractor
    private val langIds: Map<String, Int>
    private val withItnId: Int
    private val withoutItnId: Int
    private val lock = Any()

    @Volatile
    private var closed = false

    private var featDirectBuf: FloatBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val lenDirectBuf: IntBuffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer()
    private val langDirectBuf: IntBuffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer()
    private val normDirectBuf: IntBuffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer()
    private val vec1Shape = longArrayOf(1L)

    init {
        require(modelPaths.existsAll()) {
            "Missing SenseVoice model files in ${modelPaths.modelPath.parent}"
        }
        idToToken = loadTokens(modelPaths.tokensPath)

        val opts = OrtSession.SessionOptions().apply {
            setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            setIntraOpNumThreads(numThreads.coerceIn(1, 8))
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setMemoryPatternOptimization(true)
            setCPUArenaAllocator(true)
            addConfigEntry("session.intra_op.allow_spinning", if (allowSpinning) "1" else "0")
            addConfigEntry("session.set_denormal_as_zero", "1")
        }
        session = try {
            env.createSession(modelPaths.modelPath.absolutePath, opts)
        } finally {
            runCatching { opts.close() }
        }

        val meta = session.metadata.customMetadata
        val lfrM = meta["lfr_window_size"]?.toIntOrNull() ?: 7
        val lfrN = meta["lfr_window_shift"]?.toIntOrNull() ?: 6
        val normSamples = meta["normalize_samples"]?.toIntOrNull() ?: 0
        val negMean = parseFloatCsv(meta["neg_mean"] ?: error("SenseVoice missing neg_mean metadata"))
        val invStd = parseFloatCsv(meta["inv_stddev"] ?: error("SenseVoice missing inv_stddev metadata"))

        extractor = SenseVoiceFbankExtractor(
            negMean = negMean,
            invStddev = invStd,
            lfrWindowSize = lfrM,
            lfrWindowShift = lfrN,
            normalizeSamples = normSamples
        )
        langIds = mapOf(
            "auto" to (meta["lang_auto"]?.toIntOrNull() ?: 0),
            "zh" to (meta["lang_zh"]?.toIntOrNull() ?: 3),
            "en" to (meta["lang_en"]?.toIntOrNull() ?: 4),
            "yue" to (meta["lang_yue"]?.toIntOrNull() ?: 7),
            "ja" to (meta["lang_ja"]?.toIntOrNull() ?: 11),
            "ko" to (meta["lang_ko"]?.toIntOrNull() ?: 12),
            "nospeech" to (meta["lang_nospeech"]?.toIntOrNull() ?: 13)
        )
        withItnId = meta["with_itn"]?.toIntOrNull() ?: 14
        withoutItnId = meta["without_itn"]?.toIntOrNull() ?: 15
    }

    /**
     * Transcribes 16 kHz mono float32 audio samples normalized in `[-1f, 1f]`.
     */
    fun transcribe(
        audioSamples: FloatArray,
        language: CohereLanguage = CohereLanguage.AUTO,
        useItn: Boolean = true
    ): SenseVoiceResult = synchronized(lock) {
        check(!closed) { "SenseVoiceEngine has already been closed" }
        val startNs = System.nanoTime()
        val durationSec = audioSamples.size.toDouble() / extractor.sampleRate.toDouble()

        val featStartNs = System.nanoTime()
        val feats = extractor.extract(audioSamples)
        val featMs = (System.nanoTime() - featStartNs) / 1_000_000L
        if (feats.numFrames <= 0) {
            return SenseVoiceResult(
                text = "",
                detectedLanguageCode = "nospeech",
                emotionTag = "",
                eventTag = "<|BGM|>",
                isSpeechEvent = false,
                audioDurationSec = durationSec,
                featureTimeMs = featMs,
                inferenceTimeMs = 0L,
                rtf = 0.0,
                avgLogProb = -3.0f,
                avgMargin = 0.0f
            )
        }

        val elemCount = feats.data.size
        if (featDirectBuf.capacity() < elemCount) {
            featDirectBuf = ByteBuffer.allocateDirect(elemCount * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
        }
        featDirectBuf.clear()
        featDirectBuf.put(feats.data, 0, elemCount)
        featDirectBuf.flip()

        lenDirectBuf.clear()
        lenDirectBuf.put(feats.numFrames)
        lenDirectBuf.flip()

        val langCode = mapCohereLanguage(language)
        val langId = langIds[langCode] ?: (langIds["auto"] ?: 0)
        langDirectBuf.clear()
        langDirectBuf.put(langId)
        langDirectBuf.flip()

        normDirectBuf.clear()
        normDirectBuf.put(if (useItn) withItnId else withoutItnId)
        normDirectBuf.flip()

        val xShape = longArrayOf(1L, feats.numFrames.toLong(), feats.featureDim.toLong())
        var xTensor: OnnxTensor? = null
        var lenTensor: OnnxTensor? = null
        var langTensor: OnnxTensor? = null
        var normTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        val ids: IntArray
        val avgLogProb: Float
        val avgMargin: Float
        try {
            xTensor = OnnxTensor.createTensor(env, featDirectBuf, xShape)
            lenTensor = OnnxTensor.createTensor(env, lenDirectBuf, vec1Shape)
            langTensor = OnnxTensor.createTensor(env, langDirectBuf, vec1Shape)
            normTensor = OnnxTensor.createTensor(env, normDirectBuf, vec1Shape)
            result = session.run(
                mapOf(
                    "x" to xTensor,
                    "x_length" to lenTensor,
                    "language" to langTensor,
                    "text_norm" to normTensor
                )
            )
            val logitsTensor = result.get(0) as OnnxTensor
            val shape = (logitsTensor.info as TensorInfo).shape
            val totalFrames = shape[1].toInt()
            val vocabSize = shape[2].toInt()
            val fb = logitsTensor.floatBuffer
            ids = IntArray(totalFrames)
            var logProbSum = 0.0
            var marginSum = 0.0
            var emittedCount = 0
            var prevEmitId = -1
            for (t in 0 until totalFrames) {
                val base = t * vocabSize
                var bestIdx = 0
                var bestVal = fb.get(base)
                var secondVal = Float.NEGATIVE_INFINITY
                for (v in 1 until vocabSize) {
                    val valAt = fb.get(base + v)
                    if (valAt > bestVal) {
                        secondVal = bestVal
                        bestVal = valAt
                        bestIdx = v
                    } else if (valAt > secondVal) {
                        secondVal = valAt
                    }
                }
                ids[t] = bestIdx
                if (t >= 4 && bestIdx != 0 && bestIdx != prevEmitId) {
                    val tok = tokenAt(bestIdx)
                    if (!(tok.startsWith("<|") && tok.endsWith("|>"))) {
                        var sumExp = 0.0
                        for (v in 0 until vocabSize) {
                            sumExp += exp((fb.get(base + v) - bestVal).toDouble())
                        }
                        val logProb = -ln(sumExp.coerceAtLeast(1.0))
                        logProbSum += logProb
                        if (secondVal.isFinite()) {
                            marginSum += (bestVal - secondVal).toDouble()
                        }
                        emittedCount++
                    }
                }
                if (t >= 4) {
                    prevEmitId = bestIdx
                }
            }
            if (emittedCount > 0) {
                avgLogProb = (logProbSum / emittedCount).toFloat().coerceIn(-10f, 0f)
                avgMargin = (marginSum / emittedCount).toFloat().coerceAtLeast(0f)
            } else {
                avgLogProb = -1.5f
                avgMargin = 0.0f
            }
        } finally {
            runCatching { result?.close() }
            runCatching { xTensor?.close() }
            runCatching { lenTensor?.close() }
            runCatching { langTensor?.close() }
            runCatching { normTensor?.close() }
        }

        val langTag = tokenAt(ids.getOrElse(0) { 0 })
        val emotionTag = tokenAt(ids.getOrElse(1) { 0 })
        val eventTag = tokenAt(ids.getOrElse(2) { 0 })
        val detectedLang = parseLangTag(langTag)

        // CTC collapse starting after the 4 header frames [lang, emotion, event, itn]
        val sb = StringBuilder(ids.size * 2)
        var prevId = -1
        for (i in 4 until ids.size) {
            val tid = ids[i]
            if (tid != 0 && tid != prevId) {
                val tok = tokenAt(tid)
                if (!(tok.startsWith("<|") && tok.endsWith("|>"))) {
                    sb.append(tok)
                }
            }
            prevId = tid
        }
        val text = sb.toString().replace('\u2581', ' ').trim()
        val contentCharCount = text.count { it.isLetterOrDigit() }
        val nonSpeechEvent = eventTag in NON_SPEECH_EVENTS || detectedLang == "nospeech"
        val isSpeech = !nonSpeechEvent || contentCharCount >= 4

        val elapsedMs = max(1L, (System.nanoTime() - startNs) / 1_000_000L)
        val rtf = if (durationSec > 0.0) (elapsedMs / 1000.0) / durationSec else 0.0
        return SenseVoiceResult(
            text = if (detectedLang == "nospeech" && contentCharCount < 3) "" else text,
            detectedLanguageCode = detectedLang,
            emotionTag = emotionTag,
            eventTag = eventTag,
            isSpeechEvent = isSpeech,
            audioDurationSec = durationSec,
            featureTimeMs = featMs,
            inferenceTimeMs = elapsedMs,
            rtf = rtf,
            avgLogProb = avgLogProb,
            avgMargin = avgMargin
        )
    }

    private fun tokenAt(id: Int): String = if (id in idToToken.indices) idToToken[id] else ""

    override fun close() {
        synchronized(lock) {
            if (!closed) {
                closed = true
                runCatching { session.close() }
            }
        }
    }

    companion object {
        private val SUPPORTED_LANGUAGES = setOf(
            CohereLanguage.AUTO,
            CohereLanguage.ZH,
            CohereLanguage.EN,
            CohereLanguage.JA,
            CohereLanguage.KO
        )

        private val NON_SPEECH_EVENTS = setOf(
            "<|BGM|>",
            "<|Applause|>",
            "<|Laughter|>",
            "<|Crying|>",
            "<|Sneeze|>",
            "<|Cough|>"
        )

        fun isSupportedLanguage(language: CohereLanguage): Boolean = language in SUPPORTED_LANGUAGES

        private fun mapCohereLanguage(language: CohereLanguage): String = when (language) {
            CohereLanguage.ZH -> "zh"
            CohereLanguage.EN -> "en"
            CohereLanguage.JA -> "ja"
            CohereLanguage.KO -> "ko"
            else -> "auto"
        }

        private fun parseLangTag(tag: String): String {
            if (tag.startsWith("<|") && tag.endsWith("|>")) {
                return tag.substring(2, tag.length - 2).lowercase()
            }
            return "auto"
        }

        private fun parseFloatCsv(raw: String): FloatArray {
            val parts = raw.split(',').filter { it.isNotBlank() }
            return FloatArray(parts.size) { idx -> parts[idx].trim().toFloat() }
        }

        private fun loadTokens(file: File): Array<String> {
            val map = HashMap<Int, String>(26_000)
            var maxId = -1
            file.bufferedReader(Charsets.UTF_8).forEachLine { rawLine ->
                val line = rawLine.trimEnd('\r', '\n')
                if (line.isBlank()) return@forEachLine
                val splitIdx = line.lastIndexOf(' ')
                if (splitIdx <= 0 || splitIdx >= line.lastIndex) return@forEachLine
                val tok = line.substring(0, splitIdx)
                val id = line.substring(splitIdx + 1).trim().toIntOrNull() ?: return@forEachLine
                map[id] = tok
                if (id > maxId) maxId = id
            }
            require(maxId >= 0) { "Empty or invalid SenseVoice tokens.txt" }
            return Array(maxId + 1) { id -> map[id] ?: "" }
        }
    }
}
