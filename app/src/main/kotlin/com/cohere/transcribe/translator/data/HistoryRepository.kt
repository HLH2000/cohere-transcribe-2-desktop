package com.cohere.transcribe.translator.data

import android.content.Context
import com.cohere.transcribe.core.SubtitleExportFormat
import com.cohere.transcribe.core.SubtitleExporter
import com.cohere.transcribe.core.SubtitleTrackMode
import com.cohere.transcribe.core.TimedTranscriptSegment
import com.cohere.transcribe.translator.model.InputMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class HistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val sourceLangCode: String,
    val targetLangCode: String,
    val transcriptText: String,
    val translatedText: String,
    val audioDurationSec: Double,
    val inferenceTimeMs: Long,
    val rtf: Double,
    val backendLabel: String,
    val inputModeId: String = InputMode.MICROPHONE.id,
    val sourceLabel: String = "",
    val decodeLatencyMs: Long = 0L,
    val firstTokenLatencyMs: Long = 0L,
    val translateLatencyMs: Long = 0L,
    val totalLatencyMs: Long = inferenceTimeMs
)

/**
 * Atomic JSON file persistence for transcription & translation history.
 */
class HistoryRepository(context: Context) {
    private val file = File(context.filesDir, "history.json")
    private val lock = Any()

    suspend fun loadAll(): List<HistoryItem> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (!file.isFile) return@synchronized emptyList()
            runCatching {
                val arr = JSONArray(file.readText(Charsets.UTF_8))
                val out = ArrayList<HistoryItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val inferenceMs = obj.optLong("inferenceTimeMs", 0L)
                    out.add(
                        HistoryItem(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            timestampMs = obj.optLong("timestampMs", 0L),
                            sourceLangCode = obj.optString("sourceLangCode", "auto"),
                            targetLangCode = obj.optString("targetLangCode", "zh-TW"),
                            transcriptText = obj.optString("transcriptText", ""),
                            translatedText = obj.optString("translatedText", ""),
                            audioDurationSec = obj.optDouble("audioDurationSec", 0.0),
                            inferenceTimeMs = inferenceMs,
                            rtf = obj.optDouble("rtf", 0.0),
                            backendLabel = obj.optString("backendLabel", ""),
                            inputModeId = obj.optString("inputModeId", InputMode.MICROPHONE.id),
                            sourceLabel = obj.optString("sourceLabel", ""),
                            decodeLatencyMs = obj.optLong("decodeLatencyMs", 0L),
                            firstTokenLatencyMs = obj.optLong("firstTokenLatencyMs", 0L),
                            translateLatencyMs = obj.optLong("translateLatencyMs", 0L),
                            totalLatencyMs = obj.optLong("totalLatencyMs", inferenceMs)
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
        }
    }

    suspend fun saveAll(items: List<HistoryItem>) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val arr = JSONArray()
            items.take(MAX_HISTORY_ITEMS).forEach { item ->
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
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(arr.toString(2), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(arr.toString(2), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_HISTORY_ITEMS = 200

        fun exportToSrt(items: List<HistoryItem>, includeOriginal: Boolean = true): String {
            if (items.isEmpty()) return ""
            val chronological = items.sortedBy { it.timestampMs }
            val sb = StringBuilder()
            var cursorMs = 0L
            chronological.forEachIndexed { index, item ->
                val durMs = ((item.audioDurationSec * 1000.0).toLong()).coerceIn(1_200L, 12_000L)
                val startMs = cursorMs
                val endMs = cursorMs + durMs
                cursorMs = endMs + 100L
                sb.appendLine(index + 1)
                sb.appendLine("${formatSrtTime(startMs)} --> ${formatSrtTime(endMs)}")
                if (includeOriginal && item.transcriptText.isNotBlank() && item.transcriptText != item.translatedText) {
                    sb.appendLine(item.transcriptText.trim())
                }
                if (item.translatedText.isNotBlank()) {
                    sb.appendLine(item.translatedText.trim())
                } else if (!includeOriginal) {
                    sb.appendLine(item.transcriptText.trim())
                }
                sb.appendLine()
            }
            return sb.toString().trimEnd()
        }

        fun exportWithFormat(
            items: List<HistoryItem>,
            format: SubtitleExportFormat,
            trackMode: SubtitleTrackMode = SubtitleTrackMode.BILINGUAL
        ): String {
            if (items.isEmpty()) return ""
            val chronological = items.sortedBy { it.timestampMs }
            var cursorMs = 0L
            val segments = chronological.mapIndexed { index, item ->
                val durMs = ((item.audioDurationSec * 1000.0).toLong()).coerceIn(1_200L, 12_000L)
                val startMs = cursorMs
                val endMs = cursorMs + durMs
                cursorMs = endMs + 100L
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

        private fun formatSrtTime(totalMs: Long): String {
            val clamped = totalMs.coerceAtLeast(0L)
            val hours = clamped / 3_600_000L
            val minutes = (clamped % 3_600_000L) / 60_000L
            val seconds = (clamped % 60_000L) / 1_000L
            val millis = clamped % 1_000L
            return String.format(java.util.Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
        }
    }
}
