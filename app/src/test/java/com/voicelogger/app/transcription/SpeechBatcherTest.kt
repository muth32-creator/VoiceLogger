package com.voicelogger.app.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests how speech is cut out of a recording and packed into pieces for Whisper,
 * and that every piece can be traced back to its real time in the recording.
 *
 * Every 512-sample frame in these tests is filled with its own frame number, so we
 * can see exactly which frames ended up where.
 */
class SpeechBatcherTest {

    private val frame = 512

    /** Runs [probs] (one speech probability per frame) through a batcher. */
    private fun run(probs: List<Float>, skip: Long = 0): Pair<List<SpeechBatcher.Batch>, SpeechBatcher> {
        val batches = ArrayList<SpeechBatcher.Batch>()
        val b = SpeechBatcher(onBatch = { batches += it })
        b.skip(skip)
        probs.forEachIndexed { i, p -> b.addFrame(FloatArray(frame) { i.toFloat() }, frame, p) }
        b.finish()
        return batches to b
    }

    private fun speechAt(total: Int, vararg ranges: IntRange): List<Float> =
        List(total) { i -> if (ranges.any { i in it }) 0.9f else 0.05f }

    @Test
    fun silenceGivesNothingToTranscribe() {
        val (batches, b) = run(List(300) { 0.05f })
        assertTrue(batches.isEmpty())
        assertEquals(300L * frame, b.position)
    }

    @Test
    fun oneSpeechPartKeepsPaddingAndRealPosition() {
        val (batches, _) = run(speechAt(300, 100..149))
        assertEquals(1, batches.size)
        val batch = batches[0]
        assertEquals(1, batch.parts.size)
        val part = batch.parts[0]
        // 10 frames (0.3 s) before the speech, and 10 frames after it, are kept.
        assertEquals(90L * frame, part.originalStart)
        assertEquals(70 * frame, part.length)
        assertEquals(90f, batch.samples.first())
        assertEquals(159f, batch.samples.last())
        assertEquals(300L * frame, batch.processedUpTo)
        // A moment inside the piece maps back to the real recording.
        assertEquals(90L * frame, batch.toOriginal(0))
        assertEquals(95L * frame + 3, batch.toOriginal(5L * frame + 3))
    }

    @Test
    fun twoSpeechPartsShareOnePieceWithAShortGap() {
        val (batches, _) = run(speechAt(600, 100..149, 400..449))
        assertEquals(1, batches.size)
        val batch = batches[0]
        assertEquals(2, batch.parts.size)
        val second = batch.parts[1]
        val gap = 16_000 / 2 // 0.5 s
        assertEquals(70 * frame + gap, second.batchStart)
        assertEquals(390L * frame, second.originalStart)
        // The 0.5 s gap is silent.
        for (i in 70 * frame until 70 * frame + gap) assertEquals(0f, batch.samples[i])
        assertEquals(390f, batch.samples[second.batchStart])
        // A time inside the gap belongs to the start of the next part.
        assertEquals(390L * frame, batch.toOriginal(70L * frame + 100))
        assertEquals(390L * frame + 100, batch.toOriginal(second.batchStart + 100L))
    }

    @Test
    fun longSpeechWithoutPausesIsSplitIntoPiecesOfAtMost28Seconds() {
        val total = 2000 // 64 s of non-stop talking
        val (batches, b) = run(List(total) { 0.9f })
        val max = 28 * 16_000
        assertEquals(3, batches.size)
        batches.forEach { assertTrue(it.samples.size <= max) }
        assertEquals(listOf(0L, 448_000L, 896_000L), batches.map { it.parts.single().originalStart })
        assertEquals(listOf(448_000, 448_000, 128_000), batches.map { it.parts.single().length })
        // Progress is only reported up to the start of audio that is not done yet.
        assertEquals(listOf(448_000L, 896_000L, total.toLong() * frame), batches.map { it.processedUpTo })
        assertEquals(total.toLong() * frame, b.position)
    }

    @Test
    fun manyShortPartsAreSplitAcrossPiecesWithCorrectProgress() {
        // 20 bursts of 3 s speech, each followed by 2 s quiet.
        val ranges = (0 until 20).map { k -> (k * 156)..(k * 156 + 93) }.toTypedArray()
        val (batches, _) = run(speechAt(20 * 156 + 50, *ranges))
        assertTrue(batches.size >= 2)
        var lastDone = 0L
        for (batch in batches) {
            assertTrue(batch.samples.size <= 28 * 16_000)
            // Everything inside this piece happened before its "done" mark…
            batch.parts.forEach { assertTrue(it.originalStart + it.length <= batch.processedUpTo) }
            // …and the mark only moves forward.
            assertTrue(batch.processedUpTo > lastDone)
            // A new piece never contains audio from before the previous mark.
            assertTrue(batch.parts.first().originalStart >= lastDone)
            lastDone = batch.processedUpTo
        }
        assertEquals(20, batches.sumOf { it.parts.size })
    }

    @Test
    fun resumingKeepsRealPositions() {
        val skipped = 10_000L
        val (batches, b) = run(speechAt(300, 100..149), skip = skipped)
        assertEquals(skipped + 90L * frame, batches.single().parts.single().originalStart)
        assertEquals(skipped + 300L * frame, b.position)
        assertEquals(skipped + 300L * frame, batches.single().processedUpTo)
    }

    @Test
    fun speechRightAtTheStartUsesWhatPaddingThereIs() {
        val (batches, _) = run(speechAt(200, 3..40))
        assertEquals(0L, batches.single().parts.single().originalStart)
    }

    @Test
    fun quieterSpeechKeepsAPartGoingButDoesNotStartOne() {
        // Loud speech, then 30 frames of quieter speech (0.3), then silence.
        val probs = List(400) { i ->
            when (i) {
                in 100..109 -> 0.9f
                in 110..140 -> 0.3f
                in 300..330 -> 0.3f // quiet sound on its own: ignored
                else -> 0.05f
            }
        }
        val (batches, _) = run(probs)
        val part = batches.single().parts.single()
        assertEquals(90L * frame, part.originalStart)
        assertEquals((150 - 90 + 1) * frame, part.length) // up to 10 frames after frame 140
    }
    /** Two parts: 0…10 s of the batch came from 100 s, 10.5…20.5 s came from 500 s. */
    private fun twoPartBatch(): SpeechBatcher.Batch {
        val sr = 16_000
        val parts = listOf(
            SpeechBatcher.Part(batchStart = 0, originalStart = 100L * sr, length = 10 * sr),
            SpeechBatcher.Part(batchStart = 10 * sr + sr / 2, originalStart = 500L * sr, length = 10 * sr),
        )
        return SpeechBatcher.Batch(FloatArray(parts.last().batchStart + parts.last().length), parts, 0L)
    }

    @Test
    fun sentenceInsideOnePartKeepsItsTimes() {
        val b = twoPartBatch()
        val sr = 16_000L
        assertEquals((102 * sr) to (105 * sr), b.spanToOriginal(2 * sr, 5 * sr))
    }

    @Test
    fun sentenceStartingInTheTailOfThePreviousPartMovesToItsRealStart() {
        // Whisper says: starts at 9.8 s (end of part 1), ends at 18 s (inside part 2).
        val b = twoPartBatch()
        val sr = 16_000L
        val (start, end) = b.spanToOriginal(98 * sr / 10, 18 * sr)
        assertEquals(500 * sr, start)
        assertEquals(500 * sr + (18 * sr - (10 * sr + sr / 2)), end)
    }

    @Test
    fun sentenceEndingInTheGapEndsAtTheEndOfItsPart() {
        val b = twoPartBatch()
        val sr = 16_000L
        val (start, end) = b.spanToOriginal(5 * sr, 10 * sr + sr / 4)
        assertEquals(105 * sr, start)
        assertEquals(110 * sr, end)
    }

    @Test
    fun longSentenceOverTwoPartsStartsInTheFirst() {
        // 3 s in part 1 and 5 s in part 2: it really starts in part 1.
        val b = twoPartBatch()
        val sr = 16_000L
        val (start, _) = b.spanToOriginal(7 * sr, 16 * sr)
        assertEquals(107 * sr, start)
    }
}
