package com.cohere.transcribe.translator.translate

import android.content.Context
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.GoogleTranslateResponseParser
import com.cohere.transcribe.core.OfflineLanguageDetector
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.TraditionalChineseConverter
import com.cohere.transcribe.core.TraditionalToSimplifiedMap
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
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Target translation languages covering all 14 Cohere Transcribe 2.0 languages,
 * with explicit distinction between Taiwan Traditional Chinese (zh-TW) and Simplified Chinese (zh-CN).
 */
enum class TargetLanguage(
    val code: String,
    val displayNameZh: String,
    val ttsLocale: Locale
) {
    ZH_TW("zh-TW", "繁體中文 (台灣)", Locale.TAIWAN),
    ZH_CN("zh-CN", "簡體中文", Locale.SIMPLIFIED_CHINESE),
    EN("en", "英文", Locale.US),
    JA("ja", "日文", Locale.JAPAN),
    KO("ko", "韓文", Locale.KOREA),
    FR("fr", "法文", Locale.FRANCE),
    DE("de", "德文", Locale.GERMANY),
    ES("es", "西班牙文", Locale.forLanguageTag("es-ES")),
    IT("it", "義大利文", Locale.ITALY),
    LA("la", "拉丁文", Locale.forLanguageTag("la")),
    PT("pt", "葡萄牙文", Locale.forLanguageTag("pt-BR")),
    NL("nl", "荷蘭文", Locale.forLanguageTag("nl-NL")),
    PL("pl", "波蘭文", Locale.forLanguageTag("pl-PL")),
    EL("el", "希臘文", Locale.forLanguageTag("el-GR")),
    VI("vi", "越南文", Locale.forLanguageTag("vi-VN")),
    AR("ar", "阿拉伯文", Locale.forLanguageTag("ar-EG"));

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

enum class TranslatorBackend(val id: String, val displayNameZh: String) {
    BERGAMOT_MARIAN("bergamot_marian", "MarianMT / Bergamot 離線神經翻譯（主力推薦 • 極速免網路）"),
    HYBRID_DIRECT("hybrid_direct", "智慧直譯（Google 線上直譯 + MarianMT 離線備援）"),
    LOCAL_QWEN("local_qwen", "本機 Qwen LLM 離線翻譯（高準確度・很吃運算資源）"),
    CUSTOM_API("custom_api", "自訂 OpenAI / Cohere 相容 API");

    companion object {
        fun fromId(id: String): TranslatorBackend {
            if (id == "mlkit_offline") return BERGAMOT_MARIAN
            return entries.firstOrNull { it.id == id } ?: BERGAMOT_MARIAN
        }
    }
}

fun TargetLanguage.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String =
    com.cohere.transcribe.core.LocalizedLanguageNames.targetLanguageName(code, lang)

fun TranslatorBackend.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    TranslatorBackend.BERGAMOT_MARIAN -> com.cohere.transcribe.core.pickText(
        lang,
        "MarianMT / Bergamot 離線神經翻譯（主力推薦 • 極速免網路）",
        "MarianMT / Bergamot Offline Neural MT (Primary • Ultra Fast)",
        "MarianMT / Bergamot オフライン翻訳（推奨・高速）",
        "MarianMT / Bergamot 오프라인 신경망 번역 (기본 권장 • 초고속)",
        "MarianMT / Bergamot 离线神经翻译（主力推荐 • 极速免网络）"
    )
    TranslatorBackend.HYBRID_DIRECT -> com.cohere.transcribe.core.pickText(
        lang,
        "智慧直譯（Google 線上直譯 + MarianMT 離線備援）",
        "Hybrid (Google Direct + MarianMT Offline Fallback)",
        "ハイブリッド（Google 直訳 + MarianMT 予備）",
        "하이브리드 (Google 온라인 + MarianMT 오프라인 백업)",
        "智能直译（Google 在线直译 + MarianMT 离线备用）"
    )
    TranslatorBackend.LOCAL_QWEN -> com.cohere.transcribe.core.pickText(
        lang,
        "本機 Qwen LLM 離線翻譯（高準確度・很吃運算資源）",
        "On-Device Qwen LLM (High Accuracy • Heavy Compute)",
        "ローカル Qwen LLM（高精度・高負荷）",
        "온디바이스 Qwen LLM (고정밀 • 높은 연산량)",
        "本地 Qwen LLM 离线翻译（高准确度・很吃算力）"
    )
    TranslatorBackend.CUSTOM_API -> com.cohere.transcribe.core.pickText(
        lang,
        "自訂 OpenAI / Cohere 相容 API",
        "Custom OpenAI-Compatible API",
        "カスタム OpenAI 互換 API",
        "사용자 지정 OpenAI 호환 API",
        "自定义 OpenAI / Cohere 兼容 API"
    )
}

data class DetectedLanguageResult(
    val code: String,
    val confidence: Float
)

data class TranslationOutput(
    val translatedText: String,
    val detectedSourceLanguageCode: String,
    val usedBackendLabel: String,
    val detectedConfidence: Float = 1.0f,
    val isDownloadingModel: Boolean = false,
    val statusNotice: String? = null
)

/**
 * Lightweight zero-native-dependency OpenCC Taiwan Traditional Chinese converter + pure-Kotlin
 * 15-language offline detector (replaces Google ML Kit Translate & Language ID).
 */
class OpenCcAssetHelper(private val context: Context) {
    @Volatile
    private var cachedConverter: TraditionalChineseConverter? = null

    fun getConverter(): TraditionalChineseConverter {
        cachedConverter?.let { return it }
        synchronized(this) {
            cachedConverter?.let { return it }
            val assets = context.assets
            runCatching {
                assets.open("opencc/STCharacters.txt").use { stForReverse ->
                    TraditionalToSimplifiedMap.initializeFromStream(stForReverse)
                }
            }
            val converter = assets.open("opencc/STCharacters.txt").use { stChars ->
                assets.open("opencc/STPhrases.txt").use { stPhrases ->
                    val twVar = runCatching { assets.open("opencc/TWVariants.txt") }.getOrNull()
                    val twPhr = runCatching { assets.open("opencc/TWPhrases.txt") }.getOrNull()
                    try {
                        TraditionalChineseConverter.fromOpenCcStreams(
                            stCharacters = stChars,
                            stPhrases = stPhrases,
                            twVariants = twVar,
                            twPhrases = twPhr
                        )
                    } finally {
                        runCatching { twVar?.close() }
                        runCatching { twPhr?.close() }
                    }
                }
            }
            cachedConverter = converter
            return converter
        }
    }

    fun toTraditionalChinese(text: String): String {
        return getConverter().convert(text)
    }

    fun detectLanguageWithConfidence(
        text: String,
        sourceHint: CohereLanguage
    ): DetectedLanguageResult {
        val det = OfflineLanguageDetector.detect(
            text = text,
            configuredSource = sourceHint,
            toTraditionalFn = ::toTraditionalChinese
        )
        val code = if (det.baseCode == "zh") {
            if (det.isTraditionalChinese) "zh-TW" else "zh-CN"
        } else {
            det.baseCode
        }
        return DetectedLanguageResult(code = code, confidence = det.confidence)
    }
}

/**
 * Low-latency direct online translator backed by Google Translate's `translate_a/single` endpoint.
 * Includes an LRU cache, per-interim tighter timeouts, failure circuit-breaker cooldown,
 * strict pure-Kotlin JSON parsing, chunking for long inputs, and `sl=auto` retry on echo/leaked script.
 */
class GoogleDirectTranslator {
    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(1_800L, TimeUnit.MILLISECONDS)
        .readTimeout(2_500L, TimeUnit.MILLISECONDS)
        .callTimeout(3_200L, TimeUnit.MILLISECONDS)
        .build()

    private val interimClient = baseClient.newBuilder()
        .callTimeout(1_500L, TimeUnit.MILLISECONDS)
        .build()

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(
        MAX_CACHE_ENTRIES,
        0.75f,
        true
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
            tripCooldown(IO_COOLDOWN_MS)
            throw e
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

            val req = Request.Builder()
                .url(url)
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.code == 429 || resp.code == 403) {
                    tripCooldown(RATE_LIMIT_COOLDOWN_MS)
                    throw IllegalStateException("Google 線上直譯受限 (HTTP ${resp.code})")
                }
                if (!resp.isSuccessful) {
                    if (resp.code >= 500) {
                        tripCooldown(IO_COOLDOWN_MS)
                    }
                    throw IllegalStateException("Google 線上直譯錯誤 (HTTP ${resp.code})")
                }
                val body = resp.body?.string().orEmpty()
                val parsed = GoogleTranslateResponseParser.parse(body)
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

    private fun normalizeSlParam(code: String): String {
        val c = code.trim().lowercase()
        if (c.isEmpty() || c == "auto" || c == "und") return "auto"
        return when (c.substringBefore('-')) {
            "zh", "cmn" -> "zh-CN"
            else -> c.substringBefore('-')
        }
    }

    private fun normalizeDetectedSource(raw: String?, fallback: String): String {
        val candidate = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: fallback.trim().lowercase()
        if (candidate.isEmpty() || candidate == "und") return "auto"
        return when (candidate) {
            "zh-cn", "zh-tw", "zh-hans", "zh-hant", "cmn" -> "zh"
            else -> candidate.substringBefore('-')
        }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 256
        private const val MAX_CHUNK_CHARS = 280
        private const val RATE_LIMIT_COOLDOWN_MS = 30_000L
        private const val IO_COOLDOWN_MS = 6_000L
    }
}

/**
 * Optional OpenAI / Cohere-compatible chat completion HTTP translator.
 */
class CustomApiTranslator {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        endpointUrl: String,
        apiKey: String,
        modelName: String,
        glossaryEntries: List<com.cohere.transcribe.core.GlossaryEntry> = emptyList()
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val url = endpointUrl.trim()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "請在設定中填入有效的 API Endpoint URL"
        }
        val matchedTerms = com.cohere.transcribe.core.GlossaryBiasing.matchTranslationTerms(text, glossaryEntries)
        val termHint = com.cohere.transcribe.core.GlossaryBiasing.buildLlmTerminologyHint(matchedTerms)
        val sysPrompt = buildString {
            append("You are a professional translator. Translate the user's text faithfully into ")
            append(targetLanguage.displayNameZh).append(" (").append(targetLanguage.code).append("). ")
            if (termHint.isNotEmpty()) {
                append(termHint).append(' ')
            }
            append("Output ONLY the translated text without explanations.")
        }
        val messages = JSONArray().apply {
            put(
                JSONObject()
                    .put("role", "system")
                    .put("content", sysPrompt)
            )
            put(JSONObject().put("role", "user").put("content", text))
        }
        val payload = JSONObject()
            .put("model", modelName.trim().ifBlank { "gpt-4o-mini" })
            .put("messages", messages)
            .put("temperature", 0.1)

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
            val json = JSONObject(bodyStr)
            val rawTranslated = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
                ?: json.optJSONObject("message")
                    ?.optJSONArray("content")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                ?: throw IllegalStateException("無法解析翻譯 API 回傳內容")
            val cleaned = QwenPromptHelper.cleanTranslationOutput(rawTranslated)
            TranslationOutput(
                translatedText = cleaned,
                detectedSourceLanguageCode = sourceLanguage.code,
                usedBackendLabel = "API ($modelName)"
            )
        }
    }
}
