package com.voicelogger.app.audio

import kotlin.math.floor

/**
 * Converts 16-bit audio of any sample rate (8 kHz phone calls, 44.1/48 kHz recordings…)
 * into 16 kHz float audio in the range -1…1, which Whisper and Silero expect.
 *
 * Streaming: call [process] with each decoded block in order.
 * Uses a short moving average against aliasing, then linear interpolation —
 * simple, and plenty good for speech.
 */
class Resampler(private val inRate: Int, private val outRate: Int = AudioConfig.SAMPLE_RATE) {
    private val step = inRate.toDouble() / outRate
    private val avgWidth = if (inRate >= 2 * outRate) inRate / outRate else 1
    private val avgRing = FloatArray(avgWidth)
    private var avgIndex = 0
    private var avgSum = 0f

    private var nextOut = 0.0   // input position (global sample index) of the next output sample
    private var inIndex = 0L    // global index of the first sample of the current block
    private var last = 0f       // last (filtered) input sample of the previous block

    fun process(input: ShortArray, count: Int, emit: (FloatArray, Int) -> Unit) {
        if (count <= 0) return
        val x = FloatArray(count)
        for (i in 0 until count) x[i] = smooth(input[i] / 32768f)

        if (inRate == outRate) {
            emit(x, count)
            return
        }
        val out = FloatArray((count / step).toInt() + 2)
        var n = 0
        while (true) {
            val rel = nextOut - inIndex
            val i0 = floor(rel).toInt()
            if (i0 + 1 >= count) break
            val frac = (rel - i0).toFloat()
            val a = if (i0 < 0) last else x[i0]
            val b = x[i0 + 1]
            if (n == out.size) break
            out[n++] = a + (b - a) * frac
            nextOut += step
        }
        last = x[count - 1]
        inIndex += count
        if (n > 0) emit(out, n)
    }

    private fun smooth(v: Float): Float {
        if (avgWidth == 1) return v
        avgSum += v - avgRing[avgIndex]
        avgRing[avgIndex] = v
        avgIndex = (avgIndex + 1) % avgWidth
        return avgSum / avgWidth
    }
}
