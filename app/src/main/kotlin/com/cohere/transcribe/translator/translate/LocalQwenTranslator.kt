package com.cohere.transcribe.translator.translate

import android.content.Context
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.translator.model.LlmPromptFamily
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
 * Pure-Kotlin prompt builder and output sanitizer for Qwen3 / Qwen3.5, LFM2.5, and Gemma 3
 * subtitle translation.
 */
object QwenPromptHelper {
    private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val UNCLOSED_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
    private val SPECIAL_TAIL_REGEX = Regex("(?:<\\|im_start\\|>|<start_of_turn>)[\\s\\S]*$")
    private val SPECIAL_TOKENS_REGEX = Regex("<\\|(?:im_end|endoftext|end|startoftext)\\|>|<end_of_turn>|<eos>|<bos>")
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
        TargetLanguage.LA -> "Latin"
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
        CohereLanguage.LA -> "Latin"
        CohereLanguage.PT -> "Portuguese"
        CohereLanguage.NL -> "Dutch"
        CohereLanguage.PL -> "Polish"
        CohereLanguage.EL -> "Greek"
        CohereLanguage.VI -> "Vietnamese"
        CohereLanguage.AR -> "Arabic"
    }

    fun detectPromptFamily(
        architecture: String?,
        chatTemplate: String?,
        fileName: String
    ): LlmPromptFamily {
        val arch = architecture.orEmpty().lowercase()
        val tpl = chatTemplate.orEmpty().lowercase()
        val name = fileName.lowercase()
        return when {
            arch.contains("gemma") || tpl.contains("<start_of_turn>") || name.contains("gemma") ->
                LlmPromptFamily.GEMMA_TURN
            arch.contains("lfm") || name.contains("lfm") ->
                LlmPromptFamily.CHATML_PLAIN
            arch.contains("qwen3") || tpl.contains("<think>") || name.contains("qwen3") ->
                LlmPromptFamily.QWEN_NON_THINKING
            else -> LlmPromptFamily.CHATML_PLAIN
        }
    }

    fun stopStringsForFamily(family: LlmPromptFamily): Array<String> = when (family) {
        LlmPromptFamily.GEMMA_TURN -> arrayOf("<end_of_turn>", "<eos>", "<start_of_turn>")
        LlmPromptFamily.QWEN_NON_THINKING, LlmPromptFamily.CHATML_PLAIN ->
            arrayOf("<|im_end|>", "<|endoftext|>", "<|im_start|>")
    }

    /**
     * Formats a source-language-invariant translation prompt for the target model family.
     * Note: BOS tokens (`<|startoftext|>`, `<bos>`) are omitted intentionally because `llama.cpp`
     * prepends BOS automatically when required by model metadata.
     */
    fun buildNonThinkingTranslationPrompt(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        strictRetry: Boolean = false,
        promptFamily: LlmPromptFamily = LlmPromptFamily.QWEN_NON_THINKING,
        glossaryHint: String = ""
    ): String {
        val targetDesc = targetLanguageEnglishName(targetLanguage)
        val cleanText = text.trim()
        val hintSuffix = if (glossaryHint.isNotBlank()) " $glossaryHint" else ""

        if (promptFamily == LlmPromptFamily.GEMMA_TURN) {
            val gemmaTarget = when (targetLanguage) {
                TargetLanguage.ZH_TW, TargetLanguage.ZH_CN -> "Chinese"
                else -> targetDesc
            }
            val escapedText = cleanText.replace('"', '\'')
            return buildString {
                append("<start_of_turn>user\n")
                if (strictRetry) {
                    append("Translate the following sentence into ")
                    append(gemmaTarget)
                    append(". Do not copy the original text.")
                    append(hintSuffix)
                    append(" Sentence: \"")
                    append(escapedText)
                    append("\"")
                } else {
                    append("Translate the text \"")
                    append(escapedText)
                    append("\" into ")
                    append(gemmaTarget)
                    append(".")
                    append(hintSuffix)
                }
                append("<end_of_turn>\n<start_of_turn>model\nThe ")
                append(gemmaTarget)
                append(" translation is:\n\n")
            }
        }

        val systemInstruction = when {
            strictRetry && targetLanguage == TargetLanguage.ZH_TW ->
                "你是專業字幕翻譯員。請將以下句子完整翻譯成現代白話的台灣繁體中文，嚴禁保留英文、日文或韓文原文，只輸出中文譯文。$hintSuffix"
            strictRetry && targetLanguage == TargetLanguage.ZH_CN ->
                "你是专业字幕翻译员。请将以下句子完整翻译成现代白话的简体中文，严禁保留外语原文，只输出中文译文。$hintSuffix"
            strictRetry ->
                "You are a subtitle translator. Translate the entire text into natural $targetDesc. Do not copy the source language. Output only the translation.$hintSuffix"
            targetLanguage == TargetLanguage.ZH_TW ->
                "將以下外語字幕翻譯成自然口語的台灣繁體中文。只輸出繁體中文譯文，不要解釋。$hintSuffix"
            targetLanguage == TargetLanguage.ZH_CN ->
                "将以下外语字幕翻译成自然口语的简体中文。只输出简体中文译文，不要解释。$hintSuffix"
            else ->
                "Translate the following subtitle into natural $targetDesc. Output only the $targetDesc translation, no explanations.$hintSuffix"
        }
        return buildString {
            append("<|im_start|>system\n")
            append(systemInstruction)
            append("<|im_end|>\n")
            append("<|im_start|>user\n")
            append(cleanText)
            append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
            if (promptFamily == LlmPromptFamily.QWEN_NON_THINKING) {
                append("<think>\n\n</think>\n\n")
            }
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
        cleaned = cleaned
            .replace(LINE_BREAK_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        if (cleaned.startsWith("**") && cleaned.endsWith("**") && cleaned.length > 4) {
            val inner = cleaned.substring(2, cleaned.length - 2)
            if (!inner.contains("**")) {
                cleaned = inner.trim()
            }
        }
        cleaned = when {
            cleaned.length > 2 && cleaned.startsWith('"') && cleaned.endsWith('"') &&
                cleaned.indexOf('"', 1) == cleaned.length - 1 ->
                cleaned.substring(1, cleaned.length - 1).trim()
            cleaned.length > 2 && cleaned.startsWith('“') && cleaned.endsWith('”') &&
                cleaned.indexOf('”', 1) == cleaned.length - 1 ->
                cleaned.substring(1, cleaned.length - 1).trim()
            else -> cleaned
        }
        return cleaned
    }
}

/**
 * Low-level `llama.cpp` session wrapping a single loaded GGUF model (LFM2.5, Gemma 3, Qwen3, Qwen3.5, or custom).
 */
class QwenLlamaSession(
    val modelFile: File,
    val numThreads: Int,
    val label: String,
    val promptFamily: LlmPromptFamily = LlmPromptFamily.QWEN_NON_THINKING,
    autoDetectFamily: Boolean = false
) : Closeable {
    private val model: LlamaModel
    val effectivePromptFamily: LlmPromptFamily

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
        effectivePromptFamily = if (autoDetectFamily) {
            val meta = runCatching { model.getModelMeta() }.getOrNull()
            QwenPromptHelper.detectPromptFamily(meta?.architecture, meta?.chatTemplate, modelFile.name)
        } else {
            promptFamily
        }
    }

    fun translateChunk(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        isInterim: Boolean = false,
        cancelToken: CancellationToken = CancellationToken(),
        strictRetry: Boolean = false,
        usePromptCache: Boolean = true,
        onPartialText: ((String) -> Unit)? = null,
        glossaryHint: String = ""
    ): String {
        check(!closed) { "QwenLlamaSession 已關閉" }
        val clean = text.trim()
        if (clean.isEmpty()) return ""

        val prompt = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = clean,
            sourceHint = sourceHint,
            targetLanguage = targetLanguage,
            strictRetry = strictRetry,
            promptFamily = effectivePromptFamily,
            glossaryHint = glossaryHint
        )
        val maxTokens = QwenPromptHelper.computeMaxTokens(clean, targetLanguage)
        val stops = QwenPromptHelper.stopStringsForFamily(effectivePromptFamily)
        val inferParams = InferenceParameters(prompt)
            .withCachePrompt(usePromptCache && !strictRetry)
            .withNPredict(maxTokens)
            .withTemperature(0.0f)
            .withTopK(1)
            .withRepeatPenalty(1.05f)
            .withRepeatLastN(32)
            .withTMaxPredictMs(if (isInterim) 2_000 else 10_000)
            // Do NOT include "\n\n" here: a leading blank line after assistant tag would abort at token 1
            .withStopStrings(*stops)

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

    fun warmUpPromptCache(targetLanguage: TargetLanguage) {
        if (closed) return
        val prompt = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "Hi",
            sourceHint = CohereLanguage.AUTO,
            targetLanguage = targetLanguage,
            strictRetry = false,
            promptFamily = effectivePromptFamily
        )
        val inferParams = InferenceParameters(prompt)
            .withCachePrompt(true)
            .withNPredict(1)
            .withTemperature(0.0f)
            .withTopK(1)
            .withTMaxPredictMs(1_500)
        runCatching {
            model.generate(inferParams).use { iterable ->
                val it = iterable.iterator()
                if (it.hasNext()) it.next()
            }
        }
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
 * Thread-safe manager and LRU-cached offline translator backed by Qwen3.5 (0.8B / 2B) or custom
 * GGUF models running on-device via `net.ladenthin:llama-android` (`llama.cpp`).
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
                    label = "${variant.shortBadgeZh}（${safeThreads}T）",
                    promptFamily = variant.promptFamily,
                    autoDetectFamily = (variant == QwenLlmModelVariant.CUSTOM_GGUF)
                ).also { newSession ->
                    // Pre-populate KV cache for the invariant system prompt so the first live subtitle avoids cold prefill
                    runCatching {
                        newSession.warmUpPromptCache(TargetLanguage.ZH_TW)
                    }
                }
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
            val msg = "記憶體不足，無法載入 ${variant.shortBadgeZh}。建議改用 MarianMT / Bergamot 或 Qwen3.5 0.8B 搭配 Cohere Nano 模型。"
            _snapshot.value = QwenSessionSnapshot(isLoading = false, loadError = msg)
            Result.failure(IllegalStateException(msg, oom))
        } catch (t: Throwable) {
            val msg = t.message?.takeIf { it.isNotBlank() } ?: "${variant.shortBadgeZh} 模型載入失敗"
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
        onPartialTranslation: ((String) -> Unit)? = null,
        bypassCache: Boolean = false,
        glossaryEntries: List<com.cohere.transcribe.core.GlossaryEntry> = emptyList(),
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.Default) {
        val current = session
            ?: throw IllegalStateException("尚未載入本機 LLM 模型，請至「設定 → 本機離線 LLM 翻譯模型」下載並載入")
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
        val effectiveHash = if (glossaryHash.isNotEmpty()) {
            glossaryHash
        } else {
            com.cohere.transcribe.core.GlossaryBiasing.glossaryHash(glossaryEntries)
        }
        val cacheKey = "$activeId|${sourceHint.code}|$resolvedDetectedCode|${targetLanguage.code}|$effectiveHash|$clean"
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey]?.let {
                    onPartialTranslation?.invoke(it.translatedText)
                    return@withContext it
                }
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
                    val termHint = com.cohere.transcribe.core.GlossaryBiasing.buildLlmTerminologyHint(
                        com.cohere.transcribe.core.GlossaryBiasing.matchTranslationTerms(piece, glossaryEntries)
                    )

                    var out = current.translateChunk(
                        text = piece,
                        sourceHint = sourceHint,
                        targetLanguage = targetLanguage,
                        isInterim = isInterim,
                        cancelToken = cancelToken,
                        strictRetry = false,
                        usePromptCache = termHint.isEmpty(),
                        onPartialText = emitCombined,
                        glossaryHint = termHint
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
                            onPartialText = emitCombined,
                            glossaryHint = termHint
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
            throw IllegalStateException("${current.label} 未回傳譯文（可能超時或輸入過短）")
        }

        val output = TranslationOutput(
            translatedText = combined,
            detectedSourceLanguageCode = resolvedDetectedCode,
            usedBackendLabel = current.label,
            detectedConfidence = resolvedConfidence
        )
        if (!isInterim && !bypassCache) {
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
