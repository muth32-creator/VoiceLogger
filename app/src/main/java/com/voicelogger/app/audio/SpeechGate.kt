package com.voicelogger.app.audio

/**
 * Turns the VAD's per-frame "speech probability" (0.0 … 1.0) into a clean yes/no
 * "someone is speaking" signal.
 *
 * Rules:
 *  1. A frame counts as speech when its probability is at least [threshold].
 *  2. Once a run of speech has started, it continues while the probability stays
 *     above a slightly lower value (threshold − 0.15). This "hysteresis" stops the
 *     signal flickering on and off between syllables.
 *  3. We only report VOICE after the run has lasted [minSpeechFrames] frames in a row
 *     (≈ 300 ms by default). Clicks, door bangs, taps and bumps are much shorter than
 *     that, so they are ignored even if the VAD briefly reacts to them.
 *
 * This class is plain Kotlin (no Android code), so it can be unit-tested on a PC.
 */
class SpeechGate(
    var threshold: Float,
    var minSpeechFrames: Int,
) {
    /** How many speech frames in a row we have seen so far. */
    var runFrames: Int = 0
        private set

    /** Absolute sample position where the current speech run began. */
    var runStartSample: Long = 0L
        private set

    /** True while confirmed speech is going on. */
    val isVoice: Boolean
        get() = runFrames >= minSpeechFrames

    /**
     * Feed one frame's speech probability.
     * @param frameStartSample absolute sample index of the first sample of this frame
     * @return true if the frame belongs to confirmed speech
     */
    fun update(probability: Float, frameStartSample: Long): Boolean {
        val keepGoingThreshold = (threshold - 0.15f).coerceAtLeast(0.05f)
        val isSpeechFrame = if (runFrames > 0) {
            probability >= keepGoingThreshold
        } else {
            probability >= threshold
        }
        if (isSpeechFrame) {
            if (runFrames == 0) runStartSample = frameStartSample
            runFrames++
        } else {
            runFrames = 0
        }
        return isVoice
    }

    fun reset() {
        runFrames = 0
    }
}
