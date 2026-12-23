package com.cohere.transcribe.desktop.audio

import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine

data class AudioDeviceInfo(
    val id: String,
    val name: String,
    val isOutput: Boolean,
    val isDefault: Boolean
)

data class AudioDeviceCatalog(
    val outputs: List<AudioDeviceInfo> = emptyList(),
    val inputs: List<AudioDeviceInfo> = emptyList()
)

interface PcmFrameStream : Closeable {
    val backendLabel: String
    /** Reads up to [out.size] normalized mono 16 kHz float samples. Returns sample count, or -1 on EOF. */
    fun readFrames(out: FloatArray): Int
}

object DesktopAudioCapture {
    const val SAMPLE_RATE = 16_000
    const val FRAME_SAMPLES = 512

    suspend fun listDevices(): AudioDeviceCatalog = withContext(Dispatchers.IO) {
        val helper = DesktopPlatform.locateNativeAudioHelper()
        if (helper != null) {
            val parsed = runCatching {
                val proc = ProcessBuilder(helper.absolutePath, "--list-devices")
                    .redirectErrorStream(false)
                    .start()
                val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
                proc.waitFor()
                parseDeviceCatalogJson(out)
            }.getOrNull()
            if (parsed != null && (parsed.outputs.isNotEmpty() || parsed.inputs.isNotEmpty())) {
                return@withContext parsed
            }
        }
        // Pure JVM fallback (lists microphones only)
        val inputs = runCatching {
            val fmt = AudioFormat(16_000f, 16, 1, true, false)
            val info = DataLine.Info(TargetDataLine::class.java, fmt)
            AudioSystem.getMixerInfo().mapNotNull { mixerInfo ->
                val mixer = AudioSystem.getMixer(mixerInfo)
                if (mixer.isLineSupported(info)) {
                    AudioDeviceInfo(id = mixerInfo.name, name = mixerInfo.name, isOutput = false, isDefault = false)
                } else {
                    null
                }
            }
        }.getOrDefault(emptyList())
        AudioDeviceCatalog(outputs = emptyList(), inputs = inputs)
    }

    fun parseDeviceCatalogJson(rawJson: String): AudioDeviceCatalog {
        val root = JSONObject(rawJson.trim())
        fun parseArray(key: String, defaultOutput: Boolean): List<AudioDeviceInfo> {
            val arr = root.optJSONArray(key) ?: return emptyList()
            return buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AudioDeviceInfo(
                            id = o.optString("id", ""),
                            name = o.optString("name", "Audio Device"),
                            isOutput = o.optBoolean("isOutput", defaultOutput),
                            isDefault = o.optBoolean("isDefault", false)
                        )
                    )
                }
            }
        }
        return AudioDeviceCatalog(
            outputs = parseArray("outputs", true),
            inputs = parseArray("inputs", false)
        )
    }

    fun openStream(
        source: LiveCaptureSource,
        deviceId: String = "default",
        onStatusLine: (String) -> Unit = {}
    ): PcmFrameStream {
        val helper = DesktopPlatform.locateNativeAudioHelper()
        if (helper != null) {
            val cmd = mutableListOf(helper.absolutePath)
            when (source) {
                LiveCaptureSource.SYSTEM_PLAYBACK -> {
                    cmd += listOf("--mode", if (DesktopPlatform.currentOs == DesktopOs.WINDOWS) "loopback" else "system")
                    if (DesktopPlatform.currentOs == DesktopOs.WINDOWS && deviceId.isNotBlank() && deviceId != "default") {
                        cmd += listOf("--device", deviceId)
                    }
                    if (DesktopPlatform.currentOs == DesktopOs.MACOS && DesktopPlatform.currentPid > 0L) {
                        cmd += listOf("--exclude-pid", DesktopPlatform.currentPid.toString())
                    }
                }
                LiveCaptureSource.MICROPHONE -> {
                    cmd += listOf("--mode", "mic")
                    if (deviceId.isNotBlank() && deviceId != "default") {
                        cmd += listOf("--device", deviceId)
                    }
                }
            }
            val label = when {
                source == LiveCaptureSource.SYSTEM_PLAYBACK && DesktopPlatform.currentOs == DesktopOs.WINDOWS -> "WASAPI Loopback"
                source == LiveCaptureSource.SYSTEM_PLAYBACK && DesktopPlatform.currentOs == DesktopOs.MACOS -> "Core Audio Process Tap"
                DesktopPlatform.currentOs == DesktopOs.WINDOWS -> "WASAPI 麥克風"
                else -> "macOS 麥克風"
            }
            return NativeProcessPcmStream(cmd, label, onStatusLine)
        }

        if (source == LiveCaptureSource.SYSTEM_PLAYBACK) {
            val missingName = when (DesktopPlatform.currentOs) {
                DesktopOs.WINDOWS -> "native/cohere-win-audio.exe"
                DesktopOs.MACOS -> "native/cohere-mac-audio（請執行 build-and-run-macos.sh 編譯）"
                DesktopOs.LINUX -> "Linux 尚未提供全系統內錄工具"
            }
            throw IllegalStateException("找不到系統音訊擷取工具：$missingName，請確認安裝套件完整或改用「麥克風」。")
        }

        return JvmMicPcmStream(deviceId)
    }

    /**
     * Converts little-endian Int16 PCM bytes into normalized [-1f, 1f] floats.
     */
    fun pcm16LeBytesToFloat(bytes: ByteArray, byteCount: Int, out: FloatArray): Int {
        val sampleCount = (byteCount / 2).coerceAtMost(out.size)
        for (i in 0 until sampleCount) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort()
            out[i] = sample / 32768.0f
        }
        return sampleCount
    }
}

private class NativeProcessPcmStream(
    command: List<String>,
    override val backendLabel: String,
    onStatusLine: (String) -> Unit
) : PcmFrameStream {
    private val closed = AtomicBoolean(false)
    private val process: Process = ProcessBuilder(command)
        .redirectErrorStream(false)
        .start()
    private val input: InputStream = process.inputStream
    private var rawBuf = ByteArray(DesktopAudioCapture.FRAME_SAMPLES * 2)

    private val stderrThread = Thread {
        runCatching {
            BufferedReader(InputStreamReader(process.errorStream, Charsets.UTF_8)).use { br ->
                while (true) {
                    val line = br.readLine() ?: break
                    onStatusLine(line)
                }
            }
        }
    }.apply {
        isDaemon = true
        name = "cohere-audio-stderr"
        start()
    }

    override fun readFrames(out: FloatArray): Int {
        if (closed.get()) return -1
        val neededBytes = out.size * 2
        if (rawBuf.size < neededBytes) {
            rawBuf = ByteArray(neededBytes)
        }
        var total = 0
        while (total < neededBytes && !closed.get()) {
            val r = input.read(rawBuf, total, neededBytes - total)
            if (r == -1) {
                if (total >= 2) break
                return -1
            }
            total += r
        }
        val evenBytes = total and 1.inv()
        if (evenBytes <= 0) return -1
        return DesktopAudioCapture.pcm16LeBytesToFloat(rawBuf, evenBytes, out)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { input.close() }
        runCatching { process.destroy() }
        runCatching { stderrThread.interrupt() }
    }
}

private class JvmMicPcmStream(deviceId: String) : PcmFrameStream {
    override val backendLabel: String = "JVM TargetDataLine 麥克風"
    private val closed = AtomicBoolean(false)
    private val line: TargetDataLine
    private var rawBuf = ByteArray(DesktopAudioCapture.FRAME_SAMPLES * 2)

    init {
        val fmt = AudioFormat(16_000f, 16, 1, true, false)
        val info = DataLine.Info(TargetDataLine::class.java, fmt)
        val chosen = if (deviceId.isNotBlank() && deviceId != "default") {
            val mixerInfo = AudioSystem.getMixerInfo().firstOrNull { it.name == deviceId }
            if (mixerInfo != null) AudioSystem.getMixer(mixerInfo).getLine(info) as TargetDataLine
            else AudioSystem.getLine(info) as TargetDataLine
        } else {
            AudioSystem.getLine(info) as TargetDataLine
        }
        chosen.open(fmt, DesktopAudioCapture.SAMPLE_RATE * 2) // 0.5 s buffer
        chosen.start()
        line = chosen
    }

    override fun readFrames(out: FloatArray): Int {
        if (closed.get()) return -1
        val neededBytes = out.size * 2
        if (rawBuf.size < neededBytes) {
            rawBuf = ByteArray(neededBytes)
        }
        var total = 0
        while (total < neededBytes && !closed.get()) {
            val r = line.read(rawBuf, total, neededBytes - total)
            if (r <= 0) return -1
            total += r
        }
        return DesktopAudioCapture.pcm16LeBytesToFloat(rawBuf, total and 1.inv(), out)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { line.stop() }
        runCatching { line.close() }
    }
}
