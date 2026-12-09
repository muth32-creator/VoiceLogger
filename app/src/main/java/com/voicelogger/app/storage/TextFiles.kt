package com.voicelogger.app.storage

import android.content.Context
import android.util.Log
import com.voicelogger.app.core.Formats
import java.io.File

/**
 * Writes the human-readable text files next to each recording.
 *
 * Transcript file (same name as the audio, .txt):
 *
 *   Recording started: 09-Dec-2026 07:39:15
 *   Recording ended:   09-Dec-2026 07:52:40
 *   Duration: 13 min 25 s
 *   ----
 *   [07:39:15] Hello, are you there?
 *   [07:39:22] Yes, I'm here.
 *
 * Every line carries the REAL clock time the words were spoken.
 *
 * Daily log (one per day, e.g. 2026-12-09_log.txt) lists every session of that day.
 */
object TextFiles {

    fun transcriptText(record: SessionRecord): String = buildString {
        append("Recording started: ").append(Formats.headerDateTime(record.voiceStartMs)).append('\n')
        append("Recording ended:   ").append(Formats.headerDateTime(record.endMs)).append('\n')
        append("Duration: ").append(Formats.durationLong(record.durationMs)).append('\n')
        if (record.isCall) {
            append("Type: Phone call").append(record.title?.let { " - $it" } ?: "").append('\n')
        }
        append("----\n")
        when (record.status) {
            TranscriptStatus.PENDING, TranscriptStatus.RUNNING ->
                append("(Transcribing in the background... this file updates automatically when done.)\n")

            TranscriptStatus.NO_MODEL ->
                append("(No transcript yet: no offline speech model is installed for this language.\n")
                    .append(" Open VoiceLogger > Settings > Speech-to-text to download one;\n")
                    .append(" this file will be updated automatically.)\n")

            TranscriptStatus.EMPTY -> append("(No words were recognised in this recording.)\n")

            TranscriptStatus.FAILED ->
                append("(Transcription failed: ").append(record.error ?: "unknown error").append(")\n")

            TranscriptStatus.DONE -> record.lines.forEach { line ->
                append('[').append(Formats.clock(record.clockTimeOf(line))).append("] ")
                    .append(line.text).append('\n')
            }
        }
    }

    /** (Re)writes the .txt file for [record]. */
    fun writeTranscript(context: Context, record: SessionRecord) {
        try {
            val file = File(record.textPath)
            file.parentFile?.mkdirs()
            file.writeText(transcriptText(record))
            StoragePaths.scan(context, file)
        } catch (e: Exception) {
            Log.e("TextFiles", "Could not write ${record.textPath}", e)
        }
    }

    /** Adds one line for [record] to that day's log file. */
    fun appendDailyLog(context: Context, record: SessionRecord) {
        val log = StoragePaths.dailyLogFile(context, record.day)
        // A log left behind by an earlier installation of the app can't be edited
        // (Android privacy rule), so fall back to a second log file for that day.
        if (!appendTo(context, log, record)) {
            appendTo(context, File(log.parentFile, "${record.day}_log_2.txt"), record)
        }
    }

    private fun appendTo(context: Context, log: File, record: SessionRecord): Boolean {
        return try {
            if (!log.exists()) {
                log.writeText(
                    "VoiceLogger daily log - ${Formats.headerDate(record.voiceStartMs)}\n\n" +
                        "Start      End        Duration          File\n" +
                        "--------   --------   ---------------   ------------------------------\n"
                )
            }
            val line = "%-8s   %-8s   %-15s   %s%s\n".format(
                Formats.clock(record.voiceStartMs),
                Formats.clock(record.endMs),
                Formats.durationLong(record.durationMs),
                File(record.audioPath).name,
                if (record.isCall) "   [phone call${record.title?.let { ": $it" } ?: ""}]" else "",
            )
            log.appendText(line)
            StoragePaths.scan(context, log)
            true
        } catch (e: Exception) {
            Log.e("TextFiles", "Could not update daily log ${log.name}", e)
            false
        }
    }
}
