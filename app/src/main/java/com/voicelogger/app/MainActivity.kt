package com.voicelogger.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.voicelogger.app.ui.AppRoot
import com.voicelogger.app.ui.theme.VoiceLoggerTheme

/**
 * The only Activity. It just hosts the Compose UI (see ui/AppRoot.kt).
 */
class MainActivity : ComponentActivity() {

    /** Increased when the user taps the "Tap to resume listening" notification. */
    private var resumeRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            VoiceLoggerTheme {
                AppRoot(resumeRequest = resumeRequest)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RESUME_LISTENING, false) == true) {
            intent.removeExtra(EXTRA_RESUME_LISTENING)
            resumeRequest++
        }
    }

    companion object {
        const val EXTRA_RESUME_LISTENING = "resume_listening"
    }
}
