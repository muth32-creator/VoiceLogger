package com.voicelogger.app.transcription

import com.voicelogger.app.storage.TranscriptLine

/** One recognised word with its start/end time in seconds (from the recogniser). */
data class Word(val text: String, val startSec: Double, val endSec: Double)

/**
 * Groups recognised words into readable lines for the .txt file.
 *
 * A new line starts when:
 *   • there is a pause of more than 1 second between two words, or
 *   • the current line is longer than 12 seconds, or
 *   • the current line already has 22 words.
 *
 * Each line remembers when its first word was spoken, so the app can print the
 * real clock time in front of it: "[07:39:22] Yes, I'm here."
 */
object LineGrouper {
    private const val MAX_PAUSE_SEC = 1.0
    private const val MAX_LINE_SEC = 12.0
    private const val MAX_WORDS = 22

    /** @param baseOffsetMs added to every time (used when resuming half-way through a file) */
    fun group(words: List<Word>, baseOffsetMs: Long): List<TranscriptLine> {
        val lines = mutableListOf<TranscriptLine>()
        var current = mutableListOf<Word>()

        fun flush() {
            if (current.isEmpty()) return
            val text = current.joinToString(" ") { it.text }.replaceFirstChar { it.uppercase() }
            lines += TranscriptLine(
                offsetMs = baseOffsetMs + (current.first().startSec * 1000).toLong(),
                endMs = baseOffsetMs + (current.last().endSec * 1000).toLong(),
                text = text,
            )
            current = mutableListOf()
        }

        for (word in words) {
            if (current.isNotEmpty()) {
                val pause = word.startSec - current.last().endSec
                val length = word.endSec - current.first().startSec
                if (pause > MAX_PAUSE_SEC || length > MAX_LINE_SEC || current.size >= MAX_WORDS) flush()
            }
            current += word
        }
        flush()
        return lines
    }
}
