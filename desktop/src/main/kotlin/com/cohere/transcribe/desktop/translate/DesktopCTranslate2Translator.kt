package com.cohere.transcribe.desktop.translate

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.pickText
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
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Verified Hugging Face CTranslate2 packs (`M2M100-418M INT8`, `OPUS-MT-tc-big`, and `OPUS-MT`).
 * Executed natively by the bundled C++ `cohere-ct2-worker` — zero Python, zero Ollama, 0 MB VRAM.
 */
enum class Ct2ModelPack(
    val id: String,
    val displayNameZh: String,
    val subtitleZh: String,
    val shortBadgeZh: String,
    val isMultilingual: Boolean,
    val srcLangCode: String,
    val tgtLangCode: String,
    val totalApproxBytes: Long,
    val files: List<DesktopModelFileSpec>
) {
    M2M100_418M(
        id = "m2m100-418m-ct2-int8",
        displayNameZh = "M2M100-418M (CTranslate2 INT8 • 全 15 語單包推薦)",
        subtitleZh = "約 473 MB • 支援 15 語離線互譯 • C++ 原生引擎 0 MB 顯存佔用",
        shortBadgeZh = "CT2 M2M100-418M",
        isMultilingual = true,
        srcLangCode = "*",
        tgtLangCode = "*",
        totalApproxBytes = 496_016_000L,
        files = ct2M2mFiles("VoragoStudios/gct-m2m100-418m-ct2", 490_667_752L, 2_423_393L, 2_924_622L)
    ),
    OPUS_EN_ZH(
        id = "opus-mt-en-zh",
        displayNameZh = "OPUS-MT 英 → 中 (INT8 • 極速輕量)",
        subtitleZh = "約 79 MB • 英文即時翻繁體中文",
        shortBadgeZh = "CT2 英→中",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "zh",
        totalApproxBytes = 82_482_780L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-en-zh/", 79_567_635L, 1_303_887L, 806_435L, 804_600L)
    ),
    OPUS_ZH_EN(
        id = "opus-mt-zh-en",
        displayNameZh = "OPUS-MT 中 → 英 (INT8 • 極速輕量)",
        subtitleZh = "約 79 MB • 繁／簡中文即時翻英文",
        shortBadgeZh = "CT2 中→英",
        isMultilingual = false,
        srcLangCode = "zh",
        tgtLangCode = "en",
        totalApproxBytes = 82_483_063L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-zh-en/", 79_567_635L, 1_303_998L, 804_677L, 806_530L)
    ),
    OPUS_JA_EN(
        id = "opus-mt-ja-en",
        displayNameZh = "OPUS-MT 日 → 英 (INT8 • 樞紐必備)",
        subtitleZh = "約 76 MB • 可自動串接「英→中」實現高速日翻中",
        shortBadgeZh = "CT2 日→英",
        isMultilingual = false,
        srcLangCode = "ja",
        tgtLangCode = "en",
        totalApproxBytes = 80_132_256L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-ja-en/", 77_339_435L, 1_208_862L, 781_853L, 801_883L)
    ),
    OPUS_JA_ZH(
        id = "opus-mt-ja-zh",
        displayNameZh = "OPUS-MT 日 → 中 (INT8 • 單跳直譯推薦)",
        subtitleZh = "約 79 MB • 日文直接翻中文（免經英文中轉，延遲減半）",
        shortBadgeZh = "CT2 日→中",
        isMultilingual = false,
        srcLangCode = "ja",
        tgtLangCode = "zh",
        totalApproxBytes = 83_619_974L,
        files = ct2OpusFiles("guxiangzhuier/opus-mt-ja-zh-ct2-int8", "", 79_568_155L, 1_427_317L, 1_312_134L, 1_312_134L)
    ),
    OPUS_TC_BIG_EN_JA(
        id = "opus-mt-tc-big-en-ja",
        displayNameZh = "OPUS-MT-tc-big 英 → 日 (INT8 • 高品質)",
        subtitleZh = "約 204 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 英→日",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "ja",
        totalApproxBytes = 214_447_185L,
        files = ct2OpusFiles("D-D-D-WED/opus-mt-tc-big-en-ja-ct2", "", 212_167_123L, 757_640L, 719_585L, 802_604L)
    ),
    OPUS_TC_BIG_ZH_JA(
        id = "opus-mt-tc-big-zh-ja",
        displayNameZh = "OPUS-MT-tc-big 中 → 日 (FP16 • 直譯高品質)",
        subtitleZh = "約 403 MB • 中文直接翻日文（免經英文中轉）",
        shortBadgeZh = "CT2 big 中→日",
        isMultilingual = false,
        srcLangCode = "zh",
        tgtLangCode = "ja",
        totalApproxBytes = 422_671_290L,
        files = ct2OpusFiles("ooeoeo/opus-mt-tc-big-zh-ja-ct2-float16", "", 420_423_239L, 725_639L, 719_585L, 802_604L)
    ),
    OPUS_TC_BIG_EN_KO(
        id = "opus-mt-tc-big-en-ko",
        displayNameZh = "OPUS-MT-tc-big 英 → 韓 (FP16 • 高品質)",
        subtitleZh = "約 403 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 英→韓",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "ko",
        totalApproxBytes = 422_774_783L,
        files = ct2OpusFiles("ooeoeo/opus-mt-tc-big-en-ko-ct2-float16", "", 420_423_239L, 745_968L, 789_870L, 815_483L)
    ),
    OPUS_TC_BIG_KO_EN(
        id = "opus-mt-tc-big-ko-en",
        displayNameZh = "OPUS-MT-tc-big 韓 → 英 (FP16 • 高品質)",
        subtitleZh = "約 403 MB • 可自動串接「英→中」實現高品質韓翻中",
        shortBadgeZh = "CT2 big 韓→英",
        isMultilingual = false,
        srcLangCode = "ko",
        tgtLangCode = "en",
        totalApproxBytes = 422_559_410L,
        files = ct2OpusFiles("ooeoeo/opus-mt-tc-big-ko-en-ct2-float16", "", 420_423_239L, 530_595L, 815_483L, 789_870L)
    ),
    OPUS_KO_EN(
        id = "opus-mt-ko-en",
        displayNameZh = "OPUS-MT 韓 → 英 (INT8 • 輕量)",
        subtitleZh = "約 79 MB • 輕量高速韓翻英",
        shortBadgeZh = "CT2 韓→英",
        isMultilingual = false,
        srcLangCode = "ko",
        tgtLangCode = "en",
        totalApproxBytes = 82_628_751L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-ko-en/", 79_567_635L, 1_405_962L, 841_805L, 813_126L)
    ),
    OPUS_TC_BIG_EN_FR(
        id = "opus-mt-tc-big-en-fr",
        displayNameZh = "OPUS-MT-tc-big 英 → 法 (INT8)",
        subtitleZh = "約 226 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 英→法",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "fr",
        totalApproxBytes = 236_408_179L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-en-fr/", 233_813_603L, 971_990L, 802_408L, 819_955L)
    ),
    OPUS_TC_BIG_FR_EN(
        id = "opus-mt-tc-big-fr-en",
        displayNameZh = "OPUS-MT-tc-big 法 → 英 (INT8)",
        subtitleZh = "約 226 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 法→英",
        isMultilingual = false,
        srcLangCode = "fr",
        tgtLangCode = "en",
        totalApproxBytes = 236_408_179L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-fr-en/", 233_813_603L, 971_990L, 819_955L, 802_408L)
    ),
    OPUS_TC_BIG_EN_ES(
        id = "opus-mt-tc-big-en-es",
        displayNameZh = "OPUS-MT-tc-big 英 → 西 (INT8)",
        subtitleZh = "約 228 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 英→西",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "es",
        totalApproxBytes = 238_516_411L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-en-es/", 235_883_903L, 1_003_932L, 804_235L, 824_118L)
    ),
    OPUS_ES_EN(
        id = "opus-mt-es-en",
        displayNameZh = "OPUS-MT 西 → 英 (INT8)",
        subtitleZh = "約 79 MB • 輕量高速西翻英",
        shortBadgeZh = "CT2 西→英",
        isMultilingual = false,
        srcLangCode = "es",
        tgtLangCode = "en",
        totalApproxBytes = 82_471_554L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-es-en/", 79_567_635L, 1_276_136L, 825_924L, 801_636L)
    ),
    OPUS_TC_BIG_EN_IT(
        id = "opus-mt-tc-big-en-it",
        displayNameZh = "OPUS-MT-tc-big 英 → 義 (INT8)",
        subtitleZh = "約 227 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 英→義",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "it",
        totalApproxBytes = 237_853_755L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-en-it/", 235_260_753L, 969_793L, 802_852L, 820_134L)
    ),
    OPUS_TC_BIG_IT_EN(
        id = "opus-mt-tc-big-it-en",
        displayNameZh = "OPUS-MT-tc-big 義 → 英 (INT8)",
        subtitleZh = "約 227 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 義→英",
        isMultilingual = false,
        srcLangCode = "it",
        tgtLangCode = "en",
        totalApproxBytes = 237_853_755L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-it-en/", 235_260_753L, 969_793L, 820_134L, 802_852L)
    ),
    OPUS_TC_BIG_EN_PT(
        id = "opus-mt-tc-big-en-pt",
        displayNameZh = "OPUS-MT-tc-big 英 → 葡 (INT8)",
        subtitleZh = "約 227 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 英→葡",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "pt",
        totalApproxBytes = 238_261_623L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-en-pt/", 235_625_373L, 1_008_431L, 802_741L, 824_855L)
    ),
    OPUS_TC_BIG_EN_AR(
        id = "opus-mt-tc-big-en-ar",
        displayNameZh = "OPUS-MT-tc-big 英 → 阿 (INT8)",
        subtitleZh = "約 234 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 英→阿",
        isMultilingual = false,
        srcLangCode = "en",
        tgtLangCode = "ar",
        totalApproxBytes = 245_800_707L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-en-ar/", 242_290_503L, 1_787_481L, 806_127L, 916_373L)
    ),
    OPUS_TC_BIG_AR_EN(
        id = "opus-mt-tc-big-ar-en",
        displayNameZh = "OPUS-MT-tc-big 阿 → 英 (INT8)",
        subtitleZh = "約 234 MB • 大型 Transformer 架構",
        shortBadgeZh = "CT2 big 阿→英",
        isMultilingual = false,
        srcLangCode = "ar",
        tgtLangCode = "en",
        totalApproxBytes = 245_647_204L,
        files = ct2OpusFiles("KaanGoker/getsubtitles-translation", "opus-mt-tc-big-ar-en/", 242_148_363L, 1_779_312L, 915_066L, 804_240L)
    );

    fun directory(rootDir: File = DesktopPlatform.ct2ModelsRootDir()): File =
        File(rootDir, id).apply { mkdirs() }

    fun isDownloaded(rootDir: File = DesktopPlatform.ct2ModelsRootDir()): Boolean {
        val dir = File(rootDir, id)
        if (!dir.isDirectory) return false
        return files.all { spec ->
            val f = File(dir, spec.fileName)
            f.isFile && f.length() >= (spec.expectedSizeBytes * 99L / 100L)
        }
    }

    companion object {
        fun fromId(id: String): Ct2ModelPack? = entries.firstOrNull { it.id == id }

        val opusQuickPacks: List<Ct2ModelPack>
            get() = listOf(
                OPUS_EN_ZH,
                OPUS_ZH_EN,
                OPUS_JA_EN,
                OPUS_JA_ZH,
                OPUS_TC_BIG_EN_JA,
                OPUS_TC_BIG_ZH_JA,
                OPUS_TC_BIG_KO_EN,
                OPUS_TC_BIG_EN_KO,
                OPUS_TC_BIG_EN_FR,
                OPUS_TC_BIG_FR_EN,
                OPUS_TC_BIG_EN_ES,
                OPUS_ES_EN,
                OPUS_TC_BIG_EN_IT,
                OPUS_TC_BIG_IT_EN,
                OPUS_TC_BIG_EN_PT,
                OPUS_TC_BIG_EN_AR,
                OPUS_TC_BIG_AR_EN
            )
    }
}

private fun ct2M2mFiles(repo: String, modelBytes: Long, spmBytes: Long, vocabBytes: Long): List<DesktopModelFileSpec> = listOf(
    DesktopModelFileSpec("model.bin", "https://huggingface.co/$repo/resolve/main/model.bin", modelBytes),
    DesktopModelFileSpec("config.json", "https://huggingface.co/$repo/resolve/main/config.json", 233L),
    DesktopModelFileSpec("shared_vocabulary.json", "https://huggingface.co/$repo/resolve/main/shared_vocabulary.json", vocabBytes),
    DesktopModelFileSpec("sentencepiece.bpe.model", "https://huggingface.co/$repo/resolve/main/sentencepiece.bpe.model", spmBytes)
)

private fun ct2OpusFiles(
    repo: String,
    prefix: String,
    modelBytes: Long,
    vocabBytes: Long,
    srcSpmBytes: Long,
    tgtSpmBytes: Long
): List<DesktopModelFileSpec> = listOf(
    DesktopModelFileSpec("model.bin", "https://huggingface.co/$repo/resolve/main/${prefix}model.bin", modelBytes),
    DesktopModelFileSpec("config.json", "https://huggingface.co/$repo/resolve/main/${prefix}config.json", 223L),
    DesktopModelFileSpec("shared_vocabulary.json", "https://huggingface.co/$repo/resolve/main/${prefix}shared_vocabulary.json", vocabBytes),
    DesktopModelFileSpec("source.spm", "https://huggingface.co/$repo/resolve/main/${prefix}source.spm", srcSpmBytes),
    DesktopModelFileSpec("target.spm", "https://huggingface.co/$repo/resolve/main/${prefix}target.spm", tgtSpmBytes)
)

fun Ct2ModelPack.displayName(lang: ResolvedUiLanguage): String = when (this) {
    Ct2ModelPack.M2M100_418M -> pickText(
        lang,
        "M2M100-418M (INT8 • 全 15 語單包推薦)",
        "M2M100-418M (INT8 • All 15 Languages)",
        "M2M100-418M (INT8・全15言語単一パック)",
        "M2M100-418M (INT8 • 15개 언어 단일 팩)",
        "M2M100-418M (INT8 • 全 15 语单包推荐)"
    )
    else -> displayNameZh
}

fun Ct2ModelPack.subtitle(lang: ResolvedUiLanguage): String = when (this) {
    Ct2ModelPack.M2M100_418M -> pickText(
        lang,
        "約 473 MB • 支援 15 語離線互譯 • C++ 原生引擎 0 MB 顯存佔用",
        "~473 MB • Offline 15-language translation • Native C++, 0 MB VRAM",
        "約 473 MB • 15言語オフライン相互翻訳 • ネイティブ C++ / VRAM 0 MB",
        "약 473 MB • 15개 언어 오프라인 상호 번역 • 네이티브 C++, VRAM 0 MB",
        "约 473 MB • 支持 15 语离线互译 • C++ 原生引擎 0 MB 显存占用"
    )
    else -> subtitleZh
}

data class Ct2DownloadProgress(
    val pack: Ct2ModelPack,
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

data class Ct2EngineSnapshot(
    val loadedPack: Ct2ModelPack? = null,
    val isRunning: Boolean = false,
    val lastUsedMs: Long = 0L,
    val lastError: String? = null
)

sealed interface Ct2RoutePlan {
    data object SameLanguage : Ct2RoutePlan
    data class Direct(val pack: Ct2ModelPack) : Ct2RoutePlan
    data class PivotViaEnglish(val firstPack: Ct2ModelPack, val secondPack: Ct2ModelPack) : Ct2RoutePlan
    data class MissingPacks(val recommendedPacks: List<Ct2ModelPack>) : Ct2RoutePlan
}

data class Ct2BatchDownloadState(
    val isDownloading: Boolean = false,
    val completedCount: Int = 0,
    val totalCount: Int = Ct2ModelPack.opusQuickPacks.size,
    val currentPack: Ct2ModelPack? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val error: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Manages CTranslate2 model downloads, routing, LRU caching, and the native `cohere-ct2-worker` subprocess.
 * The native worker keeps up to 2 small OPUS-MT packs hot for zero-reload English pivot, or 1 exclusive M2M100 pack;
 * `unload()` kills the worker to free 100% OS memory.
 */
class DesktopCTranslate2Translator(
    private val modelsRootDir: File = DesktopPlatform.ct2ModelsRootDir()
) : Closeable {
    private val workerMutex = Mutex()
    private val batchDownloadMutex = Mutex()
    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _installedPacks = MutableStateFlow<Set<Ct2ModelPack>>(emptySet())
    val installedPacks: StateFlow<Set<Ct2ModelPack>> = _installedPacks.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<Ct2ModelPack, Ct2DownloadProgress>>(emptyMap())
    val downloadProgress: StateFlow<Map<Ct2ModelPack, Ct2DownloadProgress>> = _downloadProgress.asStateFlow()

    private val _batchDownloadState = MutableStateFlow(Ct2BatchDownloadState())
    val batchDownloadState: StateFlow<Ct2BatchDownloadState> = _batchDownloadState.asStateFlow()

    private val _snapshot = MutableStateFlow(Ct2EngineSnapshot())
    val snapshot: StateFlow<Ct2EngineSnapshot> = _snapshot.asStateFlow()

    private val cancelFlags = mutableMapOf<Ct2ModelPack, AtomicBoolean>()
    private val batchCancelFlag = AtomicBoolean(false)

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationOutput>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    private var workerProcess: Process? = null
    private var workerWriter: BufferedWriter? = null
    private var workerReader: BufferedReader? = null
    private val loadedSlotKeys = LinkedHashSet<String>()

    val opusPackOrder: List<Ct2ModelPack>
        get() = Ct2ModelPack.opusQuickPacks

    val hasAnyInstalledPack: Boolean
        get() = _installedPacks.value.isNotEmpty() || Ct2ModelPack.entries.any { it.isDownloaded(modelsRootDir) }

    val isRunning: Boolean
        get() = workerProcess?.isAlive == true && _snapshot.value.isRunning

    val lastUsedMs: Long
        get() = _snapshot.value.lastUsedMs

    init {
        refreshInstalledPacks()
    }

    fun refreshInstalledPacks() {
        val found = Ct2ModelPack.entries.filter { it.isDownloaded(modelsRootDir) }.toSet()
        _installedPacks.value = found
    }

    fun installedOpusPackCount(): Int {
        val installed = _installedPacks.value
        return opusPackOrder.count { it in installed }
    }

    fun isAllOpusPacksInstalled(): Boolean = installedOpusPackCount() == opusPackOrder.size

    fun cancelDownload(pack: Ct2ModelPack) {
        synchronized(cancelFlags) {
            cancelFlags[pack]?.set(true)
        }
    }

    fun cancelAllOpusDownloads() {
        batchCancelFlag.set(true)
        synchronized(cancelFlags) {
            cancelFlags.values.forEach { it.set(true) }
        }
    }

    suspend fun downloadPack(
        pack: Ct2ModelPack,
        onProgress: ((Ct2DownloadProgress) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val flag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[pack]?.set(true)
            cancelFlags[pack] = flag
        }

        val targetDir = pack.directory(modelsRootDir)
        val totalExpected = pack.files.sumOf { it.expectedSizeBytes }

        try {
            var completedBefore = 0L
            for (spec in pack.files) {
                if (flag.get()) throw CancellationException("下載已取消")
                val finalFile = File(targetDir, spec.fileName)
                if (finalFile.isFile && finalFile.length() >= (spec.expectedSizeBytes * 99L / 100L)) {
                    completedBefore += finalFile.length()
                    continue
                }
                val partFile = File(targetDir, "${spec.fileName}.part")
                val existingBytes = if (partFile.isFile) partFile.length() else 0L
                val reqBuilder = Request.Builder().url(spec.url)
                if (existingBytes > 0L) reqBuilder.addHeader("Range", "bytes=$existingBytes-")

                downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        if (resp.code == 416 && partFile.isFile) {
                            partFile.delete()
                            throw IllegalStateException("續傳偏移錯誤，請重試下載")
                        }
                        throw IllegalStateException("下載失敗 (${spec.fileName}): HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("伺服器未回傳檔案內容")
                    val append = resp.code == 206 && existingBytes > 0L
                    var writtenForFile = if (append) existingBytes else 0L
                    val startNs = System.nanoTime()
                    var bytesSinceStart = 0L
                    var lastEmitMs = 0L
                    val buf = ByteArray(128 * 1024)

                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (append) raf.seek(existingBytes) else raf.setLength(0L)
                        body.byteStream().use { input ->
                            while (true) {
                                if (flag.get()) throw CancellationException("下載已取消")
                                val read = input.read(buf)
                                if (read == -1) break
                                raf.write(buf, 0, read)
                                writtenForFile += read
                                bytesSinceStart += read
                                val nowMs = System.nanoTime() / 1_000_000L
                                if (nowMs - lastEmitMs >= 150L) {
                                    val elapsedSec = ((System.nanoTime() - startNs) / 1e9).coerceAtLeast(0.05)
                                    val dp = Ct2DownloadProgress(
                                        pack = pack,
                                        isDownloading = true,
                                        currentFileName = spec.fileName,
                                        downloadedBytes = completedBefore + writtenForFile,
                                        totalBytes = totalExpected,
                                        speedBytesPerSec = (bytesSinceStart / elapsedSec).toLong()
                                    )
                                    updateDownloadProgress(dp)
                                    onProgress?.invoke(dp)
                                    lastEmitMs = nowMs
                                }
                            }
                        }
                    }
                    if (finalFile.exists()) finalFile.delete()
                    check(partFile.renameTo(finalFile)) { "無法儲存模型檔案：${spec.fileName}" }
                    completedBefore += finalFile.length()
                }
            }
            refreshInstalledPacks()
            val doneDp = Ct2DownloadProgress(
                pack = pack,
                isDownloading = false,
                downloadedBytes = totalExpected,
                totalBytes = totalExpected
            )
            updateDownloadProgress(doneDp)
            onProgress?.invoke(doneDp)
            Result.success(targetDir)
        } catch (ce: CancellationException) {
            updateDownloadProgress(Ct2DownloadProgress(pack = pack, isDownloading = false, error = "下載已取消"))
            Result.failure(ce)
        } catch (e: Exception) {
            updateDownloadProgress(
                Ct2DownloadProgress(pack = pack, isDownloading = false, totalBytes = totalExpected, error = e.message ?: "下載失敗")
            )
            Result.failure(e)
        }
    }

    suspend fun downloadAllOpusPacks(): Result<Int> = withContext(Dispatchers.IO) {
        if (!batchDownloadMutex.tryLock()) {
            return@withContext Result.failure(IllegalStateException("全套語言包正在下載中"))
        }
        batchCancelFlag.set(false)
        val packs = opusPackOrder
        val totalAllBytes = packs.sumOf { p -> p.files.sumOf { it.expectedSizeBytes } }
        var completedBytesBefore = 0L
        var doneCount = 0
        try {
            refreshInstalledPacks()
            val alreadyInstalled = _installedPacks.value
            for (pack in packs) {
                val packBytes = pack.files.sumOf { it.expectedSizeBytes }
                if (pack in alreadyInstalled && pack.isDownloaded(modelsRootDir)) {
                    doneCount++
                    completedBytesBefore += packBytes
                    _batchDownloadState.value = Ct2BatchDownloadState(
                        isDownloading = true,
                        completedCount = doneCount,
                        totalCount = packs.size,
                        currentPack = pack,
                        downloadedBytes = completedBytesBefore,
                        totalBytes = totalAllBytes
                    )
                    continue
                }
                if (batchCancelFlag.get()) {
                    throw CancellationException("全套語言包下載已取消")
                }
                val baseBefore = completedBytesBefore
                val activeDone = doneCount
                _batchDownloadState.value = Ct2BatchDownloadState(
                    isDownloading = true,
                    completedCount = activeDone,
                    totalCount = packs.size,
                    currentPack = pack,
                    downloadedBytes = baseBefore,
                    totalBytes = totalAllBytes
                )
                val res = downloadPack(pack) { dp ->
                    _batchDownloadState.value = Ct2BatchDownloadState(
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
                        throw CancellationException("全套語言包下載已取消")
                    }
                    throw err ?: IllegalStateException("下載 ${pack.shortBadgeZh} 失敗")
                }
                doneCount++
                completedBytesBefore += packBytes
            }
            refreshInstalledPacks()
            _batchDownloadState.value = Ct2BatchDownloadState(
                isDownloading = false,
                completedCount = doneCount,
                totalCount = packs.size,
                currentPack = null,
                downloadedBytes = totalAllBytes,
                totalBytes = totalAllBytes
            )
            Result.success(doneCount)
        } catch (ce: CancellationException) {
            _batchDownloadState.value = Ct2BatchDownloadState(
                isDownloading = false,
                completedCount = doneCount,
                totalCount = packs.size,
                downloadedBytes = completedBytesBefore,
                totalBytes = totalAllBytes,
                error = "下載已取消"
            )
            Result.failure(ce)
        } catch (e: Exception) {
            _batchDownloadState.value = Ct2BatchDownloadState(
                isDownloading = false,
                completedCount = doneCount,
                totalCount = packs.size,
                downloadedBytes = completedBytesBefore,
                totalBytes = totalAllBytes,
                error = e.message ?: "全套下載失敗"
            )
            Result.failure(e)
        } finally {
            batchDownloadMutex.unlock()
        }
    }

    suspend fun deletePack(pack: Ct2ModelPack): Boolean = withContext(Dispatchers.IO) {
        workerMutex.withLock {
            if (_snapshot.value.loadedPack == pack) {
                stopWorkerLocked()
            }
            synchronized(cacheLock) { lruCache.clear() }
            val ok = runCatching { File(modelsRootDir, pack.id).deleteRecursively() }.getOrDefault(false)
            refreshInstalledPacks()
            ok
        }
    }

    suspend fun deleteAllOpusPacks(): Int = withContext(Dispatchers.IO) {
        workerMutex.withLock {
            if (_snapshot.value.loadedPack != null && _snapshot.value.loadedPack?.isMultilingual == false) {
                stopWorkerLocked()
            }
            synchronized(cacheLock) { lruCache.clear() }
            var removed = 0
            for (pack in opusPackOrder) {
                val dir = File(modelsRootDir, pack.id)
                if (dir.exists() && runCatching { dir.deleteRecursively() }.getOrDefault(false)) {
                    removed++
                }
            }
            refreshInstalledPacks()
            _batchDownloadState.value = Ct2BatchDownloadState(totalCount = opusPackOrder.size)
            removed
        }
    }

    suspend fun warmUp(
        sourceHint: CohereLanguage,
        targetLanguage: TargetLanguage,
        preferredMode: String = "opus_mt",
        numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8)
    ) = withContext(Dispatchers.IO) {
        val installed = _installedPacks.value.ifEmpty {
            refreshInstalledPacks()
            _installedPacks.value
        }
        if (installed.isEmpty()) return@withContext
        val srcBase = if (sourceHint == CohereLanguage.AUTO) {
            if (targetLanguage == TargetLanguage.EN) "zh" else "en"
        } else {
            sourceHint.code
        }
        val tgtBase = targetLanguage.code.lowercase(Locale.ROOT).substringBefore('-')
            .let { if (it == "cmn") "zh" else it }
        when (val plan = planRoute(srcBase, tgtBase, installed, preferredMode)) {
            is Ct2RoutePlan.Direct -> runCatching {
                workerMutex.withLock {
                    preloadModelLocked(
                        modelDir = File(modelsRootDir, plan.pack.id),
                        modelType = if (plan.pack.isMultilingual) "m2m100" else "opus_mt",
                        pack = plan.pack,
                        numThreads = numThreads
                    )
                }
            }
            is Ct2RoutePlan.PivotViaEnglish -> runCatching {
                workerMutex.withLock {
                    preloadModelLocked(
                        modelDir = File(modelsRootDir, plan.firstPack.id),
                        modelType = if (plan.firstPack.isMultilingual) "m2m100" else "opus_mt",
                        pack = plan.firstPack,
                        numThreads = numThreads
                    )
                    preloadModelLocked(
                        modelDir = File(modelsRootDir, plan.secondPack.id),
                        modelType = if (plan.secondPack.isMultilingual) "m2m100" else "opus_mt",
                        pack = plan.secondPack,
                        numThreads = numThreads
                    )
                }
            }
            else -> Unit
        }
    }

    suspend fun translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        preferredMode: String = "auto",
        customModelDir: String = "",
        convertChineseToTraditional: Boolean = true,
        isInterim: Boolean = false,
        lowLatencyMode: Boolean = false,
        numThreads: Int = DesktopPlatform.cpuCores.coerceIn(4, 8),
        bypassCache: Boolean = false,
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            return@withContext TranslationOutput("", sourceLanguage.code, "CTranslate2", 0f)
        }
        val detection = OfflineLanguageDetector.detect(clean, sourceLanguage)
        val tgtBase = targetLanguage.code.lowercase(Locale.ROOT).substringBefore('-')
            .let { if (it == "cmn") "zh" else it }

        if (detection.baseCode == tgtBase) {
            val outText = if (targetLanguage == TargetLanguage.ZH_TW) {
                OpenCcResourceLoader.toTraditional(clean)
            } else {
                clean
            }
            return@withContext TranslationOutput(
                translatedText = outText,
                detectedSourceLanguageCode = detection.baseCode,
                usedBackendLabel = if (targetLanguage == TargetLanguage.ZH_TW) "OpenCC 繁中轉換" else "原語言直出",
                detectedConfidence = detection.confidence
            )
        }

        val effectiveThreads = if (lowLatencyMode) numThreads.coerceIn(2, 4) else numThreads
        val useFastDecode = isInterim || lowLatencyMode
        val beamSize = if (useFastDecode) 1 else 2
        val maxDecodeLen = if (isInterim) 48 else if (lowLatencyMode) 96 else 160

        // Handle optional custom CTranslate2 directory if provided and contains model.bin
        val customDir = customModelDir.trim().takeIf { it.isNotEmpty() }?.let(::File)
        if (customDir != null && File(customDir, "model.bin").isFile) {
            val isM2m = File(customDir, "sentencepiece.bpe.model").isFile
            val out = workerMutex.withLock {
                translateChunksLocked(
                    text = clean,
                    modelDir = customDir,
                    modelType = if (isM2m) "m2m100" else "opus_mt",
                    pack = null,
                    srcLangToken = if (isM2m) m2mLangToken(detection.baseCode) else "",
                    tgtLangToken = if (isM2m) m2mLangToken(tgtBase) else "",
                    isInterim = isInterim,
                    numThreads = effectiveThreads,
                    beamSize = beamSize,
                    maxDecodingLength = maxDecodeLen
                )
            }
            val finalText = if (targetLanguage == TargetLanguage.ZH_TW) {
                OpenCcResourceLoader.toTraditional(out)
            } else out
            return@withContext TranslationOutput(
                translatedText = finalText,
                detectedSourceLanguageCode = detection.baseCode,
                usedBackendLabel = "CT2 自訂離線",
                detectedConfidence = detection.confidence
            )
        }

        val installed = _installedPacks.value.ifEmpty {
            refreshInstalledPacks()
            _installedPacks.value
        }
        val plan = planRoute(
            sourceBaseCode = detection.baseCode,
            targetBaseCode = tgtBase,
            installed = installed,
            preferredMode = preferredMode
        )

        val forceTwFlag = targetLanguage == TargetLanguage.ZH_TW || convertChineseToTraditional
        val cacheKey = "${detection.baseCode}|${targetLanguage.code}|$forceTwFlag|$preferredMode|$glossaryHash|$clean"
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey]?.let { return@withContext it }
            }
        }

        val (translated, label) = when (plan) {
            is Ct2RoutePlan.SameLanguage -> clean to "原語言直出"
            is Ct2RoutePlan.Direct -> {
                val p = plan.pack
                val prepared = if (p.isMultilingual && detection.baseCode == "zh") {
                    TraditionalToSimplifiedMap.toSimplified(clean)
                } else clean
                val res = workerMutex.withLock {
                    translateChunksLocked(
                        text = prepared,
                        modelDir = File(modelsRootDir, p.id),
                        modelType = if (p.isMultilingual) "m2m100" else "opus_mt",
                        pack = p,
                        srcLangToken = if (p.isMultilingual) m2mLangToken(detection.baseCode) else "",
                        tgtLangToken = if (p.isMultilingual) m2mLangToken(tgtBase) else "",
                        isInterim = isInterim,
                        numThreads = effectiveThreads,
                        beamSize = beamSize,
                        maxDecodingLength = maxDecodeLen
                    )
                }
                res to p.shortBadgeZh
            }
            is Ct2RoutePlan.PivotViaEnglish -> {
                val p1 = plan.firstPack
                val p2 = plan.secondPack
                val finalOut = workerMutex.withLock {
                    val dir1 = File(modelsRootDir, p1.id)
                    val dir2 = File(modelsRootDir, p2.id)
                    val type1 = if (p1.isMultilingual) "m2m100" else "opus_mt"
                    val type2 = if (p2.isMultilingual) "m2m100" else "opus_mt"
                    // Ensure both slots are hot in one lock acquisition so zero cmd:load IPC runs per sentence.
                    preloadModelLocked(dir1, type1, p1, effectiveThreads)
                    preloadModelLocked(dir2, type2, p2, effectiveThreads)
                    val enText = translateChunksLocked(
                        text = clean,
                        modelDir = dir1,
                        modelType = type1,
                        pack = p1,
                        srcLangToken = if (p1.isMultilingual) m2mLangToken(detection.baseCode) else "",
                        tgtLangToken = if (p1.isMultilingual) "__en__" else "",
                        isInterim = isInterim,
                        numThreads = effectiveThreads,
                        beamSize = beamSize,
                        maxDecodingLength = maxDecodeLen
                    )
                    translateChunksLocked(
                        text = enText,
                        modelDir = dir2,
                        modelType = type2,
                        pack = p2,
                        srcLangToken = if (p2.isMultilingual) "__en__" else "",
                        tgtLangToken = if (p2.isMultilingual) m2mLangToken(tgtBase) else "",
                        isInterim = isInterim,
                        numThreads = effectiveThreads,
                        beamSize = beamSize,
                        maxDecodingLength = maxDecodeLen
                    )
                }
                finalOut to "${p1.shortBadgeZh} → ${p2.shortBadgeZh.removePrefix("CT2 ")}"
            }
            is Ct2RoutePlan.MissingPacks -> {
                val recNames = plan.recommendedPacks.joinToString("、") { it.shortBadgeZh }
                if (preferredMode.equals("opus_mt", ignoreCase = true)) {
                    error("尚未完整安裝 OPUS-MT 全套 16 組語言包（目前缺：$recNames），請至設定點擊「一鍵全裝全部 16 組 OPUS-MT 語言包」")
                } else {
                    error("尚未安裝對應的 CTranslate2 模型（建議下載：$recNames）")
                }
            }
        }

        val postProcessed = if (targetLanguage == TargetLanguage.ZH_TW) {
            OpenCcResourceLoader.toTraditional(translated)
        } else {
            translated
        }
        val output = TranslationOutput(
            translatedText = postProcessed,
            detectedSourceLanguageCode = detection.baseCode,
            usedBackendLabel = label,
            detectedConfidence = detection.confidence
        )
        if (!isInterim && !bypassCache && output.translatedText.isNotBlank()) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = output
            }
        }
        output
    }

    private fun preloadModelLocked(
        modelDir: File,
        modelType: String,
        pack: Ct2ModelPack?,
        numThreads: Int
    ) {
        val modelKey = "${modelDir.absolutePath}|$modelType|$numThreads"
        ensureWorkerStartedLocked()
        if (modelKey in loadedSlotKeys) {
            loadedSlotKeys.remove(modelKey)
            loadedSlotKeys.add(modelKey)
            _snapshot.update { it.copy(loadedPack = pack, isRunning = true, lastError = null) }
            return
        }
        val loadReq = JSONObject()
            .put("cmd", "load")
            .put("modelDir", modelDir.absolutePath)
            .put("modelType", modelType)
            .put("computeType", "int8")
            .put("threads", numThreads.coerceIn(1, 16))
        val loadResp = sendCommandLocked(loadReq)
        if (!loadResp.optBoolean("ok", false)) {
            val err = loadResp.optString("error", "無法載入 CTranslate2 模型")
            _snapshot.update { it.copy(lastError = err) }
            error(err)
        }
        if (modelType == "m2m100") {
            loadedSlotKeys.clear()
        } else {
            loadedSlotKeys.removeAll { it.contains("|m2m100|") }
            while (loadedSlotKeys.size >= MAX_OPUS_SLOTS) {
                val oldest = loadedSlotKeys.firstOrNull() ?: break
                loadedSlotKeys.remove(oldest)
            }
        }
        loadedSlotKeys.add(modelKey)
        _snapshot.value = Ct2EngineSnapshot(
            loadedPack = pack,
            isRunning = true,
            lastUsedMs = System.currentTimeMillis(),
            lastError = null
        )
    }

    private fun translateChunksLocked(
        text: String,
        modelDir: File,
        modelType: String,
        pack: Ct2ModelPack?,
        srcLangToken: String,
        tgtLangToken: String,
        isInterim: Boolean,
        numThreads: Int,
        beamSize: Int = 2,
        maxDecodingLength: Int = if (isInterim) 64 else 160
    ): String {
        preloadModelLocked(
            modelDir = modelDir,
            modelType = modelType,
            pack = pack,
            numThreads = numThreads
        )

        val normalized = ScriptLanguageResolver.normalizeForTranslation(text)
        val chunks = ScriptLanguageResolver.splitForHttpChunks(normalized, 260)
        val sb = StringBuilder(normalized.length * 2)
        val needSpace = tgtLangToken != "__zh__" && tgtLangToken != "__ja__" && pack?.tgtLangCode !in setOf("zh", "ja")
        for (chunk in chunks) {
            val c = chunk.trim()
            if (c.isEmpty()) continue
            val req = JSONObject()
                .put("cmd", "translate")
                .put("modelDir", modelDir.absolutePath)
                .put("text", c)
                .put("sourceLang", srcLangToken)
                .put("targetPrefix", tgtLangToken)
                .put("beamSize", beamSize)
                .put("maxDecodingLength", maxDecodingLength)
            val resp = sendCommandLocked(req)
            if (!resp.optBoolean("ok", false)) {
                val err = resp.optString("error", "CTranslate2 翻譯失敗")
                _snapshot.update { it.copy(lastError = err) }
                error(err)
            }
            val part = resp.optString("text", "").trim()
            if (part.isNotEmpty()) {
                if (sb.isNotEmpty() && needSpace) sb.append(' ')
                sb.append(part)
            }
        }
        _snapshot.update { it.copy(lastUsedMs = System.currentTimeMillis(), lastError = null) }
        return sb.toString().trim()
    }

    private fun ensureWorkerStartedLocked() {
        if (workerProcess?.isAlive == true && workerWriter != null && workerReader != null) return
        stopWorkerLocked()
        val bin = DesktopPlatform.locateCt2WorkerBinary()
            ?: error("找不到內建 CTranslate2 執行檔（cohere-ct2-worker），請確認應用程式版本或改用 Hy-MT3 1.8B")
        val pb = ProcessBuilder(bin.absolutePath)
            .directory(bin.parentFile)
            .redirectErrorStream(false)
        val proc = pb.start()
        val w = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))
        val r = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
        val readyLine = r.readLine() ?: run {
            runCatching { proc.destroyForcibly() }
            error("CTranslate2 原生引擎未回應")
        }
        val ready = JSONObject(readyLine)
        check(ready.optBoolean("ok", false)) {
            ready.optString("error", "CTranslate2 初始化失敗")
        }
        workerProcess = proc
        workerWriter = w
        workerReader = r
        loadedSlotKeys.clear()
    }

    private fun sendCommandLocked(payload: JSONObject): JSONObject {
        val w = workerWriter ?: throw IOException("CTranslate2 worker stdin unavailable")
        val r = workerReader ?: throw IOException("CTranslate2 worker stdout unavailable")
        w.write(payload.toString())
        w.newLine()
        w.flush()
        val line = r.readLine() ?: throw IOException("CTranslate2 worker exited unexpectedly")
        return JSONObject(line)
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        workerMutex.withLock {
            stopWorkerLocked()
        }
    }

    override fun close() {
        stopWorkerLocked()
    }

    private fun stopWorkerLocked() {
        val w = workerWriter
        val r = workerReader
        val proc = workerProcess
        workerWriter = null
        workerReader = null
        workerProcess = null
        loadedSlotKeys.clear()
        synchronized(cacheLock) { lruCache.clear() }
        if (w != null) {
            runCatching {
                w.write("{\"cmd\":\"quit\"}\n")
                w.flush()
                w.close()
            }
        }
        runCatching { r?.close() }
        if (proc != null) {
            runCatching {
                if (!proc.waitFor(1000, TimeUnit.MILLISECONDS)) {
                    proc.destroyForcibly()
                    proc.waitFor(500, TimeUnit.MILLISECONDS)
                }
            }
        }
        _snapshot.value = Ct2EngineSnapshot()
    }

    private fun updateDownloadProgress(dp: Ct2DownloadProgress) {
        _downloadProgress.update { it + (dp.pack to dp) }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 192
        private const val MAX_OPUS_SLOTS = 2

        fun m2mLangToken(baseCode: String): String {
            val normalized = when (baseCode.lowercase(Locale.ROOT).substringBefore('-')) {
                "zh", "cmn" -> "zh"
                "en", "ja", "ko", "fr", "de", "es", "it", "pt", "nl", "pl", "el", "vi", "ar" ->
                    baseCode.lowercase(Locale.ROOT).substringBefore('-')
                else -> "en"
            }
            return "__${normalized}__"
        }

        /**
         * Plans the fastest installed CTranslate2 translation route.
         * Supports `auto` (direct OPUS-MT-tc-big > M2M100-418M > 2-hop English pivot),
         * `m2m100` (prefer M2M100-418M single pack), and `opus_mt` (prefer OPUS direct/pivot).
         */
        fun planRoute(
            sourceBaseCode: String,
            targetBaseCode: String,
            installed: Set<Ct2ModelPack>,
            preferredMode: String = "auto"
        ): Ct2RoutePlan {
            val src = sourceBaseCode.lowercase(Locale.ROOT).substringBefore('-').let { if (it == "cmn") "zh" else it }
            val tgt = targetBaseCode.lowercase(Locale.ROOT).substringBefore('-').let { if (it == "cmn") "zh" else it }
            if (src == tgt) return Ct2RoutePlan.SameLanguage
            // CTranslate2 M2M100 & OPUS packs do NOT officially support Latin; never silently map `la` to `__en__`.
            if (src == "la" || tgt == "la") return Ct2RoutePlan.MissingPacks(emptyList())

            val directOpus = findBestDirectOpus(src, tgt, installed)
            val m2mInstalled = Ct2ModelPack.M2M100_418M in installed
            val pivotOpus = if (src != "en" && tgt != "en") {
                val p1 = findBestDirectOpus(src, "en", installed)
                val p2 = findBestDirectOpus("en", tgt, installed)
                if (p1 != null && p2 != null) Ct2RoutePlan.PivotViaEnglish(p1, p2) else null
            } else null

            when (preferredMode.lowercase(Locale.ROOT)) {
                "m2m100" -> {
                    if (m2mInstalled) return Ct2RoutePlan.Direct(Ct2ModelPack.M2M100_418M)
                    if (directOpus != null) return Ct2RoutePlan.Direct(directOpus)
                    if (pivotOpus != null) return pivotOpus
                }
                "opus_mt" -> {
                    if (directOpus != null) return Ct2RoutePlan.Direct(directOpus)
                    if (pivotOpus != null) return pivotOpus
                    if (m2mInstalled) return Ct2RoutePlan.Direct(Ct2ModelPack.M2M100_418M)
                }
                else -> {
                    if (directOpus != null) return Ct2RoutePlan.Direct(directOpus)
                    if (pivotOpus != null && pivotOpus.firstPack.id.contains("tc-big")) return pivotOpus
                    if (m2mInstalled) return Ct2RoutePlan.Direct(Ct2ModelPack.M2M100_418M)
                    if (pivotOpus != null) return pivotOpus
                }
            }

            // Recommend best missing pack(s)
            val recommended = ArrayList<Ct2ModelPack>()
            val idealDirect = findBestDirectOpus(src, tgt, Ct2ModelPack.entries.toSet())
            if (idealDirect != null) {
                recommended.add(idealDirect)
            }
            recommended.add(Ct2ModelPack.M2M100_418M)
            return Ct2RoutePlan.MissingPacks(recommended.distinct())
        }

        private fun findBestDirectOpus(src: String, tgt: String, pool: Set<Ct2ModelPack>): Ct2ModelPack? {
            return pool.filter { !it.isMultilingual && it.srcLangCode == src && it.tgtLangCode == tgt }
                .sortedByDescending { if (it.id.contains("tc-big")) 1 else 0 }
                .firstOrNull()
        }
    }
}
