package com.voicelogger.app.storage

import com.voicelogger.app.core.Formats
import org.json.JSONArray
import org.json.JSONObject

/** Where a recording's transcript currently stands. */
enum class TranscriptStatus {
    PENDING,   // waiting in the background queue
    RUNNING,   // being transcribed right now
    DONE,      // finished, has lines
    EMPTY,     // finished, but no words were recognised
    NO_MODEL,  // no speech model installed for the chosen language
    FAILED,    // something went wrong (see error)
}

/** One line of the transcript. [offsetMs] is measured from the first sample of the audio file. */
data class TranscriptLine(
    val offsetMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Everything the app knows about one saved recording ("voice session").
 * Stored as a small JSON file in the app's private folder (see SessionIndex).
 */
data class SessionRecord(
    val id: String,               // e.g. "2026-12-09_07-39-15"
    val audioPath: String,        // …/Documents/VoiceLogger/2026-12-09/2026-12-09_07-39-15.m4a
    val textPath: String,         // same name, .txt
    val audioStartMs: Long,       // real clock time of the first audio sample (2 s pre-roll)
    val voiceStartMs: Long,       // real clock time the voice started  → "Recording started"
    val endMs: Long,              // real clock time of the last audio sample → "Recording ended"
    val sizeBytes: Long,
    val language: String,
    val status: TranscriptStatus,
    val progress: Int = 0,        // 0–100 while RUNNING
    val lines: List<TranscriptLine> = emptyList(),
    val error: String? = null,
    /** KIND_VOICE (normal recording) or KIND_CALL (phone call). */
    val kind: String = KIND_VOICE,
    /** For calls: who it was with, e.g. "John (98765 43210)", if known. */
    val title: String? = null,
) {
    val isCall: Boolean get() = kind == KIND_CALL

    /** "Recording ended" minus "Recording started", as shown in the .txt file. */
    val durationMs: Long get() = (endMs - voiceStartMs).coerceAtLeast(0)

    /** Real length of the audio file (includes the 2 s pre-roll). */
    val audioDurationMs: Long get() = (endMs - audioStartMs).coerceAtLeast(0)

    val day: String get() = Formats.day(voiceStartMs)

    /** Real clock time when [line] was spoken. */
    fun clockTimeOf(line: TranscriptLine): Long = audioStartMs + line.offsetMs

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("audioPath", audioPath)
        put("textPath", textPath)
        put("audioStartMs", audioStartMs)
        put("voiceStartMs", voiceStartMs)
        put("endMs", endMs)
        put("sizeBytes", sizeBytes)
        put("language", language)
        put("status", status.name)
        put("progress", progress)
        put("error", error ?: JSONObject.NULL)
        put("kind", kind)
        put("title", title ?: JSONObject.NULL)
        put("lines", JSONArray().apply {
            lines.forEach { put(JSONObject().put("o", it.offsetMs).put("e", it.endMs).put("t", it.text)) }
        })
    }

    companion object {
        const val KIND_VOICE = "voice"
        const val KIND_CALL = "call"

        fun fromJson(o: JSONObject): SessionRecord {
            val arr = o.optJSONArray("lines") ?: JSONArray()
            val lines = (0 until arr.length()).map { i ->
                val l = arr.getJSONObject(i)
                TranscriptLine(l.getLong("o"), l.optLong("e", l.getLong("o")), l.getString("t"))
            }
            return SessionRecord(
                id = o.getString("id"),
                audioPath = o.getString("audioPath"),
                textPath = o.getString("textPath"),
                audioStartMs = o.getLong("audioStartMs"),
                voiceStartMs = o.getLong("voiceStartMs"),
                endMs = o.getLong("endMs"),
                sizeBytes = o.optLong("sizeBytes", 0),
                language = o.optString("language", "en-us"),
                status = runCatching { TranscriptStatus.valueOf(o.getString("status")) }
                    .getOrDefault(TranscriptStatus.PENDING),
                progress = o.optInt("progress", 0),
                lines = lines,
                error = if (o.isNull("error")) null else o.optString("error"),
                kind = o.optString("kind", KIND_VOICE),
                title = if (o.isNull("title")) null else o.optString("title"),
            )
        }
    }
}
