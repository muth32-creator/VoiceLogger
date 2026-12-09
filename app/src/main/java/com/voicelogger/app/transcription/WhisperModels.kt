package com.voicelogger.app.transcription

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One Whisper AI model (OpenAI Whisper, converted for whisper.cpp). */
data class WhisperModel(
    val id: String,
    val label: String,
    val fileName: String,
    val sizeMb: Int,
    val description: String,
)

/**
 * The Whisper AI models the app can download (from the official whisper.cpp page
 * on Hugging Face), stored in the app's private folder: files/whisper/
 */
object WhisperModels {

    val all = listOf(
        WhisperModel(
            id = "base",
            label = "Base",
            fileName = "ggml-base-q5_1.bin",
            sizeMb = 60,
            description = "Fastest. Good English; Tamil is weak.",
        ),
        WhisperModel(
            id = "small",
            label = "Small (recommended)",
            fileName = "ggml-small-q5_1.bin",
            sizeMb = 190,
            description = "Much more accurate, Tamil usable. About 3× slower than Base.",
        ),
        WhisperModel(
            id = "turbo",
            label = "Large-v3 Turbo",
            fileName = "ggml-large-v3-turbo-q5_0.bin",
            sizeMb = 574,
            description = "Best quality, best for Tamil. Slow — needs a fast phone with 6 GB+ RAM. " +
                "Cannot translate (use Small for that).",
        ),
    )

    fun byId(id: String): WhisperModel = all.firstOrNull { it.id == id } ?: all[1]

    private fun url(model: WhisperModel) =
        "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/${model.fileName}"

    fun file(context: Context, id: String) = File(context.filesDir, "whisper/${byId(id).fileName}")

    fun isInstalled(context: Context, id: String): Boolean = file(context, id).let {
        it.exists() && it.length() > 10L * 1024 * 1024
    }

    fun remove(context: Context, id: String) {
        file(context, id).delete()
        refreshInstalled(context)
    }

    // ── can this phone run Whisper? ──────────────────────────────────────────

    @Volatile private var supportChecked = false
    @Volatile private var supported = false

    /**
     * Whisper needs a 64-bit ARM phone with the "dot product" and "FP16" instructions
     * (most phones from 2018 on). Older phones can still use Vosk.
     */
    fun isSupported(context: Context): Boolean {
        if (!supportChecked) {
            supported = try {
                val arm64 = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
                val features = File("/proc/cpuinfo").readText()
                    .lineSequence()
                    .filter { it.trim().startsWith("Features", ignoreCase = true) }
                    .joinToString(" ")
                    .split(' ', '\t', ':')
                    .toSet()
                val hasDotProd = "asimddp" in features
                val hasFp16 = "fphp" in features || "asimdhp" in features
                // The engine itself is only loaded in the Whisper process (WhisperService);
                // here we just check that it is part of this app.
                val engine = File(context.applicationInfo.nativeLibraryDir, "libwhisper_jni.so")
                arm64 && hasDotProd && hasFp16 && engine.exists()
            } catch (e: Exception) {
                false
            }
            supportChecked = true
        }
        return supported
    }

    // ── download state for the Settings screen ──────────────────────────────

    private val jobs = MutableStateFlow<Map<String, SpeechModels.Job>>(emptyMap())
    val jobStates: StateFlow<Map<String, SpeechModels.Job>> = jobs.asStateFlow()

    private val installed = MutableStateFlow<Set<String>>(emptySet())
    val installedIds: StateFlow<Set<String>> = installed.asStateFlow()

    fun refreshInstalled(context: Context) {
        installed.value = all.map { it.id }.filter { isInstalled(context, it) }.toSet()
    }

    private fun setJob(id: String, job: SpeechModels.Job) = jobs.update { it + (id to job) }

    /**
     * Downloads a model in the background; recordings waiting for it are transcribed afterwards.
     * If the download is interrupted, the next try continues where it stopped.
     */
    fun download(context: Context, scope: CoroutineScope, model: WhisperModel) {
        if (jobs.value[model.id]?.running == true) return
        val app = context.applicationContext
        setJob(model.id, SpeechModels.Job(0f, running = true))
        scope.launch(Dispatchers.IO) {
            try {
                val target = file(app, model.id)
                target.parentFile?.mkdirs()
                val part = File(target.path + ".part")
                if (!downloadTo(part, url(model)) { done, total ->
                        setJob(model.id, SpeechModels.Job(done.toFloat() / total, running = true))
                    }
                ) {
                    // The server could not continue the old download: start again from zero.
                    part.delete()
                    downloadTo(part, url(model)) { done, total ->
                        setJob(model.id, SpeechModels.Job(done.toFloat() / total, running = true))
                    }
                }
                if (part.length() < 10L * 1024 * 1024) throw IOException("download incomplete")
                target.delete()
                if (!part.renameTo(target)) throw IOException("could not save the model")
                setJob(model.id, SpeechModels.Job(1f, running = false))
                refreshInstalled(app)
                SpeechModels.requeueWaiting(app)
            } catch (e: Exception) {
                // The ".part" file is kept, so tapping Download again continues from here.
                setJob(
                    model.id,
                    SpeechModels.Job(0f, running = false, error = (e.message ?: "Download failed") + " — tap Download to continue"),
                )
            }
        }
    }

    /**
     * Downloads [url] into [part], continuing a previous partial download if there is one.
     * Returns false if the server refused to continue (the caller then starts over).
     */
    private suspend fun downloadTo(part: File, url: String, onProgress: (Long, Long) -> Unit): Boolean =
        coroutineScope {
            val existing = if (part.exists()) part.length() else 0L
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = true
            if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
            try {
                val code = c.responseCode
                if (code == 416) return@coroutineScope false
                if (code !in 200..299) throw IOException("server answered $code")
                val resuming = existing > 0 && code == 206
                val start = if (resuming) existing else 0L
                val total = if (c.contentLengthLong > 0) start + c.contentLengthLong else -1L
                c.inputStream.use { input ->
                    FileOutputStream(part, resuming).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var done = start
                        var reported = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            if (total > 0 && done - reported > 2L * 1024 * 1024) {
                                reported = done
                                onProgress(done, total)
                            }
                        }
                        if (total > 0 && done < total) throw IOException("connection lost")
                    }
                }
                true
            } finally {
                c.disconnect()
            }
        }

    /** Removes half-finished downloads nobody continued for a week. */
    fun cleanUpOldPartials(context: Context) {
        val weekAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        File(context.filesDir, "whisper").listFiles { f -> f.name.endsWith(".part") }
            ?.filter { it.lastModified() < weekAgo }
            ?.forEach { it.delete() }
    }
}
