package com.cohere.transcribe.translator.translate

import android.content.Context
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.GoogleTranslateResponseParser
import com.cohere.transcribe.core.LanguageCandidate
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.TraditionalChineseConverter
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Target translation languages covering all 14 Cohere Transcribe 2.0 languages,
 * with explicit distinction between Taiwan Traditional Chinese (zh-TW) and Simplified Chinese (zh-CN).
 */
enum class TargetLanguage(
    val code: String,
    val displayNameZh: String,
    val mlKitCode: String,
    val ttsLocale: Locale
) {
    ZH_TW("zh-TW", "繁體中文 (台灣)", TranslateLanguage.CHINESE, Locale.TAIWAN),
    ZH_CN("zh-CN", "簡體中文", TranslateLanguage.CHINESE, Locale.SIMPLIFIED_CHINESE),
    EN("en", "英文", TranslateLanguage.ENGLISH, Locale.US),
    JA("ja", "日文", TranslateLanguage.JAPANESE, Locale.JAPAN),
    KO("ko", "韓文", TranslateLanguage.KOREAN, Locale.KOREA),
    FR("fr", "法文", TranslateLanguage.FRENCH, Locale.FRANCE),
    DE("de", "德文", TranslateLanguage.GERMAN, Locale.GERMANY),
    ES("es", "西班牙文", TranslateLanguage.SPANISH, Locale("es", "ES")),
    IT("it", "義大利文", TranslateLanguage.ITALIAN, Locale.ITALY),
    PT("pt", "葡萄牙文", TranslateLanguage.PORTUGUESE, Locale("pt", "BR")),
    NL("nl", "荷蘭文", TranslateLanguage.DUTCH, Locale("nl", "NL")),
    PL("pl", "波蘭文", TranslateLanguage.POLISH, Locale("pl", "PL")),
    EL("el", "希臘文", TranslateLanguage.GREEK, Locale("el", "GR")),
    VI("vi", "越南文", TranslateLanguage.VIETNAMESE, Locale("vi", "VN")),
    AR("ar", "阿拉伯文", TranslateLanguage.ARABIC, Locale("ar", "EG"));

    fun toCohereLanguage(): CohereLanguage = when (this) {
        ZH_TW, ZH_CN -> CohereLanguage.ZH
        EN -> CohereLanguage.EN
        JA -> CohereLanguage.JA
        KO -> CohereLanguage.KO
        FR -> CohereLanguage.FR
        DE -> CohereLanguage.DE
        ES -> CohereLanguage.ES
        IT -> CohereLanguage.IT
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

        fun fromMlKitCode(mlKitCode: String): TargetLanguage? {
            if (mlKitCode == TranslateLanguage.CHINESE) return ZH_TW
            return entries.firstOrNull { it.mlKitCode == mlKitCode }
        }
    }
}

enum class TranslatorBackend(val id: String, val displayNameZh: String) {
    HYBRID_DIRECT("hybrid_direct", "智慧直譯（Google 線上直譯 + 離線備援，推薦）"),
    MLKIT_OFFLINE("mlkit_offline", "Google ML Kit 純離線翻譯（免網路）"),
    CUSTOM_API("custom_api", "自訂 OpenAI / Cohere 相容 API");

    companion object {
        fun fromId(id: String): TranslatorBackend {
            return entries.firstOrNull { it.id == id } ?: HYBRID_DIRECT
        }
    }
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
 * Thread-safe offline translator powered by Script-First Language Detection + Google ML Kit
 * On-Device Translate + 2-hop English Pivot Fallback + OpenCC zh-TW converter.
 *
 * Uses a non-evicting pool with per-pair [Mutex] locks so active [Translator] instances are never
 * closed mid-flight, and deduplicates per-language model downloads across interim/final/UI callers.
 */
class MlKitOfflineTranslator(private val context: Context) {
    private val languageIdentifier = LanguageIdentification.getClient()
    private val remoteModelManager = RemoteModelManager.getInstance()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val translatorPool = ConcurrentHashMap<Pair<String, String>, Translator>()
    private val pairMutexes = ConcurrentHashMap<Pair<String, String>, Mutex>()
    private val readyPairs = ConcurrentHashMap.newKeySet<Pair<String, String>>()

    private val downloadMutex = Mutex()
    private val inFlightDownloads = HashMap<String, CompletableDeferred<Result<Unit>>>()

    private val _downloadedLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadedLanguages: StateFlow<Set<String>> = _downloadedLanguages.asStateFlow()

    private val _downloadingLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadingLanguages: StateFlow<Set<String>> = _downloadingLanguages.asStateFlow()

    @Volatile
    private var cachedConverter: TraditionalChineseConverter? = null

    fun getConverter(): TraditionalChineseConverter {
        cachedConverter?.let { return it }
        synchronized(this) {
            cachedConverter?.let { return it }
            val assets = context.assets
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

    private fun mutexForPair(pair: Pair<String, String>): Mutex {
        return pairMutexes.getOrPut(pair) { Mutex() }
    }

    private fun getOrCreateTranslator(pair: Pair<String, String>): Translator {
        translatorPool[pair]?.let { return it }
        return translatorPool.computeIfAbsent(pair) { key ->
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(key.first)
                .setTargetLanguage(key.second)
                .build()
            Translation.getClient(options)
        }
    }

    fun isPairModelsDownloaded(srcMlKit: String, tgtMlKit: String): Boolean {
        val downloaded = _downloadedLanguages.value
        val srcReady = srcMlKit == TranslateLanguage.ENGLISH || srcMlKit in downloaded
        val tgtReady = tgtMlKit == TranslateLanguage.ENGLISH || tgtMlKit in downloaded
        return srcReady && tgtReady
    }

    suspend fun refreshDownloadedModels(): List<String> = withContext(Dispatchers.IO) {
        val sorted = runCatching {
            remoteModelManager.getDownloadedModels(TranslateRemoteModel::class.java)
                .await()
                .map { it.language }
                .sorted()
        }.getOrDefault(_downloadedLanguages.value.toList().sorted())
        _downloadedLanguages.value = sorted.toSet()
        sorted
    }

    suspend fun listDownloadedModels(): List<String> = refreshDownloadedModels()

    suspend fun downloadLanguageModel(mlKitCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        val normalized = mlKitCode.lowercase().trim()
        if (normalized.isBlank() || normalized == TranslateLanguage.ENGLISH) {
            return@withContext Result.success(Unit)
        }
        if (normalized in _downloadedLanguages.value) {
            return@withContext Result.success(Unit)
        }

        val deferred: CompletableDeferred<Result<Unit>>
        val isOwner: Boolean
        downloadMutex.withLock {
            if (normalized in _downloadedLanguages.value) {
                return@withContext Result.success(Unit)
            }
            val existing = inFlightDownloads[normalized]
            if (existing != null) {
                deferred = existing
                isOwner = false
            } else {
                val created = CompletableDeferred<Result<Unit>>()
                inFlightDownloads[normalized] = created
                deferred = created
                isOwner = true
                _downloadingLanguages.update { it + normalized }
            }
        }

        if (!isOwner) {
            return@withContext deferred.await()
        }

        val outcome = try {
            val model = TranslateRemoteModel.Builder(normalized).build()
            val conditions = DownloadConditions.Builder().build()
            remoteModelManager.download(model, conditions).await()
            _downloadedLanguages.update { it + normalized }
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(
                IllegalStateException(
                    "下載 ${displayNameForMlKit(normalized)} 離線翻譯包失敗：${t.message ?: "請檢查網路連線"}",
                    t
                )
            )
        } finally {
            downloadMutex.withLock {
                inFlightDownloads.remove(normalized)
                _downloadingLanguages.update { it - normalized }
            }
        }
        deferred.complete(outcome)
        outcome
    }

    fun ensureLanguagePackInBackground(mlKitCode: String) {
        val normalized = mlKitCode.lowercase().trim()
        if (normalized.isBlank() || normalized == TranslateLanguage.ENGLISH) return
        if (normalized in _downloadedLanguages.value || normalized in _downloadingLanguages.value) return
        bgScope.launch {
            downloadLanguageModel(normalized)
        }
    }

    /**
     * Pre-downloads required offline translation packs and verifies translator readiness.
     */
    suspend fun warmUp(
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage
    ) = withContext(Dispatchers.IO) {
        if (_downloadedLanguages.value.isEmpty()) {
            refreshDownloadedModels()
        }
        val tgtMlKit = targetLanguage.mlKitCode
        if (tgtMlKit != TranslateLanguage.ENGLISH) {
            downloadLanguageModel(tgtMlKit)
        }
        if (sourceHint == CohereLanguage.AUTO) return@withContext
        val srcMlKit = mapToMlKitLanguage(sourceHint.code) ?: return@withContext
        if (srcMlKit != TranslateLanguage.ENGLISH) {
            downloadLanguageModel(srcMlKit)
        }
        if (srcMlKit == tgtMlKit) return@withContext
        val pair = srcMlKit to tgtMlKit
        if (pair in readyPairs) return@withContext
        runCatching {
            mutexForPair(pair).withLock {
                val translator = getOrCreateTranslator(pair)
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                readyPairs.add(pair)
            }
        }
    }

    suspend fun detectLanguageWithConfidence(text: String, hint: CohereLanguage): DetectedLanguageResult {
        // Strong unambiguous script check takes precedence even if user left hint on another language
        ScriptLanguageResolver.detectStrongScriptOverride(text, hint)?.let {
            return DetectedLanguageResult(it.code, it.confidence)
        }
        if (hint != CohereLanguage.AUTO && !ScriptLanguageResolver.isPureLatinForNonLatinHint(text, hint)) {
            return DetectedLanguageResult(hint.code, 1.0f)
        }
        // Fast unambiguous script check before invoking ML Kit Language ID
        ScriptLanguageResolver.detectByScript(text)?.let {
            return DetectedLanguageResult(it.code, it.confidence)
        }
        val candidates = runCatching {
            languageIdentifier.identifyPossibleLanguages(text).await().map {
                LanguageCandidate(tag = it.languageTag, confidence = it.confidence)
            }
        }.getOrDefault(emptyList())
        val resolved = ScriptLanguageResolver.resolve(text, hint, candidates)
        return DetectedLanguageResult(resolved.code, resolved.confidence)
    }

    suspend fun detectLanguage(text: String, hint: CohereLanguage): String {
        return detectLanguageWithConfidence(text, hint).code
    }

    private suspend fun translatePairLocked(
        pair: Pair<String, String>,
        text: String,
        conditions: DownloadConditions
    ): String {
        return mutexForPair(pair).withLock {
            val translator = getOrCreateTranslator(pair)
            if (pair !in readyPairs) {
                translator.downloadModelIfNeeded(conditions).await()
                readyPairs.add(pair)
            }
            translator.translate(text).await()
        }
    }

    private fun isTranslationImprovement(
        sourceText: String,
        candidate: String,
        currentBest: String,
        srcCode: String,
        tgtCode: String
    ): Boolean {
        if (candidate.isBlank()) return false
        if (currentBest.isBlank()) return true
        val candUntranslated = ScriptLanguageResolver.looksUntranslated(sourceText, candidate, srcCode, tgtCode)
        val bestUntranslated = ScriptLanguageResolver.looksUntranslated(sourceText, currentBest, srcCode, tgtCode)
        if (!candUntranslated && bestUntranslated) return true
        if (candUntranslated && !bestUntranslated) return false
        val candLeaked = ScriptLanguageResolver.countLeakedSourceScriptChars(sourceText, candidate, tgtCode)
        val bestLeaked = ScriptLanguageResolver.countLeakedSourceScriptChars(sourceText, currentBest, tgtCode)
        return candLeaked < bestLeaked
    }

    private fun joinScriptRunsSmartly(parts: List<String>): String {
        val sb = StringBuilder()
        for (raw in parts) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            if (sb.isNotEmpty()) {
                val prev = sb[sb.length - 1]
                val next = part[0]
                val prevCjk = prev.code in 0x4E00..0x9FFF || prev.code in 0x3000..0x30FF || prev.code in 0xFF00..0xFFEF
                val nextCjk = next.code in 0x4E00..0x9FFF || next.code in 0x3000..0x30FF || next.code in 0xFF00..0xFFEF
                val nextPunct = next in "。，！？、；：.!?,;:)"
                if (!nextPunct && !(prevCjk && nextCjk)) {
                    sb.append(' ')
                }
            }
            sb.append(part)
        }
        return sb.toString()
    }

    suspend fun translate(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        allowDownload: Boolean = true,
        onStatus: ((String) -> Unit)? = null
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext TranslationOutput("", sourceHint.code, "ML Kit 離線", 0f)
        }

        val detected = detectLanguageWithConfidence(cleanText, sourceHint)
        var detectedCode = detected.code
        var detectedConf = detected.confidence
        var srcMlKit = mapToMlKitLanguage(detectedCode)
            ?: return@withContext TranslationOutput(
                translatedText = if (targetLanguage == TargetLanguage.ZH_TW) toTraditionalChinese(cleanText) else cleanText,
                detectedSourceLanguageCode = detectedCode,
                usedBackendLabel = "原語言直出",
                detectedConfidence = detectedConf
            )

        // Same language short-circuit (with OpenCC conversion for Chinese <-> Traditional Chinese!)
        if (srcMlKit == targetLanguage.mlKitCode) {
            val result = if (targetLanguage == TargetLanguage.ZH_TW) {
                toTraditionalChinese(cleanText)
            } else {
                cleanText
            }
            return@withContext TranslationOutput(
                translatedText = result,
                detectedSourceLanguageCode = detectedCode,
                usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                detectedConfidence = detected.confidence
            )
        }

        val tgtMlKit = targetLanguage.mlKitCode
        val requiredRemote = listOf(srcMlKit, tgtMlKit)
            .filter { it != TranslateLanguage.ENGLISH }
            .distinct()
        val downloadedNow = _downloadedLanguages.value
        val missingRemote = requiredRemote.filter { it !in downloadedNow }

        if (!allowDownload && missingRemote.isNotEmpty()) {
            missingRemote.forEach { ensureLanguagePackInBackground(it) }
            val names = missingRemote.joinToString("、") { displayNameForMlKit(it) }
            val notice = "正在下載 $names 離線翻譯包..."
            return@withContext TranslationOutput(
                translatedText = "",
                detectedSourceLanguageCode = detectedCode,
                usedBackendLabel = "下載語言包中",
                detectedConfidence = detected.confidence,
                isDownloadingModel = true,
                statusNotice = notice
            )
        }

        if (missingRemote.isNotEmpty()) {
            for (lang in missingRemote) {
                val msg = "正在下載 ${displayNameForMlKit(lang)} 離線翻譯包..."
                onStatus?.invoke(msg)
                downloadLanguageModel(lang).getOrThrow()
            }
        }

        val normalizedInput = ScriptLanguageResolver.normalizeForTranslation(cleanText)
        val conditions = DownloadConditions.Builder().build()
        val directPair = srcMlKit to tgtMlKit
        onStatus?.invoke("離線翻譯中（${displayNameForMlKit(srcMlKit)} → ${displayNameForMlKit(tgtMlKit)}）...")
        var rawTranslated = translatePairLocked(directPair, normalizedInput, conditions)
        var rescueLabel: String? = null

        // Rescue 0: wrong non-AUTO hint (e.g. Italian text translated with EN hint -> echo)
        if (
            sourceHint != CohereLanguage.AUTO &&
            ScriptLanguageResolver.looksUntranslated(normalizedInput, rawTranslated, srcMlKit, tgtMlKit)
        ) {
            val autoDetected = detectLanguageWithConfidence(cleanText, CohereLanguage.AUTO)
            val autoMlKit = mapToMlKitLanguage(autoDetected.code)
            if (autoMlKit != null && autoMlKit != srcMlKit && autoMlKit != tgtMlKit) {
                if (allowDownload || isPairModelsDownloaded(autoMlKit, tgtMlKit)) {
                    val altOut = try {
                        if (allowDownload && autoMlKit != TranslateLanguage.ENGLISH && autoMlKit !in _downloadedLanguages.value) {
                            onStatus?.invoke("正在下載 ${displayNameForMlKit(autoMlKit)} 離線翻譯包...")
                            downloadLanguageModel(autoMlKit).getOrThrow()
                        }
                        onStatus?.invoke("自動偵測語系重譯中（${displayNameForMlKit(autoMlKit)} → ${displayNameForMlKit(tgtMlKit)}）...")
                        translatePairLocked(autoMlKit to tgtMlKit, normalizedInput, conditions)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        ""
                    }
                    if (isTranslationImprovement(normalizedInput, altOut, rawTranslated, autoMlKit, tgtMlKit)) {
                        rawTranslated = altOut
                        detectedCode = autoDetected.code
                        detectedConf = autoDetected.confidence
                        srcMlKit = autoMlKit
                        rescueLabel = "自動語系修正"
                    }
                } else {
                    ensureLanguagePackInBackground(autoMlKit)
                }
            }
        }

        // Rescue 1: explicit 2-hop English pivot when a direct non-English pair returns blank/echo/leaked script
        if (
            ScriptLanguageResolver.looksUntranslated(normalizedInput, rawTranslated, srcMlKit, tgtMlKit) &&
            srcMlKit != TranslateLanguage.ENGLISH &&
            tgtMlKit != TranslateLanguage.ENGLISH
        ) {
            onStatus?.invoke("透過英文中繼翻譯中...")
            val pivotEn = try {
                translatePairLocked(srcMlKit to TranslateLanguage.ENGLISH, normalizedInput, conditions)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                ""
            }
            if (pivotEn.isNotBlank() && !ScriptLanguageResolver.looksUntranslated(normalizedInput, pivotEn, srcMlKit, TranslateLanguage.ENGLISH)) {
                val pivotOut = try {
                    translatePairLocked(TranslateLanguage.ENGLISH to tgtMlKit, pivotEn, conditions)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    ""
                }
                if (isTranslationImprovement(normalizedInput, pivotOut, rawTranslated, srcMlKit, tgtMlKit)) {
                    rawTranslated = pivotOut
                    rescueLabel = "經英文中繼"
                }
            }
        }

        // Rescue 2: mixed-script clause rescue (e.g. "Samurai は分かりません。" -> translate Latin and JA runs separately)
        if (ScriptLanguageResolver.looksUntranslated(normalizedInput, rawTranslated, srcMlKit, tgtMlKit)) {
            val runs = ScriptLanguageResolver.splitMixedScriptRuns(normalizedInput)
            val hasMixed = runs.any { it.isLatin } && runs.any { !it.isLatin }
            if (hasMixed) {
                onStatus?.invoke("混合語系分段翻譯中...")
                val translatedParts = ArrayList<String>(runs.size)
                for (run in runs) {
                    val translatedRun = if (run.isLatin) {
                        if (tgtMlKit == TranslateLanguage.ENGLISH) {
                            run.text
                        } else {
                            try {
                                translatePairLocked(TranslateLanguage.ENGLISH to tgtMlKit, run.text, conditions)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                run.text
                            }
                        }
                    } else {
                        var partOut = try {
                            translatePairLocked(srcMlKit to tgtMlKit, run.text, conditions)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            ""
                        }
                        if (
                            srcMlKit == TranslateLanguage.JAPANESE &&
                            ScriptLanguageResolver.looksUntranslated(run.text, partOut, srcMlKit, tgtMlKit)
                        ) {
                            val stripped = ScriptLanguageResolver.stripLeadingJapaneseTopicParticle(run.text)
                            if (stripped != run.text) {
                                val retryOut = try {
                                    translatePairLocked(srcMlKit to tgtMlKit, stripped, conditions)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Throwable) {
                                    ""
                                }
                                if (isTranslationImprovement(stripped, retryOut, partOut, srcMlKit, tgtMlKit)) {
                                    partOut = retryOut
                                }
                            }
                        }
                        partOut.ifBlank { run.text }
                    }
                    translatedParts.add(translatedRun)
                }
                val combined = joinScriptRunsSmartly(translatedParts)
                if (isTranslationImprovement(normalizedInput, combined, rawTranslated, srcMlKit, tgtMlKit)) {
                    rawTranslated = combined
                    rescueLabel = "混語分段修正"
                }
            }
        }

        if (rawTranslated.isBlank()) {
            throw IllegalStateException("離線翻譯未回傳譯文（$detectedCode → ${targetLanguage.code}），請至設定頁確認或重新下載語言包")
        }

        val finalTranslated = if (targetLanguage == TargetLanguage.ZH_TW) {
            toTraditionalChinese(rawTranslated)
        } else {
            rawTranslated
        }
        val backendDesc = buildString {
            append(if (rescueLabel != null) "ML Kit 離線（$rescueLabel）" else "ML Kit 離線")
            if (targetLanguage == TargetLanguage.ZH_TW) append(" + OpenCC 台灣繁中")
        }
        TranslationOutput(
            translatedText = finalTranslated,
            detectedSourceLanguageCode = detectedCode,
            usedBackendLabel = backendDesc,
            detectedConfidence = detectedConf
        )
    }

    suspend fun deleteDownloadedModel(mlKitLanguageCode: String): Boolean = withContext(Dispatchers.IO) {
        val matchingPairs = translatorPool.keys.filter {
            it.first == mlKitLanguageCode || it.second == mlKitLanguageCode
        }
        for (pair in matchingPairs) {
            mutexForPair(pair).withLock {
                readyPairs.remove(pair)
                translatorPool.remove(pair)?.let { old -> runCatching { old.close() } }
            }
        }
        readyPairs.removeIf { it.first == mlKitLanguageCode || it.second == mlKitLanguageCode }

        val deleted = runCatching {
            val model = TranslateRemoteModel.Builder(mlKitLanguageCode).build()
            remoteModelManager.deleteDownloadedModel(model).await()
            true
        }.getOrDefault(false)
        refreshDownloadedModels()
        deleted
    }

    fun close() {
        bgScope.cancel()
        val pairs = translatorPool.keys.toList()
        for (pair in pairs) {
            translatorPool.remove(pair)?.let { old -> runCatching { old.close() } }
        }
        readyPairs.clear()
        runCatching { languageIdentifier.close() }
    }

    private fun mapToMlKitLanguage(code: String): String? {
        return when (code.lowercase().substringBefore('-')) {
            "zh", "cmn" -> TranslateLanguage.CHINESE
            "en" -> TranslateLanguage.ENGLISH
            "ja" -> TranslateLanguage.JAPANESE
            "ko" -> TranslateLanguage.KOREAN
            "fr" -> TranslateLanguage.FRENCH
            "de" -> TranslateLanguage.GERMAN
            "es" -> TranslateLanguage.SPANISH
            "it" -> TranslateLanguage.ITALIAN
            "pt" -> TranslateLanguage.PORTUGUESE
            "nl" -> TranslateLanguage.DUTCH
            "pl" -> TranslateLanguage.POLISH
            "el" -> TranslateLanguage.GREEK
            "vi" -> TranslateLanguage.VIETNAMESE
            "ar" -> TranslateLanguage.ARABIC
            else -> TranslateLanguage.fromLanguageTag(code)
        }
    }

    companion object {
        val SUPPORTED_REMOTE_PACKS: List<Pair<String, String>> = listOf(
            TranslateLanguage.CHINESE to "中文",
            TranslateLanguage.JAPANESE to "日文",
            TranslateLanguage.KOREAN to "韓文",
            TranslateLanguage.FRENCH to "法文",
            TranslateLanguage.GERMAN to "德文",
            TranslateLanguage.SPANISH to "西班牙文",
            TranslateLanguage.ITALIAN to "義大利文",
            TranslateLanguage.PORTUGUESE to "葡萄牙文",
            TranslateLanguage.DUTCH to "荷蘭文",
            TranslateLanguage.POLISH to "波蘭文",
            TranslateLanguage.GREEK to "希臘文",
            TranslateLanguage.VIETNAMESE to "越南文",
            TranslateLanguage.ARABIC to "阿拉伯文"
        )

        fun displayNameForMlKit(code: String): String {
            if (code == TranslateLanguage.ENGLISH) return "英文"
            return SUPPORTED_REMOTE_PACKS.firstOrNull { it.first == code }?.second ?: code.uppercase()
        }
    }
}

/**
 * Low-latency direct online translator backed by Google Translate's `translate_a/single` endpoint.
 * Includes an LRU cache, per-interim tighter timeouts, failure circuit-breaker cooldown,
 * strict pure-Kotlin JSON parsing, chunking for long inputs, and `sl=auto` retry on echo/leaked script.
 */
class GoogleDirectTranslator {
    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(1_500L, TimeUnit.MILLISECONDS)
        .readTimeout(2_200L, TimeUnit.MILLISECONDS)
        .callTimeout(2_600L, TimeUnit.MILLISECONDS)
        .connectionPool(okhttp3.ConnectionPool(4, 5, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .build()

    /** Opens TLS/HTTP2 connection ahead of the first subtitle so it doesn't pay handshake latency. */
    fun prewarm() {
        Thread {
            try {
                val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
                    .addQueryParameter("client", "gtx").addQueryParameter("sl", "en")
                    .addQueryParameter("tl", "zh-TW").addQueryParameter("dt", "t")
                    .addQueryParameter("q", "hi").build()
                baseClient.newCall(Request.Builder().url(url).get().build()).execute().close()
            } catch (_: Throwable) { }
        }.start()
    }

    private val interimClient = baseClient.newBuilder()
        .callTimeout(1_800L, TimeUnit.MILLISECONDS)
        .build()

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<Triple<String, String, String>, TranslationOutput>(
        MAX_CACHE_ENTRIES,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Triple<String, String, String>, TranslationOutput>?
        ): Boolean = size > MAX_CACHE_ENTRIES
    }

    private val cooldownUntilMs = AtomicLong(0L)

    fun isInCooldown(): Boolean = System.currentTimeMillis() < cooldownUntilMs.get()

    suspend fun translate(
        text: String,
        sourceCodeHint: String,
        targetLanguage: TargetLanguage,
        isInterim: Boolean = false
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext TranslationOutput("", sourceCodeHint, "Google 線上直譯", 0f)
        }

        val initialSl = normalizeSlParam(sourceCodeHint)
        val cacheKey = Triple(cleanText, initialSl, targetLanguage.code)
        synchronized(cacheLock) {
            lruCache[cacheKey]?.let { return@withContext it }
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
        synchronized(cacheLock) {
            lruCache[cacheKey] = output
            if (usedSl != initialSl) {
                lruCache[Triple(cleanText, usedSl, targetLanguage.code)] = output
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
        private const val IO_COOLDOWN_MS = 2_500L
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
        modelName: String
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val url = endpointUrl.trim()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "請在設定中填入有效的 API Endpoint URL"
        }
        val messages = JSONArray().apply {
            put(
                JSONObject()
                    .put("role", "system")
                    .put(
                        "content",
                        "You are a professional translator. Translate the user's text faithfully into ${targetLanguage.displayNameZh} (${targetLanguage.code}). Output ONLY the translated text without explanations."
                    )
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
            val translated = json.optJSONArray("choices")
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
            TranslationOutput(
                translatedText = translated,
                detectedSourceLanguageCode = sourceLanguage.code,
                usedBackendLabel = "API ($modelName)"
            )
        }
    }
}
