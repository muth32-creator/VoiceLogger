package com.voicelogger.app.recorder

import com.voicelogger.app.audio.AudioConfig
import com.voicelogger.app.audio.PcmRingBuffer
import com.voicelogger.app.audio.SpeechGate

/**
 * ─────────────────────────────────────────────────────────────────────────────
 *  THE RECORDING LOOP  (the most important class in the app)
 * ─────────────────────────────────────────────────────────────────────────────
 *
 *  LISTENING ──(voice ≥ 300 ms)──▶ VOICE_DETECTED ──▶ RECORDING_SESSION
 *      ▲   │                                               │
 *      │   └─ chunk ended with no voice:                   │ 30 s with no voice
 *      │      the chunk is deleted and the next            ▼
 *      │      30-second chunk starts                    SAVING
 *      └───────────────────────────────────────────────────┘
 *
 *  • LISTENING: audio flows through in 30-second chunks (length = Settings value).
 *    The chunk only lives in RAM. If a chunk ends and nobody spoke, it is thrown
 *    away, so silence and noise never touch the storage.
 *  • VOICE_DETECTED: the VAD heard speech for ≥ 300 ms in a row. We open a new
 *    session and copy in the 2 seconds BEFORE the speech started (pre-roll), so
 *    the first word is never lost.
 *  • RECORDING_SESSION: every frame is appended to the session (written to
 *    30-second chunk files in the cache folder). Pauses shorter than 30 s are kept,
 *    so one conversation = one file. Every time speech is heard, the
 *    "silence timer" starts again from zero.
 *  • SAVING: 30 s passed with no voice. We keep audio up to 2 s after the last
 *    word, drop the rest of the silent tail, and hand the session over to be joined
 *    into one .m4a file. Then straight back to LISTENING; the microphone never stops.
 *
 *  This class is plain Kotlin with no Android code: it only decides WHAT to keep.
 *  Writing files is done by a [SessionSink] (see SessionChunkWriter).
 */
class VoiceSessionEngine(
    config: Config,
    private val sink: SessionSink,
) {
    enum class State { LISTENING, VOICE_DETECTED, RECORDING_SESSION, SAVING }

    enum class EndReason { SILENCE, STOPPED, PHONE_CALL }

    data class Config(
        /** Chunk length while listening AND the silence that ends a session (seconds). */
        val chunkSeconds: Int = 30,
        /** Silero speech probability needed to count a frame as speech (0..1). */
        val speechThreshold: Float = 0.5f,
        /** Speech must last this long in a row before it counts as voice. */
        val minSpeechMs: Int = 300,
        val preRollMs: Int = AudioConfig.PRE_ROLL_MS,
        val postRollMs: Int = AudioConfig.POST_ROLL_MS,
    )

    /** Receives the audio that should be KEPT. */
    interface SessionSink {
        /**
         * A new session starts.
         * @param audioStartWallMs real clock time of the first sample that will be written
         * @param voiceStartWallMs real clock time when the voice started (used for the file name)
         */
        fun openSession(audioStartWallMs: Long, voiceStartWallMs: Long)

        /** More audio for the current session. */
        fun writeAudio(samples: ShortArray, offset: Int, length: Int)

        /** The session is over. Only the first [keepSamples] samples written should be kept. */
        fun closeSession(keepSamples: Long, reason: EndReason)
    }

    /** Called on every state change (used for the live status on screen). */
    var onStateChanged: ((State) -> Unit)? = null

    /** Called every time a silent chunk is thrown away. */
    var onChunkDiscarded: (() -> Unit)? = null

    /**
     * While true (during a recorded phone call), silence does not end the session:
     * the whole call stays in one file. The caller ends it with [finishNow].
     */
    var holdOpen: Boolean = false

    var config: Config = config
        set(value) {
            field = value
            gate.threshold = value.speechThreshold
            gate.minSpeechFrames = framesFor(value.minSpeechMs)
        }

    var state: State = State.LISTENING
        private set

    private val gate = SpeechGate(config.speechThreshold, framesFor(config.minSpeechMs))

    // Big enough for: pre-roll + the longest "minimum speech" run + a little margin.
    private val ring = PcmRingBuffer(
        capacity = AudioConfig.msToSamples(
            (config.preRollMs + AudioConfig.MAX_MIN_SPEECH_MS + 1_000).toLong()
        ).toInt()
    )

    private var totalSamples = 0L        // every sample ever seen (absolute clock of the stream)
    private var noAudioBefore = 0L       // pre-roll may never reach back before this sample
    private var chunkSamples = 0L        // samples in the current LISTENING chunk
    private var sessionStartSample = 0L  // first sample of the current session
    private var lastVoiceEndSample = 0L  // end of the most recent confirmed speech

    /** Real clock time when the current session's voice started (0 if none). */
    var sessionVoiceStartWallMs: Long = 0L
        private set

    /** How many silent chunks were thrown away since this engine was created. */
    var discardedChunks: Int = 0
        private set

    /** True while someone is speaking right now (confirmed speech). */
    val isSpeaking: Boolean get() = gate.isVoice

    /** How far into the current listening chunk we are. */
    val currentChunkMs: Long
        get() = if (state == State.LISTENING) AudioConfig.samplesToMs(chunkSamples) else 0L

    /** Length of the current session so far (0 when not recording). */
    val sessionLengthMs: Long
        get() = if (state == State.RECORDING_SESSION) {
            AudioConfig.samplesToMs(totalSamples - sessionStartSample)
        } else 0L

    /** Silence since the last word in the current session (0 when not recording). */
    val silenceMs: Long
        get() = if (state == State.RECORDING_SESSION) {
            AudioConfig.samplesToMs(totalSamples - lastVoiceEndSample)
        } else 0L

    /** The silence/chunk length in milliseconds. */
    val chunkLengthMs: Long get() = config.chunkSeconds * 1000L

    /**
     * Feed the next frame of microphone audio.
     *
     * @param frame             the audio samples
     * @param length            how many samples of [frame] are valid
     * @param speechProbability Silero VAD output for this frame (0..1)
     * @param wallClockMs       System.currentTimeMillis() when this frame arrived
     */
    fun onFrame(frame: ShortArray, length: Int, speechProbability: Float, wallClockMs: Long) {
        val frameStart = totalSamples
        ring.write(frame, 0, length)
        totalSamples += length
        val voice = gate.update(speechProbability, frameStart)

        when (state) {
            State.LISTENING -> {
                chunkSamples += length
                if (voice) {
                    setState(State.VOICE_DETECTED)
                    startSession(wallClockMs)
                    setState(State.RECORDING_SESSION)
                } else if (chunkSamples >= chunkLengthSamples()) {
                    // The whole chunk had no voice: delete it and start the next chunk.
                    chunkSamples = 0
                    discardedChunks++
                    onChunkDiscarded?.invoke()
                }
            }

            State.RECORDING_SESSION -> {
                sink.writeAudio(frame, 0, length)
                if (voice) lastVoiceEndSample = totalSamples   // reset the silence timer
                if (!holdOpen && totalSamples - lastVoiceEndSample >= chunkLengthSamples()) {
                    endSession(EndReason.SILENCE)
                }
            }

            // These two states only last for an instant inside this function.
            State.VOICE_DETECTED, State.SAVING -> Unit
        }
    }

    /** End the current session right now (Stop button, phone call...). */
    fun finishNow(reason: EndReason) {
        if (state == State.RECORDING_SESSION) endSession(reason)
    }

    /**
     * The microphone was stopped and restarted (e.g. after a phone call).
     * Audio before this point must never be used as pre-roll.
     */
    fun discontinuity() {
        finishNow(EndReason.STOPPED)
        noAudioBefore = totalSamples
        chunkSamples = 0
        gate.reset()
    }

    // ── internals ────────────────────────────────────────────────────────────

    private fun startSession(wallClockMs: Long) {
        val voiceStart = maxOf(gate.runStartSample, noAudioBefore)
        val wantedStart = voiceStart - AudioConfig.msToSamples(config.preRollMs.toLong())
        val start = maxOf(wantedStart, ring.oldestSample, noAudioBefore, 0L)

        // `wallClockMs` is the time at which the newest sample (totalSamples) arrived,
        // so any earlier sample position can be converted to clock time by subtracting.
        val audioStartWall = wallClockMs - AudioConfig.samplesToMs(totalSamples - start)
        val voiceStartWall = wallClockMs - AudioConfig.samplesToMs(totalSamples - voiceStart)

        sink.openSession(audioStartWall, voiceStartWall)
        // Copy the pre-roll + the speech that confirmed the voice + this frame.
        ring.readFrom(start) { buffer, offset, length -> sink.writeAudio(buffer, offset, length) }

        sessionStartSample = start
        lastVoiceEndSample = totalSamples
        sessionVoiceStartWallMs = voiceStartWall
        chunkSamples = 0
    }

    private fun endSession(reason: EndReason) {
        setState(State.SAVING)
        // Keep up to 2 s after the last word; drop the rest of the silent tail.
        val keepUntil = minOf(
            lastVoiceEndSample + AudioConfig.msToSamples(config.postRollMs.toLong()),
            totalSamples,
        )
        sink.closeSession(keepUntil - sessionStartSample, reason)
        noAudioBefore = totalSamples
        chunkSamples = 0
        sessionVoiceStartWallMs = 0L
        setState(State.LISTENING)
    }

    private fun setState(newState: State) {
        state = newState
        onStateChanged?.invoke(newState)
    }

    private fun chunkLengthSamples(): Long = config.chunkSeconds.toLong() * AudioConfig.SAMPLE_RATE

    private fun framesFor(ms: Int): Int =
        ((ms + AudioConfig.FRAME_MS - 1) / AudioConfig.FRAME_MS).coerceAtLeast(1)
}
