package com.voicelogger.app.recorder

import android.content.Context
import android.util.Log
import com.voicelogger.app.audio.AacEncoder
import com.voicelogger.app.audio.AudioConfig
import com.voicelogger.app.core.AppSettings
import com.voicelogger.app.core.Formats
import com.voicelogger.app.storage.SessionIndex
import com.voicelogger.app.storage.SessionRecord
import com.voicelogger.app.storage.StorageGuard
import com.voicelogger.app.storage.StoragePaths
import com.voicelogger.app.storage.TextFiles
import com.voicelogger.app.storage.TranscriptStatus
import com.voicelogger.app.transcription.TranscriptionWorker
import com.voicelogger.app.transcription.Transcribers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.concurrent.Executors

/**
 * The SAVING step of the loop, done on its own background thread so the
 * microphone never has to wait:
 *
 *   1. join all 30-second chunk files of the session into ONE .m4a (AAC) file,
 *      cutting off the silent tail (keeps 2 s after the last word),
 *   2. copy it to Documents/VoiceLogger/<day>/<start time>.m4a,
 *   3. write the .txt file and add a line to the daily log,
 *   4. queue the speech-to-text job (WorkManager),
 *   5. delete the temporary chunks and check free storage.
 */
class SessionSaver private constructor(private val app: Context) {

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VoiceLogger-saver").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private val queuedDirs: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val pending = MutableStateFlow(0)

    /** How many sessions are waiting to be saved. */
    val pendingCount: StateFlow<Int> = pending.asStateFlow()

    fun enqueue(session: PendingSession) {
        if (!queuedDirs.add(session.dir.absolutePath)) return // already queued
        pending.value = queuedDirs.size
        executor.execute {
            try {
                save(session)
            } catch (t: Throwable) {
                Log.e(TAG, "Saving ${session.dir.name} failed", t)
                RecorderStatus.change { it.copy(message = "Could not save a recording: ${t.message}") }
            } finally {
                queuedDirs.remove(session.dir.absolutePath)
                pending.value = queuedDirs.size
            }
        }
    }

    /**
     * Crash recovery: if the app was killed in the middle of a session, its chunk
     * files are still in the cache folder. Save them now (nothing is lost).
     */
    fun recoverLeftovers(activeDir: File?) {
        val root = StoragePaths.cacheSessions(app)
        root.listFiles()?.filter { it.isDirectory && it != activeDir }?.forEach { dir ->
            if (queuedDirs.contains(dir.absolutePath)) return@forEach
            if (PendingSession.isMarkedSaved(dir)) {
                dir.deleteRecursively()
                return@forEach
            }
            val session = PendingSession.read(dir)
            if (session == null || session.availableSamples() == 0L) {
                dir.deleteRecursively()
            } else {
                Log.i(TAG, "Recovering unsaved session ${dir.name}")
                enqueue(session)
            }
        }
    }

    private fun save(session: PendingSession) {
        val keepSamples = session.samplesToKeep()
        if (keepSamples < AudioConfig.msToSamples(MIN_SESSION_MS)) {
            session.dir.deleteRecursively()
            return
        }
        val settings = AppSettings.get(app).current
        val index = SessionIndex.get(app)
        val voiceStartMs = session.voiceStartWallMs.coerceAtLeast(session.audioStartWallMs)

        // File names = the real clock time the voice started.
        val baseId = Formats.fileId(voiceStartMs) + if (session.isCall) "_call" else ""
        val dayDir = StoragePaths.dayFolder(app, Formats.day(voiceStartMs))
        var id = baseId
        var n = 2
        while (File(dayDir, "$id.m4a").exists() || index.find(id) != null) id = "${baseId}_${n++}"
        var audioFile = File(dayDir, "$id.m4a")

        // 1) Join all chunks into one compressed file (written to the cache first).
        val temp = File(app.cacheDir, "encoding_$id.m4a")
        AacEncoder(temp).use { encoder ->
            val buffer = ByteArray(64 * 1024)
            var bytesLeft = keepSamples * 2
            for (chunk in session.chunkFiles()) {
                if (bytesLeft <= 0) break
                chunk.inputStream().use { input ->
                    while (bytesLeft > 0) {
                        val want = minOf(buffer.size.toLong(), bytesLeft).toInt()
                        val got = readFully(input, buffer, want)
                        if (got <= 0) break
                        encoder.write(buffer, 0, got)
                        bytesLeft -= got
                    }
                }
            }
            encoder.finish()
            if (!encoder.hasAudio) throw IOException("The encoder produced no audio")
        }

        // 2) Move it to the visible folder. (If a file with that name exists but belongs to an
        //    earlier installation of the app, Android won't let us replace it: pick another name.)
        var attempt = 0
        while (true) {
            try {
                temp.copyTo(audioFile, overwrite = false)
                break
            } catch (e: IOException) {
                if (++attempt > 5) throw e
                id = "${baseId}_${n++}"
                audioFile = File(dayDir, "$id.m4a")
            }
        }
        val textFile = File(dayDir, "$id.txt")
        temp.delete()
        PendingSession.markSaved(session.dir)

        // 3) Text file + daily log.
        val record = SessionRecord(
            id = id,
            audioPath = audioFile.absolutePath,
            textPath = textFile.absolutePath,
            audioStartMs = session.audioStartWallMs,
            voiceStartMs = voiceStartMs,
            endMs = session.audioStartWallMs + AudioConfig.samplesToMs(keepSamples),
            sizeBytes = audioFile.length(),
            language = Transcribers.currentKey(app, settings),
            status = TranscriptStatus.PENDING,
            kind = if (session.isCall) SessionRecord.KIND_CALL else SessionRecord.KIND_VOICE,
            title = if (session.isCall) "recorded with the microphone" else null,
        )
        index.put(record)
        TextFiles.writeTranscript(app, record)
        TextFiles.appendDailyLog(app, record)
        StoragePaths.scan(app, audioFile)

        // 4) Speech-to-text in the background.
        TranscriptionWorker.enqueue(app, record.id)

        // 5) Clean up and check storage.
        session.dir.deleteRecursively()
        StorageGuard.checkAndClean(app)
        Log.i(TAG, "Saved ${audioFile.name} (${Formats.durationLong(record.durationMs)})")
    }

    /** Reads until [want] bytes were read or the file ended. */
    private fun readFully(input: InputStream, buffer: ByteArray, want: Int): Int {
        var total = 0
        while (total < want) {
            val r = input.read(buffer, total, want - total)
            if (r < 0) break
            total += r
        }
        return total
    }

    companion object {
        private const val TAG = "SessionSaver"
        private const val MIN_SESSION_MS = 500L

        @Volatile private var instance: SessionSaver? = null

        fun get(context: Context): SessionSaver =
            instance ?: synchronized(this) {
                instance ?: SessionSaver(context.applicationContext).also { instance = it }
            }
    }
}
