package com.voicelogger.app.storage

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import java.io.File

/**
 * Where files go.
 *
 *  • Final recordings (visible to you in any file manager / over USB):
 *        Documents/VoiceLogger/2026-12-09/2026-12-09_07-39-15.m4a
 *        Documents/VoiceLogger/2026-12-09/2026-12-09_07-39-15.txt
 *        Documents/VoiceLogger/2026-12-09/2026-12-09_log.txt   ← daily log
 *  • Temporary 30-second chunks (private, auto-deleted):
 *        <app cache>/sessions/session_…/chunk_0001.pcm
 *
 * If the Documents folder can't be written (only possible on Android 8–10 when the
 * storage permission was refused), files go to the app's own folder instead:
 *        Android/data/com.voicelogger.app/files/VoiceLogger/…
 */
object StoragePaths {
    const val FOLDER_NAME = "VoiceLogger"

    @Suppress("DEPRECATION")
    fun publicRoot(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), FOLDER_NAME)

    fun fallbackRoot(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, FOLDER_NAME)

    /** The folder recordings are saved into right now. */
    fun outputRoot(context: Context): File {
        val public = publicRoot()
        return if (isWritable(public)) public else fallbackRoot(context).apply { mkdirs() }
    }

    fun isUsingFallback(context: Context): Boolean = outputRoot(context) != publicRoot()

    /** A short, human-friendly description of where files are saved. */
    fun displayPath(context: Context): String =
        if (isUsingFallback(context)) "Android/data/${context.packageName}/files/$FOLDER_NAME"
        else "Documents/$FOLDER_NAME"

    /** Private cache folder for the temporary chunk files. */
    fun cacheSessions(context: Context): File = File(context.cacheDir, "sessions")

    fun dayFolder(context: Context, day: String): File =
        File(outputRoot(context), day).apply { mkdirs() }

    fun dailyLogFile(context: Context, day: String): File =
        File(dayFolder(context, day), "${day}_log.txt")

    private fun isWritable(dir: File): Boolean = try {
        dir.mkdirs()
        if (!dir.isDirectory) {
            false
        } else {
            val probe = File(dir, ".write_test")
            probe.writeText("ok")
            probe.delete()
            true
        }
    } catch (e: Exception) {
        false
    }

    /** Tells Android's media index about new/changed files so they show up over USB right away. */
    fun scan(context: Context, vararg files: File) {
        try {
            MediaScannerConnection.scanFile(
                context.applicationContext, files.map { it.absolutePath }.toTypedArray(), null, null
            )
        } catch (_: Exception) {
        }
    }
}
