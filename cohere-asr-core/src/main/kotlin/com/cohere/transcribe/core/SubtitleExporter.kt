package com.cohere.transcribe.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Supported export formats for timed media transcripts and history exports.
 */
enum class SubtitleExportFormat(
    val id: String,
    val extension: String,
    val mimeType: String
) {
    SRT("srt", "srt", "application/x-subrip"),
    VTT("vtt", "vtt", "text/vtt"),
    ASS("ass", "ass", "text/x-ssa"),
    TXT("txt", "txt", "text/plain"),
    TXT_TIMESTAMPS("txt_ts", "txt", "text/plain"),
    LRC("lrc", "lrc", "text/plain"),
    JSON("json", "json", "application/json");

    fun displayName(lang: ResolvedUiLanguage): String = when (this) {
        SRT -> "SRT"
        VTT -> "WebVTT (.vtt)"
        ASS -> pickText(lang, "ASS 雙語字幕", "ASS Bilingual", "ASS 2言語", "ASS 이중자막", "ASS 双语字幕")
        TXT -> pickText(lang, "TXT 純文字", "Plain TXT", "TXT テキスト", "TXT 일반", "TXT 纯文字")
        TXT_TIMESTAMPS -> pickText(lang, "TXT 含時間軸", "TXT + Timestamps", "TXT 時間付", "TXT 타임스탬프", "TXT 含时间轴")
        LRC -> "LRC (.lrc)"
        JSON -> "JSON (.json)"
    }

    companion object {
        fun fromId(id: String?): SubtitleExportFormat {
            if (id.isNullOrBlank()) return SRT
            return entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) } ?: SRT
        }
    }
}

/**
 * Track selection for exported subtitles.
 */
enum class SubtitleTrackMode(val id: String) {
    BILINGUAL("bilingual"),
    TRANSLATED_ONLY("translated"),
    ORIGINAL_ONLY("original");

    fun displayName(lang: ResolvedUiLanguage): String = when (this) {
        BILINGUAL -> pickText(lang, "雙語", "Bilingual", "2言語", "이중 언어", "双语")
        TRANSLATED_ONLY -> pickText(lang, "僅譯文", "Translated", "訳文のみ", "번역만", "仅译文")
        ORIGINAL_ONLY -> pickText(lang, "僅原文", "Original", "原文のみ", "원문만", "仅原文")
    }

    companion object {
        fun fromId(id: String?): SubtitleTrackMode {
            if (id.isNullOrBlank()) return BILINGUAL
            return entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) } ?: BILINGUAL
        }
    }
}

data class TimedTranscriptSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String = ""
)

data class TimedAudioSlice(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val samples: FloatArray
)

/**
 * Cross-platform timed subtitle exporter and VAD-guided audio slicer for video/audio files.
 */
object SubtitleExporter {

    fun export(
        segments: List<TimedTranscriptSegment>,
        format: SubtitleExportFormat,
        trackMode: SubtitleTrackMode = SubtitleTrackMode.BILINGUAL,
        title: String = "Cohere Transcribe 2.0"
    ): String {
        val cleaned = segments
            .mapIndexedNotNull { i, seg ->
                val orig = seg.originalText.trim()
                val trans = seg.translatedText.trim()
                if (orig.isEmpty() && trans.isEmpty()) null
                else {
                    val s = seg.startMs.coerceAtLeast(0L)
                    val e = max(s + 200L, seg.endMs)
                    TimedTranscriptSegment(
                        index = i + 1,
                        startMs = s,
                        endMs = e,
                        originalText = orig,
                        translatedText = trans
                    )
                }
            }
        if (cleaned.isEmpty()) return ""

        return when (format) {
            SubtitleExportFormat.SRT -> exportSrt(cleaned, trackMode)
            SubtitleExportFormat.VTT -> exportVtt(cleaned, trackMode)
            SubtitleExportFormat.ASS -> exportAss(cleaned, trackMode, title)
            SubtitleExportFormat.TXT -> exportPlainTxt(cleaned, trackMode)
            SubtitleExportFormat.TXT_TIMESTAMPS -> exportTimestampedTxt(cleaned, trackMode)
            SubtitleExportFormat.LRC -> exportLrc(cleaned, trackMode)
            SubtitleExportFormat.JSON -> exportJson(cleaned, trackMode, title)
        }
    }

    private fun pickPrimaryAndSecondary(
        seg: TimedTranscriptSegment,
        trackMode: SubtitleTrackMode
    ): Pair<String, String> {
        val orig = seg.originalText.trim()
        val trans = seg.translatedText.trim()
        return when (trackMode) {
            SubtitleTrackMode.ORIGINAL_ONLY -> orig.ifEmpty { trans } to ""
            SubtitleTrackMode.TRANSLATED_ONLY -> trans.ifEmpty { orig } to ""
            SubtitleTrackMode.BILINGUAL -> {
                if (trans.isNotEmpty() && orig.isNotEmpty() && trans != orig) {
                    trans to orig
                } else {
                    trans.ifEmpty { orig } to ""
                }
            }
        }
    }

    private fun exportSrt(segments: List<TimedTranscriptSegment>, trackMode: SubtitleTrackMode): String {
        val sb = StringBuilder()
        segments.forEachIndexed { idx, seg ->
            val (primary, secondary) = pickPrimaryAndSecondary(seg, trackMode)
            sb.append(idx + 1).append('\n')
            sb.append(formatSrtTime(seg.startMs)).append(" --> ").append(formatSrtTime(seg.endMs)).append('\n')
            sb.append(primary).append('\n')
            if (secondary.isNotEmpty()) sb.append(secondary).append('\n')
            sb.append('\n')
        }
        return sb.toString().trimEnd() + "\n"
    }

    private fun exportVtt(segments: List<TimedTranscriptSegment>, trackMode: SubtitleTrackMode): String {
        val sb = StringBuilder("WEBVTT\n\n")
        segments.forEach { seg ->
            val (primary, secondary) = pickPrimaryAndSecondary(seg, trackMode)
            sb.append(formatVttTime(seg.startMs)).append(" --> ").append(formatVttTime(seg.endMs)).append('\n')
            sb.append(primary).append('\n')
            if (secondary.isNotEmpty()) sb.append(secondary).append('\n')
            sb.append('\n')
        }
        return sb.toString().trimEnd() + "\n"
    }

    private fun exportAss(
        segments: List<TimedTranscriptSegment>,
        trackMode: SubtitleTrackMode,
        title: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("[Script Info]")
        sb.appendLine("Title: ${title.replace('\n', ' ').trim()}")
        sb.appendLine("ScriptType: v4.00+")
        sb.appendLine("WrapStyle: 0")
        sb.appendLine("ScaledBorderAndShadow: yes")
        sb.appendLine("PlayResX: 1920")
        sb.appendLine("PlayResY: 1080")
        sb.appendLine()
        sb.appendLine("[V4+ Styles]")
        sb.appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
        sb.appendLine("Style: Primary,Noto Sans CJK TC,54,&H00FFFFFF,&H0000FFFF,&H00101828,&H80000000,0,0,0,0,100,100,0,0,1,2.6,1.2,2,60,60,52,1")
        sb.appendLine("Style: Secondary,Noto Sans CJK TC,38,&H00CBD5E1,&H0000FFFF,&H00101828,&H80000000,0,0,0,0,100,100,0,0,1,2.0,1.0,2,60,60,24,1")
        sb.appendLine()
        sb.appendLine("[Events]")
        sb.appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
        segments.forEach { seg ->
            val (primary, secondary) = pickPrimaryAndSecondary(seg, trackMode)
            val start = formatAssTime(seg.startMs)
            val end = formatAssTime(seg.endMs)
            val escPrimary = escapeAssText(primary)
            if (secondary.isNotEmpty()) {
                val escSecondary = escapeAssText(secondary)
                sb.appendLine("Dialogue: 0,$start,$end,Primary,,0,0,0,,$escPrimary\\N{\\rSecondary}$escSecondary")
            } else {
                sb.appendLine("Dialogue: 0,$start,$end,Primary,,0,0,0,,$escPrimary")
            }
        }
        return sb.toString()
    }

    private fun exportPlainTxt(segments: List<TimedTranscriptSegment>, trackMode: SubtitleTrackMode): String {
        return segments.joinToString("\n") { seg ->
            val (primary, secondary) = pickPrimaryAndSecondary(seg, trackMode)
            if (secondary.isNotEmpty()) "$primary\n$secondary" else primary
        }.trimEnd() + "\n"
    }

    private fun exportTimestampedTxt(segments: List<TimedTranscriptSegment>, trackMode: SubtitleTrackMode): String {
        return segments.joinToString("\n") { seg ->
            val (primary, secondary) = pickPrimaryAndSecondary(seg, trackMode)
            val stamp = "[${formatCompactTime(seg.startMs)} - ${formatCompactTime(seg.endMs)}]"
            if (secondary.isNotEmpty()) "$stamp $primary\n$secondary" else "$stamp $primary"
        }.trimEnd() + "\n"
    }

    private fun exportLrc(segments: List<TimedTranscriptSegment>, trackMode: SubtitleTrackMode): String {
        return segments.joinToString("\n") { seg ->
            val (primary, secondary) = pickPrimaryAndSecondary(seg, trackMode)
            val tag = "[${formatLrcTime(seg.startMs)}]"
            val line = if (secondary.isNotEmpty()) "$primary | $secondary" else primary
            "$tag${line.replace('\n', ' ')}"
        }.trimEnd() + "\n"
    }

    private fun exportJson(
        segments: List<TimedTranscriptSegment>,
        trackMode: SubtitleTrackMode,
        title: String
    ): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"title\": ").append(jsonQuote(title)).append(",\n")
        sb.append("  \"trackMode\": ").append(jsonQuote(trackMode.id)).append(",\n")
        sb.append("  \"segments\": [\n")
        segments.forEachIndexed { idx, seg ->
            val (primary, secondary) = pickPrimaryAndSecondary(seg, trackMode)
            val origField = when (trackMode) {
                SubtitleTrackMode.TRANSLATED_ONLY -> ""
                SubtitleTrackMode.ORIGINAL_ONLY -> seg.originalText.ifEmpty { seg.translatedText }
                SubtitleTrackMode.BILINGUAL -> seg.originalText
            }
            val transField = when (trackMode) {
                SubtitleTrackMode.ORIGINAL_ONLY -> ""
                SubtitleTrackMode.TRANSLATED_ONLY -> seg.translatedText.ifEmpty { seg.originalText }
                SubtitleTrackMode.BILINGUAL -> seg.translatedText
            }
            sb.append("    {\n")
            sb.append("      \"index\": ").append(idx + 1).append(",\n")
            sb.append("      \"startMs\": ").append(seg.startMs).append(",\n")
            sb.append("      \"endMs\": ").append(seg.endMs).append(",\n")
            sb.append("      \"text\": ").append(jsonQuote(primary)).append(",\n")
            sb.append("      \"secondaryText\": ").append(jsonQuote(secondary)).append(",\n")
            sb.append("      \"original\": ").append(jsonQuote(origField)).append(",\n")
            sb.append("      \"translated\": ").append(jsonQuote(transField)).append('\n')
            sb.append("    }")
            if (idx < segments.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ]\n}\n")
        return sb.toString()
    }

    /**
     * Slices 16 kHz mono audio into timestamped utterances using Silero VAD (or adaptive energy VAD fallback).
     * Guarantees accurate frame-aligned `startMs` / `endMs` and falls back to fixed timed windows if VAD finds
     * zero speech segments on noisy/music clips.
     */
    fun sliceAudioByVad(
        samples: FloatArray,
        sampleRate: Int = 16_000,
        speechProbProvider: ((FloatArray) -> Float)? = null,
        maxSegmentMs: Long = 10_000L,
        minSegmentMs: Long = 900L,
        pauseHangoverMs: Long = 420L,
        chantMode: Boolean = false
    ): List<TimedAudioSlice> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val frameSize = 512
        val totalMs = ((samples.size.toLong() * 1000L) / sampleRate).coerceAtLeast(1L)
        val numFrames = samples.size / frameSize
        if (numFrames <= 0) {
            return listOf(TimedAudioSlice(1, 0L, totalMs, samples))
        }

        val fallback = EnergyVadDetector(sampleRate = sampleRate)
        val provider = speechProbProvider ?: { f -> fallback.adaptiveSpeechProbability(f) }
        val probs = FloatArray(numFrames)
        val rmsVals = FloatArray(numFrames)
        val scratch = FloatArray(frameSize)
        for (i in 0 until numFrames) {
            val off = i * frameSize
            System.arraycopy(samples, off, scratch, 0, frameSize)
            probs[i] = runCatching { provider(scratch) }.getOrDefault(0f).coerceIn(0f, 1f)
            rmsVals[i] = EnergyVadDetector.computeRms(scratch, frameSize)
        }

        val frameMs = (frameSize * 1000.0) / sampleRate
        val startThresh = if (chantMode) 0.42f else 0.44f
        val endThresh = if (chantMode) 0.25f else 0.28f
        val effectiveHangoverMs = if (chantMode) max(pauseHangoverMs, 850L) else pauseHangoverMs
        val effectiveMaxMs = if (chantMode) min(maxSegmentMs, 8_000L) else maxSegmentMs
        val preRollFrames = max(1, (160.0 / frameMs).toInt())
        val hangoverFrames = max(2, (effectiveHangoverMs / frameMs).toInt())
        val minFrames = max(4, (minSegmentMs / frameMs).toInt())
        val maxFrames = max(minFrames + 4, (effectiveMaxMs / frameMs).toInt())
        val searchTailFrames = max(4, (1_500.0 / frameMs).toInt())

        val slices = ArrayList<TimedAudioSlice>()
        var inSpeech = false
        var speechStart = 0
        var silenceRun = 0
        var consecutiveStart = 0

        fun emitSlice(fromFrame: Int, toFrameExclusive: Int) {
            val sFrame = fromFrame.coerceIn(0, numFrames - 1)
            val eFrame = toFrameExclusive.coerceIn(sFrame + 1, numFrames)
            val sSample = sFrame * frameSize
            val eSample = min(samples.size, eFrame * frameSize)
            if (eSample - sSample < sampleRate / 5) return
            val sMs = (sSample.toLong() * 1000L) / sampleRate
            val eMs = max(sMs + 200L, (eSample.toLong() * 1000L) / sampleRate)
            slices.add(
                TimedAudioSlice(
                    index = slices.size + 1,
                    startMs = sMs,
                    endMs = eMs,
                    samples = samples.copyOfRange(sSample, eSample)
                )
            )
        }

        var i = 0
        while (i < numFrames) {
            val p = probs[i]
            if (!inSpeech) {
                if (p >= startThresh) {
                    consecutiveStart++
                    if (consecutiveStart >= 2) {
                        inSpeech = true
                        speechStart = (i - consecutiveStart + 1 - preRollFrames).coerceAtLeast(0)
                        silenceRun = 0
                        consecutiveStart = 0
                    }
                } else {
                    consecutiveStart = 0
                }
            } else {
                if (p >= endThresh) {
                    silenceRun = 0
                } else {
                    silenceRun++
                }
                val segFrames = i - speechStart + 1
                if (silenceRun >= hangoverFrames) {
                    val endExcl = (i - (silenceRun - 3).coerceAtLeast(0) + 1).coerceAtLeast(speechStart + 1)
                    if (endExcl - speechStart >= minFrames) {
                        emitSlice(speechStart, endExcl)
                    }
                    inSpeech = false
                    silenceRun = 0
                } else if (segFrames >= maxFrames) {
                    val searchStart = (i - searchTailFrames).coerceAtLeast(speechStart + minFrames)
                    var maxRms = 0.02f
                    for (k in searchStart..i) {
                        if (rmsVals[k] > maxRms) maxRms = rmsVals[k]
                    }
                    var bestIdx = i
                    var bestScore = Float.POSITIVE_INFINITY
                    for (k in searchStart..i) {
                        val score = probs[k] + 0.30f * (rmsVals[k] / maxRms).coerceIn(0f, 1f)
                        if (score < bestScore) {
                            bestScore = score
                            bestIdx = k
                        }
                    }
                    emitSlice(speechStart, bestIdx + 1)
                    speechStart = bestIdx + 1
                    silenceRun = 0
                }
            }
            i++
        }
        if (inSpeech && numFrames - speechStart >= max(4, minFrames / 2)) {
            emitSlice(speechStart, numFrames)
        }

        if (slices.isNotEmpty()) {
            // Merge tiny adjacent remnants if both are short and gap is small
            val merged = ArrayList<TimedAudioSlice>(slices.size)
            for (s in slices) {
                if (merged.isNotEmpty()) {
                    val prev = merged.last()
                    val prevDur = prev.endMs - prev.startMs
                    val curDur = s.endMs - s.startMs
                    val gap = s.startMs - prev.endMs
                    if ((prevDur < 900L || curDur < 700L) && gap <= 600L && (s.endMs - prev.startMs) <= maxSegmentMs) {
                        val pStart = ((prev.startMs * sampleRate) / 1000L).toInt().coerceIn(0, samples.size)
                        val cEnd = ((s.endMs * sampleRate) / 1000L).toInt().coerceIn(pStart, samples.size)
                        merged[merged.lastIndex] = TimedAudioSlice(
                            index = prev.index,
                            startMs = prev.startMs,
                            endMs = s.endMs,
                            samples = samples.copyOfRange(pStart, cEnd)
                        )
                        continue
                    }
                }
                merged.add(s.copy(index = merged.size + 1))
            }
            return merged
        }

        // Fallback: fixed timed chunks so export always has usable timestamps
        val fallbackSlices = ArrayList<TimedAudioSlice>()
        val chunkSamples = max(sampleRate, ((maxSegmentMs * sampleRate) / 1000L).toInt())
        var off = 0
        while (off < samples.size) {
            val end = min(samples.size, off + chunkSamples)
            val sMs = (off.toLong() * 1000L) / sampleRate
            val eMs = max(sMs + 200L, (end.toLong() * 1000L) / sampleRate)
            fallbackSlices.add(
                TimedAudioSlice(
                    index = fallbackSlices.size + 1,
                    startMs = sMs,
                    endMs = eMs,
                    samples = samples.copyOfRange(off, end)
                )
            )
            off = end
        }
        return fallbackSlices
    }

    fun formatSrtTime(ms: Long): String {
        val clamped = max(0L, ms)
        val h = clamped / 3_600_000L
        val m = (clamped % 3_600_000L) / 60_000L
        val s = (clamped % 60_000L) / 1_000L
        val milli = clamped % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli)
    }

    fun formatVttTime(ms: Long): String {
        val clamped = max(0L, ms)
        val h = clamped / 3_600_000L
        val m = (clamped % 3_600_000L) / 60_000L
        val s = (clamped % 60_000L) / 1_000L
        val milli = clamped % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, milli)
    }

    fun formatAssTime(ms: Long): String {
        val clamped = max(0L, ms)
        val h = clamped / 3_600_000L
        val m = (clamped % 3_600_000L) / 60_000L
        val s = (clamped % 60_000L) / 1_000L
        val cs = (clamped % 1_000L) / 10L
        return String.format(Locale.US, "%d:%02d:%02d.%02d", h, m, s, cs)
    }

    fun formatCompactTime(ms: Long): String {
        val clamped = max(0L, ms)
        val totalSec = clamped / 1_000L
        val h = totalSec / 3_600L
        val m = (totalSec % 3_600L) / 60L
        val s = totalSec % 60L
        val tenths = (clamped % 1_000L) / 100L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d.%d", h, m, s, tenths)
        } else {
            String.format(Locale.US, "%02d:%02d.%d", m, s, tenths)
        }
    }

    fun formatLrcTime(ms: Long): String {
        val clamped = max(0L, ms)
        val m = clamped / 60_000L
        val s = (clamped % 60_000L) / 1_000L
        val cs = (clamped % 1_000L) / 10L
        return String.format(Locale.US, "%02d:%02d.%02d", m, s, cs)
    }

    private fun escapeAssText(raw: String): String {
        return raw
            .replace("\r\n", "\\N")
            .replace("\n", "\\N")
            .replace("\r", "\\N")
            .replace("{", "(")
            .replace("}", ")")
    }

    /**
     * Ensures the target filename ends with the format's canonical extension (case-insensitive).
     */
    fun ensureExtension(fileName: String, format: SubtitleExportFormat): String {
        val trimmed = fileName.trim().ifEmpty { "cohere-subtitles" }
        val ext = ".${format.extension}"
        return if (trimmed.lowercase(Locale.ROOT).endsWith(ext.lowercase(Locale.ROOT))) {
            trimmed
        } else {
            "$trimmed$ext"
        }
    }

    /**
     * Encodes subtitle text for file output. Prepends a UTF-8 BOM for `.txt` formats so
     * Windows Notepad opens Traditional Chinese / Japanese / Korean text without mojibake.
     */
    fun encodeForFile(content: String, format: SubtitleExportFormat): ByteArray {
        val needsBom = format == SubtitleExportFormat.TXT || format == SubtitleExportFormat.TXT_TIMESTAMPS
        val payload = if (needsBom && !content.startsWith("\uFEFF")) "\uFEFF$content" else content
        return payload.toByteArray(Charsets.UTF_8)
    }

    private fun jsonQuote(raw: String): String {
        val sb = StringBuilder(raw.length + 2)
        sb.append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", abs(ch.code)))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
