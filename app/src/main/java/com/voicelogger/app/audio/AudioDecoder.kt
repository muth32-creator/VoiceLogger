package com.voicelogger.app.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteOrder

/**
 * Decodes a saved .m4a file back into 16-bit mono PCM, piece by piece.
 * Used by the transcription worker (speech-to-text needs raw audio).
 */
object AudioDecoder {

    /**
     * @param onFormat  called once with the sample rate of the decoded audio
     * @param onPcm     called repeatedly with decoded mono samples (buffer, count)
     * @param isCancelled checked regularly; return true to stop early
     */
    fun decode(
        file: File,
        onFormat: (sampleRate: Int) -> Unit,
        onPcm: (samples: ShortArray, count: Int) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("No audio track in ${file.name}")
            extractor.selectTrack(trackIndex)
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!

            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var formatReported = false

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var mono = ShortArray(8192)
            var interleaved = ShortArray(8192)

            while (!outputDone) {
                if (isCancelled()) return

                // 1) Give compressed data to the decoder.
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                // 2) Collect decoded PCM.
                val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = decoder.outputFormat
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                        ) throw IOException("Unsupported PCM encoding")
                    }

                    outIndex >= 0 -> {
                        if (!formatReported) {
                            onFormat(sampleRate)
                            formatReported = true
                        }
                        val data = decoder.getOutputBuffer(outIndex)
                        if (data != null && info.size > 0) {
                            data.position(info.offset)
                            data.limit(info.offset + info.size)
                            val shorts = data.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val total = shorts.remaining()
                            if (interleaved.size < total) interleaved = ShortArray(total)
                            shorts.get(interleaved, 0, total)
                            val frames = total / channels.coerceAtLeast(1)
                            if (mono.size < frames) mono = ShortArray(frames)
                            if (channels <= 1) {
                                System.arraycopy(interleaved, 0, mono, 0, frames)
                            } else {
                                // Mix all channels down to one.
                                for (i in 0 until frames) {
                                    var sum = 0
                                    for (c in 0 until channels) sum += interleaved[i * channels + c]
                                    mono[i] = (sum / channels).toShort()
                                }
                            }
                            onPcm(mono, frames)
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            if (!formatReported) onFormat(sampleRate)
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }
}
