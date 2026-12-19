package com.vibepad.controller.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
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
        private const val READ_CHUNK_SHORTS = 320     // 20ms chunks for fast stop & 50fps meter
        private const val TAIL_CAPTURE_MS = 260L      // Keep capturing 260ms after finger release to catch trailing syllables & HAL buffer
        private const val FRAME_SAMPLES = 320         // 20ms at 16kHz
        private const val LEAD_PAD_FRAMES = 10        // 200ms padding before first speech
        private const val TRAIL_PAD_FRAMES = 14       // 280ms padding after last speech
        private const val TRAILING_SILENCE_SAMPLES = 4000 // 250ms pure silence tail for CTC decoding stability
        private const val SPEECH_RMS_THRESHOLD = 0.006f
        private const val MIN_VOICE_PEAK = 0.004f
        private const val TARGET_PEAK = 0.65f
        private const val MAX_AUTO_GAIN = 5.0f
    }

    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VibePad-AudioWorker").apply {
            priority = Thread.NORM_PRIORITY + 1
        }
    }

    private val activeSessionId = AtomicLong(0L)
    private val finishCallbacks = ConcurrentHashMap<Long, (RecordedAudio) -> Unit>()
    private val sessionStopDeadlineMs = ConcurrentHashMap<Long, Long>()

    /**
     * Non-blocking start: immediately claims sessionId and queues AudioRecord setup on background thread.
     * Preempts any previous session's tail capture immediately so rapid back-to-back presses never lag.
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
            val earlyDeadline = sessionStopDeadlineMs[sessionId]
            if (earlyDeadline != null && SystemClock.elapsedRealtime() >= earlyDeadline) {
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
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull()

            if (audioRecord == null || audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { audioRecord?.release() }
                sessionStopDeadlineMs.remove(sessionId)
                if (activeSessionId.compareAndSet(sessionId, 0L)) {
                    onOpenFailed(sessionId)
                }
                deliverEmptyIfRequested(sessionId)
                return@execute
            }

            if (activeSessionId.get() != sessionId) {
                runCatching { audioRecord.release() }
                sessionStopDeadlineMs.remove(sessionId)
                deliverEmptyIfRequested(sessionId)
                return@execute
            }

            val localPcm = ByteArrayOutputStream(SAMPLE_RATE * 2)
            val shortChunk = ShortArray(READ_CHUNK_SHORTS)
            val byteChunk = ByteArray(READ_CHUNK_SHORTS * 2)

            try {
                audioRecord.startRecording()
                while (activeSessionId.get() == sessionId) {
                    val deadline = sessionStopDeadlineMs[sessionId]
                    if (deadline != null && SystemClock.elapsedRealtime() >= deadline) {
                        break
                    }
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
                sessionStopDeadlineMs.remove(sessionId)
                activeSessionId.compareAndSet(sessionId, 0L)
                onRmsLevel(sessionId, 0f)
            }

            val callback = finishCallbacks.remove(sessionId)
            if (callback != null) {
                val rawBytes = localPcm.toByteArray()
                val recorded = processNormalizeAndPad(rawBytes)
                callback(recorded)
            }
        }
    }

    /**
     * Non-blocking finish: lets the audio worker capture an extra 260ms tail off-thread (unless preempted),
     * normalizes & trims gently, appends CTC trailing silence, and invokes onComplete off the UI thread.
     */
    fun finishSession(sessionId: Long, onComplete: (RecordedAudio) -> Unit) {
        finishCallbacks[sessionId] = onComplete
        sessionStopDeadlineMs[sessionId] = SystemClock.elapsedRealtime() + TAIL_CAPTURE_MS
        // Safety tail task in case startSession had already exited before callback was registered
        audioExecutor.execute {
            deliverEmptyIfRequested(sessionId)
        }
    }

    /**
     * Non-blocking cancel: immediately invalidates sessionId without waiting for tail capture.
     */
    fun cancelSession(sessionId: Long) {
        finishCallbacks.remove(sessionId)
        sessionStopDeadlineMs.remove(sessionId)
        activeSessionId.compareAndSet(sessionId, 0L)
    }

    fun release() {
        activeSessionId.set(0L)
        finishCallbacks.clear()
        sessionStopDeadlineMs.clear()
        audioExecutor.shutdownNow()
    }

    private fun deliverEmptyIfRequested(sessionId: Long) {
        sessionStopDeadlineMs.remove(sessionId)
        val cb = finishCallbacks.remove(sessionId) ?: return
        cb(RecordedAudio(ByteArray(0), FloatArray(0), SAMPLE_RATE))
    }

    private fun processNormalizeAndPad(rawBytes: ByteArray): RecordedAudio {
        val totalSamples = rawBytes.size / 2
        if (totalSamples < SAMPLE_RATE / 5) {
            return RecordedAudio(ByteArray(0), FloatArray(0), SAMPLE_RATE)
        }

        val fullFloats = FloatArray(totalSamples)
        val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        var maxAbs = 0f
        for (i in 0 until totalSamples) {
            val v = bb.short / 32768.0f
            fullFloats[i] = v
            val a = abs(v)
            if (a > maxAbs) maxAbs = a
        }

        // Gentle bounded auto-gain normalization for quiet/off-axis speech
        if (maxAbs >= MIN_VOICE_PEAK && maxAbs < TARGET_PEAK) {
            val gain = (TARGET_PEAK / maxAbs).coerceIn(1.0f, MAX_AUTO_GAIN)
            if (gain > 1.05f) {
                for (i in 0 until totalSamples) {
                    fullFloats[i] = (fullFloats[i] * gain).coerceIn(-0.99f, 0.99f)
                }
            }
        }

        val (startSample, endSample) = findSpeechBounds(fullFloats)
        val trimmedLen = (endSample - startSample).coerceAtLeast(0)
        if (trimmedLen < SAMPLE_RATE / 5) {
            return RecordedAudio(ByteArray(0), FloatArray(0), SAMPLE_RATE)
        }

        // Append 250ms pure trailing silence so CTC models (SenseVoice) never drop the final word
        val paddedFloats = FloatArray(trimmedLen + TRAILING_SILENCE_SAMPLES)
        System.arraycopy(fullFloats, startSample, paddedFloats, 0, trimmedLen)

        // Re-encode normalized + padded floats into PCM16LE so PC engine benefits identically
        val paddedBytes = ByteArray(paddedFloats.size * 2)
        for (i in 0 until trimmedLen) {
            val s = (paddedFloats[i] * 32767.0f).roundToInt().coerceIn(-32768, 32767)
            paddedBytes[i * 2] = (s and 0xFF).toByte()
            paddedBytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }

        return RecordedAudio(paddedBytes, paddedFloats, SAMPLE_RATE)
    }

    private fun findSpeechBounds(samples: FloatArray): Pair<Int, Int> {
        val totalFrames = samples.size / FRAME_SAMPLES
        if (totalFrames <= LEAD_PAD_FRAMES + TRAIL_PAD_FRAMES + 2) return 0 to samples.size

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

        val startFrame = (firstSpeech - LEAD_PAD_FRAMES).coerceAtLeast(0)
        val endFrame = (lastSpeech + TRAIL_PAD_FRAMES + 1).coerceAtMost(totalFrames)
        val startSample = startFrame * FRAME_SAMPLES
        val endSample = (endFrame * FRAME_SAMPLES).coerceAtMost(samples.size)
        return if (endSample - startSample >= SAMPLE_RATE / 4) {
            startSample to endSample
        } else {
            0 to samples.size
        }
    }
}
