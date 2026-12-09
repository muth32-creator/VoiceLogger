package com.voicelogger.app.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Everything the user can change on the Settings screen. */
data class Settings(
    /** Chunk length while listening AND the silence that ends a recording (seconds). */
    val silenceSeconds: Int = 30,
    /** Voice detection sensitivity, 0 (strict) … 100 (very sensitive). */
    val sensitivity: Int = 50,
    /** Speech must last this long in a row to count as voice (milliseconds). */
    val minSpeechMs: Int = 300,
    /** Speech-to-text language/model code, see SpeechModels. */
    val language: String = "en-us",
    /** Keep at least this much storage free (MB). */
    val storageLimitMb: Int = 500,
    /** Delete the oldest recordings automatically when storage is low. */
    val autoDeleteOldest: Boolean = true,
    /** Offer to resume listening after the phone restarts. */
    val autoStartOnBoot: Boolean = false,
    /** Internal: was the recorder running (used after reboot / crash). */
    val wasRunning: Boolean = false,
    /** Internal: the battery-optimisation explanation was shown once. */
    val batteryTipShown: Boolean = false,
    /** Add the call recordings made by the phone's own dialer app. */
    val importCallRecordings: Boolean = false,
    /** Internal: only dialer recordings newer than this are imported. */
    val callImportSinceMs: Long = 0L,
    /** Experimental: keep the microphone on during calls (needs the accessibility switch). */
    val recordCallsWithMic: Boolean = false,
    /** Internal: when the app last checked GitHub for a new version. */
    val lastUpdateCheckMs: Long = 0L,
    /** Speech-to-text engine: ENGINE_WHISPER (AI, best) or ENGINE_VOSK (small, fast). */
    val engine: String = ENGINE_WHISPER,
    /** Whisper model: "base", "small" or "turbo". */
    val whisperModel: String = "small",
    /** Whisper language: "auto", "en" or "ta". */
    val whisperLanguage: String = "auto",
    /** Whisper: write English text whatever language was spoken. */
    val whisperTranslate: Boolean = false,
    /** Run speech-to-text only while the phone is charging (saves battery). */
    val transcribeOnlyWhileCharging: Boolean = false,
) {
    companion object {
        const val ENGINE_WHISPER = "whisper"
        const val ENGINE_VOSK = "vosk"
    }

    /**
     * Converts the 0–100 sensitivity slider into the Silero probability threshold.
     * 50 → 0.50 (Silero's recommended default), 0 → 0.80 (strict), 100 → 0.20 (sensitive).
     */
    val vadThreshold: Float
        get() = (0.8f - 0.006f * sensitivity).coerceIn(0.15f, 0.9f)
}

/**
 * Stores [Settings] in SharedPreferences and publishes changes as a StateFlow,
 * so the screens and the recorder see new values immediately.
 */
class AppSettings private constructor(context: Context) {

    private val prefs = context.getSharedPreferences("voicelogger_settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    val flow: StateFlow<Settings> = state.asStateFlow()
    val current: Settings get() = state.value

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val newValue = change(state.value)
        prefs.edit()
            .putInt("silenceSeconds", newValue.silenceSeconds)
            .putInt("sensitivity", newValue.sensitivity)
            .putInt("minSpeechMs", newValue.minSpeechMs)
            .putString("language", newValue.language)
            .putInt("storageLimitMb", newValue.storageLimitMb)
            .putBoolean("autoDeleteOldest", newValue.autoDeleteOldest)
            .putBoolean("autoStartOnBoot", newValue.autoStartOnBoot)
            .putBoolean("wasRunning", newValue.wasRunning)
            .putBoolean("batteryTipShown", newValue.batteryTipShown)
            .putBoolean("importCallRecordings", newValue.importCallRecordings)
            .putLong("callImportSinceMs", newValue.callImportSinceMs)
            .putBoolean("recordCallsWithMic", newValue.recordCallsWithMic)
            .putLong("lastUpdateCheckMs", newValue.lastUpdateCheckMs)
            .putString("engine", newValue.engine)
            .putString("whisperModel", newValue.whisperModel)
            .putString("whisperLanguage", newValue.whisperLanguage)
            .putBoolean("whisperTranslate", newValue.whisperTranslate)
            .putBoolean("transcribeOnlyWhileCharging", newValue.transcribeOnlyWhileCharging)
            .apply()
        state.value = newValue
    }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            silenceSeconds = prefs.getInt("silenceSeconds", d.silenceSeconds),
            sensitivity = prefs.getInt("sensitivity", d.sensitivity),
            minSpeechMs = prefs.getInt("minSpeechMs", d.minSpeechMs),
            language = prefs.getString("language", d.language) ?: d.language,
            storageLimitMb = prefs.getInt("storageLimitMb", d.storageLimitMb),
            autoDeleteOldest = prefs.getBoolean("autoDeleteOldest", d.autoDeleteOldest),
            autoStartOnBoot = prefs.getBoolean("autoStartOnBoot", d.autoStartOnBoot),
            wasRunning = prefs.getBoolean("wasRunning", d.wasRunning),
            batteryTipShown = prefs.getBoolean("batteryTipShown", d.batteryTipShown),
            importCallRecordings = prefs.getBoolean("importCallRecordings", d.importCallRecordings),
            callImportSinceMs = prefs.getLong("callImportSinceMs", d.callImportSinceMs),
            recordCallsWithMic = prefs.getBoolean("recordCallsWithMic", d.recordCallsWithMic),
            lastUpdateCheckMs = prefs.getLong("lastUpdateCheckMs", d.lastUpdateCheckMs),
            engine = prefs.getString("engine", d.engine) ?: d.engine,
            whisperModel = prefs.getString("whisperModel", d.whisperModel) ?: d.whisperModel,
            whisperLanguage = prefs.getString("whisperLanguage", d.whisperLanguage) ?: d.whisperLanguage,
            whisperTranslate = prefs.getBoolean("whisperTranslate", d.whisperTranslate),
            transcribeOnlyWhileCharging = prefs.getBoolean("transcribeOnlyWhileCharging", d.transcribeOnlyWhileCharging),
        )
    }

    companion object {
        @Volatile private var instance: AppSettings? = null

        fun get(context: Context): AppSettings =
            instance ?: synchronized(this) {
                instance ?: AppSettings(context.applicationContext).also { instance = it }
            }
    }
}
