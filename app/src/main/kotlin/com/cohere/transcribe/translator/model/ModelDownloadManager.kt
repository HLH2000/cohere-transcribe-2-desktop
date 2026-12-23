package com.cohere.transcribe.translator.model

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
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

data class DownloadProgress(
    val variant: CohereModelVariant,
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
 * Resumable HTTP Range downloader and local SAF folder importer for Cohere Transcribe 2.0 models.
 */
class ModelDownloadManager(private val context: Context) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _progress = MutableStateFlow<Map<CohereModelVariant, DownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<CohereModelVariant, DownloadProgress>> = _progress.asStateFlow()

    private val cancelFlags = mutableMapOf<CohereModelVariant, AtomicBoolean>()

    fun cancelDownload(variant: CohereModelVariant) {
        cancelFlags[variant]?.set(true)
    }

    suspend fun downloadVariant(variant: CohereModelVariant): Result<File> = withContext(Dispatchers.IO) {
        if (!variant.isBuiltInDownload) {
            return@withContext Result.failure(IllegalArgumentException("此模型僅支援本地匯入"))
        }

        val cancelFlag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[variant]?.set(true)
            cancelFlags[variant] = cancelFlag
        }

        val targetDir = variant.directory(context)
        val totalExpected = variant.files.sumOf { it.expectedSizeBytes }

        // Check available storage before starting download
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
        val availableBytes = getAvailableStorageBytes(context.filesDir)
        if (availableBytes < requiredFreeBytes) {
            val needGb = requiredFreeBytes / (1024.0 * 1024.0 * 1024.0)
            val freeGb = availableBytes / (1024.0 * 1024.0 * 1024.0)
            val msg = "儲存空間不足：需要約 %.2f GB，目前可用 %.2f GB".format(needGb, freeGb)
            updateProgress(DownloadProgress(variant, error = msg, downloadedBytes = alreadyOnDisk, totalBytes = totalExpected))
            return@withContext Result.failure(IllegalStateException(msg))
        }

        try {
            var completedBeforeFile = 0L
            for (spec in variant.files) {
                if (cancelFlag.get()) {
                    throw CancellationException("下載已取消")
                }

                val finalFile = File(targetDir, spec.fileName)
                if (finalFile.isFile && finalFile.length() >= spec.expectedSizeBytes * 99L / 100L) {
                    completedBeforeFile += finalFile.length()
                    updateProgress(
                        DownloadProgress(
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

                val requestBuilder = Request.Builder().url(spec.url)
                if (existingBytes > 0L) {
                    requestBuilder.addHeader("Range", "bytes=$existingBytes-")
                }

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        // If server rejects Range (e.g., 416), restart clean
                        if (response.code == 416 && partFile.isFile) {
                            partFile.delete()
                            throw IllegalStateException("續傳偏移錯誤，請重試下載")
                        }
                        throw IllegalStateException("下載失敗 (${spec.fileName}): HTTP ${response.code}")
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
                                        DownloadProgress(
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

                    // Atomic rename from .part to final filename
                    if (finalFile.exists()) finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        throw IllegalStateException("無法寫入模型檔案: ${finalFile.name}")
                    }
                    completedBeforeFile += finalFile.length()
                }
            }

            // Final sanity verification that ModelPaths resolves
            if (!variant.isDownloaded(context)) {
                throw IllegalStateException("模型下載後驗證失敗，檔案可能不完整")
            }

            updateProgress(
                DownloadProgress(
                    variant = variant,
                    isDownloading = false,
                    downloadedBytes = completedBeforeFile,
                    totalBytes = totalExpected,
                    error = null
                )
            )
            Result.success(targetDir)
        } catch (ce: CancellationException) {
            updateProgress(
                DownloadProgress(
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
                DownloadProgress(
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
     * Imports a user-selected directory (via SAF OpenDocumentTree) containing Cohere ONNX files.
     */
    suspend fun importLocalFolder(treeUri: Uri): Result<File> = withContext(Dispatchers.IO) {
        try {
            val targetDir = CohereModelVariant.CUSTOM_LOCAL.directory(context)
            // Copy supported model files from tree URI into app-private directory for fast mmap/path loading
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val allowedNames = setOf(
                "cohere-encoder.int8.onnx",
                "cohere-decoder.int8.onnx",
                "cohere-encoder.onnx",
                "cohere-decoder.onnx",
                "encoder.int8.onnx",
                "encoder.int8.weights",
                "decoder.int8.onnx",
                "encoder.onnx",
                "encoder.onnx.data",
                "decoder.onnx",
                "decoder.onnx.data",
                "tokens.txt"
            )

            val entries = mutableListOf<Pair<String, Uri>>()
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(idCol)
                    val name = cursor.getString(nameCol) ?: continue
                    if (name in allowedNames) {
                        val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        entries.add(name to fileUri)
                    }
                }
            }

            if (entries.none { it.first == "tokens.txt" } || entries.size < 3) {
                return@withContext Result.failure(
                    IllegalArgumentException("所選資料夾缺少必要的 ONNX 模型檔或 tokens.txt")
                )
            }

            targetDir.listFiles()?.forEach { it.delete() }
            for ((name, uri) in entries) {
                val dest = File(targetDir, name)
                val tmp = File(targetDir, "$name.part")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tmp).use { output ->
                            input.copyTo(output, bufferSize = 128 * 1024)
                        }
                    } ?: throw IllegalStateException("無法讀取檔案: $name")
                    if (!tmp.renameTo(dest)) {
                        throw IllegalStateException("無法儲存匯入檔案: $name")
                    }
                } catch (e: Exception) {
                    tmp.delete()
                    throw e
                }
            }

            if (!CohereModelVariant.CUSTOM_LOCAL.isDownloaded(context)) {
                return@withContext Result.failure(
                    IllegalArgumentException("匯入檔案不完整，請確認包含 encoder、decoder 與 tokens.txt")
                )
            }
            Result.success(targetDir)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun deleteVariant(variant: CohereModelVariant): Boolean {
        cancelDownload(variant)
        val dir = File(context.filesDir, "models/${variant.id}")
        val ok = if (dir.exists()) dir.deleteRecursively() else true
        updateProgress(DownloadProgress(variant, isDownloading = false, downloadedBytes = 0L, totalBytes = variant.totalApproxBytes))
        return ok
    }

    fun getAvailableStorageBytes(path: File): Long {
        return runCatching {
            val stat = StatFs(path.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(0L)
    }

    private fun updateProgress(update: DownloadProgress) {
        _progress.value = _progress.value.toMutableMap().apply {
            this[update.variant] = update
        }
    }
}
