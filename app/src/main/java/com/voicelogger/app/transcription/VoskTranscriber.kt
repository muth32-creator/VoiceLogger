package com.voicelogger.app.transcription

import com.voicelogger.app.audio.AudioDecoder
import com.voicelogger.app.storage.TranscriptLine
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.Closeable
import java.io.File

/**
 * Offline speech-to-text with Vosk (runs fully on the phone, no internet).
 *
 * It decodes the saved .m4a back to raw audio, feeds it to the recogniser and
 * reports finished lines as it goes. Each report also says how far into the file
 * we are, so an interrupted job can resume where it stopped.
 */
class VoskTranscriber(modelDir: File) : Closeable {

    init {
        LibVosk.setLogLevel(LogLevel.WARNINGS)
    }

    private val model = Model(modelDir.absolutePath)

    /**
     * @param startSample skip this many samples (resume after an interruption)
     * @param onLines     called with new lines + total samples processed so far + sample rate
     * @param isCancelled return true to stop early
     */
    fun transcribe(
        audio: File,
        startSample: Long,
        onLines: (lines: List<TranscriptLine>, samplesDone: Long, sampleRate: Int) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        var recognizer: Recognizer? = null
        var sampleRate = 16_000
        var consumed = 0L           // decoded samples seen so far (including skipped ones)
        var scratch = ShortArray(0)
        val baseOffsetMs: () -> Long = { startSample * 1000 / sampleRate }

        try {
            AudioDecoder.decode(
                file = audio,
                onFormat = { rate ->
                    sampleRate = rate
                    recognizer = Recognizer(model, rate.toFloat()).apply { setWords(true) }
                },
                onPcm = { samples, count ->
                    val rec = recognizer
                    if (rec != null && consumed + count > startSample) {
                        // Skip the part that was already transcribed before an interruption.
                        val skip = if (consumed < startSample) (startSample - consumed).toInt() else 0
                        val n = count - skip
                        val data = if (skip == 0) {
                            samples
                        } else {
                            if (scratch.size < n) scratch = ShortArray(n)
                            System.arraycopy(samples, skip, scratch, 0, n)
                            scratch
                        }
                        val utteranceFinished = rec.acceptWaveForm(data, n)
                        consumed += count
                        if (utteranceFinished) {
                            onLines(LineGrouper.group(parseWords(rec.result), baseOffsetMs()), consumed, sampleRate)
                        }
                    } else {
                        consumed += count
                    }
                },
                isCancelled = isCancelled,
            )
            val rec = recognizer
            if (rec != null && !isCancelled()) {
                onLines(LineGrouper.group(parseWords(rec.finalResult), baseOffsetMs()), consumed, sampleRate)
            }
        } finally {
            recognizer?.close()
        }
    }

    /** Vosk returns JSON like {"result":[{"word":"hello","start":0.42,"end":0.81,...}], "text":"hello"} */
    private fun parseWords(json: String): List<Word> {
        val array = JSONObject(json).optJSONArray("result") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val w = array.getJSONObject(i)
            val text = w.optString("word")
            if (text.isBlank() || text == "[unk]") null
            else Word(text, w.optDouble("start", 0.0), w.optDouble("end", 0.0))
        }
    }

    override fun close() {
        model.close()
    }
}
