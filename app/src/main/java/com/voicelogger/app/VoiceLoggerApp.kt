package com.voicelogger.app

import android.app.Application
import android.os.Build
import com.voicelogger.app.core.Notifications
import com.voicelogger.app.storage.SessionIndex
import com.voicelogger.app.storage.StorageGuard
import com.voicelogger.app.transcription.SpeechModels
import com.voicelogger.app.transcription.WhisperModels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Runs once when the app process starts (before any screen or service).
 */
class VoiceLoggerApp : Application() {

    /** For background jobs that must outlive a screen (e.g. model downloads). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // The Whisper AI process (":stt", WhisperService) needs none of the start-up work.
        if (!isMainProcess()) return
        Notifications.createChannels(this)
        appScope.launch(Dispatchers.IO) {
            SessionIndex.get(this@VoiceLoggerApp).dropMissingFiles()
            // A model bundled in app/src/main/assets/models/ is unpacked on first start.
            SpeechModels.all.forEach { SpeechModels.ensureReady(this@VoiceLoggerApp, it.code) }
            SpeechModels.refreshInstalled(this@VoiceLoggerApp)
            WhisperModels.refreshInstalled(this@VoiceLoggerApp)
            WhisperModels.cleanUpOldPartials(this@VoiceLoggerApp)
            StorageGuard.refresh(this@VoiceLoggerApp)
        }
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            getProcessName()
        } else {
            try {
                File("/proc/self/cmdline").readText().substringBefore('\u0000').trim()
            } catch (e: Exception) {
                packageName
            }
        }
        return name == packageName
    }
}
