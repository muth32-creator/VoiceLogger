package com.voicelogger.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * In-app updates from GitHub.
 *
 * Every time the code changes, GitHub builds a new APK and publishes it, together
 * with version.json, at:
 *     https://github.com/muth32-creator/VoiceLogger/releases/tag/latest
 *
 * The app checks version.json (automatically every 6 hours, or when you tap
 * "Check for updates"), downloads the new APK and opens Android's installer.
 * The update installs over the old app, so recordings and settings are kept.
 */
object Updater {
    /** Your GitHub repository (owner/name). */
    const val REPO = "muth32-creator/VoiceLogger"
    private const val LATEST = "https://github.com/$REPO/releases/download/latest"
    private const val AUTO_CHECK_EVERY_MS = 6 * 60 * 60 * 1000L

    data class UpdateInfo(val versionCode: Long, val versionName: String, val notes: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val checkedAtMs: Long) : State
        data class Available(val info: UpdateInfo) : State
        data class Downloading(val info: UpdateInfo, val progress: Float) : State
        data class ReadyToInstall(val info: UpdateInfo, val file: File) : State
        data class Failed(val message: String) : State
    }

    private val state = MutableStateFlow<State>(State.Idle)
    val status: StateFlow<State> = state.asStateFlow()

    @Suppress("DEPRECATION")
    fun currentVersionCode(context: Context): Long = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    } catch (e: Exception) {
        0L
    }

    fun currentVersionName(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    /** Looks for a newer version. [auto] = quiet background check (at most every 6 h). */
    fun check(context: Context, scope: CoroutineScope, auto: Boolean = false) {
        val current = state.value
        if (current is State.Checking || current is State.Downloading || current is State.ReadyToInstall) return
        val app = context.applicationContext
        val settings = AppSettings.get(app)
        if (auto && System.currentTimeMillis() - settings.current.lastUpdateCheckMs < AUTO_CHECK_EVERY_MS) return
        if (!auto) state.value = State.Checking
        scope.launch(Dispatchers.IO) {
            try {
                val json = JSONObject(httpGetText("$LATEST/version.json?t=${System.currentTimeMillis()}"))
                val info = UpdateInfo(
                    versionCode = json.getLong("versionCode"),
                    versionName = json.optString("versionName", "?"),
                    notes = json.optString("notes", ""),
                )
                settings.update { it.copy(lastUpdateCheckMs = System.currentTimeMillis()) }
                state.value = if (info.versionCode > currentVersionCode(app)) {
                    State.Available(info)
                } else {
                    State.UpToDate(System.currentTimeMillis())
                }
            } catch (e: Exception) {
                state.value = if (auto) State.Idle else State.Failed("Could not check for updates: ${e.message}")
            }
        }
    }

    /** Downloads the new APK into the app's cache folder. */
    fun download(context: Context, scope: CoroutineScope, info: UpdateInfo) {
        if (state.value is State.Downloading) return
        val app = context.applicationContext
        state.value = State.Downloading(info, 0f)
        scope.launch(Dispatchers.IO) {
            try {
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val file = File(dir, "VoiceLogger-${info.versionName}.apk")
                downloadFile("$LATEST/VoiceLogger.apk", file) { p -> state.value = State.Downloading(info, p) }

                // Safety check: the file must really be VoiceLogger.
                @Suppress("DEPRECATION")
                val archive = app.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                if (archive == null || archive.packageName != app.packageName) {
                    file.delete()
                    throw IOException("the downloaded file is not a VoiceLogger update")
                }
                state.value = State.ReadyToInstall(info, file)
            } catch (e: Exception) {
                state.value = State.Failed("Download failed: ${e.message}")
            }
        }
    }

    /**
     * Opens Android's installer for the downloaded update.
     * Returns false if the user must first allow VoiceLogger to install apps
     * (the settings screen for that is opened instead).
     */
    fun install(context: Context, file: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val allow = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(allow)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    /**
     * A GitHub "new issue" page, already filled in with your phone and app version.
     * Write what went wrong (or your idea) and press Submit; then ask Claude to fix it.
     */
    fun feedbackUrl(context: Context, isProblem: Boolean): String {
        val title = if (isProblem) "Problem: " else "Idea: "
        val body = buildString {
            append(if (isProblem) "**What went wrong?**\n\n\n**What did you expect?**\n\n\n" else "**What should the app do?**\n\n\n")
            append("---\n")
            append("App version: ${currentVersionName(context)} (${currentVersionCode(context)})\n")
            append("Phone: ${Build.MANUFACTURER} ${Build.MODEL}\n")
            append("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        }
        val label = if (isProblem) "bug" else "enhancement"
        return "https://github.com/$REPO/issues/new?title=${enc(title)}&body=${enc(body)}&labels=$label"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun httpGetText(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode !in 200..299) throw IOException("server answered ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun downloadFile(url: String, target: File, onProgress: (Float) -> Unit) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode !in 200..299) throw IOException("server answered ${c.responseCode}")
            val total = c.contentLengthLong
            c.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var reported = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0 && done - reported > 512 * 1024) {
                            reported = done
                            onProgress(done.toFloat() / total)
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }
}
