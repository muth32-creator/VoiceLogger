package com.voicelogger.app.ui.settings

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
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.voicelogger.app.core.Formats
import com.voicelogger.app.core.Updater
import com.voicelogger.app.ui.components.SectionCard
import com.voicelogger.app.ui.theme.RecordingRed
import com.voicelogger.app.ui.theme.SuccessGreen
import com.voicelogger.app.ui.theme.VoiceAmber
import java.io.File

/** What the "Phone calls" and "Updates" cards need. */
data class CallsUpdatesState(
    val importCalls: Boolean,
    val callPermissionGranted: Boolean,
    val callScanResult: String?,
    val micDuringCalls: Boolean,
    val accessibilityEnabled: Boolean,
    val versionName: String,
    val update: Updater.State,
    val installNeedsPermission: Boolean,
)

class CallsUpdatesActions(
    val setImportCalls: (Boolean) -> Unit,
    val scanCallsNow: () -> Unit,
    val setMicDuringCalls: (Boolean) -> Unit,
    val openAccessibilitySettings: () -> Unit,
    val openAppInfo: () -> Unit,
    val checkForUpdates: () -> Unit,
    val downloadUpdate: (Updater.UpdateInfo) -> Unit,
    val installUpdate: (File) -> Unit,
    val reportProblem: () -> Unit,
    val suggestIdea: () -> Unit,
)

/** Settings › Phone calls */
@Composable
fun PhoneCallsCard(state: CallsUpdatesState, actions: CallsUpdatesActions) {
    SectionCard {
        // ── Option 1: the reliable way ──
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Add calls recorded by your Phone app", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Recommended. Turn on call recording in your Phone (dialer) app's settings — " +
                        "Samsung, Xiaomi, OnePlus, Realme, Oppo, Vivo and others have it. VoiceLogger then " +
                        "adds every call recording here, with real clock times and a transcript.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = state.importCalls && state.callPermissionGranted, onCheckedChange = actions.setImportCalls)
        }
        if (state.importCalls && state.callPermissionGranted) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.callScanResult ?: "Checks after every call and when you open the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = actions.scanCallsNow) { Text("Check now") }
            }
        }
        if (state.importCalls && !state.callPermissionGranted) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Permission to read audio files was refused. Allow \"Music and audio\" in the app settings.",
                style = MaterialTheme.typography.bodySmall,
                color = RecordingRed,
            )
            TextButton(onClick = actions.openAppInfo) { Text("Open app settings") }
        }

        HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)

        // ── Option 2: experimental ──
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Record calls with the microphone (experimental)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "For phones whose Phone app can't record calls. Instead of pausing, VoiceLogger keeps " +
                        "recording during the call, and the whole call becomes one file. Usually only your " +
                        "voice is captured, unless the speaker is on. Some phones block it and give silence.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = state.micDuringCalls, onCheckedChange = actions.setMicDuringCalls)
        }
        if (state.micDuringCalls) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp)),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    if (state.accessibilityEnabled) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                    null,
                    tint = if (state.accessibilityEnabled) SuccessGreen else VoiceAmber,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (state.accessibilityEnabled) {
                        "Ready: \"VoiceLogger call recording\" is switched on in Accessibility."
                    } else {
                        "One more step: switch on \"VoiceLogger call recording\" in Accessibility settings. " +
                            "If it is greyed out, first open App info › ⋮ (top right) › Allow restricted settings."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
            }
            if (!state.accessibilityEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = actions.openAccessibilitySettings) { Text("Accessibility settings") }
                    TextButton(onClick = actions.openAppInfo) { Text("App info") }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Recording calls without telling the other person can be illegal where you live.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Settings › Updates & feedback */
@Composable
fun UpdatesCard(state: CallsUpdatesState, actions: CallsUpdatesActions) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("VoiceLogger ${state.versionName}", style = MaterialTheme.typography.titleSmall)
                Text(
                    updateText(state.update),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.update is Updater.State.Failed) RecordingRed
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        when (val u = state.update) {
            is Updater.State.Available -> {
                if (u.info.notes.isNotBlank()) {
                    Text("What's new: ${u.info.notes}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                }
                Button(onClick = { actions.downloadUpdate(u.info) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Download version ${u.info.versionName}")
                }
            }

            is Updater.State.Downloading -> LinearProgressIndicator(
                progress = { u.progress },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            )

            is Updater.State.ReadyToInstall -> {
                Button(onClick = { actions.installUpdate(u.file) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Install version ${u.info.versionName}")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (state.installNeedsPermission) {
                        "First allow \"Install unknown apps\" for VoiceLogger on the screen that opens, then tap Install again."
                    } else {
                        "Listening stops while the update installs. Your recordings and settings are kept; " +
                            "tap the notification or Start afterwards."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> OutlinedButton(
                onClick = actions.checkForUpdates,
                enabled = state.update !is Updater.State.Checking,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Check for updates") }
        }

        HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)

        Text("Found a problem or have an idea?", style = MaterialTheme.typography.titleSmall)
        Text(
            "Opens a short form on GitHub with your phone and app version already filled in. " +
                "Write what you want, press Submit, then ask Claude: \"check my VoiceLogger issues\". " +
                "The fix arrives here as an update.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.reportProblem) {
                Icon(Icons.Rounded.BugReport, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Report problem")
            }
            OutlinedButton(onClick = actions.suggestIdea) {
                Icon(Icons.Rounded.Lightbulb, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Suggest idea")
            }
        }
    }
}

fun updateText(state: Updater.State): String = when (state) {
    Updater.State.Idle -> "Updates come straight from your GitHub page."
    Updater.State.Checking -> "Checking for updates…"
    is Updater.State.UpToDate -> "You have the latest version (checked ${Formats.clockShort(state.checkedAtMs)})."
    is Updater.State.Available -> "New version ${state.info.versionName} is available."
    is Updater.State.Downloading -> "Downloading ${state.info.versionName}… ${(state.progress * 100).toInt()}%"
    is Updater.State.ReadyToInstall -> "Version ${state.info.versionName} is downloaded."
    is Updater.State.Failed -> state.message
}
