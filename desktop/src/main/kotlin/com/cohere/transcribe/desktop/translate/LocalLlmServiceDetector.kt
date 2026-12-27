package com.cohere.transcribe.desktop.translate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class LocalLlmServiceStatus(
    val providerId: String,
    val providerName: String,
    val baseUrl: String,
    val chatCompletionsUrl: String,
    val isOnline: Boolean,
    val models: List<String> = emptyList(),
    val recommendedModel: String? = null,
    val error: String? = null
)

data class LocalLlmDiscoveryReport(
    val services: List<LocalLlmServiceStatus>,
    val preferredService: LocalLlmServiceStatus?
) {
    val anyOnline: Boolean get() = services.any { it.isOnline }
}

/**
 * Zero-config local LLM discovery helper for **Ollama** (`127.0.0.1:11434`)
 * and **LM Studio** (`127.0.0.1:1234`), plus output sanitizer for reasoning models.
 */
object LocalLlmServiceDetector {
    const val OLLAMA_BASE_URL = "http://127.0.0.1:11434"
    const val OLLAMA_CHAT_URL = "http://127.0.0.1:11434/v1/chat/completions"
    const val LM_STUDIO_BASE_URL = "http://127.0.0.1:1234"
    const val LM_STUDIO_CHAT_URL = "http://127.0.0.1:1234/v1/chat/completions"

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(750L, TimeUnit.MILLISECONDS)
        .readTimeout(1_200L, TimeUnit.MILLISECONDS)
        .callTimeout(1_800L, TimeUnit.MILLISECONDS)
        .build()

    val RECOMMENDED_QWEN_MODELS = listOf(
        "qwen3.5:0.8b" to "Qwen3.5 0.8B（準確・吃運算資源）",
        "qwen3.5:2b" to "Qwen3.5 2B（高準確度・非常吃運算資源）"
    )

    fun recommendedQwenModels(lang: com.cohere.transcribe.core.ResolvedUiLanguage): List<Pair<String, String>> = listOf(
        "qwen3.5:0.8b" to com.cohere.transcribe.core.pickText(
            lang,
            "Qwen3.5 0.8B（準確・吃運算資源）",
            "Qwen3.5 0.8B (Accurate • Heavy)",
            "Qwen3.5 0.8B（高精度・高負荷）",
            "Qwen3.5 0.8B (정확 • 높은 연산량)",
            "Qwen3.5 0.8B（准确・吃运算资源）"
        ),
        "qwen3.5:2b" to com.cohere.transcribe.core.pickText(
            lang,
            "Qwen3.5 2B（高準確度・非常吃運算資源）",
            "Qwen3.5 2B (Best • Very Heavy)",
            "Qwen3.5 2B（最高精度・非常に高負荷）",
            "Qwen3.5 2B (최고 정확 • 매우 높은 연산량)",
            "Qwen3.5 2B（高准确度・非常吃运算资源）"
        )
    )

    private val EMBEDDING_KEYWORDS = listOf(
        "embed", "bge-", "nomic-embed", "mxbai-embed", "arctic-embed", "e5-", "rerank"
    )

    private val PREFERRED_TRANSLATION_PREFIXES = listOf(
        "qwen3.5:2b", "qwen3.5:0.8b", "qwen3.5", "qwen3", "qwen2.5", "qwen",
        "translategemma", "gemma3", "gemma2", "gemma",
        "aya", "llama3", "llama", "mistral", "ministral", "phi4", "phi3", "deepseek"
    )

    private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val UNCLOSED_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)

    suspend fun discoverAll(
        ollamaBaseUrl: String = OLLAMA_BASE_URL,
        lmStudioBaseUrl: String = LM_STUDIO_BASE_URL
    ): LocalLlmDiscoveryReport = coroutineScope {
        val ollamaJob = async(Dispatchers.IO) { probeOllama(ollamaBaseUrl) }
        val lmStudioJob = async(Dispatchers.IO) { probeLmStudio(lmStudioBaseUrl) }
        val list = listOf(ollamaJob.await(), lmStudioJob.await())
        val preferred = list.firstOrNull { it.isOnline && it.models.isNotEmpty() }
            ?: list.firstOrNull { it.isOnline }
        LocalLlmDiscoveryReport(services = list, preferredService = preferred)
    }

    suspend fun probeOllama(baseUrl: String = OLLAMA_BASE_URL): LocalLlmServiceStatus = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val chatUrl = "$cleanBase/v1/chat/completions"
        try {
            val req = Request.Builder().url("$cleanBase/api/tags").get().build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext LocalLlmServiceStatus(
                        providerId = "ollama",
                        providerName = "Ollama",
                        baseUrl = cleanBase,
                        chatCompletionsUrl = chatUrl,
                        isOnline = false,
                        error = "HTTP ${resp.code}"
                    )
                }
                val models = parseOllamaTagsJson(resp.body?.string().orEmpty())
                val ranked = rankModelsForTranslation(models)
                LocalLlmServiceStatus(
                    providerId = "ollama",
                    providerName = "Ollama",
                    baseUrl = cleanBase,
                    chatCompletionsUrl = chatUrl,
                    isOnline = true,
                    models = ranked,
                    recommendedModel = ranked.firstOrNull()
                )
            }
        } catch (e: Exception) {
            LocalLlmServiceStatus(
                providerId = "ollama",
                providerName = "Ollama",
                baseUrl = cleanBase,
                chatCompletionsUrl = chatUrl,
                isOnline = false,
                error = e.message ?: "未連線"
            )
        }
    }

    suspend fun probeLmStudio(baseUrl: String = LM_STUDIO_BASE_URL): LocalLlmServiceStatus = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val chatUrl = "$cleanBase/v1/chat/completions"
        try {
            val req = Request.Builder().url("$cleanBase/v1/models").get().build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext LocalLlmServiceStatus(
                        providerId = "lm_studio",
                        providerName = "LM Studio",
                        baseUrl = cleanBase,
                        chatCompletionsUrl = chatUrl,
                        isOnline = false,
                        error = "HTTP ${resp.code}"
                    )
                }
                val models = parseOpenAiModelsJson(resp.body?.string().orEmpty())
                val ranked = rankModelsForTranslation(models)
                LocalLlmServiceStatus(
                    providerId = "lm_studio",
                    providerName = "LM Studio",
                    baseUrl = cleanBase,
                    chatCompletionsUrl = chatUrl,
                    isOnline = true,
                    models = ranked,
                    recommendedModel = ranked.firstOrNull()
                )
            }
        } catch (e: Exception) {
            LocalLlmServiceStatus(
                providerId = "lm_studio",
                providerName = "LM Studio",
                baseUrl = cleanBase,
                chatCompletionsUrl = chatUrl,
                isOnline = false,
                error = e.message ?: "未連線"
            )
        }
    }

    internal fun parseOllamaTagsJson(jsonStr: String): List<String> {
        if (jsonStr.isBlank()) return emptyList()
        val root = JSONObject(jsonStr)
        val arr = root.optJSONArray("models") ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim()
                .ifEmpty { obj.optString("model", "").trim() }
            if (name.isNotEmpty()) out.add(name)
        }
        return out.distinct()
    }

    internal fun parseOpenAiModelsJson(jsonStr: String): List<String> {
        if (jsonStr.isBlank()) return emptyList()
        val root = JSONObject(jsonStr)
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isNotEmpty()) out.add(id)
        }
        return out.distinct()
    }

    internal fun rankModelsForTranslation(models: List<String>): List<String> {
        val chatCapable = models.filterNot { name ->
            val lower = name.lowercase(Locale.ROOT)
            EMBEDDING_KEYWORDS.any { lower.contains(it) }
        }
        val candidates = if (chatCapable.isNotEmpty()) chatCapable else models
        return candidates.sortedBy { name ->
            val lower = name.lowercase(Locale.ROOT)
            val idx = PREFERRED_TRANSLATION_PREFIXES.indexOfFirst { lower.contains(it) }
            if (idx >= 0) idx else PREFERRED_TRANSLATION_PREFIXES.size + 1
        }
    }

    /**
     * Strips `<think>...</think>` reasoning blocks (Qwen3 / DeepSeek-R1) and markdown wrappers
     * so local LLM responses remain clean subtitle lines.
     */
    fun cleanLlmTranslationOutput(raw: String): String {
        var cleaned = raw.replace(THINK_BLOCK_REGEX, "")
            .replace(UNCLOSED_THINK_REGEX, "")
            .trim()
        if (cleaned.startsWith("```") && cleaned.endsWith("```")) {
            cleaned = cleaned.removePrefix("```").removeSuffix("```").trim()
        }
        return cleaned
    }
}
