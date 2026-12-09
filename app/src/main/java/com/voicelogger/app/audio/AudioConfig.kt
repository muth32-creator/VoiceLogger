package com.voicelogger.app.audio

/**
 * Fixed audio settings used everywhere in the app.
 *
 * 16 kHz, mono, 16-bit PCM is what both Silero VAD and Vosk expect, so we record
 * in exactly that format and never have to convert.
 */
object AudioConfig {
    /** Samples per second. */
    const val SAMPLE_RATE = 16_000

    /** Silero VAD looks at 512 samples at a time (= 32 ms of audio at 16 kHz). */
    const val FRAME_SAMPLES = 512

    /** Length of one frame in milliseconds (32 ms). */
    const val FRAME_MS = FRAME_SAMPLES * 1000 / SAMPLE_RATE

    /** Audio kept BEFORE the first word (so the first word is never cut off). */
    const val PRE_ROLL_MS = 2_000

    /** Audio kept AFTER the last word (so the end doesn't sound chopped). */
    const val POST_ROLL_MS = 2_000

    /** The longest "minimum speech length" the Settings slider allows (ms). */
    const val MAX_MIN_SPEECH_MS = 1_000

    /** AAC bit rate for saved recordings. 32 kbps mono ≈ 14 MB per hour of speech. */
    const val AAC_BIT_RATE = 32_000

    fun msToSamples(ms: Long): Long = ms * SAMPLE_RATE / 1000
    fun samplesToMs(samples: Long): Long = samples * 1000 / SAMPLE_RATE
}
