package com.cohere.transcribe.core

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor

/**
 * Pure Kotlin RIFF/WAVE decoder supporting PCM 8/16/24/32-bit integer and 32-bit IEEE float.
 * Downmixes multi-channel audio to mono and resamples to 16 kHz float32.
 */
object WavAudioDecoder {
    const val TARGET_SAMPLE_RATE = 16_000

    fun decodeFile(file: File): FloatArray {
        require(file.isFile) { "WAV file not found: ${file.absolutePath}" }
        return file.inputStream().buffered().use(::decodeStream)
    }

    fun decodeStream(inputStream: InputStream): FloatArray {
        return decodeBytes(inputStream.readBytes())
    }

    fun decodeBytes(bytes: ByteArray): FloatArray {
        require(bytes.size >= 44) { "Invalid WAV file: shorter than 44 bytes" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        val riff = ascii(bytes, 0, 4)
        val wave = ascii(bytes, 8, 4)
        require(riff == "RIFF" && wave == "WAVE") { "Not a valid RIFF/WAVE header" }

        var audioFormat = -1
        var numChannels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val chunkId = ascii(bytes, pos, 4)
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 0) break
            val payloadStart = pos + 8
            when (chunkId) {
                "fmt " -> {
                    require(payloadStart + 16 <= bytes.size) { "Truncated WAV fmt chunk" }
                    audioFormat = buf.getShort(payloadStart).toInt() and 0xFFFF
                    numChannels = buf.getShort(payloadStart + 2).toInt() and 0xFFFF
                    sampleRate = buf.getInt(payloadStart + 4)
                    bitsPerSample = buf.getShort(payloadStart + 14).toInt() and 0xFFFF
                    // Handle WAVE_FORMAT_EXTENSIBLE (0xFFFE)
                    if (audioFormat == 0xFFFE && chunkSize >= 40 && payloadStart + 26 <= bytes.size) {
                        audioFormat = buf.getShort(payloadStart + 24).toInt() and 0xFFFF
                    }
                }
                "data" -> {
                    dataOffset = payloadStart
                    dataSize = minOf(chunkSize, bytes.size - payloadStart)
                    break
                }
            }
            val paddedSize = chunkSize + (chunkSize and 1)
            val nextPos = payloadStart.toLong() + paddedSize.toLong()
            if (nextPos > bytes.size.toLong()) break
            pos = nextPos.toInt()
        }

        require(audioFormat == 1 || audioFormat == 3) {
            "Unsupported WAV format code: $audioFormat (expected PCM=1 or IEEE float=3)"
        }
        require(numChannels in 1..16) { "Unsupported channel count: $numChannels" }
        require(sampleRate > 0) { "Invalid sample rate: $sampleRate" }
        require(dataOffset >= 0 && dataSize > 0) { "WAV file contains no audio data chunk" }

        val bytesPerSample = bitsPerSample / 8
        require(bytesPerSample in 1..4) { "Unsupported bits per sample: $bitsPerSample" }
        val frameSize = bytesPerSample * numChannels
        val frameCount = dataSize / frameSize

        val mono = FloatArray(frameCount)
        var offset = dataOffset
        for (i in 0 until frameCount) {
            var sum = 0.0f
            for (ch in 0 until numChannels) {
                sum += readSample(bytes, buf, offset, audioFormat, bitsPerSample)
                offset += bytesPerSample
            }
            mono[i] = (sum / numChannels).coerceIn(-1.0f, 1.0f)
        }

        return resampleLinear(mono, sampleRate, TARGET_SAMPLE_RATE)
    }

    private fun readSample(
        bytes: ByteArray,
        buf: ByteBuffer,
        offset: Int,
        audioFormat: Int,
        bitsPerSample: Int
    ): Float {
        return when {
            audioFormat == 3 && bitsPerSample == 32 -> buf.getFloat(offset)
            audioFormat == 1 && bitsPerSample == 8 -> ((bytes[offset].toInt() and 0xFF) - 128) / 128.0f
            audioFormat == 1 && bitsPerSample == 16 -> buf.getShort(offset) / 32768.0f
            audioFormat == 1 && bitsPerSample == 24 -> {
                val b0 = bytes[offset].toInt() and 0xFF
                val b1 = bytes[offset + 1].toInt() and 0xFF
                val b2 = bytes[offset + 2].toInt()
                val raw = (b2 shl 16) or (b1 shl 8) or b0
                raw / 8_388_608.0f
            }
            audioFormat == 1 && bitsPerSample == 32 -> buf.getInt(offset) / 2_147_483_648.0f
            else -> error("Unsupported WAV format=$audioFormat bits=$bitsPerSample")
        }
    }

    /**
     * Linear interpolation resampler to target sample rate (default 16 kHz).
     */
    fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = maxOf(1, floor(input.size / ratio).toInt())
        val out = FloatArray(outLen)
        val lastIdx = input.size - 1
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceIn(0, lastIdx)
            val frac = (srcPos - idx).toFloat()
            val s0 = input[idx]
            val s1 = input[minOf(idx + 1, lastIdx)]
            out[i] = s0 + (s1 - s0) * frac
        }
        return out
    }

    private fun ascii(bytes: ByteArray, offset: Int, len: Int): String {
        return String(bytes, offset, len, Charsets.US_ASCII)
    }
}
