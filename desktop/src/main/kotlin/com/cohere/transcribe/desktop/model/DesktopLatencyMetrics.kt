package com.cohere.transcribe.desktop.model

import java.util.Locale

enum class InputMode(
    val id: String,
    val displayNameZh: String,
    val shortLabelZh: String
) {
    SYSTEM_AUDIO("system_audio", "即時全系統音訊", "全系統內錄"),
    MICROPHONE("microphone", "麥克風收音模式", "麥克風"),
    MEDIA_FILE("media_file", "影片／音檔模式", "影片／音檔");

    companion object {
        fun fromId(id: String): InputMode {
            return entries.firstOrNull { it.id == id } ?: SYSTEM_AUDIO
        }
    }
}

enum class LiveCaptureSource(
    val id: String,
    val displayNameZh: String,
    val shortLabelZh: String
) {
    SYSTEM_PLAYBACK("system_playback", "全系統音訊輸出（所有 App／耳機／喇叭）", "全系統"),
    MICROPHONE("microphone", "麥克風收音（通話／DRM／外放）", "麥克風");

    companion object {
        fun fromId(id: String): LiveCaptureSource {
            return entries.firstOrNull { it.id == id } ?: SYSTEM_PLAYBACK
        }
    }
}

fun InputMode.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    InputMode.SYSTEM_AUDIO -> com.cohere.transcribe.core.pickText(lang, "即時全系統音訊", "System Audio Live", "システム音声ライブ", "시스템 오디오 실시간", "实时全系统音频")
    InputMode.MICROPHONE -> com.cohere.transcribe.core.pickText(lang, "麥克風收音模式", "Microphone Mode", "マイク入力モード", "마이크 모드", "麦克风收音模式")
    InputMode.MEDIA_FILE -> com.cohere.transcribe.core.pickText(lang, "影片／音檔模式", "Media File Mode", "動画・音声ファイル", "미디어 파일 모드", "视频／音频模式")
}

fun InputMode.shortLabel(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    InputMode.SYSTEM_AUDIO -> com.cohere.transcribe.core.pickText(lang, "全系統內錄", "System Audio", "システム音声", "시스템 오디오", "全系统内录")
    InputMode.MICROPHONE -> com.cohere.transcribe.core.pickText(lang, "麥克風", "Microphone", "マイク", "마이크", "麦克风")
    InputMode.MEDIA_FILE -> com.cohere.transcribe.core.pickText(lang, "影片／音檔", "Media File", "メディア", "미디어", "视频／音频")
}

fun LiveCaptureSource.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    LiveCaptureSource.SYSTEM_PLAYBACK -> com.cohere.transcribe.core.pickText(lang, "全系統音訊輸出（所有 App／耳機／喇叭）", "System Audio Output (All Apps / Headphones / Speakers)", "システム音声出力（全アプリ・ヘッドホン等）", "시스템 오디오 출력 (모든 앱/스피커/이어폰)", "全系统音频输出（所有 App／耳机／扬声器）")
    LiveCaptureSource.MICROPHONE -> com.cohere.transcribe.core.pickText(lang, "麥克風收音（通話／DRM／外放）", "Microphone Input (Calls / DRM / External)", "マイク入力（通話・DRM保護音声等）", "마이크 입력 (통화/DRM/외부 음성)", "麦克风收音（通话／DRM／外放）")
}

fun LiveCaptureSource.shortLabel(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    LiveCaptureSource.SYSTEM_PLAYBACK -> com.cohere.transcribe.core.pickText(lang, "全系統", "System", "システム", "시스템", "全系统")
    LiveCaptureSource.MICROPHONE -> com.cohere.transcribe.core.pickText(lang, "麥克風", "Mic", "マイク", "마이크", "麦克风")
}

data class LatencyMeasurement(
    val inputMode: InputMode,
    val timestampMs: Long = System.currentTimeMillis(),
    val sourceLabel: String = "",
    val audioDurationSec: Double,
    val captureOrDecodeLatencyMs: Long,
    val featureLatencyMs: Long = 0L,
    val encoderLatencyMs: Long = 0L,
    val firstTokenLatencyMs: Long,
    val asrLatencyMs: Long,
    val translateLatencyMs: Long,
    val totalLatencyMs: Long,
    val rtf: Double,
    val chunkCount: Int = 1,
    val tokenCount: Int = 0
) {
    val processingSpeedX: Double
        get() = if (audioDurationSec > 0.0 && totalLatencyMs > 0L) {
            audioDurationSec / (totalLatencyMs / 1000.0)
        } else {
            0.0
        }
}

data class ModeLatencyStats(
    val mode: InputMode,
    val sampleCount: Int = 0,
    val latest: LatencyMeasurement? = null,
    private val totalLatencySumMs: Long = 0L,
    private val firstTokenLatencySumMs: Long = 0L,
    private val firstTokenCount: Int = 0,
    private val asrLatencySumMs: Long = 0L,
    private val translateLatencySumMs: Long = 0L,
    private val translateCount: Int = 0,
    private val decodeLatencySumMs: Long = 0L,
    private val rtfSum: Double = 0.0
) {
    val avgTotalLatencyMs: Long
        get() = if (sampleCount > 0) totalLatencySumMs / sampleCount else 0L

    val avgFirstTokenLatencyMs: Long
        get() = if (firstTokenCount > 0) firstTokenLatencySumMs / firstTokenCount else 0L

    val avgAsrLatencyMs: Long
        get() = if (sampleCount > 0) asrLatencySumMs / sampleCount else 0L

    val avgTranslateLatencyMs: Long
        get() = if (translateCount > 0) translateLatencySumMs / translateCount else 0L

    val avgDecodeLatencyMs: Long
        get() = if (sampleCount > 0) decodeLatencySumMs / sampleCount else 0L

    val avgRtf: Double
        get() = if (sampleCount > 0) rtfSum / sampleCount else 0.0

    fun record(measurement: LatencyMeasurement): ModeLatencyStats {
        require(measurement.inputMode == mode) {
            "Expected measurement mode $mode, got ${measurement.inputMode}"
        }
        val nextCount = sampleCount + 1
        val nextTtftCount = if (measurement.firstTokenLatencyMs > 0L) firstTokenCount + 1 else firstTokenCount
        val nextTtftSum = if (measurement.firstTokenLatencyMs > 0L) {
            firstTokenLatencySumMs + measurement.firstTokenLatencyMs
        } else {
            firstTokenLatencySumMs
        }
        val nextTranslateCount = if (measurement.translateLatencyMs > 0L) translateCount + 1 else translateCount
        val nextTranslateSum = if (measurement.translateLatencyMs > 0L) {
            translateLatencySumMs + measurement.translateLatencyMs
        } else {
            translateLatencySumMs
        }
        return ModeLatencyStats(
            mode = mode,
            sampleCount = nextCount,
            latest = measurement,
            totalLatencySumMs = totalLatencySumMs + measurement.totalLatencyMs,
            firstTokenLatencySumMs = nextTtftSum,
            firstTokenCount = nextTtftCount,
            asrLatencySumMs = asrLatencySumMs + measurement.asrLatencyMs,
            translateLatencySumMs = nextTranslateSum,
            translateCount = nextTranslateCount,
            decodeLatencySumMs = decodeLatencySumMs + measurement.captureOrDecodeLatencyMs,
            rtfSum = rtfSum + measurement.rtf
        )
    }

    fun reset(): ModeLatencyStats = ModeLatencyStats(mode = mode)
}

object LatencyFormatter {
    fun formatMs(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        return if (safe < 1_000L) "$safe ms" else String.format(Locale.US, "%.2f s", safe / 1000.0)
    }

    fun formatRtf(rtf: Double): String = String.format(Locale.US, "%.2f", rtf.coerceAtLeast(0.0))

    fun formatSpeedX(speedX: Double): String = String.format(Locale.US, "%.1fx", speedX.coerceAtLeast(0.0))

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1_073_741_824.0 -> String.format(Locale.US, "%.2f GB", b / 1_073_741_824.0)
            b >= 1_048_576.0 -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
            b >= 1_024.0 -> String.format(Locale.US, "%.0f KB", b / 1_024.0)
            else -> "$bytes B"
        }
    }
}
