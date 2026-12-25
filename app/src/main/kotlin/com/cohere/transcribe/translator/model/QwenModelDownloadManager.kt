package com.cohere.transcribe.translator.model

import android.content.Context
import android.net.Uri
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class QwenDownloadProgress(
    val variant: QwenLlmModelVariant,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val error: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Resumable HTTP Range downloader and local SAF `.gguf` file importer for Qwen3.5 LLM models.
 */
class QwenModelDownloadManager(private val context: Context) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _progress = MutableStateFlow<Map<QwenLlmModelVariant, QwenDownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<QwenLlmModelVariant, QwenDownloadProgress>> = _progress.asStateFlow()

    private val cancelFlags = mutableMapOf<QwenLlmModelVariant, AtomicBoolean>()

    fun cancelDownload(variant: QwenLlmModelVariant) {
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
        }
    }

    suspend fun downloadVariant(variant: QwenLlmModelVariant): Result<File> = withContext(Dispatchers.IO) {
        if (!variant.isBuiltInDownload) {
            return@withContext Result.failure(IllegalArgumentException("此模型僅支援本地 GGUF 檔案匯入"))
        }

        val cancelFlag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
            cancelFlags[variant] = cancelFlag
        }

        val targetDir = variant.directory(context)
        val totalExpected = variant.expectedSizeBytes
        val finalFile = File(targetDir, variant.fileName)
        val partFile = File(targetDir, "${variant.fileName}.part")

        if (finalFile.isFile && finalFile.length() >= totalExpected * 99L / 100L && QwenLlmModelVariant.hasGgufMagic(finalFile)) {
            updateProgress(
                QwenDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = finalFile.length(),
                    totalBytes = totalExpected
                )
            )
            return@withContext Result.success(finalFile)
        }

        val existingBytes = if (partFile.isFile) partFile.length() else 0L
        val requiredFreeBytes = (totalExpected - existingBytes).coerceAtLeast(0L) + 128L * 1024L * 1024L
        val availableBytes = getAvailableStorageBytes(context.filesDir)
        if (availableBytes in 1 until requiredFreeBytes) {
            val needGb = requiredFreeBytes / (1024.0 * 1024.0 * 1024.0)
            val freeGb = availableBytes / (1024.0 * 1024.0 * 1024.0)
            val msg = "儲存空間不足：需要約 %.2f GB，目前可用 %.2f GB".format(needGb, freeGb)
            updateProgress(QwenDownloadProgress(variant, error = msg, downloadedBytes = existingBytes, totalBytes = totalExpected))
            return@withContext Result.failure(IllegalStateException(msg))
        }

        try {
            if (cancelFlag.get()) throw CancellationException("下載已取消")

            val reqBuilder = Request.Builder().url(variant.downloadUrl)
            if (existingBytes > 0L) {
                reqBuilder.addHeader("Range", "bytes=$existingBytes-")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    if (response.code == 416 && partFile.isFile) {
                        partFile.delete()
                        throw IllegalStateException("續傳偏移錯誤，請重試下載")
                    }
                    throw IllegalStateException("下載失敗 (${variant.fileName}): HTTP ${response.code}")
                }

                val body = response.body ?: throw IllegalStateException("伺服器未回傳檔案內容")
                val appendMode = response.code == 206 && existingBytes > 0L
                var writtenForFile = if (appendMode) existingBytes else 0L

                val startTimeNs = System.nanoTime()
                var bytesSinceStart = 0L
                val buffer = ByteArray(128 * 1024)
                var lastEmitMs = 0L

                RandomAccessFile(partFile, "rw").use { raf ->
                    if (appendMode) {
                        raf.seek(existingBytes)
                    } else {
                        raf.setLength(0L)
                    }
                    body.byteStream().use { input ->
                        while (true) {
                            if (cancelFlag.get()) {
                                throw CancellationException("下載已取消")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            raf.write(buffer, 0, read)
                            writtenForFile += read
                            bytesSinceStart += read

                            val nowMs = System.nanoTime() / 1_000_000L
                            if (nowMs - lastEmitMs >= 150L) {
                                val elapsedSec = ((System.nanoTime() - startTimeNs) / 1e9).coerceAtLeast(0.05)
                                val speed = (bytesSinceStart / elapsedSec).toLong()
                                updateProgress(
                                    QwenDownloadProgress(
                                        variant = variant,
                                        isDownloading = true,
                                        downloadedBytes = writtenForFile,
                                        totalBytes = totalExpected,
                                        speedBytesPerSec = speed
                                    )
                                )
                                lastEmitMs = nowMs
                            }
                        }
                    }
                }

                if (!QwenLlmModelVariant.hasGgufMagic(partFile)) {
                    partFile.delete()
                    throw IllegalStateException("下載的檔案不是有效的 GGUF 格式（可能遭到錯誤頁或網路代理攔截）")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    throw IllegalStateException("無法寫入模型檔案: ${finalFile.name}")
                }
            }

            if (!variant.isDownloaded(context)) {
                throw IllegalStateException("模型下載後驗證失敗，檔案可能不完整")
            }

            updateProgress(
                QwenDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = finalFile.length(),
                    totalBytes = totalExpected,
                    error = null
                )
            )
            Result.success(finalFile)
        } catch (ce: CancellationException) {
            updateProgress(
                QwenDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = variant.downloadedBytes(context),
                    totalBytes = totalExpected,
                    error = "下載已暫停，可隨時繼續"
                )
            )
            Result.failure(ce)
        } catch (e: Exception) {
            updateProgress(
                QwenDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = variant.downloadedBytes(context),
                    totalBytes = totalExpected,
                    error = e.message ?: "下載發生未知錯誤"
                )
            )
            Result.failure(e)
        }
    }

    /**
     * Streams a user-selected local `.gguf` file into app-private storage, failing fast if the
     * first 4 bytes do not match the GGUF magic header.
     */
    suspend fun importLocalGguf(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        val variant = QwenLlmModelVariant.CUSTOM_GGUF
        val targetDir = variant.directory(context)
        val dest = File(targetDir, variant.fileName)
        val tmp = File(targetDir, "${variant.fileName}.part")
        try {
            updateProgress(QwenDownloadProgress(variant = variant, isDownloading = true))
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("無法開啟所選檔案"))

            inputStream.use { input ->
                val header = ByteArray(4)
                var headerRead = 0
                while (headerRead < 4) {
                    val r = input.read(header, headerRead, 4 - headerRead)
                    if (r <= 0) break
                    headerRead += r
                }
                if (!QwenLlmModelVariant.hasGgufMagicBytes(header, headerRead)) {
                    val err = "所選檔案不是有效的 GGUF 模型檔（檔頭驗證失敗）"
                    updateProgress(QwenDownloadProgress(variant = variant, error = err))
                    return@withContext Result.failure(IllegalArgumentException(err))
                }

                val buffer = ByteArray(128 * 1024)
                var totalCopied = headerRead.toLong()
                var lastEmitMs = 0L
                val startNs = System.nanoTime()

                FileOutputStream(tmp).use { output ->
                    output.write(header, 0, headerRead)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        totalCopied += read

                        val nowMs = System.nanoTime() / 1_000_000L
                        if (nowMs - lastEmitMs >= 150L) {
                            val elapsedSec = ((System.nanoTime() - startNs) / 1e9).coerceAtLeast(0.05)
                            updateProgress(
                                QwenDownloadProgress(
                                    variant = variant,
                                    isDownloading = true,
                                    downloadedBytes = totalCopied,
                                    totalBytes = totalCopied,
                                    speedBytesPerSec = (totalCopied / elapsedSec).toLong()
                                )
                            )
                            lastEmitMs = nowMs
                        }
                    }
                }
            }

            if (tmp.length() < 10L * 1024L * 1024L) {
                tmp.delete()
                val err = "GGUF 檔案過小（不足 10 MB），可能不完整"
                updateProgress(QwenDownloadProgress(variant = variant, error = err))
                return@withContext Result.failure(IllegalArgumentException(err))
            }

            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                throw IllegalStateException("無法儲存匯入的 GGUF 模型檔")
            }

            updateProgress(
                QwenDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = dest.length(),
                    totalBytes = dest.length()
                )
            )
            Result.success(dest)
        } catch (e: Exception) {
            tmp.delete()
            updateProgress(QwenDownloadProgress(variant = variant, isDownloading = false, error = e.message ?: "匯入失敗"))
            Result.failure(e)
        }
    }

    fun deleteVariant(variant: QwenLlmModelVariant): Boolean {
        cancelDownload(variant)
        val dir = File(context.filesDir, "llm_models/${variant.id}")
        val ok = if (dir.exists()) dir.deleteRecursively() else true
        updateProgress(
            QwenDownloadProgress(
                variant = variant,
                isDownloading = false,
                downloadedBytes = 0L,
                totalBytes = variant.expectedSizeBytes
            )
        )
        return ok
    }

    private fun getAvailableStorageBytes(path: File): Long {
        return runCatching {
            val stat = StatFs(path.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(0L)
    }

    private fun updateProgress(update: QwenDownloadProgress) {
        _progress.value = _progress.value.toMutableMap().apply {
            this[update.variant] = update
        }
    }
}
