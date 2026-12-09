package com.voicelogger.app.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * All date / time / size formatting in one place.
 * English month names are used on purpose so the .txt files always look the same.
 */
object Formats {

    private fun format(pattern: String, ms: Long): String =
        SimpleDateFormat(pattern, Locale.ENGLISH).format(Date(ms))

    /** 2026-12-09_07-39-15  (file names) */
    fun fileId(ms: Long) = format("yyyy-MM-dd_HH-mm-ss", ms)

    /** 2026-12-09  (day folders and daily log names) */
    fun day(ms: Long) = format("yyyy-MM-dd", ms)

    /** 07:39:15 */
    fun clock(ms: Long) = format("HH:mm:ss", ms)

    /** 07:39 */
    fun clockShort(ms: Long) = format("HH:mm", ms)

    /** 09-Dec-2026 07:39:15  (header of the .txt files) */
    fun headerDateTime(ms: Long) = format("dd-MMM-yyyy HH:mm:ss", ms)

    /** 09-Dec-2026 */
    fun headerDate(ms: Long) = format("dd-MMM-yyyy", ms)

    /** "Tue, 09 Dec 2026" */
    fun longDate(ms: Long) = format("EEE, dd MMM yyyy", ms)

    /** "Today", "Yesterday" or "Mon, 07 Dec 2026". */
    fun dayTitle(ms: Long, now: Long = System.currentTimeMillis()): String {
        val a = Calendar.getInstance().apply { timeInMillis = ms }
        val b = Calendar.getInstance().apply { timeInMillis = now }
        val sameYear = a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
        val dayDiff = b.get(Calendar.DAY_OF_YEAR) - a.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> "Today · " + format("dd MMM", ms)
            sameYear && dayDiff == 1 -> "Yesterday · " + format("dd MMM", ms)
            else -> longDate(ms)
        }
    }

    /** "13 min 25 s", "1 h 05 min 12 s", "42 s"  (used in the .txt files) */
    fun durationLong(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 500) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return when {
            h > 0 -> "%d h %02d min %02d s".format(Locale.ENGLISH, h, m, s)
            m > 0 -> "$m min $s s"
            else -> "$s s"
        }
    }

    /** "13:25" or "1:05:12"  (timers and players) */
    fun durationClock(ms: Long): String {
        val total = ms.coerceAtLeast(0) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(Locale.ENGLISH, h, m, s) else "%d:%02d".format(Locale.ENGLISH, m, s)
    }

    /** "13m 25s", "1h 05m", "42s"  (small chips) */
    fun durationShort(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 500) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return when {
            h > 0 -> "%dh %02dm".format(Locale.ENGLISH, h, m)
            m > 0 -> "%dm %02ds".format(Locale.ENGLISH, m, s)
            else -> "${s}s"
        }
    }

    /** "245 MB", "1.2 GB" */
    fun bytes(n: Long): String {
        val mb = n / (1024.0 * 1024.0)
        return when {
            mb >= 1024 -> "%.1f GB".format(Locale.ENGLISH, mb / 1024)
            mb >= 10 -> "%.0f MB".format(Locale.ENGLISH, mb)
            mb >= 0.1 -> "%.1f MB".format(Locale.ENGLISH, mb)
            else -> "${n / 1024} KB"
        }
    }
}
