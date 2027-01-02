package com.cohere.transcribe.desktop.translate

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

enum class GgufModelFamily {
    HY_MT3,
    TRANSLATEGEMMA
}

/**
 * Curated zero-Ollama GGUF translation models executed by the embedded `llama-server`
 * (Vulkan on Windows across NVIDIA / AMD / Intel GPUs; Metal on macOS Apple Silicon).
 */
enum class EmbeddedGgufModelVariant(
    val id: String,
    val family: GgufModelFamily,
    val displayNameZh: String,
    val subtitleZh: String,
    val shortBadgeZh: String,
    val fileName: String,
    val url: String,
    val approxBytes: Long,
    val isBuiltInDownload: Boolean = true
) {
    HY_MT3_1_8B_Q4_K_M(
        id = "hy_mt3_1_8b_q4_k_m",
        family = GgufModelFamily.HY_MT3,
        displayNameZh = "Hy-MT3 1.8B (Q4_K_M • GPU 極速推薦)",
        subtitleZh = "約 1.26 GB • 102 語專用翻譯模型 • 內建引擎免裝 Ollama • RTX/Radeon/Arc 與 Apple Silicon 皆可飆速",
        shortBadgeZh = "Hy-MT3 1.8B Q4",
        fileName = "Hy-MT3-1.8B-Q4_K_M.gguf",
        url = "https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/resolve/main/Hy-MT3-1.8B-Q4_K_M.gguf",
        approxBytes = 1_348_432_160L
    ),
    HY_MT3_1_8B_Q8_0(
        id = "hy_mt3_1_8b_q8_0",
        family = GgufModelFamily.HY_MT3,
        displayNameZh = "Hy-MT3 1.8B (Q8_0 • 高精度)",
        subtitleZh = "約 1.78 GB • 接近原始權重精度 • 適合 6 GB 以上顯存 GPU",
        shortBadgeZh = "Hy-MT3 1.8B Q8",
        fileName = "Hy-MT3-1.8B-Q8_0.gguf",
        url = "https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/resolve/main/Hy-MT3-1.8B-Q8_0.gguf",
        approxBytes = 1_908_528_448L
    ),
    TRANSLATEGEMMA_4B_Q4_K_M(
        id = "translategemma_4b_q4_k_m",
        family = GgufModelFamily.TRANSLATEGEMMA,
        displayNameZh = "TranslateGemma 4B (Q4_K_M • Google 專精翻譯)",
        subtitleZh = "約 2.32 GB • 55 語自然度極佳 • 內建引擎免裝 Ollama • 適合 6–10 GB 以上顯存 GPU",
        shortBadgeZh = "TranslateGemma 4B",
        fileName = "translategemma-4b-it-Q4_K_M.gguf",
        url = "https://huggingface.co/42ailab/TranslateGemma-4B-GGUF/resolve/main/translategemma-4b-it-Q4_K_M.gguf",
        approxBytes = 2_489_909_312L
    ),
    CUSTOM_GGUF(
        id = "custom_gguf",
        family = GgufModelFamily.HY_MT3,
        displayNameZh = "自訂本機 GGUF 模型檔",
        subtitleZh = "載入您電腦上的 .gguf 翻譯模型（自動辨識 Hy-MT3 / TranslateGemma 格式）",
        shortBadgeZh = "自訂 GGUF",
        fileName = "",
        url = "",
        approxBytes = 0L,
        isBuiltInDownload = false
    );

    fun modelFile(rootDir: File = DesktopPlatform.ggufModelsRootDir(), customPath: String = ""): File? {
        return if (!isBuiltInDownload) {
            customPath.trim().takeIf { it.isNotEmpty() }?.let(::File)
        } else {
            File(File(rootDir, id), fileName)
        }
    }

    fun isDownloaded(rootDir: File = DesktopPlatform.ggufModelsRootDir(), customPath: String = ""): Boolean {
        val f = modelFile(rootDir, customPath) ?: return false
        if (!f.isFile) return false
        return if (!isBuiltInDownload) {
            f.length() > 1_000_000L && f.name.endsWith(".gguf", ignoreCase = true)
        } else {
            f.length() >= (approxBytes * 99L / 100L)
        }
    }

    fun resolvedFamily(customPath: String = ""): GgufModelFamily {
        if (this != CUSTOM_GGUF) return family
        val name = customPath.lowercase(Locale.ROOT)
        return if (name.contains("translategemma") || name.contains("gemma")) {
            GgufModelFamily.TRANSLATEGEMMA
        } else {
            GgufModelFamily.HY_MT3
        }
    }

    companion object {
        fun fromId(id: String): EmbeddedGgufModelVariant =
            entries.firstOrNull { it.id == id } ?: HY_MT3_1_8B_Q4_K_M

        val hyMt3BuiltIn: List<EmbeddedGgufModelVariant>
            get() = listOf(HY_MT3_1_8B_Q4_K_M, HY_MT3_1_8B_Q8_0)

        val translateGemmaBuiltIn: List<EmbeddedGgufModelVariant>
            get() = listOf(TRANSLATEGEMMA_4B_Q4_K_M)
    }
}

fun EmbeddedGgufModelVariant.displayName(lang: ResolvedUiLanguage): String = when (this) {
    EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M -> pickText(
        lang,
        "Hy-MT3 1.8B (Q4_K_M • GPU 極速推薦)",
        "Hy-MT3 1.8B (Q4_K_M • Fast GPU Recommended)",
        "Hy-MT3 1.8B (Q4_K_M・GPU 高速推奨)",
        "Hy-MT3 1.8B (Q4_K_M • GPU 고속 권장)",
        "Hy-MT3 1.8B (Q4_K_M • GPU 极速推荐)"
    )
    EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0 -> pickText(
        lang,
        "Hy-MT3 1.8B (Q8_0 • 高精度)",
        "Hy-MT3 1.8B (Q8_0 • High Precision)",
        "Hy-MT3 1.8B (Q8_0・高精度)",
        "Hy-MT3 1.8B (Q8_0 • 고정밀)",
        "Hy-MT3 1.8B (Q8_0 • 高精度)"
    )
    EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M -> pickText(
        lang,
        "TranslateGemma 4B (Q4_K_M • Google 專精翻譯)",
        "TranslateGemma 4B (Q4_K_M • Google Translation)",
        "TranslateGemma 4B (Q4_K_M・Google 翻訳特化)",
        "TranslateGemma 4B (Q4_K_M • Google 번역 특화)",
        "TranslateGemma 4B (Q4_K_M • Google 专精翻译)"
    )
    EmbeddedGgufModelVariant.CUSTOM_GGUF -> pickText(
        lang,
        "自訂本機 GGUF 模型檔",
        "Custom Local GGUF File",
        "カスタム GGUF ファイル",
        "사용자 지정 GGUF 파일",
        "自定义本地 GGUF 模型文件"
    )
}

fun EmbeddedGgufModelVariant.subtitle(lang: ResolvedUiLanguage): String = when (this) {
    EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M -> pickText(
        lang,
        "約 1.26 GB • 102 語專用翻譯 • 內建引擎免裝 Ollama • 支援 NVIDIA / AMD / Intel / Apple Silicon",
        "~1.26 GB • 102-language MT • Built-in engine (no Ollama) • NVIDIA / AMD / Intel / Apple Silicon",
        "約 1.26 GB • 102言語対応 • 内蔵エンジン（Ollama 不要）• GPU 高速化対応",
        "약 1.26 GB • 102개 언어 번역 • 내장 엔진 (Ollama 불필요) • GPU 가속 지원",
        "约 1.26 GB • 102 语专用翻译 • 内置引擎免装 Ollama • 支持 NVIDIA / AMD / Intel / Apple Silicon"
    )
    EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0 -> pickText(
        lang,
        "約 1.78 GB • 接近原始精度 • 建議 6 GB 以上顯存 GPU",
        "~1.78 GB • Near-original precision • Recommended for 6 GB+ VRAM GPUs",
        "約 1.78 GB • 高精度量子化 • VRAM 6 GB 以上の GPU 推奨",
        "약 1.78 GB • 원본 근접 정밀도 • 6 GB 이상 VRAM GPU 권장",
        "约 1.78 GB • 接近原始精度 • 建议 6 GB 以上显存 GPU"
    )
    EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M -> pickText(
        lang,
        "約 2.32 GB • 55 語自然流暢 • 內建引擎免裝 Ollama • 建議 6–10 GB 以上顯存 GPU",
        "~2.32 GB • Natural 55-language MT • Built-in engine (no Ollama) • 6–10 GB+ VRAM recommended",
        "約 2.32 GB • 自然な55言語翻訳 • Ollama 不要 • VRAM 6–10 GB 以上推奨",
        "약 2.32 GB • 자연스러운 55개 언어 번역 • Ollama 불필요 • 6–10 GB+ VRAM 권장",
        "约 2.32 GB • 55 语自然流畅 • 内置引擎免装 Ollama • 建议 6–10 GB 以上显存 GPU"
    )
    EmbeddedGgufModelVariant.CUSTOM_GGUF -> pickText(
        lang,
        "匯入本機 .gguf 檔案（自動辨識 Hy-MT3 / TranslateGemma 模板）",
        "Import local .gguf file (auto-detects Hy-MT3 / TranslateGemma prompt format)",
        "ローカル .gguf を読込（Hy-MT3 / TranslateGemma 自動判別）",
        "로컬 .gguf 불러오기 (Hy-MT3 / TranslateGemma 자동 감지)",
        "导入本地 .gguf 文件（自动识别 Hy-MT3 / TranslateGemma 模板）"
    )
}

fun EmbeddedGgufModelVariant.shortBadge(lang: ResolvedUiLanguage): String = when (this) {
    EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M -> "Hy-MT3 1.8B"
    EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0 -> "Hy-MT3 1.8B Q8"
    EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M -> "TranslateGemma 4B"
    EmbeddedGgufModelVariant.CUSTOM_GGUF -> pickText(lang, "自訂 GGUF", "Custom GGUF", "GGUF", "GGUF", "自定义 GGUF")
}

data class GgufDownloadProgress(
    val variant: EmbeddedGgufModelVariant,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val statusText: String = "",
    val error: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class EmbeddedGgufSnapshot(
    val activeVariant: EmbeddedGgufModelVariant? = null,
    val activeBackendLabel: String = "",
    val isRunning: Boolean = false,
    val isStarting: Boolean = false,
    val usingGpu: Boolean = false,
    val lastUsedMs: Long = 0L,
    val lastError: String? = null
)

/**
 * Self-contained embedded `llama-server` process manager and resumable GGUF downloader.
 * Provides zero-Ollama GPU-accelerated translation on Windows (Vulkan) and macOS (Metal)
 * with automatic CPU fallback and instant VRAM/RAM unloading.
 */
class DesktopEmbeddedGgufTranslator(
    private val modelsRootDir: File = DesktopPlatform.ggufModelsRootDir()
) : Closeable {
    private val processMutex = Mutex()
    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, TranslationOutput>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranslationOutput>?): Boolean =
            size > 128
    }

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val localHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val _snapshot = MutableStateFlow(EmbeddedGgufSnapshot())
    val snapshot: StateFlow<EmbeddedGgufSnapshot> = _snapshot.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<EmbeddedGgufModelVariant, GgufDownloadProgress>>(emptyMap())
    val downloadProgress: StateFlow<Map<EmbeddedGgufModelVariant, GgufDownloadProgress>> = _downloadProgress.asStateFlow()

    private val cancelFlags = mutableMapOf<EmbeddedGgufModelVariant, AtomicBoolean>()

    private var serverProcess: Process? = null
    private var serverPort: Int = -1
    private var loadedVariant: EmbeddedGgufModelVariant? = null
    private var loadedModelPath: String = ""
    private var loadedUseGpu: Boolean = true
    private var loadedThreads: Int = 4

    val isRunning: Boolean
        get() = serverProcess?.isAlive == true && serverPort > 0 && _snapshot.value.isRunning

    val lastUsedMs: Long
        get() = _snapshot.value.lastUsedMs

    fun cancelDownload(variant: EmbeddedGgufModelVariant) {
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
        }
    }

    suspend fun downloadVariant(variant: EmbeddedGgufModelVariant): Result<File> = withContext(Dispatchers.IO) {
        if (!variant.isBuiltInDownload) {
            return@withContext Result.failure(IllegalArgumentException("此 GGUF 項目僅支援匯入本機檔案"))
        }
        val flag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
            cancelFlags[variant] = flag
        }

        val dir = File(modelsRootDir, variant.id).apply { mkdirs() }
        val finalFile = File(dir, variant.fileName)
        val partFile = File(dir, "${variant.fileName}.part")

        if (finalFile.isFile && finalFile.length() >= variant.approxBytes * 99L / 100L) {
            updateDownloadProgress(
                GgufDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = finalFile.length(),
                    totalBytes = variant.approxBytes
                )
            )
            return@withContext Result.success(finalFile)
        }

        val existingBytes = if (partFile.isFile) partFile.length() else 0L
        val neededBytes = (variant.approxBytes - existingBytes).coerceAtLeast(0L) + 128L * 1024L * 1024L
        if (dir.usableSpace in 1 until neededBytes) {
            val msg = "磁碟空間不足：需要約 ${LatencyFormatter.formatBytes(neededBytes)}，目前可用 ${LatencyFormatter.formatBytes(dir.usableSpace)}"
            updateDownloadProgress(
                GgufDownloadProgress(variant = variant, downloadedBytes = existingBytes, totalBytes = variant.approxBytes, error = msg)
            )
            return@withContext Result.failure(IllegalStateException(msg))
        }

        try {
            val reqBuilder = Request.Builder().url(variant.url)
            if (existingBytes > 0L) {
                reqBuilder.addHeader("Range", "bytes=$existingBytes-")
            }
            downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    if (resp.code == 416 && partFile.isFile) {
                        partFile.delete()
                        throw IllegalStateException("續傳偏移錯誤，請重試下載")
                    }
                    throw IllegalStateException("下載失敗 (${variant.fileName}): HTTP ${resp.code}")
                }
                val body = resp.body ?: throw IllegalStateException("伺服器未回傳檔案內容")
                val append = resp.code == 206 && existingBytes > 0L
                val totalExpected = when {
                    append && body.contentLength() > 0L -> existingBytes + body.contentLength()
                    !append && body.contentLength() > 0L -> body.contentLength()
                    else -> variant.approxBytes
                }
                var written = if (append) existingBytes else 0L
                val startNs = System.nanoTime()
                var bytesSinceStart = 0L
                var lastEmitMs = 0L
                val buf = ByteArray(256 * 1024)

                RandomAccessFile(partFile, "rw").use { raf ->
                    if (append) raf.seek(existingBytes) else raf.setLength(0L)
                    body.byteStream().use { input ->
                        while (true) {
                            if (flag.get()) throw CancellationException("下載已取消")
                            val read = input.read(buf)
                            if (read == -1) break
                            raf.write(buf, 0, read)
                            written += read
                            bytesSinceStart += read
                            val nowMs = System.nanoTime() / 1_000_000L
                            if (nowMs - lastEmitMs >= 150L) {
                                val elapsedSec = ((System.nanoTime() - startNs) / 1e9).coerceAtLeast(0.05)
                                updateDownloadProgress(
                                    GgufDownloadProgress(
                                        variant = variant,
                                        isDownloading = true,
                                        downloadedBytes = written,
                                        totalBytes = totalExpected,
                                        speedBytesPerSec = (bytesSinceStart / elapsedSec).toLong()
                                    )
                                )
                                lastEmitMs = nowMs
                            }
                        }
                    }
                }
            }
            if (finalFile.exists()) finalFile.delete()
            check(partFile.renameTo(finalFile)) { "無法儲存 GGUF 模型檔案：${finalFile.name}" }
            updateDownloadProgress(
                GgufDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = finalFile.length(),
                    totalBytes = finalFile.length()
                )
            )
            Result.success(finalFile)
        } catch (ce: CancellationException) {
            updateDownloadProgress(
                GgufDownloadProgress(variant = variant, isDownloading = false, error = "下載已取消")
            )
            Result.failure(ce)
        } catch (e: Exception) {
            updateDownloadProgress(
                GgufDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = if (partFile.isFile) partFile.length() else 0L,
                    totalBytes = variant.approxBytes,
                    error = e.message ?: "下載失敗"
                )
            )
            Result.failure(e)
        }
    }

    fun deleteVariantFiles(variant: EmbeddedGgufModelVariant): Boolean {
        if (!variant.isBuiltInDownload) return false
        val dir = File(modelsRootDir, variant.id)
        return runCatching {
            if (loadedVariant == variant) {
                stopProcessLocked()
            }
            dir.deleteRecursively()
        }.getOrDefault(false)
    }

    /**
     * Ensures the embedded `llama-server` binary is available; downloads the minimal official
     * Vulkan (Windows) or Metal (macOS) runtime archive automatically if missing in dev runs.
     */
    private suspend fun ensureLlamaServerBinary(onStatus: (String) -> Unit): File {
        DesktopPlatform.locateLlamaServerBinary()?.let { return it }

        val targetDir = File(DesktopPlatform.embeddedRuntimeRootDir(), "llama").apply { mkdirs() }
        val tmpArchive = File(DesktopPlatform.embeddedRuntimeRootDir(), "llama-runtime.tmp")
        when (DesktopPlatform.currentOs) {
            DesktopOs.WINDOWS -> {
                onStatus("正在準備內建 Vulkan GPU 推理引擎（僅需一次，約 31 MB）…")
                downloadFileSimple(LLAMA_WIN_VULKAN_URL, tmpArchive)
                extractMinimalLlamaWindowsZip(tmpArchive, targetDir)
                tmpArchive.delete()
            }
            DesktopOs.MACOS -> {
                onStatus("正在準備內建 Metal GPU 推理引擎（僅需一次，約 18 MB）…")
                downloadFileSimple(LLAMA_MAC_ARM64_URL, tmpArchive)
                val proc = ProcessBuilder("tar", "-xzf", tmpArchive.absolutePath, "-C", targetDir.absolutePath, "--strip-components=1")
                    .redirectErrorStream(true)
                    .start()
                val exit = proc.waitFor()
                tmpArchive.delete()
                check(exit == 0) { "無法解壓縮 llama-server 執行檔 (exit $exit)" }
                File(targetDir, "llama-server").takeIf { it.isFile }?.setExecutable(true)
            }
            DesktopOs.LINUX -> {
                error("Linux 請手動將 llama-server 放入 ${targetDir.absolutePath}")
            }
        }
        return DesktopPlatform.locateLlamaServerBinary()
            ?: error("找不到內建 llama-server 推理引擎，請重新安裝最新版桌面應用程式")
    }

    private fun downloadFileSimple(url: String, dest: File) {
        val req = Request.Builder().url(url).build()
        downloadClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "下載內建引擎失敗：HTTP ${resp.code}" }
            val body = resp.body ?: error("內建引擎下載回應為空")
            FileOutputStream(dest).use { out -> body.byteStream().copyTo(out, 128 * 1024) }
        }
    }

    private fun extractMinimalLlamaWindowsZip(zipFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalFile
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val baseName = entry.name.replace('\\', '/').substringAfterLast('/')
                    val keep = baseName == "llama-server.exe" ||
                        (baseName.endsWith(".dll", ignoreCase = true) && (
                            baseName.startsWith("ggml", ignoreCase = true) ||
                                baseName.equals("llama.dll", ignoreCase = true) ||
                                baseName.equals("llama-common.dll", ignoreCase = true) ||
                                baseName.equals("llama-server-impl.dll", ignoreCase = true) ||
                                baseName.equals("libomp.dll", ignoreCase = true) ||
                                baseName.equals("mtmd.dll", ignoreCase = true)
                            ))
                    if (keep && !baseName.contains("..")) {
                        val outFile = File(destDir, baseName).canonicalFile
                        if (outFile.path.startsWith(canonicalDest.path + File.separator)) {
                            FileOutputStream(outFile).use { out -> zis.copyTo(out, 64 * 1024) }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    suspend fun ensureLoaded(
        variant: EmbeddedGgufModelVariant,
        useGpu: Boolean,
        numThreads: Int,
        customGgufPath: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        processMutex.withLock {
            val modelFile = variant.modelFile(modelsRootDir, customGgufPath)
            if (modelFile == null || !variant.isDownloaded(modelsRootDir, customGgufPath)) {
                return@withLock Result.failure(IllegalStateException("尚未下載 GGUF 模型：${variant.displayNameZh}"))
            }

            if (isRunning &&
                loadedVariant == variant &&
                loadedModelPath == modelFile.absolutePath &&
                loadedUseGpu == useGpu &&
                loadedThreads == numThreads
            ) {
                touchLastUsed()
                return@withLock Result.success(_snapshot.value.activeBackendLabel)
            }

            // Always kill the previous llama-server before loading a new one so VRAM never overlaps.
            stopProcessLocked()
            _snapshot.value = EmbeddedGgufSnapshot(
                activeVariant = variant,
                isStarting = true,
                usingGpu = useGpu,
                lastError = null
            )

            try {
                val binary = ensureLlamaServerBinary { status ->
                    _snapshot.update { it.copy(activeBackendLabel = status) }
                }

                val gpuAttemptOrder = if (useGpu) listOf(true, false) else listOf(false)
                var lastErr: Throwable? = null
                for (attemptGpu in gpuAttemptOrder) {
                    try {
                        val label = startServerLocked(binary, modelFile, variant, attemptGpu, numThreads)
                        return@withLock Result.success(label)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        stopProcessLocked()
                        lastErr = t
                    }
                }
                val errMsg = lastErr?.message ?: "無法啟動內建 GGUF 引擎"
                _snapshot.value = EmbeddedGgufSnapshot(lastError = errMsg)
                Result.failure(IllegalStateException(errMsg, lastErr))
            } catch (ce: CancellationException) {
                stopProcessLocked()
                throw ce
            } catch (t: Throwable) {
                val errMsg = t.message ?: "無法啟動內建 GGUF 引擎"
                _snapshot.value = EmbeddedGgufSnapshot(lastError = errMsg)
                Result.failure(t)
            }
        }
    }

    private suspend fun startServerLocked(
        binary: File,
        modelFile: File,
        variant: EmbeddedGgufModelVariant,
        attemptGpu: Boolean,
        numThreads: Int
    ): String {
        val port = findFreeLocalPort()
        val gpuLayers = if (attemptGpu) "99" else "0"
        val threads = numThreads.coerceIn(2, 16).toString()

        // Use working directory = modelFile.parentFile and pass bare filename for Windows Unicode path safety.
        val cmd = listOf(
            binary.absolutePath,
            "--model", modelFile.name,
            "--host", "127.0.0.1",
            "--port", port.toString(),
            "--ctx-size", "2048",
            "--n-gpu-layers", gpuLayers,
            "--threads", threads,
            "--parallel", "1",
            "--batch-size", "512",
            "-fa", "auto",
            "--jinja",
            "--no-webui"
        )
        val pb = ProcessBuilder(cmd)
            .directory(modelFile.parentFile)
            .redirectErrorStream(true)
        val proc = pb.start()
        val logTail = StringBuilder()
        val logReader = Thread {
            runCatching {
                proc.inputStream.bufferedReader(Charsets.UTF_8).use { br ->
                    while (true) {
                        val line = br.readLine() ?: break
                        synchronized(logTail) {
                            if (logTail.length > 2000) logTail.delete(0, 800)
                            logTail.appendLine(line)
                        }
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "llama-server-log"
            start()
        }

        val deadlineMs = System.currentTimeMillis() + if (attemptGpu) 45_000L else 35_000L
        var ready = false
        while (System.currentTimeMillis() < deadlineMs) {
            if (!proc.isAlive) {
                logReader.join(300L)
                val tail = synchronized(logTail) { logTail.toString().trim().takeLast(320) }
                error("llama-server 啟動失敗 (exit ${proc.exitValue()}): $tail")
            }
            val ok = runCatching {
                val req = Request.Builder().url("http://127.0.0.1:$port/health").get().build()
                localHttpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
            }.getOrDefault(false)
            if (ok) {
                ready = true
                break
            }
            delay(250L)
        }
        if (!ready) {
            runCatching { proc.destroyForcibly() }
            error("llama-server 啟動逾時（45 秒）")
        }

        val accelLabel = when {
            !attemptGpu -> "CPU"
            DesktopPlatform.currentOs == DesktopOs.MACOS -> "Metal GPU"
            else -> "Vulkan GPU"
        }
        val label = "${variant.shortBadgeZh} ($accelLabel)"
        serverProcess = proc
        serverPort = port
        loadedVariant = variant
        loadedModelPath = modelFile.absolutePath
        loadedUseGpu = attemptGpu
        loadedThreads = numThreads
        _snapshot.value = EmbeddedGgufSnapshot(
            activeVariant = variant,
            activeBackendLabel = label,
            isRunning = true,
            isStarting = false,
            usingGpu = attemptGpu,
            lastUsedMs = System.currentTimeMillis(),
            lastError = null
        )
        return label
    }

    suspend fun translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        variant: EmbeddedGgufModelVariant,
        useGpu: Boolean,
        numThreads: Int,
        customGgufPath: String = "",
        convertChineseToTraditional: Boolean = true,
        isInterim: Boolean = false,
        overrideBaseUrl: String? = null,
        bypassCache: Boolean = false,
        glossaryEntries: List<com.cohere.transcribe.core.GlossaryEntry> = emptyList(),
        glossaryHash: String = ""
    ): TranslationOutput = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            return@withContext TranslationOutput("", sourceLanguage.code, variant.shortBadgeZh, 0f)
        }

        val detection = OfflineLanguageDetector.detect(clean, sourceLanguage)
        val targetBase = targetLanguage.code.lowercase(Locale.ROOT).substringBefore('-')
            .let { if (it == "cmn") "zh" else it }
        if (detection.baseCode == targetBase) {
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

        val family = variant.resolvedFamily(customGgufPath)
        val effectiveGlossaryHash = if (glossaryHash.isNotEmpty()) {
            glossaryHash
        } else {
            com.cohere.transcribe.core.GlossaryBiasing.glossaryHash(glossaryEntries)
        }
        val cacheKey = "${variant.id}|${customGgufPath}|${targetLanguage.code}|${if (isInterim) "i" else "f"}|$effectiveGlossaryHash|$clean"
        if (!bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey]?.let {
                    touchLastUsed()
                    return@withContext it
                }
            }
        }

        val baseUrl: String
        val backendLabel: String
        if (overrideBaseUrl != null) {
            baseUrl = overrideBaseUrl.trimEnd('/')
            backendLabel = "${variant.shortBadgeZh} (Mock)"
        } else {
            backendLabel = ensureLoaded(variant, useGpu, numThreads, customGgufPath).getOrThrow()
            baseUrl = "http://127.0.0.1:$serverPort"
        }

        val maxPredict = if (isInterim) 80 else 256
        val normalized = ScriptLanguageResolver.normalizeForTranslation(clean)
        val matchedTerms = com.cohere.transcribe.core.GlossaryBiasing.matchTranslationTerms(normalized, glossaryEntries)

        val rawTranslated = when (family) {
            GgufModelFamily.HY_MT3 -> {
                val prompt = buildHyMt3UserPrompt(normalized, targetLanguage, matchedTerms)
                val payload = JSONObject()
                    .put("model", variant.id)
                    .put(
                        "messages",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", prompt)
                        )
                    )
                    .put("temperature", 0.2)
                    .put("top_p", 0.6)
                    .put("top_k", 20)
                    .put("repeat_penalty", 1.05)
                    .put("max_tokens", maxPredict)
                    .put("cache_prompt", true)
                val req = Request.Builder()
                    .url("$baseUrl/v1/chat/completions")
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                localHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("Hy-MT3 推理失敗 (HTTP ${resp.code}): ${body.take(180)}")
                    }
                    DesktopCustomApiTranslator.parseOpenAiCompatibleResponse(body)
                }
            }
            GgufModelFamily.TRANSLATEGEMMA -> {
                val prompt = buildTranslateGemmaRawPrompt(
                    text = normalized,
                    sourceBaseCode = detection.baseCode,
                    isTraditionalSource = detection.isTraditionalChinese,
                    targetLanguage = targetLanguage,
                    matchedTerms = matchedTerms
                )
                val payload = JSONObject()
                    .put("prompt", prompt)
                    .put("n_predict", maxPredict)
                    .put("temperature", 0.2)
                    .put("top_p", 0.95)
                    .put("top_k", 64)
                    .put("repeat_penalty", 1.05)
                    .put("cache_prompt", true)
                    .put("stop", JSONArray().put("<end_of_turn>").put("<eos>"))
                val req = Request.Builder()
                    .url("$baseUrl/completion")
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                localHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("TranslateGemma 推理失敗 (HTTP ${resp.code}): ${body.take(180)}")
                    }
                    JSONObject(body).optString("content", "")
                }
            }
        }

        var cleaned = cleanGgufOutput(rawTranslated)
        if (targetLanguage == TargetLanguage.ZH_TW) {
            cleaned = OpenCcResourceLoader.toTraditional(cleaned)
        }
        touchLastUsed()
        val output = TranslationOutput(
            translatedText = cleaned,
            detectedSourceLanguageCode = detection.baseCode,
            usedBackendLabel = backendLabel,
            detectedConfidence = detection.confidence
        )
        if (cleaned.isNotBlank() && !bypassCache) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = output
            }
        }
        output
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        processMutex.withLock {
            stopProcessLocked()
        }
    }

    override fun close() {
        stopProcessLocked()
    }

    private fun stopProcessLocked() {
        val proc = serverProcess
        serverProcess = null
        serverPort = -1
        loadedVariant = null
        loadedModelPath = ""
        if (proc != null) {
            runCatching {
                proc.destroy()
                if (!proc.waitFor(1500, TimeUnit.MILLISECONDS)) {
                    proc.destroyForcibly()
                    proc.waitFor(500, TimeUnit.MILLISECONDS)
                }
            }
        }
        _snapshot.value = EmbeddedGgufSnapshot()
    }

    private fun touchLastUsed() {
        _snapshot.update { it.copy(lastUsedMs = System.currentTimeMillis()) }
    }

    private fun updateDownloadProgress(dp: GgufDownloadProgress) {
        _downloadProgress.update { it + (dp.variant to dp) }
    }

    private fun findFreeLocalPort(): Int {
        ServerSocket(0).use { socket ->
            socket.reuseAddress = true
            return socket.localPort
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val LLAMA_WIN_VULKAN_URL =
            "https://github.com/ggml-org/llama.cpp/releases/download/b13729/llama-b13729-bin-win-vulkan-x64.zip"
        const val LLAMA_MAC_ARM64_URL =
            "https://github.com/ggml-org/llama.cpp/releases/download/b13729/llama-b13729-bin-macos-arm64.tar.gz"

        /**
         * Official Hy-MT3 default & Terminology Intervention prompt (never localized to UI language).
         */
        fun buildHyMt3UserPrompt(
            text: String,
            targetLanguage: TargetLanguage,
            matchedTerms: List<Pair<String, String>> = emptyList()
        ): String {
            return com.cohere.transcribe.core.GlossaryBiasing.buildHyMt3TerminologyPrompt(
                text = text,
                targetLangCode = targetLanguage.code,
                englishTargetName = englishLanguageName(targetLanguage.code),
                matchedTerms = matchedTerms
            )
        }

        /**
         * Official Google TranslateGemma 4B chat template prompt extracted from GGUF metadata.
         */
        fun buildTranslateGemmaRawPrompt(
            text: String,
            sourceBaseCode: String,
            isTraditionalSource: Boolean,
            targetLanguage: TargetLanguage,
            matchedTerms: List<Pair<String, String>> = emptyList()
        ): String {
            val srcCode = when (sourceBaseCode.lowercase(Locale.ROOT).substringBefore('-')) {
                "zh", "cmn" -> if (isTraditionalSource) "zh-Hant" else "zh-Hans"
                "en" -> "en"
                "ja" -> "ja"
                "ko" -> "ko"
                "fr" -> "fr"
                "de" -> "de"
                "es" -> "es"
                "it" -> "it"
                "la" -> "la"
                "pt" -> "pt"
                "nl" -> "nl"
                "pl" -> "pl"
                "el" -> "el"
                "vi" -> "vi"
                "ar" -> "ar"
                else -> "en"
            }
            val tgtCode = when (targetLanguage) {
                TargetLanguage.ZH_TW -> "zh-TW"
                TargetLanguage.ZH_CN -> "zh-Hans"
                else -> targetLanguage.code
            }
            val srcName = englishLanguageName(srcCode)
            val tgtName = englishLanguageName(tgtCode)
            val clean = text.trim()
            val glossaryHint = com.cohere.transcribe.core.GlossaryBiasing.buildLlmTerminologyHint(matchedTerms)
            return buildString {
                append("<start_of_turn>user\n")
                append("You are a professional ").append(srcName).append(" (").append(srcCode)
                append(") to ").append(tgtName).append(" (").append(tgtCode).append(") translator. ")
                append("Your goal is to accurately convey the meaning and nuances of the original ").append(srcName)
                append(" text while adhering to ").append(tgtName).append(" grammar, vocabulary, and cultural sensitivities.\n")
                append("Produce only the ").append(tgtName).append(" translation, without any additional explanations or commentary. ")
                if (glossaryHint.isNotEmpty()) {
                    append(glossaryHint).append(' ')
                }
                append("Please translate the following ").append(srcName).append(" text into ").append(tgtName).append(":\n\n\n")
                append(clean)
                append("<end_of_turn>\n<start_of_turn>model\n")
            }
        }

        internal fun cleanGgufOutput(raw: String): String {
            var s = LocalLlmServiceDetector.cleanLlmTranslationOutput(raw)
            s = s.replace("<end_of_turn>", "")
                .replace("<eos>", "")
                .replace("<｜hy_place▁holder▁no▁2｜>", "")
                .replace("<｜hy_end▁of▁sentence｜>", "")
                .trim()
            return s
        }

        private fun englishLanguageName(code: String): String = when (code.lowercase(Locale.ROOT)) {
            "zh-tw", "zh-hant" -> "Chinese"
            "zh-cn", "zh-hans", "zh", "cmn" -> "Chinese"
            "en" -> "English"
            "ja" -> "Japanese"
            "ko" -> "Korean"
            "fr" -> "French"
            "de" -> "German"
            "es" -> "Spanish"
            "it" -> "Italian"
            "la" -> "Latin"
            "pt" -> "Portuguese"
            "nl" -> "Dutch"
            "pl" -> "Polish"
            "el" -> "Greek"
            "vi" -> "Vietnamese"
            "ar" -> "Arabic"
            else -> "English"
        }
    }
}
