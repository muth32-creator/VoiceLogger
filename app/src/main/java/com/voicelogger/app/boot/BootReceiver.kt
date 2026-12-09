package com.voicelogger.app.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.voicelogger.app.core.AppSettings
import com.voicelogger.app.core.Notifications
import com.voicelogger.app.recorder.RecorderService

/**
 * Runs after the phone restarts (only does something if "Resume after phone restart"
 * is ON in Settings and the recorder was running before), and after VoiceLogger has
 * updated itself (if it was listening before the update).
 *
 * • Android 8–10: listening restarts automatically.
 * • Android 11 and newer: Android does not allow an app to switch the microphone on
 *   by itself after a reboot (privacy rule). We show a notification instead —
 *   one tap on it and listening resumes.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val settings = AppSettings.get(context).current
        when (action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> if (!settings.wasRunning) return
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.QUICKBOOT_POWERON" ->
                if (!settings.autoStartOnBoot || !settings.wasRunning) return
            else -> return
        }

        if (Build.VERSION.SDK_INT >= 30) {
            Notifications.resumePrompt(context)
        } else {
            try {
                RecorderService.start(context)
            } catch (e: Exception) {
                Notifications.resumePrompt(context)
            }
        }
    }
}
