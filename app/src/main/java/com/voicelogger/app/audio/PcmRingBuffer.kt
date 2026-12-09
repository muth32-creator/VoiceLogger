package com.voicelogger.app.audio

/**
 * A small circular buffer that always remembers the most recent [capacity] samples.
 *
 * It lives only in RAM. We use it for the 2-second "pre-roll": when the VAD finally
 * confirms that someone is speaking, the start of the first word has already gone by,
 * so we copy the last few seconds out of this buffer into the new recording.
 *
 * Positions are "absolute sample numbers" counted from when recording started,
 * so the caller can ask for "everything from sample N onwards".
 */
class PcmRingBuffer(val capacity: Int) {
    private val data = ShortArray(capacity)
    private var writeIndex = 0

    /** Total number of samples ever written (absolute position of the next sample). */
    var totalWritten: Long = 0L
        private set

    /** Absolute position of the oldest sample still stored. */
    val oldestSample: Long
        get() = maxOf(0L, totalWritten - capacity)

    fun write(src: ShortArray, offset: Int, length: Int) {
        var srcPos = offset
        var remaining = length
        // If more than the capacity arrives at once, only the newest part matters.
        if (remaining > capacity) {
            val skip = remaining - capacity
            srcPos += skip
            remaining = capacity
            totalWritten += skip
            writeIndex = ((writeIndex + skip) % capacity)
        }
        while (remaining > 0) {
            val n = minOf(remaining, capacity - writeIndex)
            System.arraycopy(src, srcPos, data, writeIndex, n)
            writeIndex = (writeIndex + n) % capacity
            srcPos += n
            remaining -= n
            totalWritten += n
        }
    }

    /**
     * Hands every stored sample from absolute position [fromSample] up to the newest one
     * to [consumer], in order (in at most two slices because the buffer wraps around).
     */
    fun readFrom(fromSample: Long, consumer: (buffer: ShortArray, offset: Int, length: Int) -> Unit) {
        val start = maxOf(fromSample, oldestSample)
        var count = (totalWritten - start).toInt()
        if (count <= 0) return
        // Index of `start` inside the circular array.
        var index = ((writeIndex - count) % capacity + capacity) % capacity
        while (count > 0) {
            val n = minOf(count, capacity - index)
            consumer(data, index, n)
            index = (index + n) % capacity
            count -= n
        }
    }
}
