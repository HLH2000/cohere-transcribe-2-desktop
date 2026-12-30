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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.cohere.transcribe.core.SubtitleExportFormat
import com.cohere.transcribe.core.SubtitleTrackMode
import com.cohere.transcribe.core.pickText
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
    onSaveExportFile: (String, String) -> Unit,
    onSpeak: (String, Locale) -> Unit,
    onDeleteItem: (String) -> Unit,
    onClearCategory: (InputMode) -> Unit,
    onClearAll: () -> Unit
) {
    val lang = LocalUiLanguage.current
    val strings = LocalStrings.current
    var query by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf<InputMode?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var pendingCategoryClear by remember { mutableStateOf<InputMode?>(null) }
    var exportFormat by remember { mutableStateOf(SubtitleExportFormat.SRT) }
    var exportTrack by remember { mutableStateOf(SubtitleTrackMode.BILINGUAL) }
    var formatMenuExpanded by remember { mutableStateOf(false) }
    var trackMenuExpanded by remember { mutableStateOf(false) }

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
            title = { Text(pickText(lang, "全部清除翻譯資料", "Clear All Translation Data", "全翻訳データを削除", "모든 번역 데이터 삭제", "全部清除翻译数据")) },
            text = {
                Text(
                    pickText(
                        lang,
                        "將同時清除「紀錄」以及「即時轉錄」兩個頁面的所有翻譯資料（含懸浮字幕與預覽畫面）。此動作無法復原，確定繼續嗎？",
                        "This will permanently clear ALL translation data from BOTH History and Live Transcribe screens (including floating overlay). Continue?",
                        "履歴とライブ画面の両方の翻訳データをすべて削除します。よろしいですか？",
                        "기록 및 실시간 전사 화면의 모든 번역 데이터를 동시에 삭제합니다. 계속하시겠습니까?",
                        "将同时清除「记录」以及「实时转录」两个页面的所有翻译数据。确定继续吗？"
                    )
                )
            },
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

    pendingCategoryClear?.let { cat ->
        val count = history.count { it.inputModeId == cat.id }
        AlertDialog(
            onDismissRequest = { pendingCategoryClear = null },
            title = { Text(pickText(lang, "清除「${cat.shortLabel(lang)}」類別紀錄", "Clear ${cat.shortLabel(lang)} Records", "「${cat.shortLabel(lang)}」を削除", "${cat.shortLabel(lang)} 삭제", "清除「${cat.shortLabel(lang)}」类别记录")) },
            text = {
                Text(
                    pickText(
                        lang,
                        "僅清除 $count 筆「${cat.shortLabel(lang)}」的歷史紀錄，不會影響其他類別或即時畫面。",
                        "Deletes only $count records in ${cat.shortLabel(lang)}. Other categories and live display are unaffected.",
                        "「${cat.shortLabel(lang)}」の履歴 $count 件のみ削除します。",
                        "${cat.shortLabel(lang)} 기록 $count 개만 삭제합니다.",
                        "仅清除 $count 条「${cat.shortLabel(lang)}」记录，不影响其他类别。"
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCategoryClear = null
                    onClearCategory(cat)
                }) {
                    Text(strings.delete, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCategoryClear = null }) {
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
                    label = { Text("${mode.shortLabel(lang)} (${history.count { it.inputModeId == mode.id }})") }
                )
            }
        }

        if (filtered.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    Box {
                        FilterChip(
                            selected = true,
                            onClick = { formatMenuExpanded = true },
                            label = { Text(".${exportFormat.extension.uppercase()} ▾") }
                        )
                        DropdownMenu(expanded = formatMenuExpanded, onDismissRequest = { formatMenuExpanded = false }) {
                            SubtitleExportFormat.entries.forEach { fmt ->
                                DropdownMenuItem(
                                    text = { Text("${if (fmt == exportFormat) "✓ " else ""}${fmt.displayName(lang)}") },
                                    onClick = { formatMenuExpanded = false; exportFormat = fmt }
                                )
                            }
                        }
                    }
                }
                item {
                    Box {
                        FilterChip(
                            selected = false,
                            onClick = { trackMenuExpanded = true },
                            label = { Text("${exportTrack.displayName(lang)} ▾") }
                        )
                        DropdownMenu(expanded = trackMenuExpanded, onDismissRequest = { trackMenuExpanded = false }) {
                            SubtitleTrackMode.entries.forEach { tr ->
                                DropdownMenuItem(
                                    text = { Text("${if (tr == exportTrack) "✓ " else ""}${tr.displayName(lang)}") },
                                    onClick = { trackMenuExpanded = false; exportTrack = tr }
                                )
                            }
                        }
                    }
                }
                item {
                    TextButton(onClick = {
                        val exported = HistoryRepository.exportWithFormat(filtered, exportFormat, exportTrack)
                        if (exported.isNotBlank()) onSaveExportFile("cohere-history.${exportFormat.extension}", exported)
                    }) {
                        Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(pickText(lang, "儲存", "Save", "保存", "저장", "保存"))
                    }
                }
                if (exportFormat != SubtitleExportFormat.TXT) {
                    item {
                        TextButton(onClick = {
                            val exported = HistoryRepository.exportWithFormat(filtered, SubtitleExportFormat.TXT, exportTrack)
                            if (exported.isNotBlank()) onSaveExportFile("cohere-history.txt", exported)
                        }) {
                            Text(pickText(lang, "匯出 .TXT", ".TXT", ".TXT", ".TXT", "导出 .TXT"))
                        }
                    }
                }
                item {
                    TextButton(onClick = {
                        val exported = HistoryRepository.exportWithFormat(filtered, exportFormat, exportTrack)
                        if (exported.isNotBlank()) onShare(exported)
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.share)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.historyCount(filtered.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton(onClick = {
                        val cur = selectedMode
                        if (cur != null && history.any { it.inputModeId == cur.id }) {
                            pendingCategoryClear = cur
                        } else {
                            categoryMenuExpanded = true
                        }
                    }) {
                        Text(
                            if (selectedMode != null) {
                                pickText(lang, "清除此類", "Clear Cat.", "この類削除", "카테고리 삭제", "清除此类")
                            } else {
                                pickText(lang, "類別清除", "Category", "カテゴリ", "카테고리", "类别清除")
                            }
                        )
                    }
                    DropdownMenu(expanded = categoryMenuExpanded, onDismissRequest = { categoryMenuExpanded = false }) {
                        InputMode.entries.forEach { mode ->
                            val count = history.count { it.inputModeId == mode.id }
                            DropdownMenuItem(
                                enabled = count > 0,
                                text = { Text("${mode.shortLabel(lang)} ($count)") },
                                onClick = {
                                    categoryMenuExpanded = false
                                    pendingCategoryClear = mode
                                }
                            )
                        }
                    }
                }
                TextButton(onClick = { showClearConfirm = true }) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(strings.clearAll, color = MaterialTheme.colorScheme.error)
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
