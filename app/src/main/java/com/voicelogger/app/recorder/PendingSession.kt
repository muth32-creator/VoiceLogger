package com.voicelogger.app.recorder

import java.io.File
import java.util.Properties

/**
 * A finished (or crashed) session that is waiting in the cache folder to be joined
 * into one .m4a file.
 *
 * Folder layout (inside the app's private cache folder):
 *
 *   cache/sessions/session_1765246155000/
 *       meta.properties      ← clock times + how many samples to keep
 *       chunk_0001.pcm       ← first 30 s of kept audio (raw 16-bit PCM)
 *       chunk_0002.pcm       ← next 30 s ...
 *
 * Plain Kotlin/Java only, so it can be tested on a PC.
 */
data class PendingSession(
    val dir: File,
    /** Clock time of the first sample in chunk_0001. */
    val audioStartWallMs: Long,
    /** Clock time the voice started (used for the file name). */
    val voiceStartWallMs: Long,
    /** How many samples to keep. -1 = unknown (app crashed mid-session) → keep everything. */
    val keepSamples: Long,
    /** True if this audio was recorded during a phone call. */
    val isCall: Boolean = false,
) {
    /** The chunk files in recording order. */
    fun chunkFiles(): List<File> =
        dir.listFiles { f -> f.name.startsWith("chunk_") && f.name.endsWith(".pcm") }
            ?.sortedBy { it.name }
            ?: emptyList()

    /** Total samples actually present on disk. */
    fun availableSamples(): Long = chunkFiles().sumOf { it.length() / 2 }

    /** Samples that will end up in the final file. */
    fun samplesToKeep(): Long {
        val available = availableSamples()
        return if (keepSamples < 0) available else minOf(keepSamples, available)
    }

    companion object {
        private const val META = "meta.properties"
        private const val SAVED_MARKER = "saved.marker"

        fun writeMeta(
            dir: File,
            audioStartWallMs: Long,
            voiceStartWallMs: Long,
            keepSamples: Long,
            isCall: Boolean = false,
        ) {
            val p = Properties()
            p["isCall"] = isCall.toString()
            p["audioStartWallMs"] = audioStartWallMs.toString()
            p["voiceStartWallMs"] = voiceStartWallMs.toString()
            p["keepSamples"] = keepSamples.toString()
            File(dir, META).outputStream().use { p.store(it, "VoiceLogger session") }
        }

        /** Reads a session folder back (used for crash recovery). Returns null if invalid. */
        fun read(dir: File): PendingSession? {
            val metaFile = File(dir, META)
            if (!metaFile.exists()) return null
            return try {
                val p = Properties()
                metaFile.inputStream().use { p.load(it) }
                PendingSession(
                    dir = dir,
                    audioStartWallMs = p.getProperty("audioStartWallMs").toLong(),
                    voiceStartWallMs = p.getProperty("voiceStartWallMs").toLong(),
                    keepSamples = p.getProperty("keepSamples", "-1").toLong(),
                    isCall = p.getProperty("isCall", "false").toBoolean(),
                )
            } catch (e: Exception) {
                null
            }
        }

        fun markSaved(dir: File) {
            File(dir, SAVED_MARKER).writeText("ok")
        }

        fun isMarkedSaved(dir: File): Boolean = File(dir, SAVED_MARKER).exists()
    }
}
