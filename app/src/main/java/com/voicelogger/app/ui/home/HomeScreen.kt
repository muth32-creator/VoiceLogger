package com.voicelogger.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.voicelogger.app.core.Formats
import com.voicelogger.app.recorder.LiveStatus
import com.voicelogger.app.recorder.Phase
import com.voicelogger.app.storage.SessionRecord
import com.voicelogger.app.storage.StorageGuard
import com.voicelogger.app.ui.components.Banner
import com.voicelogger.app.ui.components.MeterBar
import com.voicelogger.app.ui.components.SectionCard
import com.voicelogger.app.ui.components.StatTile
import com.voicelogger.app.ui.components.StatusOrb
import com.voicelogger.app.ui.components.StatusPill
import com.voicelogger.app.ui.theme.ListeningTeal
import com.voicelogger.app.ui.theme.PausedSlate
import com.voicelogger.app.ui.theme.RecordingRed
import com.voicelogger.app.ui.theme.SavingViolet
import com.voicelogger.app.ui.theme.VoiceAmber
import com.voicelogger.app.ui.theme.phaseColor

/** Everything the Home screen needs, collected in AppRoot. */
data class HomeState(
    val status: LiveStatus,
    val records: List<SessionRecord>,
    val storage: StorageGuard.Status,
    val usingFallbackFolder: Boolean,
    val modelInstalled: Boolean,
    /** e.g. "Whisper AI · Small · Auto-detect" */
    val languageLabel: String,
    /** Download size of that model, e.g. "190 MB". */
    val modelSizeLabel: String = "",
    val notificationsAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val micDenied: Boolean,
    /** Version name of an available update, or null. */
    val updateVersion: String? = null,
)

@Composable
fun HomeScreen(
    state: HomeState,
    onStartStop: () -> Unit,
    onFixBattery: () -> Unit,
    onFixNotifications: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecordings: () -> Unit,
    onOpenUpdates: () -> Unit = {},
) {
    val status = state.status
    val running = status.isRunning
    val today = Formats.day(System.currentTimeMillis())
    val todays = state.records.filter { it.day == today }
    val keptToday = todays.sumOf { it.audioDurationMs }
    val usedBytes = state.records.sumOf { it.sizeBytes }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Header() }

        item { HeroCard(status, onStartStop) }

        state.updateVersion?.let { version ->
            item {
                Banner(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "Update available: $version",
                    text = "A new version of VoiceLogger is ready. It installs over this one and keeps your recordings.",
                    color = MaterialTheme.colorScheme.primary,
                    actionLabel = "See update",
                    onAction = onOpenUpdates,
                )
            }
        }

        if (state.micDenied && !running) {
            item {
                Banner(
                    icon = Icons.Rounded.ErrorOutline,
                    title = "Microphone permission needed",
                    text = "VoiceLogger can't hear anything without it. Allow \"Microphone\" in the app settings.",
                    color = RecordingRed,
                    actionLabel = "Open app settings",
                    onAction = onOpenAppSettings,
                )
            }
        }

        if (running) {
            item { LiveCard(status) }
            item { LoopCard(status) }
        }

        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Today", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onOpenRecordings) {
                        Text("All recordings")
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    StatTile(
                        Icons.Rounded.Timer, Formats.durationShort(keptToday), "kept today",
                        ListeningTeal, Modifier.weight(1f),
                    )
                    StatTile(
                        Icons.Rounded.RecordVoiceOver, todays.size.toString(), "conversations",
                        VoiceAmber, Modifier.weight(1f),
                    )
                    StatTile(
                        Icons.Rounded.SdStorage, Formats.bytes(usedBytes), "storage used",
                        SavingViolet, Modifier.weight(1f),
                    )
                }
                if (state.storage.freeBytes != Long.MAX_VALUE) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "${Formats.bytes(state.storage.freeBytes)} free on the phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // ── hints & warnings ──
        if (!state.batteryUnrestricted) {
            item {
                Banner(
                    icon = Icons.Rounded.BatteryAlert,
                    title = "Allow background use",
                    text = "Android may stop VoiceLogger when the screen is off to save battery. " +
                        "Turn off battery optimisation so it can listen all day.",
                    color = VoiceAmber,
                    actionLabel = "Allow",
                    onAction = onFixBattery,
                )
            }
        }
        if (!state.notificationsAllowed) {
            item {
                Banner(
                    icon = Icons.Rounded.Notifications,
                    title = "Notifications are off",
                    text = "The recorder still works, but you won't see its status notification or storage warnings.",
                    color = PausedSlate,
                    actionLabel = "Turn on",
                    onAction = onFixNotifications,
                )
            }
        }
        if (!state.modelInstalled) {
            item {
                Banner(
                    icon = Icons.Rounded.Translate,
                    title = "Download the speech-to-text AI",
                    text = "Recordings are saved, but turning speech into text needs the offline model " +
                        "(${state.languageLabel}, ${state.modelSizeLabel}, one-time download).",
                    color = MaterialTheme.colorScheme.primary,
                    actionLabel = "Get the model",
                    onAction = onOpenSettings,
                )
            }
        }
        if (state.storage.isLow) {
            item {
                Banner(
                    icon = Icons.Rounded.DeleteSweep,
                    title = "Storage is low",
                    text = "Only ${Formats.bytes(state.storage.freeBytes)} free. " +
                        "Old recordings are removed automatically if auto-delete is on.",
                    color = RecordingRed,
                    actionLabel = "Storage settings",
                    onAction = onOpenSettings,
                )
            }
        }
        if (state.usingFallbackFolder) {
            item {
                Banner(
                    icon = Icons.Rounded.LibraryMusic,
                    title = "Saving to the app folder",
                    text = "Storage permission was refused, so files go to Android/data/…/files/VoiceLogger.",
                    color = PausedSlate,
                )
            }
        }
    }
}

@Composable
private fun Header() {
    Column(Modifier.padding(horizontal = 4.dp)) {
        Text("VoiceLogger", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Listens all day · keeps only the voices",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HeroCard(status: LiveStatus, onStartStop: () -> Unit) {
    val phase = status.phase
    val color = phaseColor(phase)
    SectionCard(contentPadding = 20) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            StatusPill(phaseTitle(phase), color)
            StatusOrb(phase = phase, running = status.isRunning, onClick = onStartStop)

            val inSession = phase == Phase.VOICE_DETECTED || phase == Phase.RECORDING
            AnimatedVisibility(visible = inSession) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        Formats.durationClock(status.sessionLengthMs),
                        style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                    )
                    if (status.sessionVoiceStartMs > 0) {
                        Text(
                            "Conversation started at ${Formats.clock(status.sessionVoiceStartMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            Text(
                phaseDescription(status),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun LiveCard(status: LiveStatus) {
    SectionCard {
        Text("Live", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        val speechColor by animateColorAsState(
            if (status.speechProbability >= status.threshold) VoiceAmber else ListeningTeal,
            label = "speechColor",
        )
        MeterBar(
            label = "Speech detector",
            value = status.speechProbability,
            valueText = "${(status.speechProbability * 100).toInt()}%",
            color = speechColor,
            marker = status.threshold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Only real speech crosses the line. Fans, traffic and music stay low.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        MeterBar(
            label = "Microphone level",
            value = ((status.levelDb + 70f) / 70f).coerceIn(0f, 1f),
            valueText = "${status.levelDb.toInt()} dB",
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** The state machine from the spec, drawn as 4 steps with the active one highlighted. */
@Composable
private fun LoopCard(status: LiveStatus) {
    val active = when (status.phase) {
        Phase.VOICE_DETECTED -> 1
        Phase.RECORDING -> 2
        Phase.SAVING -> 3
        Phase.LISTENING, Phase.STARTING -> 0
        else -> -1
    }
    SectionCard {
        Text("Recording loop", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val steps = listOf(
                "Listening" to ListeningTeal,
                "Voice\ndetected" to VoiceAmber,
                "Recording\nsession" to RecordingRed,
                "Saving" to SavingViolet,
            )
            steps.forEachIndexed { i, (label, color) ->
                val highlighted = i == active || (i == 3 && status.pendingSaves > 0)
                LoopStep(label, color, highlighted, Modifier.weight(1f))
                if (i < steps.lastIndex) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        if (status.phase == Phase.LISTENING || status.phase == Phase.STARTING) {
            val chunkSec = status.chunkLengthMs / 1000
            ProgressLine(
                label = "Current chunk ${Formats.durationClock(status.chunkMs)} / ${Formats.durationClock(status.chunkLengthMs)}",
                progress = status.chunkMs.toFloat() / status.chunkLengthMs.coerceAtLeast(1),
                color = ListeningTeal,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "No voice yet → this $chunkSec-second chunk will be deleted. " +
                    "Silent chunks discarded so far: ${status.discardedChunks}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (status.phase == Phase.VOICE_DETECTED || status.phase == Phase.RECORDING) {
            ProgressLine(
                label = "Silence ${status.silenceMs / 1000} s / ${status.chunkLengthMs / 1000} s",
                progress = status.silenceMs.toFloat() / status.chunkLengthMs.coerceAtLeast(1),
                color = RecordingRed,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Pauses shorter than ${status.chunkLengthMs / 1000} s stay in the same file. " +
                    "The timer restarts every time someone speaks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (status.pendingSaves > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Saving ${status.pendingSaves} conversation(s) in the background…",
                style = MaterialTheme.typography.bodySmall,
                color = SavingViolet,
            )
        }
    }
}

@Composable
private fun LoopStep(label: String, color: Color, highlighted: Boolean, modifier: Modifier = Modifier) {
    val bg by animateColorAsState(
        if (highlighted) color else MaterialTheme.colorScheme.surfaceContainerHigh, label = "stepBg"
    )
    val fg by animateColorAsState(
        if (highlighted) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, label = "stepFg"
    )
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
private fun ProgressLine(label: String, progress: Float, color: Color) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = color,
            trackColor = color.copy(alpha = 0.15f),
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
        )
    }
}

private fun phaseTitle(phase: Phase): String = when (phase) {
    Phase.STOPPED -> "Not listening"
    Phase.STARTING -> "Starting…"
    Phase.LISTENING -> "Listening"
    Phase.VOICE_DETECTED -> "Voice detected"
    Phase.RECORDING -> "Recording"
    Phase.SAVING -> "Saving…"
    Phase.PAUSED_CALL -> "Paused for a call"
    Phase.ERROR -> "Stopped"
}

private fun phaseDescription(status: LiveStatus): String = when (status.phase) {
    Phase.STOPPED -> "Tap Start. VoiceLogger listens in the background and keeps only the parts where someone speaks."
    Phase.STARTING -> "Loading the voice detector…"
    Phase.LISTENING -> "Waiting for someone to speak. Silence and noise are never saved."
    Phase.VOICE_DETECTED -> "Someone is speaking. Recording continues until ${status.chunkLengthMs / 1000} s of silence."
    Phase.RECORDING -> "Short pause. Saves after ${((status.chunkLengthMs - status.silenceMs) / 1000).coerceAtLeast(0)} s more silence."
    Phase.SAVING -> "Joining the conversation into one file…"
    Phase.PAUSED_CALL -> "The microphone is free for your call. Listening resumes automatically afterwards."
    Phase.ERROR -> status.message ?: "Something went wrong. Tap Start to try again."
}
