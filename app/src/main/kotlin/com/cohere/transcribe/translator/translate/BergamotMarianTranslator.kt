package com.cohere.transcribe.translator.translate

import android.content.Context
import com.cohere.transcribe.core.CohereLanguage
import io.github.yinvoker.foxlet.DownloadOptions
import io.github.yinvoker.foxlet.DownloadStage
import io.github.yinvoker.foxlet.Foxlet
import io.github.yinvoker.foxlet.LanguagePair
import io.github.yinvoker.foxlet.ModelNotInstalledException
import io.github.yinvoker.foxlet.ModelRetention
import io.github.yinvoker.foxlet.ModelSource
import io.github.yinvoker.foxlet.PreparePolicy
import io.github.yinvoker.foxlet.Threading
import io.github.yinvoker.foxlet.VerificationMode
import io.github.yinvoker.foxlet.Workload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.time.Duration.Companion.seconds

data class BergamotPairSpec(
    val source: String,
    val target: String,
    val labelZh: String,
    val approxSizeMb: Int
) {
    val key: String get() = "$source->$target"

    fun displayLabel(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String =
        com.cohere.transcribe.core.LocalizedLanguageNames.pairLabel(source, target, lang)
}

sealed class BergamotRoute {
    data object SameLanguage : BergamotRoute()
    data class Direct(val source: String, val target: String) : BergamotRoute()
    data class Pivot(
        val firstSource: String,
        val firstTarget: String,
        val secondSource: String,
        val secondTarget: String
    ) : BergamotRoute()
}

/**
 * Pure-Kotlin router mapping Cohere / TargetLanguage codes to Mozilla Firefox Translations
 * (MarianMT / Bergamot) language pair tags and planning direct or English-pivot routes.
 */
object BergamotLanguageRouter {
    val CURATED_PAIRS: List<BergamotPairSpec> = listOf(
        BergamotPairSpec("en", "zh-Hant", "英 → 繁中", 49),
        BergamotPairSpec("zh-Hant", "en", "繁中 → 英", 52),
        BergamotPairSpec("en", "zh-Hans", "英 → 簡中", 52),
        BergamotPairSpec("zh-Hans", "en", "簡中 → 英", 55),
        BergamotPairSpec("ja", "en", "日 → 英", 55),
        BergamotPairSpec("en", "ja", "英 → 日", 50),
        BergamotPairSpec("ko", "en", "韓 → 英", 54),
        BergamotPairSpec("en", "ko", "英 → 韓", 52),
        BergamotPairSpec("fr", "en", "法 → 英", 37),
        BergamotPairSpec("en", "fr", "英 → 法", 37),
        BergamotPairSpec("de", "en", "德 → 英", 37),
        BergamotPairSpec("en", "de", "英 → 德", 37),
        BergamotPairSpec("es", "en", "西 → 英", 37),
        BergamotPairSpec("en", "es", "英 → 西", 37),
        BergamotPairSpec("it", "en", "義 → 英", 37),
        BergamotPairSpec("en", "it", "英 → 義", 37),
        BergamotPairSpec("pt", "en", "葡 → 英", 37),
        BergamotPairSpec("en", "pt", "英 → 葡", 36),
        BergamotPairSpec("nl", "en", "荷 → 英", 37),
        BergamotPairSpec("en", "nl", "英 → 荷", 36),
        BergamotPairSpec("pl", "en", "波 → 英", 37),
        BergamotPairSpec("en", "pl", "英 → 波", 36),
        BergamotPairSpec("el", "en", "希 → 英", 22),
        BergamotPairSpec("en", "el", "英 → 希", 21),
        BergamotPairSpec("vi", "en", "越 → 英", 22),
        BergamotPairSpec("en", "vi", "英 → 越", 37),
        BergamotPairSpec("ar", "en", "阿 → 英", 37),
        BergamotPairSpec("en", "ar", "英 → 阿", 36)
    )

    private val SUPPORTED_BASE_TAGS = setOf(
        "en", "ja", "ko", "fr", "de", "es", "it", "pt", "nl", "pl", "el", "vi", "ar"
    )

    fun mapTargetTag(target: TargetLanguage): String = when (target) {
        TargetLanguage.ZH_TW -> "zh-Hant"
        TargetLanguage.ZH_CN -> "zh-Hans"
        TargetLanguage.EN -> "en"
        TargetLanguage.JA -> "ja"
        TargetLanguage.KO -> "ko"
        TargetLanguage.FR -> "fr"
        TargetLanguage.DE -> "de"
        TargetLanguage.ES -> "es"
        TargetLanguage.IT -> "it"
        TargetLanguage.LA -> "la"
        TargetLanguage.PT -> "pt"
        TargetLanguage.NL -> "nl"
        TargetLanguage.PL -> "pl"
        TargetLanguage.EL -> "el"
        TargetLanguage.VI -> "vi"
        TargetLanguage.AR -> "ar"
    }

    fun mapSourceTag(
        code: String,
        text: String = "",
        preferTraditionalSource: Boolean = false
    ): String? {
        val norm = code.trim().lowercase().replace('_', '-')
        return when {
            norm == "zh-tw" || norm == "zh-hant" || norm == "zh-hk" || norm == "zh-mo" -> "zh-Hant"
            norm == "zh-cn" || norm == "zh-hans" || norm == "zh-sg" -> "zh-Hans"
            norm == "zh" || norm == "cmn" -> {
                if (preferTraditionalSource) "zh-Hant" else "zh-Hans"
            }
            norm.substringBefore('-') in SUPPORTED_BASE_TAGS -> norm.substringBefore('-')
            else -> null
        }
    }

    fun planRoute(sourceTag: String, targetTag: String): BergamotRoute {
        val src = sourceTag.trim()
        val tgt = targetTag.trim()
        if (src.equals(tgt, ignoreCase = true)) return BergamotRoute.SameLanguage
        if (src.startsWith("zh", ignoreCase = true) && tgt.startsWith("zh", ignoreCase = true)) {
            return BergamotRoute.SameLanguage
        }
        return if (src.equals("en", ignoreCase = true) || tgt.equals("en", ignoreCase = true)) {
            BergamotRoute.Direct(src, tgt)
        } else {
            BergamotRoute.Pivot(src, "en", "en", tgt)
        }
    }

    fun displayLabel(source: String, target: String): String {
        return CURATED_PAIRS.firstOrNull { it.source == source && it.target == target }?.labelZh
            ?: "$source → $target"
    }
}

data class BergamotBatchDownloadState(
    val isRunning: Boolean = false,
    val completedPacks: Int = 0,
    val totalPacks: Int = 0,
    val currentPackLabel: String = "",
    val error: String? = null
)

/**
 * On-device MarianMT / Bergamot offline translator backed by Foxlet Translate (`foxlet-v0.5.0.aar`,
 * Mozilla Firefox Translations models with ARM64 I8MM/SMMLA + SDOT + NEON kernels).
 */
class BergamotMarianTranslator(private val context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val clientMutex = Mutex()
    private val downloadMutex = Mutex()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var foxletClient: Foxlet? = null
    @Volatile
    private var closed = false
    @Volatile
    private var batchCancelRequested = false

    private val inFlightDownloads = HashMap<String, CompletableDeferred<Result<Unit>>>()

    private val _installedPairs = MutableStateFlow<Set<String>>(emptySet())
    val installedPairs: StateFlow<Set<String>> = _installedPairs.asStateFlow()

    private val _downloadingPairs = MutableStateFlow<Map<String, String>>(emptyMap())
    val downloadingPairs: StateFlow<Map<String, String>> = _downloadingPairs.asStateFlow()

    private val _batchDownloadState = MutableStateFlow(BergamotBatchDownloadState())
    val batchDownloadState: StateFlow<BergamotBatchDownloadState> = _batchDownloadState.asStateFlow()

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationOutput>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    private suspend fun getOrCreateClient(): Foxlet = clientMutex.withLock {
        check(!closed) { "BergamotMarianTranslator 已關閉" }
        foxletClient?.let { return it }
        val modelDir = File(appContext.noBackupFilesDir, "bergamot-models")
        val created = Foxlet.create(appContext) {
            models {
                directory = modelDir
                source = ModelSource.Mozilla
                downloadOptions = DownloadOptions(maxRetries = 3, resume = true)
            }
            translation {
                threading = Threading.Auto(Workload.SINGLE)
                retention = ModelRetention.Idle(300.seconds)
            }
        }
        foxletClient = created
        created
    }

    suspend fun refreshInstalledPairs(): Set<String> = withContext(Dispatchers.IO) {
        val result = runCatching {
            val client = getOrCreateClient()
            client.models.listInstalled(verification = VerificationMode.Skip)
                .map { "${it.pair.source}->${it.pair.target}" }
                .toSet()
        }.getOrDefault(_installedPairs.value)
        _installedPairs.value = result
        result
    }

    /**
     * Pre-warms already-installed Bergamot model(s) for the selected language pair so the first
     * live subtitle avoids cold model loading latency. Never triggers unexpected downloads.
     */
    suspend fun warmUp(sourceHint: CohereLanguage, targetLanguage: TargetLanguage) = withContext(Dispatchers.IO) {
        runCatching {
            val installed = refreshInstalledPairs()
            val srcCode = if (sourceHint == CohereLanguage.AUTO) "en" else sourceHint.code
            val preferTrad = "zh-Hant->en" in installed && "zh-Hans->en" !in installed
            val srcTag = BergamotLanguageRouter.mapSourceTag(srcCode, preferTraditionalSource = preferTrad) ?: return@runCatching
            val tgtTag = BergamotLanguageRouter.mapTargetTag(targetLanguage)
            val client = getOrCreateClient()
            when (val route = BergamotLanguageRouter.planRoute(srcTag, tgtTag)) {
                is BergamotRoute.SameLanguage -> Unit
                is BergamotRoute.Direct -> {
                    if ("${route.source}->${route.target}" in installed) {
                        val model = client.models.prepare(LanguagePair(route.source, route.target), PreparePolicy.LocalOnly)
                        client.translator.translate("Hi", model)
                    }
                }
                is BergamotRoute.Pivot -> {
                    if ("${route.firstSource}->${route.firstTarget}" in installed) {
                        val m1 = client.models.prepare(LanguagePair(route.firstSource, route.firstTarget), PreparePolicy.LocalOnly)
                        client.translator.translate("Hi", m1)
                    }
                    if ("${route.secondSource}->${route.secondTarget}" in installed) {
                        val m2 = client.models.prepare(LanguagePair(route.secondSource, route.secondTarget), PreparePolicy.LocalOnly)
                        client.translator.translate("Hi", m2)
                    }
                }
            }
        }
    }

    fun hasLocalRouteInstalled(sourceCode: String, targetLanguage: TargetLanguage): Boolean {
        val preferTrad = "zh-Hant->en" in _installedPairs.value && "zh-Hans->en" !in _installedPairs.value
        val srcTag = BergamotLanguageRouter.mapSourceTag(sourceCode, preferTraditionalSource = preferTrad)
            ?: return false
        val tgtTag = BergamotLanguageRouter.mapTargetTag(targetLanguage)
        return when (val route = BergamotLanguageRouter.planRoute(srcTag, tgtTag)) {
            is BergamotRoute.SameLanguage -> true
            is BergamotRoute.Direct -> "${route.source}->${route.target}" in _installedPairs.value
            is BergamotRoute.Pivot ->
                "${route.firstSource}->${route.firstTarget}" in _installedPairs.value &&
                    "${route.secondSource}->${route.secondTarget}" in _installedPairs.value
        }
    }

    suspend fun downloadPair(
        source: String,
        target: String,
        onStatus: ((String) -> Unit)? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val pairKey = "$source->$target"
        val deferred: CompletableDeferred<Result<Unit>>
        val isOwner: Boolean
        downloadMutex.withLock {
            if (pairKey in _installedPairs.value) {
                return@withContext Result.success(Unit)
            }
            val existing = inFlightDownloads[pairKey]
            if (existing != null) {
                deferred = existing
                isOwner = false
            } else {
                val created = CompletableDeferred<Result<Unit>>()
                inFlightDownloads[pairKey] = created
                deferred = created
                isOwner = true
                _downloadingPairs.update { it + (pairKey to "準備下載...") }
            }
        }
        if (!isOwner) {
            return@withContext deferred.await()
        }

        val label = BergamotLanguageRouter.displayLabel(source, target)
        val outcome = try {
            val client = getOrCreateClient()
            client.models.prepare(LanguagePair(source, target), PreparePolicy.LocalOrBundled) { progress ->
                val text = when (progress.stage) {
                    DownloadStage.CheckingLocal -> "檢查本機 $label..."
                    DownloadStage.Downloading -> {
                        val pct = if (progress.totalBytes > 0L) {
                            (progress.downloadedBytes * 100L / progress.totalBytes).coerceIn(0L, 100L)
                        } else {
                            0L
                        }
                        "下載 $label ($pct%)"
                    }
                    DownloadStage.Verifying -> "驗證 $label..."
                    DownloadStage.Ready -> "$label 已就緒"
                }
                _downloadingPairs.update { it + (pairKey to text) }
                onStatus?.invoke(text)
            }
            refreshInstalledPairs()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("下載 MarianMT / Bergamot ($label) 失敗：${t.message ?: "請檢查網路"}", t))
        } finally {
            withContext(NonCancellable) {
                downloadMutex.withLock {
                    inFlightDownloads.remove(pairKey)
                    _downloadingPairs.update { it - pairKey }
                }
            }
        }
        deferred.complete(outcome)
        outcome
    }

    private fun startDownloadInBackground(source: String, target: String) {
        val pairKey = "$source->$target"
        if (pairKey in _installedPairs.value || pairKey in _downloadingPairs.value) return
        bgScope.launch {
            downloadPair(source, target)
        }
    }

    suspend fun deletePair(source: String, target: String): Boolean = withContext(Dispatchers.IO) {
        val ok = runCatching {
            val client = getOrCreateClient()
            client.models.deleteAll(LanguagePair(source, target))
            true
        }.getOrDefault(false)
        synchronized(cacheLock) { lruCache.clear() }
        refreshInstalledPairs()
        ok
    }

    suspend fun downloadAllCuratedPairs(): Result<Int> = withContext(Dispatchers.IO) {
        if (_batchDownloadState.value.isRunning) {
            return@withContext Result.failure(IllegalStateException("正在批次下載語言包中"))
        }
        batchCancelRequested = false
        val pairs = BergamotLanguageRouter.CURATED_PAIRS
        var completed = 0
        _batchDownloadState.value = BergamotBatchDownloadState(
            isRunning = true,
            completedPacks = 0,
            totalPacks = pairs.size,
            currentPackLabel = ""
        )
        try {
            refreshInstalledPairs()
            for (spec in pairs) {
                if (batchCancelRequested) {
                    _batchDownloadState.value = BergamotBatchDownloadState(
                        isRunning = false,
                        completedPacks = completed,
                        totalPacks = pairs.size,
                        error = "已取消批次下載"
                    )
                    return@withContext Result.success(completed)
                }
                if (spec.key in _installedPairs.value) {
                    completed++
                    _batchDownloadState.update { it.copy(completedPacks = completed) }
                    continue
                }
                _batchDownloadState.update {
                    it.copy(completedPacks = completed, currentPackLabel = spec.labelZh)
                }
                val res = downloadPair(spec.source, spec.target) { status ->
                    _batchDownloadState.update { it.copy(currentPackLabel = status) }
                }
                if (res.isFailure) {
                    val errMsg = res.exceptionOrNull()?.message ?: "下載 ${spec.labelZh} 失敗"
                    _batchDownloadState.value = BergamotBatchDownloadState(
                        isRunning = false,
                        completedPacks = completed,
                        totalPacks = pairs.size,
                        error = errMsg
                    )
                    return@withContext Result.failure(IllegalStateException(errMsg))
                }
                completed++
                _batchDownloadState.update { it.copy(completedPacks = completed) }
            }
            _batchDownloadState.value = BergamotBatchDownloadState(
                isRunning = false,
                completedPacks = completed,
                totalPacks = pairs.size
            )
            Result.success(completed)
        } catch (ce: CancellationException) {
            _batchDownloadState.value = BergamotBatchDownloadState(
                isRunning = false,
                completedPacks = completed,
                totalPacks = pairs.size,
                error = "已取消批次下載"
            )
            throw ce
        }
    }

    fun cancelAllBatchDownloads() {
        batchCancelRequested = true
    }

    suspend fun deleteAllInstalledPairs(): Int = withContext(Dispatchers.IO) {
        val current = refreshInstalledPairs().toList()
        var removed = 0
        for (key in current) {
            val parts = key.split("->")
            if (parts.size == 2 && deletePair(parts[0], parts[1])) {
                removed++
            }
        }
        removed
    }

    suspend fun translate(
        text: String,
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        detectedCode: String,
        detectedConfidence: Float,
        allowDownload: Boolean = true,
        convertTraditional: Boolean = true,
        toTraditionalFn: (String) -> String,
        onStatus: ((String) -> Unit)? = null,
        bypassCache: Boolean = false,
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext TranslationOutput("", detectedCode, "MarianMT / Bergamot", 0f)
        }
        if (detectedCode.startsWith("la", ignoreCase = true) || sourceHint == CohereLanguage.LA || targetLanguage == TargetLanguage.LA) {
            throw UnsupportedOperationException("Bergamot 不支援拉丁文")
        }

        val installedNow = _installedPairs.value
        val preferTradSource = "zh-Hant->en" in installedNow && "zh-Hans->en" !in installedNow
        val srcTag = BergamotLanguageRouter.mapSourceTag(detectedCode, cleanText, preferTradSource)
            ?: if (sourceHint != CohereLanguage.AUTO) {
                BergamotLanguageRouter.mapSourceTag(sourceHint.code, cleanText, preferTradSource)
            } else {
                null
            }
            ?: throw IllegalStateException("MarianMT / Bergamot 暫不支援來源語言代碼：$detectedCode")

        val tgtTag = BergamotLanguageRouter.mapTargetTag(targetLanguage)
        val route = BergamotLanguageRouter.planRoute(srcTag, tgtTag)

        if (route is BergamotRoute.SameLanguage) {
            val result = if (targetLanguage == TargetLanguage.ZH_TW) {
                toTraditionalFn(cleanText)
            } else {
                cleanText
            }
            return@withContext TranslationOutput(
                translatedText = result,
                detectedSourceLanguageCode = detectedCode,
                usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                detectedConfidence = detectedConfidence
            )
        }

        val forceTwFlag = targetLanguage == TargetLanguage.ZH_TW || convertTraditional
        val cacheKey = "$srcTag|$tgtTag|${if (forceTwFlag) 1 else 0}|$glossaryHash|$cleanText"
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey]?.let { return@withContext it }
            }
        }

        val client = getOrCreateClient()
        val policy = if (allowDownload) PreparePolicy.LocalOrBundled else PreparePolicy.LocalOnly

        val (rawOut, backendLabel) = when (route) {
            is BergamotRoute.Direct -> {
                val directKey = "${route.source}->${route.target}"
                val wasInstalled = directKey in _installedPairs.value
                val model = try {
                    if (!wasInstalled && allowDownload) {
                        onStatus?.invoke("正在下載 MarianMT / Bergamot (${BergamotLanguageRouter.displayLabel(route.source, route.target)})...")
                    }
                    client.models.prepare(LanguagePair(route.source, route.target), policy) { p ->
                        if (p.stage == DownloadStage.Downloading && p.totalBytes > 0L) {
                            val pct = (p.downloadedBytes * 100L / p.totalBytes).coerceIn(0L, 100L)
                            onStatus?.invoke("下載 MarianMT / Bergamot ${route.source}→${route.target} ($pct%)")
                        }
                    }
                } catch (_: ModelNotInstalledException) {
                    startDownloadInBackground(route.source, route.target)
                    return@withContext TranslationOutput(
                        translatedText = "",
                        detectedSourceLanguageCode = detectedCode,
                        usedBackendLabel = "下載語言包中",
                        detectedConfidence = detectedConfidence,
                        isDownloadingModel = true,
                        statusNotice = "正在下載 MarianMT / Bergamot (${BergamotLanguageRouter.displayLabel(route.source, route.target)}) 模型..."
                    )
                }
                if (!wasInstalled) {
                    refreshInstalledPairs()
                }
                onStatus?.invoke("MarianMT / Bergamot 離線翻譯中...")
                client.translator.translate(cleanText, model) to "MarianMT / Bergamot"
            }
            is BergamotRoute.Pivot -> {
                val firstPair = LanguagePair(route.firstSource, route.firstTarget)
                val secondPair = LanguagePair(route.secondSource, route.secondTarget)
                val firstKey = "${route.firstSource}->${route.firstTarget}"
                val secondKey = "${route.secondSource}->${route.secondTarget}"
                val bothInstalled = firstKey in _installedPairs.value && secondKey in _installedPairs.value
                val firstModel = try {
                    client.models.prepare(firstPair, policy) { p ->
                        if (p.stage == DownloadStage.Downloading && p.totalBytes > 0L) {
                            val pct = (p.downloadedBytes * 100L / p.totalBytes).coerceIn(0L, 100L)
                            onStatus?.invoke("下載 Bergamot ${route.firstSource}→en ($pct%)")
                        }
                    }
                } catch (_: ModelNotInstalledException) {
                    startDownloadInBackground(route.firstSource, route.firstTarget)
                    startDownloadInBackground(route.secondSource, route.secondTarget)
                    return@withContext TranslationOutput(
                        translatedText = "",
                        detectedSourceLanguageCode = detectedCode,
                        usedBackendLabel = "下載語言包中",
                        detectedConfidence = detectedConfidence,
                        isDownloadingModel = true,
                        statusNotice = "正在下載 MarianMT / Bergamot (${route.firstSource}→en→${route.secondTarget}) 模型..."
                    )
                }
                val secondModel = try {
                    client.models.prepare(secondPair, policy) { p ->
                        if (p.stage == DownloadStage.Downloading && p.totalBytes > 0L) {
                            val pct = (p.downloadedBytes * 100L / p.totalBytes).coerceIn(0L, 100L)
                            onStatus?.invoke("下載 Bergamot en→${route.secondTarget} ($pct%)")
                        }
                    }
                } catch (_: ModelNotInstalledException) {
                    startDownloadInBackground(route.secondSource, route.secondTarget)
                    return@withContext TranslationOutput(
                        translatedText = "",
                        detectedSourceLanguageCode = detectedCode,
                        usedBackendLabel = "下載語言包中",
                        detectedConfidence = detectedConfidence,
                        isDownloadingModel = true,
                        statusNotice = "正在下載 MarianMT / Bergamot (en→${route.secondTarget}) 模型..."
                    )
                }
                if (!bothInstalled) {
                    refreshInstalledPairs()
                }
                onStatus?.invoke("MarianMT / Bergamot 離線翻譯中（經英文中繼）...")
                client.translator.translatePivot(cleanText, firstModel, secondModel) to "MarianMT / Bergamot（經英文中繼）"
            }
            BergamotRoute.SameLanguage -> error("unreachable")
        }

        val finalText = if (targetLanguage == TargetLanguage.ZH_TW) {
            toTraditionalFn(rawOut.trim())
        } else {
            rawOut.trim()
        }
        val output = TranslationOutput(
            translatedText = finalText,
            detectedSourceLanguageCode = detectedCode,
            usedBackendLabel = backendLabel,
            detectedConfidence = detectedConfidence
        )
        if (finalText.isNotBlank() && !bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = output
            }
        }
        output
    }

    override fun close() {
        if (closed) return
        closed = true
        bgScope.cancel()
        val existing = foxletClient
        foxletClient = null
        if (existing != null) {
            runCatching {
                runBlocking(Dispatchers.IO) {
                    existing.shutdown()
                }
            }
        }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 256
    }
}
