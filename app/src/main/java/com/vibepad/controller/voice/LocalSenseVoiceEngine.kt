package com.vibepad.controller.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.vibepad.controller.model.ModelDownloadState
import com.vibepad.controller.model.ModelMirror
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class ModelProgressEvent(
    val state: ModelDownloadState,
    val progress: Float,
    val downloadedMb: Int,
    val totalMb: Int,
    val message: String
)

class LocalSenseVoiceEngine(
    context: Context,
    private val onProgress: (ModelProgressEvent) -> Unit
) {
    private val modelDir = File(context.filesDir, "sensevoice-int8")
    private val modelFile = File(modelDir, "model.int8.onnx")
    private val tokensFile = File(modelDir, "tokens.txt")

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var activeCall: Call? = null

    private val cancelled = AtomicBoolean(false)

    fun isModelDownloaded(): Boolean {
        return modelFile.exists() && modelFile.length() > 100_000_000L &&
            tokensFile.exists() && tokensFile.length() > 10_000L
    }

    fun refreshInitialState() {
        if (isModelDownloaded()) {
            val sizeMb = (modelFile.length() / (1024 * 1024)).toInt()
            if (recognizer != null) {
                onProgress(ModelProgressEvent(ModelDownloadState.READY, 1f, sizeMb, sizeMb, "已加载（$sizeMb MB）"))
            } else {
                onProgress(ModelProgressEvent(ModelDownloadState.READY, 1f, sizeMb, sizeMb, "已下载（$sizeMb MB · 首次说话自动加载）"))
            }
        } else {
            onProgress(ModelProgressEvent(ModelDownloadState.NOT_DOWNLOADED, 0f, 0, 228, "未下载（约 228 MB）"))
        }
    }

    fun downloadModelAsync(mirror: ModelMirror) {
        cancelled.set(false)
        Thread({
            try {
                if (!modelDir.exists()) modelDir.mkdirs()

                onProgress(ModelProgressEvent(ModelDownloadState.DOWNLOADING, 0.01f, 0, 228, "正在下载词表 tokens.txt"))
                downloadSingleFile("${mirror.baseUrl}/tokens.txt", tokensFile, reportProgress = false)
                if (cancelled.get()) {
                    refreshInitialState()
                    return@Thread
                }

                onProgress(ModelProgressEvent(ModelDownloadState.DOWNLOADING, 0.02f, 0, 228, "正在下载 SenseVoice 模型"))
                downloadSingleFile("${mirror.baseUrl}/model.int8.onnx", modelFile, reportProgress = true)
                if (cancelled.get()) {
                    refreshInitialState()
                    return@Thread
                }

                val ok = ensureLoaded()
                val sizeMb = (modelFile.length() / (1024 * 1024)).toInt().coerceAtLeast(1)
                if (ok) {
                    onProgress(ModelProgressEvent(ModelDownloadState.READY, 1f, sizeMb, sizeMb, "已就绪（$sizeMb MB）"))
                } else {
                    onProgress(ModelProgressEvent(ModelDownloadState.ERROR, 0f, sizeMb, sizeMb, "模型下载完成但加载失败"))
                }
            } catch (e: Throwable) {
                if (cancelled.get()) {
                    refreshInitialState()
                } else {
                    onProgress(
                        ModelProgressEvent(
                            ModelDownloadState.ERROR,
                            0f,
                            0,
                            228,
                            "下载失败：${e.message?.take(36) ?: "网络异常"}，可切换镜像重试"
                        )
                    )
                }
            } finally {
                activeCall = null
            }
        }, "VibePad-ModelDownloader").start()
    }

    fun cancelDownload() {
        cancelled.set(true)
        activeCall?.cancel()
    }

    fun deleteModel() {
        cancelDownload()
        releaseRecognizer()
        runCatching {
            modelFile.delete()
            tokensFile.delete()
            File(modelDir, "model.int8.onnx.part").delete()
            File(modelDir, "tokens.txt.part").delete()
        }
        refreshInitialState()
    }

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (recognizer != null) return true
        if (!isModelDownloaded()) return false

        val sizeMb = (modelFile.length() / (1024 * 1024)).toInt().coerceAtLeast(1)
        onProgress(ModelProgressEvent(ModelDownloadState.LOADING, 1f, sizeMb, sizeMb, "正在载入端侧模型"))

        return runCatching {
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val config = OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = modelFile.absolutePath,
                        language = "zh",
                        useInverseTextNormalization = true
                    ),
                    tokens = tokensFile.absolutePath,
                    numThreads = threads,
                    debug = false
                )
            )
            recognizer = OfflineRecognizer(assetManager = null, config = config)
            onProgress(ModelProgressEvent(ModelDownloadState.READY, 1f, sizeMb, sizeMb, "已加载（$sizeMb MB · ${threads} 线程）"))
            true
        }.getOrElse { err ->
            onProgress(ModelProgressEvent(ModelDownloadState.ERROR, 0f, sizeMb, sizeMb, "载入失败：${err.message?.take(30) ?: "异常"}"))
            false
        }
    }

    @Synchronized
    fun transcribe(samples: FloatArray, sampleRate: Int): String {
        if (samples.size < sampleRate / 5) return ""
        if (!ensureLoaded()) return ""
        val rec = recognizer ?: return ""
        return runCatching {
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate)
                rec.decode(stream)
                rec.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }.getOrDefault("")
    }

    private fun downloadSingleFile(url: String, dest: File, reportProgress: Boolean) {
        val partFile = File(dest.parentFile, "${dest.name}.part")
        val request = Request.Builder().url(url).build()
        val call = httpClient.newCall(request)
        activeCall = call

        call.execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("空响应体")
            val totalBytes = body.contentLength().coerceAtLeast(1L)
            val totalMb = (totalBytes / (1024 * 1024)).toInt().coerceAtLeast(1)

            var readTotal = 0L
            var lastEmitMs = 0L
            val buf = ByteArray(64 * 1024)

            FileOutputStream(partFile).use { out ->
                body.byteStream().use { input ->
                    while (true) {
                        if (cancelled.get()) {
                            partFile.delete()
                            return
                        }
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        readTotal += n
                        if (reportProgress) {
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 180L) {
                                lastEmitMs = now
                                val pct = (readTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                val dlMb = (readTotal / (1024 * 1024)).toInt()
                                onProgress(
                                    ModelProgressEvent(
                                        ModelDownloadState.DOWNLOADING,
                                        pct,
                                        dlMb,
                                        totalMb,
                                        "下载中 $dlMb / $totalMb MB"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        if (dest.exists()) dest.delete()
        if (!partFile.renameTo(dest)) throw IllegalStateException("保存模型文件失败")
    }

    @Synchronized
    fun releaseRecognizer() {
        runCatching { recognizer?.release() }
        recognizer = null
    }

    fun release() {
        cancelDownload()
        releaseRecognizer()
        httpClient.dispatcher.executorService.shutdown()
    }
}
