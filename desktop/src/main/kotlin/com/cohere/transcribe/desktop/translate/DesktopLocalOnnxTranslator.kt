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
 * Resolved ONNX files for a local multilingual seq2seq translation model (`NLLB-200` or `M2M100`).
 */
data class LocalTranslationModelPaths(
    val encoderFile: File,
    val decoderMergedFile: File,
    val tokenizerJsonFile: File,
    val layoutLabel: String
) {
    fun existsAll(): Boolean =
        encoderFile.isFile && decoderMergedFile.isFile && tokenizerJsonFile.isFile

    companion object {
        private val ENCODER_NAMES = listOf(
            "encoder_model_quantized.onnx",
            "encoder_model_int8.onnx",
            "encoder_model_uint8.onnx",
            "encoder_model_q4.onnx",
            "encoder_model_fp16.onnx",
            "encoder_model.onnx"
        )
        private val DECODER_MERGED_NAMES = listOf(
            "decoder_model_merged_quantized.onnx",
            "decoder_model_merged_int8.onnx",
            "decoder_model_merged_uint8.onnx",
            "decoder_model_merged_q4.onnx",
            "decoder_model_merged_fp16.onnx",
            "decoder_model_merged.onnx"
        )

        fun resolveFromDirectory(dir: File): LocalTranslationModelPaths? {
            if (!dir.isDirectory) return null
            val tok = File(dir, "tokenizer.json").takeIf { it.isFile } ?: return null
            val searchDirs = listOf(dir, File(dir, "onnx"))

            var enc: File? = null
            for (d in searchDirs) {
                enc = ENCODER_NAMES.asSequence().map { File(d, it) }.firstOrNull { it.isFile }
                if (enc != null) break
            }
            if (enc == null) return null

            var dec: File? = null
            for (d in searchDirs) {
                dec = DECODER_MERGED_NAMES.asSequence().map { File(d, it) }.firstOrNull { it.isFile }
                if (dec != null) break
            }
            if (dec == null) return null

            return LocalTranslationModelPaths(
                encoderFile = enc,
                decoderMergedFile = dec,
                tokenizerJsonFile = tok,
                layoutLabel = "${enc.name} + ${dec.name}"
            )
        }
    }
}

/**
 * Built-in downloadable and custom importable local ONNX translation models supporting all 15 target languages.
 */
enum class LocalTranslationModelVariant(
    val id: String,
    val displayNameZh: String,
    val subtitleZh: String,
    val shortBadgeZh: String,
    val totalApproxBytes: Long,
    val isBuiltInDownload: Boolean,
    val files: List<DesktopModelFileSpec>
) {
    NLLB_200_DISTILLED_600M_INT8(
        id = "nllb_200_600m_int8",
        displayNameZh = "Meta NLLB-200 Distilled 600M (INT8 高精準推薦)",
        subtitleZh = "支援全部 15 種目標語言離線互譯 • 翻譯自然度最佳（約 870 MB，免網路、免裝外部軟體）",
        shortBadgeZh = "本機 NLLB-600M 離線",
        totalApproxBytes = 911_957_478L,
        isBuiltInDownload = true,
        files = listOf(
            DesktopModelFileSpec(
                fileName = "encoder_model_quantized.onnx",
                url = "https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/main/onnx/encoder_model_quantized.onnx",
                expectedSizeBytes = 419_120_483L
            ),
            DesktopModelFileSpec(
                fileName = "decoder_model_merged_quantized.onnx",
                url = "https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/main/onnx/decoder_model_merged_quantized.onnx",
                expectedSizeBytes = 475_505_771L
            ),
            DesktopModelFileSpec(
                fileName = "tokenizer.json",
                url = "https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/main/tokenizer.json",
                expectedSizeBytes = 17_331_224L
            )
        )
    ),
    M2M100_418M_INT8(
        id = "m2m100_418m_int8",
        displayNameZh = "Meta M2M100 418M (INT8 極速輕量)",
        subtitleZh = "支援全部 15 種目標語言離線互譯 • CPU 解碼速度更快、佔用更小（約 610 MB）",
        shortBadgeZh = "本機 M2M100-418M 離線",
        totalApproxBytes = 639_973_075L,
        isBuiltInDownload = true,
        files = listOf(
            DesktopModelFileSpec(
                fileName = "encoder_model_quantized.onnx",
                url = "https://huggingface.co/Xenova/m2m100_418M/resolve/main/onnx/encoder_model_quantized.onnx",
                expectedSizeBytes = 287_856_370L
            ),
            DesktopModelFileSpec(
                fileName = "decoder_model_merged_quantized.onnx",
                url = "https://huggingface.co/Xenova/m2m100_418M/resolve/main/onnx/decoder_model_merged_quantized.onnx",
                expectedSizeBytes = 344_128_178L
            ),
            DesktopModelFileSpec(
                fileName = "tokenizer.json",
                url = "https://huggingface.co/Xenova/m2m100_418M/resolve/main/tokenizer.json",
                expectedSizeBytes = 7_988_527L
            )
        )
    ),
    CUSTOM_LOCAL_MT(
        id = "custom_local_mt",
        displayNameZh = "自訂本機翻譯 ONNX 資料夾",
        subtitleZh = "匯入已下載的 NLLB-200 或 M2M100 Optimum ONNX 目錄（含 encoder / decoder_merged / tokenizer.json）",
        shortBadgeZh = "本機自訂 ONNX 離線",
        totalApproxBytes = 0L,
        isBuiltInDownload = false,
        files = emptyList()
    );

    fun directory(rootDir: File = DesktopPlatform.translationModelsRootDir()): File {
        return File(rootDir, id).apply { mkdirs() }
    }

    fun isDownloaded(
        rootDir: File = DesktopPlatform.translationModelsRootDir(),
        customDirOverride: String = ""
    ): Boolean {
        val dir = resolveDir(rootDir, customDirOverride) ?: return false
        if (!dir.isDirectory) return false
        if (!isBuiltInDownload) {
            return LocalTranslationModelPaths.resolveFromDirectory(dir) != null
        }
        return files.all { spec ->
            val f = File(dir, spec.fileName)
            f.isFile && f.length() >= (spec.expectedSizeBytes * 99L / 100L)
        } && LocalTranslationModelPaths.resolveFromDirectory(dir) != null
    }

    fun downloadedBytes(
        rootDir: File = DesktopPlatform.translationModelsRootDir(),
        customDirOverride: String = ""
    ): Long {
        val dir = resolveDir(rootDir, customDirOverride) ?: return 0L
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    fun resolvePaths(
        rootDir: File = DesktopPlatform.translationModelsRootDir(),
        customDirOverride: String = ""
    ): LocalTranslationModelPaths? {
        val dir = resolveDir(rootDir, customDirOverride) ?: return null
        return LocalTranslationModelPaths.resolveFromDirectory(dir)
    }

    private fun resolveDir(rootDir: File, customDirOverride: String): File? {
        return if (!isBuiltInDownload) {
            customDirOverride.takeIf { it.isNotBlank() }?.let(::File)
        } else {
            File(rootDir, id)
        }
    }

    companion object {
        fun fromId(id: String): LocalTranslationModelVariant {
            return entries.firstOrNull { it.id == id } ?: NLLB_200_DISTILLED_600M_INT8
        }
    }
}

data class LocalTranslationDownloadProgress(
    val variant: LocalTranslationModelVariant,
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

/**
 * Resumable HTTP Range downloader for built-in NLLB-200 / M2M100 local ONNX translation models.
 */
class LocalTranslationModelDownloadManager(
    private val modelsRootDir: File = DesktopPlatform.translationModelsRootDir()
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _progress = MutableStateFlow<Map<LocalTranslationModelVariant, LocalTranslationDownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<LocalTranslationModelVariant, LocalTranslationDownloadProgress>> = _progress.asStateFlow()

    private val cancelFlags = mutableMapOf<LocalTranslationModelVariant, AtomicBoolean>()

    fun cancelDownload(variant: LocalTranslationModelVariant) {
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
        }
    }

    suspend fun downloadVariant(variant: LocalTranslationModelVariant): Result<File> = withContext(Dispatchers.IO) {
        if (!variant.isBuiltInDownload) {
            return@withContext Result.failure(IllegalArgumentException("此翻譯模型僅支援本地資料夾匯入"))
        }

        val cancelFlag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
            cancelFlags[variant] = cancelFlag
        }

        val targetDir = variant.directory(modelsRootDir)
        val totalExpected = variant.files.sumOf { it.expectedSizeBytes }

        val alreadyOnDisk = variant.files.sumOf { spec ->
            val finalFile = File(targetDir, spec.fileName)
            val partFile = File(targetDir, "${spec.fileName}.part")
            when {
                finalFile.isFile && finalFile.length() >= spec.expectedSizeBytes * 99L / 100L -> finalFile.length()
                partFile.isFile -> partFile.length()
                else -> 0L
            }
        }
        val requiredFreeBytes = (totalExpected - alreadyOnDisk).coerceAtLeast(0L) + 128L * 1024L * 1024L
        val availableBytes = targetDir.usableSpace
        if (availableBytes > 0L && availableBytes < requiredFreeBytes) {
            val msg = "磁碟空間不足：需要約 ${LatencyFormatter.formatBytes(requiredFreeBytes)}，目前可用 ${LatencyFormatter.formatBytes(availableBytes)}"
            updateProgress(
                LocalTranslationDownloadProgress(
                    variant = variant,
                    error = msg,
                    downloadedBytes = alreadyOnDisk,
                    totalBytes = totalExpected
                )
            )
            return@withContext Result.failure(IllegalStateException(msg))
        }

        try {
            var completedBeforeFile = 0L
            for (spec in variant.files) {
                if (cancelFlag.get()) throw CancellationException("下載已取消")

                val finalFile = File(targetDir, spec.fileName)
                if (finalFile.isFile && finalFile.length() >= spec.expectedSizeBytes * 99L / 100L) {
                    completedBeforeFile += finalFile.length()
                    updateProgress(
                        LocalTranslationDownloadProgress(
                            variant = variant,
                            isDownloading = true,
                            currentFileName = spec.fileName,
                            downloadedBytes = completedBeforeFile,
                            totalBytes = totalExpected
                        )
                    )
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
                    val body = resp.body ?: throw IllegalStateException("伺服器未回傳檔案內容")
                    val appendMode = resp.code == 206 && existingBytes > 0L
                    var writtenForFile = if (appendMode) existingBytes else 0L
                    val startNs = System.nanoTime()
                    var bytesSinceStart = 0L
                    val buf = ByteArray(128 * 1024)
                    var lastEmitMs = 0L

                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (appendMode) raf.seek(existingBytes) else raf.setLength(0L)
                        body.byteStream().use { input ->
                            while (true) {
                                if (cancelFlag.get()) throw CancellationException("下載已取消")
                                val read = input.read(buf)
                                if (read == -1) break
                                raf.write(buf, 0, read)
                                writtenForFile += read
                                bytesSinceStart += read

                                val nowMs = System.nanoTime() / 1_000_000L
                                if (nowMs - lastEmitMs >= 150L) {
                                    val elapsedSec = ((System.nanoTime() - startNs) / 1e9).coerceAtLeast(0.05)
                                    val speed = (bytesSinceStart / elapsedSec).toLong()
                                    updateProgress(
                                        LocalTranslationDownloadProgress(
                                            variant = variant,
                                            isDownloading = true,
                                            currentFileName = spec.fileName,
                                            downloadedBytes = completedBeforeFile + writtenForFile,
                                            totalBytes = totalExpected,
                                            speedBytesPerSec = speed
                                        )
                                    )
                                    lastEmitMs = nowMs
                                }
                            }
                        }
                    }

                    if (finalFile.exists()) finalFile.delete()
                    check(partFile.renameTo(finalFile)) { "無法儲存翻譯模型檔案：${spec.fileName}" }
                    completedBeforeFile += finalFile.length()
                }
            }

            check(LocalTranslationModelPaths.resolveFromDirectory(targetDir) != null) {
                "本機翻譯模型下載不完整或檔名不相符"
            }
            updateProgress(
                LocalTranslationDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = totalExpected,
                    totalBytes = totalExpected
                )
            )
            Result.success(targetDir)
        } catch (ce: CancellationException) {
            updateProgress(LocalTranslationDownloadProgress(variant = variant, isDownloading = false, error = "下載已取消"))
            Result.failure(ce)
        } catch (e: Exception) {
            updateProgress(
                LocalTranslationDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = variant.downloadedBytes(modelsRootDir),
                    totalBytes = totalExpected,
                    error = e.message ?: "下載失敗"
                )
            )
            Result.failure(e)
        }
    }

    fun deleteVariantFiles(variant: LocalTranslationModelVariant): Boolean {
        val dir = variant.directory(modelsRootDir)
        return runCatching {
            dir.listFiles()?.forEach { it.delete() }
            true
        }.getOrDefault(false)
    }

    private fun updateProgress(dp: LocalTranslationDownloadProgress) {
        _progress.update { it + (dp.variant to dp) }
    }
}

enum class Seq2SeqTagScheme {
    NLLB_200,
    M2M_100
}

/**
 * Low-level ONNX Runtime seq2seq inference engine for `NLLB-200` and `M2M100` (`M2M100ForConditionalGeneration`).
 *
 * Keeps cross-attention K/V tensors in native ORT memory across all decoding steps (zero float copies),
 * applies [DecoderRepetitionGuard] to prevent decoding loops, and supports all 15 target languages.
 */
class LocalOnnxTranslationEngine(
    val paths: LocalTranslationModelPaths,
    val numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8),
    val badgeLabel: String = "本機 ONNX 離線"
) : Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val tokenizer: HuggingFaceBpeTokenizer
    private val encoderSession: OrtSession
    private val decoderSession: OrtSession
    private val lock = Any()

    @Volatile
    private var closed = false

    val tagScheme: Seq2SeqTagScheme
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

    private var encIdsDirect: LongBuffer = ByteBuffer.allocateDirect(MAX_ENCODER_TOKENS * 8).order(ByteOrder.nativeOrder()).asLongBuffer()
    private var encMaskDirect: LongBuffer = ByteBuffer.allocateDirect(MAX_ENCODER_TOKENS * 8).order(ByteOrder.nativeOrder()).asLongBuffer()
    private val singleStepDirect: LongBuffer = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asLongBuffer()
    private val singleStepShape = longArrayOf(1L, 1L)
    private val prefillDirect: LongBuffer = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asLongBuffer()
    private val prefillShape = longArrayOf(1L, 2L)
    private var logitsScratch: FloatArray

    init {
        require(paths.existsAll()) { "缺少本機翻譯模型檔案：${paths.encoderFile.parent}" }
        tokenizer = HuggingFaceBpeTokenizer.fromFile(paths.tokenizerJsonFile)
        vocabSize = tokenizer.vocabSize

        tagScheme = when {
            tokenizer.tokenToId("eng_Latn") != null -> Seq2SeqTagScheme.NLLB_200
            tokenizer.tokenToId("__en__") != null -> Seq2SeqTagScheme.M2M_100
            else -> error("無法辨識翻譯模型語系標記格式（需為 NLLB-200 或 M2M100 tokenizer.json）")
        }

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
            "翻譯解碼器缺少 past_key_values.*.decoder.key 輸入：${decoderSession.inputNames}"
        }
        numLayers = pastKeyInputs.size

        val kvInfo = decoderSession.inputInfo["past_key_values.0.decoder.key"]?.info as? TensorInfo
            ?: error("無法讀取 past_key_values.0.decoder.key 張量資訊")
        require(kvInfo.shape.size == 4) { "預期 4D KV-cache 形狀，實際為 ${kvInfo.shape.contentToString()}" }
        numHeads = if (kvInfo.shape[1] > 0L) kvInfo.shape[1] else 16L
        headDim = if (kvInfo.shape[3] > 0L) kvInfo.shape[3] else 64L
        emptyPastShape = longArrayOf(1L, numHeads, 0L, headDim)

        decPastDecoderKeyNames = Array(numLayers) { "past_key_values.$it.decoder.key" }
        decPastDecoderValNames = Array(numLayers) { "past_key_values.$it.decoder.value" }
        decPastEncoderKeyNames = Array(numLayers) { "past_key_values.$it.encoder.key" }
        decPastEncoderValNames = Array(numLayers) { "past_key_values.$it.encoder.value" }

        presDecoderKeyNames = Array(numLayers) { "present.$it.decoder.key" }
        presDecoderValNames = Array(numLayers) { "present.$it.decoder.value" }
        presEncoderKeyNames = Array(numLayers) { "present.$it.encoder.key" }
        presEncoderValNames = Array(numLayers) { "present.$it.encoder.value" }

        logitsScratch = FloatArray(vocabSize.coerceAtLeast(256_256))

        // Quick 2-token warm-up so the first live subtitle doesn't pay cold ORT arena initialization
        runCatching {
            translateChunk("Hi", "en", isTraditionalSource = false, TargetLanguage.ZH_TW, maxNewTokens = 3)
        }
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

    fun resolveSourceTagTokenId(baseLangCode: String, isTraditionalChinese: Boolean): Int {
        val tag = when (tagScheme) {
            Seq2SeqTagScheme.NLLB_200 -> when (baseLangCode.lowercase().substringBefore('-')) {
                "zh", "cmn" -> if (isTraditionalChinese) "zho_Hant" else "zho_Hans"
                "en" -> "eng_Latn"
                "ja" -> "jpn_Jpan"
                "ko" -> "kor_Hang"
                "fr" -> "fra_Latn"
                "de" -> "deu_Latn"
                "es" -> "spa_Latn"
                "it" -> "ita_Latn"
                "pt" -> "por_Latn"
                "nl" -> "nld_Latn"
                "pl" -> "pol_Latn"
                "el" -> "ell_Grek"
                "vi" -> "vie_Latn"
                "ar" -> "arb_Arab"
                else -> "eng_Latn"
            }
            Seq2SeqTagScheme.M2M_100 -> when (baseLangCode.lowercase().substringBefore('-')) {
                "zh", "cmn" -> "__zh__"
                "en" -> "__en__"
                "ja" -> "__ja__"
                "ko" -> "__ko__"
                "fr" -> "__fr__"
                "de" -> "__de__"
                "es" -> "__es__"
                "it" -> "__it__"
                "pt" -> "__pt__"
                "nl" -> "__nl__"
                "pl" -> "__pl__"
                "el" -> "__el__"
                "vi" -> "__vi__"
                "ar" -> "__ar__"
                else -> "__en__"
            }
        }
        return tokenizer.tokenToId(tag)
            ?: error("模型詞表缺少來源語言標記：$tag")
    }

    fun resolveTargetTagTokenId(targetLanguage: TargetLanguage): Int {
        // NLLB-200's zho_Hans has vastly cleaner training data than zho_Hant;
        // for ZH_TW we decode via zho_Hans and apply OpenCC Taiwan conversion afterwards!
        val tag = when (tagScheme) {
            Seq2SeqTagScheme.NLLB_200 -> when (targetLanguage) {
                TargetLanguage.ZH_TW -> "zho_Hans"
                TargetLanguage.ZH_CN -> "zho_Hans"
                TargetLanguage.EN -> "eng_Latn"
                TargetLanguage.JA -> "jpn_Jpan"
                TargetLanguage.KO -> "kor_Hang"
                TargetLanguage.FR -> "fra_Latn"
                TargetLanguage.DE -> "deu_Latn"
                TargetLanguage.ES -> "spa_Latn"
                TargetLanguage.IT -> "ita_Latn"
                TargetLanguage.PT -> "por_Latn"
                TargetLanguage.NL -> "nld_Latn"
                TargetLanguage.PL -> "pol_Latn"
                TargetLanguage.EL -> "ell_Grek"
                TargetLanguage.VI -> "vie_Latn"
                TargetLanguage.AR -> "arb_Arab"
                TargetLanguage.LA -> throw UnsupportedOperationException("NLLB-200 不支援輸出拉丁文")
            }
            Seq2SeqTagScheme.M2M_100 -> when (targetLanguage) {
                TargetLanguage.ZH_TW, TargetLanguage.ZH_CN -> "__zh__"
                TargetLanguage.EN -> "__en__"
                TargetLanguage.JA -> "__ja__"
                TargetLanguage.KO -> "__ko__"
                TargetLanguage.FR -> "__fr__"
                TargetLanguage.DE -> "__de__"
                TargetLanguage.ES -> "__es__"
                TargetLanguage.IT -> "__it__"
                TargetLanguage.PT -> "__pt__"
                TargetLanguage.NL -> "__nl__"
                TargetLanguage.PL -> "__pl__"
                TargetLanguage.EL -> "__el__"
                TargetLanguage.VI -> "__vi__"
                TargetLanguage.AR -> "__ar__"
                TargetLanguage.LA -> throw UnsupportedOperationException("M2M100-418M 不支援輸出拉丁文")
            }
        }
        return tokenizer.tokenToId(tag)
            ?: error("模型詞表缺少目標語言標記：$tag")
    }

    fun translate(
        text: String,
        configuredSource: CohereLanguage,
        targetLanguage: TargetLanguage,
        convertChineseToTraditional: Boolean = true,
        isInterim: Boolean = false
    ): TranslationOutput {
        val clean = text.trim()
        if (clean.isEmpty()) {
            return TranslationOutput("", configuredSource.code, badgeLabel, 0f)
        }

        val detection = OfflineLanguageDetector.detect(clean, configuredSource)
        val targetBase = targetLanguage.code.lowercase().substringBefore('-')
            .let { if (it == "cmn") "zh" else it }
        if (detection.baseCode == "la" || targetBase == "la") {
            throw UnsupportedOperationException("NLLB-200 / M2M100 離線模型不支援拉丁文，請改用聖歌對齊、Google 直譯或內建 GPU GGUF")
        }

        if (detection.baseCode == targetBase) {
            val outText = if (targetLanguage == TargetLanguage.ZH_TW) {
                OpenCcResourceLoader.toTraditional(clean)
            } else if (targetLanguage == TargetLanguage.ZH_CN) {
                TraditionalToSimplifiedMap.toSimplified(clean)
            } else {
                clean
            }
            return TranslationOutput(
                translatedText = outText,
                detectedSourceLanguageCode = detection.baseCode,
                usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                detectedConfidence = detection.confidence
            )
        }

        val normalizedInput = ScriptLanguageResolver.normalizeForTranslation(clean)
        val chunks = ScriptLanguageResolver.splitForHttpChunks(normalizedInput, MAX_CHARS_PER_CHUNK)
        val sb = StringBuilder(clean.length * 2)
        val maxTokensCap = if (isInterim) 48 else 128

        for (chunk in chunks) {
            val trimmedChunk = chunk.trim()
            if (trimmedChunk.isEmpty()) continue
            val preparedChunk = if (tagScheme == Seq2SeqTagScheme.M2M_100 && detection.baseCode == "zh") {
                // M2M100 __zh__ vocabulary is primarily Simplified Chinese
                TraditionalToSimplifiedMap.toSimplified(trimmedChunk)
            } else {
                trimmedChunk
            }
            val part = translateChunk(
                chunkText = preparedChunk,
                sourceBaseCode = detection.baseCode,
                isTraditionalSource = detection.isTraditionalChinese,
                targetLanguage = targetLanguage,
                maxNewTokens = maxTokensCap
            )
            if (part.isNotEmpty()) {
                if (sb.isNotEmpty() && needsSpaceJoin(targetBase)) {
                    sb.append(' ')
                }
                sb.append(part)
            }
        }

        var finalText = sb.toString().trim()
        if (targetLanguage == TargetLanguage.ZH_TW) {
            // Always convert zho_Hans / __zh__ output into Taiwan Traditional Chinese for ZH_TW
            finalText = OpenCcResourceLoader.toTraditional(finalText)
        } else if (targetLanguage == TargetLanguage.ZH_CN && convertChineseToTraditional) {
            // Keep Simplified Chinese when user explicitly requested ZH_CN
        }

        return TranslationOutput(
            translatedText = finalText,
            detectedSourceLanguageCode = detection.baseCode,
            usedBackendLabel = badgeLabel,
            detectedConfidence = detection.confidence
        )
    }

    private fun needsSpaceJoin(targetBase: String): Boolean {
        return targetBase != "zh" && targetBase != "ja"
    }

    private fun translateChunk(
        chunkText: String,
        sourceBaseCode: String,
        isTraditionalSource: Boolean,
        targetLanguage: TargetLanguage,
        maxNewTokens: Int
    ): String = synchronized(lock) {
        check(!closed) { "LocalOnnxTranslationEngine 已關閉" }

        val srcTagId = resolveSourceTagTokenId(sourceBaseCode, isTraditionalSource)
        val tgtTagId = resolveTargetTagTokenId(targetLanguage)
        val eosId = tokenizer.eosId

        val rawSubwords = tokenizer.encode(chunkText)
        if (rawSubwords.isEmpty()) return ""

        val cappedCount = min(rawSubwords.size, MAX_ENCODER_TOKENS - 2)

        // Input sequence: [srcLangId, ...subwords..., eosId] in reusable direct native LongBuffers
        val encLen = cappedCount + 2
        if (encIdsDirect.capacity() < encLen) {
            encIdsDirect = ByteBuffer.allocateDirect(encLen * 8).order(ByteOrder.nativeOrder()).asLongBuffer()
            encMaskDirect = ByteBuffer.allocateDirect(encLen * 8).order(ByteOrder.nativeOrder()).asLongBuffer()
        }
        encIdsDirect.clear()
        encMaskDirect.clear()
        encIdsDirect.put(srcTagId.toLong())
        encMaskDirect.put(1L)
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

            // Step 0 (prefill): feed [decoder_start_token_id (=2), targetLangId]
            prefillDirect.clear()
            prefillDirect.put(eosId.toLong())
            prefillDirect.put(tgtTagId.toLong())
            prefillDirect.flip()
            val decMap = HashMap<String, OnnxTensor>(numLayers * 4 + 6)

            OnnxTensor.createTensor(env, prefillDirect, prefillShape).use { prefillIdsTensor ->
                decMap["encoder_attention_mask"] = encMaskTensor
                decMap["input_ids"] = prefillIdsTensor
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
            var nextId = argmaxAtLastPosition(firstLogits)

            // Cache the 24 cross-attention encoder K/V tensors computed during prefill
            val crossKeyTensors = Array(numLayers) { layer ->
                pRes.get(presEncoderKeyNames[layer]).get() as OnnxTensor
            }
            val crossValTensors = Array(numLayers) { layer ->
                pRes.get(presEncoderValNames[layer]).get() as OnnxTensor
            }

            val generatedIds = ArrayList<Int>(min(tokenBudget, 128))
            var activeDecoderKvHolder: OrtSession.Result = pRes

            for (step in 0 until tokenBudget) {
                if (nextId == eosId) break
                generatedIds.add(nextId)

                // Always guard seq2seq decoding loops so CPU never wastes cycles repeating tokens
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
                            activeDecoderKvHolder.get(presDecoderKeyNames[layer]).get() as OnnxTensor
                        decMap[decPastDecoderValNames[layer]] =
                            activeDecoderKvHolder.get(presDecoderValNames[layer]).get() as OnnxTensor
                        decMap[decPastEncoderKeyNames[layer]] = crossKeyTensors[layer]
                        decMap[decPastEncoderValNames[layer]] = crossValTensors[layer]
                    }
                    decoderSession.run(decMap)
                }

                // Release previous step's self-KV result (never close prefillResult here; it owns cross K/V!)
                if (prevStepResult != null && prevStepResult !== pRes) {
                    prevStepResult?.close()
                }
                prevStepResult = stepRes
                activeDecoderKvHolder = stepRes

                val stepLogits = stepRes.get("logits").orElse(null) as? OnnxTensor
                    ?: stepRes.get(0) as OnnxTensor
                nextId = argmaxAtLastPosition(stepLogits)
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

    private fun argmaxAtLastPosition(logitsTensor: OnnxTensor): Int {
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
            // Disallow <pad>=1 and <unk>=3 during greedy generation
            if (i == 1 || i == 3) continue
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
        private const val MAX_CHARS_PER_CHUNK = 240
        private const val MAX_ENCODER_TOKENS = 256
    }
}

data class LocalMtEngineSnapshot(
    val activeVariant: LocalTranslationModelVariant? = null,
    val activeLabel: String = "",
    val isLoading: Boolean = false,
    val loadError: String? = null
)

/**
 * Thread-safe manager + LRU-cached translator for local ONNX translation models on Desktop.
 */
class DesktopLocalOnnxTranslator(
    private val modelsRootDir: File = DesktopPlatform.translationModelsRootDir()
) : Closeable {
    private val loadMutex = Mutex()

    @Volatile
    private var engine: LocalOnnxTranslationEngine? = null

    private val _snapshot = MutableStateFlow(LocalMtEngineSnapshot())
    val snapshot: StateFlow<LocalMtEngineSnapshot> = _snapshot.asStateFlow()

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationOutput>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    val isLoaded: Boolean get() = engine != null

    suspend fun loadModel(
        variant: LocalTranslationModelVariant,
        numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8),
        customDirOverride: String = ""
    ): Result<LocalOnnxTranslationEngine> = loadMutex.withLock {
        val paths = variant.resolvePaths(modelsRootDir, customDirOverride)
        if (paths == null || !variant.isDownloaded(modelsRootDir, customDirOverride)) {
            val err = "找不到 ${variant.displayNameZh} 的完整模型檔案，請先至「模型與設定」下載"
            _snapshot.update { it.copy(isLoading = false, loadError = err) }
            return Result.failure(IllegalStateException(err))
        }
        _snapshot.update { it.copy(isLoading = true, loadError = null) }
        return try {
            val created = withContext(Dispatchers.IO) {
                engine?.close()
                engine = null
                LocalOnnxTranslationEngine(
                    paths = paths,
                    numThreads = numThreads,
                    badgeLabel = variant.shortBadgeZh
                )
            }
            engine = created
            synchronized(cacheLock) { lruCache.clear() }
            val schemeName = if (created.tagScheme == Seq2SeqTagScheme.NLLB_200) "NLLB-200" else "M2M100"
            _snapshot.value = LocalMtEngineSnapshot(
                activeVariant = variant,
                activeLabel = "$schemeName (${numThreads}T CPU)",
                isLoading = false,
                loadError = null
            )
            Result.success(created)
        } catch (t: Throwable) {
            _snapshot.value = LocalMtEngineSnapshot(
                activeVariant = null,
                activeLabel = "",
                isLoading = false,
                loadError = t.message ?: "本機翻譯模型載入失敗"
            )
            Result.failure(t)
        }
    }

    suspend fun unloadModel() = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            engine?.close()
            engine = null
        }
        synchronized(cacheLock) { lruCache.clear() }
        _snapshot.value = LocalMtEngineSnapshot()
    }

    suspend fun translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        convertChineseToTraditional: Boolean = true,
        isInterim: Boolean = false,
        bypassCache: Boolean = false,
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.Default) {
        val current = engine
            ?: throw IllegalStateException("尚未載入內建本機翻譯模型，請至「模型與設定 → 本機離線翻譯模型」下載並載入")
        val clean = text.trim()
        if (clean.isEmpty()) {
            return@withContext TranslationOutput("", sourceLanguage.code, current.badgeLabel, 0f)
        }

        val activeId = _snapshot.value.activeVariant?.id.orEmpty()
        val forceTwFlag = targetLanguage == TargetLanguage.ZH_TW || convertChineseToTraditional
        val cacheKey = "$activeId|${sourceLanguage.code}|${targetLanguage.code}|$forceTwFlag|$glossaryHash|$clean"
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey]?.let { return@withContext it }
            }
        }

        val out = current.translate(
            text = clean,
            configuredSource = sourceLanguage,
            targetLanguage = targetLanguage,
            convertChineseToTraditional = convertChineseToTraditional,
            isInterim = isInterim
        )
        if (!isInterim && !bypassCache && out.translatedText.isNotBlank()) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = out
            }
        }
        out
    }

    override fun close() {
        runCatching { engine?.close() }
        engine = null
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 256
    }
}

fun LocalTranslationModelVariant.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    LocalTranslationModelVariant.NLLB_200_DISTILLED_600M_INT8 -> com.cohere.transcribe.core.pickText(lang, "Meta NLLB-200 Distilled 600M (INT8 高精準推薦)", "Meta NLLB-200 Distilled 600M (INT8 Accurate)", "Meta NLLB-200 Distilled 600M (INT8 高精度)", "Meta NLLB-200 Distilled 600M (INT8 고정밀)", "Meta NLLB-200 Distilled 600M (INT8 高精准推荐)")
    LocalTranslationModelVariant.M2M100_418M_INT8 -> com.cohere.transcribe.core.pickText(lang, "Meta M2M100 418M (INT8 極速輕量)", "Meta M2M100 418M (INT8 Lightweight)", "Meta M2M100 418M (INT8 軽量高速)", "Meta M2M100 418M (INT8 경량 고속)", "Meta M2M100 418M (INT8 极速轻量)")
    LocalTranslationModelVariant.CUSTOM_LOCAL_MT -> com.cohere.transcribe.core.pickText(lang, "自訂本機翻譯 ONNX 資料夾", "Custom Local Translation ONNX Folder", "カスタム翻訳 ONNX フォルダ", "사용자 지정 로컬 번역 ONNX 폴더", "自定义本地翻译 ONNX 文件夹")
}

fun LocalTranslationModelVariant.subtitle(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    LocalTranslationModelVariant.NLLB_200_DISTILLED_600M_INT8 -> com.cohere.transcribe.core.pickText(lang, "支援全部 15 種目標語言離線互譯 • 翻譯自然度最佳（約 870 MB）", "All 15 target languages offline • Best quality (~870 MB)", "全15言語オフライン対応 • 自然な訳文（約 870 MB）", "15개 목표 언어 오프라인 지원 • 자연스러운 품질 (약 870 MB)", "支持全部 15 种目标语言离线互译 • 翻译自然度最佳（约 870 MB）")
    LocalTranslationModelVariant.M2M100_418M_INT8 -> com.cohere.transcribe.core.pickText(lang, "支援全部 15 種目標語言離線互譯 • CPU 解碼速度更快（約 610 MB）", "All 15 target languages offline • Faster CPU decode (~610 MB)", "全15言語オフライン対応 • CPU 高速デコード（約 610 MB）", "15개 목표 언어 오프라인 지원 • 빠른 CPU 디코드 (약 610 MB)", "支持全部 15 种目标语言离线互译 • CPU 解码更快（约 610 MB）")
    LocalTranslationModelVariant.CUSTOM_LOCAL_MT -> com.cohere.transcribe.core.pickText(lang, "匯入已下載的 NLLB-200 或 M2M100 Optimum ONNX 目錄", "Import an existing NLLB-200 or M2M100 ONNX directory", "ダウンロード済み NLLB-200 / M2M100 ONNX フォルダを読込", "다운로드한 NLLB-200 / M2M100 ONNX 폴더 가져오기", "导入已下载的 NLLB-200 或 M2M100 Optimum ONNX 目录")
}

fun LocalTranslationModelVariant.shortBadge(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    LocalTranslationModelVariant.NLLB_200_DISTILLED_600M_INT8 -> "NLLB-600M"
    LocalTranslationModelVariant.M2M100_418M_INT8 -> "M2M100-418M"
    LocalTranslationModelVariant.CUSTOM_LOCAL_MT -> com.cohere.transcribe.core.pickText(lang, "自訂 ONNX", "Custom ONNX", "カスタム ONNX", "커스텀 ONNX", "自定义 ONNX")
}
