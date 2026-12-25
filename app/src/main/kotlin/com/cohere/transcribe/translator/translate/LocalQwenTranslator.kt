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
    private val MULTI_NL_REGEX = Regex("\\n{2,}")
    private val LINE_BREAK_REGEX = Regex("[\\r\\n]+")
    private val MULTI_SPACE_REGEX = Regex(" {2,}")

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
     * with a concise system prompt and protection against contradicting non-Latin hints.
     */
    fun buildNonThinkingTranslationPrompt(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        strictRetry: Boolean = false
    ): String {
        val targetDesc = targetLanguageEnglishName(targetLanguage)
        val systemInstruction = when {
            strictRetry && targetLanguage == TargetLanguage.ZH_TW ->
                "你是專業字幕翻譯員。請將以下句子完整翻譯成現代白話的台灣繁體中文，嚴禁保留英文、日文或韓文原文，只輸出中文譯文。"
            strictRetry && targetLanguage == TargetLanguage.ZH_CN ->
                "你是专业字幕翻译员。请将以下句子完整翻译成现代白话的简体中文，严禁保留外语原文，只输出中文译文。"
            strictRetry ->
                "You are a subtitle translator. Translate the entire text into natural $targetDesc. Do not copy the source language. Output only the translation."
            targetLanguage == TargetLanguage.ZH_TW ->
                "將以下外語字幕翻譯成自然口語的台灣繁體中文。只輸出繁體中文譯文，不要解釋。"
            targetLanguage == TargetLanguage.ZH_CN ->
                "将以下外语字幕翻译成自然口语的简体中文。只输出简体中文译文，不要解释。"
            else ->
                "Translate the following subtitle into natural $targetDesc. Output only the $targetDesc translation, no explanations."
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

    fun computeMaxTokens(text: String, targetLanguage: TargetLanguage): Int {
        val isCjkTarget = targetLanguage == TargetLanguage.ZH_TW ||
            targetLanguage == TargetLanguage.ZH_CN ||
            targetLanguage == TargetLanguage.JA ||
            targetLanguage == TargetLanguage.KO
        val asciiLetters = text.count { it in 'a'..'z' || it in 'A'..'Z' }
        val nonWs = text.count { !it.isWhitespace() }.coerceAtLeast(1)
        return if (isCjkTarget && asciiLetters * 2 >= nonWs) {
            (text.length + 28).coerceIn(48, 160)
        } else {
            (text.length * 2 + 32).coerceIn(48, 192)
        }
    }

    /**
     * Strips any leaked `<think>` blocks, chat special tokens, wrapping markdown fences,
     * and trailing extra paragraphs so subtitle lines stay crisp.
     */
    fun cleanTranslationOutput(raw: String): String {
        var cleaned = raw
            .replace("\r\n", "\n")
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
        if (cleaned.contains("\n\n")) {
            val firstParagraph = cleaned.split(MULTI_NL_REGEX)
                .firstOrNull { it.isNotBlank() }
                ?.trim()
            if (!firstParagraph.isNullOrEmpty()) {
                cleaned = firstParagraph
            }
        }
        return cleaned
            .replace(LINE_BREAK_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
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
            .setCtxSize(512)
            .setBatchSize(256)
            .setUbatchSize(256)
            .setThreads(threads)
            .setThreadsBatch(threads)
            // Disable busy-wait polling to avoid stealing Dimensity 9200 big-core cycles from ASR/UI
            .setPoll(0)
            .setPollBatch(0)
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
        cancelToken: CancellationToken = CancellationToken(),
        strictRetry: Boolean = false,
        usePromptCache: Boolean = true,
        onPartialText: ((String) -> Unit)? = null
    ): String {
        check(!closed) { "QwenLlamaSession 已關閉" }
        val clean = text.trim()
        if (clean.isEmpty()) return ""

        val prompt = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = clean,
            sourceHint = sourceHint,
            targetLanguage = targetLanguage,
            strictRetry = strictRetry
        )
        val maxTokens = QwenPromptHelper.computeMaxTokens(clean, targetLanguage)
        val inferParams = InferenceParameters(prompt)
            .withCachePrompt(usePromptCache && !strictRetry)
            .withNPredict(maxTokens)
            .withTemperature(0.0f)
            .withTopK(1)
            .withRepeatPenalty(1.05f)
            .withRepeatLastN(32)
            .withTMaxPredictMs(if (isInterim) 2_000 else 10_000)
            // Do NOT include "\n\n" here: a leading blank line after </think>\n\n would abort at token 1
            .withStopStrings("<|im_end|>", "<|endoftext|>", "<|im_start|>")

        val rawBuf = StringBuilder(clean.length * 2)
        var lastEmittedLen = 0
        var lastEmittedText = ""
        var lastEmitNs = 0L

        try {
            model.generate(inferParams).use { iterable ->
                val iter = iterable.iterator()
                while (iter.hasNext()) {
                    if (cancelToken.isCancelled) {
                        iter.cancel()
                        break
                    }
                    val out = iter.next()
                    if (!out.text.isNullOrEmpty()) {
                        rawBuf.append(out.text)
                    }
                    val rawNormalized = rawBuf.toString().replace("\r\n", "\n")
                    val cleaned = QwenPromptHelper.cleanTranslationOutput(rawNormalized)
                    val firstNonWs = rawNormalized.indexOfFirst { !it.isWhitespace() }
                    val doubleNl = rawNormalized.indexOf("\n\n")
                    if (cleaned.isNotEmpty() && firstNonWs >= 0 && doubleNl > firstNonWs) {
                        iter.cancel()
                        if (onPartialText != null && cleaned != lastEmittedText) {
                            onPartialText.invoke(cleaned)
                            lastEmittedText = cleaned
                            lastEmittedLen = cleaned.length
                        }
                        break
                    }
                    if (onPartialText != null && cleaned.isNotEmpty() && cleaned != lastEmittedText) {
                        val nowNs = System.nanoTime()
                        if (
                            lastEmittedLen == 0 ||
                            cleaned.length - lastEmittedLen >= 2 ||
                            nowNs - lastEmitNs >= PARTIAL_EMIT_INTERVAL_NS
                        ) {
                            onPartialText.invoke(cleaned)
                            lastEmittedText = cleaned
                            lastEmittedLen = cleaned.length
                            lastEmitNs = nowNs
                        }
                    }
                    if (out.stop) {
                        break
                    }
                }
            }
        } finally {
            cancelToken.reset()
        }

        val finalCleaned = QwenPromptHelper.cleanTranslationOutput(rawBuf.toString())
        if (onPartialText != null && finalCleaned.isNotEmpty() && finalCleaned != lastEmittedText) {
            onPartialText.invoke(finalCleaned)
        }
        return finalCleaned
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { model.close() }
    }

    companion object {
        private const val PARTIAL_EMIT_INTERVAL_NS = 60_000_000L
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
        isInterim: Boolean = false,
        detectedSourceOverride: String? = null,
        detectedConfidenceOverride: Float? = null,
        onPartialTranslation: ((String) -> Unit)? = null
    ): TranslationOutput = withContext(Dispatchers.Default) {
        val current = session
            ?: throw IllegalStateException("尚未載入 Qwen3.5 本機模型，請至「設定 → 本機 Qwen3.5 離線翻譯模型」下載並載入")
        val clean = text.trim()
        if (clean.isEmpty()) {
            return@withContext TranslationOutput("", sourceHint.code, current.label, 0f)
        }

        val resolvedDetectedCode = detectedSourceOverride?.takeIf { it.isNotBlank() } ?: when {
            ScriptLanguageResolver.isPureChineseCandidate(clean, sourceHint) -> "zh"
            ScriptLanguageResolver.detectByScript(clean) != null ->
                ScriptLanguageResolver.detectByScript(clean)!!.code
            sourceHint != CohereLanguage.AUTO && !ScriptLanguageResolver.isPureLatinForNonLatinHint(clean, sourceHint) ->
                sourceHint.code
            else -> "auto"
        }
        val resolvedConfidence = detectedConfidenceOverride
            ?: if (resolvedDetectedCode != "auto") 0.9f else 0.7f

        val activeId = _snapshot.value.activeVariant?.id.orEmpty()
        val cacheKey = "$activeId|${sourceHint.code}|$resolvedDetectedCode|${targetLanguage.code}|$clean"
        synchronized(cacheLock) {
            lruCache[cacheKey]?.let {
                onPartialTranslation?.invoke(it.translatedText)
                return@withContext it
            }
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
                val addSpace = needsSpaceJoin(targetLanguage)
                for (chunk in chunks) {
                    if (cancelToken.isCancelled) throw CancellationException("翻譯已取消")
                    val piece = chunk.trim()
                    if (piece.isEmpty()) continue
                    val prefix = sb.toString()
                    val emitCombined: ((String) -> Unit)? = if (onPartialTranslation != null) {
                        { partialChunk ->
                            val merged = when {
                                prefix.isEmpty() -> partialChunk
                                partialChunk.isEmpty() -> prefix
                                addSpace -> "$prefix $partialChunk"
                                else -> "$prefix$partialChunk"
                            }
                            if (merged.isNotBlank()) {
                                onPartialTranslation(merged)
                            }
                        }
                    } else {
                        null
                    }

                    var out = current.translateChunk(
                        text = piece,
                        sourceHint = sourceHint,
                        targetLanguage = targetLanguage,
                        isInterim = isInterim,
                        cancelToken = cancelToken,
                        strictRetry = false,
                        usePromptCache = true,
                        onPartialText = emitCombined
                    )

                    val needsRetry = !cancelToken.isCancelled &&
                        (out.isBlank() || ScriptLanguageResolver.looksUntranslated(piece, out, resolvedDetectedCode, targetLanguage.code))
                    if (needsRetry) {
                        val retryOut = current.translateChunk(
                            text = piece,
                            sourceHint = sourceHint,
                            targetLanguage = targetLanguage,
                            isInterim = isInterim,
                            cancelToken = cancelToken,
                            strictRetry = true,
                            usePromptCache = false,
                            onPartialText = emitCombined
                        )
                        if (retryOut.isNotBlank()) {
                            val retryLooksBad = ScriptLanguageResolver.looksUntranslated(
                                piece, retryOut, resolvedDetectedCode, targetLanguage.code
                            )
                            if (out.isBlank() || !retryLooksBad) {
                                out = retryOut
                            }
                        }
                    }

                    if (out.isNotEmpty()) {
                        if (sb.isNotEmpty() && addSpace) {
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

        if (cancelToken.isCancelled) {
            throw CancellationException("翻譯已取消")
        }
        if (combined.isBlank()) {
            throw IllegalStateException("Qwen3.5 未回傳譯文（可能超時或輸入過短）")
        }

        val output = TranslationOutput(
            translatedText = combined,
            detectedSourceLanguageCode = resolvedDetectedCode,
            usedBackendLabel = current.label,
            detectedConfidence = resolvedConfidence
        )
        if (!isInterim) {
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
