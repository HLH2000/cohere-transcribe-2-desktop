package com.cohere.transcribe.desktop.gpu

import com.cohere.transcribe.desktop.model.LatencyFormatter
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
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

data class GpuPluginDownloadProgress(
    val pack: DesktopGpuPluginPack,
    val isDownloading: Boolean = false,
    val isExtracting: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val error: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Resumable HTTP downloader & safe archive extractor for ONNX Runtime 1.32.0 Windows GPU Plugin EPs.
 */
class DesktopGpuPluginDownloadManager(
    private val pluginsRootDir: File = DesktopPlatform.epPluginsRootDir()
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _progress = MutableStateFlow<Map<DesktopGpuPluginPack, GpuPluginDownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<DesktopGpuPluginPack, GpuPluginDownloadProgress>> = _progress.asStateFlow()

    private val cancelFlags = mutableMapOf<DesktopGpuPluginPack, AtomicBoolean>()

    fun cancelDownload(pack: DesktopGpuPluginPack) {
        synchronized(cancelFlags) {
            cancelFlags[pack]?.set(true)
        }
    }

    suspend fun downloadAndInstall(pack: DesktopGpuPluginPack): Result<File> = withContext(Dispatchers.IO) {
        val cancelFlag = AtomicBoolean(false)
        synchronized(cancelFlags) {
            cancelFlags[pack]?.set(true)
            cancelFlags[pack] = cancelFlag
        }

        pluginsRootDir.mkdirs()
        val archiveFile = File(pluginsRootDir, "${pack.id}.archive.part")
        val targetDir = pack.userPluginDir(pluginsRootDir)
        val stagingDir = File(pluginsRootDir, "${pack.id}.staging")
        val backupDir = File(pluginsRootDir, "${pack.id}.bak")

        val existingBytes = if (archiveFile.isFile) archiveFile.length() else 0L
        val requiredFree = (pack.approxDownloadBytes * 2L - existingBytes).coerceAtLeast(128L * 1024L * 1024L)
        val usable = pluginsRootDir.usableSpace
        if (usable > 0L && usable < requiredFree) {
            val msg = "Insufficient disk space: need ~${LatencyFormatter.formatBytes(requiredFree)}, available ${LatencyFormatter.formatBytes(usable)}"
            updateProgress(GpuPluginDownloadProgress(pack, error = msg, totalBytes = pack.approxDownloadBytes))
            return@withContext Result.failure(IllegalStateException(msg))
        }

        try {
            if (cancelFlag.get()) throw CancellationException("Download cancelled")

            val reqBuilder = Request.Builder().url(pack.downloadUrl)
            if (existingBytes > 0L) {
                reqBuilder.addHeader("Range", "bytes=$existingBytes-")
            }

            var totalBytes = pack.approxDownloadBytes
            var downloaded = existingBytes

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    if (resp.code == 416 && archiveFile.isFile) {
                        archiveFile.delete()
                        throw IllegalStateException("Resume offset mismatch, please retry download")
                    }
                    throw IllegalStateException("Download failed (${pack.id}): HTTP ${resp.code}")
                }
                val append = resp.code == 206 && existingBytes > 0L
                val body = resp.body ?: throw IllegalStateException("Empty response body for ${pack.id}")
                val contentLen = body.contentLength()
                if (append && contentLen > 0L) {
                    totalBytes = existingBytes + contentLen
                } else if (!append && contentLen > 0L) {
                    totalBytes = contentLen
                    downloaded = 0L
                }

                updateProgress(
                    GpuPluginDownloadProgress(
                        pack = pack,
                        isDownloading = true,
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes
                    )
                )

                val raf = RandomAccessFile(archiveFile, "rw")
                raf.use { out ->
                    if (append) {
                        out.seek(existingBytes)
                    } else {
                        out.setLength(0L)
                    }
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        var lastEmitNs = System.nanoTime()
                        var bytesSinceEmit = 0L
                        var speedBps = 0L
                        while (true) {
                            if (cancelFlag.get()) {
                                throw CancellationException("Download cancelled")
                            }
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            bytesSinceEmit += read
                            val now = System.nanoTime()
                            val dtNs = now - lastEmitNs
                            if (dtNs >= 250_000_000L) {
                                speedBps = (bytesSinceEmit * 1_000_000_000L) / dtNs.coerceAtLeast(1L)
                                bytesSinceEmit = 0L
                                lastEmitNs = now
                                updateProgress(
                                    GpuPluginDownloadProgress(
                                        pack = pack,
                                        isDownloading = true,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes.coerceAtLeast(downloaded),
                                        speedBytesPerSec = speedBps
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (cancelFlag.get()) throw CancellationException("Download cancelled")

            updateProgress(
                GpuPluginDownloadProgress(
                    pack = pack,
                    isDownloading = true,
                    isExtracting = true,
                    downloadedBytes = downloaded,
                    totalBytes = totalBytes.coerceAtLeast(downloaded)
                )
            )

            DesktopGpuRuntimeManager.unregisterPluginIfLoaded(pack)

            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            val extractedCount = extractArchiveSafely(
                zipFile = archiveFile,
                destDir = stagingDir,
                stripPrefix = pack.archiveStripPrefix
            )
            if (extractedCount == 0 || !pack.hasAllRequiredFiles(stagingDir)) {
                stagingDir.deleteRecursively()
                throw IllegalStateException("Archive missing required files for ${pack.id}: ${pack.requiredFiles}")
            }

            if (backupDir.exists()) backupDir.deleteRecursively()
            if (targetDir.exists()) {
                if (!targetDir.renameTo(backupDir)) {
                    targetDir.deleteRecursively()
                }
            }
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            if (backupDir.exists()) backupDir.deleteRecursively()
            archiveFile.delete()

            clearProgress(pack)
            Result.success(targetDir)
        } catch (ce: CancellationException) {
            clearProgress(pack)
            Result.failure(ce)
        } catch (t: Throwable) {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            updateProgress(
                GpuPluginDownloadProgress(
                    pack = pack,
                    isDownloading = false,
                    isExtracting = false,
                    totalBytes = pack.approxDownloadBytes,
                    error = t.message ?: "Failed to install ${pack.id}"
                )
            )
            Result.failure(t)
        } finally {
            synchronized(cancelFlags) {
                if (cancelFlags[pack] === cancelFlag) {
                    cancelFlags.remove(pack)
                }
            }
        }
    }

    fun deletePlugin(pack: DesktopGpuPluginPack): Boolean {
        DesktopGpuRuntimeManager.unregisterPluginIfLoaded(pack)
        val partFile = File(pluginsRootDir, "${pack.id}.archive.part")
        if (partFile.exists()) partFile.delete()
        val userDir = pack.userPluginDir(pluginsRootDir)
        val deleted = if (userDir.exists()) userDir.deleteRecursively() else true
        clearProgress(pack)
        return deleted
    }

    private fun updateProgress(p: GpuPluginDownloadProgress) {
        _progress.update { it + (p.pack to p) }
    }

    private fun clearProgress(pack: DesktopGpuPluginPack) {
        _progress.update { it - pack }
    }

    companion object {
        /**
         * Safely extracts entries from [zipFile] into [destDir], optionally stripping [stripPrefix]
         * and skipping entries outside [stripPrefix] or attempting Zip Slip path traversal.
         */
        fun extractArchiveSafely(
            zipFile: File,
            destDir: File,
            stripPrefix: String = ""
        ): Int {
            destDir.mkdirs()
            val destCanonical = destDir.canonicalPath
            val normalizedPrefix = stripPrefix.replace('\\', '/').trimStart('/')
            var count = 0

            ZipFile(zipFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val entryName = entry.name.replace('\\', '/')
                    if (entryName.isBlank() || entryName.contains("..")) {
                        continue
                    }

                    val relPath = if (normalizedPrefix.isNotEmpty()) {
                        if (!entryName.startsWith(normalizedPrefix, ignoreCase = false)) {
                            continue
                        }
                        entryName.removePrefix(normalizedPrefix)
                    } else {
                        entryName.trimStart('/')
                    }

                    if (relPath.isBlank()) continue
                    val outFile = File(destDir, relPath)
                    val outCanonical = outFile.canonicalPath
                    if (!outCanonical.startsWith(destCanonical + File.separator)) {
                        continue
                    }

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            FileOutputStream(outFile).use { output ->
                                input.copyTo(output, bufferSize = 64 * 1024)
                            }
                        }
                        count++
                    }
                }
            }
            return count
        }
    }
}
