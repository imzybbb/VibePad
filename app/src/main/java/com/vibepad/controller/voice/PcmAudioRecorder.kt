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
        private const val FRAME_SAMPLES = 320 // 20ms at 16kHz
        private const val PAD_FRAMES = 8      // 160ms padding before/after speech
        private const val SPEECH_RMS_THRESHOLD = 0.012f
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

        val rawBytes = synchronized(pcmBuffer) {
            val copy = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            copy
        }

        val totalSamples = rawBytes.size / 2
        if (totalSamples == 0) {
            return RecordedAudio(ByteArray(0), FloatArray(0), SAMPLE_RATE)
        }

        val fullFloats = FloatArray(totalSamples)
        val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until totalSamples) {
            fullFloats[i] = bb.short / 32768.0f
        }

        val (startSample, endSample) = findSpeechBounds(fullFloats)
        val trimmedFloats = if (startSample > 0 || endSample < totalSamples) {
            fullFloats.copyOfRange(startSample, endSample)
        } else {
            fullFloats
        }
        val trimmedBytes = if (startSample > 0 || endSample < totalSamples) {
            rawBytes.copyOfRange(startSample * 2, endSample * 2)
        } else {
            rawBytes
        }

        return RecordedAudio(trimmedBytes, trimmedFloats, SAMPLE_RATE)
    }

    private fun findSpeechBounds(samples: FloatArray): Pair<Int, Int> {
        val totalFrames = samples.size / FRAME_SAMPLES
        if (totalFrames <= PAD_FRAMES * 2 + 2) return 0 to samples.size

        var firstSpeech = -1
        var lastSpeech = -1
        for (frame in 0 until totalFrames) {
            val offset = frame * FRAME_SAMPLES
            var sumSq = 0.0
            for (i in 0 until FRAME_SAMPLES) {
                val v = samples[offset + i].toDouble()
                sumSq += v * v
            }
            val rms = sqrt(sumSq / FRAME_SAMPLES).toFloat()
            if (rms >= SPEECH_RMS_THRESHOLD) {
                if (firstSpeech == -1) firstSpeech = frame
                lastSpeech = frame
            }
        }

        if (firstSpeech == -1 || lastSpeech == -1) {
            return 0 to samples.size
        }

        val startFrame = (firstSpeech - PAD_FRAMES).coerceAtLeast(0)
        val endFrame = (lastSpeech + PAD_FRAMES + 1).coerceAtMost(totalFrames)
        val startSample = startFrame * FRAME_SAMPLES
        val endSample = (endFrame * FRAME_SAMPLES).coerceAtMost(samples.size)
        return if (endSample - startSample >= SAMPLE_RATE / 4) {
            startSample to endSample
        } else {
            0 to samples.size
        }
    }
}
