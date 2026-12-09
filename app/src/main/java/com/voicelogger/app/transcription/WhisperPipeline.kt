package com.voicelogger.app.transcription

import com.voicelogger.app.storage.TranscriptLine

/**
 * The heart of Whisper transcription, in plain Kotlin (no Android code), so the
 * automatic self-test on GitHub runs exactly this code on a PC with a real model.
 *
 *   16 kHz audio → 512-sample frames → voice detector → SpeechBatcher (speech only,
 *   ≤ 28 s pieces) → Whisper → sentences with their real position in the recording.
 *
 * @param speechProbability the voice detector: 0…1 for one 512-sample frame
 * @param startSample skip this many samples (resuming after an interruption)
 * @param onLines new lines + how far (in samples) the recording is finished + sample rate
 */
class WhisperPipeline(
    private val whisper: WhisperContext,
    private val language: String,
    private val translate: Boolean,
    private val threads: Int,
    private val speechProbability: (FloatArray) -> Float,
    startSample: Long,
    private val onLines: (lines: List<TranscriptLine>, samplesDone: Long, sampleRate: Int) -> Unit,
    private val isCancelled: () -> Boolean = { false },
    private val sampleRate: Int = 16_000,
    frameSize: Int = 512,
) {
    private val batcher = SpeechBatcher(onBatch = ::transcribeBatch, sampleRate = sampleRate, frameSize = frameSize)
    private val frame = FloatArray(frameSize)
    private var fill = 0
    private var toDrop = startSample

    /** Language Whisper heard in the last piece ("en", "ta", …). */
    val lastLanguage: String get() = whisper.lastLanguage

    init {
        batcher.skip(startSample)
    }

    /** Feed 16 kHz audio (-1…1), in order, in blocks of any size. */
    fun addAudio(buf: FloatArray, n: Int) {
        var i = 0
        if (toDrop > 0) {
            val d = minOf(toDrop, n.toLong()).toInt()
            toDrop -= d
            i = d
        }
        while (i < n) {
            val take = minOf(frame.size - fill, n - i)
            System.arraycopy(buf, i, frame, fill, take)
            fill += take
            i += take
            if (fill == frame.size) {
                batcher.addFrame(frame, frame.size, speechProbability(frame))
                fill = 0
            }
        }
    }

    /** End of the recording: transcribes what is left. */
    fun finish() {
        if (fill > 0) {
            frame.fill(0f, fill, frame.size)
            batcher.addFrame(frame, fill, speechProbability(frame))
            fill = 0
        }
        batcher.finish()
        if (!isCancelled()) onLines(emptyList(), batcher.position, sampleRate)
    }

    private fun transcribeBatch(batch: SpeechBatcher.Batch) {
        if (isCancelled()) return
        val segments = try {
            whisper.transcribe(batch.samples, language, translate, threads)
        } catch (e: IllegalStateException) {
            if (isCancelled()) return // we asked Whisper to stop (WhisperLib.requestAbort)
            throw e
        }
        val lines = segments
            .filterNot { WhisperContext.isJunk(it.text) }
            .map { seg ->
                val start = batch.toOriginal(seg.startMs * sampleRate / 1000)
                val end = batch.toOriginal(seg.endMs * sampleRate / 1000).coerceAtLeast(start)
                TranscriptLine(start * 1000 / sampleRate, end * 1000 / sampleRate, seg.text)
            }
        // Whisper was stopped half-way (Android ended the job): don't save a half result.
        if (isCancelled()) return
        onLines(lines, batch.processedUpTo, sampleRate)
    }
}
