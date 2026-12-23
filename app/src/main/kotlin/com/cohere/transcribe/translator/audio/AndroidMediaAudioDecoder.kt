package com.cohere.transcribe.translator.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.cohere.transcribe.core.WavAudioDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Decoded 16 kHz mono audio waveform plus demux/decode latency and source metadata.
 */
data class DecodedMediaAudio(
    val samples: FloatArray,
    val decodeLatencyMs: Long,
    val displayName: String,
    val isVideo: Boolean,
    val mimeType: String,
    val sourceSampleRate: Int,
    val sourceChannels: Int
)

/**
 * Decodes imported audio or video files (WAV directly via [WavAudioDecoder]; MP4/MKV/MOV/WEBM/
 * MP3/M4A/AAC/OGG/FLAC via Android MediaExtractor + MediaCodec) into 16 kHz mono float32 waveforms.
 */
object AndroidMediaAudioDecoder {
    private const val TARGET_SAMPLE_RATE = 16_000
    private val VIDEO_EXTENSIONS = listOf(".mp4", ".mkv", ".mov", ".webm", ".3gp", ".m4v", ".avi", ".ts")

    suspend fun decodeUri(context: Context, uri: Uri): FloatArray {
        return decodeUriWithMetrics(context, uri).samples
    }

    suspend fun decodeUriWithMetrics(context: Context, uri: Uri): DecodedMediaAudio = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val displayName = resolveDisplayName(context, uri)
        val lowerName = displayName.lowercase()
        val pathHint = uri.lastPathSegment.orEmpty().lowercase()
        val hintIsVideo = mime.startsWith("video/") ||
            VIDEO_EXTENSIONS.any { ext -> lowerName.endsWith(ext) || pathHint.endsWith(ext) }

        if (!hintIsVideo && (mime.contains("wav") || lowerName.endsWith(".wav") || pathHint.endsWith(".wav"))) {
            val wavResult = runCatching {
                context.contentResolver.openInputStream(uri)?.use { WavAudioDecoder.decodeStream(it) }
                    ?: error("無法開啟 WAV 檔案")
            }
            if (wavResult.isSuccess) {
                val samples = wavResult.getOrThrow()
                val elapsedMs = max(1L, (System.nanoTime() - startNs) / 1_000_000L)
                return@withContext DecodedMediaAudio(
                    samples = samples,
                    decodeLatencyMs = elapsedMs,
                    displayName = displayName,
                    isVideo = false,
                    mimeType = mime.ifBlank { "audio/wav" },
                    sourceSampleRate = TARGET_SAMPLE_RATE,
                    sourceChannels = 1
                )
            }
        }

        val codecResult = decodeWithMediaCodec(context, uri)
        val elapsedMs = max(1L, (System.nanoTime() - startNs) / 1_000_000L)
        DecodedMediaAudio(
            samples = codecResult.samples,
            decodeLatencyMs = elapsedMs,
            displayName = displayName,
            isVideo = hintIsVideo || codecResult.hasVideoTrack,
            mimeType = mime.ifBlank { codecResult.audioMime },
            sourceSampleRate = codecResult.srcSampleRate,
            sourceChannels = codecResult.srcChannels
        )
    }

    private data class CodecDecodeResult(
        val samples: FloatArray,
        val hasVideoTrack: Boolean,
        val audioMime: String,
        val srcSampleRate: Int,
        val srcChannels: Int
    )

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
        val segment = uri.lastPathSegment.orEmpty().substringAfterLast('/')
        return segment.ifBlank { "媒體檔案" }
    }

    private suspend fun decodeWithMediaCodec(context: Context, uri: Uri): CodecDecodeResult {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            var hasVideoTrack = false
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val trackMime = trackFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                if (trackMime.startsWith("video/")) {
                    hasVideoTrack = true
                }
                if (audioTrackIndex < 0 && trackMime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = trackFormat
                }
            }
            require(audioTrackIndex >= 0 && format != null) { "此檔案不包含音訊軌" }

            extractor.selectTrack(audioTrackIndex)
            val trackMime = format.getString(MediaFormat.KEY_MIME)!!
            var srcSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            codec = MediaCodec.createDecoderByType(trackMime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val pcmOut = ByteArrayOutputStream(256 * 1024)
            var inputDone = false
            var outputDone = false
            var idleRetries = 0
            val maxIdleRetries = 1_500
            val maxPcmBytes = 200 * 1024 * 1024 // ~200 MB safety cap against OOM

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx >= 0 -> {
                        idleRetries = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            if (pcmOut.size() + bufferInfo.size > maxPcmBytes) {
                                codec.releaseOutputBuffer(outIdx, false)
                                break
                            }
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        idleRetries = 0
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        idleRetries++
                        if (idleRetries >= maxIdleRetries) {
                            error("音訊解碼逾時，檔案格式可能已損毀")
                        }
                    }
                }
            }

            val bytes = pcmOut.toByteArray()
            val mono = decodePcmToMonoFloat(bytes, srcChannels.coerceAtLeast(1), pcmEncoding)
            val resampled = WavAudioDecoder.resampleLinear(mono, srcSampleRate, TARGET_SAMPLE_RATE)
            return CodecDecodeResult(
                samples = resampled,
                hasVideoTrack = hasVideoTrack,
                audioMime = trackMime,
                srcSampleRate = srcSampleRate,
                srcChannels = srcChannels
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun decodePcmToMonoFloat(
        bytes: ByteArray,
        channels: Int,
        pcmEncoding: Int
    ): FloatArray {
        val bb = java.nio.ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val totalFloats = bytes.size / 4
                val frames = totalFloats / channels
                FloatArray(frames) { f ->
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += bb.getFloat((f * channels + c) * 4)
                    }
                    (sum / channels).coerceIn(-1f, 1f)
                }
            }
            else -> {
                val totalShorts = bytes.size / 2
                val frames = totalShorts / channels
                FloatArray(frames) { f ->
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += bb.getShort((f * channels + c) * 2) / 32768.0f
                    }
                    (sum / channels).coerceIn(-1f, 1f)
                }
            }
        }
    }
}
