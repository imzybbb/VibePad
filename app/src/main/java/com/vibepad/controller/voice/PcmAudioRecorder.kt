package com.vibepad.controller.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

data class RecordedAudio(
    val pcm16LeBytes: ByteArray,
    val floatSamples: FloatArray,
    val sampleRate: Int
)

class PcmAudioRecorder(
    private val onRmsLevel: (sessionId: Long, level: Float) -> Unit
) {
    companion object {
        const val SAMPLE_RATE = 16000
        private const val READ_CHUNK_SHORTS = 320 // 20ms chunks for fast stop & 50fps meter
        private const val FRAME_SAMPLES = 320     // 20ms at 16kHz
        private const val PAD_FRAMES = 8          // 160ms padding before/after speech
        private const val SPEECH_RMS_THRESHOLD = 0.012f
    }

    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VibePad-AudioWorker").apply {
            priority = Thread.NORM_PRIORITY + 1
        }
    }

    private val activeSessionId = AtomicLong(0L)
    private val finishCallbacks = ConcurrentHashMap<Long, (RecordedAudio) -> Unit>()

    /**
     * Non-blocking start: immediately claims sessionId and queues AudioRecord setup on background thread.
     * Never blocks the UI thread even under rapid tap spamming.
     */
    @SuppressLint("MissingPermission")
    fun startSession(
        sessionId: Long,
        onOpenFailed: (Long) -> Unit
    ) {
        activeSessionId.set(sessionId)
        audioExecutor.execute {
            if (activeSessionId.get() != sessionId) {
                deliverEmptyIfRequested(sessionId)
                return@execute
            }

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
            }.getOrNull()

            if (audioRecord == null || audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { audioRecord?.release() }
                if (activeSessionId.compareAndSet(sessionId, 0L)) {
                    onOpenFailed(sessionId)
                }
                deliverEmptyIfRequested(sessionId)
                return@execute
            }

            if (activeSessionId.get() != sessionId) {
                runCatching { audioRecord.release() }
                deliverEmptyIfRequested(sessionId)
                return@execute
            }

            val localPcm = ByteArrayOutputStream(SAMPLE_RATE * 2)
            val shortChunk = ShortArray(READ_CHUNK_SHORTS)
            val byteChunk = ByteArray(READ_CHUNK_SHORTS * 2)

            try {
                audioRecord.startRecording()
                while (activeSessionId.get() == sessionId) {
                    val read = audioRecord.read(shortChunk, 0, shortChunk.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = shortChunk[i].toInt()
                            sumSq += (s * s).toDouble()
                            byteChunk[i * 2] = (s and 0xFF).toByte()
                            byteChunk[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                        }
                        localPcm.write(byteChunk, 0, read * 2)
                        val rms = sqrt(sumSq / read) / 32768.0
                        val normalized = (rms * 5.5).toFloat().coerceIn(0.08f, 1f)
                        onRmsLevel(sessionId, normalized)
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                onRmsLevel(sessionId, 0f)
            }

            val callback = finishCallbacks.remove(sessionId)
            if (callback != null) {
                val rawBytes = localPcm.toByteArray()
                val recorded = processAndTrim(rawBytes)
                callback(recorded)
            }
        }
    }

    /**
     * Non-blocking finish: signals recording loop to exit within <=20ms, trims silence off-thread,
     * and invokes onComplete on the audio worker thread.
     */
    fun finishSession(sessionId: Long, onComplete: (RecordedAudio) -> Unit) {
        finishCallbacks[sessionId] = onComplete
        activeSessionId.compareAndSet(sessionId, 0L)
        // Safety tail task in case startSession had already exited before callback was registered
        audioExecutor.execute {
            deliverEmptyIfRequested(sessionId)
        }
    }

    /**
     * Non-blocking cancel: immediately invalidates sessionId without waiting for hardware stop.
     */
    fun cancelSession(sessionId: Long) {
        finishCallbacks.remove(sessionId)
        activeSessionId.compareAndSet(sessionId, 0L)
    }

    fun release() {
        activeSessionId.set(0L)
        finishCallbacks.clear()
        audioExecutor.shutdownNow()
    }

    private fun deliverEmptyIfRequested(sessionId: Long) {
        val cb = finishCallbacks.remove(sessionId) ?: return
        cb(RecordedAudio(ByteArray(0), FloatArray(0), SAMPLE_RATE))
    }

    private fun processAndTrim(rawBytes: ByteArray): RecordedAudio {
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
