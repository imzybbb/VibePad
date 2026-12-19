package com.vibepad.controller.network

import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.vibepad.controller.model.HotkeyTarget
import com.vibepad.controller.model.IdePreset
import com.vibepad.controller.model.LinkStatus
import com.vibepad.controller.model.PcAsrEngine
import com.vibepad.controller.model.TerminalAction
import com.vibepad.controller.model.VibeAction
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PcAsrStatusInfo(
    val ready: Boolean?,
    val engine: PcAsrEngine?,
    val whisperAvailable: Boolean?,
    val statusText: String?
)

class LanWebSocketClient(
    private val onStatusChanged: (
        status: LinkStatus,
        latencyMs: Int?,
        asrInfo: PcAsrStatusInfo?,
        notice: String
    ) -> Unit,
    private val onRemoteTranscript: (String) -> Unit,
    private val onWindowContext: (
        appName: String,
        contextType: String,
        suggestedPreset: String?,
        suggestedPage: String?
    ) -> Unit,
    private val onAgentAlert: (title: String, body: String, level: String) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var webSocket: WebSocket? = null
    private var isConnected = false
    private var wantConnected = false
    private var targetHost: String = ""
    private var targetPort: Int = 8765
    private var authToken: String = ""
    private var supportsBinaryAudio: Boolean = false

    private val pingRunnable = object : Runnable {
        override fun run() {
            if (isConnected) {
                sendJson(JSONObject().apply {
                    put("type", "ping")
                    put("ts", System.currentTimeMillis())
                })
                mainHandler.postDelayed(this, 5000L)
            }
        }
    }

    private val reconnectRunnable = Runnable {
        if (wantConnected && !isConnected && targetHost.isNotBlank()) {
            openSocket()
        }
    }

    fun connect(host: String, port: Int, token: String = "") {
        targetHost = host.trim()
        targetPort = port
        authToken = token.trim()
        wantConnected = true
        mainHandler.removeCallbacks(reconnectRunnable)
        closeSocketOnly()
        openSocket()
    }

    private fun openSocket() {
        val query = if (authToken.isNotEmpty()) {
            val enc = runCatching { URLEncoder.encode(authToken, "UTF-8") }.getOrDefault(authToken)
            "?token=$enc"
        } else {
            ""
        }
        val url = "ws://$targetHost:$targetPort/ws$query"
        dispatch(LinkStatus.CONNECTING, null, null, "正在连接 $targetHost:$targetPort")
        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                isConnected = true
                supportsBinaryAudio = false
                mainHandler.removeCallbacks(reconnectRunnable)
                dispatch(LinkStatus.CONNECTED, null, null, "局域网通道已连接")
                mainHandler.post(pingRunnable)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val obj = JSONObject(text)
                    when (obj.optString("type")) {
                        "hello" -> {
                            val caps = obj.optJSONArray("capabilities")
                            if (caps != null) {
                                for (i in 0 until caps.length()) {
                                    if (caps.optString(i) == "binary_audio") {
                                        supportsBinaryAudio = true
                                    }
                                }
                            }
                            val asrReady = obj.optBoolean("pc_asr_ready", false)
                            val engine = PcAsrEngine.fromId(obj.optString("pc_asr_engine", "sensevoice"))
                            val whisperAvail = obj.optBoolean("whisper_available", false)
                            val statusText = obj.optString("pc_asr_status", "")
                            val info = PcAsrStatusInfo(asrReady, engine, whisperAvail, statusText)
                            val notice = if (asrReady) "${engine.label} 已就绪" else "局域网通道已连接"
                            dispatch(LinkStatus.CONNECTED, null, info, notice)
                        }
                        "asr_status" -> {
                            val asrReady = obj.optBoolean("pc_asr_ready", false)
                            val engine = PcAsrEngine.fromId(obj.optString("pc_asr_engine", "sensevoice"))
                            val whisperAvail = obj.optBoolean("whisper_available", false)
                            val statusText = obj.optString("pc_asr_status", "")
                            val msg = obj.optString("message", statusText)
                            val info = PcAsrStatusInfo(asrReady, engine, whisperAvail, statusText)
                            dispatch(LinkStatus.CONNECTED, null, info, msg)
                        }
                        "pong" -> {
                            val sentTs = obj.optLong("ts", 0L)
                            val asrReady = if (obj.has("pc_asr_ready")) obj.optBoolean("pc_asr_ready") else null
                            val engine = if (obj.has("pc_asr_engine")) PcAsrEngine.fromId(obj.optString("pc_asr_engine")) else null
                            val whisperAvail = if (obj.has("whisper_available")) obj.optBoolean("whisper_available") else null
                            val statusText = if (obj.has("pc_asr_status")) obj.optString("pc_asr_status") else null
                            val info = PcAsrStatusInfo(asrReady, engine, whisperAvail, statusText)
                            if (sentTs > 0L) {
                                val rtt = (System.currentTimeMillis() - sentTs).coerceAtLeast(1L).toInt()
                                dispatch(LinkStatus.CONNECTED, rtt, info, "")
                            }
                        }
                        "transcript" -> {
                            val result = obj.optString("text", "")
                            if (result.isNotBlank()) {
                                mainHandler.post { onRemoteTranscript(result) }
                            }
                        }
                        "window_context" -> {
                            val app = obj.optString("app", "")
                            val ctx = obj.optString("context", "")
                            val preset = obj.optString("suggested_preset", "").ifBlank { null }
                            val page = obj.optString("suggested_page", "").ifBlank { null }
                            mainHandler.post { onWindowContext(app, ctx, preset, page) }
                        }
                        "agent_alert" -> {
                            val title = obj.optString("title", "Agent 通知").ifBlank { "Agent 通知" }
                            val body = obj.optString("body", "任务已完成")
                            val level = obj.optString("level", "done")
                            mainHandler.post { onAgentAlert(title, body, level) }
                        }
                        "ack" -> {
                            val msg = obj.optString("message", "")
                            if (msg.isNotEmpty()) dispatch(LinkStatus.CONNECTED, null, null, msg)
                        }
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                isConnected = false
                mainHandler.removeCallbacks(pingRunnable)
                webSocket.close(1000, null)
                if (code == 4001) {
                    wantConnected = false
                    dispatch(
                        LinkStatus.DISCONNECTED,
                        null,
                        PcAsrStatusInfo(false, null, null, ""),
                        "连接密码不正确，请在设置页核对"
                    )
                } else if (wantConnected) {
                    scheduleReconnect("连接中断，2 秒后自动重连")
                } else {
                    dispatch(LinkStatus.DISCONNECTED, null, PcAsrStatusInfo(false, null, null, ""), "局域网连接已关闭")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                isConnected = false
                mainHandler.removeCallbacks(pingRunnable)
                if (wantConnected) {
                    scheduleReconnect("等待桌面端响应，自动重连中")
                } else {
                    dispatch(LinkStatus.DISCONNECTED, null, PcAsrStatusInfo(false, null, null, ""), "无法连接到桌面端")
                }
            }
        })
    }

    private fun scheduleReconnect(notice: String) {
        dispatch(LinkStatus.CONNECTING, null, null, notice)
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.postDelayed(reconnectRunnable, 2200L)
    }

    fun disconnect() {
        wantConnected = false
        mainHandler.removeCallbacks(reconnectRunnable)
        closeSocketOnly()
        dispatch(LinkStatus.DISCONNECTED, null, PcAsrStatusInfo(false, null, null, ""), "已断开局域网连接")
    }

    private fun closeSocketOnly() {
        isConnected = false
        supportsBinaryAudio = false
        mainHandler.removeCallbacks(pingRunnable)
        webSocket?.close(1000, "client_close")
        webSocket = null
    }

    fun sendSetPcEngine(engine: PcAsrEngine): Boolean {
        return sendJson(JSONObject().apply {
            put("type", "set_pc_engine")
            put("engine", engine.id)
        })
    }

    fun sendAction(action: VibeAction, preset: IdePreset): Boolean {
        return sendJson(JSONObject().apply {
            put("type", "key")
            put("action", action.id)
            put("preset", preset.id)
        })
    }

    fun sendHotkeyPtt(target: HotkeyTarget, pressed: Boolean): Boolean {
        val action = when (target) {
            HotkeyTarget.CTRL_SHIFT_D -> "voice_toggle"
            HotkeyTarget.WIN_H -> if (pressed) "win_h_down" else "win_h_up"
            HotkeyTarget.F13 -> if (pressed) "ptt_down" else "ptt_up"
        }
        return sendJson(JSONObject().apply {
            put("type", "key")
            put("action", action)
        })
    }

    fun sendTerminalAction(action: TerminalAction): Boolean {
        return sendJson(JSONObject().apply {
            put("type", "key")
            put("action", action.id)
        })
    }

    fun sendText(text: String, autoEnter: Boolean, skipPostprocess: Boolean = false): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        return sendJson(JSONObject().apply {
            put("type", "text")
            put("text", cleaned)
            put("auto_enter", autoEnter)
            put("skip_postprocess", skipPostprocess)
        })
    }

    fun sendPcmAudio(pcm16LeBytes: ByteArray, sampleRate: Int, autoEnter: Boolean): Boolean {
        if (pcm16LeBytes.isEmpty()) return false
        val ws = webSocket ?: return false
        if (!isConnected) return false

        // Zero-overhead binary frame when server advertises binary_audio (v1.6+)
        if (supportsBinaryAudio) {
            val packet = ByteArray(8 + pcm16LeBytes.size)
            packet[0] = 'V'.code.toByte()
            packet[1] = 'P'.code.toByte()
            packet[2] = '0'.code.toByte()
            packet[3] = '1'.code.toByte()
            packet[4] = if (autoEnter) 1 else 0
            packet[5] = 0
            val srKhz = (sampleRate / 1000).coerceIn(8, 48)
            packet[6] = (srKhz and 0xFF).toByte()
            packet[7] = ((srKhz shr 8) and 0xFF).toByte()
            System.arraycopy(pcm16LeBytes, 0, packet, 8, pcm16LeBytes.size)
            return ws.send(packet.toByteString())
        }

        val encoded = Base64.encodeToString(pcm16LeBytes, Base64.NO_WRAP)
        return sendJson(JSONObject().apply {
            put("type", "audio_pcm")
            put("sample_rate", sampleRate)
            put("pcm_b64", encoded)
            put("auto_enter", autoEnter)
        })
    }

    fun sendImage(jpegBytes: ByteArray, autoEnter: Boolean): Boolean {
        if (jpegBytes.isEmpty()) return false
        val encoded = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        return sendJson(JSONObject().apply {
            put("type", "image_paste")
            put("mime", "image/jpeg")
            put("data_b64", encoded)
            put("auto_enter", autoEnter)
        })
    }

    fun sendScroll(delta: Int): Boolean {
        return sendJson(JSONObject().apply {
            put("type", "scroll")
            put("delta", delta)
        })
    }

    fun sendCursorStep(direction: Int): Boolean {
        return sendJson(JSONObject().apply {
            put("type", "cursor")
            put("dir", if (direction >= 0) "right" else "left")
        })
    }

    private fun sendJson(payload: JSONObject): Boolean {
        val ws = webSocket ?: return false
        if (!isConnected) return false
        return ws.send(payload.toString())
    }

    fun shutdown() {
        disconnect()
        client.dispatcher.executorService.shutdown()
    }

    private fun dispatch(status: LinkStatus, latencyMs: Int?, asrInfo: PcAsrStatusInfo?, notice: String) {
        mainHandler.post {
            onStatusChanged(status, latencyMs, asrInfo, notice)
        }
    }
}
