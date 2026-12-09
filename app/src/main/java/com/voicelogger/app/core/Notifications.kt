package com.voicelogger.app.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.voicelogger.app.MainActivity
import com.voicelogger.app.R
import com.voicelogger.app.recorder.RecorderService

/**
 * All notifications in one place.
 *
 *  • "Listening" channel (quiet): the permanent notification that keeps the
 *    recorder alive. Android requires it for a foreground service.
 *  • "Alerts" channel: low-storage warnings and "tap to resume" after a reboot.
 */
object Notifications {
    const val CHANNEL_LISTENING = "listening"
    const val CHANNEL_ALERTS = "alerts"

    const val ID_RECORDER = 1
    const val ID_STORAGE = 2
    const val ID_RESUME = 3

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LISTENING, "Listening status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows that VoiceLogger is listening for voices"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Low storage warnings and reminders"
            }
        )
    }

    private fun openAppIntent(context: Context, resume: Boolean = false): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_RESUME_LISTENING, resume)
        return PendingIntent.getActivity(
            context, if (resume) 1 else 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * The ongoing notification shown while the recorder runs.
     * @param sessionStartMs when recording, the clock time it started (shows a live timer)
     */
    fun recorder(context: Context, title: String, text: String, sessionStartMs: Long = 0L): Notification {
        val stopIntent = PendingIntent.getService(
            context, 2,
            Intent(context, RecorderService::class.java).setAction(RecorderService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(context, CHANNEL_LISTENING)
            .setSmallIcon(R.drawable.ic_stat_voicelogger)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent(context))
            .setShowWhen(sessionStartMs > 0)
            .setWhen(if (sessionStartMs > 0) sessionStartMs else System.currentTimeMillis())
            .setUsesChronometer(sessionStartMs > 0)
            .addAction(
                Notification.Action.Builder(null, "Stop", stopIntent).build()
            )
            .build()
    }

    fun updateRecorder(context: Context, notification: Notification) {
        context.getSystemService(NotificationManager::class.java).notify(ID_RECORDER, notification)
    }

    fun storageWarning(context: Context, text: String) {
        val n = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_voicelogger)
            .setContentTitle("Storage is low")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_STORAGE, n)
    }

    /**
     * Shown after a reboot (or if Android refused to restart the recorder in the
     * background). Android 11+ only lets an app use the microphone if the user
     * started it, so one tap is needed.
     */
    fun resumePrompt(context: Context) {
        val n = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_voicelogger)
            .setContentTitle("VoiceLogger is paused")
            .setContentText("Tap to resume listening")
            .setContentIntent(openAppIntent(context, resume = true))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_RESUME, n)
    }

    fun cancelResumePrompt(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_RESUME)
    }
}
