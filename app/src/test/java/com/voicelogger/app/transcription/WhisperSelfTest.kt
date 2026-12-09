package com.voicelogger.app.transcription

import com.voicelogger.app.audio.Resampler
import com.voicelogger.app.storage.TranscriptLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.sqrt

/**
 * Runs the real Whisper AI engine (whisper.cpp built for a PC) on a real voice
 * recording: President Kennedy's "ask not what your country can do for you".
 *
 * GitHub runs this automatically before every new APK is published (it downloads
 * a Whisper model first). On your own PC it is skipped unless you pass:
 *   WHISPER_LIB_DIR (folder with libwhisper_jni.so), WHISPER_MODEL, WHISPER_WAV
 */
class WhisperSelfTest {

    private val model = System.getProperty("whisper.model").orEmpty()
    private val wav = System.getProperty("whisper.wav").orEmpty()
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    private val phrase = "ask not what your country can do for you"

    private fun requireSetup() {
        assumeTrue("Whisper self-test not set up (see the comment at the top)", model.isNotBlank() && File(model).exists())
        assumeTrue(File(wav).exists())
        assertTrue("libwhisper_jni could not be loaded", WhisperLib.load())
    }

    /** Lower-case letters and spaces only, so punctuation doesn't matter. */
    private fun normalise(text: String) =
        text.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()

    @Test
    fun recognisesSpeechAndDetectsTheLanguage() {
        requireSetup()
        val pcm = readWav16kMono(File(wav))
        WhisperContext(model).use { w ->
            val segments = w.transcribe(FloatArray(pcm.size) { pcm[it] / 32768f }, "auto", false, threads)
            val text = segments.joinToString(" ") { it.text }
            println("Whisper heard: $text  [language: ${w.lastLanguage}]")
            println(String(WhisperLib.nativeSystemInfo()))
            assertTrue(normalise(text).contains(phrase))
            assertEquals("en", w.lastLanguage)
            assertTrue(segments.all { it.endMs >= it.startMs && it.startMs >= 0 })
            assertTrue(segments.last().endMs <= pcm.size / 16 + 500)
        }
    }

    @Test
    fun pipelineFindsSpeechAndKeepsTheRealTimes() {
        requireSetup()
        val speech = readWav16kMono(File(wav))
        val rate = 16_000
        // 3 s quiet, the speech, 35 s quiet, the speech again, 2 s quiet.
        val noise = Random(42)
        fun quiet(seconds: Int) = ShortArray(seconds * rate) { (noise.nextGaussian() * 30).toInt().toShort() }
        val audio = quiet(3) + speech + quiet(35) + speech + quiet(2)
        val secondStartMs = (3 * rate + speech.size + 35 * rate) * 1000L / rate

        val lines = ArrayList<TranscriptLine>()
        var doneSamples = 0L
        var batches = 0
        WhisperContext(model).use { w ->
            val pipeline = WhisperPipeline(
                whisper = w,
                language = "en",
                translate = false,
                threads = threads,
                speechProbability = ::energyVad,
                startSample = 0,
                onLines = { newLines, done, _ ->
                    lines += newLines
                    doneSamples = done
                    batches++
                },
            )
            // Feed it the way the app does: through the resampler, in uneven blocks.
            val resampler = Resampler(rate, rate)
            var i = 0
            while (i < audio.size) {
                val n = minOf(1777, audio.size - i)
                resampler.process(audio.copyOfRange(i, i + n), n, pipeline::addAudio)
                i += n
            }
            pipeline.finish()
        }
        lines.forEach { println("[${it.offsetMs} – ${it.endMs} ms] ${it.text}") }

        assertEquals(audio.size.toLong(), doneSamples)
        assertTrue(lines.isNotEmpty())
        val first = lines.filter { it.offsetMs < 20_000 }
        val second = lines.filter { it.offsetMs >= secondStartMs - 1_000 }
        assertFalse("nothing found in the first copy", first.isEmpty())
        assertFalse("nothing found in the second copy", second.isEmpty())
        val all = normalise(lines.joinToString(" ") { it.text })
        assertTrue("phrase should be heard twice: $all", all.split("ask not what your country").size - 1 >= 2)
        // Times point at the right places in the full recording.
        assertTrue("first line at ${first.first().offsetMs} ms", first.first().offsetMs in 2_500L..4_500L)
        assertTrue("second part at ${second.first().offsetMs} ms", second.first().offsetMs in (secondStartMs - 1_000)..(secondStartMs + 1_500))
        // Nothing invented in the 35 s of quiet in between.
        assertTrue(lines.none { it.offsetMs in (3_000L + speech.size / 16 + 2_000)..(secondStartMs - 2_000) })
        println("pieces sent to Whisper: $batches")
    }

    @Test
    fun recordingsAtOtherSampleRatesWorkToo() {
        requireSetup()
        val speech = readWav16kMono(File(wav))
        // Make a 44.1 kHz version (like a phone-call recording or music app would make).
        val inRate = 44_100
        val up = ShortArray((speech.size.toLong() * inRate / 16_000).toInt()) { j ->
            val pos = j * 16_000.0 / inRate
            val i0 = pos.toInt().coerceAtMost(speech.size - 2)
            val f = pos - i0
            (speech[i0] * (1 - f) + speech[i0 + 1] * f).toInt().toShort()
        }
        val out = ArrayList<Float>()
        val r = Resampler(inRate, 16_000)
        var i = 0
        while (i < up.size) {
            val n = minOf(4096, up.size - i)
            r.process(up.copyOfRange(i, i + n), n) { buf, count -> for (k in 0 until count) out += buf[k] }
            i += n
        }
        WhisperContext(model).use { w ->
            val text = w.transcribe(out.toFloatArray(), "en", false, threads).joinToString(" ") { it.text }
            println("From 44.1 kHz: $text")
            assertTrue(normalise(text).contains(phrase))
        }
    }

    // ── helpers ──

    /** A very simple voice detector for the test: loud = speech. */
    private fun energyVad(frame: FloatArray): Float {
        var sum = 0.0
        for (v in frame) sum += v * v
        return if (sqrt(sum / frame.size) > 0.01) 0.9f else 0.05f
    }

    private operator fun ShortArray.plus(other: ShortArray): ShortArray {
        val r = copyOf(size + other.size)
        System.arraycopy(other, 0, r, size, other.size)
        return r
    }

    /** Reads a 16-bit PCM .wav file (16 kHz, mono). */
    private fun readWav16kMono(file: File): ShortArray {
        val bytes = file.readBytes()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 0
        var sampleRate = 0
        var bits = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = b.getInt(pos + 4)
            if (id == "fmt ") {
                channels = b.getShort(pos + 10).toInt()
                sampleRate = b.getInt(pos + 12)
                bits = b.getShort(pos + 22).toInt()
            } else if (id == "data") {
                check(channels == 1 && sampleRate == 16_000 && bits == 16) { "need 16 kHz mono 16-bit" }
                val n = minOf(len, bytes.size - pos - 8) / 2
                return ShortArray(n) { b.getShort(pos + 8 + it * 2) }
            }
            pos += 8 + len + (len and 1)
        }
        error("no audio data in $file")
    }
}
