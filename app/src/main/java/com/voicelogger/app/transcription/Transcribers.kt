package com.voicelogger.app.transcription

import android.content.Context
import com.voicelogger.app.core.Settings

/**
 * Which speech-to-text engine/settings a recording is (or was) transcribed with.
 * Stored in SessionRecord.language as a short "key":
 *   • Vosk:    "en-us", "en-in", "ta"
 *   • Whisper: "whisper/small/auto", "whisper/turbo/ta/translate", …
 */
data class WhisperKey(val model: String, val language: String, val translate: Boolean) {
    fun encode() = "whisper/$model/$language" + if (translate) "/translate" else ""

    companion object {
        fun parse(key: String): WhisperKey {
            val p = key.split('/')
            return WhisperKey(
                model = p.getOrNull(1) ?: "small",
                language = p.getOrNull(2) ?: "auto",
                translate = p.getOrNull(3) == "translate",
            )
        }
    }
}

object Transcribers {
    fun isWhisper(key: String) = key.startsWith("whisper/")

    /** The key for new recordings, from the current Settings. */
    fun currentKey(context: Context, s: Settings): String =
        if (s.engine == Settings.ENGINE_WHISPER && WhisperModels.isSupported(context)) {
            WhisperKey(s.whisperModel, s.whisperLanguage, s.whisperTranslate).encode()
        } else {
            s.language
        }

    fun languageLabel(code: String) = when (code) {
        "auto" -> "Auto-detect"
        "en" -> "English"
        "ta" -> "Tamil"
        else -> code
    }

    /** e.g. "Whisper AI · Small · Auto-detect" or "Vosk · English (India)". */
    fun label(key: String): String =
        if (isWhisper(key)) {
            val k = WhisperKey.parse(key)
            "Whisper AI · ${WhisperModels.byId(k.model).label.substringBefore(" (")} · " +
                languageLabel(k.language) + if (k.translate) " → English" else ""
        } else {
            "Vosk · " + SpeechModels.byCode(key).label
        }

    /** Is the model needed for [key] on the phone? */
    fun isModelReady(context: Context, key: String): Boolean =
        if (isWhisper(key)) WhisperModels.isInstalled(context, WhisperKey.parse(key).model)
        else SpeechModels.isInstalled(context, key)
}
