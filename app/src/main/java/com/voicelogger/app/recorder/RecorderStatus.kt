package com.voicelogger.app.recorder

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the Home screen shows. */
enum class Phase {
    STOPPED,
    STARTING,
    LISTENING,        // waiting for a voice; silent chunks are thrown away
    VOICE_DETECTED,   // someone is speaking right now (recording)
    RECORDING,        // inside a session, currently quiet (short pause)
    SAVING,           // joining chunks into one file
    PAUSED_CALL,      // a phone call is active, microphone released
    ERROR,
}

data class LiveStatus(
    val phase: Phase = Phase.STOPPED,
    /** The engine's own state-machine state (shown as the 4-step diagram). */
    val loopState: VoiceSessionEngine.State = VoiceSessionEngine.State.LISTENING,
    val sessionVoiceStartMs: Long = 0L,
    val sessionLengthMs: Long = 0L,
    val silenceMs: Long = 0L,
    val chunkMs: Long = 0L,
    val chunkLengthMs: Long = 30_000L,
    val speechProbability: Float = 0f,
    val threshold: Float = 0.5f,
    val levelDb: Float = -90f,
    val discardedChunks: Int = 0,
    val pendingSaves: Int = 0,
    val message: String? = null,
) {
    val isRunning: Boolean get() = phase != Phase.STOPPED && phase != Phase.ERROR
}

/**
 * The live status shared between the recorder service and the screens
 * (both run in the same app process, so a simple shared StateFlow is enough).
 */
object RecorderStatus {
    private val state = MutableStateFlow(LiveStatus())
    val live: StateFlow<LiveStatus> = state.asStateFlow()

    fun set(status: LiveStatus) {
        state.value = status
    }

    fun change(transform: (LiveStatus) -> LiveStatus) = state.update(transform)
}
