package com.voicelogger.app.ui.recordings

import android.media.MediaPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * A tiny wrapper around Android's MediaPlayer that Compose can observe
 * (play/pause, position, speed).
 */
class AudioPlayerState(private val path: String, initialDurationMs: Long) {
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(initialDurationMs)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var player: MediaPlayer? = null

    private fun ensurePlayer(): MediaPlayer? {
        player?.let { return it }
        return try {
            MediaPlayer().apply {
                setDataSource(path)
                prepare()
                setOnCompletionListener {
                    this@AudioPlayerState.isPlaying = false
                    this@AudioPlayerState.positionMs = 0L
                    it.seekTo(0)
                }
            }.also {
                player = it
                if (it.duration > 0) durationMs = it.duration.toLong()
            }
        } catch (e: Exception) {
            error = "This audio file can't be played (${e.message})"
            null
        }
    }

    fun togglePlay() {
        val p = ensurePlayer() ?: return
        if (p.isPlaying) {
            p.pause()
            isPlaying = false
        } else {
            applySpeed(p)
            p.start()
            isPlaying = true
        }
    }

    fun play() {
        if (!isPlaying) togglePlay()
    }

    fun seekTo(ms: Long) {
        val p = ensurePlayer() ?: return
        val target = ms.coerceIn(0L, durationMs)
        p.seekTo(target, MediaPlayer.SEEK_CLOSEST)
        positionMs = target
    }

    fun skip(deltaMs: Long) = seekTo(positionMs + deltaMs)

    fun cycleSpeed() {
        speed = when (speed) {
            1f -> 1.5f
            1.5f -> 2f
            else -> 1f
        }
        player?.let { if (it.isPlaying) applySpeed(it) }
    }

    private fun applySpeed(p: MediaPlayer) {
        try {
            p.playbackParams = p.playbackParams.setSpeed(speed)
        } catch (_: Exception) {
        }
    }

    /** Called ~5 times per second to move the progress bar. */
    fun tick() {
        val p = player ?: return
        if (p.isPlaying) positionMs = p.currentPosition.toLong()
    }

    fun release() {
        player?.release()
        player = null
        isPlaying = false
    }
}

@Composable
fun rememberAudioPlayer(path: String, initialDurationMs: Long): AudioPlayerState {
    val state = remember(path) { AudioPlayerState(path, initialDurationMs) }
    DisposableEffect(state) {
        onDispose { state.release() }
    }
    LaunchedEffect(state) {
        while (true) {
            state.tick()
            delay(200)
        }
    }
    return state
}
