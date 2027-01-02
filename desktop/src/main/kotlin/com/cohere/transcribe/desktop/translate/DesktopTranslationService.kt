package com.cohere.transcribe.desktop.translate

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.GoogleTranslateResponseParser
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.TraditionalChineseConverter
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class TargetLanguage(
    val code: String,
    val displayNameZh: String,
    val appleCode: String
) {
    ZH_TW("zh-TW", "繁體中文 (台灣)", "zh-Hant"),
    ZH_CN("zh-CN", "簡體中文", "zh-Hans"),
    EN("en", "英文", "en"),
    JA("ja", "日文", "ja"),
    KO("ko", "韓文", "ko"),
    FR("fr", "法文", "fr"),
    DE("de", "德文", "de"),
    ES("es", "西班牙文", "es"),
    IT("it", "義大利文", "it"),
    LA("la", "拉丁文", "la"),
    PT("pt", "葡萄牙文", "pt"),
    NL("nl", "荷蘭文", "nl"),
    PL("pl", "波蘭文", "pl"),
    EL("el", "希臘文", "el"),
    VI("vi", "越南文", "vi"),
    AR("ar", "阿拉伯文", "ar");

    fun toCohereLanguage(): CohereLanguage = when (this) {
        ZH_TW, ZH_CN -> CohereLanguage.ZH
        EN -> CohereLanguage.EN
        JA -> CohereLanguage.JA
        KO -> CohereLanguage.KO
        FR -> CohereLanguage.FR
        DE -> CohereLanguage.DE
        ES -> CohereLanguage.ES
        IT -> CohereLanguage.IT
        LA -> CohereLanguage.LA
        PT -> CohereLanguage.PT
        NL -> CohereLanguage.NL
        PL -> CohereLanguage.PL
        EL -> CohereLanguage.EL
        VI -> CohereLanguage.VI
        AR -> CohereLanguage.AR
    }

    companion object {
        fun fromCode(code: String): TargetLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ZH_TW
        }
    }
}

enum class DesktopTranslatorBackend(
    val id: String,
    val displayNameZh: String,
    val shortBadgeZh: String
) {
    EMBEDDED_GGUF(
        id = "embedded_gguf",
        displayNameZh = "Hy-MT3 1.8B / TranslateGemma 4B（內建 GPU GGUF • 免裝 Ollama）",
        shortBadgeZh = "內建 GGUF GPU"
    ),
    CTRANSLATE2(
        id = "ctranslate2",
        displayNameZh = "OPUS-MT / M2M100-418M（CTranslate2 預設極速 • 0 MB 顯存）",
        shortBadgeZh = "CTranslate2"
    ),
    MARIAN_MT(
        id = "marian_mt",
        displayNameZh = "MarianMT 離線神經翻譯（INT8 ONNX • 極速輕量）",
        shortBadgeZh = "MarianMT 離線"
    ),
    GOOGLE_DIRECT(
        id = "google_direct",
        displayNameZh = "Google 線上直譯（免下載 • 離線自動備援）",
        shortBadgeZh = "Google 直譯"
    ),
    LOCAL_LLM(
        id = "local_llm",
        displayNameZh = "外部 Qwen LLM（Ollama / LM Studio • 高準確度、很吃運算資源）",
        shortBadgeZh = "外部 Qwen LLM"
    ),
    LOCAL_ONNX(
        id = "local_onnx",
        displayNameZh = "NLLB-200 / M2M100 全語系離線模型（INT8 ONNX • 15 語單包）",
        shortBadgeZh = "NLLB / M2M100"
    ),
    APPLE_OFFLINE(
        id = "apple_offline",
        displayNameZh = "Apple 原生離線翻譯（macOS 26+，免網路）",
        shortBadgeZh = "Apple 離線"
    ),
    CUSTOM_API(
        id = "custom_api",
        displayNameZh = "自訂遠端 OpenAI 相容 API",
        shortBadgeZh = "自訂 API"
    );

    companion object {
        fun fromId(id: String): DesktopTranslatorBackend {
            return entries.firstOrNull { it.id == id } ?: CTRANSLATE2
        }

        fun primaryList(): List<DesktopTranslatorBackend> = if (DesktopPlatform.currentOs == DesktopOs.MACOS) {
            listOf(CTRANSLATE2, MARIAN_MT, LOCAL_ONNX, EMBEDDED_GGUF, GOOGLE_DIRECT, APPLE_OFFLINE)
        } else {
            listOf(CTRANSLATE2, MARIAN_MT, LOCAL_ONNX, EMBEDDED_GGUF, GOOGLE_DIRECT)
        }

        fun listForHost(): List<DesktopTranslatorBackend> {
            return if (DesktopPlatform.currentOs == DesktopOs.MACOS) {
                listOf(CTRANSLATE2, MARIAN_MT, LOCAL_ONNX, EMBEDDED_GGUF, GOOGLE_DIRECT, APPLE_OFFLINE, LOCAL_LLM, CUSTOM_API)
            } else {
                listOf(CTRANSLATE2, MARIAN_MT, LOCAL_ONNX, EMBEDDED_GGUF, GOOGLE_DIRECT, LOCAL_LLM, CUSTOM_API)
            }
        }
    }
}

fun TargetLanguage.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String {
    return com.cohere.transcribe.core.LocalizedLanguageNames.targetLanguageName(code, lang)
}

fun DesktopTranslatorBackend.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopTranslatorBackend.EMBEDDED_GGUF -> com.cohere.transcribe.core.pickText(lang, "Hy-MT3 1.8B / TranslateGemma 4B（內建 GPU GGUF • 免裝 Ollama）", "Hy-MT3 1.8B / TranslateGemma 4B (Built-in GPU GGUF • No Ollama)", "Hy-MT3 1.8B / TranslateGemma 4B（内蔵 GPU GGUF・Ollama 不要）", "Hy-MT3 1.8B / TranslateGemma 4B (내장 GPU GGUF • Ollama 불필요)", "Hy-MT3 1.8B / TranslateGemma 4B（内置 GPU GGUF • 免装 Ollama）")
    DesktopTranslatorBackend.CTRANSLATE2 -> com.cohere.transcribe.core.pickText(lang, "OPUS-MT / M2M100-418M（CTranslate2 預設極速 • 0 MB 顯存）", "OPUS-MT / M2M100-418M (CTranslate2 Default Fast • 0 MB VRAM)", "OPUS-MT / M2M100-418M（CTranslate2 既定・高速・VRAM 0 MB）", "OPUS-MT / M2M100-418M (CTranslate2 기본 고속 • VRAM 0 MB)", "OPUS-MT / M2M100-418M（CTranslate2 默认极速 • 0 MB 显存）")
    DesktopTranslatorBackend.MARIAN_MT -> com.cohere.transcribe.core.pickText(lang, "MarianMT 離線神經翻譯（INT8 ONNX • 極速輕量）", "MarianMT Offline Neural MT (INT8 ONNX • Lightweight Fast)", "MarianMT オフライン翻訳（INT8 ONNX・軽量高速）", "MarianMT 오프라인 신경망 번역 (INT8 ONNX • 경량 고속)", "MarianMT 离线神经翻译（INT8 ONNX • 极速轻量）")
    DesktopTranslatorBackend.GOOGLE_DIRECT -> com.cohere.transcribe.core.pickText(lang, "Google 線上直譯（免下載 • 離線自動備援）", "Google Online Direct (Zero Download • Offline Fallback)", "Google オンライン直訳（ダウンロード不要・オフライン自動予備）", "Google 온라인 직역 (다운로드 불필요 • 오프라인 백업)", "Google 在线直译（免下载 • 离线自动备用）")
    DesktopTranslatorBackend.LOCAL_LLM -> com.cohere.transcribe.core.pickText(lang, "外部 Qwen LLM（Ollama / LM Studio • 高準確度、很吃運算資源）", "External Qwen LLM (Ollama / LM Studio • High Accuracy, Heavy Compute)", "外部 Qwen LLM（Ollama / LM Studio・高精度・高負荷）", "외부 Qwen LLM (Ollama / LM Studio • 고정밀, 높은 연산량)", "外部 Qwen LLM（Ollama / LM Studio • 高准确度、很吃运算资源）")
    DesktopTranslatorBackend.LOCAL_ONNX -> com.cohere.transcribe.core.pickText(lang, "NLLB-200 / M2M100 全語系離線模型（INT8 ONNX • 15 語單包）", "NLLB-200 / M2M100 Offline Pack (INT8 ONNX • All 15 Languages)", "NLLB-200 / M2M100 オフライン（INT8 ONNX・全15言語）", "NLLB-200 / M2M100 오프라인 (INT8 ONNX • 15개 언어)", "NLLB-200 / M2M100 全语系离线模型（INT8 ONNX • 15 语单包）")
    DesktopTranslatorBackend.APPLE_OFFLINE -> com.cohere.transcribe.core.pickText(lang, "Apple 原生離線翻譯（macOS 26+，免網路）", "Apple Offline Translation (macOS 26+)", "Apple オフライン翻訳（macOS 26+）", "Apple 기본 오프라인 번역 (macOS 26+)", "Apple 原生离线翻译（macOS 26+，免网络）")
    DesktopTranslatorBackend.CUSTOM_API -> com.cohere.transcribe.core.pickText(lang, "自訂遠端 OpenAI 相容 API", "Custom OpenAI-Compatible API", "カスタム OpenAI 互換 API", "사용자 지정 OpenAI 호환 API", "自定义远程 OpenAI 兼容 API")
}

fun DesktopTranslatorBackend.shortBadge(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopTranslatorBackend.EMBEDDED_GGUF -> com.cohere.transcribe.core.pickText(lang, "內建 GPU", "Built-in GPU", "内蔵 GPU", "내장 GPU", "内置 GPU")
    DesktopTranslatorBackend.CTRANSLATE2 -> "CTranslate2"
    DesktopTranslatorBackend.MARIAN_MT -> com.cohere.transcribe.core.pickText(lang, "MarianMT 離線", "MarianMT", "MarianMT", "MarianMT", "MarianMT 离线")
    DesktopTranslatorBackend.GOOGLE_DIRECT -> com.cohere.transcribe.core.pickText(lang, "Google 直譯", "Google", "Google", "Google", "Google 直译")
    DesktopTranslatorBackend.LOCAL_LLM -> "Qwen LLM"
    DesktopTranslatorBackend.LOCAL_ONNX -> "NLLB / M2M100"
    DesktopTranslatorBackend.APPLE_OFFLINE -> com.cohere.transcribe.core.pickText(lang, "Apple 離線", "Apple Offline", "Apple 翻訳", "Apple 오프라인", "Apple 离线")
    DesktopTranslatorBackend.CUSTOM_API -> com.cohere.transcribe.core.pickText(lang, "自訂 API", "Custom API", "カスタム API", "API", "自定义 API")
}

data class TranslationOutput(
    val translatedText: String,
    val detectedSourceLanguageCode: String,
    val usedBackendLabel: String,
    val detectedConfidence: Float = 1.0f,
    val statusNotice: String? = null
)

object OpenCcResourceLoader {
    @Volatile
    private var cached: TraditionalChineseConverter? = null

    fun getConverter(): TraditionalChineseConverter {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val cl = OpenCcResourceLoader::class.java.classLoader
            val stChars = cl.getResourceAsStream("opencc/STCharacters.txt")
                ?: error("Missing classpath resource opencc/STCharacters.txt")
            val stPhrases = cl.getResourceAsStream("opencc/STPhrases.txt")
                ?: error("Missing classpath resource opencc/STPhrases.txt")
            val twVar = cl.getResourceAsStream("opencc/TWVariants.txt")
            val twPhr = cl.getResourceAsStream("opencc/TWPhrases.txt")
            val conv = try {
                TraditionalChineseConverter.fromOpenCcStreams(
                    stCharacters = stChars,
                    stPhrases = stPhrases,
                    twVariants = twVar,
                    twPhrases = twPhr
                )
            } finally {
                runCatching { stChars.close() }
                runCatching { stPhrases.close() }
                runCatching { twVar?.close() }
                runCatching { twPhr?.close() }
            }
            cached = conv
            return conv
        }
    }

    fun toTraditional(text: String): String = getConverter().convert(text)
}

class DesktopGoogleDirectTranslator {
    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(2_000L, TimeUnit.MILLISECONDS)
        .readTimeout(2_800L, TimeUnit.MILLISECONDS)
        .callTimeout(3_500L, TimeUnit.MILLISECONDS)
        .build()

    private val interimClient = baseClient.newBuilder()
        .callTimeout(1_800L, TimeUnit.MILLISECONDS)
        .build()

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(
        MAX_CACHE_ENTRIES, 0.75f, true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, TranslationOutput>?
        ): Boolean = size > MAX_CACHE_ENTRIES
    }

    private val cooldownUntilMs = AtomicLong(0L)

    fun isInCooldown(): Boolean = System.currentTimeMillis() < cooldownUntilMs.get()

    suspend fun translate(
        text: String,
        sourceCodeHint: String,
        targetLanguage: TargetLanguage,
        isInterim: Boolean = false,
        bypassCache: Boolean = false,
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext TranslationOutput("", sourceCodeHint, "Google 線上直譯", 0f)
        }

        val initialSl = normalizeSlParam(sourceCodeHint)
        val cacheKey = "$initialSl|${targetLanguage.code}|$glossaryHash|$cleanText"
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey]?.let { return@withContext it }
            }
        }

        val client = if (isInterim) interimClient else baseClient
        val normalizedText = ScriptLanguageResolver.normalizeForTranslation(cleanText)

        var usedSl = initialSl
        var result = try {
            executeChunked(client, normalizedText, usedSl, targetLanguage)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            // One immediate retry on a fresh connection (transient timeout / stale socket)
            if (isInterim) throw e
            executeChunked(client, normalizedText, usedSl, targetLanguage)
        }

        if (
            usedSl != "auto" &&
            ScriptLanguageResolver.looksUntranslated(cleanText, result.first, usedSl, targetLanguage.code)
        ) {
            usedSl = "auto"
            val retryResult = try {
                executeChunked(client, normalizedText, usedSl, targetLanguage)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                tripCooldown(IO_COOLDOWN_MS)
                throw e
            }
            if (retryResult.first.isNotBlank()) {
                result = retryResult
            }
        }

        val translatedText = result.first.trim()
        val detectedSource = normalizeDetectedSource(result.second, usedSl)
        if (
            translatedText.isBlank() ||
            ScriptLanguageResolver.countLeakedSourceScriptChars(cleanText, translatedText, targetLanguage.code) > 0
        ) {
            throw IllegalStateException("Google 線上直譯結果不完整或未翻譯（$detectedSource → ${targetLanguage.code}）")
        }

        cooldownUntilMs.set(0L)
        val output = TranslationOutput(
            translatedText = translatedText,
            detectedSourceLanguageCode = detectedSource,
            usedBackendLabel = "Google 線上直譯",
            detectedConfidence = if (detectedSource != "auto") 0.95f else 0.7f
        )
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = output
                if (usedSl != initialSl) {
                    lruCache["$usedSl|${targetLanguage.code}|$glossaryHash|$cleanText"] = output
                }
            }
        }
        output
    }

    private fun executeChunked(
        client: OkHttpClient,
        text: String,
        slParam: String,
        targetLanguage: TargetLanguage
    ): Pair<String, String?> {
        val chunks = ScriptLanguageResolver.splitForHttpChunks(text, MAX_CHUNK_CHARS)
        val combined = StringBuilder(text.length)
        var detected: String? = null
        for (chunk in chunks) {
            if (chunk.isEmpty()) continue
            val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
                .addQueryParameter("client", "gtx")
                .addQueryParameter("sl", slParam)
                .addQueryParameter("tl", targetLanguage.code)
                .addQueryParameter("dt", "t")
                .addQueryParameter("q", chunk)
                .build()
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 429 || resp.code == 403) {
                    tripCooldown(RATE_LIMIT_COOLDOWN_MS)
                    throw IllegalStateException("Google 線上直譯受限 (HTTP ${resp.code})")
                }
                if (!resp.isSuccessful) {
                    if (resp.code >= 500) tripCooldown(IO_COOLDOWN_MS)
                    throw IllegalStateException("Google 線上直譯錯誤 (HTTP ${resp.code})")
                }
                val parsed = GoogleTranslateResponseParser.parse(resp.body?.string().orEmpty())
                combined.append(parsed.translatedText)
                if (detected.isNullOrBlank() && !parsed.detectedSourceLanguage.isNullOrBlank()) {
                    detected = parsed.detectedSourceLanguage
                }
            }
        }
        return combined.toString() to detected
    }

    private fun tripCooldown(durationMs: Long) {
        val target = System.currentTimeMillis() + durationMs
        cooldownUntilMs.accumulateAndGet(target) { prev, next -> maxOf(prev, next) }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 256
        private const val MAX_CHUNK_CHARS = 280
        private const val RATE_LIMIT_COOLDOWN_MS = 1_500L
        private const val IO_COOLDOWN_MS = 0L

        internal fun normalizeSlParam(code: String): String {
            val c = code.trim().lowercase()
            if (c.isEmpty() || c == "auto" || c == "und") return "auto"
            return when (c.substringBefore('-')) {
                "zh", "cmn" -> "zh-CN"
                else -> c.substringBefore('-')
            }
        }

        internal fun normalizeDetectedSource(raw: String?, fallback: String): String {
            val candidate = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                ?: fallback.trim().lowercase()
            if (candidate.isEmpty() || candidate == "und") return "auto"
            return when (candidate) {
                "zh-cn", "zh-tw", "zh-hans", "zh-hant", "cmn" -> "zh"
                else -> candidate.substringBefore('-')
            }
        }
    }
}

class DesktopCustomApiTranslator {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationOutput>?): Boolean =
            size > 128
    }

    suspend fun translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        endpointUrl: String,
        apiKey: String,
        modelName: String,
        labelPrefix: String = "API",
        glossaryEntries: List<com.cohere.transcribe.core.GlossaryEntry> = emptyList(),
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val url = endpointUrl.trim()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "請在設定中填入有效的 API Endpoint URL"
        }
        val effectiveModel = modelName.trim().ifBlank { "gpt-4o-mini" }
        val cleanInput = text.trim()
        val effectiveHash = if (glossaryHash.isNotEmpty()) {
            glossaryHash
        } else {
            com.cohere.transcribe.core.GlossaryBiasing.glossaryHash(glossaryEntries)
        }
        val cacheKey = "$url|$effectiveModel|${targetLanguage.code}|$effectiveHash|$cleanInput"
        synchronized(cacheLock) {
            lruCache[cacheKey]?.let { return@withContext it }
        }

        val matchedTerms = com.cohere.transcribe.core.GlossaryBiasing.matchTranslationTerms(cleanInput, glossaryEntries)
        val termHint = com.cohere.transcribe.core.GlossaryBiasing.buildLlmTerminologyHint(matchedTerms)
        val sysPrompt = buildString {
            append("You are a real-time subtitle translator. Translate the user's text faithfully and naturally into ")
            append(targetLanguage.displayNameZh).append(" (").append(targetLanguage.code).append("). ")
            if (termHint.isNotEmpty()) {
                append(termHint).append(' ')
            }
            append("Output ONLY the translated text without explanations, notes, or quotes.")
        }

        val messages = JSONArray().apply {
            put(
                JSONObject()
                    .put("role", "system")
                    .put("content", sysPrompt)
            )
            put(JSONObject().put("role", "user").put("content", cleanInput))
        }
        val payload = JSONObject()
            .put("model", effectiveModel)
            .put("messages", messages)
            .put("temperature", 0.1)
            .put("max_tokens", 256)
        if (url.contains("127.0.0.1") || url.contains("localhost") || url.contains(":11434") || url.contains(":1234")) {
            payload.put("think", false)
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (apiKey.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer ${apiKey.trim()}")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("翻譯 API 錯誤 (HTTP ${resp.code}): ${bodyStr.take(200)}")
            }
            val translated = parseOpenAiCompatibleResponse(bodyStr)
            val output = TranslationOutput(
                translatedText = translated,
                detectedSourceLanguageCode = sourceLanguage.code,
                usedBackendLabel = "$labelPrefix ($effectiveModel)"
            )
            if (translated.isNotBlank()) {
                synchronized(cacheLock) {
                    lruCache[cacheKey] = output
                }
            }
            output
        }
    }

    companion object {
        fun parseOpenAiCompatibleResponse(bodyStr: String): String {
            val json = JSONObject(bodyStr)
            val raw = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: json.optJSONObject("message")
                    ?.optJSONArray("content")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                ?: json.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("無法解析翻譯 API 回傳內容")
            return LocalLlmServiceDetector.cleanLlmTranslationOutput(raw)
                .ifEmpty { raw }
        }
    }
}

/**
 * Manages optional `cohere-mac-audio --translate-daemon` subprocess for macOS 26+ offline
 * `TranslationSession`. Gracefully reports unsupported on older macOS / non-Apple hosts.
 */
class AppleOfflineTranslatorBridge : Closeable {
    private val lock = Any()
    private val seq = AtomicLong(1L)
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var supported: Boolean? = null

    suspend fun translate(
        text: String,
        sourceCode: String,
        targetLanguage: TargetLanguage
    ): TranslationOutput = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (DesktopPlatform.currentOs != DesktopOs.MACOS) {
                throw UnsupportedOperationException("Apple 原生離線翻譯僅支援 macOS 26+")
            }
            ensureStarted()
            if (supported != true) {
                throw UnsupportedOperationException("此 macOS 版本不支援無 UI Apple TranslationSession（需 macOS 26+）")
            }
            val w = writer ?: throw IllegalStateException("Apple 翻譯背景行程未就緒")
            val r = reader ?: throw IllegalStateException("Apple 翻譯背景行程輸出中斷")
            val id = seq.getAndIncrement()
            val req = JSONObject()
                .put("id", id)
                .put("text", text)
                .put("source", sourceCode.ifBlank { "en" })
                .put("target", targetLanguage.appleCode)
                .toString()
            w.write(req)
            w.newLine()
            w.flush()
            val line = r.readLine() ?: throw IOException("Apple 翻譯背景行程意外結束")
            parseDaemonLine(line)
        }
    }

    private fun ensureStarted() {
        if (process?.isAlive == true && supported != null) return
        close()
        val helper = DesktopPlatform.locateNativeAudioHelper()
            ?: throw IllegalStateException("找不到 cohere-mac-audio 工具，請先執行 build-and-run-macos.sh")
        val proc = ProcessBuilder(helper.absolutePath, "--translate-daemon")
            .redirectErrorStream(false)
            .start()
        val w = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))
        val r = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
        val readyLine = r.readLine() ?: run {
            proc.destroyForcibly()
            throw IllegalStateException("Apple 翻譯工具未回應")
        }
        val readyJson = JSONObject(readyLine)
        process = proc
        writer = w
        reader = r
        supported = readyJson.optBoolean("supported", false)
    }

    override fun close() {
        synchronized(lock) {
            runCatching { writer?.close() }
            runCatching { reader?.close() }
            runCatching { process?.destroy() }
            writer = null
            reader = null
            process = null
            supported = null
        }
    }

    companion object {
        fun parseDaemonLine(line: String): TranslationOutput {
            val json = JSONObject(line)
            if (!json.optBoolean("ok", false)) {
                throw IllegalStateException(json.optString("error", "Apple 離線翻譯失敗"))
            }
            val translated = json.optString("text", "").trim()
            val src = json.optString("source", "auto")
            return TranslationOutput(
                translatedText = translated,
                detectedSourceLanguageCode = src,
                usedBackendLabel = "Apple 原生離線"
            )
        }
    }
}

/**
 * Shared desktop translation router applying the exact v1.6.0 script guards:
 * - Pure-Chinese OpenCC shortcut (protects Japanese kanji sentences)
 * - Strong script override
 * - Decoupled `sl=auto` hint for Latin text under AUTO
 * - Built-in Local ONNX 15-language offline model (`NLLB-200` / `M2M100`)
 * - 1-click auto-discovered Local LLM (`Ollama` / `LM Studio`)
 * - Automatic offline fallback when Google Direct is unreachable or rate-limited
 */
class DesktopTranslationRouter(
    val embeddedGguf: DesktopEmbeddedGgufTranslator = DesktopEmbeddedGgufTranslator(),
    val ctranslate2: DesktopCTranslate2Translator = DesktopCTranslate2Translator(),
    val marianTranslator: DesktopMarianTranslator = DesktopMarianTranslator(),
    val googleDirect: DesktopGoogleDirectTranslator = DesktopGoogleDirectTranslator(),
    val localOnnx: DesktopLocalOnnxTranslator = DesktopLocalOnnxTranslator(),
    val customApi: DesktopCustomApiTranslator = DesktopCustomApiTranslator(),
    val appleOffline: AppleOfflineTranslatorBridge = AppleOfflineTranslatorBridge()
) : Closeable {

    @Volatile
    private var cachedAutoLlmEndpoint: String = ""

    @Volatile
    private var cachedAutoLlmModel: String = ""

    @Volatile
    private var cachedAutoLlmProvider: String = "本機 LLM"

    data class RouteRequest(
        val text: String,
        val sourceLanguage: CohereLanguage,
        val targetLanguage: TargetLanguage,
        val backend: DesktopTranslatorBackend,
        val convertChineseToTraditional: Boolean,
        val ggufVariant: EmbeddedGgufModelVariant = EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M,
        val customGgufPath: String = "",
        val ggufUseGpu: Boolean = true,
        val ct2PreferredMode: String = "auto",
        val customCt2ModelDir: String = "",
        val localLlmEndpoint: String = LocalLlmServiceDetector.OLLAMA_CHAT_URL,
        val localLlmModel: String = "",
        val apiEndpoint: String = "",
        val apiKey: String = "",
        val apiModel: String = "gpt-4o-mini",
        val isInterim: Boolean = false,
        val lowLatencyMode: Boolean = false,
        val bypassOnlineCooldown: Boolean = false,
        val numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8),
        val bypassCache: Boolean = false,
        val glossaryEntries: List<com.cohere.transcribe.core.GlossaryEntry> = emptyList(),
        val glossaryHash: String = "",
        val chantMode: Boolean = false
    )

    suspend fun translate(req: RouteRequest): TranslationOutput {
        val cleanText = req.text.trim()
        if (cleanText.isEmpty()) {
            return TranslationOutput("", req.sourceLanguage.code, "", 0f)
        }
        val effectiveGlossaryHash = if (req.glossaryHash.isNotEmpty()) {
            req.glossaryHash
        } else {
            com.cohere.transcribe.core.GlossaryBiasing.glossaryHash(req.glossaryEntries)
        }

        val targetBase = req.targetLanguage.code.lowercase().substringBefore('-')
            .let { if (it == "cmn") "zh" else it }

        // OpenCC shortcut ONLY when text is genuinely pure Chinese (never swallows Japanese kanji)
        if (targetBase == "zh" && ScriptLanguageResolver.isPureChineseCandidate(cleanText, req.sourceLanguage)) {
            val converted = if (req.targetLanguage == TargetLanguage.ZH_TW) {
                OpenCcResourceLoader.toTraditional(cleanText)
            } else {
                cleanText
            }
            return TranslationOutput(
                translatedText = converted,
                detectedSourceLanguageCode = "zh",
                usedBackendLabel = if (req.targetLanguage == TargetLanguage.ZH_TW) {
                    "OpenCC 繁中轉換"
                } else {
                    "原語言直出"
                },
                detectedConfidence = if (req.sourceLanguage == CohereLanguage.ZH) 1.0f else 0.85f
            )
        }

        val strongScript = ScriptLanguageResolver.detectByScript(cleanText)
        if (strongScript != null && strongScript.code == targetBase) {
            return TranslationOutput(
                translatedText = cleanText,
                detectedSourceLanguageCode = strongScript.code,
                usedBackendLabel = "原語言直出",
                detectedConfidence = strongScript.confidence
            )
        }

        // Tier-1 (<1 ms offline): Sacred chant / liturgical canon exact & phonetic clause alignment
        val allowLiturgicalAlign = req.chantMode ||
            req.sourceLanguage == CohereLanguage.LA ||
            req.sourceLanguage == CohereLanguage.IT ||
            req.sourceLanguage == CohereLanguage.AUTO
        if (allowLiturgicalAlign) {
            val hit = com.cohere.transcribe.core.LiturgicalChantAligner.align(
                cleanText,
                chantMode = (req.chantMode || req.sourceLanguage == CohereLanguage.LA)
            )
            if (hit != null) {
                val canonTranslated = com.cohere.transcribe.core.LiturgicalChantAligner.translateForTarget(hit, req.targetLanguage.code)
                if (canonTranslated != null) {
                    return TranslationOutput(
                        translatedText = canonTranslated,
                        detectedSourceLanguageCode = hit.detectedLang,
                        usedBackendLabel = if (hit.detectedLang == "it") "禮儀經文對齊 (離線)" else "聖歌經文對齊 (離線)",
                        detectedConfidence = hit.confidence
                    )
                }
            }
        }

        val slHint = computeGoogleSourceHint(cleanText, req.sourceLanguage, targetBase)
        val involvesLatin = req.sourceLanguage == CohereLanguage.LA ||
            req.targetLanguage == TargetLanguage.LA ||
            slHint == "la" ||
            (req.sourceLanguage == CohereLanguage.AUTO && OfflineLanguageDetector.detect(cleanText, req.sourceLanguage).baseCode == "la")

        return when (req.backend) {
            DesktopTranslatorBackend.EMBEDDED_GGUF -> {
                val out = embeddedGguf.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    variant = req.ggufVariant,
                    useGpu = req.ggufUseGpu,
                    numThreads = req.numThreads,
                    customGgufPath = req.customGgufPath,
                    convertChineseToTraditional = req.convertChineseToTraditional,
                    isInterim = req.isInterim,
                    bypassCache = req.bypassCache,
                    glossaryEntries = req.glossaryEntries,
                    glossaryHash = effectiveGlossaryHash
                )
                postProcessZhTw(out, req, cleanText)
            }
            DesktopTranslatorBackend.CTRANSLATE2 -> {
                if (involvesLatin) {
                    return translateOpenVocabLatinFallback(cleanText, req, effectiveGlossaryHash, "CTranslate2")
                }
                val out = ctranslate2.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    preferredMode = req.ct2PreferredMode,
                    customModelDir = req.customCt2ModelDir,
                    convertChineseToTraditional = req.convertChineseToTraditional,
                    isInterim = req.isInterim,
                    lowLatencyMode = req.lowLatencyMode,
                    numThreads = req.numThreads,
                    bypassCache = req.bypassCache,
                    glossaryHash = effectiveGlossaryHash
                )
                postProcessZhTw(out, req, cleanText)
            }
            DesktopTranslatorBackend.MARIAN_MT -> {
                try {
                    val out = marianTranslator.translate(
                        text = cleanText,
                        sourceLanguage = req.sourceLanguage,
                        targetLanguage = req.targetLanguage,
                        convertChineseToTraditional = req.convertChineseToTraditional,
                        isInterim = req.isInterim,
                        numThreads = req.numThreads,
                        bypassCache = req.bypassCache,
                        glossaryHash = effectiveGlossaryHash
                    )
                    postProcessZhTw(out, req, cleanText)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (marianErr: Throwable) {
                    if (involvesLatin) {
                        return translateOpenVocabLatinFallback(cleanText, req, effectiveGlossaryHash, "MarianMT")
                    }
                    // Seamless fallback to loaded NLLB/M2M100 (e.g., ->ko where MarianMT has no en-ko pack)
                    if (localOnnx.isLoaded) {
                        val fallback = localOnnx.translate(
                            text = cleanText,
                            sourceLanguage = req.sourceLanguage,
                            targetLanguage = req.targetLanguage,
                            convertChineseToTraditional = req.convertChineseToTraditional,
                            isInterim = req.isInterim,
                            bypassCache = req.bypassCache,
                            glossaryHash = effectiveGlossaryHash
                        )
                        return postProcessZhTw(
                            fallback.copy(usedBackendLabel = "${fallback.usedBackendLabel}（MarianMT 備援）"),
                            req,
                            cleanText
                        )
                    }
                    throw marianErr
                }
            }
            DesktopTranslatorBackend.LOCAL_ONNX -> {
                if (involvesLatin) {
                    return translateOpenVocabLatinFallback(cleanText, req, effectiveGlossaryHash, "NLLB/M2M100")
                }
                val out = localOnnx.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    convertChineseToTraditional = req.convertChineseToTraditional,
                    isInterim = req.isInterim,
                    bypassCache = req.bypassCache,
                    glossaryHash = effectiveGlossaryHash
                )
                postProcessZhTw(out, req, cleanText)
            }
            DesktopTranslatorBackend.LOCAL_LLM -> {
                val out = translateViaLocalLlm(cleanText, req, effectiveGlossaryHash)
                postProcessZhTw(out, req, cleanText)
            }
            DesktopTranslatorBackend.CUSTOM_API -> {
                val out = customApi.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    endpointUrl = req.apiEndpoint,
                    apiKey = req.apiKey,
                    modelName = req.apiModel,
                    glossaryEntries = req.glossaryEntries,
                    glossaryHash = effectiveGlossaryHash
                )
                postProcessZhTw(out, req, cleanText)
            }
            DesktopTranslatorBackend.APPLE_OFFLINE -> {
                if (involvesLatin) {
                    return translateOpenVocabLatinFallback(cleanText, req, effectiveGlossaryHash, "Apple 離線")
                }
                val srcForApple = if (slHint == "auto") "en" else slHint
                try {
                    val out = appleOffline.translate(cleanText, srcForApple, req.targetLanguage)
                    postProcessZhTw(out, req, cleanText)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    if (marianTranslator.hasAnyInstalledPack) {
                        runCatching {
                            val mOut = marianTranslator.translate(
                                text = cleanText,
                                sourceLanguage = req.sourceLanguage,
                                targetLanguage = req.targetLanguage,
                                convertChineseToTraditional = req.convertChineseToTraditional,
                                isInterim = req.isInterim,
                                numThreads = req.numThreads,
                                glossaryHash = effectiveGlossaryHash
                            )
                            return postProcessZhTw(
                                mOut.copy(usedBackendLabel = "${mOut.usedBackendLabel}（Apple 離線備援）"),
                                req,
                                cleanText
                            )
                        }
                    }
                    if (localOnnx.isLoaded) {
                        val localOut = localOnnx.translate(
                            text = cleanText,
                            sourceLanguage = req.sourceLanguage,
                            targetLanguage = req.targetLanguage,
                            convertChineseToTraditional = req.convertChineseToTraditional,
                            isInterim = req.isInterim,
                            glossaryHash = effectiveGlossaryHash
                        )
                        return postProcessZhTw(
                            localOut.copy(usedBackendLabel = "${localOut.usedBackendLabel}（Apple 離線備援）"),
                            req,
                            cleanText
                        )
                    }
                    val fallback = googleDirect.translate(cleanText, slHint, req.targetLanguage, req.isInterim, glossaryHash = effectiveGlossaryHash)
                    postProcessZhTw(fallback.copy(usedBackendLabel = "${fallback.usedBackendLabel}（Apple 離線備援回退）"), req, cleanText)
                }
            }
            DesktopTranslatorBackend.GOOGLE_DIRECT -> {
                try {
                    val out = googleDirect.translate(cleanText, slHint, req.targetLanguage, req.isInterim, req.bypassCache, effectiveGlossaryHash)
                    postProcessZhTw(out, req, cleanText)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (googleErr: Throwable) {
                    // Seamless automatic local fallback: CTranslate2 -> Embedded GGUF (final only) -> MarianMT -> NLLB/M2M100 -> Local LLM
                    if (ctranslate2.hasAnyInstalledPack) {
                        runCatching {
                            val ctOut = ctranslate2.translate(
                                text = cleanText,
                                sourceLanguage = req.sourceLanguage,
                                targetLanguage = req.targetLanguage,
                                preferredMode = req.ct2PreferredMode,
                                customModelDir = req.customCt2ModelDir,
                                convertChineseToTraditional = req.convertChineseToTraditional,
                                isInterim = req.isInterim,
                                numThreads = req.numThreads,
                                glossaryHash = effectiveGlossaryHash
                            )
                            return postProcessZhTw(
                                ctOut.copy(usedBackendLabel = "${ctOut.usedBackendLabel}（離線備援）"),
                                req,
                                cleanText
                            )
                        }
                    }
                    if (!req.isInterim && req.ggufVariant.isDownloaded(customPath = req.customGgufPath)) {
                        runCatching {
                            val gOut = embeddedGguf.translate(
                                text = cleanText,
                                sourceLanguage = req.sourceLanguage,
                                targetLanguage = req.targetLanguage,
                                variant = req.ggufVariant,
                                useGpu = req.ggufUseGpu,
                                numThreads = req.numThreads,
                                customGgufPath = req.customGgufPath,
                                convertChineseToTraditional = req.convertChineseToTraditional,
                                isInterim = false,
                                glossaryEntries = req.glossaryEntries,
                                glossaryHash = effectiveGlossaryHash
                            )
                            return postProcessZhTw(
                                gOut.copy(usedBackendLabel = "${gOut.usedBackendLabel}（離線備援）"),
                                req,
                                cleanText
                            )
                        }
                    }
                    if (marianTranslator.hasAnyInstalledPack) {
                        runCatching {
                            val mOut = marianTranslator.translate(
                                text = cleanText,
                                sourceLanguage = req.sourceLanguage,
                                targetLanguage = req.targetLanguage,
                                convertChineseToTraditional = req.convertChineseToTraditional,
                                isInterim = req.isInterim,
                                numThreads = req.numThreads,
                                glossaryHash = effectiveGlossaryHash
                            )
                            return postProcessZhTw(
                                mOut.copy(usedBackendLabel = "${mOut.usedBackendLabel}（離線備援）"),
                                req,
                                cleanText
                            )
                        }
                    }
                    if (localOnnx.isLoaded) {
                        runCatching {
                            val localOut = localOnnx.translate(
                                text = cleanText,
                                sourceLanguage = req.sourceLanguage,
                                targetLanguage = req.targetLanguage,
                                convertChineseToTraditional = req.convertChineseToTraditional,
                                isInterim = req.isInterim,
                                glossaryHash = effectiveGlossaryHash
                            )
                            return postProcessZhTw(
                                localOut.copy(usedBackendLabel = "${localOut.usedBackendLabel}（離線備援）"),
                                req,
                                cleanText
                            )
                        }
                    }
                    if (!req.isInterim && req.localLlmModel.isNotBlank()) {
                        runCatching {
                            val llmOut = translateViaLocalLlm(cleanText, req, effectiveGlossaryHash)
                            return postProcessZhTw(
                                llmOut.copy(usedBackendLabel = "${llmOut.usedBackendLabel}（本機備援）"),
                                req,
                                cleanText
                            )
                        }
                    }
                    throw googleErr
                }
            }
        }
    }

    private suspend fun translateOpenVocabLatinFallback(
        cleanText: String,
        req: RouteRequest,
        effectiveGlossaryHash: String,
        originLabel: String
    ): TranslationOutput {
        if (embeddedGguf.isRunning) {
            runCatching {
                val gOut = embeddedGguf.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    variant = req.ggufVariant,
                    useGpu = req.ggufUseGpu,
                    numThreads = req.numThreads,
                    customGgufPath = req.customGgufPath,
                    convertChineseToTraditional = req.convertChineseToTraditional,
                    isInterim = req.isInterim,
                    bypassCache = req.bypassCache,
                    glossaryEntries = req.glossaryEntries,
                    glossaryHash = effectiveGlossaryHash
                )
                return postProcessZhTw(gOut.copy(usedBackendLabel = "${gOut.usedBackendLabel}（拉丁備援）"), req, cleanText)
            }
        }
        val slForGoogle = if (req.sourceLanguage == CohereLanguage.LA || OfflineLanguageDetector.detect(cleanText, req.sourceLanguage).baseCode == "la") "la" else "auto"
        if (!googleDirect.isInCooldown()) {
            runCatching {
                val gOut = googleDirect.translate(
                    text = cleanText,
                    sourceCodeHint = slForGoogle,
                    targetLanguage = req.targetLanguage,
                    isInterim = req.isInterim,
                    bypassCache = req.bypassCache,
                    glossaryHash = effectiveGlossaryHash
                )
                return postProcessZhTw(gOut.copy(usedBackendLabel = "${gOut.usedBackendLabel}（拉丁路由）"), req, cleanText)
            }
        }
        if (req.targetLanguage != TargetLanguage.LA && marianTranslator.hasAnyInstalledPack) {
            runCatching {
                val mOut = marianTranslator.translate(
                    text = cleanText,
                    sourceLanguage = CohereLanguage.LA,
                    targetLanguage = req.targetLanguage,
                    convertChineseToTraditional = req.convertChineseToTraditional,
                    isInterim = req.isInterim,
                    numThreads = req.numThreads,
                    bypassCache = req.bypassCache,
                    glossaryHash = effectiveGlossaryHash
                )
                return postProcessZhTw(mOut, req, cleanText)
            }
        }
        throw IllegalStateException("$originLabel 不支援非經文拉丁文；請連網使用 Google 直譯、下載 MarianMT mul-en，或載入內建 GPU GGUF（TranslateGemma / Hy-MT3）")
    }

    private suspend fun translateViaLocalLlm(
        cleanText: String,
        req: RouteRequest,
        effectiveGlossaryHash: String
    ): TranslationOutput {
        val explicitEndpoint = req.localLlmEndpoint.trim()
        val explicitModel = req.localLlmModel.trim()

        if (explicitEndpoint.isNotEmpty() && explicitModel.isNotEmpty()) {
            val labelPrefix = when {
                explicitEndpoint.contains(":11434") -> "本機 Ollama"
                explicitEndpoint.contains(":1234") -> "本機 LM Studio"
                else -> "本機 LLM"
            }
            try {
                return customApi.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    endpointUrl = explicitEndpoint,
                    apiKey = "",
                    modelName = explicitModel,
                    labelPrefix = labelPrefix,
                    glossaryEntries = req.glossaryEntries,
                    glossaryHash = effectiveGlossaryHash
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Fall through to live auto-discovery in case user switched between Ollama and LM Studio
            }
        }

        if (cachedAutoLlmEndpoint.isNotEmpty() && cachedAutoLlmModel.isNotEmpty()) {
            try {
                return customApi.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    endpointUrl = cachedAutoLlmEndpoint,
                    apiKey = "",
                    modelName = cachedAutoLlmModel,
                    labelPrefix = cachedAutoLlmProvider,
                    glossaryEntries = req.glossaryEntries,
                    glossaryHash = effectiveGlossaryHash
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                cachedAutoLlmEndpoint = ""
                cachedAutoLlmModel = ""
            }
        }

        val discovered = LocalLlmServiceDetector.discoverAll().preferredService
        if (discovered != null && discovered.isOnline && !discovered.recommendedModel.isNullOrBlank()) {
            cachedAutoLlmEndpoint = discovered.chatCompletionsUrl
            cachedAutoLlmModel = discovered.recommendedModel
            cachedAutoLlmProvider = "本機 ${discovered.providerName}"
            return customApi.translate(
                text = cleanText,
                sourceLanguage = req.sourceLanguage,
                targetLanguage = req.targetLanguage,
                endpointUrl = cachedAutoLlmEndpoint,
                apiKey = "",
                modelName = cachedAutoLlmModel,
                labelPrefix = cachedAutoLlmProvider,
                glossaryEntries = req.glossaryEntries,
                glossaryHash = effectiveGlossaryHash
            )
        }

        if (marianTranslator.hasAnyInstalledPack) {
            runCatching {
                val mOut = marianTranslator.translate(
                    text = cleanText,
                    sourceLanguage = req.sourceLanguage,
                    targetLanguage = req.targetLanguage,
                    convertChineseToTraditional = req.convertChineseToTraditional,
                    isInterim = req.isInterim,
                    numThreads = req.numThreads,
                    glossaryHash = effectiveGlossaryHash
                )
                return mOut.copy(usedBackendLabel = "${mOut.usedBackendLabel}（LLM 未啟動自動備援）")
            }
        }

        if (localOnnx.isLoaded) {
            val localOut = localOnnx.translate(
                text = cleanText,
                sourceLanguage = req.sourceLanguage,
                targetLanguage = req.targetLanguage,
                convertChineseToTraditional = req.convertChineseToTraditional,
                isInterim = req.isInterim,
                glossaryHash = effectiveGlossaryHash
            )
            return localOut.copy(usedBackendLabel = "${localOut.usedBackendLabel}（LLM 未啟動自動備援）")
        }

        throw IllegalStateException(
            "未偵測到執行中的本機 Ollama (127.0.0.1:11434) 或 LM Studio (127.0.0.1:1234)，請先啟動服務並載入 Qwen3.5 模型，或改用「MarianMT 離線神經翻譯」"
        )
    }

    private fun postProcessZhTw(out: TranslationOutput, req: RouteRequest, sourceText: String): TranslationOutput {
        val aligned = if (req.glossaryEntries.isNotEmpty()) {
            com.cohere.transcribe.core.GlossaryBiasing.applyPostTranslationGlossary(
                sourceText = sourceText,
                translatedText = out.translatedText,
                entries = req.glossaryEntries
            )
        } else {
            out.translatedText
        }
        return if (req.targetLanguage == TargetLanguage.ZH_TW) {
            val converted = OpenCcResourceLoader.toTraditional(aligned)
            val preserved = if (req.glossaryEntries.isNotEmpty()) {
                com.cohere.transcribe.core.GlossaryBiasing.preserveTargetTermsAfterOpenCc(
                    sourceText = sourceText,
                    convertedText = converted,
                    entries = req.glossaryEntries,
                    toTraditionalFn = OpenCcResourceLoader::toTraditional
                )
            } else {
                converted
            }
            out.copy(translatedText = preserved)
        } else {
            if (aligned != out.translatedText) out.copy(translatedText = aligned) else out
        }
    }

    override fun close() {
        runCatching { embeddedGguf.close() }
        runCatching { ctranslate2.close() }
        runCatching { appleOffline.close() }
        runCatching { marianTranslator.close() }
        runCatching { localOnnx.close() }
    }

    companion object {
        fun computeGoogleSourceHint(
            text: String,
            configuredSource: CohereLanguage,
            targetBase: String
        ): String {
            val strongScript = ScriptLanguageResolver.detectByScript(text)
            return when {
                strongScript != null -> strongScript.code
                configuredSource == CohereLanguage.AUTO -> "auto"
                ScriptLanguageResolver.isPureLatinForNonLatinHint(text, configuredSource) -> "auto"
                configuredSource.code == targetBase && targetBase != "zh" -> "auto"
                else -> configuredSource.code
            }
        }
    }
}
