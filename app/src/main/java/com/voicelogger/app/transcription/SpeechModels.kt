package com.voicelogger.app.transcription

import android.content.Context
import android.content.res.AssetManager
import android.net.Uri
import com.voicelogger.app.core.AppSettings
import com.voicelogger.app.storage.SessionIndex
import com.voicelogger.app.storage.TextFiles
import com.voicelogger.app.storage.TranscriptStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** One offline speech-to-text language. */
data class SpeechModel(
    val code: String,
    val label: String,
    /** Where to download the Vosk model zip (null = no Vosk model exists for this language). */
    val url: String?,
    val sizeMb: Int,
    val description: String,
)

/**
 * The speech models (Vosk) the app knows about, and how to install them.
 *
 * A model can get onto the phone in three ways:
 *   1. Settings › Speech-to-text › Download        (easiest, needs internet once)
 *   2. Settings › Speech-to-text › Import .zip     (zip downloaded on the phone/PC)
 *   3. Bundled in the app: unzip it into app/src/main/assets/models/<code>/ before building
 *
 * Installed models live in the app's private folder: files/models/<code>/
 */
object SpeechModels {

    val all = listOf(
        SpeechModel(
            code = "en-us",
            label = "English (US)",
            url = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
            sizeMb = 40,
            description = "General English. Small, fast model made for phones.",
        ),
        SpeechModel(
            code = "en-in",
            label = "English (India)",
            url = "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip",
            sizeMb = 36,
            description = "Tuned for Indian-accented English.",
        ),
        SpeechModel(
            code = "ta",
            label = "Tamil",
            url = null,
            sizeMb = 0,
            description = "Vosk has no Tamil model yet. If you obtain a Vosk-compatible Tamil " +
                "model, install it with \"Import .zip\".",
        ),
    )

    fun byCode(code: String): SpeechModel = all.firstOrNull { it.code == code } ?: all.first()

    fun dir(context: Context, code: String) = File(context.filesDir, "models/$code")

    fun isInstalled(context: Context, code: String): Boolean = looksLikeVoskModel(dir(context, code))

    fun sizeOnDisk(context: Context, code: String): Long =
        dir(context, code).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    fun remove(context: Context, code: String) {
        dir(context, code).deleteRecursively()
        refreshInstalled(context)
    }

    /**
     * Returns the folder of a usable model for [code], or null if none is installed.
     * A model bundled in the app's assets is copied out on first use.
     */
    fun ensureReady(context: Context, code: String): File? {
        if (isInstalled(context, code)) return dir(context, code)
        if (copyFromAssets(context, code)) return dir(context, code)
        return null
    }

    // ── download / import state for the Settings screen ─────────────────────

    data class Job(val progress: Float = 0f, val running: Boolean = false, val error: String? = null)

    private val jobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    val jobStates: StateFlow<Map<String, Job>> = jobs.asStateFlow()

    private val installed = MutableStateFlow<Set<String>>(emptySet())
    val installedCodes: StateFlow<Set<String>> = installed.asStateFlow()

    fun refreshInstalled(context: Context) {
        installed.value = all.map { it.code }.filter { isInstalled(context, it) }.toSet()
    }

    /** Downloads and installs a model in the background ([scope] should outlive the screen). */
    fun download(context: Context, scope: CoroutineScope, model: SpeechModel) {
        val url = model.url ?: return
        if (jobs.value[model.code]?.running == true) return
        val app = context.applicationContext
        setJob(model.code, Job(0f, running = true))
        scope.launch {
            try {
                val zip = File(app.cacheDir, "model-${model.code}.zip")
                downloadFile(url, zip) { p -> setJob(model.code, Job(p * 0.9f, running = true)) }
                setJob(model.code, Job(0.95f, running = true))
                withContext(Dispatchers.IO) {
                    installZip(app, model.code, zip)
                    zip.delete()
                }
                setJob(model.code, Job(1f, running = false))
                refreshInstalled(app)
                requeueWaiting(app)
            } catch (e: Exception) {
                setJob(model.code, Job(0f, running = false, error = e.message ?: "Download failed"))
            }
        }
    }

    /** Installs a model from a .zip the user picked with the file picker. */
    fun importZip(context: Context, scope: CoroutineScope, code: String, uri: Uri) {
        val app = context.applicationContext
        setJob(code, Job(0.5f, running = true))
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val zip = File(app.cacheDir, "import-$code.zip")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        zip.outputStream().use { input.copyTo(it) }
                    } ?: throw IOException("Could not open the file")
                    installZip(app, code, zip)
                    zip.delete()
                }
                setJob(code, Job(1f, running = false))
                refreshInstalled(app)
                requeueWaiting(app)
            } catch (e: Exception) {
                setJob(code, Job(0f, running = false, error = e.message ?: "Import failed"))
            }
        }
    }

    private fun setJob(code: String, job: Job) = jobs.update { it + (code to job) }

    /**
     * Recordings that were waiting for a model get transcribed now (with the
     * engine and language currently chosen in Settings).
     */
    fun requeueWaiting(context: Context) {
        val key = Transcribers.currentKey(context, AppSettings.get(context).current)
        if (!Transcribers.isModelReady(context, key)) return
        val index = SessionIndex.get(context)
        index.all.value.filter { it.status == TranscriptStatus.NO_MODEL }.forEach { record ->
            index.update(record.id) { it.copy(language = key, status = TranscriptStatus.PENDING) }
                ?.let { TextFiles.writeTranscript(context, it) }
            TranscriptionWorker.enqueue(context, record.id)
        }
    }

    // ── file helpers ─────────────────────────────────────────────────────────

    private suspend fun downloadFile(url: String, target: File, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = true
            try {
                connection.connect()
                if (connection.responseCode !in 200..299) {
                    throw IOException("Server answered ${connection.responseCode}")
                }
                val total = connection.contentLengthLong
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var lastReported = 0L
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            if (total > 0 && done - lastReported > 256 * 1024) {
                                lastReported = done
                                onProgress(done.toFloat() / total)
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
        }

    /** Unzips a Vosk model zip into files/models/<code>/ (handles the top-level folder). */
    fun installZip(context: Context, code: String, zip: File) {
        val temp = File(context.filesDir, "models/.tmp-$code")
        temp.deleteRecursively()
        temp.mkdirs()
        val tempPath = temp.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val out = File(temp, entry.name)
                // Safety: never write outside the target folder.
                if (!out.canonicalPath.startsWith(tempPath)) throw IOException("Invalid zip entry")
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zis.copyTo(it) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (!moveIntoPlace(context, code, temp)) {
            throw IOException("This zip does not contain a Vosk model (no am/final.mdl found)")
        }
    }

    private fun copyFromAssets(context: Context, code: String): Boolean {
        val assetPath = "models/$code"
        val children = try {
            context.assets.list(assetPath)
        } catch (e: IOException) {
            null
        }
        if (children.isNullOrEmpty()) return false
        val temp = File(context.filesDir, "models/.tmp-$code")
        temp.deleteRecursively()
        copyAssetDir(context.assets, assetPath, temp)
        return moveIntoPlace(context, code, temp)
    }

    private fun copyAssetDir(assets: AssetManager, path: String, target: File) {
        val children = assets.list(path) ?: emptyArray()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
        } else {
            target.mkdirs()
            children.forEach { copyAssetDir(assets, "$path/$it", File(target, it)) }
        }
    }

    /** Finds the real model folder inside [temp] and moves it to files/models/<code>/. */
    private fun moveIntoPlace(context: Context, code: String, temp: File): Boolean {
        val root = temp.walkTopDown().maxDepth(3).firstOrNull { it.isDirectory && looksLikeVoskModel(it) }
        if (root == null) {
            temp.deleteRecursively()
            return false
        }
        val target = dir(context, code)
        target.deleteRecursively()
        target.parentFile?.mkdirs()
        val moved = root.renameTo(target)
        temp.deleteRecursively()
        return moved && isInstalled(context, code)
    }

    private fun looksLikeVoskModel(dir: File): Boolean =
        File(dir, "am/final.mdl").exists() || File(dir, "final.mdl").exists()
}
