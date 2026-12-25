package com.cohere.transcribe.translator.translate

import android.content.Context
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.ladenthin.llama.LlamaModel
import net.ladenthin.llama.args.FlashAttn
import net.ladenthin.llama.args.LoadMode
import net.ladenthin.llama.args.ReasoningFormat
import net.ladenthin.llama.callback.CancellationToken
import net.ladenthin.llama.parameters.InferenceParameters
import net.ladenthin.llama.parameters.ModelParameters
import java.io.Closeable
import java.io.File
import kotlin.coroutines.coroutineContext

data class QwenSessionSnapshot(
    val activeVariant: QwenLlmModelVariant? = null,
    val activeLabel: String = "",
    val isLoading: Boolean = false,
    val loadError: String? = null
)

/**
 * Pure-Kotlin prompt builder and output sanitizer for Qwen3.5 non-thinking subtitle translation.
 */
object QwenPromptHelper {
    private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val UNCLOSED_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
    private val SPECIAL_TAIL_REGEX = Regex("<\\|im_start\\|>[\\s\\S]*$")
    private val SPECIAL_TOKENS_REGEX = Regex("<\\|(?:im_end|endoftext|end)\\|>")

    fun targetLanguageEnglishName(target: TargetLanguage): String = when (target) {
        TargetLanguage.ZH_TW -> "Traditional Chinese (Taiwan, 繁體中文)"
        TargetLanguage.ZH_CN -> "Simplified Chinese (简体中文)"
        TargetLanguage.EN -> "English"
        TargetLanguage.JA -> "Japanese"
        TargetLanguage.KO -> "Korean"
        TargetLanguage.FR -> "French"
        TargetLanguage.DE -> "German"
        TargetLanguage.ES -> "Spanish"
        TargetLanguage.IT -> "Italian"
        TargetLanguage.PT -> "Portuguese"
        TargetLanguage.NL -> "Dutch"
        TargetLanguage.PL -> "Polish"
        TargetLanguage.EL -> "Greek"
        TargetLanguage.VI -> "Vietnamese"
        TargetLanguage.AR -> "Arabic"
    }

    fun sourceLanguageEnglishName(source: CohereLanguage): String = when (source) {
        CohereLanguage.AUTO -> "auto"
        CohereLanguage.ZH -> "Chinese"
        CohereLanguage.EN -> "English"
        CohereLanguage.JA -> "Japanese"
        CohereLanguage.KO -> "Korean"
        CohereLanguage.FR -> "French"
        CohereLanguage.DE -> "German"
        CohereLanguage.ES -> "Spanish"
        CohereLanguage.IT -> "Italian"
        CohereLanguage.PT -> "Portuguese"
        CohereLanguage.NL -> "Dutch"
        CohereLanguage.PL -> "Polish"
        CohereLanguage.EL -> "Greek"
        CohereLanguage.VI -> "Vietnamese"
        CohereLanguage.AR -> "Arabic"
    }

    /**
     * Formats the exact Qwen3.5 ChatML non-thinking template (`<think>\n\n</think>\n\n`)
     * so Qwen3.5 0.8B / 2B / 4B emit translations immediately without spending tokens thinking.
     */
    fun buildNonThinkingTranslationPrompt(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage
    ): String {
        val targetDesc = targetLanguageEnglishName(targetLanguage)
        val systemInstruction = if (sourceHint == CohereLanguage.AUTO) {
            "You are a fast, accurate subtitle translator. Detect the input language and translate the user's text faithfully and naturally into $targetDesc. Output ONLY the translated text without explanations, notes, or quotes."
        } else {
            val srcDesc = sourceLanguageEnglishName(sourceHint)
            "You are a fast, accurate subtitle translator. Translate the user's $srcDesc text faithfully and naturally into $targetDesc. Output ONLY the translated text without explanations, notes, or quotes."
        }
        return buildString {
            append("<|im_start|>system\n")
            append(systemInstruction)
            append("<|im_end|>\n")
            append("<|im_start|>user\n")
            append(text.trim())
            append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
            append("<think>\n\n</think>\n\n")
        }
    }

    /**
     * Strips any leaked `<think>` blocks, chat special tokens, or wrapping markdown fences.
     */
    fun cleanTranslationOutput(raw: String): String {
        var cleaned = raw
            .replace(THINK_BLOCK_REGEX, "")
            .replace(UNCLOSED_THINK_REGEX, "")
            .replace(SPECIAL_TAIL_REGEX, "")
            .replace(SPECIAL_TOKENS_REGEX, "")
            .trim()
        if (cleaned.startsWith("```") && cleaned.endsWith("```") && cleaned.length >= 6) {
            val inner = cleaned.removePrefix("```").removeSuffix("```").trim()
            val nl = inner.indexOf('\n')
            cleaned = if (nl in 1..12 && inner.substring(0, nl).all { it.isLetter() }) {
                inner.substring(nl + 1).trim()
            } else {
                inner
            }
        }
        return cleaned.trim()
    }
}

/**
 * Low-level `llama.cpp` session wrapping a single loaded Qwen3.5 GGUF model.
 */
class QwenLlamaSession(
    val modelFile: File,
    val numThreads: Int,
    val label: String
) : Closeable {
    private val model: LlamaModel

    @Volatile
    private var closed = false

    init {
        require(modelFile.isFile) { "找不到 GGUF 模型檔：${modelFile.absolutePath}" }
        val threads = numThreads.coerceIn(1, 8)
        val params = ModelParameters()
            .setModel(modelFile.absolutePath)
            .setCtxSize(1024)
            .setBatchSize(256)
            .setThreads(threads)
            .setThreadsBatch(threads)
            .setGpuLayers(0)
            .setParallel(1)
            .setLoadMode(LoadMode.MMAP)
            .setFlashAttn(FlashAttn.AUTO)
            .setReasoningFormat(ReasoningFormat.NONE)
            .setReasoningBudget(0)
            .skipWarmup()
        model = LlamaModel(params)
    }

    fun translateChunk(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        isInterim: Boolean = false,
        cancelToken: CancellationToken = CancellationToken()
    ): String {
        check(!closed) { "QwenLlamaSession 已關閉" }
        val clean = text.trim()
        if (clean.isEmpty()) return ""

        val prompt = QwenPromptHelper.buildNonThinkingTranslationPrompt(clean, sourceHint, targetLanguage)
        val maxTokens = (clean.length * 2 + 64).coerceIn(64, 256)
        val inferParams = InferenceParameters(prompt)
            .withCachePrompt(false)
            .withNPredict(maxTokens)
            .withTemperature(0.05f)
            .withTopK(20)
            .withTopP(0.9f)
            .withRepeatPenalty(1.08f)
            .withTMaxPredictMs(if (isInterim) 2_000 else 15_000)
            .withStopStrings("<|im_end|>", "<|endoftext|>", "<|im_start|>", "\n\n")

        val raw = model.complete(inferParams, cancelToken)
        return QwenPromptHelper.cleanTranslationOutput(raw)
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { model.close() }
    }
}

/**
 * Thread-safe manager and LRU-cached offline translator backed by Qwen3.5 (0.8B / 2B / 4B) GGUF
 * models running on-device via `net.ladenthin:llama-android` (`llama.cpp` ARMv8/ARMv9 NEON/i8mm).
 */
class LocalQwenTranslator(private val context: Context) : Closeable {
    private val loadMutex = Mutex()
    private val inferMutex = Mutex()

    @Volatile
    private var session: QwenLlamaSession? = null

    private val _snapshot = MutableStateFlow(QwenSessionSnapshot())
    val snapshot: StateFlow<QwenSessionSnapshot> = _snapshot.asStateFlow()

    val isLoaded: Boolean get() = session != null

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationOutput>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    suspend fun loadModel(
        variant: QwenLlmModelVariant,
        threads: Int,
        warningNotice: String? = null
    ): Result<String?> = loadMutex.withLock {
        val modelFile = variant.resolveModelFile(context)
        if (modelFile == null || !variant.isDownloaded(context)) {
            val err = "找不到 ${variant.displayNameZh} 的完整 GGUF 檔案，請先下載或匯入"
            _snapshot.update { it.copy(isLoading = false, loadError = err) }
            return Result.failure(IllegalStateException(err))
        }

        _snapshot.update { it.copy(isLoading = true, loadError = null) }
        return try {
            val created = withContext(Dispatchers.IO) {
                inferMutex.withLock {
                    session?.close()
                    session = null
                }
                val safeThreads = threads.coerceIn(1, 8)
                QwenLlamaSession(
                    modelFile = modelFile,
                    numThreads = safeThreads,
                    label = "${variant.shortBadgeZh}（${safeThreads}T）"
                )
            }
            session = created
            synchronized(cacheLock) { lruCache.clear() }
            _snapshot.value = QwenSessionSnapshot(
                activeVariant = variant,
                activeLabel = "${variant.shortBadgeZh} • ${threads.coerceIn(1, 8)}T CPU",
                isLoading = false,
                loadError = warningNotice
            )
            Result.success(warningNotice)
        } catch (oom: OutOfMemoryError) {
            val msg = "記憶體不足，無法載入 ${variant.shortBadgeZh}。建議改用 Qwen3.5 0.8B 或搭配 Cohere Nano 模型。"
            _snapshot.value = QwenSessionSnapshot(isLoading = false, loadError = msg)
            Result.failure(IllegalStateException(msg, oom))
        } catch (t: Throwable) {
            val msg = t.message?.takeIf { it.isNotBlank() } ?: "Qwen3.5 模型載入失敗"
            _snapshot.value = QwenSessionSnapshot(isLoading = false, loadError = msg)
            Result.failure(t)
        }
    }

    suspend fun unloadModel() = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            inferMutex.withLock {
                session?.close()
                session = null
            }
        }
        synchronized(cacheLock) { lruCache.clear() }
        _snapshot.value = QwenSessionSnapshot()
    }

    suspend fun translate(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        isInterim: Boolean = false
    ): TranslationOutput = withContext(Dispatchers.Default) {
        val current = session
            ?: throw IllegalStateException("尚未載入 Qwen3.5 本機模型，請至「設定 → 本機 Qwen3.5 離線翻譯模型」下載並載入")
        val clean = text.trim()
        if (clean.isEmpty()) {
            return@withContext TranslationOutput("", sourceHint.code, current.label, 0f)
        }

        val activeId = _snapshot.value.activeVariant?.id.orEmpty()
        val cacheKey = "$activeId|${sourceHint.code}|${targetLanguage.code}|$clean"
        synchronized(cacheLock) {
            lruCache[cacheKey]?.let { return@withContext it }
        }

        val normalized = ScriptLanguageResolver.normalizeForTranslation(clean)
        val chunks = ScriptLanguageResolver.splitForHttpChunks(normalized, MAX_CHUNK_CHARS)
        val cancelToken = CancellationToken()
        val jobHandle = coroutineContext.job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                cancelToken.cancel()
            }
        }

        val combined = try {
            inferMutex.withLock {
                val sb = StringBuilder(clean.length * 2)
                for (chunk in chunks) {
                    if (cancelToken.isCancelled) throw CancellationException("翻譯已取消")
                    val piece = chunk.trim()
                    if (piece.isEmpty()) continue
                    val out = current.translateChunk(
                        text = piece,
                        sourceHint = sourceHint,
                        targetLanguage = targetLanguage,
                        isInterim = isInterim,
                        cancelToken = cancelToken
                    )
                    if (out.isNotEmpty()) {
                        if (sb.isNotEmpty() && needsSpaceJoin(targetLanguage)) {
                            sb.append(' ')
                        }
                        sb.append(out)
                    }
                }
                sb.toString().trim()
            }
        } finally {
            jobHandle.dispose()
        }

        val detectedCode = when {
            ScriptLanguageResolver.isPureChineseCandidate(clean, sourceHint) -> "zh"
            ScriptLanguageResolver.detectByScript(clean) != null ->
                ScriptLanguageResolver.detectByScript(clean)!!.code
            sourceHint != CohereLanguage.AUTO -> sourceHint.code
            else -> "auto"
        }

        val output = TranslationOutput(
            translatedText = combined,
            detectedSourceLanguageCode = detectedCode,
            usedBackendLabel = current.label,
            detectedConfidence = if (detectedCode != "auto") 0.9f else 0.7f
        )
        if (!isInterim && combined.isNotBlank()) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = output
            }
        }
        output
    }

    private fun needsSpaceJoin(target: TargetLanguage): Boolean {
        return target != TargetLanguage.ZH_TW &&
            target != TargetLanguage.ZH_CN &&
            target != TargetLanguage.JA
    }

    override fun close() {
        runCatching { session?.close() }
        session = null
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 256
        private const val MAX_CHUNK_CHARS = 220
    }
}
