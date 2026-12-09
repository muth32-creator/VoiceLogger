package com.voicelogger.app.recorder

import android.content.Context
import android.media.AudioManager
import android.os.Build

/**
 * Detects phone calls (and VoIP calls like WhatsApp or Meet) WITHOUT needing the
 * "phone" permission: during any call, Android switches the audio system into a
 * call mode. While that is the case the recorder releases the microphone.
 */
class CallMonitor(context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    fun isInCall(): Boolean {
        val mode = audioManager.mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) return true
        if (Build.VERSION.SDK_INT >= 30 && mode == AudioManager.MODE_CALL_SCREENING) return true
        if (Build.VERSION.SDK_INT >= 33 &&
            (mode == AudioManager.MODE_CALL_REDIRECT || mode == AudioManager.MODE_COMMUNICATION_REDIRECT)
        ) return true
        return false
    }
}
