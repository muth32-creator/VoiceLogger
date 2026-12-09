package com.voicelogger.app.transcription

import java.util.Arrays

/**
 * Prepares a recording for Whisper.
 *
 * Whisper always works on 30-second windows and tends to "invent" words in long
 * silences. So instead of feeding it the whole recording, this class:
 *   1. keeps only the parts where the voice detector hears speech (plus a little
 *      padding before and after),
 *   2. packs those speech parts, separated by 0.5 s of silence, into pieces of up to
 *      ~28 s, and
 *   3. remembers where every part came from, so each recognised sentence can be
 *      given the exact time it was spoken in the original recording.
 *
 * Plain Kotlin only (no Android code), so it is unit-tested on a PC.
 */
class SpeechBatcher(
    private val onBatch: (Batch) -> Unit,
    private val sampleRate: Int = 16_000,
    maxBatchSeconds: Double = 28.0,
    /** Silence put between two speech parts inside one piece. */
    gapSeconds: Double = 0.5,
    private val startThreshold: Float = 0.45f,
    private val keepThreshold: Float = 0.25f,
    /** Frames of audio kept before and after each speech part (10 × 32 ms ≈ 0.3 s). */
    private val padFrames: Int = 10,
    /** This many quiet frames in a row end a speech part (22 × 32 ms ≈ 0.7 s). */
    private val endSilenceFrames: Int = 22,
    private val frameSize: Int = 512,
) {
    /** One speech part inside a batch. Positions are in samples. */
    class Part(val batchStart: Int, val originalStart: Long, val length: Int)

    class Batch(
        val samples: FloatArray,
        val parts: List<Part>,
        val processedUpTo: Long,
        private val sampleRate: Int = 16_000,
    ) {
        /** Converts a position inside this batch into the position in the original recording. */
        fun toOriginal(batchSample: Long): Long {
            for (p in parts) {
                if (batchSample < p.batchStart) return p.originalStart // in the gap before this part
                if (batchSample < p.batchStart + p.length) return p.originalStart + (batchSample - p.batchStart)
            }
            val last = parts.last()
            return last.originalStart + last.length
        }

        /** Like [toOriginal], but a position in a gap belongs to the end of the part before it. */
        fun endToOriginal(batchSample: Long): Long {
            var previousEnd = parts.first().originalStart
            for (p in parts) {
                if (batchSample <= p.batchStart) return previousEnd
                if (batchSample <= p.batchStart + p.length) return p.originalStart + (batchSample - p.batchStart)
                previousEnd = p.originalStart + p.length
            }
            return previousEnd
        }

        /**
         * Converts a recognised sentence [start]…[end] (positions in this batch) into
         * positions in the original recording.
         *
         * Whisper often lets a sentence "start" right where the previous one ended, which
         * can be in the quiet padding at the end of the previous speech part. So the
         * sentence is moved to the first part that really holds a good piece of it.
         */
        fun spanToOriginal(start: Long, end: Long): Pair<Long, Long> {
            val e = maxOf(start, end)
            val minOverlap = minOf(sampleRate / 2L, (e - start) / 2)
            var s = start
            for (p in parts) {
                val overlap = minOf(e, p.batchStart + p.length.toLong()) - maxOf(start, p.batchStart.toLong())
                if (overlap > 0 && overlap >= minOverlap) {
                    s = maxOf(start, p.batchStart.toLong())
                    break
                }
            }
            val originalStart = toOriginal(s)
            return originalStart to endToOriginal(e).coerceAtLeast(originalStart)
        }
    }

    private val maxBatch = (maxBatchSeconds * sampleRate).toInt()
    private val gapSamples = (gapSeconds * sampleRate).toInt()

    private val batch = FloatArray(maxBatch)
    private var batchLen = 0
    private val parts = ArrayList<Part>()

    private val region = FloatArray(maxBatch)
    private var regionLen = 0
    private var regionStart = 0L
    private var inRegion = false
    private var silentFrames = 0
    private var trailingSilentSamples = 0

    private val history = ArrayDeque<FloatArray>()

    /** Position (in samples of the original recording) of the next frame. */
    var position = 0L
        private set

    /** Skips audio that was already transcribed (when resuming). */
    fun skip(samples: Long) {
        position += samples
        history.clear()
    }

    fun addFrame(frame: FloatArray, length: Int, speechProbability: Float) {
        val framePos = position
        position += length

        if (!inRegion) {
            if (speechProbability >= startThreshold) {
                inRegion = true
                silentFrames = 0
                trailingSilentSamples = 0
                regionLen = 0
                regionStart = framePos - history.sumOf { it.size }
                for (h in history) append(h, h.size)
                history.clear()
                append(frame, length)
            } else {
                history.addLast(frame.copyOf(length))
                if (history.size > padFrames) history.removeFirst()
            }
            return
        }

        if (regionLen + length > maxBatch) {
            // Very long speech without a pause: cut here and carry on in a new part.
            closeRegion(trimTrailing = false)
            inRegion = true
            regionLen = 0
            regionStart = framePos
        }
        append(frame, length)
        if (speechProbability >= keepThreshold) {
            silentFrames = 0
            trailingSilentSamples = 0
        } else {
            silentFrames++
            trailingSilentSamples += length
        }
        if (silentFrames >= endSilenceFrames) closeRegion(trimTrailing = true)
    }

    /** Call at the end of the recording: sends the last batch. */
    fun finish() {
        if (inRegion) closeRegion(trimTrailing = true)
        flush(processedUpTo = position)
    }

    private fun append(frame: FloatArray, length: Int) {
        System.arraycopy(frame, 0, region, regionLen, length)
        regionLen += length
    }

    private fun closeRegion(trimTrailing: Boolean) {
        inRegion = false
        if (trimTrailing) {
            val keepTrail = padFrames * frameSize
            regionLen -= (trailingSilentSamples - keepTrail).coerceAtLeast(0)
        }
        silentFrames = 0
        trailingSilentSamples = 0
        if (regionLen <= 0) {
            regionLen = 0
            return
        }
        if (batchLen > 0 && batchLen + gapSamples + regionLen > maxBatch) {
            flush(processedUpTo = regionStart)
        }
        if (batchLen > 0) {
            Arrays.fill(batch, batchLen, batchLen + gapSamples, 0f)
            batchLen += gapSamples
        }
        System.arraycopy(region, 0, batch, batchLen, regionLen)
        parts += Part(batchLen, regionStart, regionLen)
        batchLen += regionLen
        regionLen = 0
    }

    private fun flush(processedUpTo: Long) {
        if (batchLen == 0) return
        val b = Batch(batch.copyOf(batchLen), ArrayList(parts), processedUpTo, sampleRate)
        batchLen = 0
        parts.clear()
        onBatch(b)
    }
}
