package com.voicelogger.app.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.Closeable
import java.io.File
import java.io.IOException

/**
 * Compresses raw 16-bit PCM audio into an AAC .m4a file using Android's built-in
 * encoder (MediaCodec) and file writer (MediaMuxer). No extra library needed.
 *
 * 16 kHz mono at 32 kbps ≈ 14 MB per hour — about 8x smaller than raw audio.
 *
 * Usage:
 *   AacEncoder(file).use { enc ->
 *       enc.write(pcmBytes, 0, pcmBytes.size)   // call as many times as needed
 *       enc.finish()
 *   }
 */
class AacEncoder(
    outputFile: File,
    private val sampleRate: Int = AudioConfig.SAMPLE_RATE,
    bitRate: Int = AudioConfig.AAC_BIT_RATE,
) : Closeable {

    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val info = MediaCodec.BufferInfo()
    private var trackIndex = -1
    private var muxerStarted = false
    private var samplesQueued = 0L
    private var packetsWritten = 0
    private var finished = false

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    /** Feeds little-endian 16-bit PCM bytes to the encoder. */
    fun write(pcm: ByteArray, offset: Int, length: Int) {
        var pos = offset
        val end = offset + (length and 1.inv()) // whole 16-bit samples only
        while (pos < end) {
            val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inIndex >= 0) {
                val buffer = codec.getInputBuffer(inIndex) ?: throw IOException("No encoder buffer")
                buffer.clear()
                // Always queue an even number of bytes (whole 16-bit samples).
                val n = minOf(buffer.remaining(), end - pos) and 1.inv()
                if (n <= 0) throw IOException("Encoder buffer too small")
                buffer.put(pcm, pos, n)
                codec.queueInputBuffer(inIndex, 0, n, presentationTimeUs(), 0)
                samplesQueued += n / 2
                pos += n
            }
            drain(endOfStream = false)
        }
    }

    /** Tells the encoder there is no more audio and writes everything out. */
    fun finish() {
        if (finished) return
        var queued = false
        var attempts = 0
        while (!queued && attempts++ < 500) {
            val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inIndex >= 0) {
                codec.queueInputBuffer(
                    inIndex, 0, 0, presentationTimeUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
                queued = true
            } else {
                drain(endOfStream = false)
            }
        }
        drain(endOfStream = true)
        finished = true
    }

    /** True if at least some audio made it into the file. */
    val hasAudio: Boolean get() = packetsWritten > 0

    private fun presentationTimeUs(): Long = samplesQueued * 1_000_000L / sampleRate

    private fun drain(endOfStream: Boolean) {
        var idleLoops = 0
        while (true) {
            val outIndex = codec.dequeueOutputBuffer(info, if (endOfStream) TIMEOUT_US else 0L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    // Nothing ready yet. When finishing, keep waiting (max ~5 s).
                    if (!endOfStream || ++idleLoops > 500) return
                }

                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }

                outIndex >= 0 -> {
                    val data = codec.getOutputBuffer(outIndex)
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (data != null && info.size > 0 && !isConfig && muxerStarted) {
                        data.position(info.offset)
                        data.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, data, info)
                        packetsWritten++
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                // Any other negative value (old API signals): just try again.
            }
        }
    }

    override fun close() {
        try { codec.stop() } catch (_: Exception) { }
        try { codec.release() } catch (_: Exception) { }
        try {
            // MediaMuxer.stop() throws if nothing was written, so only call it when useful.
            if (muxerStarted && packetsWritten > 0) muxer.stop()
        } catch (_: Exception) { }
        try { muxer.release() } catch (_: Exception) { }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}
