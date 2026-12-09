package com.voicelogger.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.voicelogger.app.core.Settings
import com.voicelogger.app.transcription.SpeechModels
import com.voicelogger.app.transcription.WhisperModels
import com.voicelogger.app.ui.components.SectionCard
import com.voicelogger.app.ui.theme.RecordingRed
import com.voicelogger.app.ui.theme.SuccessGreen
import com.voicelogger.app.ui.theme.VoiceAmber

/** Settings › Speech-to-text: Whisper AI or Vosk, model, language, translation. */
@Composable
fun SpeechToTextCard(state: SettingsUiState, actions: SettingsActions) {
    val s = state.settings
    val whisper = s.engine == Settings.ENGINE_WHISPER && state.whisperSupported

    SectionCard {
        Text("Engine", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        EngineRow(
            title = "Whisper AI (recommended)",
            text = "OpenAI's Whisper running on your phone. Writes proper sentences with punctuation, " +
                "understands English, Tamil and 90+ languages, and can translate them to English.",
            selected = whisper,
            enabled = state.whisperSupported,
            onSelect = { actions.update { it.copy(engine = Settings.ENGINE_WHISPER) } },
        )
        if (!state.whisperSupported) {
            Text(
                "This phone's processor can't run Whisper AI (it needs a 64-bit phone from about 2018 or newer).",
                style = MaterialTheme.typography.bodySmall,
                color = VoiceAmber,
                modifier = Modifier.padding(start = 48.dp, bottom = 4.dp),
            )
        }
        EngineRow(
            title = "Vosk (small & fast)",
            text = "Very light, English only, no punctuation.",
            selected = !whisper,
            enabled = true,
            onSelect = { actions.update { it.copy(engine = Settings.ENGINE_VOSK) } },
        )

        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)

        if (whisper) {
            Text("Whisper model", style = MaterialTheme.typography.titleSmall)
            WhisperModels.all.forEach { model ->
                val installed = model.id in state.whisperInstalled
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { actions.update { it.copy(whisperModel = model.id) } }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = s.whisperModel == model.id,
                        onClick = { actions.update { it.copy(whisperModel = model.id) } },
                    )
                    Column(Modifier.weight(1f)) {
                        Text("${model.label} · ${model.sizeMb} MB", style = MaterialTheme.typography.bodyLarge)
                        Text(model.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (installed) "Downloaded" else "Not downloaded",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (installed) SuccessGreen else VoiceAmber,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            WhisperModelPanel(state, actions)

            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)

            Text("Spoken language", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Auto-detect", "en" to "English", "ta" to "Tamil").forEach { (code, label) ->
                    ChoicePill(label, selected = s.whisperLanguage == code) {
                        actions.update { it.copy(whisperLanguage = code) }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Auto-detect works for conversations that switch between languages. " +
                    "Choose one language if detection gets it wrong.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            SwitchRow(
                title = "Translate to English",
                description = "Tamil (or any other language) speech is written down as English text.",
                checked = s.whisperTranslate,
                onChange = { v -> actions.update { it.copy(whisperTranslate = v) } },
            )
            if (s.whisperTranslate && s.whisperModel == "turbo") {
                Text(
                    "Large-v3 Turbo can't translate — it writes Tamil in Tamil. Choose Small to get English.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VoiceAmber,
                )
            }
        } else {
            Text("Language", style = MaterialTheme.typography.titleSmall)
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
        }

        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
        SwitchRow(
            title = "Only while charging",
            description = "Transcribe only while the phone is charging. Saves battery — Whisper works the " +
                "processor hard. Recordings are still saved right away.",
            checked = s.transcribeOnlyWhileCharging,
            onChange = { v -> actions.update { it.copy(transcribeOnlyWhileCharging = v) } },
        )
        if (state.waitingTranscripts > 0) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = actions.transcribeWaiting, modifier = Modifier.fillMaxWidth()) {
                Text("Transcribe ${state.waitingTranscripts} waiting recording(s)")
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "To redo an older recording with these settings: open it › ⋮ › Transcribe again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EngineRow(title: String, text: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (title.startsWith("Whisper")) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChoicePill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun WhisperModelPanel(state: SettingsUiState, actions: SettingsActions) {
    val model = WhisperModels.byId(state.settings.whisperModel)
    val job = state.whisperJobs[model.id]
    val installed = model.id in state.whisperInstalled
    when {
        job != null && job.running -> Column {
            Text("Downloading ${model.label}… ${(job.progress * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { job.progress },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            )
            Text(
                "Use Wi-Fi if you can. You can leave this screen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        installed -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("${model.label} is ready", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { actions.removeWhisper(model.id) }) {
                Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Remove")
            }
        }

        else -> Button(onClick = { actions.downloadWhisper(model) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Download ${model.label.substringBefore(" (")} · ${model.sizeMb} MB")
        }
    }
    job?.error?.let {
        Spacer(Modifier.height(6.dp))
        Text("Download failed: $it", style = MaterialTheme.typography.bodySmall, color = RecordingRed)
    }
}
