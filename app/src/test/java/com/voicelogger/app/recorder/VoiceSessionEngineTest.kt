package com.voicelogger.app.recorder

import com.voicelogger.app.audio.AudioConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the recording loop, with fake VAD values (no phone needed).
 * In Android Studio: right-click this file › Run 'VoiceSessionEngineTest'.
 *
 * The three tests from the specification are here:
 *   1. 2 minutes of noise          → no file
 *   2. talk, 10 s pause, talk      → ONE file
 *   3. talk, 40 s pause, talk      → TWO files
 */
class VoiceSessionEngineTest {

    private class Session(val audioStartMs: Long, val voiceStartMs: Long) {
        var writtenSamples = 0L
        var keptSamples = -1L
        val keptSeconds get() = keptSamples / AudioConfig.SAMPLE_RATE.toDouble()
    }

    private class FakeSink : VoiceSessionEngine.SessionSink {
        val sessions = mutableListOf<Session>()
        override fun openSession(audioStartWallMs: Long, voiceStartWallMs: Long) {
            sessions += Session(audioStartWallMs, voiceStartWallMs)
        }
        override fun writeAudio(samples: ShortArray, offset: Int, length: Int) {
            sessions.last().writtenSamples += length
        }
        override fun closeSession(keepSamples: Long, reason: VoiceSessionEngine.EndReason) {
            sessions.last().keptSamples = keepSamples
        }
    }

    private val sink = FakeSink()
    private val engine = VoiceSessionEngine(VoiceSessionEngine.Config(chunkSeconds = 30), sink)
    private val frame = ShortArray(AudioConfig.FRAME_SAMPLES)
    private var clockMs = 1_765_246_155_000L

    /** Feeds [seconds] of audio whose speech probability is [probability]. */
    private fun feed(seconds: Double, probability: Float) {
        repeat((seconds * 1000 / AudioConfig.FRAME_MS).toInt()) {
            clockMs += AudioConfig.FRAME_MS
            engine.onFrame(frame, frame.size, probability, clockMs)
        }
    }

    private fun silence(seconds: Double) = feed(seconds, 0.05f)
    private fun speech(seconds: Double) = feed(seconds, 0.95f)

    @Test
    fun twoMinutesOfNoise_savesNothing() {
        // Noise with short "clicks" (one 32 ms frame that looks like speech every 2 s).
        repeat(60) {
            feed(1.968, 0.1f)
            feed(0.032, 0.9f)
        }
        assertEquals(0, sink.sessions.size)
        assertTrue("silent chunks must be discarded", engine.discardedChunks >= 3)
    }

    @Test
    fun clickShorterThan300ms_isIgnored() {
        silence(5.0)
        speech(0.2)
        silence(40.0)
        assertEquals(0, sink.sessions.size)
    }

    @Test
    fun pauseOf10Seconds_staysOneFile() {
        silence(5.0)
        speech(11.0)
        silence(10.0)
        speech(11.0)
        silence(35.0)
        assertEquals(1, sink.sessions.size)
        // 2 s pre-roll + 11 + 10 + 11 + 2 s after the last word ≈ 36 s
        assertEquals(36.0, sink.sessions[0].keptSeconds, 0.5)
    }

    @Test
    fun pauseOf40Seconds_makesTwoFiles() {
        silence(5.0)
        speech(11.0)
        silence(40.0)
        speech(11.0)
        silence(35.0)
        assertEquals(2, sink.sessions.size)
        sink.sessions.forEach { assertEquals(15.0, it.keptSeconds, 0.5) } // 2 + 11 + 2
    }

    @Test
    fun keepsTwoSecondsBeforeTheFirstWord() {
        silence(5.0)
        speech(3.0)
        silence(31.0)
        val s = sink.sessions.single()
        assertEquals(2000L, s.voiceStartMs - s.audioStartMs)
    }

    @Test
    fun phoneCallStaysOneFileEvenWithLongSilence() {
        silence(3.0)
        engine.holdOpen = true // a recorded call is active
        speech(5.0)
        silence(60.0)
        speech(5.0)
        assertEquals(0, sink.sessions.count { it.keptSamples >= 0 }) // not saved yet
        engine.holdOpen = false
        engine.finishNow(VoiceSessionEngine.EndReason.PHONE_CALL)
        assertEquals(1, sink.sessions.size)
        assertEquals(72.0, sink.sessions[0].keptSeconds, 0.5) // 2 s pre-roll + 5 + 60 + 5 (call ended right away)
    }

    @Test
    fun stopButtonSavesTheCurrentConversation() {
        silence(3.0)
        speech(4.0)
        engine.finishNow(VoiceSessionEngine.EndReason.STOPPED)
        assertEquals(1, sink.sessions.size)
        assertTrue(sink.sessions[0].keptSamples > 0)
        assertEquals(VoiceSessionEngine.State.LISTENING, engine.state)
    }
}
