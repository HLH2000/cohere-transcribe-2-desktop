package com.cohere.transcribe.translator.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cohere.transcribe.core.LocalizedLanguageNames
import com.cohere.transcribe.translator.data.HistoryItem
import com.cohere.transcribe.translator.data.HistoryRepository
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.model.LatencyFormatter
import com.cohere.transcribe.translator.model.shortLabel
import com.cohere.transcribe.translator.translate.TargetLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryTab(
    history: List<HistoryItem>,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit,
    onSpeak: (String, Locale) -> Unit,
    onDeleteItem: (String) -> Unit,
    onClearAll: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    var query by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf<InputMode?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val filtered = remember(history, query, selectedMode) {
        val q = query.trim().lowercase(Locale.ROOT)
        history.filter { item ->
            val modeOk = selectedMode == null || item.inputModeId == selectedMode?.id
            val queryOk = q.isEmpty() ||
                item.transcriptText.lowercase(Locale.ROOT).contains(q) ||
                item.translatedText.lowercase(Locale.ROOT).contains(q)
            modeOk && queryOk
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(strings.clearHistoryDialogTitle) },
            text = { Text(strings.clearHistoryDialogBody) },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearAll()
                }) {
                    Text(strings.clearAll, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    if (history.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = strings.historyEmpty,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val dateFormatter = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(strings.historySearchPrompt) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedMode == null,
                    onClick = { selectedMode = null },
                    label = { Text(strings.sourceAll) }
                )
            }
            items(InputMode.entries) { mode ->
                FilterChip(
                    selected = selectedMode == mode,
                    onClick = { selectedMode = mode },
                    label = { Text(mode.shortLabel(lang)) }
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.historyCount(filtered.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (filtered.isNotEmpty()) {
                    TextButton(onClick = {
                        val srt = HistoryRepository.exportToSrt(filtered, includeOriginal = true)
                        if (srt.isNotBlank()) onShare(srt)
                    }) {
                        Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.exportSrt)
                    }
                }
                TextButton(onClick = { showClearConfirm = true }) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(strings.clearAll)
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = strings.historyEmpty,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val targetLocale = TargetLanguage.fromCode(item.targetLangCode).ttsLocale
                    val mode = InputMode.fromId(item.inputModeId)
                    val totalMs = if (item.totalLatencyMs > 0L) item.totalLatencyMs else item.inferenceTimeMs
                    val latencySummary = buildString {
                        append("${strings.metricTotal} ${LatencyFormatter.formatMs(totalMs)}")
                        if (mode == InputMode.MEDIA_FILE) {
                            append(" • ${strings.metricDecode} ${LatencyFormatter.formatMs(item.decodeLatencyMs)}")
                        }
                        if (item.firstTokenLatencyMs > 0L) {
                            append(" • ${strings.metricTtft} ${LatencyFormatter.formatMs(item.firstTokenLatencyMs)}")
                        }
                        append(" • ASR ${LatencyFormatter.formatMs(item.inferenceTimeMs)}")
                        if (item.translateLatencyMs > 0L) {
                            append(" • ${strings.metricTranslate} ${LatencyFormatter.formatMs(item.translateLatencyMs)}")
                        }
                        append(" • RTF ${LatencyFormatter.formatRtf(item.rtf)}")
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = when (mode) {
                                            InputMode.SYSTEM_AUDIO -> MaterialTheme.colorScheme.secondaryContainer
                                            InputMode.MEDIA_FILE -> MaterialTheme.colorScheme.tertiaryContainer
                                            InputMode.MICROPHONE -> MaterialTheme.colorScheme.primaryContainer
                                        }
                                    ) {
                                        Text(
                                            text = mode.shortLabel(lang),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when (mode) {
                                                InputMode.SYSTEM_AUDIO -> MaterialTheme.colorScheme.onSecondaryContainer
                                                InputMode.MEDIA_FILE -> MaterialTheme.colorScheme.onTertiaryContainer
                                                InputMode.MICROPHONE -> MaterialTheme.colorScheme.onPrimaryContainer
                                            },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = LocalizedLanguageNames.pairLabel(item.sourceLangCode, item.targetLangCode, lang),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = dateFormatter.format(Date(item.timestampMs)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (item.sourceLabel.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.sourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = item.transcriptText,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (item.translatedText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = item.translatedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = latencySummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = strings.audioLengthLabel(item.audioDurationSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row {
                                    IconButton(
                                        onClick = {
                                            val speakTarget = item.translatedText.ifBlank { item.transcriptText }
                                            onSpeak(speakTarget, targetLocale)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = strings.speak, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            val text = buildString {
                                                appendLine(item.transcriptText)
                                                if (item.translatedText.isNotBlank()) append(item.translatedText)
                                            }
                                            onCopy(strings.historyRecordContent, text)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copy, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            val text = buildString {
                                                appendLine(item.transcriptText)
                                                if (item.translatedText.isNotBlank()) append(item.translatedText)
                                            }
                                            onShare(text)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = strings.share, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { onDeleteItem(item.id) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = strings.delete, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
