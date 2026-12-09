package com.voicelogger.app.calls

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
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
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * RELIABLE call recording: most phones sold in India (Samsung, Xiaomi/Redmi/POCO,
 * OnePlus, Realme, Oppo, Vivo, iQOO…) have call recording built into their own Phone
 * app. Those recordings are saved as audio files (in folders like Recordings/Call).
 *
 * VoiceLogger finds new call recordings, copies them into
 * Documents/VoiceLogger/<day>/ (name = real start time + "_call"), writes the .txt and
 * the daily-log line, and transcribes them — exactly like its own recordings.
 *
 * Scans happen 15 s after each call ends (while the recorder runs) and whenever the
 * app is opened.
 */
object CallImporter {
    private const val TAG = "CallImporter"
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "VoiceLogger-calls").apply { priority = Thread.NORM_PRIORITY - 1 }
    }

    private val result = MutableStateFlow<String?>(null)

    /** A short line for the Settings screen, e.g. "Added 2 call recordings at 10:42". */
    val lastResult: StateFlow<String?> = result.asStateFlow()

    /** The permission needed to read other apps' audio files. */
    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED

    /** Scan in the background after [delayMs]. */
    fun scheduleScan(context: Context, delayMs: Long = 0L) {
        val app = context.applicationContext
        scheduler.schedule({
            try {
                scanNow(app)
            } catch (t: Throwable) {
                Log.e(TAG, "Scan failed", t)
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    /** Imports every new dialer call recording. Returns how many were added. */
    @Synchronized
    fun scanNow(context: Context): Int {
        val app = context.applicationContext
        val settings = AppSettings.get(app).current
        if (!settings.importCallRecordings) return 0
        if (!hasPermission(app)) {
            result.value = "Permission to read audio files is missing"
            return 0
        }

        val keysFile = File(app.filesDir, "imported_calls.txt")
        val imported = if (keysFile.exists()) keysFile.readLines().toMutableSet() else mutableSetOf()
        val collection: Uri = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val columns = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA,
        )
        if (Build.VERSION.SDK_INT >= 29) columns += MediaStore.Audio.Media.RELATIVE_PATH

        // Recordings from one day before the option was switched on, and newer.
        val sinceSec = (settings.callImportSinceMs - DAY_MS).coerceAtLeast(0) / 1000
        val nowSec = System.currentTimeMillis() / 1000
        var added = 0

        app.contentResolver.query(
            collection,
            columns.toTypedArray(),
            "${MediaStore.Audio.Media.DATE_MODIFIED} >= ?",
            arrayOf(sinceSec.toString()),
            "${MediaStore.Audio.Media.DATE_MODIFIED} ASC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val modCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            @Suppress("DEPRECATION")
            val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val relCol = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) else -1

            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val name = c.getString(nameCol) ?: continue
                val modifiedSec = c.getLong(modCol)
                val size = c.getLong(sizeCol)
                val folder = buildString {
                    if (relCol >= 0) append(c.getString(relCol) ?: "")
                    append('|')
                    if (dataCol >= 0) append(c.getString(dataCol) ?: "")
                }.lowercase()

                // Only call recordings, never our own files.
                val looksLikeCall = folder.contains("call") || name.lowercase().contains("call")
                if (!looksLikeCall || folder.contains("voicelogger")) continue
                if (size < 2048) continue
                if (nowSec - modifiedSec < 10) continue // still being written
                val key = "$id:$size"
                if (key in imported) continue

                try {
                    importOne(
                        app,
                        uri = ContentUris.withAppendedId(collection, id),
                        displayName = name,
                        modifiedMs = modifiedSec * 1000,
                        durationMs = c.getLong(durCol),
                    )
                    imported += key
                    added++
                } catch (e: Exception) {
                    Log.e(TAG, "Could not import $name", e)
                }
            }
        }
        keysFile.writeText(imported.joinToString("\n"))
        result.value = if (added > 0) {
            "Added $added call recording(s) at ${Formats.clockShort(System.currentTimeMillis())}"
        } else {
            "No new call recordings (checked ${Formats.clockShort(System.currentTimeMillis())})"
        }
        if (added > 0) StorageGuard.checkAndClean(app)
        return added
    }

    private fun importOne(context: Context, uri: Uri, displayName: String, modifiedMs: Long, durationMs: Long) {
        val index = SessionIndex.get(context)
        val settings = AppSettings.get(context).current
        // Real start time: from the file name if the dialer put it there, else end time minus length.
        val start = parseStartTime(displayName, modifiedMs) ?: (modifiedMs - durationMs.coerceAtLeast(0))
        val ext = displayName.substringAfterLast('.', "m4a").lowercase().take(5)
        val dayDir = StoragePaths.dayFolder(context, Formats.day(start))
        val baseId = Formats.fileId(start) + "_call"
        var id = baseId
        var n = 2
        while (File(dayDir, "$id.$ext").exists() || index.find(id) != null) id = "${baseId}_${n++}"
        val target = File(dayDir, "$id.$ext")

        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { input.copyTo(it) }
        } ?: throw IllegalStateException("Cannot open $displayName")

        val length = if (durationMs > 0) durationMs else readDuration(target)
        val record = SessionRecord(
            id = id,
            audioPath = target.absolutePath,
            textPath = File(dayDir, "$id.txt").absolutePath,
            audioStartMs = start,
            voiceStartMs = start,
            endMs = start + length,
            sizeBytes = target.length(),
            language = Transcribers.currentKey(context, settings),
            status = TranscriptStatus.PENDING,
            kind = SessionRecord.KIND_CALL,
            title = titleFrom(displayName),
        )
        index.put(record)
        TextFiles.writeTranscript(context, record)
        TextFiles.appendDailyLog(context, record)
        StoragePaths.scan(context, target)
        TranscriptionWorker.enqueue(context, record.id)
        Log.i(TAG, "Imported call recording $displayName as ${target.name}")
    }

    private fun readDuration(file: File): Long = try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            r.release()
        }
    } catch (e: Exception) {
        0L
    }

    // e.g. "John_20261209073915.mp3", "John 2026-12-09 07-39-15.m4a"
    private val fullDate = Regex("""(20\d{2})[-_.]?(\d{2})[-_.]?(\d{2})[ _\-T.]?(\d{2})[-_.:]?(\d{2})[-_.:]?(\d{2})""")

    // Samsung style: "Call recording John_261209_073915.m4a" (yyMMdd_HHmmss)
    private val shortDate = Regex("""(?<!\d)(\d{2})(\d{2})(\d{2})_(\d{2})(\d{2})(\d{2})(?!\d)""")

    /** Reads the call's start time from the file name; null if there is none. */
    fun parseStartTime(name: String, referenceMs: Long): Long? {
        for ((regex, isShort) in listOf(fullDate to false, shortDate to true)) {
            for (m in regex.findAll(name)) {
                val g = m.groupValues.drop(1).map { it.toInt() }
                val year = if (isShort) 2000 + g[0] else g[0]
                if (g[1] !in 1..12 || g[2] !in 1..31 || g[3] > 23 || g[4] > 59 || g[5] > 59) continue
                val t = Calendar.getInstance().apply {
                    clear()
                    set(year, g[1] - 1, g[2], g[3], g[4], g[5])
                }.timeInMillis
                // Must be close to the file's own date, otherwise it was a phone number.
                if (abs(t - referenceMs) < 2 * DAY_MS) return t
            }
        }
        return null
    }

    /** "Call recording John_261209_073915.m4a" → "John". */
    fun titleFrom(name: String): String? {
        var t = name.substringBeforeLast('.')
        t = fullDate.replace(t, " ")
        t = shortDate.replace(t, " ")
        t = t.replace(Regex("(?i)call[ _-]?(recording|record|rec)?"), " ")
        t = t.replace('_', ' ').replace(Regex("\\s+"), " ").trim(' ', '-', '.', '@')
        return t.ifBlank { null }
    }
}
