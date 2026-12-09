package com.voicelogger.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.voicelogger.app.storage.SessionRecord
import java.io.File

/** Small helpers that open Android system screens. */
object SystemActions {

    fun hasPermission(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun micGranted(context: Context) = hasPermission(context, Manifest.permission.RECORD_AUDIO)

    fun notificationsGranted(context: Context) =
        Build.VERSION.SDK_INT < 33 || hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)

    /** Storage permission only exists (and is only needed) on Android 8–10. */
    fun storageGranted(context: Context) =
        Build.VERSION.SDK_INT > 29 || hasPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    /** The runtime permissions still missing before listening can start. */
    fun missingPermissions(context: Context): Array<String> = buildList {
        if (!micGranted(context)) add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && !notificationsGranted(context)) add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT <= 29 && !storageGranted(context)) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }.toTypedArray()

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /**
     * Asks Android to stop putting VoiceLogger to sleep (needed for 24-hour listening).
     * Shows the system "Allow app to always run in background?" dialog.
     */
    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )
        if (!tryStart(context, direct)) {
            tryStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /** Opens this app's page in Android settings (to allow a refused permission). */
    fun openAppSettings(context: Context) {
        tryStart(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
    }

    fun openAccessibilitySettings(context: Context) {
        tryStart(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (!tryStart(context, intent)) openAppSettings(context)
    }

    fun openUrl(context: Context, url: String) {
        tryStart(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** Shares the audio file and its transcript with any app (WhatsApp, Gmail, Drive…). */
    fun shareRecording(context: Context, record: SessionRecord) {
        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList<Uri>()
        for (file in listOf(File(record.audioPath), File(record.textPath))) {
            if (!file.exists()) continue
            try {
                uris += FileProvider.getUriForFile(context, authority, file)
            } catch (e: IllegalArgumentException) {
                // File outside the shared folders: skip it.
            }
        }
        if (uris.isEmpty()) {
            Toast.makeText(context, "The files of this recording were not found", Toast.LENGTH_SHORT).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Recording ${record.id}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        tryStart(context, Intent.createChooser(send, "Share recording"))
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }
}
