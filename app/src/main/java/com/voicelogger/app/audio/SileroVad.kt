package com.voicelogger.app.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.Closeable
import java.nio.FloatBuffer

/**
 * Silero VAD (Voice Activity Detector) running on ONNX Runtime.
 *
 * Silero is a small neural network trained to tell HUMAN SPEECH apart from everything
 * else (fans, traffic, rain, music, typing, doors, dogs...). It is not a volume
 * meter: a loud fan scores ~0.1, while quiet speech scores ~0.9.
 *
 * Usage: call [process] with each 512-sample frame (32 ms) in order. It returns the
 * probability (0.0 – 1.0) that the frame contains speech.
 *
 * The model file `silero_vad.onnx` (v6, MIT licence) is in app/src/main/assets/.
 *
 * How the model is fed (this mirrors the official Python wrapper exactly):
 *   input = [last 64 samples of the previous frame] + [512 new samples]  (576 floats)
 *   state = the model's memory, carried from one frame to the next      (2 x 1 x 128)
 *   sr    = 16000
 */
class SileroVad(context: Context) : Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    private val input = FloatArray(CONTEXT + AudioConfig.FRAME_SAMPLES)
    private var state = FloatArray(2 * 1 * 128)
    private val sampleRate = longArrayOf(AudioConfig.SAMPLE_RATE.toLong())

    init {
        val modelBytes = context.assets.open(MODEL_FILE).use { it.readBytes() }
        val options = OrtSession.SessionOptions().apply {
            // One thread is plenty for this tiny model and saves battery.
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
        }
        session = env.createSession(modelBytes, options)
    }

    /** Forget everything heard so far (call after the microphone restarts). */
    fun reset() {
        state = FloatArray(2 * 1 * 128)
        input.fill(0f)
    }

    /**
     * @param frame exactly [AudioConfig.FRAME_SAMPLES] samples of 16-bit audio
     * @return probability of speech, 0.0 … 1.0
     */
    fun process(frame: ShortArray): Float {
        // Keep the last 64 samples of the previous call as "context".
        System.arraycopy(input, AudioConfig.FRAME_SAMPLES, input, 0, CONTEXT)
        for (i in 0 until AudioConfig.FRAME_SAMPLES) {
            input[CONTEXT + i] = frame[i] / 32768f
        }
        return runModel()
    }

    /** Same as [process] for audio that is already float (-1…1). */
    fun processFloat(frame: FloatArray): Float {
        System.arraycopy(input, AudioConfig.FRAME_SAMPLES, input, 0, CONTEXT)
        System.arraycopy(frame, 0, input, CONTEXT, AudioConfig.FRAME_SAMPLES)
        return runModel()
    }

    private fun runModel(): Float {

        val inputTensor = OnnxTensor.createTensor(
            env, FloatBuffer.wrap(input), longArrayOf(1, input.size.toLong())
        )
        val stateTensor = OnnxTensor.createTensor(
            env, FloatBuffer.wrap(state), longArrayOf(2, 1, 128)
        )
        val srTensor = OnnxTensor.createTensor(env, sampleRate)

        try {
            session.run(
                mapOf("input" to inputTensor, "state" to stateTensor, "sr" to srTensor)
            ).use { result ->
                val probability = (result.get(0) as OnnxTensor).floatBuffer.get(0)
                val newState = (result.get(1) as OnnxTensor).floatBuffer
                newState.get(state, 0, minOf(state.size, newState.remaining()))
                return probability
            }
        } finally {
            inputTensor.close()
            stateTensor.close()
            srTensor.close()
        }
    }

    override fun close() {
        session.close()
        // Note: the OrtEnvironment is shared and must NOT be closed.
    }

    companion object {
        const val MODEL_FILE = "silero_vad.onnx"
        private const val CONTEXT = 64
    }
}
