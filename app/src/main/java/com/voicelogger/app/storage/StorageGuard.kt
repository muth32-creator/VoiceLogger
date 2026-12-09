package com.voicelogger.app.storage

import android.content.Context
import android.os.StatFs
import com.voicelogger.app.core.AppSettings
import com.voicelogger.app.core.Formats
import com.voicelogger.app.core.Notifications
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps an eye on free storage.
 *
 * When free space drops below the limit from Settings (default 500 MB):
 *  • if "Auto-delete oldest" is ON  → the oldest recordings are deleted until there is
 *    enough space again (the newest recording is never deleted), and a warning is shown;
 *  • if it is OFF → only a warning is shown.
 */
object StorageGuard {

    data class Status(
        val freeBytes: Long = Long.MAX_VALUE,
        val limitBytes: Long = 0,
        val lastDeletedCount: Int = 0,
    ) {
        val isLow: Boolean get() = freeBytes < limitBytes
    }

    private val state = MutableStateFlow(Status())
    val status: StateFlow<Status> = state.asStateFlow()

    fun freeBytes(context: Context): Long = try {
        StatFs(StoragePaths.outputRoot(context).path).availableBytes
    } catch (e: Exception) {
        StatFs(context.filesDir.path).availableBytes
    }

    @Synchronized
    fun checkAndClean(context: Context): Status {
        val settings = AppSettings.get(context).current
        val limit = settings.storageLimitMb * 1024L * 1024L
        var free = freeBytes(context)
        var deleted = 0
        var deletedBytes = 0L

        if (free < limit && settings.autoDeleteOldest) {
            val index = SessionIndex.get(context)
            // Oldest first, never the newest one.
            val candidates = index.all.value.sortedBy { it.voiceStartMs }.dropLast(1)
            for (record in candidates) {
                if (free >= limit) break
                deletedBytes += record.sizeBytes
                index.delete(context, record)
                deleted++
                free = freeBytes(context)
            }
        }

        if (deleted > 0) {
            Notifications.storageWarning(
                context,
                "Only ${Formats.bytes(free)} free. Deleted the $deleted oldest recording(s) " +
                    "(${Formats.bytes(deletedBytes)}) to make room.",
            )
        } else if (free < limit) {
            Notifications.storageWarning(
                context,
                "Only ${Formats.bytes(free)} free (limit ${Formats.bytes(limit)}). " +
                    "Free up space or turn on auto-delete in Settings.",
            )
        }

        val result = Status(free, limit, deleted)
        state.value = result
        return result
    }

    /** Updates the free-space figure without deleting anything (for the Home screen). */
    fun refresh(context: Context) {
        val limit = AppSettings.get(context).current.storageLimitMb * 1024L * 1024L
        state.value = state.value.copy(freeBytes = freeBytes(context), limitBytes = limit)
    }
}
