package com.cohere.transcribe.desktop.model

import com.cohere.transcribe.core.ModelPaths
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class DesktopDownloadProgress(
    val variant: DesktopModelVariant,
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

/**
 * Resumable HTTP Range downloader for Cohere Transcribe 2.0 ONNX models on desktop.
 */
class DesktopModelDownloadManager(
    private val modelsRootDir: File = DesktopPlatform.modelsRootDir()
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _progress = MutableStateFlow<Map<DesktopModelVariant, DesktopDownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<DesktopModelVariant, DesktopDownloadProgress>> = _progress.asStateFlow()

    private val cancelFlags = mutableMapOf<DesktopModelVariant, AtomicBoolean>()

    fun cancelDownload(variant: DesktopModelVariant) {
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
        }
    }

    suspend fun downloadVariant(variant: DesktopModelVariant): Result<File> = withContext(Dispatchers.IO) {
        if (!variant.isBuiltInDownload) {
            return@withContext Result.failure(IllegalArgumentException("此模型僅支援本地資料夾匯入"))
        }

        val cancelFlag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
            cancelFlags[variant] = cancelFlag
        }

        val targetDir = variant.directory(modelsRootDir)
        val totalExpected = variant.files.sumOf { it.expectedSizeBytes }

        val alreadyOnDisk = variant.files.sumOf { spec ->
            val finalFile = File(targetDir, spec.fileName)
            val partFile = File(targetDir, "${spec.fileName}.part")
            when {
                finalFile.isFile && finalFile.length() >= spec.expectedSizeBytes * 99L / 100L -> finalFile.length()
                partFile.isFile -> partFile.length()
                else -> 0L
            }
        }
        val requiredFreeBytes = (totalExpected - alreadyOnDisk).coerceAtLeast(0L) + 128L * 1024L * 1024L
        val availableBytes = targetDir.usableSpace
        if (availableBytes > 0L && availableBytes < requiredFreeBytes) {
            val msg = "磁碟空間不足：需要約 ${LatencyFormatter.formatBytes(requiredFreeBytes)}，目前可用 ${LatencyFormatter.formatBytes(availableBytes)}"
            updateProgress(DesktopDownloadProgress(variant, error = msg, downloadedBytes = alreadyOnDisk, totalBytes = totalExpected))
            return@withContext Result.failure(IllegalStateException(msg))
        }

        try {
            var completedBeforeFile = 0L
            for (spec in variant.files) {
                if (cancelFlag.get()) throw CancellationException("下載已取消")

                val finalFile = File(targetDir, spec.fileName)
                if (finalFile.isFile && finalFile.length() >= spec.expectedSizeBytes * 99L / 100L) {
                    completedBeforeFile += finalFile.length()
                    updateProgress(
                        DesktopDownloadProgress(
                            variant = variant,
                            isDownloading = true,
                            currentFileName = spec.fileName,
                            downloadedBytes = completedBeforeFile,
                            totalBytes = totalExpected
                        )
                    )
                    continue
                }

                val partFile = File(targetDir, "${spec.fileName}.part")
                val existingBytes = if (partFile.isFile) partFile.length() else 0L
                val reqBuilder = Request.Builder().url(spec.url)
                if (existingBytes > 0L) {
                    reqBuilder.addHeader("Range", "bytes=$existingBytes-")
                }

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        if (resp.code == 416 && partFile.isFile) {
                            partFile.delete()
                            throw IllegalStateException("續傳偏移錯誤，請重試下載")
                        }
                        throw IllegalStateException("下載失敗 (${spec.fileName}): HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("伺服器未回傳檔案內容")
                    val appendMode = resp.code == 206 && existingBytes > 0L
                    var writtenForFile = if (appendMode) existingBytes else 0L
                    val startNs = System.nanoTime()
                    var bytesSinceStart = 0L
                    val buf = ByteArray(128 * 1024)
                    var lastEmitMs = 0L

                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (appendMode) raf.seek(existingBytes) else raf.setLength(0L)
                        body.byteStream().use { input ->
                            while (true) {
                                if (cancelFlag.get()) throw CancellationException("下載已取消")
                                val read = input.read(buf)
                                if (read == -1) break
                                raf.write(buf, 0, read)
                                writtenForFile += read
                                bytesSinceStart += read

                                val nowMs = System.nanoTime() / 1_000_000L
                                if (nowMs - lastEmitMs >= 150L) {
                                    val elapsedSec = ((System.nanoTime() - startNs) / 1e9).coerceAtLeast(0.05)
                                    val speed = (bytesSinceStart / elapsedSec).toLong()
                                    updateProgress(
                                        DesktopDownloadProgress(
                                            variant = variant,
                                            isDownloading = true,
                                            currentFileName = spec.fileName,
                                            downloadedBytes = completedBeforeFile + writtenForFile,
                                            totalBytes = totalExpected,
                                            speedBytesPerSec = speed
                                        )
                                    )
                                    lastEmitMs = nowMs
                                }
                            }
                        }
                    }

                    if (finalFile.exists()) finalFile.delete()
                    check(partFile.renameTo(finalFile)) { "無法儲存模型檔案：${spec.fileName}" }
                    completedBeforeFile += finalFile.length()
                }
            }

            check(ModelPaths.resolveFromDirectory(targetDir) != null) { "模型下載不完整或檔名不相符" }
            updateProgress(
                DesktopDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = totalExpected,
                    totalBytes = totalExpected
                )
            )
            Result.success(targetDir)
        } catch (ce: CancellationException) {
            updateProgress(DesktopDownloadProgress(variant = variant, isDownloading = false, error = "下載已取消"))
            Result.failure(ce)
        } catch (e: Exception) {
            updateProgress(
                DesktopDownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = variant.downloadedBytes(modelsRootDir),
                    totalBytes = totalExpected,
                    error = e.message ?: "下載失敗"
                )
            )
            Result.failure(e)
        }
    }

    fun deleteVariantFiles(variant: DesktopModelVariant): Boolean {
        val dir = variant.directory(modelsRootDir)
        return runCatching {
            dir.listFiles()?.forEach { it.delete() }
            true
        }.getOrDefault(false)
    }

    private fun updateProgress(dp: DesktopDownloadProgress) {
        _progress.update { it + (dp.variant to dp) }
    }
}
