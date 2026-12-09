package com.voicelogger.app.ui.recordings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voicelogger.app.core.Formats
import com.voicelogger.app.storage.SessionRecord
import com.voicelogger.app.storage.TranscriptStatus
import com.voicelogger.app.ui.components.EmptyState
import com.voicelogger.app.ui.components.InfoChip
import com.voicelogger.app.ui.theme.RecordingRed
import com.voicelogger.app.ui.theme.SavingViolet

@Composable
fun RecordingsScreen(
    records: List<SessionRecord>,
    onOpen: (SessionRecord) -> Unit,
    onShare: (SessionRecord) -> Unit,
    onDelete: (SessionRecord) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<SessionRecord?>(null) }

    val filtered = if (query.isBlank()) records else records.filter { r ->
        r.lines.any { it.text.contains(query, ignoreCase = true) } || r.id.contains(query) ||
            (r.title?.contains(query, ignoreCase = true) ?: false)
    }
    // Newest first, grouped by day ("Today", "Yesterday", "Mon, 07 Dec 2026")
    val groups = filtered.groupBy { it.day }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text("Recordings", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "${records.size} conversation(s) · ${Formats.bytes(records.sumOf { it.sizeBytes })}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (records.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search in transcripts") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (records.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.LibraryMusic,
                    title = "No recordings yet",
                    text = "Press Start on the Home tab. Each conversation is saved here as one audio file " +
                        "with a timestamped transcript.",
                )
            }
        } else if (filtered.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.Search,
                    title = "Nothing found",
                    text = "No transcript contains \"$query\".",
                )
            }
        }

        groups.forEach { (_, dayRecords) ->
            item(key = "header_${dayRecords.first().day}") {
                DayHeader(dayRecords)
            }
            items(dayRecords, key = { it.id }) { record ->
                RecordingRow(
                    record = record,
                    onClick = { onOpen(record) },
                    onShare = { onShare(record) },
                    onDelete = { toDelete = record },
                )
            }
        }
    }

    toDelete?.let { record ->
        DeleteDialog(
            record = record,
            onConfirm = {
                onDelete(record)
                toDelete = null
            },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun DayHeader(dayRecords: List<SessionRecord>) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            Formats.dayTitle(dayRecords.first().voiceStartMs),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${dayRecords.size} · ${Formats.durationShort(dayRecords.sumOf { it.audioDurationMs })}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecordingRow(
    record: SessionRecord,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp)) {
            // Start / end time column
            Column(Modifier.width(62.dp)) {
                Text(
                    Formats.clockShort(record.voiceStartMs),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                )
                Text(
                    "→ " + Formats.clockShort(record.endMs),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                if (record.isCall) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Call, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Phone call" + (record.title?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }
                TranscriptPreview(record)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InfoChip(Formats.durationShort(record.durationMs))
                    Spacer(Modifier.width(6.dp))
                    InfoChip(Formats.bytes(record.sizeBytes))
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, "More")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Share") },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = {
                            menuOpen = false
                            onShare()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TranscriptPreview(record: SessionRecord) {
    when (record.status) {
        TranscriptStatus.DONE -> Text(
            record.lines.firstOrNull()?.text ?: "",
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        TranscriptStatus.PENDING, TranscriptStatus.RUNNING -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = SavingViolet)
            Spacer(Modifier.width(8.dp))
            Text(
                if (record.status == TranscriptStatus.RUNNING) "Transcribing… ${record.progress}%"
                else "Waiting to be transcribed",
                style = MaterialTheme.typography.bodyMedium,
                color = SavingViolet,
            )
        }

        TranscriptStatus.NO_MODEL -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.HourglassEmpty, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(
                "No speech model yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        TranscriptStatus.EMPTY -> Text(
            "(no words recognised)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        TranscriptStatus.FAILED -> Text(
            "Transcription failed",
            style = MaterialTheme.typography.bodyMedium,
            color = RecordingRed,
        )
    }
}

@Composable
fun DeleteDialog(record: SessionRecord, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Delete, null) },
        title = { Text("Delete this recording?") },
        text = {
            Text(
                "${Formats.longDate(record.voiceStartMs)}, ${Formats.clock(record.voiceStartMs)} " +
                    "(${Formats.durationLong(record.durationMs)}). The audio and its transcript will be removed."
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = RecordingRed) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
