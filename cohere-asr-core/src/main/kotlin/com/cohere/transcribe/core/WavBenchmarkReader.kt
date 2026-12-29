package com.cohere.transcribe.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin PCM16 RIFF/WAVE reader for bundled real-speech benchmark clips.
 */
object WavBenchmarkReader {
    data class WavAudio(
        val samples: FloatArray,
        val sampleRate: Int,
        val durationSec: Double
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is WavAudio) return false
            return sampleRate == other.sampleRate && samples.contentEquals(other.samples)
        }

        override fun hashCode(): Int = 31 * samples.contentHashCode() + sampleRate
    }

    fun readPcm16MonoFloat(inputStream: InputStream): WavAudio {
        val bytes = inputStream.use { it.readBytes() }
        require(bytes.size >= 44) { "Invalid WAV: too short (${bytes.size} bytes)" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        require(riff == "RIFF" && wave == "WAVE") { "Invalid WAV header: $riff/$wave" }

        var pos = 12
        var channels = 1
        var sampleRate = 16_000
        var bitsPerSample = 16
        var dataStart = -1
        var dataSize = 0

        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4)
            val bodyStart = pos + 8
            if (chunkSize < 0 || bodyStart + chunkSize > bytes.size) break
            when (id) {
                "fmt " -> {
                    if (chunkSize >= 16) {
                        channels = buf.getShort(bodyStart + 2).toInt() and 0xFFFF
                        sampleRate = buf.getInt(bodyStart + 4)
                        bitsPerSample = buf.getShort(bodyStart + 14).toInt() and 0xFFFF
                    }
                }
                "data" -> {
                    dataStart = bodyStart
                    dataSize = chunkSize
                    break
                }
            }
            pos = bodyStart + chunkSize + (chunkSize and 1)
        }

        require(dataStart >= 0 && dataSize > 0) { "Invalid WAV: missing data chunk" }
        require(bitsPerSample == 16) { "Expected 16-bit PCM WAV, got $bitsPerSample-bit" }
        require(channels >= 1) { "Invalid channel count: $channels" }

        val totalFrames = dataSize / (2 * channels)
        val out = FloatArray(totalFrames)
        var off = dataStart
        for (i in 0 until totalFrames) {
            if (channels == 1) {
                out[i] = buf.getShort(off).toInt() / 32768.0f
                off += 2
            } else {
                var sum = 0f
                for (c in 0 until channels) {
                    sum += buf.getShort(off).toInt() / 32768.0f
                    off += 2
                }
                out[i] = sum / channels
            }
        }
        return WavAudio(
            samples = out,
            sampleRate = sampleRate,
            durationSec = if (sampleRate > 0) totalFrames.toDouble() / sampleRate.toDouble() else 0.0
        )
    }

    fun readBundledPreset(preset: String): WavAudio {
        val fileName = when (preset.lowercase()) {
            "ja" -> "bench_ja.wav"
            "zh" -> "bench_zh.wav"
            else -> "bench_en.wav"
        }
        val stream = WavBenchmarkReader::class.java.classLoader
            ?.getResourceAsStream("benchmark/$fileName")
            ?: error("Missing bundled benchmark audio resource: benchmark/$fileName")
        return readPcm16MonoFloat(stream)
    }
}
