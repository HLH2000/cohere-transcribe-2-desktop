package com.cohere.transcribe.desktop.audio

import com.cohere.transcribe.core.WavAudioDecoder
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

data class DecodedAudio(
    val samples: FloatArray,
    val backendLabel: String
)

/**
 * Decodes local audio/video files to 16 kHz mono float samples using zero-dependency fallbacks:
 * 1. Direct `.wav` via pure-Kotlin `WavAudioDecoder`
 * 2. Native helper `--decode-file` (Windows Media Foundation / macOS AVAssetReader)
 * 3. macOS built-in `/usr/bin/afconvert`
 * 4. `ffmpeg` on PATH (for `.mkv`, `.webm`, `.opus`, etc.)
 */
object DesktopMediaDecoder {
    suspend fun decodeFile(file: File): DecodedAudio = withContext(Dispatchers.IO) {
        require(file.isFile) { "找不到檔案：${file.absolutePath}" }
        val ext = file.extension.lowercase(Locale.ROOT)
        val errors = mutableListOf<String>()

        // 1. Direct pure-JVM WAV decoder (fastest, zero subprocess)
        if (ext == "wav") {
            runCatching {
                return@withContext DecodedAudio(
                    samples = WavAudioDecoder.decodeFile(file),
                    backendLabel = "WavAudioDecoder"
                )
            }.onFailure { errors += "WAV: ${it.message}" }
        }

        // 2. Native helper (Windows Media Foundation / macOS AVAssetReader)
        val helper = DesktopPlatform.locateNativeAudioHelper()
        if (helper != null) {
            runCatching {
                val samples = decodeViaProcessPcm16(listOf(helper.absolutePath, "--decode-file", file.absolutePath))
                if (samples.isNotEmpty()) {
                    val label = if (DesktopPlatform.currentOs == DesktopOs.WINDOWS) "Media Foundation" else "AVAssetReader"
                    return@withContext DecodedAudio(samples, label)
                }
            }.onFailure { errors += "Native: ${it.message}" }
        }

        // 3. macOS built-in afconvert
        if (DesktopPlatform.currentOs == DesktopOs.MACOS && File("/usr/bin/afconvert").canExecute()) {
            runCatching {
                val tmpWav = File.createTempFile("cohere_decode_", ".wav")
                try {
                    val proc = ProcessBuilder(
                        "/usr/bin/afconvert",
                        "-f", "WAVE",
                        "-d", "LEI16@16000",
                        "-c", "1",
                        file.absolutePath,
                        tmpWav.absolutePath
                    ).redirectErrorStream(true).start()
                    val code = proc.waitFor()
                    check(code == 0 && tmpWav.length() > 44L) { "afconvert exit=$code" }
                    return@withContext DecodedAudio(WavAudioDecoder.decodeFile(tmpWav), "macOS afconvert")
                } finally {
                    tmpWav.delete()
                }
            }.onFailure { errors += "afconvert: ${it.message}" }
        }

        // 4. ffmpeg fallback on PATH
        if (DesktopPlatform.isCommandAvailable("ffmpeg")) {
            runCatching {
                val samples = decodeViaProcessPcm16(
                    listOf(
                        "ffmpeg",
                        "-nostdin",
                        "-v", "error",
                        "-i", file.absolutePath,
                        "-f", "s16le",
                        "-acodec", "pcm_s16le",
                        "-ac", "1",
                        "-ar", "16000",
                        "pipe:1"
                    )
                )
                if (samples.isNotEmpty()) {
                    return@withContext DecodedAudio(samples, "ffmpeg")
                }
            }.onFailure { errors += "ffmpeg: ${it.message}" }
        }

        val hint = if (errors.isEmpty()) "不支援的格式 .$ext" else errors.joinToString("；")
        throw IllegalStateException("無法解碼影音檔案（$hint）。建議安裝 ffmpeg 以支援所有格式。")
    }

    private fun decodeViaProcessPcm16(command: List<String>): FloatArray {
        val proc = ProcessBuilder(command)
            .redirectErrorStream(false)
            .start()
        val errBuf = StringBuilder()
        val errThread = Thread {
            runCatching {
                proc.errorStream.bufferedReader(Charsets.UTF_8).use { br ->
                    while (true) {
                        val line = br.readLine() ?: break
                        if (errBuf.length < 400) errBuf.append(line).append(' ')
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        val outBytes = ByteArrayOutputStream(256 * 1024)
        proc.inputStream.use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                outBytes.write(buf, 0, n)
            }
        }
        val code = proc.waitFor()
        errThread.join(500L)
        if (code != 0) {
            throw IllegalStateException("exit=$code ${errBuf.toString().trim()}")
        }
        val pcmBytes = outBytes.toByteArray()
        val floatOut = FloatArray(pcmBytes.size / 2)
        DesktopAudioCapture.pcm16LeBytesToFloat(pcmBytes, pcmBytes.size, floatOut)
        return floatOut
    }
}
