package com.voicelogger.app.storage

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

/**
 * The app's list of saved recordings.
 *
 * Each recording has a small JSON file in the app's private folder
 * (files/index/<id>.json) holding times, status and transcript lines.
 * The list is kept in memory as a StateFlow, so the Recordings screen updates
 * automatically when a recording is saved or a transcript finishes.
 */
class SessionIndex private constructor(context: Context) {

    private val dir = File(context.filesDir, "index").apply { mkdirs() }
    private val records = LinkedHashMap<String, SessionRecord>()
    private val state = MutableStateFlow<List<SessionRecord>>(emptyList())

    /** All recordings, newest first. */
    val all: StateFlow<List<SessionRecord>> = state.asStateFlow()

    init {
        dir.listFiles { f -> f.name.endsWith(".json") }?.forEach { file ->
            try {
                val rec = SessionRecord.fromJson(JSONObject(file.readText()))
                // A transcription that was running when the app died is pending again.
                records[rec.id] = if (rec.status == TranscriptStatus.RUNNING) {
                    rec.copy(status = TranscriptStatus.PENDING)
                } else rec
            } catch (e: Exception) {
                Log.w(TAG, "Skipping broken index file ${file.name}", e)
            }
        }
        publish()
    }

    @Synchronized
    fun find(id: String): SessionRecord? = records[id]

    @Synchronized
    fun put(record: SessionRecord) {
        records[record.id] = record
        save(record)
        publish()
    }

    /** Changes one record. [persist] = false for very frequent updates like progress %. */
    @Synchronized
    fun update(id: String, persist: Boolean = true, change: (SessionRecord) -> SessionRecord): SessionRecord? {
        val old = records[id] ?: return null
        val new = change(old)
        records[id] = new
        if (persist) save(new)
        publish()
        return new
    }

    /** Deletes the recording's audio + text files and forgets it. */
    @Synchronized
    fun delete(context: Context, record: SessionRecord) {
        val audio = File(record.audioPath)
        val text = File(record.textPath)
        audio.delete()
        text.delete()
        File(dir, "${record.id}.json").delete()
        records.remove(record.id)
        publish()
        StoragePaths.scan(context, audio, text)
    }

    /** Forgets recordings whose audio file was deleted outside the app (e.g. in a file manager). */
    @Synchronized
    fun dropMissingFiles() {
        val missing = records.values.filter { !File(it.audioPath).exists() }
        if (missing.isEmpty()) return
        missing.forEach {
            records.remove(it.id)
            File(dir, "${it.id}.json").delete()
        }
        publish()
    }

    private fun save(record: SessionRecord) {
        try {
            val tmp = File(dir, "${record.id}.json.tmp")
            tmp.writeText(record.toJson().toString())
            tmp.renameTo(File(dir, "${record.id}.json"))
        } catch (e: Exception) {
            Log.e(TAG, "Could not save index for ${record.id}", e)
        }
    }

    private fun publish() {
        state.value = records.values.sortedByDescending { it.voiceStartMs }
    }

    companion object {
        private const val TAG = "SessionIndex"

        @Volatile private var instance: SessionIndex? = null

        fun get(context: Context): SessionIndex =
            instance ?: synchronized(this) {
                instance ?: SessionIndex(context.applicationContext).also { instance = it }
            }
    }
}
