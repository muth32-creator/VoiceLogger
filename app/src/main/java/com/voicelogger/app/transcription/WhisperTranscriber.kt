package com.voicelogger.app.transcription

import android.content.Context
import com.voicelogger.app.audio.AudioConfig
import com.voicelogger.app.audio.AudioDecoder
import com.voicelogger.app.audio.Resampler
import com.voicelogger.app.audio.SileroVad
import com.voicelogger.app.storage.TranscriptLine
import java.io.Closeable
import java.io.File

/**
 * AI speech-to-text with OpenAI Whisper (whisper.cpp), fully on the phone.
 *
 *   audio file → decode → 16 kHz → Silero voice detector → only the speech parts,
 *   packed into ≤ 28 s pieces (SpeechBatcher) → Whisper → sentences with punctuation,
 *   each with the real time it was spoken.
 */
class WhisperTranscriber(context: Context, modelFile: File) : Closeable {

    private val whisper = WhisperContext(modelFile.absolutePath)
    private val vad = SileroVad(context)
    private val threads = pickThreadCount()

    /**
     * @param startSample skip this many 16 kHz samples (resume after an interruption)
     * @param language "auto", "en", "ta"
     * @param translate true = English text whatever the spoken language
     * @param onLines new lines + how far (16 kHz samples) the file is done + the sample rate
     */
    fun transcribe(
        audio: File,
        startSample: Long,
        language: String,
        translate: Boolean,
        onLines: (lines: List<TranscriptLine>, samplesDone: Long, sampleRate: Int) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        vad.reset()
        val pipeline = WhisperPipeline(
            whisper = whisper,
            language = language,
            translate = translate,
            threads = threads,
            speechProbability = vad::processFloat,
            startSample = startSample,
            onLines = onLines,
            isCancelled = isCancelled,
            sampleRate = AudioConfig.SAMPLE_RATE,
            frameSize = AudioConfig.FRAME_SAMPLES,
        )
        var resampler: Resampler? = null
        AudioDecoder.decode(
            file = audio,
            onFormat = { inRate -> resampler = Resampler(inRate, AudioConfig.SAMPLE_RATE) },
            onPcm = { samples, count -> resampler?.process(samples, count, pipeline::addAudio) },
            isCancelled = isCancelled,
        )
        if (isCancelled()) return
        pipeline.finish()
    }

    override fun close() {
        whisper.close()
        vad.close()
    }

    private companion object {
        /**
         * Whisper is fastest when it only uses the phone's fast ("big") processor cores:
         * the slow ("little") cores make the fast ones wait. Counts the cores whose top
         * speed is above the slowest core's, and uses 2 to 4 of them.
         */
        fun pickThreadCount(): Int {
            val n = Runtime.getRuntime().availableProcessors()
            val maxFreqs = (0 until n).mapNotNull { cpu ->
                try {
                    File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLongOrNull()
                } catch (e: Exception) {
                    null
                }
            }
            val big = if (maxFreqs.size == n && maxFreqs.isNotEmpty()) {
                val slowest = maxFreqs.min()
                maxFreqs.count { it > slowest }.takeIf { it > 0 } ?: n
            } else {
                n / 2
            }
            return big.coerceIn(2, 4)
        }
    }
}
