package com.cohere.transcribe.desktop.data

import com.cohere.transcribe.core.SubtitleExportFormat
import com.cohere.transcribe.core.SubtitleExporter
import com.cohere.transcribe.core.SubtitleTrackMode
import com.cohere.transcribe.core.TimedTranscriptSegment
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class DesktopHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val sourceLangCode: String,
    val targetLangCode: String,
    val transcriptText: String,
    val translatedText: String,
    val audioDurationSec: Double,
    val inferenceTimeMs: Long,
    val rtf: Double,
    val backendLabel: String = "",
    val inputModeId: String = "system_audio",
    val sourceLabel: String = "",
    val decodeLatencyMs: Long = 0L,
    val firstTokenLatencyMs: Long = 0L,
    val translateLatencyMs: Long = 0L,
    val totalLatencyMs: Long = 0L
)

class DesktopHistoryRepository(
    private val file: File = File(DesktopPlatform.appDataDir, "history.json")
) {
    fun loadAll(): List<DesktopHistoryItem> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        DesktopHistoryItem(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            timestampMs = o.optLong("timestampMs", System.currentTimeMillis()),
                            sourceLangCode = o.optString("sourceLangCode", "auto"),
                            targetLangCode = o.optString("targetLangCode", "zh-TW"),
                            transcriptText = o.optString("transcriptText", ""),
                            translatedText = o.optString("translatedText", ""),
                            audioDurationSec = o.optDouble("audioDurationSec", 0.0),
                            inferenceTimeMs = o.optLong("inferenceTimeMs", 0L),
                            rtf = o.optDouble("rtf", 0.0),
                            backendLabel = o.optString("backendLabel", ""),
                            inputModeId = o.optString("inputModeId", "system_audio"),
                            sourceLabel = o.optString("sourceLabel", ""),
                            decodeLatencyMs = o.optLong("decodeLatencyMs", 0L),
                            firstTokenLatencyMs = o.optLong("firstTokenLatencyMs", 0L),
                            translateLatencyMs = o.optLong("translateLatencyMs", 0L),
                            totalLatencyMs = o.optLong("totalLatencyMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveAll(items: List<DesktopHistoryItem>) {
        val trimmed = items.take(MAX_ITEMS)
        val arr = JSONArray()
        for (item in trimmed) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("timestampMs", item.timestampMs)
                    .put("sourceLangCode", item.sourceLangCode)
                    .put("targetLangCode", item.targetLangCode)
                    .put("transcriptText", item.transcriptText)
                    .put("translatedText", item.translatedText)
                    .put("audioDurationSec", item.audioDurationSec)
                    .put("inferenceTimeMs", item.inferenceTimeMs)
                    .put("rtf", item.rtf)
                    .put("backendLabel", item.backendLabel)
                    .put("inputModeId", item.inputModeId)
                    .put("sourceLabel", item.sourceLabel)
                    .put("decodeLatencyMs", item.decodeLatencyMs)
                    .put("firstTokenLatencyMs", item.firstTokenLatencyMs)
                    .put("translateLatencyMs", item.translateLatencyMs)
                    .put("totalLatencyMs", item.totalLatencyMs)
            )
        }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(arr.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_ITEMS = 500

        /**
         * Exports history entries chronologically into valid UTF-8 bilingual SRT subtitles.
         */
        fun exportToSrt(items: List<DesktopHistoryItem>, includeOriginal: Boolean = true): String {
            val ordered = items.sortedBy { it.timestampMs }
            if (ordered.isEmpty()) return ""
            val sb = StringBuilder()
            var cursorMs = 0L
            ordered.forEachIndexed { index, item ->
                val durMs = (item.audioDurationSec * 1000.0).toLong().coerceAtLeast(1_500L)
                val startMs = cursorMs
                val endMs = startMs + durMs
                cursorMs = endMs + 150L
                sb.append(index + 1).append('\n')
                sb.append(formatSrtTime(startMs)).append(" --> ").append(formatSrtTime(endMs)).append('\n')
                if (includeOriginal && item.transcriptText.isNotBlank()) {
                    sb.append(item.transcriptText.trim()).append('\n')
                }
                if (item.translatedText.isNotBlank() && item.translatedText.trim() != item.transcriptText.trim()) {
                    sb.append(item.translatedText.trim()).append('\n')
                } else if (!includeOriginal) {
                    sb.append(item.transcriptText.trim()).append('\n')
                }
                sb.append('\n')
            }
            return sb.toString()
        }

        /**
         * Exports history entries chronologically into readable UTF-8 bilingual plain text.
         */
        fun exportToTxt(items: List<DesktopHistoryItem>): String {
            val ordered = items.sortedBy { it.timestampMs }
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            return ordered.joinToString("\n\n") { item ->
                val ts = sdf.format(Date(item.timestampMs))
                buildString {
                    append('[').append(ts).append("] (")
                    append(item.sourceLangCode).append(" → ").append(item.targetLangCode).append(")\n")
                    if (item.transcriptText.isNotBlank()) {
                        append(item.transcriptText.trim()).append('\n')
                    }
                    if (item.translatedText.isNotBlank() && item.translatedText.trim() != item.transcriptText.trim()) {
                        append(item.translatedText.trim())
                    }
                }.trimEnd()
            }
        }

        /**
         * Exports history entries chronologically into any supported SubtitleExportFormat and track mode.
         */
        fun exportWithFormat(
            items: List<DesktopHistoryItem>,
            format: SubtitleExportFormat,
            trackMode: SubtitleTrackMode = SubtitleTrackMode.BILINGUAL
        ): String {
            val ordered = items.sortedBy { it.timestampMs }
            if (ordered.isEmpty()) return ""
            var cursorMs = 0L
            val segments = ordered.mapIndexed { index, item ->
                val durMs = (item.audioDurationSec * 1000.0).toLong().coerceAtLeast(1_500L)
                val startMs = cursorMs
                val endMs = startMs + durMs
                cursorMs = endMs + 150L
                TimedTranscriptSegment(
                    index = index + 1,
                    startMs = startMs,
                    endMs = endMs,
                    originalText = item.transcriptText,
                    translatedText = item.translatedText
                )
            }
            return SubtitleExporter.export(segments, format, trackMode)
        }

        private fun formatSrtTime(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            val hours = safe / 3_600_000L
            val minutes = (safe % 3_600_000L) / 60_000L
            val seconds = (safe % 60_000L) / 1_000L
            val millis = safe % 1_000L
            return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
        }
    }
}
