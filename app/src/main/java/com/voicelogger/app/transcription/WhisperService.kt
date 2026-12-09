package com.voicelogger.app.transcription

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Runs Whisper AI in a separate process (":stt", see AndroidManifest.xml).
 *
 * Whisper needs hundreds of MB of memory. If Android has to free memory (or the AI
 * engine crashes), only this process ends; the recorder in the app's main process
 * keeps listening. The main process talks to it with [WhisperClient].
 */
class WhisperService : Service() {

    private lateinit var ipcThread: HandlerThread
    private lateinit var messenger: Messenger
    private lateinit var worker: ExecutorService

    @Volatile
    private var aborted = false

    override fun onCreate() {
        super.onCreate()
        ipcThread = HandlerThread("whisper-ipc").apply { start() }
        messenger = Messenger(Handler(ipcThread.looper) { msg -> onMessage(msg); true })
        worker = Executors.newSingleThreadExecutor { r -> Thread(r, "whisper") }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        abort() // the app no longer waits for the result
        return false
    }

    override fun onDestroy() {
        abort()
        worker.shutdown()
        ipcThread.quitSafely()
        super.onDestroy()
    }

    private fun abort() {
        aborted = true
        WhisperLib.requestAbort()
    }

    private fun onMessage(msg: Message) {
        when (msg.what) {
            MSG_TRANSCRIBE -> {
                val reply = msg.replyTo ?: return
                val data = Bundle(msg.data)
                aborted = false
                worker.execute { transcribe(data, reply) }
            }
            MSG_ABORT -> abort()
        }
    }

    private fun transcribe(data: Bundle, reply: Messenger) {
        // Low priority: the phone stays smooth, but all processor cores may be used.
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE)
        try {
            WhisperTranscriber(this, File(data.getString(KEY_MODEL).orEmpty())).use { t ->
                t.transcribe(
                    audio = File(data.getString(KEY_AUDIO).orEmpty()),
                    startSample = data.getLong(KEY_START),
                    language = data.getString(KEY_LANGUAGE) ?: "auto",
                    translate = data.getBoolean(KEY_TRANSLATE),
                    onLines = { lines, done, rate ->
                        send(reply, MSG_LINES) {
                            putLongArray(KEY_OFFSETS, LongArray(lines.size) { lines[it].offsetMs })
                            putLongArray(KEY_ENDS, LongArray(lines.size) { lines[it].endMs })
                            putStringArray(KEY_TEXTS, Array(lines.size) { lines[it].text })
                            putLong(KEY_DONE, done)
                            putInt(KEY_RATE, rate)
                        }
                    },
                    isCancelled = { aborted },
                )
            }
            send(reply, MSG_FINISHED) {}
        } catch (e: WhisperModelException) {
            Log.e(TAG, "Model could not be loaded", e)
            send(reply, MSG_ERROR) {
                putString(KEY_MESSAGE, e.message)
                putBoolean(KEY_MODEL_BROKEN, true)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Whisper failed", t)
            send(reply, MSG_ERROR) { putString(KEY_MESSAGE, t.message ?: t.javaClass.simpleName) }
        }
    }

    private fun send(to: Messenger, what: Int, fill: Bundle.() -> Unit) {
        try {
            to.send(Message.obtain(null, what).apply { data = Bundle().apply(fill) })
        } catch (e: RemoteException) {
            abort() // the app is gone
        }
    }

    companion object {
        private const val TAG = "WhisperService"

        // app → Whisper process
        const val MSG_TRANSCRIBE = 1
        const val MSG_ABORT = 2

        // Whisper process → app
        const val MSG_LINES = 10
        const val MSG_FINISHED = 11
        const val MSG_ERROR = 12

        const val KEY_AUDIO = "audio"
        const val KEY_MODEL = "model"
        const val KEY_START = "start"
        const val KEY_LANGUAGE = "language"
        const val KEY_TRANSLATE = "translate"
        const val KEY_OFFSETS = "offsets"
        const val KEY_ENDS = "ends"
        const val KEY_TEXTS = "texts"
        const val KEY_DONE = "done"
        const val KEY_RATE = "rate"
        const val KEY_MESSAGE = "message"
        const val KEY_MODEL_BROKEN = "modelBroken"
    }
}
