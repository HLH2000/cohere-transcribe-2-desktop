package com.cohere.transcribe.translator.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.cohere.transcribe.core.LiveSpeechSegmenter
import com.cohere.transcribe.core.SegmenterEvent
import com.cohere.transcribe.core.SileroVadEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono PCM16 audio via AudioRecord for push-to-record and neural-VAD live modes.
 * Always releases native AudioRecord handles inside `finally`.
 */
class AudioRecorderManager {
    private val sampleRate = 16_000
    private val maxPushToRecordSamples = sampleRate * 600 // 10 minutes max safety cap
    private val stopRequested = AtomicBoolean(false)

    fun stop() {
        stopRequested.set(true)
    }

    @SuppressLint("MissingPermission")
    suspend fun recordSingleUtterance(
        onAmplitude: (Float) -> Unit,
        onDurationSec: (Double) -> Unit
    ): FloatArray = withContext(Dispatchers.IO) {
        stopRequested.set(false)
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate * 2 / 5)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBufBytes * 2
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            "麥克風初始化失敗，請確認錄音權限與裝置狀態"
        }

        val pcmBuffer = ShortArray(1_600) // 100 ms chunks
        val byteChunk = ByteArray(pcmBuffer.size * 2)
        val byteBuf = ByteBuffer.wrap(byteChunk).order(ByteOrder.LITTLE_ENDIAN)
        val collected = ByteArrayOutputStream(sampleRate * 2 * 10)
        var totalSamples = 0
        var consecutiveErrors = 0

        try {
            recorder.startRecording()
            while (currentCoroutineContext().isActive && !stopRequested.get() && totalSamples < maxPushToRecordSamples) {
                val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                if (read < 0) {
                    consecutiveErrors++
                    if (consecutiveErrors >= 10) {
                        error("麥克風讀取失敗 (error=$read)")
                    }
                    continue
                }
                if (read == 0) continue
                consecutiveErrors = 0

                var sumSq = 0.0
                byteBuf.clear()
                for (i in 0 until read) {
                    val sample = pcmBuffer[i]
                    val v = sample / 32768.0f
                    sumSq += v.toDouble() * v.toDouble()
                    byteBuf.putShort(sample)
                }
                val rms = sqrt(sumSq / read).toFloat()
                onAmplitude((rms * 6.0f).coerceIn(0f, 1f))
                collected.write(byteChunk, 0, read * 2)

                totalSamples += read
                onDurationSec(totalSamples.toDouble() / sampleRate)
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            onAmplitude(0f)
        }

        val rawBytes = collected.toByteArray()
        val shortBuf = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val sampleCount = shortBuf.remaining()
        FloatArray(sampleCount) { i -> shortBuf.get(i) / 32768.0f }
    }

    /**
     * Continuously reads 512-sample (32 ms) frames into [segmenter] (Silero VAD v5 or adaptive fallback)
     * and emits both live interim previews and committed speech segments.
     */
    @SuppressLint("MissingPermission")
    suspend fun recordContinuousWithSegmenter(
        segmenter: LiveSpeechSegmenter,
        onAmplitude: (Float) -> Unit,
        onVadState: (prob: Float, speaking: Boolean) -> Unit,
        onSegmenterEvent: (SegmenterEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        stopRequested.set(false)
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SileroVadEngine.FRAME_SAMPLES * 4)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBufBytes * 2
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            "麥克風初始化失敗，請確認錄音權限"
        }

        val pcmBuffer = ShortArray(SileroVadEngine.FRAME_SAMPLES) // 32 ms frames
        val floatFrame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
        var consecutiveErrors = 0
        var lastUiPushNs = 0L

        try {
            recorder.startRecording()
            while (currentCoroutineContext().isActive && !stopRequested.get()) {
                val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                if (read < 0) {
                    consecutiveErrors++
                    if (consecutiveErrors >= 15) {
                        error("麥克風讀取失敗 (error=$read)")
                    }
                    continue
                }
                if (read == 0) continue
                consecutiveErrors = 0

                var sumSq = 0.0
                for (i in 0 until read) {
                    val v = pcmBuffer[i] / 32768.0f
                    floatFrame[i] = v
                    sumSq += v.toDouble() * v.toDouble()
                }
                val rms = sqrt(sumSq / read).toFloat()
                val events = segmenter.processSamples(floatFrame, read)
                for (ev in events) {
                    onSegmenterEvent(ev)
                }

                val nowNs = System.nanoTime()
                if (nowNs - lastUiPushNs >= 64_000_000L) {
                    lastUiPushNs = nowNs
                    onAmplitude((rms * 6.0f).coerceIn(0f, 1f))
                    onVadState(segmenter.lastSpeechProb, segmenter.isSpeaking)
                }
            }
            segmenter.flush()?.let { onSegmenterEvent(it) }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            onAmplitude(0f)
            onVadState(0f, false)
        }
    }
}
