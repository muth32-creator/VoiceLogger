package com.voicelogger.app.transcription

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import com.voicelogger.app.storage.TranscriptLine
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Used by TranscriptionWorker (in the app's main process) to run Whisper in its own
 * process ([WhisperService]), so the recorder never goes down with it.
 */
class WhisperClient(private val context: Context) {

    /** The Whisper process ended unexpectedly (usually: Android needed the memory). */
    class EngineStopped(message: String) : Exception(message)

    /** The model file could not be loaded (damaged download). */
    class ModelBroken(message: String) : Exception(message)

    private sealed interface Event {
        class Connected(val binder: IBinder) : Event
        object Disconnected : Event
        class Lines(val lines: List<TranscriptLine>, val done: Long, val rate: Int) : Event
        object Finished : Event
        class Failed(val message: String, val modelBroken: Boolean) : Event
    }

    /**
     * Transcribes [audio] and waits until it is done. Returns early (without error) when
     * [isCancelled] becomes true. Throws [EngineStopped], [ModelBroken], or
     * IllegalStateException with Whisper's error message.
     */
    fun transcribe(
        audio: File,
        model: File,
        startSample: Long,
        language: String,
        translate: Boolean,
        onLines: (lines: List<TranscriptLine>, samplesDone: Long, sampleRate: Int) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val events = LinkedBlockingQueue<Event>()
        val replyThread = HandlerThread("whisper-client").apply { start() }
        val replies = Messenger(Handler(replyThread.looper) { msg ->
            val b = msg.data
            when (msg.what) {
                WhisperService.MSG_LINES -> {
                    val offsets = b.getLongArray(WhisperService.KEY_OFFSETS) ?: LongArray(0)
                    val ends = b.getLongArray(WhisperService.KEY_ENDS) ?: LongArray(0)
                    val texts = b.getStringArray(WhisperService.KEY_TEXTS) ?: emptyArray()
                    val lines = offsets.indices.map { TranscriptLine(offsets[it], ends[it], texts[it]) }
                    events.put(Event.Lines(lines, b.getLong(WhisperService.KEY_DONE), b.getInt(WhisperService.KEY_RATE)))
                }
                WhisperService.MSG_FINISHED -> events.put(Event.Finished)
                WhisperService.MSG_ERROR -> events.put(
                    Event.Failed(
                        b.getString(WhisperService.KEY_MESSAGE) ?: "Whisper failed",
                        b.getBoolean(WhisperService.KEY_MODEL_BROKEN),
                    )
                )
            }
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder) {
                events.put(Event.Connected(service))
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                events.put(Event.Disconnected)
            }

            override fun onBindingDied(name: ComponentName?) {
                events.put(Event.Disconnected)
            }
        }

        // BIND_NOT_PERCEPTIBLE: if memory runs low, Android may end the Whisper process
        // before it touches the app's main process (where the recorder runs).
        var flags = Context.BIND_AUTO_CREATE
        if (Build.VERSION.SDK_INT >= 29) flags = flags or Context.BIND_NOT_PERCEPTIBLE
        if (!context.bindService(Intent(context, WhisperService::class.java), connection, flags)) {
            replyThread.quitSafely()
            throw IllegalStateException("Could not start the Whisper engine")
        }

        try {
            var service: Messenger? = null
            var abortSentAt = 0L
            val connectDeadline = SystemClock.elapsedRealtime() + 30_000
            while (true) {
                val now = SystemClock.elapsedRealtime()
                if (isCancelled() && abortSentAt == 0L) {
                    abortSentAt = now
                    val s = service ?: return
                    try {
                        s.send(Message.obtain(null, WhisperService.MSG_ABORT))
                    } catch (e: RemoteException) {
                        return
                    }
                }
                // Give Whisper a few seconds to stop cleanly, then just leave.
                if (abortSentAt != 0L && now - abortSentAt > 15_000) return
                if (service == null && now > connectDeadline) throw EngineStopped("The Whisper engine did not start")

                when (val e = events.poll(500, TimeUnit.MILLISECONDS)) {
                    null -> Unit
                    is Event.Connected -> {
                        val s = Messenger(e.binder)
                        service = s
                        val msg = Message.obtain(null, WhisperService.MSG_TRANSCRIBE)
                        msg.replyTo = replies
                        msg.data = Bundle().apply {
                            putString(WhisperService.KEY_AUDIO, audio.path)
                            putString(WhisperService.KEY_MODEL, model.path)
                            putLong(WhisperService.KEY_START, startSample)
                            putString(WhisperService.KEY_LANGUAGE, language)
                            putBoolean(WhisperService.KEY_TRANSLATE, translate)
                        }
                        try {
                            s.send(msg)
                        } catch (ex: RemoteException) {
                            throw EngineStopped("The Whisper engine stopped")
                        }
                    }
                    // Every message holds a fully finished piece, so it is always kept.
                    is Event.Lines -> onLines(e.lines, e.done, e.rate)
                    Event.Finished -> return
                    is Event.Failed -> when {
                        abortSentAt != 0L -> return
                        e.modelBroken -> throw ModelBroken(e.message)
                        else -> throw IllegalStateException(e.message)
                    }
                    Event.Disconnected ->
                        if (abortSentAt != 0L) return
                        else throw EngineStopped("The Whisper engine stopped (the phone may be low on memory)")
                }
            }
        } finally {
            try {
                context.unbindService(connection)
            } catch (_: Exception) {
            }
            replyThread.quitSafely()
        }
    }
}
