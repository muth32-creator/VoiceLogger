package com.voicelogger.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.voicelogger.app.core.Formats
import com.voicelogger.app.core.Settings
import com.voicelogger.app.transcription.SpeechModel
import com.voicelogger.app.transcription.SpeechModels
import com.voicelogger.app.ui.components.SectionCard
import com.voicelogger.app.ui.components.SectionLabel
import com.voicelogger.app.ui.theme.RecordingRed
import com.voicelogger.app.ui.theme.SuccessGreen
import com.voicelogger.app.ui.theme.VoiceAmber

/** Everything the Settings screen shows. */
data class SettingsUiState(
    val settings: Settings,
    val installedModels: Set<String>,
    val modelJobs: Map<String, SpeechModels.Job>,
    val modelSizes: Map<String, Long>,
    val waitingTranscripts: Int,
    val batteryUnrestricted: Boolean,
    val freeBytes: Long,
    val usedBytes: Long,
    val folder: String,
    val version: String,
)

/** Actions the Settings screen can trigger (wired up in AppRoot). */
class SettingsActions(
    val update: ((Settings) -> Settings) -> Unit,
    val download: (SpeechModel) -> Unit,
    val importZip: (String) -> Unit,
    val removeModel: (String) -> Unit,
    val transcribeWaiting: () -> Unit,
    val fixBattery: () -> Unit,
    val openPhoneMakerTips: () -> Unit,
)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    calls: CallsUpdatesState,
    callActions: CallsUpdatesActions,
) {
    val s = state.settings
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Settings",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        // ── Recording ──
        item { SectionLabel("Recording") }
        item {
            SectionCard {
                SliderSetting(
                    title = "Chunk / silence length",
                    value = s.silenceSeconds,
                    range = 10..120,
                    step = 5,
                    format = { "$it s" },
                    description = "Audio is checked in chunks of this length; silent chunks are deleted. " +
                        "A conversation ends (and is saved) after this much silence.",
                    onChange = { v -> actions.update { it.copy(silenceSeconds = v) } },
                )
            }
        }

        // ── Voice detection ──
        item { SectionLabel("Voice detection") }
        item {
            SectionCard {
                SliderSetting(
                    title = "Sensitivity",
                    value = s.sensitivity,
                    range = 0..100,
                    step = 5,
                    format = { v ->
                        val word = when {
                            v < 30 -> "Strict"
                            v <= 70 -> "Balanced"
                            else -> "Sensitive"
                        }
                        "$word ($v)"
                    },
                    description = "Higher catches quieter or distant speech but may react to TV or singing. " +
                        "Lower ignores more background noise. Speech threshold: " +
                        "%.2f".format(java.util.Locale.ENGLISH, s.vadThreshold),
                    onChange = { v -> actions.update { it.copy(sensitivity = v) } },
                )
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SliderSetting(
                    title = "Minimum speech length",
                    value = s.minSpeechMs,
                    range = 100..1000,
                    step = 50,
                    format = { "$it ms" },
                    description = "Speech must last this long in a row to count. Clicks, taps and door bangs are shorter.",
                    onChange = { v -> actions.update { it.copy(minSpeechMs = v) } },
                )
            }
        }

        // ── Speech-to-text ──
        item { SectionLabel("Speech-to-text (offline)") }
        item {
            SectionCard {
                Text(
                    "Language",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(4.dp))
                SpeechModels.all.forEach { model ->
                    LanguageRow(
                        model = model,
                        selected = s.language == model.code,
                        installed = model.code in state.installedModels,
                        onSelect = { actions.update { it.copy(language = model.code) } },
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                ModelPanel(
                    model = SpeechModels.byCode(s.language),
                    installed = s.language in state.installedModels,
                    job = state.modelJobs[s.language],
                    sizeOnDisk = state.modelSizes[s.language] ?: 0L,
                    actions = actions,
                )
                if (state.waitingTranscripts > 0) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = actions.transcribeWaiting, modifier = Modifier.fillMaxWidth()) {
                        Text("Transcribe ${state.waitingTranscripts} waiting recording(s)")
                    }
                }
            }
        }

        // ── Phone calls ──
        item { SectionLabel("Phone calls") }
        item { PhoneCallsCard(calls, callActions) }

        // ── Storage ──
        item { SectionLabel("Storage") }
        item {
            SectionCard {
                SliderSetting(
                    title = "Keep at least this much free",
                    value = s.storageLimitMb,
                    range = 100..5000,
                    step = 100,
                    format = { if (it >= 1000) "%.1f GB".format(java.util.Locale.ENGLISH, it / 1000f) else "$it MB" },
                    description = "When free space drops below this, VoiceLogger warns you.",
                    onChange = { v -> actions.update { it.copy(storageLimitMb = v) } },
                )
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = "Auto-delete oldest recordings",
                    description = "Frees space automatically by removing the oldest recordings first.",
                    checked = s.autoDeleteOldest,
                    onChange = { v -> actions.update { it.copy(autoDeleteOldest = v) } },
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Saved in: ${state.folder}\n" +
                        "Used by recordings: ${Formats.bytes(state.usedBytes)} · Free: ${Formats.bytes(state.freeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ── Background running ──
        item { SectionLabel("24-hour running") }
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (state.batteryUnrestricted) Icons.Rounded.CheckCircle else Icons.Rounded.BatteryAlert,
                        null,
                        tint = if (state.batteryUnrestricted) SuccessGreen else VoiceAmber,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Battery optimisation", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (state.batteryUnrestricted) "Off for VoiceLogger: it can listen with the screen off."
                            else "On: Android may pause VoiceLogger when the screen is off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!state.batteryUnrestricted) {
                        TextButton(onClick = actions.fixBattery) { Text("Allow") }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = "Resume after phone restart",
                    description = "After a reboot you get a notification; one tap resumes listening " +
                        "(Android 11+ doesn't allow apps to switch the microphone on by themselves).",
                    checked = s.autoStartOnBoot,
                    onChange = { v -> actions.update { it.copy(autoStartOnBoot = v) } },
                )
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = actions.openPhoneMakerTips)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Xiaomi, Oppo, Vivo, Realme, Samsung…?", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Some phone makers add extra app-killers. Tap for step-by-step fixes for your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // ── Updates & feedback ──
        item { SectionLabel("Updates & feedback") }
        item { UpdatesCard(calls, callActions) }

        // ── About ──
        item { SectionLabel("About") }
        item {
            SectionCard {
                Text("VoiceLogger ${state.version}", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Voice detection: Silero VAD (on-device). Speech-to-text: Vosk (offline). " +
                        "Nothing is uploaded anywhere. Recording people without their knowledge may be " +
                        "illegal where you live, so let people around you know.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A slider that only saves when you let go (smooth to drag). */
@Composable
private fun SliderSetting(
    title: String,
    value: Int,
    range: IntRange,
    step: Int,
    format: (Int) -> String,
    description: String,
    onChange: (Int) -> Unit,
) {
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val snapped = (Math.round(current / step) * step).coerceIn(range.first, range.last)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(format(snapped), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = current,
            onValueChange = { current = it },
            onValueChangeFinished = { onChange(snapped) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = ((range.last - range.first) / step - 1).coerceAtLeast(0),
        )
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LanguageRow(model: SpeechModel, selected: Boolean, installed: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(Modifier.weight(1f)) {
            Text(model.label, style = MaterialTheme.typography.bodyLarge)
            Text(
                when {
                    installed -> "Installed"
                    model.url == null -> "No offline model available"
                    else -> "Not installed · ${model.sizeMb} MB download"
                },
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    installed -> SuccessGreen
                    model.url == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> VoiceAmber
                },
            )
        }
    }
}

@Composable
private fun ModelPanel(
    model: SpeechModel,
    installed: Boolean,
    job: SpeechModels.Job?,
    sizeOnDisk: Long,
    actions: SettingsActions,
) {
    Column {
        Text(model.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        when {
            job != null && job.running -> {
                Text(
                    if (job.progress < 0.92f) "Downloading… ${(job.progress * 100).toInt()}%" else "Installing…",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { job.progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                )
            }

            installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Model installed (${Formats.bytes(sizeOnDisk)})",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { actions.removeModel(model.code) }) {
                    Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Remove")
                }
            }

            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (model.url != null) {
                    Button(onClick = { actions.download(model) }) {
                        Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download ${model.sizeMb} MB")
                    }
                }
                OutlinedButton(onClick = { actions.importZip(model.code) }) {
                    Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .zip")
                }
            }
        }
        job?.error?.let {
            Spacer(Modifier.height(6.dp))
            Text("Failed: $it", style = MaterialTheme.typography.bodySmall, color = RecordingRed)
        }
    }
}
