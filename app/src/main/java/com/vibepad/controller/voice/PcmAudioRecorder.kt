package com.vibepad.controller.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class RecordedAudio(
    val pcm16LeBytes: ByteArray,
    val floatSamples: FloatArray,
    val sampleRate: Int
)

class PcmAudioRecorder(
    private val onRmsLevel: (Float) -> Unit
) {
    companion object {
        const val SAMPLE_RATE = 16000
    }

    private val recording = AtomicBoolean(false)
    private var workerThread: Thread? = null
    private val pcmBuffer = ByteArrayOutputStream()

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (recording.get()) return true
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val audioRecord = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return false

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { audioRecord.release() }
            return false
        }

        synchronized(pcmBuffer) { pcmBuffer.reset() }
        recording.set(true)

        workerThread = Thread({
            val shortChunk = ShortArray(1024)
            val byteChunk = ByteArray(shortChunk.size * 2)
            try {
                audioRecord.startRecording()
                while (recording.get()) {
                    val read = audioRecord.read(shortChunk, 0, shortChunk.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = shortChunk[i].toInt()
                            sumSq += (s * s).toDouble()
                            byteChunk[i * 2] = (s and 0xFF).toByte()
                            byteChunk[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                        }
                        synchronized(pcmBuffer) {
                            pcmBuffer.write(byteChunk, 0, read * 2)
                        }
                        val rms = sqrt(sumSq / read) / 32768.0
                        val normalized = (rms * 5.5).toFloat().coerceIn(0.08f, 1f)
                        onRmsLevel(normalized)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                onRmsLevel(0f)
            }
        }, "VibePad-PcmRecorder").apply { start() }

        return true
    }

    fun stop(): RecordedAudio {
        recording.set(false)
        runCatching { workerThread?.join(500L) }
        workerThread = null

        val bytes = synchronized(pcmBuffer) {
            val copy = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            copy
        }

        val sampleCount = bytes.size / 2
        val floats = FloatArray(sampleCount)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            floats[i] = bb.short / 32768.0f
        }
        return RecordedAudio(bytes, floats, SAMPLE_RATE)
    }
}
