package com.voicelogger.app.recorder

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.voicelogger.app.audio.AudioConfig
import com.voicelogger.app.audio.SileroVad
import com.voicelogger.app.calls.CallAccessService
import com.voicelogger.app.calls.CallImporter
import com.voicelogger.app.core.AppSettings
import com.voicelogger.app.core.Notifications
import com.voicelogger.app.core.Settings
import com.voicelogger.app.storage.StorageGuard
import com.voicelogger.app.storage.StoragePaths
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * The 24-hour recorder.
 *
 * A "foreground service" of type MICROPHONE: Android shows a permanent notification
 * and, in exchange, lets the app keep using the microphone with the screen off.
 *
 * It runs one background thread that loops forever:
 *     read 32 ms of audio → Silero VAD → VoiceSessionEngine (state machine)
 * and pauses automatically during phone calls.
 */
class RecorderService : Service() {

    @Volatile private var running = false
    @Volatile private var stopRequested = false
    private var thread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var notifiedState: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            requestStop()
            return START_NOT_STICKY
        }

        // ACTION_START, or intent == null when Android restarts the service by itself.
        val inForeground = enterForeground()
        if (!inForeground || !hasMicPermission()) {
            // Android 11+ only lets the user (not the system) start microphone recording.
            Notifications.resumePrompt(this)
            RecorderStatus.change {
                it.copy(phase = Phase.STOPPED, message = "Listening was paused by Android. Tap Start to resume.")
            }
            stopSelfSafely()
            return START_NOT_STICKY
        }
        Notifications.cancelResumePrompt(this)
        AppSettings.get(this).update { it.copy(wasRunning = true) }
        startLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        releaseWakeLock()
        RecorderStatus.change {
            if (it.phase == Phase.ERROR) it
            else LiveStatus(phase = Phase.STOPPED, pendingSaves = it.pendingSaves)
        }
        super.onDestroy()
    }

    // ── start / stop ─────────────────────────────────────────────────────────

    private fun enterForeground(): Boolean = try {
        val notification = Notifications.recorder(
            this, "Listening for voices", "Silent audio is discarded automatically"
        )
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(
                Notifications.ID_RECORDER, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(Notifications.ID_RECORDER, notification)
        }
        notifiedState = "listening"
        true
    } catch (e: Exception) {
        // SecurityException / ForegroundServiceStartNotAllowedException when started from the background.
        Log.w(TAG, "Could not start in the foreground", e)
        false
    }

    private fun startLoop() {
        if (running) return
        running = true
        stopRequested = false
        acquireWakeLock()
        RecorderStatus.change { it.copy(phase = Phase.STARTING, message = null) }
        thread = Thread({ recordLoop() }, "VoiceLogger-recorder").also { it.start() }
    }

    private fun requestStop() {
        stopRequested = true
        AppSettings.get(this).update { it.copy(wasRunning = false) }
        if (running) {
            running = false // the loop notices this within 32 ms, saves, then stops the service
            RecorderStatus.change { it.copy(phase = Phase.SAVING) }
        } else if (thread?.isAlive != true) {
            stopSelfSafely()
        }
    }

    private fun stopSelfSafely() {
        mainHandler.post {
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {
            }
            stopSelf()
        }
    }

    // ── the loop ─────────────────────────────────────────────────────────────

    private fun recordLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val settings = AppSettings.get(this)
        val saver = SessionSaver.get(this)

        val vad = try {
            SileroVad(this)
        } catch (t: Throwable) {
            fail("Voice detector could not start: ${t.message}")
            return
        }

        val writer = SessionChunkWriter(
            sessionsRoot = StoragePaths.cacheSessions(this),
            chunkSamplesProvider = { settings.current.silenceSeconds.toLong() * AudioConfig.SAMPLE_RATE },
            onSessionReady = { saver.enqueue(it) },
        )
        // Save anything left over from a crash before starting.
        saver.recoverLeftovers(activeDir = null)

        var currentSettings = settings.current
        val engine = VoiceSessionEngine(engineConfig(currentSettings), writer)
        val calls = CallMonitor(this)
        val frame = ShortArray(AudioConfig.FRAME_SAMPLES)
        var record: AudioRecord? = null
        var frames = 0L
        var pausedForCall = false
        var lastInCall = false
        var micFailures = 0
        var lastStorageRefresh = 0L
        var lastProbability = 0f

        try {
            while (running) {
                // 1) Phone calls.
                if (pausedForCall || frames % 16 == 0L) {
                    val inCall = calls.isInCall()
                    if (inCall != lastInCall) {
                        // A call started or ended: calls always get their own file.
                        lastInCall = inCall
                        engine.finishNow(VoiceSessionEngine.EndReason.PHONE_CALL)
                        val micMode = inCall && micDuringCalls()
                        writer.markAsCall = micMode
                        engine.holdOpen = micMode // the whole call stays in one file
                        // The Phone app saves its own call recording when the call ends.
                        if (!inCall) CallImporter.scheduleScan(this, 15_000)
                    }
                    if (inCall && !micDuringCalls()) {
                        // Normal mode: save the current session and free the microphone for the call.
                        if (!pausedForCall) {
                            pausedForCall = true
                            record?.release()
                            record = null
                            RecorderStatus.change {
                                it.copy(phase = Phase.PAUSED_CALL, speechProbability = 0f, levelDb = -90f)
                            }
                            updateNotification("call", 0L)
                        }
                        Thread.sleep(1_000)
                        continue
                    }
                    pausedForCall = false
                }

                // 2) Open the microphone (first time, after a call, or after an error).
                if (record == null) {
                    record = openMicrophone()
                    if (record == null) {
                        if (++micFailures > 10) {
                            fail("The microphone is not available (is another app using it?)")
                            return
                        }
                        RecorderStatus.change { it.copy(message = "Waiting for the microphone…") }
                        Thread.sleep(2_000)
                        continue
                    }
                    micFailures = 0
                    vad.reset()
                    engine.discontinuity()
                    RecorderStatus.change { it.copy(message = null) }
                }

                // 3) Read the next 32 ms of audio (waits until it is available).
                if (!readFrame(record, frame)) {
                    record.release()
                    record = null
                    continue
                }

                // 4) Apply changed settings.
                val s = settings.current
                if (s !== currentSettings) {
                    currentSettings = s
                    engine.config = engineConfig(s)
                }

                // 5) Voice detection + the state machine.
                lastProbability = vad.process(frame)
                engine.onFrame(frame, frame.size, lastProbability, System.currentTimeMillis())
                frames++

                // 6) Live status for the screen (~8 times per second).
                if (frames % 4 == 0L) {
                    publish(engine, writer, saver, lastProbability, levelDb(frame), s)
                }

                // 7) Refresh the free-space figure once a minute.
                val now = SystemClock.elapsedRealtime()
                if (now - lastStorageRefresh > 60_000) {
                    lastStorageRefresh = now
                    StorageGuard.refresh(this)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Recorder loop crashed", t)
            RecorderStatus.change { it.copy(message = "Recorder error: ${t.message}") }
        } finally {
            // Whatever happens, save the session that was in progress.
            engine.finishNow(VoiceSessionEngine.EndReason.STOPPED)
            record?.release()
            vad.close()
        }
        afterLoop(saver)
    }

    /** After Stop: wait until every session is saved, then remove the notification. */
    private fun afterLoop(saver: SessionSaver) {
        if (!stopRequested) {
            // The loop ended because of an error (already reported).
            stopSelfSafely()
            return
        }
        if (saver.pendingCount.value > 0) {
            RecorderStatus.change { it.copy(phase = Phase.SAVING, pendingSaves = saver.pendingCount.value) }
            Notifications.updateRecorder(
                this, Notifications.recorder(this, "Saving the last recording…", "Almost done")
            )
        }
        val deadline = SystemClock.elapsedRealtime() + 10 * 60_000L
        while (saver.pendingCount.value > 0 && SystemClock.elapsedRealtime() < deadline && stopRequested) {
            Thread.sleep(200)
        }
        if (stopRequested) stopSelfSafely()
    }

    private fun publish(
        engine: VoiceSessionEngine,
        writer: SessionChunkWriter,
        saver: SessionSaver,
        probability: Float,
        levelDb: Float,
        settings: Settings,
    ) {
        val inSession = engine.state == VoiceSessionEngine.State.RECORDING_SESSION
        val phase = when {
            inSession && engine.isSpeaking -> Phase.VOICE_DETECTED
            inSession -> Phase.RECORDING
            else -> Phase.LISTENING
        }
        RecorderStatus.set(
            LiveStatus(
                phase = phase,
                loopState = engine.state,
                sessionVoiceStartMs = engine.sessionVoiceStartWallMs,
                sessionLengthMs = engine.sessionLengthMs,
                silenceMs = engine.silenceMs,
                chunkMs = engine.currentChunkMs,
                chunkLengthMs = engine.chunkLengthMs,
                speechProbability = probability,
                threshold = settings.vadThreshold,
                levelDb = levelDb,
                discardedChunks = engine.discardedChunks,
                pendingSaves = saver.pendingCount.value,
                message = writer.lastError,
            )
        )
        updateNotification(if (inSession) "recording" else "listening", engine.sessionVoiceStartWallMs)
    }

    /** Only touches the notification when the state really changes (saves battery). */
    private fun updateNotification(state: String, sessionStartMs: Long) {
        if (state == notifiedState) return
        notifiedState = state
        val silence = AppSettings.get(this).current.silenceSeconds
        val notification = when (state) {
            "recording" -> Notifications.recorder(
                this, "Recording a conversation", "Saves after $silence s of silence", sessionStartMs
            )
            "call" -> Notifications.recorder(this, "Paused during a call", "Listening resumes after the call")
            else -> Notifications.recorder(this, "Listening for voices", "Silent audio is discarded automatically")
        }
        Notifications.updateRecorder(this, notification)
    }

    private fun fail(message: String) {
        running = false
        RecorderStatus.change { it.copy(phase = Phase.ERROR, message = message) }
        stopSelfSafely()
    }

    // ── microphone ───────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission") // checked in hasMicPermission() before the loop starts
    private fun openMicrophone(): AudioRecord? {
        val rate = AudioConfig.SAMPLE_RATE
        val minBuffer = AudioRecord.getMinBufferSize(
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        // At least 1 second of buffer, so short hiccups never lose audio.
        val bufferBytes = maxOf(minBuffer, rate * 2)
        // VOICE_RECOGNITION gives clean, unprocessed audio on most phones; MIC is the fallback.
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            try {
                val rec = AudioRecord(
                    source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    rec.startRecording()
                    if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) return rec
                }
                rec.release()
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord source $source failed", e)
            }
        }
        return null
    }

    /** Fills [frame] completely. Returns false if the microphone reported an error. */
    private fun readFrame(record: AudioRecord, frame: ShortArray): Boolean {
        var filled = 0
        while (filled < frame.size) {
            val n = record.read(frame, filled, frame.size - filled)
            if (n < 0) {
                Log.w(TAG, "AudioRecord.read error $n")
                return false
            }
            if (n == 0) {
                if (!running) return false
                Thread.sleep(5)
            }
            filled += n
        }
        return true
    }

    private fun levelDb(frame: ShortArray): Float {
        var sum = 0.0
        for (s in frame) sum += s.toDouble() * s
        val rms = sqrt(sum / frame.size)
        return (20 * log10(rms / 32768.0 + 1e-9)).toFloat().coerceIn(-90f, 0f)
    }

    /** Experimental mode: keep recording during calls (needs the accessibility switch). */
    private fun micDuringCalls(): Boolean =
        AppSettings.get(this).current.recordCallsWithMic && CallAccessService.isEnabled(this)

    private fun hasMicPermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun engineConfig(s: Settings) = VoiceSessionEngine.Config(
        chunkSeconds = s.silenceSeconds,
        speechThreshold = s.vadThreshold,
        minSpeechMs = s.minSpeechMs,
    )

    @SuppressLint("WakelockTimeout") // the recorder is meant to run until the user stops it
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VoiceLogger:recorder")
            .apply {
                setReferenceCounted(false)
                acquire()
            }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.voicelogger.app.action.START"
        const val ACTION_STOP = "com.voicelogger.app.action.STOP"
        private const val TAG = "RecorderService"

        /** Start listening. Call this while the app is on screen. */
        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, RecorderService::class.java).setAction(ACTION_START)
            )
        }

        /** Stop listening (the current conversation is saved first). */
        fun stop(context: Context) {
            context.startService(Intent(context, RecorderService::class.java).setAction(ACTION_STOP))
        }
    }
}
