package com.voicelogger.app.recorder

import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Writes the audio of a running session into 30-second chunk files in the app's
 * private cache folder (see [PendingSession] for the folder layout).
 *
 * When the session ends, the finished folder is handed to [onSessionReady], which
 * joins all chunks into ONE .m4a file in the background.
 *
 * Plain Kotlin/Java only (no Android code).
 */
class SessionChunkWriter(
    private val sessionsRoot: File,
    /** Current chunk length in samples (read every time, so Settings changes apply). */
    private val chunkSamplesProvider: () -> Long,
    private val onSessionReady: (PendingSession) -> Unit,
) : VoiceSessionEngine.SessionSink {

    private var dir: File? = null
    private var out: OutputStream? = null
    private var chunkIndex = 0
    private var samplesInChunk = 0L
    private var bytes = ByteArray(4096)
    private var audioStartWallMs = 0L
    private var voiceStartWallMs = 0L

    /** Sessions opened while this is true are marked as phone calls. */
    @Volatile
    var markAsCall: Boolean = false

    private var currentIsCall = false

    /** The folder of the session being written right now (null when idle). */
    val activeDir: File? get() = dir

    /** Last write error, if any (e.g. storage full). Shown on the Home screen. */
    @Volatile
    var lastError: String? = null
        private set

    override fun openSession(audioStartWallMs: Long, voiceStartWallMs: Long) {
        closeStream()
        sessionsRoot.mkdirs()
        var d = File(sessionsRoot, "session_$voiceStartWallMs")
        var n = 2
        while (d.exists()) d = File(sessionsRoot, "session_${voiceStartWallMs}_${n++}")
        d.mkdirs()

        this.audioStartWallMs = audioStartWallMs
        this.voiceStartWallMs = voiceStartWallMs
        currentIsCall = markAsCall
        // keepSamples = -1 means "unknown yet"; if the app crashes now, everything is kept.
        PendingSession.writeMeta(d, audioStartWallMs, voiceStartWallMs, keepSamples = -1, isCall = currentIsCall)
        dir = d
        chunkIndex = 0
        openNextChunk()
    }

    override fun writeAudio(samples: ShortArray, offset: Int, length: Int) {
        if (dir == null) return
        var pos = offset
        var remaining = length
        try {
            while (remaining > 0) {
                val chunkLimit = chunkSamplesProvider().coerceAtLeast(1)
                if (samplesInChunk >= chunkLimit) openNextChunk()
                val room = (chunkLimit - samplesInChunk).coerceAtLeast(1).toInt()
                val n = minOf(remaining, room)
                if (bytes.size < n * 2) bytes = ByteArray(n * 2)
                // 16-bit little-endian, the standard PCM byte order.
                for (i in 0 until n) {
                    val s = samples[pos + i].toInt()
                    bytes[2 * i] = s.toByte()
                    bytes[2 * i + 1] = (s shr 8).toByte()
                }
                out?.write(bytes, 0, n * 2)
                samplesInChunk += n
                pos += n
                remaining -= n
            }
        } catch (e: IOException) {
            lastError = "Could not write audio: ${e.message}"
        }
    }

    override fun closeSession(keepSamples: Long, reason: VoiceSessionEngine.EndReason) {
        val d = dir ?: return
        closeStream()
        dir = null
        try {
            PendingSession.writeMeta(d, audioStartWallMs, voiceStartWallMs, keepSamples, currentIsCall)
        } catch (e: IOException) {
            lastError = "Could not finish session: ${e.message}"
        }
        onSessionReady(PendingSession(d, audioStartWallMs, voiceStartWallMs, keepSamples, currentIsCall))
    }

    private fun openNextChunk() {
        closeStream()
        val d = dir ?: return
        chunkIndex++
        val file = File(d, "chunk_%04d.pcm".format(chunkIndex))
        out = BufferedOutputStream(file.outputStream(), 64 * 1024)
        samplesInChunk = 0
    }

    private fun closeStream() {
        try {
            out?.flush()
            out?.close()
        } catch (e: IOException) {
            lastError = "Could not close chunk: ${e.message}"
        }
        out = null
    }
}
