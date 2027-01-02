package com.cohere.transcribe.desktop.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.DecoderRepetitionGuard
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.desktop.model.DesktopModelFileSpec
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * Curated ultra-fast MarianMT INT8 ONNX models (`Xenova/opus-mt-*`, 6-layer, d_model=512).
 * Each pack is ~104–114 MB and decodes 4–8× faster than 600M multilingual seq2seq models on CPU.
 */
enum class MarianModelPack(
    val id: String,
    val displayNameZh: String,
    val subtitleZh: String,
    val shortBadgeZh: String,
    val repoId: String,
    val totalApproxBytes: Long,
    val files: List<DesktopModelFileSpec>
) {
    EN_ZH(
        id = "opus-mt-en-zh",
        displayNameZh = "英文 → 中文 (MarianMT INT8 • 主力推薦)",
        subtitleZh = "約 114 MB • 6 層極速神經翻譯，搭配 OpenCC 輸出台灣繁體中文",
        shortBadgeZh = "MarianMT 英→中",
        repoId = "Xenova/opus-mt-en-zh",
        totalApproxBytes = 119_500_000L,
        files = opusMtFiles("Xenova/opus-mt-en-zh", 52_899_742L, 60_212_804L, 6_300_000L)
    ),
    ZH_EN(
        id = "opus-mt-zh-en",
        displayNameZh = "中文 → 英文 (MarianMT INT8 • 主力推薦)",
        subtitleZh = "約 114 MB • 支援繁／簡中文即時極速翻成英文",
        shortBadgeZh = "MarianMT 中→英",
        repoId = "Xenova/opus-mt-zh-en",
        totalApproxBytes = 119_500_000L,
        files = opusMtFiles("Xenova/opus-mt-zh-en", 52_899_742L, 60_212_804L, 6_300_000L)
    ),
    MUL_EN(
        id = "opus-mt-mul-en",
        displayNameZh = "多語言 → 英文 (MarianMT INT8 • 樞紐必備)",
        subtitleZh = "約 112 MB • 支援日／韓／法／德／西／義／越／阿等語系翻英，並可串接英→中",
        shortBadgeZh = "MarianMT 多語→英",
        repoId = "Xenova/opus-mt-mul-en",
        totalApproxBytes = 118_000_000L,
        files = opusMtFiles("Xenova/opus-mt-mul-en", 52_475_294L, 59_785_040L, 5_700_000L)
    ),
    EN_MUL(
        id = "opus-mt-en-mul",
        displayNameZh = "英文 → 多語言 (MarianMT INT8 • 13 語擴充)",
        subtitleZh = "約 112 MB • 支援翻成繁簡中／日／法／德／西／義／葡／荷／波／希／越／阿",
        shortBadgeZh = "MarianMT 英→多語",
        repoId = "Xenova/opus-mt-en-mul",
        totalApproxBytes = 118_000_000L,
        files = opusMtFiles("Xenova/opus-mt-en-mul", 52_443_550L, 59_753_048L, 5_700_000L)
    ),
    JA_EN(
        id = "opus-mt-ja-en",
        displayNameZh = "日文 → 英文 (MarianMT INT8 • 日語專精)",
        subtitleZh = "約 110 MB • 專為日文優化，搭配「英→中」可達極速高品質日翻中",
        shortBadgeZh = "MarianMT 日→英",
        repoId = "Xenova/opus-mt-ja-en",
        totalApproxBytes = 115_000_000L,
        files = opusMtFiles("Xenova/opus-mt-ja-en", 51_500_000L, 58_500_000L, 5_000_000L)
    ),
    KO_EN(
        id = "opus-mt-ko-en",
        displayNameZh = "韓文 → 英文 (MarianMT INT8 • 韓語專精)",
        subtitleZh = "約 114 MB • 專為韓文優化，搭配「英→中」可達極速高品質韓翻中",
        shortBadgeZh = "MarianMT 韓→英",
        repoId = "Xenova/opus-mt-ko-en",
        totalApproxBytes = 119_000_000L,
        files = opusMtFiles("Xenova/opus-mt-ko-en", 53_000_000L, 60_000_000L, 6_000_000L)
    ),
    IT_EN(
        id = "opus-mt-it-en",
        displayNameZh = "義大利文 → 英文 (MarianMT INT8 • 義語專精)",
        subtitleZh = "約 131 MB • 專為義大利文優化（修正 mul-en 專有名詞誤譯），可串接英→中",
        shortBadgeZh = "MarianMT 義→英",
        repoId = "Xenova/opus-mt-it-en",
        totalApproxBytes = 136_863_444L,
        files = opusMtFiles("Xenova/opus-mt-it-en", 60_773_278L, 68_147_852L, 7_942_314L)
    ),
    OPUS_TC_BIG_ZH_JA(
        id = "opus-mt-tc-big-zh-ja",
        displayNameZh = "中文 → 日文 (MarianMT INT8 • 單跳直譯)",
        subtitleZh = "約 267 MB • 中文直接翻日文（免經英文中轉）",
        shortBadgeZh = "MarianMT 中→日",
        repoId = "client-onnx-hub/opus-mt-tc-big-zh-ja",
        totalApproxBytes = 279_929_597L,
        files = opusMtFiles("client-onnx-hub/opus-mt-tc-big-zh-ja", 109_777_905L, 168_365_284L, 1_786_408L)
    );

    fun directory(rootDir: File = DesktopPlatform.translationModelsRootDir()): File {
        return File(File(rootDir, "marian"), id).apply { mkdirs() }
    }

    fun isDownloaded(rootDir: File = DesktopPlatform.translationModelsRootDir()): Boolean {
        val dir = File(File(rootDir, "marian"), id)
        if (!dir.isDirectory) return false
        val enc = File(dir, "encoder_model_quantized.onnx")
        val dec = File(dir, "decoder_model_merged_quantized.onnx")
        val tok = File(dir, "tokenizer.json")
        return enc.isFile && enc.length() > 10_000_000L &&
            dec.isFile && dec.length() > 10_000_000L &&
            tok.isFile && tok.length() > 100_000L
    }

    fun resolvePaths(rootDir: File = DesktopPlatform.translationModelsRootDir()): LocalTranslationModelPaths? {
        val dir = File(File(rootDir, "marian"), id)
        return LocalTranslationModelPaths.resolveFromDirectory(dir)
    }

    companion object {
        fun fromId(id: String): MarianModelPack? = entries.firstOrNull { it.id == id }
    }
}

private fun opusMtFiles(repo: String, encBytes: Long, decBytes: Long, tokBytes: Long): List<DesktopModelFileSpec> = listOf(
    DesktopModelFileSpec(
        fileName = "encoder_model_quantized.onnx",
        url = "https://huggingface.co/$repo/resolve/main/onnx/encoder_model_quantized.onnx",
        expectedSizeBytes = encBytes
    ),
    DesktopModelFileSpec(
        fileName = "decoder_model_merged_quantized.onnx",
        url = "https://huggingface.co/$repo/resolve/main/onnx/decoder_model_merged_quantized.onnx",
        expectedSizeBytes = decBytes
    ),
    DesktopModelFileSpec(
        fileName = "tokenizer.json",
        url = "https://huggingface.co/$repo/resolve/main/tokenizer.json",
        expectedSizeBytes = tokBytes
    )
)

data class MarianDownloadProgress(
    val pack: MarianModelPack,
    val isDownloading: Boolean = false,
    val currentFileName: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val error: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

sealed interface MarianRoutePlan {
    data object SameLanguage : MarianRoutePlan
    data class Direct(val pack: MarianModelPack, val prefixTag: String?) : MarianRoutePlan
    data class PivotViaEnglish(
        val firstPack: MarianModelPack,
        val secondPack: MarianModelPack,
        val secondPrefixTag: String?
    ) : MarianRoutePlan
    data class MissingPacks(val recommendedPacks: List<MarianModelPack>, val unsupportedReason: String? = null) : MarianRoutePlan
}

/**
 * Low-level ONNX Runtime MarianMT seq2seq engine (6 layers, 8 heads × 64 = 512 dim, Unigram tokenizer).
 * Reuses direct native ByteBuffers across every encode/decode step to minimize JNI copy overhead.
 */
class MarianOnnxSession(
    val paths: LocalTranslationModelPaths,
    val numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8),
    val label: String = "MarianMT ONNX"
) : Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    val tokenizer: SentencePieceUnigramTokenizer
    private val encoderSession: OrtSession
    private val decoderSession: OrtSession
    private val lock = Any()

    @Volatile
    private var closed = false

    val numLayers: Int
    val numHeads: Long
    val headDim: Long
    val vocabSize: Int

    private val emptyPastDirectBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(0)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val emptyPastShape: LongArray

    private val decPastDecoderKeyNames: Array<String>
    private val decPastDecoderValNames: Array<String>
    private val decPastEncoderKeyNames: Array<String>
    private val decPastEncoderValNames: Array<String>
    private val presDecoderKeyNames: Array<String>
    private val presDecoderValNames: Array<String>
    private val presEncoderKeyNames: Array<String>
    private val presEncoderValNames: Array<String>

    private var encIdsDirect: LongBuffer = allocDirectLong(MAX_ENCODER_TOKENS)
    private var encMaskDirect: LongBuffer = allocDirectLong(MAX_ENCODER_TOKENS)
    private val singleStepDirect: LongBuffer = allocDirectLong(1)
    private val singleStepShape = longArrayOf(1L, 1L)
    private var logitsScratch: FloatArray

    init {
        require(paths.existsAll()) { "缺少 MarianMT 模型檔案：${paths.encoderFile.parent}" }
        tokenizer = SentencePieceUnigramTokenizer.fromFile(paths.tokenizerJsonFile)
        vocabSize = tokenizer.vocabSize

        var encOpts: OrtSession.SessionOptions? = null
        var decOpts: OrtSession.SessionOptions? = null
        var enc: OrtSession? = null
        var dec: OrtSession? = null
        try {
            encOpts = createCpuOptions(numThreads)
            enc = env.createSession(paths.encoderFile.absolutePath, encOpts)

            decOpts = createCpuOptions(numThreads)
            dec = env.createSession(paths.decoderMergedFile.absolutePath, decOpts)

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

        val pastKeyInputs = decoderSession.inputNames
            .filter { it.startsWith("past_key_values.") && it.endsWith(".decoder.key") }
        require(pastKeyInputs.isNotEmpty()) {
            "MarianMT 解碼器缺少 past_key_values.*.decoder.key 輸入"
        }
        numLayers = pastKeyInputs.size

        val kvInfo = decoderSession.inputInfo["past_key_values.0.decoder.key"]?.info as? TensorInfo
            ?: error("無法讀取 MarianMT KV-cache 張量資訊")
        numHeads = if (kvInfo.shape.size >= 2 && kvInfo.shape[1] > 0L) kvInfo.shape[1] else 8L
        headDim = if (kvInfo.shape.size >= 4 && kvInfo.shape[3] > 0L) kvInfo.shape[3] else 64L
        emptyPastShape = longArrayOf(1L, numHeads, 0L, headDim)

        decPastDecoderKeyNames = Array(numLayers) { "past_key_values.$it.decoder.key" }
        decPastDecoderValNames = Array(numLayers) { "past_key_values.$it.decoder.value" }
        decPastEncoderKeyNames = Array(numLayers) { "past_key_values.$it.encoder.key" }
        decPastEncoderValNames = Array(numLayers) { "past_key_values.$it.encoder.value" }

        presDecoderKeyNames = Array(numLayers) { "present.$it.decoder.key" }
        presDecoderValNames = Array(numLayers) { "present.$it.decoder.value" }
        presEncoderKeyNames = Array(numLayers) { "present.$it.encoder.key" }
        presEncoderValNames = Array(numLayers) { "present.$it.encoder.value" }

        logitsScratch = FloatArray(vocabSize.coerceAtLeast(65_536))

        // Tiny warm-up so ORT CPU arena is primed before first live subtitle
        runCatching { translateChunk("Hi", targetPrefixTag = null, maxNewTokens = 2) }
    }

    private fun createCpuOptions(threads: Int): OrtSession.SessionOptions {
        return OrtSession.SessionOptions().apply {
            setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            setIntraOpNumThreads(threads.coerceIn(1, 16))
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setMemoryPatternOptimization(true)
            setCPUArenaAllocator(true)
            addConfigEntry("session.intra_op.allow_spinning", "0")
            addConfigEntry("session.set_denormal_as_zero", "1")
        }
    }

    fun translateChunk(
        chunkText: String,
        targetPrefixTag: String? = null,
        maxNewTokens: Int = 96
    ): String = synchronized(lock) {
        check(!closed) { "MarianOnnxSession 已關閉" }

        val rawSubwords = tokenizer.encode(chunkText, targetPrefixTag = targetPrefixTag)
        if (rawSubwords.isEmpty()) return ""

        val cappedCount = min(rawSubwords.size, MAX_ENCODER_TOKENS - 1)
        val encLen = cappedCount + 1 // append </s>
        val eosId = tokenizer.eosId
        val padId = tokenizer.padId
        val unkId = tokenizer.unkId

        if (encIdsDirect.capacity() < encLen) {
            encIdsDirect = allocDirectLong(encLen)
            encMaskDirect = allocDirectLong(encLen)
        }
        encIdsDirect.clear()
        encMaskDirect.clear()
        for (i in 0 until cappedCount) {
            encIdsDirect.put(rawSubwords[i].toLong())
            encMaskDirect.put(1L)
        }
        encIdsDirect.put(eosId.toLong())
        encMaskDirect.put(1L)
        encIdsDirect.flip()
        encMaskDirect.flip()

        val encShape = longArrayOf(1L, encLen.toLong())
        val tokenBudget = min(maxNewTokens, (cappedCount * 3 + 16).coerceAtLeast(20))

        var encIdsTensor: OnnxTensor? = null
        var encMaskTensor: OnnxTensor? = null
        var encResult: OrtSession.Result? = null
        var emptyPastTensor: OnnxTensor? = null
        var useCacheFalseTensor: OnnxTensor? = null
        var useCacheTrueTensor: OnnxTensor? = null
        var prefillResult: OrtSession.Result? = null
        var prevStepResult: OrtSession.Result? = null

        try {
            encIdsTensor = OnnxTensor.createTensor(env, encIdsDirect, encShape)
            encMaskTensor = OnnxTensor.createTensor(env, encMaskDirect, encShape)
            encResult = encoderSession.run(
                mapOf(
                    "input_ids" to encIdsTensor,
                    "attention_mask" to encMaskTensor
                )
            )
            val encHidden = encResult.get("last_hidden_state").orElse(null) as? OnnxTensor
                ?: encResult.get(0) as OnnxTensor

            emptyPastTensor = OnnxTensor.createTensor(
                env,
                emptyPastDirectBuffer.duplicate().apply { clear() },
                emptyPastShape
            )
            useCacheFalseTensor = OnnxTensor.createTensor(env, booleanArrayOf(false))
            useCacheTrueTensor = OnnxTensor.createTensor(env, booleanArrayOf(true))

            // Step 0 (prefill): MarianMT starts decoding with decoder_start_token_id = padId
            singleStepDirect.clear()
            singleStepDirect.put(padId.toLong())
            singleStepDirect.flip()

            val decMap = HashMap<String, OnnxTensor>(numLayers * 4 + 6)
            OnnxTensor.createTensor(env, singleStepDirect, singleStepShape).use { startTensor ->
                decMap["encoder_attention_mask"] = encMaskTensor
                decMap["input_ids"] = startTensor
                decMap["encoder_hidden_states"] = encHidden
                decMap["use_cache_branch"] = useCacheFalseTensor
                for (layer in 0 until numLayers) {
                    decMap[decPastDecoderKeyNames[layer]] = emptyPastTensor
                    decMap[decPastDecoderValNames[layer]] = emptyPastTensor
                    decMap[decPastEncoderKeyNames[layer]] = emptyPastTensor
                    decMap[decPastEncoderValNames[layer]] = emptyPastTensor
                }
                prefillResult = decoderSession.run(decMap)
            }

            val pRes = prefillResult!!
            val firstLogits = pRes.get("logits").orElse(null) as? OnnxTensor
                ?: pRes.get(0) as OnnxTensor
            var nextId = argmaxLast(firstLogits, padId, unkId)

            val crossKeyTensors = Array(numLayers) { layer ->
                pRes.get(presEncoderKeyNames[layer]).get() as OnnxTensor
            }
            val crossValTensors = Array(numLayers) { layer ->
                pRes.get(presEncoderValNames[layer]).get() as OnnxTensor
            }

            val generatedIds = ArrayList<Int>(min(tokenBudget, 96))
            var activeKvHolder: OrtSession.Result = pRes

            for (step in 0 until tokenBudget) {
                if (nextId == eosId) break
                generatedIds.add(nextId)

                val trimLen = DecoderRepetitionGuard.detectLoopTrimLength(generatedIds)
                if (trimLen != null) {
                    while (generatedIds.size > trimLen) {
                        generatedIds.removeAt(generatedIds.lastIndex)
                    }
                    break
                }
                if (step == tokenBudget - 1) break

                singleStepDirect.clear()
                singleStepDirect.put(nextId.toLong())
                singleStepDirect.flip()

                val stepRes: OrtSession.Result = OnnxTensor.createTensor(
                    env,
                    singleStepDirect,
                    singleStepShape
                ).use { stepIdsTensor ->
                    decMap.clear()
                    decMap["encoder_attention_mask"] = encMaskTensor
                    decMap["input_ids"] = stepIdsTensor
                    decMap["encoder_hidden_states"] = encHidden
                    decMap["use_cache_branch"] = useCacheTrueTensor
                    for (layer in 0 until numLayers) {
                        decMap[decPastDecoderKeyNames[layer]] =
                            activeKvHolder.get(presDecoderKeyNames[layer]).get() as OnnxTensor
                        decMap[decPastDecoderValNames[layer]] =
                            activeKvHolder.get(presDecoderValNames[layer]).get() as OnnxTensor
                        decMap[decPastEncoderKeyNames[layer]] = crossKeyTensors[layer]
                        decMap[decPastEncoderValNames[layer]] = crossValTensors[layer]
                    }
                    decoderSession.run(decMap)
                }

                if (prevStepResult != null && prevStepResult !== pRes) {
                    prevStepResult?.close()
                }
                prevStepResult = stepRes
                activeKvHolder = stepRes

                val stepLogits = stepRes.get("logits").orElse(null) as? OnnxTensor
                    ?: stepRes.get(0) as OnnxTensor
                nextId = argmaxLast(stepLogits, padId, unkId)
            }

            return tokenizer.decode(generatedIds)
        } finally {
            runCatching {
                if (prevStepResult != null && prevStepResult !== prefillResult) {
                    prevStepResult?.close()
                }
            }
            runCatching { prefillResult?.close() }
            runCatching { useCacheTrueTensor?.close() }
            runCatching { useCacheFalseTensor?.close() }
            runCatching { emptyPastTensor?.close() }
            runCatching { encResult?.close() }
            runCatching { encMaskTensor?.close() }
            runCatching { encIdsTensor?.close() }
        }
    }

    private fun argmaxLast(logitsTensor: OnnxTensor, padId: Int, unkId: Int): Int {
        val shape = (logitsTensor.info as TensorInfo).shape
        val seqLen = shape[1].toInt()
        val vocab = shape[2].toInt()
        val buf = logitsTensor.floatBuffer
        val offset = (seqLen - 1) * vocab
        if (logitsScratch.size < vocab) {
            logitsScratch = FloatArray(vocab)
        }
        buf.position(offset)
        buf.get(logitsScratch, 0, vocab)

        var bestIdx = 0
        var bestVal = Float.NEGATIVE_INFINITY
        val scratch = logitsScratch
        for (i in 0 until vocab) {
            if (i == padId || i == unkId) continue
            val v = scratch[i]
            if (v > bestVal) {
                bestVal = v
                bestIdx = i
            }
        }
        return bestIdx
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
        private const val MAX_ENCODER_TOKENS = 256

        private fun allocDirectLong(count: Int): LongBuffer =
            ByteBuffer.allocateDirect(count * 8).order(ByteOrder.nativeOrder()).asLongBuffer()
    }
}

data class MarianBatchDownloadState(
    val isDownloading: Boolean = false,
    val completedCount: Int = 0,
    val totalCount: Int = MarianModelPack.entries.size,
    val currentPack: MarianModelPack? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val error: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Primary Desktop offline neural machine translation manager powered by MarianMT INT8 ONNX.
 *
 * - Supports direct pairs (`EN_ZH`, `ZH_EN`, `JA_EN`, `KO_EN`), universal packs (`MUL_EN`, `EN_MUL`),
 *   and automatic 2-hop English pivoting (e.g., `ja -> en -> zh`).
 * - Keeps up to 3 lightweight MarianMT sessions hot in RAM (~110 MB each) for sub-150ms subtitle output.
 * - Includes resumable HTTP Range downloads, 256-entry LRU cache, and Taiwan OpenCC conversion.
 */
class DesktopMarianTranslator(
    private val modelsRootDir: File = DesktopPlatform.translationModelsRootDir()
) : Closeable {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val sessionMutex = Mutex()
    private val batchDownloadMutex = Mutex()
    private val loadedSessions = object : LinkedHashMap<MarianModelPack, MarianOnnxSession>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MarianModelPack, MarianOnnxSession>?): Boolean {
            if (size > MAX_LOADED_SESSIONS) {
                runCatching { eldest?.value?.close() }
                return true
            }
            return false
        }
    }

    private val cancelFlags = mutableMapOf<MarianModelPack, AtomicBoolean>()
    private val batchCancelFlag = AtomicBoolean(false)

    private val _installedPacks = MutableStateFlow<Set<MarianModelPack>>(scanInstalledPacks())
    val installedPacks: StateFlow<Set<MarianModelPack>> = _installedPacks.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<MarianModelPack, MarianDownloadProgress>>(emptyMap())
    val downloadProgress: StateFlow<Map<MarianModelPack, MarianDownloadProgress>> = _downloadProgress.asStateFlow()

    private val _batchDownloadState = MutableStateFlow(MarianBatchDownloadState())
    val batchDownloadState: StateFlow<MarianBatchDownloadState> = _batchDownloadState.asStateFlow()

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationOutput>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    val hasAnyInstalledPack: Boolean
        get() = _installedPacks.value.isNotEmpty()

    fun isAllPacksInstalled(): Boolean = _installedPacks.value.size == MarianModelPack.entries.size

    fun refreshInstalledPacks(): Set<MarianModelPack> {
        val set = scanInstalledPacks()
        _installedPacks.value = set
        return set
    }

    private fun scanInstalledPacks(): Set<MarianModelPack> {
        return MarianModelPack.entries.filter { it.isDownloaded(modelsRootDir) }.toSet()
    }

    fun cancelDownload(pack: MarianModelPack) {
        synchronized(cancelFlags) {
            cancelFlags[pack]?.set(true)
        }
    }

    fun cancelAllDownloads() {
        batchCancelFlag.set(true)
        synchronized(cancelFlags) {
            cancelFlags.values.forEach { it.set(true) }
        }
    }

    suspend fun downloadPack(
        pack: MarianModelPack,
        onProgress: ((MarianDownloadProgress) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val cancelFlag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[pack]?.set(true)
            cancelFlags[pack] = cancelFlag
        }
        val targetDir = pack.directory(modelsRootDir)
        val totalExpected = pack.files.sumOf { it.expectedSizeBytes }

        try {
            var completedBefore = 0L
            for (spec in pack.files) {
                if (cancelFlag.get()) throw CancellationException("下載已取消")
                val finalFile = File(targetDir, spec.fileName)
                val minValidBytes = if (spec.fileName.endsWith(".onnx")) 10_000_000L else 100_000L
                if (finalFile.isFile && finalFile.length() >= minValidBytes) {
                    completedBefore += finalFile.length()
                    val dp = MarianDownloadProgress(
                        pack = pack,
                        isDownloading = true,
                        currentFileName = spec.fileName,
                        downloadedBytes = completedBefore,
                        totalBytes = totalExpected
                    )
                    emitProgress(dp)
                    onProgress?.invoke(dp)
                    continue
                }

                val partFile = File(targetDir, "${spec.fileName}.part")
                val existingBytes = if (partFile.isFile) partFile.length() else 0L
                val reqBuilder = Request.Builder().url(spec.url)
                if (existingBytes > 0L) {
                    reqBuilder.addHeader("Range", "bytes=$existingBytes-")
                }

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        if (resp.code == 416 && partFile.isFile) {
                            partFile.delete()
                            throw IllegalStateException("續傳偏移錯誤，請重試下載")
                        }
                        throw IllegalStateException("下載失敗 (${spec.fileName}): HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("伺服器未回傳內容")
                    val appendMode = resp.code == 206 && existingBytes > 0L
                    var written = if (appendMode) existingBytes else 0L
                    val startNs = System.nanoTime()
                    var sinceStart = 0L
                    val buf = ByteArray(128 * 1024)
                    var lastEmitMs = 0L

                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (appendMode) raf.seek(existingBytes) else raf.setLength(0L)
                        body.byteStream().use { input ->
                            while (true) {
                                if (cancelFlag.get()) throw CancellationException("下載已取消")
                                val r = input.read(buf)
                                if (r == -1) break
                                raf.write(buf, 0, r)
                                written += r
                                sinceStart += r

                                val nowMs = System.nanoTime() / 1_000_000L
                                if (nowMs - lastEmitMs >= 150L) {
                                    val elapsedSec = ((System.nanoTime() - startNs) / 1e9).coerceAtLeast(0.05)
                                    val dp = MarianDownloadProgress(
                                        pack = pack,
                                        isDownloading = true,
                                        currentFileName = spec.fileName,
                                        downloadedBytes = completedBefore + written,
                                        totalBytes = totalExpected,
                                        speedBytesPerSec = (sinceStart / elapsedSec).toLong()
                                    )
                                    emitProgress(dp)
                                    onProgress?.invoke(dp)
                                    lastEmitMs = nowMs
                                }
                            }
                        }
                    }

                    if (finalFile.exists()) finalFile.delete()
                    check(partFile.renameTo(finalFile)) { "無法儲存 MarianMT 檔案：${spec.fileName}" }
                    completedBefore += finalFile.length()
                }
            }

            check(pack.isDownloaded(modelsRootDir)) { "MarianMT 語言包下載不完整：${pack.displayNameZh}" }
            refreshInstalledPacks()
            val doneDp = MarianDownloadProgress(
                pack = pack,
                isDownloading = false,
                downloadedBytes = totalExpected,
                totalBytes = totalExpected
            )
            emitProgress(doneDp)
            onProgress?.invoke(doneDp)
            Result.success(targetDir)
        } catch (ce: CancellationException) {
            emitProgress(MarianDownloadProgress(pack = pack, isDownloading = false, error = "下載已取消"))
            Result.failure(ce)
        } catch (e: Exception) {
            emitProgress(MarianDownloadProgress(pack = pack, isDownloading = false, error = e.message ?: "下載失敗"))
            Result.failure(e)
        }
    }

    suspend fun downloadAllPacks(): Result<Int> = withContext(Dispatchers.IO) {
        if (!batchDownloadMutex.tryLock()) {
            return@withContext Result.failure(IllegalStateException("全套 MarianMT 語言包正在下載中"))
        }
        batchCancelFlag.set(false)
        val packs = MarianModelPack.entries
        val totalAllBytes = packs.sumOf { it.totalApproxBytes }
        var completedBefore = 0L
        var doneCount = 0
        try {
            refreshInstalledPacks()
            val already = _installedPacks.value
            for (pack in packs) {
                if (pack in already && pack.isDownloaded(modelsRootDir)) {
                    doneCount++
                    completedBefore += pack.totalApproxBytes
                    _batchDownloadState.value = MarianBatchDownloadState(
                        isDownloading = true,
                        completedCount = doneCount,
                        totalCount = packs.size,
                        currentPack = pack,
                        downloadedBytes = completedBefore,
                        totalBytes = totalAllBytes
                    )
                    continue
                }
                if (batchCancelFlag.get()) throw CancellationException("下載已取消")
                val baseBefore = completedBefore
                val activeDone = doneCount
                val res = downloadPack(pack) { dp ->
                    _batchDownloadState.value = MarianBatchDownloadState(
                        isDownloading = true,
                        completedCount = activeDone,
                        totalCount = packs.size,
                        currentPack = pack,
                        downloadedBytes = (baseBefore + dp.downloadedBytes).coerceAtMost(totalAllBytes),
                        totalBytes = totalAllBytes,
                        speedBytesPerSec = dp.speedBytesPerSec
                    )
                }
                if (res.isFailure) {
                    val err = res.exceptionOrNull()
                    if (err is CancellationException || batchCancelFlag.get()) {
                        throw CancellationException("下載已取消")
                    }
                    throw err ?: IllegalStateException("下載 ${pack.shortBadgeZh} 失敗")
                }
                doneCount++
                completedBefore += pack.totalApproxBytes
            }
            refreshInstalledPacks()
            _batchDownloadState.value = MarianBatchDownloadState(
                isDownloading = false,
                completedCount = doneCount,
                totalCount = packs.size,
                downloadedBytes = totalAllBytes,
                totalBytes = totalAllBytes
            )
            Result.success(doneCount)
        } catch (ce: CancellationException) {
            _batchDownloadState.value = MarianBatchDownloadState(
                isDownloading = false,
                completedCount = doneCount,
                totalCount = packs.size,
                downloadedBytes = completedBefore,
                totalBytes = totalAllBytes,
                error = "下載已取消"
            )
            Result.failure(ce)
        } catch (e: Exception) {
            _batchDownloadState.value = MarianBatchDownloadState(
                isDownloading = false,
                completedCount = doneCount,
                totalCount = packs.size,
                downloadedBytes = completedBefore,
                totalBytes = totalAllBytes,
                error = e.message ?: "全套下載失敗"
            )
            Result.failure(e)
        } finally {
            batchDownloadMutex.unlock()
        }
    }

    suspend fun deletePack(pack: MarianModelPack): Boolean {
        sessionMutex.withLock {
            loadedSessions.remove(pack)?.close()
        }
        val ok = withContext(Dispatchers.IO) {
            val dir = File(File(modelsRootDir, "marian"), pack.id)
            runCatching { dir.deleteRecursively() }.getOrDefault(false)
        }
        synchronized(cacheLock) { lruCache.clear() }
        refreshInstalledPacks()
        return ok
    }

    suspend fun deleteAllPacks(): Int {
        sessionMutex.withLock {
            loadedSessions.values.forEach { runCatching { it.close() } }
            loadedSessions.clear()
        }
        val removed = withContext(Dispatchers.IO) {
            var count = 0
            for (pack in MarianModelPack.entries) {
                val dir = File(File(modelsRootDir, "marian"), pack.id)
                if (dir.exists() && runCatching { dir.deleteRecursively() }.getOrDefault(false)) {
                    count++
                }
            }
            count
        }
        synchronized(cacheLock) { lruCache.clear() }
        refreshInstalledPacks()
        _batchDownloadState.value = MarianBatchDownloadState()
        return removed
    }

    suspend fun warmUp(
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8)
    ) {
        val installed = _installedPacks.value
        if (installed.isEmpty()) return
        val srcBase = if (sourceHint == CohereLanguage.AUTO) {
            if (targetLanguage == TargetLanguage.EN) "zh" else "en"
        } else {
            sourceHint.code
        }
        val tgtBase = targetLanguage.code.lowercase().substringBefore('-').let { if (it == "cmn") "zh" else it }
        when (val plan = planRoute(srcBase, tgtBase, targetLanguage, installed)) {
            is MarianRoutePlan.Direct -> runCatching { getOrLoadSession(plan.pack, numThreads) }
            is MarianRoutePlan.PivotViaEnglish -> {
                runCatching { getOrLoadSession(plan.firstPack, numThreads) }
                runCatching { getOrLoadSession(plan.secondPack, numThreads) }
            }
            else -> Unit
        }
    }

    suspend fun translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        convertChineseToTraditional: Boolean = true,
        isInterim: Boolean = false,
        numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8),
        bypassCache: Boolean = false,
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.Default) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            return@withContext TranslationOutput("", sourceLanguage.code, "MarianMT 離線", 0f)
        }

        val detection = OfflineLanguageDetector.detect(clean, sourceLanguage)
        val srcBase = detection.baseCode
        val tgtBase = targetLanguage.code.lowercase().substringBefore('-').let { if (it == "cmn") "zh" else it }

        val forceTwFlag = targetLanguage == TargetLanguage.ZH_TW || convertChineseToTraditional
        val cacheKey = "$srcBase|${targetLanguage.code}|$forceTwFlag|$glossaryHash|$clean"
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey]?.let { return@withContext it }
            }
        }

        val installed = _installedPacks.value.ifEmpty { refreshInstalledPacks() }
        val plan = planRoute(srcBase, tgtBase, targetLanguage, installed)

        val out: TranslationOutput = when (plan) {
            MarianRoutePlan.SameLanguage -> {
                val outText = when {
                    targetLanguage == TargetLanguage.ZH_TW ->
                        OpenCcResourceLoader.toTraditional(clean)
                    targetLanguage == TargetLanguage.ZH_CN ->
                        TraditionalToSimplifiedMap.toSimplified(clean)
                    else -> clean
                }
                TranslationOutput(
                    translatedText = outText,
                    detectedSourceLanguageCode = srcBase,
                    usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                    detectedConfidence = detection.confidence
                )
            }

            is MarianRoutePlan.MissingPacks -> {
                val reason = plan.unsupportedReason ?: run {
                    val names = plan.recommendedPacks.joinToString(" + ") { it.shortBadgeZh }
                    "尚未下載所需 MarianMT 離線語言包（$names），請至「模型與設定 → MarianMT 極速離線翻譯」一鍵下載"
                }
                throw IllegalStateException(reason)
            }

            is MarianRoutePlan.Direct -> {
                val session = getOrLoadSession(plan.pack, numThreads)
                val rawOut = runChunked(
                    session = session,
                    text = clean,
                    targetPrefixTag = plan.prefixTag,
                    targetBase = tgtBase,
                    isInterim = isInterim
                )
                val finalOut = postProcessChinese(rawOut, targetLanguage, convertChineseToTraditional)
                val label = if (srcBase == "la") "${plan.pack.shortBadgeZh} (拉丁備援)" else plan.pack.shortBadgeZh
                TranslationOutput(
                    translatedText = finalOut,
                    detectedSourceLanguageCode = srcBase,
                    usedBackendLabel = label,
                    detectedConfidence = detection.confidence
                )
            }

            is MarianRoutePlan.PivotViaEnglish -> {
                val s1 = getOrLoadSession(plan.firstPack, numThreads)
                val englishPivot = runChunked(
                    session = s1,
                    text = clean,
                    targetPrefixTag = null,
                    targetBase = "en",
                    isInterim = isInterim
                )
                if (englishPivot.isBlank()) {
                    TranslationOutput("", srcBase, "${plan.firstPack.shortBadgeZh} 樞紐", detection.confidence)
                } else {
                    val s2 = getOrLoadSession(plan.secondPack, numThreads)
                    val rawOut = runChunked(
                        session = s2,
                        text = englishPivot,
                        targetPrefixTag = plan.secondPrefixTag,
                        targetBase = tgtBase,
                        isInterim = isInterim
                    )
                    val finalOut = postProcessChinese(rawOut, targetLanguage, convertChineseToTraditional)
                    val pivotLabel = if (srcBase == "la") {
                        "MarianMT 拉丁備援 ($srcBase→en→$tgtBase)"
                    } else {
                        "MarianMT 樞紐 ($srcBase→en→$tgtBase)"
                    }
                    TranslationOutput(
                        translatedText = finalOut,
                        detectedSourceLanguageCode = srcBase,
                        usedBackendLabel = pivotLabel,
                        detectedConfidence = detection.confidence
                    )
                }
            }
        }

        if (!isInterim && !bypassCache && out.translatedText.isNotBlank()) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = out
            }
        }
        out
    }

    private fun runChunked(
        session: MarianOnnxSession,
        text: String,
        targetPrefixTag: String?,
        targetBase: String,
        isInterim: Boolean
    ): String {
        val normalized = ScriptLanguageResolver.normalizeForTranslation(text)
        val chunks = ScriptLanguageResolver.splitForHttpChunks(normalized, MAX_CHARS_PER_CHUNK)
        val maxTokens = if (isInterim) 40 else 80
        val sb = StringBuilder(text.length * 2)
        for (chunk in chunks) {
            val trimmed = chunk.trim()
            if (trimmed.isEmpty()) continue
            val translated = session.translateChunk(trimmed, targetPrefixTag = targetPrefixTag, maxNewTokens = maxTokens)
            if (translated.isNotEmpty()) {
                if (sb.isNotEmpty() && targetBase != "zh" && targetBase != "ja") {
                    sb.append(' ')
                }
                sb.append(translated)
            }
        }
        return sb.toString().trim()
    }

    private fun postProcessChinese(
        raw: String,
        targetLanguage: TargetLanguage,
        convertChineseToTraditional: Boolean
    ): String {
        return when {
            targetLanguage == TargetLanguage.ZH_TW -> OpenCcResourceLoader.toTraditional(raw)
            targetLanguage == TargetLanguage.ZH_CN -> TraditionalToSimplifiedMap.toSimplified(raw)
            else -> raw
        }
    }

    private suspend fun getOrLoadSession(pack: MarianModelPack, numThreads: Int): MarianOnnxSession {
        return sessionMutex.withLock {
            loadedSessions[pack]?.let { return@withLock it }
            val paths = pack.resolvePaths(modelsRootDir)
                ?: throw IllegalStateException("找不到 ${pack.displayNameZh} 的模型檔案")
            val sessionThreads = numThreads.coerceIn(2, 4)
            val created = withContext(Dispatchers.IO) {
                MarianOnnxSession(paths = paths, numThreads = sessionThreads, label = pack.shortBadgeZh)
            }
            loadedSessions[pack] = created
            created
        }
    }

    private fun emitProgress(dp: MarianDownloadProgress) {
        _downloadProgress.update { it + (dp.pack to dp) }
    }

    val hasLoadedSessions: Boolean
        get() = synchronized(loadedSessions) { loadedSessions.isNotEmpty() }

    fun unload() {
        close()
    }

    override fun close() {
        synchronized(loadedSessions) {
            loadedSessions.values.forEach { runCatching { it.close() } }
            loadedSessions.clear()
        }
    }

    companion object {
        private const val MAX_LOADED_SESSIONS = 3
        private const val MAX_CACHE_ENTRIES = 256
        private const val MAX_CHARS_PER_CHUNK = 240

        /**
         * Resolves target language prefix tag for `opus-mt-en-mul` (and optional `en-zh`).
         * Note: `opus-mt-en-mul` does not include `>>kor<<`; Korean output uses NLLB-200 or online fallback.
         */
        fun enMulTargetTag(targetLanguage: TargetLanguage): String? = when (targetLanguage) {
            TargetLanguage.ZH_TW -> ">>cmn_Hant<<"
            TargetLanguage.ZH_CN -> ">>cmn_Hans<<"
            TargetLanguage.JA -> ">>jpn<<"
            TargetLanguage.FR -> ">>fra<<"
            TargetLanguage.DE -> ">>deu<<"
            TargetLanguage.ES -> ">>spa<<"
            TargetLanguage.IT -> ">>ita<<"
            TargetLanguage.PT -> ">>por<<"
            TargetLanguage.NL -> ">>nld<<"
            TargetLanguage.PL -> ">>pol<<"
            TargetLanguage.EL -> ">>ell<<"
            TargetLanguage.VI -> ">>vie<<"
            TargetLanguage.AR -> ">>ara<<"
            TargetLanguage.EN, TargetLanguage.KO, TargetLanguage.LA -> null
        }

        fun planRoute(
            sourceBase: String,
            targetBase: String,
            targetLanguage: TargetLanguage,
            installedPacks: Set<MarianModelPack>
        ): MarianRoutePlan {
            val src = sourceBase.lowercase().substringBefore('-').let { if (it == "cmn") "zh" else it }
            val tgt = targetBase.lowercase().substringBefore('-').let { if (it == "cmn") "zh" else it }
            if (src == tgt) return MarianRoutePlan.SameLanguage
            if (tgt == "la") {
                return MarianRoutePlan.MissingPacks(
                    recommendedPacks = emptyList(),
                    unsupportedReason = "MarianMT 暫無翻譯成拉丁文的專包，輸出拉丁文請使用 Google 線上直譯或內建 GPU GGUF"
                )
            }

            // 1. Direct English -> Target
            if (src == "en") {
                if (tgt == "zh") {
                    if (MarianModelPack.EN_ZH in installedPacks) {
                        // opus-mt-en-zh outputs fluent Chinese without mandatory prefix; OpenCC converts to zh-TW cleanly
                        return MarianRoutePlan.Direct(MarianModelPack.EN_ZH, prefixTag = null)
                    }
                    if (MarianModelPack.EN_MUL in installedPacks) {
                        return MarianRoutePlan.Direct(MarianModelPack.EN_MUL, prefixTag = enMulTargetTag(targetLanguage))
                    }
                    return MarianRoutePlan.MissingPacks(listOf(MarianModelPack.EN_ZH))
                }
                if (tgt == "ko") {
                    return MarianRoutePlan.MissingPacks(
                        recommendedPacks = emptyList(),
                        unsupportedReason = "MarianMT 暫無內建英→韓專包，輸出韓文時請改用「NLLB-200 15 語模型」或「智慧直譯」"
                    )
                }
                val tag = enMulTargetTag(targetLanguage)
                if (tag != null) {
                    if (MarianModelPack.EN_MUL in installedPacks) {
                        return MarianRoutePlan.Direct(MarianModelPack.EN_MUL, prefixTag = tag)
                    }
                    return MarianRoutePlan.MissingPacks(listOf(MarianModelPack.EN_MUL))
                }
            }

            // 2. Direct Source -> English
            if (tgt == "en") {
                val preferredDirect = when (src) {
                    "zh" -> MarianModelPack.ZH_EN
                    "ja" -> MarianModelPack.JA_EN
                    "ko" -> MarianModelPack.KO_EN
                    "it" -> MarianModelPack.IT_EN
                    "la" -> MarianModelPack.MUL_EN
                    else -> MarianModelPack.MUL_EN
                }
                if (preferredDirect in installedPacks) {
                    return MarianRoutePlan.Direct(preferredDirect, prefixTag = null)
                }
                if (MarianModelPack.MUL_EN in installedPacks) {
                    return MarianRoutePlan.Direct(MarianModelPack.MUL_EN, prefixTag = null)
                }
                val rec = if (preferredDirect == MarianModelPack.MUL_EN) listOf(MarianModelPack.MUL_EN)
                else listOf(preferredDirect)
                return MarianRoutePlan.MissingPacks(rec)
            }

            // 2b. Direct Chinese -> Japanese (single-hop, skips English pivot)
            if (src == "zh" && tgt == "ja" && MarianModelPack.OPUS_TC_BIG_ZH_JA in installedPacks) {
                return MarianRoutePlan.Direct(MarianModelPack.OPUS_TC_BIG_ZH_JA, prefixTag = null)
            }

            // 3. Two-hop pivot: Source -> English -> Target
            if (tgt == "ko") {
                return MarianRoutePlan.MissingPacks(
                    recommendedPacks = emptyList(),
                    unsupportedReason = "MarianMT 暫無內建英→韓專包，輸出韓文時請改用「NLLB-200 15 語模型」或「智慧直譯」"
                )
            }
            val firstPreferred = when (src) {
                "zh" -> MarianModelPack.ZH_EN
                "ja" -> MarianModelPack.JA_EN
                "ko" -> MarianModelPack.KO_EN
                "it" -> MarianModelPack.IT_EN
                "la" -> MarianModelPack.MUL_EN
                else -> MarianModelPack.MUL_EN
            }
            val firstInstalled = when {
                firstPreferred in installedPacks -> firstPreferred
                MarianModelPack.MUL_EN in installedPacks -> MarianModelPack.MUL_EN
                else -> null
            }

            val secondInstalled: Pair<MarianModelPack, String?>? = when {
                tgt == "zh" && MarianModelPack.EN_ZH in installedPacks -> MarianModelPack.EN_ZH to null
                MarianModelPack.EN_MUL in installedPacks && enMulTargetTag(targetLanguage) != null ->
                    MarianModelPack.EN_MUL to enMulTargetTag(targetLanguage)
                else -> null
            }

            if (firstInstalled != null && secondInstalled != null) {
                return MarianRoutePlan.PivotViaEnglish(
                    firstPack = firstInstalled,
                    secondPack = secondInstalled.first,
                    secondPrefixTag = secondInstalled.second
                )
            }

            val missing = ArrayList<MarianModelPack>(2)
            if (firstInstalled == null) missing.add(firstPreferred)
            if (secondInstalled == null) {
                missing.add(if (tgt == "zh") MarianModelPack.EN_ZH else MarianModelPack.EN_MUL)
            }
            return MarianRoutePlan.MissingPacks(missing)
        }
    }
}

fun MarianModelPack.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    MarianModelPack.EN_ZH -> com.cohere.transcribe.core.pickText(lang, "英文 → 中文 (MarianMT INT8 • 主力推薦)", "English → Chinese (MarianMT INT8 • Primary)", "英語 → 中国語 (MarianMT INT8・推奨)", "영어 → 중국어 (MarianMT INT8 • 권장)", "英文 → 中文 (MarianMT INT8 • 主力推荐)")
    MarianModelPack.ZH_EN -> com.cohere.transcribe.core.pickText(lang, "中文 → 英文 (MarianMT INT8 • 主力推薦)", "Chinese → English (MarianMT INT8 • Primary)", "中国語 → 英語 (MarianMT INT8・推奨)", "중국어 → 영어 (MarianMT INT8 • 권장)", "中文 → 英文 (MarianMT INT8 • 主力推荐)")
    MarianModelPack.MUL_EN -> com.cohere.transcribe.core.pickText(lang, "多語言 → 英文 (MarianMT INT8 • 樞紐必備)", "Multilingual → English (MarianMT INT8 • Pivot)", "多言語 → 英語 (MarianMT INT8・中継用)", "다국어 → 영어 (MarianMT INT8 • 피벗)", "多语言 → 英文 (MarianMT INT8 • 枢纽必备)")
    MarianModelPack.EN_MUL -> com.cohere.transcribe.core.pickText(lang, "英文 → 多語言 (MarianMT INT8 • 13 語擴充)", "English → Multilingual (MarianMT INT8 • 13 Langs)", "英語 → 多言語 (MarianMT INT8・13言語)", "영어 → 다국어 (MarianMT INT8 • 13개 언어)", "英文 → 多语言 (MarianMT INT8 • 13 语扩充)")
    MarianModelPack.JA_EN -> com.cohere.transcribe.core.pickText(lang, "日文 → 英文 (MarianMT INT8 • 日語專精)", "Japanese → English (MarianMT INT8 • Dedicated)", "日本語 → 英語 (MarianMT INT8・日本語特化)", "일본어 → 영어 (MarianMT INT8 • 일본어 전용)", "日文 → 英文 (MarianMT INT8 • 日语专精)")
    MarianModelPack.KO_EN -> com.cohere.transcribe.core.pickText(lang, "韓文 → 英文 (MarianMT INT8 • 韓語專精)", "Korean → English (MarianMT INT8 • Dedicated)", "韓国語 → 英語 (MarianMT INT8・韓国語特化)", "한국어 → 영어 (MarianMT INT8 • 한국어 전용)", "韩文 → 英文 (MarianMT INT8 • 韩语专精)")
    MarianModelPack.IT_EN -> com.cohere.transcribe.core.pickText(lang, "義大利文 → 英文 (MarianMT INT8 • 義語專精)", "Italian → English (MarianMT INT8 • Dedicated)", "イタリア語 → 英語 (MarianMT INT8・特化)", "이탈리아어 → 영어 (MarianMT INT8 • 전용)", "意大利文 → 英文 (MarianMT INT8 • 意语专精)")
    MarianModelPack.OPUS_TC_BIG_ZH_JA -> com.cohere.transcribe.core.pickText(lang, "中文 → 日文 (MarianMT INT8 • 單跳直譯)", "Chinese → Japanese (MarianMT INT8 • Direct)", "中国語 → 日本語 (MarianMT INT8・直訳)", "중국어 → 일본어 (MarianMT INT8 • 직역)", "中文 → 日文 (MarianMT INT8 • 单跳直译)")
}

fun MarianModelPack.subtitle(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    MarianModelPack.EN_ZH -> com.cohere.transcribe.core.pickText(lang, "約 114 MB • 6 層極速神經翻譯，內建 OpenCC 台灣繁中轉換", "~114 MB • 6-layer fast neural MT with OpenCC Traditional Chinese", "約 114 MB • 6層高速神経翻訳（OpenCC 繁体字対応）", "약 114 MB • 6계층 고속 신경망 번역 (OpenCC 번체 지원)", "约 114 MB • 6 层极速神经翻译，内置 OpenCC 转换")
    MarianModelPack.ZH_EN -> com.cohere.transcribe.core.pickText(lang, "約 114 MB • 支援繁／簡中文即時極速翻成英文", "~114 MB • Fast Traditional/Simplified Chinese to English", "約 114 MB • 中国語→英語を高速翻訳", "약 114 MB • 중국어 → 영어 실시간 초고속 번역", "约 114 MB • 支持繁／简中文实时极速翻成英文")
    MarianModelPack.MUL_EN -> com.cohere.transcribe.core.pickText(lang, "約 112 MB • 支援日／韓／法／德／西／義／越／阿等語系翻英，並可串接英→中", "~112 MB • Translates JA/KO/FR/DE/ES/IT/VI/AR to EN (pivots to ZH)", "約 112 MB • 日/韓/欧米言語→英語、英→中と中継可能", "약 112 MB • 일/한/유럽어 → 영어 (EN→ZH 피벗 가능)", "约 112 MB • 支持日／韩／法／德／西／意／越／阿等语系翻英")
    MarianModelPack.EN_MUL -> com.cohere.transcribe.core.pickText(lang, "約 112 MB • 支援翻成繁簡中／日／法／德／西／義／葡／荷／波／希／越／阿", "~112 MB • Translates EN to 13 languages incl. ZH/JA/FR/DE/ES", "約 112 MB • 英→中/日/仏/独/西/伊など13言語に対応", "약 112 MB • 영어 → 중/일/프/독/스 등 13개 언어 지원", "约 112 MB • 支持翻成繁简中／日／法／德／西／意／葡／荷／波／希／越／阿")
    MarianModelPack.JA_EN -> com.cohere.transcribe.core.pickText(lang, "約 110 MB • 專為日文優化，搭配「英→中」可達極速高品質日翻中", "~110 MB • Dedicated Japanese model; pivots cleanly with EN→ZH", "約 110 MB • 日本語特化モデル（英→中との連携で高速日→中）", "약 110 MB • 일본어 특화 (EN→ZH와 연결해 고속 일→중)", "约 110 MB • 专为日文优化，搭配「英→中」可达极速日翻中")
    MarianModelPack.KO_EN -> com.cohere.transcribe.core.pickText(lang, "約 114 MB • 專為韓文優化，搭配「英→中」可達極速高品質韓翻中", "~114 MB • Dedicated Korean model; pivots cleanly with EN→ZH", "約 114 MB • 韓国語特化モデル（英→中との連携で高速韓→中）", "약 114 MB • 한국어 특화 (EN→ZH와 연결해 고속 한→중)", "约 114 MB • 专为韩文优化，搭配「英→中」可达极速韩翻中")
    MarianModelPack.IT_EN -> com.cohere.transcribe.core.pickText(lang, "約 131 MB • 專為義大利文優化（大幅改善專有名詞誤譯），搭配「英→中」極速義翻中", "~131 MB • Dedicated Italian model (fixes mul-en proper noun errors); pivots with EN→ZH", "約 131 MB • イタリア語特化モデル（英→中と連携）", "약 131 MB • 이탈리아어 특화 (EN→ZH와 연결해 고속 이→중)", "约 131 MB • 专为意大利文优化（改善专有名词误译），搭配「英→中」极速意翻中")
    MarianModelPack.OPUS_TC_BIG_ZH_JA -> com.cohere.transcribe.core.pickText(lang, "約 267 MB • 中文直接翻日文（免經英文中轉）", "~267 MB • Direct Chinese to Japanese (skips English pivot)", "約 267 MB • 中国語→日本語（英語中継なし）", "약 267 MB • 중국어 → 일본어 직역 (영어 피벗 없음)", "约 267 MB • 中文直接翻日文（免经英文中转）")
}

fun MarianModelPack.shortBadge(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    MarianModelPack.EN_ZH -> "MarianMT " + com.cohere.transcribe.core.LocalizedLanguageNames.pairLabel("en", "zh", lang)
    MarianModelPack.ZH_EN -> "MarianMT " + com.cohere.transcribe.core.LocalizedLanguageNames.pairLabel("zh", "en", lang)
    MarianModelPack.MUL_EN -> "MarianMT " + com.cohere.transcribe.core.pickText(lang, "多語→英", "MUL→EN", "多言語→英", "다국어→영", "多语→英")
    MarianModelPack.EN_MUL -> "MarianMT " + com.cohere.transcribe.core.pickText(lang, "英→多語", "EN→MUL", "英→多言語", "영→다국어", "英→多语")
    MarianModelPack.JA_EN -> "MarianMT " + com.cohere.transcribe.core.LocalizedLanguageNames.pairLabel("ja", "en", lang)
    MarianModelPack.KO_EN -> "MarianMT " + com.cohere.transcribe.core.LocalizedLanguageNames.pairLabel("ko", "en", lang)
    MarianModelPack.IT_EN -> "MarianMT " + com.cohere.transcribe.core.LocalizedLanguageNames.pairLabel("it", "en", lang)
    MarianModelPack.OPUS_TC_BIG_ZH_JA -> "MarianMT " + com.cohere.transcribe.core.LocalizedLanguageNames.pairLabel("zh", "ja", lang)
}
