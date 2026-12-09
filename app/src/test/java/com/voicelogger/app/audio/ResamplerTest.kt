package com.voicelogger.app.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Tests the converter that turns any recording into 16 kHz audio for the AI. */
class ResamplerTest {

    private fun sine(rate: Int, seconds: Double, hz: Double = 440.0, amp: Double = 0.5) =
        ShortArray((rate * seconds).toInt()) { i -> (amp * 32767 * sin(2 * PI * hz * i / rate)).toInt().toShort() }

    /** Runs [input] through a resampler in blocks of [block] samples. */
    private fun convert(input: ShortArray, inRate: Int, block: Int): FloatArray {
        val r = Resampler(inRate, 16_000)
        val out = ArrayList<Float>()
        var i = 0
        while (i < input.size) {
            val n = minOf(block, input.size - i)
            r.process(input.copyOfRange(i, i + n), n) { buf, count -> for (k in 0 until count) out += buf[k] }
            i += n
        }
        return out.toFloatArray()
    }

    @Test
    fun sixteenKilohertzPassesThroughUnchanged() {
        val input = sine(16_000, 0.5)
        val out = convert(input, 16_000, 333)
        assertEquals(input.size, out.size)
        for (i in input.indices) assertEquals(input[i] / 32768f, out[i], 1e-6f)
    }

    @Test
    fun rightNumberOfSamplesForCommonRates() {
        for (rate in listOf(8_000, 11_025, 22_050, 44_100, 48_000)) {
            val out = convert(sine(rate, 3.0), rate, 1024)
            assertTrue("rate $rate gave ${out.size}", abs(out.size - 48_000) <= 2)
        }
    }

    @Test
    fun soundIsKeptAccurately() {
        for (rate in listOf(8_000, 44_100, 48_000)) {
            val out = convert(sine(rate, 1.0), rate, 4096)
            // The anti-alias filter delays the sound by (width - 1) / 2 input samples.
            val width = if (rate >= 32_000) rate / 16_000 else 1
            val delay = (width - 1) / 2.0 / rate
            var worst = 0.0
            for (k in 10 until out.size - 10) {
                val t = k / 16_000.0 - delay
                worst = maxOf(worst, abs(out[k] - 0.5 * sin(2 * PI * 440 * t)))
            }
            assertTrue("rate $rate: error $worst", worst < 0.012)
        }
    }

    @Test
    fun blockSizeDoesNotChangeTheResult() {
        val input = sine(44_100, 2.0, hz = 1234.0)
        val oneGo = convert(input, 44_100, input.size)
        val small = convert(input, 44_100, 37)
        val mixed = convert(input, 44_100, 4099)
        assertArrayEquals(oneGo, small, 1e-6f)
        assertArrayEquals(oneGo, mixed, 1e-6f)
    }
}
