package com.voicelogger.app.transcription

import android.content.Context
import android.os.Process
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.voicelogger.app.core.AppSettings
import com.voicelogger.app.storage.SessionIndex
import com.voicelogger.app.storage.TextFiles
import com.voicelogger.app.storage.TranscriptLine
import com.voicelogger.app.storage.TranscriptStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Transcribes one saved recording in the background with WorkManager, so the
 * microphone is never interrupted. Recordings are processed one after another.
 *
 * Android stops background jobs after ~10 minutes. For long recordings we save a
 * "checkpoint" after every finished sentence; when Android runs the job again it
 * continues from there instead of starting over.
 */
class TranscriptionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = coroutineScope {
        val id = inputData.getString(KEY_ID) ?: return@coroutineScope Result.success()
        val force = inputData.getBoolean(KEY_FORCE, false)

        // If Android stops this job, tell Whisper to stop right away instead of
        // finishing the current 30-second piece first.
        val stopWatcher = launch {
            try {
                awaitCancellation()
            } finally {
                if (isStopped) WhisperLib.requestAbort()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                try {
                    // Only one recording is transcribed at a time (the AI models are big).
                    synchronized(ENGINE_LOCK) { transcribe(id, force) }
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    // Stopped by Android in the middle: not a real failure, continue later.
                    if (isStopped) return@withContext Result.retry()
                    Log.e(TAG, "Transcription of $id failed", t)
                    SessionIndex.get(applicationContext)
                        .update(id) { it.copy(status = TranscriptStatus.FAILED, error = t.message ?: t.javaClass.simpleName) }
                        ?.let { TextFiles.writeTranscript(applicationContext, it) }
                    // Never return failure(): it would also cancel the recordings queued after this one.
                    Result.success()
                }
            }
        } finally {
            stopWatcher.cancel()
        }
    }

    private fun transcribe(id: String, force: Boolean): Result {
        val context = applicationContext
        val index = SessionIndex.get(context)
        val record = index.find(id) ?: return Result.success()
        if (!force && (record.status == TranscriptStatus.DONE || record.status == TranscriptStatus.EMPTY)) {
            return Result.success() // already done (duplicate request)
        }
        val audio = File(record.audioPath)
        if (!audio.exists()) {
            index.update(id) { it.copy(status = TranscriptStatus.FAILED, error = "Audio file is missing") }
            return Result.success()
        }

        val key = record.language
        val checkpoint = Checkpoint.load(context, id, key)
        val totalMs = record.audioDurationMs.coerceAtLeast(1)
        val onLines: (List<TranscriptLine>, Long, Int) -> Unit = { lines, samplesDone, sampleRate ->
            checkpoint.lines += lines
            checkpoint.samplesDone = samplesDone
            checkpoint.save()
            val percent = (samplesDone * 1000 / sampleRate * 100 / totalMs).toInt().coerceIn(0, 99)
            index.update(id, persist = false) { it.copy(progress = percent) }
        }

        if (Transcribers.isWhisper(key)) {
            // ── Whisper AI ──
            val whisperKey = WhisperKey.parse(key)
            if (!WhisperModels.isSupported(context)) {
                index.update(id) {
                    it.copy(
                        status = TranscriptStatus.FAILED,
                        error = "This phone's processor can't run Whisper AI. Choose Vosk in Settings › Speech-to-text, then tap Transcribe again.",
                    )
                }?.let { TextFiles.writeTranscript(context, it) }
                return Result.success()
            }
            if (!WhisperModels.isInstalled(context, whisperKey.model)) {
                index.update(id) { it.copy(status = TranscriptStatus.NO_MODEL, progress = 0) }
                    ?.let { TextFiles.writeTranscript(context, it) }
                return Result.success()
            }
            index.update(id) { it.copy(status = TranscriptStatus.RUNNING, error = null) }
            withBackgroundPriority {
                WhisperTranscriber(context, WhisperModels.file(context, whisperKey.model)).use { t ->
                    t.transcribe(
                        audio = audio,
                        startSample = checkpoint.samplesDone,
                        language = whisperKey.language,
                        translate = whisperKey.translate,
                        onLines = onLines,
                        isCancelled = { isStopped },
                    )
                }
            }
        } else {
            // ── Vosk ──
            val modelDir = SpeechModels.ensureReady(context, key)
            if (modelDir == null) {
                index.update(id) { it.copy(status = TranscriptStatus.NO_MODEL, progress = 0) }
                    ?.let { TextFiles.writeTranscript(context, it) }
                return Result.success()
            }
            index.update(id) { it.copy(status = TranscriptStatus.RUNNING, error = null) }
            withBackgroundPriority {
                VoskTranscriber(modelDir).use { t ->
                    t.transcribe(
                        audio = audio,
                        startSample = checkpoint.samplesDone,
                        onLines = onLines,
                        isCancelled = { isStopped },
                    )
                }
            }
        }

        // Android interrupted us: WorkManager runs the job again later and we resume.
        if (isStopped) return Result.retry()

        val lines = checkpoint.lines.sortedBy { it.offsetMs }
        index.update(id) {
            it.copy(
                status = if (lines.isEmpty()) TranscriptStatus.EMPTY else TranscriptStatus.DONE,
                progress = 100,
                lines = lines,
                error = null,
            )
        }?.let { TextFiles.writeTranscript(context, it) }
        checkpoint.delete()
        return Result.success()
    }

    /**
     * Runs [block] at low priority, so the recorder always comes first. (Just above
     * THREAD_PRIORITY_BACKGROUND, which on many phones would also lock the work onto
     * the slowest processor cores.)
     */
    private inline fun withBackgroundPriority(block: () -> Unit) {
        val oldPriority = Process.getThreadPriority(Process.myTid())
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE)
        try {
            block()
        } finally {
            Process.setThreadPriority(oldPriority)
        }
    }

    /** Progress saved to disk so an interrupted transcription can continue. */
    private class Checkpoint(
        private val file: File,
        private val language: String,
        var samplesDone: Long,
        val lines: MutableList<TranscriptLine>,
    ) {
        fun save() {
            val json = JSONObject()
                .put("language", language)
                .put("samplesDone", samplesDone)
                .put("lines", JSONArray().apply {
                    lines.forEach { put(JSONObject().put("o", it.offsetMs).put("e", it.endMs).put("t", it.text)) }
                })
            file.parentFile?.mkdirs()
            file.writeText(json.toString())
        }

        fun delete() {
            file.delete()
        }

        companion object {
            fun file(context: Context, id: String) = File(context.filesDir, "transcribe_progress/$id.json")

            fun load(context: Context, id: String, language: String): Checkpoint {
                val f = file(context, id)
                if (f.exists()) {
                    try {
                        val json = JSONObject(f.readText())
                        if (json.optString("language") == language) {
                            val arr = json.optJSONArray("lines") ?: JSONArray()
                            val lines = (0 until arr.length()).map { i ->
                                val l = arr.getJSONObject(i)
                                TranscriptLine(l.getLong("o"), l.getLong("e"), l.getString("t"))
                            }.toMutableList()
                            return Checkpoint(f, language, json.optLong("samplesDone", 0), lines)
                        }
                    } catch (_: Exception) {
                    }
                }
                return Checkpoint(f, language, 0L, mutableListOf())
            }
        }
    }

    companion object {
        private const val TAG = "TranscriptionWorker"
        private const val KEY_ID = "session_id"
        private const val KEY_FORCE = "force"
        private const val QUEUE = "voicelogger-transcription"
        private val ENGINE_LOCK = Any()

        /** Adds a recording to the transcription queue. */
        fun enqueue(context: Context, id: String, force: Boolean = false) {
            val onlyWhileCharging = AppSettings.get(context).current.transcribeOnlyWhileCharging
            val request = OneTimeWorkRequestBuilder<TranscriptionWorker>()
                .setInputData(workDataOf(KEY_ID to id, KEY_FORCE to force))
                .setConstraints(Constraints.Builder().setRequiresCharging(onlyWhileCharging).build())
                .addTag("transcription")
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        /** Transcribe a recording again with the current Settings (engine, model, language). */
        fun retranscribe(context: Context, id: String) {
            val language = Transcribers.currentKey(context, AppSettings.get(context).current)
            Checkpoint.file(context, id).delete()
            SessionIndex.get(context)
                .update(id) { it.copy(language = language, status = TranscriptStatus.PENDING, progress = 0, lines = emptyList()) }
                ?.let { TextFiles.writeTranscript(context, it) }
            enqueue(context, id, force = true)
        }

        /**
         * Starts the queue again, e.g. after "Only while charging" was changed, so the
         * new rule also applies to recordings that were already waiting.
         */
        fun restartQueue(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(QUEUE)
            SessionIndex.get(context).all.value
                .filter { it.status == TranscriptStatus.PENDING || it.status == TranscriptStatus.RUNNING }
                .sortedBy { it.voiceStartMs }
                .forEach { enqueue(context, it.id) }
        }

        /** Queue every recording that has no transcript yet. */
        fun enqueueAllWaiting(context: Context) {
            val language = Transcribers.currentKey(context, AppSettings.get(context).current)
            val index = SessionIndex.get(context)
            index.all.value
                .filter {
                    it.status == TranscriptStatus.PENDING || it.status == TranscriptStatus.NO_MODEL ||
                        it.status == TranscriptStatus.FAILED
                }
                .sortedBy { it.voiceStartMs }
                .forEach { record ->
                    if (record.status != TranscriptStatus.PENDING) {
                        index.update(record.id) { it.copy(status = TranscriptStatus.PENDING, language = language) }
                            ?.let { TextFiles.writeTranscript(context, it) }
                    }
                    enqueue(context, record.id)
                }
        }
    }
}
