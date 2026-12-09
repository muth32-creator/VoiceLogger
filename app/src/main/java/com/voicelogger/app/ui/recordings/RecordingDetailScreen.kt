package com.voicelogger.app.ui.recordings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.voicelogger.app.core.Formats
import com.voicelogger.app.storage.SessionRecord
import com.voicelogger.app.storage.TranscriptStatus
import com.voicelogger.app.transcription.Transcribers
import com.voicelogger.app.ui.components.InfoChip
import com.voicelogger.app.ui.components.SectionCard
import com.voicelogger.app.ui.theme.RecordingRed
import com.voicelogger.app.ui.theme.SavingViolet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingDetailScreen(
    record: SessionRecord,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onRetranscribe: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val player = rememberAudioPlayer(record.audioPath, record.audioDurationMs)
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // The transcript line that is playing right now (highlighted).
    val currentIndex = record.lines.indexOfLast { it.offsetMs <= player.positionMs }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                title = {
                    Column {
                        Text(Formats.longDate(record.voiceStartMs), style = MaterialTheme.typography.titleMedium)
                        Text(
                            (if (record.isCall) "Phone call" + (record.title?.let { " · $it" } ?: "") + " · " else "") +
                                "${Formats.clock(record.voiceStartMs)} – ${Formats.clock(record.endMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Share") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Transcribe again") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                onClick = {
                                    menuOpen = false
                                    onRetranscribe()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                onClick = {
                                    menuOpen = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { PlayerCard(record, player) }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoChip("Duration ${Formats.durationLong(record.durationMs)}")
                    InfoChip(Formats.bytes(record.sizeBytes))
                    InfoChip(Transcribers.label(record.language))
                }
            }

            item {
                Text(
                    "Transcript",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
            }

            when (record.status) {
                TranscriptStatus.DONE -> {
                    itemsIndexed(record.lines, key = { i, _ -> i }) { i, line ->
                        TranscriptRow(
                            time = Formats.clock(record.clockTimeOf(line)),
                            text = line.text,
                            highlighted = player.isPlaying && i == currentIndex,
                            onClick = {
                                player.seekTo(line.offsetMs)
                                player.play()
                            },
                        )
                    }
                    item {
                        Text(
                            "Tip: tap a line to play from there.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }

                TranscriptStatus.PENDING, TranscriptStatus.RUNNING -> item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = SavingViolet)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text(
                                    if (record.status == TranscriptStatus.RUNNING) "Transcribing… ${record.progress}%"
                                    else "Waiting to be transcribed",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    "Runs in the background, offline. You can leave this screen.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                TranscriptStatus.NO_MODEL -> item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Translate, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "The speech-to-text model (${Transcribers.label(record.language)}) isn't downloaded yet. " +
                                    "Download it in Settings and this recording is transcribed automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onOpenSettings) { Text("Open speech-to-text settings") }
                    }
                }

                TranscriptStatus.EMPTY -> item {
                    SectionCard {
                        Text("No words were recognised.", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "The speech may have been too quiet, far away, or in another language. " +
                                "You can still listen to the audio.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                TranscriptStatus.FAILED -> item {
                    SectionCard {
                        Text("Transcription failed", style = MaterialTheme.typography.titleSmall, color = RecordingRed)
                        Text(
                            record.error ?: "Unknown error",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onRetranscribe) { Text("Try again") }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        DeleteDialog(
            record = record,
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun PlayerCard(record: SessionRecord, player: AudioPlayerState) {
    // While dragging the slider we show the drag position, not the playing position.
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val shownPosition = if (dragging) dragValue.toLong() else player.positionMs
    val duration = player.durationMs.coerceAtLeast(1L)

    SectionCard {
        // The real clock time at the play position, e.g. "07:41:05"
        Text(
            "Clock time",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            Formats.clock(record.audioStartMs + shownPosition),
            style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.height(8.dp))
        Slider(
            value = shownPosition.toFloat().coerceIn(0f, duration.toFloat()),
            onValueChange = {
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                player.seekTo(dragValue.toLong())
                dragging = false
            },
            valueRange = 0f..duration.toFloat(),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(
                Formats.durationClock(shownPosition),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.weight(1f))
            Text(
                Formats.durationClock(duration),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { player.skip(-10_000) }) {
                Icon(Icons.Rounded.Replay10, "Back 10 seconds", Modifier.size(30.dp))
            }
            FilledIconButton(
                onClick = { player.togglePlay() },
                modifier = Modifier.size(68.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (player.isPlaying) "Pause" else "Play",
                    Modifier.size(38.dp),
                )
            }
            IconButton(onClick = { player.skip(10_000) }) {
                Icon(Icons.Rounded.Forward10, "Forward 10 seconds", Modifier.size(30.dp))
            }
            TextButton(onClick = { player.cycleSpeed() }) {
                Text(
                    when (player.speed) {
                        1.5f -> "1.5×"
                        2f -> "2×"
                        else -> "1×"
                    }
                )
            }
        }
        player.error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = RecordingRed)
        }
    }
}

@Composable
private fun TranscriptRow(time: String, text: String, highlighted: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        label = "lineBg",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                time,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}
