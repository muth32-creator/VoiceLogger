package com.voicelogger.app.transcription

import java.io.Closeable

/**
 * Kotlin side of the JNI bridge to whisper.cpp (see app/src/main/cpp/whisper_jni.cpp).
 * Plain Kotlin/Java only, so it is also used by the automatic self-test on GitHub.
 */
object WhisperLib {
    @Volatile
    private var loaded = false

    /** Loads libwhisper_jni.so. Returns false if it is not available on this phone. */
    @Synchronized
    fun load(): Boolean {
        if (!loaded) {
            try {
                System.loadLibrary("whisper_jni")
                loaded = true
            } catch (e: UnsatisfiedLinkError) {
                loaded = false
            }
        }
        return loaded
    }

    /** Asks a running transcription to stop as soon as possible (safe to call any time). */
    fun requestAbort() {
        if (loaded) nativeAbort()
    }

    @JvmStatic external fun nativeInit(modelPath: String): Long
    @JvmStatic external fun nativeFree(ctx: Long)
    @JvmStatic external fun nativeTranscribe(
        ctx: Long, samples: FloatArray, language: String, translate: Boolean, threads: Int,
    ): Int
    @JvmStatic external fun nativeSegmentText(ctx: Long, index: Int): ByteArray
    @JvmStatic external fun nativeSegmentStartMs(ctx: Long, index: Int): Long
    @JvmStatic external fun nativeSegmentEndMs(ctx: Long, index: Int): Long
    @JvmStatic external fun nativeDetectedLanguage(ctx: Long): ByteArray
    @JvmStatic external fun nativeAbort()
    @JvmStatic external fun nativeSystemInfo(): ByteArray
}

/** The model file could not be loaded (damaged or incomplete download). */
class WhisperModelException(message: String) : Exception(message)

/** One piece of recognised text with times relative to the audio that was passed in. */
data class WhisperSegment(val startMs: Long, val endMs: Long, val text: String)

/** A loaded Whisper model. Load once, transcribe many pieces, then close. */
class WhisperContext(modelPath: String) : Closeable {
    private var ptr: Long

    init {
        check(WhisperLib.load()) { "The Whisper engine is not available on this phone" }
        ptr = WhisperLib.nativeInit(modelPath)
        if (ptr == 0L) throw WhisperModelException("Could not load the Whisper model (the file is damaged)")
    }

    /** Language whisper detected for the last piece, e.g. "en" or "ta". */
    var lastLanguage: String = ""
        private set

    /**
     * Transcribes up to ~30 s of 16 kHz mono audio.
     * @param language "auto", "en", "ta", …
     * @param translate true = output English text whatever language was spoken
     */
    fun transcribe(samples: FloatArray, language: String, translate: Boolean, threads: Int): List<WhisperSegment> {
        check(ptr != 0L) { "Whisper model already closed" }
        val n = WhisperLib.nativeTranscribe(ptr, samples, language, translate, threads)
        if (n < 0) throw IllegalStateException("Whisper failed on this piece of audio (code $n)")
        lastLanguage = String(WhisperLib.nativeDetectedLanguage(ptr), Charsets.UTF_8)
        return (0 until n).map { i ->
            WhisperSegment(
                startMs = WhisperLib.nativeSegmentStartMs(ptr, i),
                endMs = WhisperLib.nativeSegmentEndMs(ptr, i),
                text = String(WhisperLib.nativeSegmentText(ptr, i), Charsets.UTF_8).trim(),
            )
        }
    }

    override fun close() {
        if (ptr != 0L) {
            WhisperLib.nativeFree(ptr)
            ptr = 0L
        }
    }

    companion object {
        /** Whisper sometimes "hears" these in noise; they are dropped. */
        private val junk = Regex("""^[\s\p{Punct}♪♫…]*$|^[\[(*].*[\])*]$""")
        private val knownHallucinations = setOf(
            "thanks for watching!", "thank you for watching.", "thank you for watching!",
            "please subscribe.", "subtitles by the amara.org community",
        )

        fun isJunk(text: String): Boolean {
            val t = text.trim()
            return t.isEmpty() || junk.matches(t) || t.lowercase() in knownHallucinations
        }
    }
}
