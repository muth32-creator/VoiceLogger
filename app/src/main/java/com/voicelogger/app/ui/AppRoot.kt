package com.voicelogger.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voicelogger.app.VoiceLoggerApp
import com.voicelogger.app.calls.CallImporter
import com.voicelogger.app.core.AppSettings
import com.voicelogger.app.core.Updater
import com.voicelogger.app.recorder.RecorderService
import com.voicelogger.app.recorder.RecorderStatus
import com.voicelogger.app.storage.SessionIndex
import com.voicelogger.app.storage.StorageGuard
import com.voicelogger.app.storage.StoragePaths
import com.voicelogger.app.storage.TranscriptStatus
import com.voicelogger.app.transcription.SpeechModels
import com.voicelogger.app.transcription.Transcribers
import com.voicelogger.app.transcription.TranscriptionWorker
import com.voicelogger.app.transcription.WhisperKey
import com.voicelogger.app.transcription.WhisperModels
import com.voicelogger.app.ui.home.HomeScreen
import com.voicelogger.app.ui.home.HomeState
import com.voicelogger.app.ui.recordings.RecordingDetailScreen
import com.voicelogger.app.ui.recordings.RecordingsScreen
import com.voicelogger.app.ui.settings.CallsUpdatesActions
import com.voicelogger.app.ui.settings.CallsUpdatesState
import com.voicelogger.app.ui.settings.SettingsActions
import com.voicelogger.app.ui.settings.SettingsScreen
import com.voicelogger.app.ui.settings.SettingsUiState

private const val TAB_HOME = 0
private const val TAB_RECORDINGS = 1
private const val TAB_SETTINGS = 2

/**
 * The whole app UI: three tabs (Home, Recordings, Settings) plus the
 * recording detail screen. All data comes from StateFlows, so every screen
 * updates live.
 *
 * @param resumeRequest increases when the user tapped "Tap to resume listening"
 */
@Composable
fun AppRoot(resumeRequest: Int) {
    val context = LocalContext.current
    val app = context.applicationContext as VoiceLoggerApp
    val appSettings = remember { AppSettings.get(context) }
    val index = remember { SessionIndex.get(context) }

    val status by RecorderStatus.live.collectAsStateWithLifecycle()
    val records by index.all.collectAsStateWithLifecycle()
    val settings by appSettings.flow.collectAsStateWithLifecycle()
    val storage by StorageGuard.status.collectAsStateWithLifecycle()
    val installedModels by SpeechModels.installedCodes.collectAsStateWithLifecycle()
    val modelJobs by SpeechModels.jobStates.collectAsStateWithLifecycle()
    val whisperInstalled by WhisperModels.installedIds.collectAsStateWithLifecycle()
    val whisperJobs by WhisperModels.jobStates.collectAsStateWithLifecycle()
    val whisperSupported = remember { WhisperModels.isSupported(context) }
    val updateState by Updater.status.collectAsStateWithLifecycle()
    val callScanResult by CallImporter.lastResult.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(TAB_HOME) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }

    // Permission / system state, refreshed every time the app comes to the front.
    var micGranted by remember { mutableStateOf(SystemActions.micGranted(context)) }
    var micAsked by rememberSaveable { mutableStateOf(false) }
    var notificationsGranted by remember { mutableStateOf(SystemActions.notificationsGranted(context)) }
    var batteryOk by remember { mutableStateOf(SystemActions.isIgnoringBatteryOptimizations(context)) }
    var usingFallback by remember { mutableStateOf(false) }
    var folderPath by remember { mutableStateOf("Documents/VoiceLogger") }
    val version = remember { appVersion(context) }
    val modelSizes = remember(installedModels) {
        installedModels.associateWith { SpeechModels.sizeOnDisk(context, it) }
    }
    var showBatteryDialog by remember { mutableStateOf(false) }
    var startAfterPermission by remember { mutableStateOf(false) }
    var callPermission by remember { mutableStateOf(CallImporter.hasPermission(context)) }
    var installNeedsPermission by remember { mutableStateOf(false) }

    fun refreshSystemState() {
        micGranted = SystemActions.micGranted(context)
        notificationsGranted = SystemActions.notificationsGranted(context)
        batteryOk = SystemActions.isIgnoringBatteryOptimizations(context)
        usingFallback = StoragePaths.isUsingFallback(context)
        folderPath = StoragePaths.displayPath(context)
        StorageGuard.refresh(context)
        SpeechModels.refreshInstalled(context)
        WhisperModels.refreshInstalled(context)
        index.dropMissingFiles()
        callPermission = CallImporter.hasPermission(context)
        installNeedsPermission = !context.packageManager.canRequestPackageInstalls()
        // New call recordings from the Phone app?
        if (appSettings.current.importCallRecordings && callPermission) CallImporter.scheduleScan(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshSystemState() }

    fun startService() {
        RecorderService.start(context)
        if (!batteryOk && !settings.batteryTipShown) showBatteryDialog = true
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshSystemState()
        micAsked = true
        if (startAfterPermission && SystemActions.micGranted(context)) startService()
        startAfterPermission = false
    }

    fun startListening() {
        val missing = SystemActions.missingPermissions(context)
        if (missing.isNotEmpty()) {
            startAfterPermission = true
            permissionLauncher.launch(missing)
        } else {
            startService()
        }
    }

    fun onStartStop() {
        if (status.isRunning) RecorderService.stop(context) else startListening()
    }

    // Quietly look for a new version when the app opens (at most every 6 hours).
    LaunchedEffect(Unit) { Updater.check(context, app.appScope, auto = true) }

    // Asked when "Add calls recorded by your Phone app" is switched on.
    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        callPermission = granted
        if (granted) {
            appSettings.update { it.copy(importCallRecordings = true, callImportSinceMs = System.currentTimeMillis()) }
            CallImporter.scheduleScan(context)
        } else {
            appSettings.update { it.copy(importCallRecordings = false) }
        }
    }

    // "Tap to resume listening" (after a reboot) opens the app with this request.
    LaunchedEffect(resumeRequest) {
        if (resumeRequest > 0 && !RecorderStatus.live.value.isRunning) startListening()
    }

    // Picks a .zip file for "Import .zip" in Settings.
    var importCode by remember { mutableStateOf<String?>(null) }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val code = importCode
        if (uri != null && code != null) SpeechModels.importZip(context, app.appScope, code, uri)
        importCode = null
    }

    // ── recording detail screen ──
    val openRecord = openId?.let { id -> records.firstOrNull { it.id == id } }
    BackHandler(enabled = openRecord != null) { openId = null }
    BackHandler(enabled = openRecord == null && tab != TAB_HOME) { tab = TAB_HOME }
    if (openRecord != null) {
        RecordingDetailScreen(
            record = openRecord,
            onBack = { openId = null },
            onShare = { SystemActions.shareRecording(context, openRecord) },
            onDelete = {
                index.delete(context, openRecord)
                openId = null
            },
            onRetranscribe = { TranscriptionWorker.retranscribe(context, openRecord.id) },
            onOpenSettings = {
                openId = null
                tab = TAB_SETTINGS
            },
        )
        return
    }

    // Which speech-to-text engine new recordings use, and is its model on the phone?
    val sttKey = Transcribers.currentKey(context, settings)
    val sttReady = if (Transcribers.isWhisper(sttKey)) {
        WhisperKey.parse(sttKey).model in whisperInstalled
    } else {
        sttKey in installedModels
    }

    // ── main tabs ──
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                NavigationBarItem(
                    selected = tab == TAB_HOME,
                    onClick = { tab = TAB_HOME },
                    icon = { Icon(Icons.Rounded.Mic, null) },
                    label = { Text("Home") },
                )
                NavigationBarItem(
                    selected = tab == TAB_RECORDINGS,
                    onClick = { tab = TAB_RECORDINGS },
                    icon = { Icon(Icons.Rounded.LibraryMusic, null) },
                    label = { Text("Recordings") },
                )
                NavigationBarItem(
                    selected = tab == TAB_SETTINGS,
                    onClick = { tab = TAB_SETTINGS },
                    icon = { Icon(Icons.Rounded.Settings, null) },
                    label = { Text("Settings") },
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Crossfade(targetState = tab, label = "tabs") { current ->
                when (current) {
                    TAB_HOME -> HomeScreen(
                        state = HomeState(
                            status = status,
                            records = records,
                            storage = storage,
                            usingFallbackFolder = usingFallback,
                            modelInstalled = sttReady,
                            languageLabel = Transcribers.label(sttKey),
                            modelSizeLabel = if (Transcribers.isWhisper(sttKey)) {
                                "${WhisperModels.byId(WhisperKey.parse(sttKey).model).sizeMb} MB"
                            } else {
                                "about 40 MB"
                            },
                            notificationsAllowed = notificationsGranted,
                            batteryUnrestricted = batteryOk,
                            micDenied = micAsked && !micGranted,
                            updateVersion = (updateState as? Updater.State.Available)?.info?.versionName,
                        ),
                        onStartStop = ::onStartStop,
                        onFixBattery = { SystemActions.requestIgnoreBatteryOptimizations(context) },
                        onFixNotifications = { SystemActions.openNotificationSettings(context) },
                        onOpenAppSettings = { SystemActions.openAppSettings(context) },
                        onOpenSettings = { tab = TAB_SETTINGS },
                        onOpenRecordings = { tab = TAB_RECORDINGS },
                        onOpenUpdates = { tab = TAB_SETTINGS },
                    )

                    TAB_RECORDINGS -> RecordingsScreen(
                        records = records,
                        onOpen = { openId = it.id },
                        onShare = { SystemActions.shareRecording(context, it) },
                        onDelete = { index.delete(context, it) },
                    )

                    else -> SettingsScreen(
                        state = SettingsUiState(
                            settings = settings,
                            whisperSupported = whisperSupported,
                            whisperInstalled = whisperInstalled,
                            whisperJobs = whisperJobs,
                            installedModels = installedModels,
                            modelJobs = modelJobs,
                            modelSizes = modelSizes,
                            waitingTranscripts = records.count {
                                it.status == TranscriptStatus.NO_MODEL || it.status == TranscriptStatus.FAILED
                            },
                            batteryUnrestricted = batteryOk,
                            freeBytes = storage.freeBytes,
                            usedBytes = records.sumOf { it.sizeBytes },
                            folder = folderPath,
                            version = version,
                        ),
                        actions = SettingsActions(
                            update = { change ->
                                val before = appSettings.current
                                appSettings.update(change)
                                val after = appSettings.current
                                if (after.transcribeOnlyWhileCharging != before.transcribeOnlyWhileCharging) {
                                    TranscriptionWorker.restartQueue(context)
                                }
                                // Switched to a model that is already downloaded? Recordings that were
                                // waiting for a model are transcribed with it now.
                                if (Transcribers.currentKey(context, after) != Transcribers.currentKey(context, before)) {
                                    SpeechModels.requeueWaiting(context)
                                }
                            },
                            download = { model -> SpeechModels.download(context, app.appScope, model) },
                            importZip = { code ->
                                importCode = code
                                zipPicker.launch(
                                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
                                )
                            },
                            removeModel = { code -> SpeechModels.remove(context, code) },
                            downloadWhisper = { model -> WhisperModels.download(context, app.appScope, model) },
                            removeWhisper = { id -> WhisperModels.remove(context, id) },
                            transcribeWaiting = { TranscriptionWorker.enqueueAllWaiting(context) },
                            fixBattery = { SystemActions.requestIgnoreBatteryOptimizations(context) },
                            openPhoneMakerTips = { SystemActions.openUrl(context, "https://dontkillmyapp.com") },
                        ),
                        calls = CallsUpdatesState(
                            importCalls = settings.importCallRecordings,
                            callPermissionGranted = callPermission,
                            callScanResult = callScanResult,
                            versionName = version,
                            update = updateState,
                            installNeedsPermission = installNeedsPermission,
                        ),
                        callActions = CallsUpdatesActions(
                            setImportCalls = { on ->
                                if (!on) {
                                    appSettings.update { it.copy(importCallRecordings = false) }
                                } else if (CallImporter.hasPermission(context)) {
                                    appSettings.update {
                                        it.copy(importCallRecordings = true, callImportSinceMs = System.currentTimeMillis())
                                    }
                                    CallImporter.scheduleScan(context)
                                } else {
                                    callPermissionLauncher.launch(CallImporter.permission())
                                }
                            },
                            scanCallsNow = { CallImporter.scheduleScan(context) },
                            openAppInfo = { SystemActions.openAppSettings(context) },
                            checkForUpdates = { Updater.check(context, app.appScope) },
                            downloadUpdate = { info -> Updater.download(context, app.appScope, info) },
                            installUpdate = { file -> installNeedsPermission = !Updater.install(context, file) },
                            reportProblem = { SystemActions.openUrl(context, Updater.feedbackUrl(context, true)) },
                            suggestIdea = { SystemActions.openUrl(context, Updater.feedbackUrl(context, false)) },
                        ),
                    )
                }
            }
        }
    }

    // Shown once, right after the first Start, if battery optimisation is still on.
    if (showBatteryDialog) {
        AlertDialog(
            onDismissRequest = {
                showBatteryDialog = false
                appSettings.update { it.copy(batteryTipShown = true) }
            },
            icon = { Icon(Icons.Rounded.BatteryAlert, null) },
            title = { Text("Keep listening with the screen off") },
            text = {
                Text(
                    "To save battery, Android puts apps to sleep when the screen is off — that would " +
                        "stop VoiceLogger after a while.\n\nOn the next screen choose \"Allow\" so " +
                        "VoiceLogger can keep listening all day. (It still only saves audio when someone speaks.)"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBatteryDialog = false
                    appSettings.update { it.copy(batteryTipShown = true) }
                    SystemActions.requestIgnoreBatteryOptimizations(context)
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBatteryDialog = false
                    appSettings.update { it.copy(batteryTipShown = true) }
                }) { Text("Not now") }
            },
        )
    }
}

private fun appVersion(context: Context): String = try {
    @Suppress("DEPRECATION")
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
} catch (e: Exception) {
    ""
}
