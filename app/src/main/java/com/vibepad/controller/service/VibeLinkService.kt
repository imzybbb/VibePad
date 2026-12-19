package com.vibepad.controller.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.vibepad.controller.MainActivity
import com.vibepad.controller.data.PrefsStore
import com.vibepad.controller.hid.BluetoothHidController
import com.vibepad.controller.hid.HidKeyCodes
import com.vibepad.controller.model.AgentAlert
import com.vibepad.controller.model.ConnectionMode
import com.vibepad.controller.model.DeckLayoutSize
import com.vibepad.controller.model.DeckPage
import com.vibepad.controller.model.HotkeyTarget
import com.vibepad.controller.model.IdePreset
import com.vibepad.controller.model.LinkStatus
import com.vibepad.controller.model.DiscoveredHost
import com.vibepad.controller.model.ModelDownloadState
import com.vibepad.controller.model.ModelMirror
import com.vibepad.controller.model.PcAsrEngine
import com.vibepad.controller.model.PromptMacro
import com.vibepad.controller.model.PttGestureBranch
import com.vibepad.controller.model.TerminalAction
import com.vibepad.controller.model.VibeAction
import com.vibepad.controller.model.VibeUiState
import com.vibepad.controller.model.VoiceEngineMode
import com.vibepad.controller.model.VoiceHistoryItem
import com.vibepad.controller.network.LanDiscoveryScanner
import com.vibepad.controller.network.LanWebSocketClient
import com.vibepad.controller.util.HapticEngine
import com.vibepad.controller.util.ImageCompressor
import com.vibepad.controller.voice.LocalSenseVoiceEngine
import com.vibepad.controller.voice.PcmAudioRecorder
import com.vibepad.controller.voice.RecordedAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class VibeLinkService : Service() {

    companion object {
        private const val CHANNEL_ID = "vibepad_link_channel"
        private const val ALERT_CHANNEL_ID = "vibepad_alert_channel"
        private const val NOTIF_ID = 1001
        private const val ALERT_NOTIF_ID = 1002
        const val ACTION_STOP = "com.vibepad.controller.ACTION_STOP_SERVICE"

        @Volatile
        var instance: VibeLinkService? = null
            private set

        private val _uiState = MutableStateFlow(VibeUiState())
        val uiState: StateFlow<VibeUiState> = _uiState

        fun ensureStarted(context: Context) {
            val intent = Intent(context, VibeLinkService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var prefs: PrefsStore
    private lateinit var haptics: HapticEngine
    private lateinit var hidController: BluetoothHidController
    private lateinit var lanClient: LanWebSocketClient
    private lateinit var localAsr: LocalSenseVoiceEngine
    private lateinit var recorder: PcmAudioRecorder

    private var pttTimerJob: Job? = null
    private var transcribingTimeoutJob: Job? = null
    private var pttStartedAtMs: Long = 0L
    private var pttSessionCounter: Long = 0L
    @Volatile
    private var activePttSessionId: Long = 0L
    private var scrollAccumulator = 0
    private var cursorAccumulator = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = PrefsStore(this)
        haptics = HapticEngine(this)

        _uiState.value = VibeUiState(
            mode = prefs.mode,
            lanHost = prefs.lanHost,
            lanPort = prefs.lanPort,
            lanAuthToken = prefs.lanAuthToken,
            pcAsrEngine = prefs.pcAsrEngine,
            voiceEngine = prefs.voiceEngine,
            hotkeyTarget = prefs.hotkeyTarget,
            hidExperimentalGbk = prefs.hidExperimentalGbk,
            modelMirror = prefs.modelMirror,
            idePreset = prefs.idePreset,
            deckLayoutSize = prefs.deckLayoutSize,
            showPromptPage = prefs.showPromptPage,
            showTerminalPage = prefs.showTerminalPage,
            windowAwareEnabled = prefs.windowAwareEnabled,
            agentAlertEnabled = prefs.agentAlertEnabled,
            imageAutoEnter = prefs.imageAutoEnter,
            customSlots = prefs.customSlots,
            promptMacros = prefs.promptMacros,
            voiceHistory = prefs.voiceHistory,
            volumeKeyHijack = prefs.volumeKeyHijack,
            autoEnterAfterVoice = prefs.autoEnterAfterVoice,
            keepScreenOn = prefs.keepScreenOn,
            lastCrashLog = prefs.lastCrashLog
        )

        createNotificationChannels()
        promoteToForeground("待机 · 双模控制器保活中")

        hidController = BluetoothHidController(this) { registered, status, deviceName, diag, notice ->
            _uiState.update {
                it.copy(
                    btRegistered = registered,
                    btStatus = status,
                    btConnectedDeviceName = deviceName,
                    btDiagnostic = diag,
                    statusNotice = if (notice.isNotEmpty()) notice else it.statusNotice
                )
            }
            updateNotification()
        }

        lanClient = LanWebSocketClient(
            onStatusChanged = { status, latencyMs, asrInfo, notice ->
                asrInfo?.engine?.let { prefs.pcAsrEngine = it }
                val shouldResetTranscribing = status != LinkStatus.CONNECTED ||
                    notice.contains("未识别") ||
                    notice.contains("正在加载模型") ||
                    notice.contains("失败")
                if (shouldResetTranscribing) {
                    transcribingTimeoutJob?.cancel()
                }
                _uiState.update {
                    it.copy(
                        lanStatus = status,
                        lanLatencyMs = latencyMs ?: if (status == LinkStatus.CONNECTED) it.lanLatencyMs else null,
                        pcAsrReady = asrInfo?.ready ?: if (status == LinkStatus.CONNECTED) it.pcAsrReady else false,
                        pcAsrEngine = asrInfo?.engine ?: it.pcAsrEngine,
                        pcWhisperAvailable = asrInfo?.whisperAvailable ?: if (status == LinkStatus.CONNECTED) it.pcWhisperAvailable else false,
                        pcAsrStatusText = asrInfo?.statusText ?: if (status == LinkStatus.CONNECTED) it.pcAsrStatusText else "",
                        pcActiveApp = if (status == LinkStatus.CONNECTED) it.pcActiveApp else "",
                        pcActiveContext = if (status == LinkStatus.CONNECTED) it.pcActiveContext else "",
                        isTranscribing = if (shouldResetTranscribing) false else it.isTranscribing,
                        transcriptPreview = if (shouldResetTranscribing && notice.isNotEmpty()) "" else it.transcriptPreview,
                        statusNotice = if (notice.isNotEmpty()) notice else it.statusNotice
                    )
                }
                updateNotification()
            },
            onRemoteTranscript = { text ->
                transcribingTimeoutJob?.cancel()
                recordHistory(text, "电脑引擎")
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        transcriptPreview = text,
                        actionCount = it.actionCount + 1,
                        statusNotice = "电脑端识别并已粘贴上屏"
                    )
                }
            },
            onWindowContext = { appName, contextType, suggestedPresetId, suggestedPageId ->
                handleWindowContextUpdate(appName, contextType, suggestedPresetId, suggestedPageId)
            },
            onAgentAlert = { title, body, level ->
                handleIncomingAgentAlert(title, body, level)
            }
        )

        localAsr = LocalSenseVoiceEngine(this) { event ->
            _uiState.update {
                it.copy(
                    modelState = event.state,
                    modelProgress = event.progress,
                    modelDownloadedMb = event.downloadedMb,
                    modelTotalMb = event.totalMb,
                    modelStatusText = event.message
                )
            }
        }
        localAsr.refreshInitialState()
        if (_uiState.value.mode == ConnectionMode.BLUETOOTH_HID && _uiState.value.voiceEngine == VoiceEngineMode.PC_LOCAL) {
            val fallback = if (localAsr.isModelDownloaded()) VoiceEngineMode.PHONE_LOCAL else VoiceEngineMode.PC_HOTKEY
            prefs.voiceEngine = fallback
            _uiState.update { it.copy(voiceEngine = fallback) }
        }

        recorder = PcmAudioRecorder { sessionId, rms ->
            if (sessionId == activePttSessionId) {
                _uiState.update { state ->
                    if (state.isPttActive && sessionId == activePttSessionId) {
                        state.copy(audioLevel = rms)
                    } else {
                        state
                    }
                }
            }
        }

        if (prefs.lanAutoConnect && prefs.lanHost.isNotBlank()) {
            lanClient.connect(prefs.lanHost, prefs.lanPort, prefs.lanAuthToken)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun initBluetooth() {
        hidController.start()
        refreshBondedHosts()
    }

    fun refreshBondedHosts() {
        _uiState.update { it.copy(bondedHosts = hidController.getBondedHosts()) }
    }

    fun switchMode(newMode: ConnectionMode) {
        if (_uiState.value.isPttActive) handlePttUp(PttGestureBranch.CANCEL)
        prefs.mode = newMode
        var nextEngine = _uiState.value.voiceEngine
        var notice = ""
        if (newMode == ConnectionMode.BLUETOOTH_HID && nextEngine == VoiceEngineMode.PC_LOCAL) {
            nextEngine = if (localAsr.isModelDownloaded()) {
                VoiceEngineMode.PHONE_LOCAL
            } else {
                VoiceEngineMode.PC_HOTKEY
            }
            prefs.voiceEngine = nextEngine
            notice = if (nextEngine == VoiceEngineMode.PHONE_LOCAL) {
                "蓝牙模式已自动切至「手机本地引擎」"
            } else {
                "蓝牙模式不支持电脑音频，已自动切至「电脑热键」"
            }
        }
        _uiState.update {
            it.copy(
                mode = newMode,
                voiceEngine = nextEngine,
                transcriptPreview = "",
                statusNotice = notice
            )
        }
        if (newMode == ConnectionMode.BLUETOOTH_HID) initBluetooth()
        updateNotification()
    }

    fun connectBtHost(address: String) = hidController.connectHost(address)
    fun disconnectBt() = hidController.disconnectHost()

    fun connectLan(host: String, port: Int, token: String = _uiState.value.lanAuthToken) {
        val cleanHost = host.trim()
        val cleanToken = token.trim()
        prefs.lanHost = cleanHost
        prefs.lanPort = port
        prefs.lanAuthToken = cleanToken
        prefs.lanAutoConnect = true
        _uiState.update { it.copy(lanHost = cleanHost, lanPort = port, lanAuthToken = cleanToken) }
        lanClient.connect(cleanHost, port, cleanToken)
    }

    fun scanLanHosts() {
        if (_uiState.value.isScanningLan) return
        _uiState.update { it.copy(isScanningLan = true) }
        scope.launch(Dispatchers.IO) {
            val hosts = LanDiscoveryScanner.scan(1200)
            scope.launch(Dispatchers.Main.immediate) {
                _uiState.update {
                    it.copy(
                        isScanningLan = false,
                        discoveredHosts = hosts,
                        statusNotice = if (hosts.isEmpty()) "未在局域网发现运行中的 VibePad 电脑端" else "发现 ${hosts.size} 台在线电脑"
                    )
                }
            }
        }
    }

    fun setPcAsrEngine(engine: PcAsrEngine) {
        prefs.pcAsrEngine = engine
        _uiState.update {
            it.copy(
                pcAsrEngine = engine,
                pcAsrStatusText = "正在切换至 ${engine.label}"
            )
        }
        val sent = lanClient.sendSetPcEngine(engine)
        if (!sent) {
            _uiState.update { it.copy(statusNotice = "请先连接局域网桌面服务再切换电脑端引擎") }
        }
    }

    fun disconnectLan() {
        prefs.lanAutoConnect = false
        lanClient.disconnect()
    }

    fun setVoiceEngine(engine: VoiceEngineMode) {
        prefs.voiceEngine = engine
        _uiState.update { it.copy(voiceEngine = engine) }
    }

    fun setHotkeyTarget(target: HotkeyTarget) {
        prefs.hotkeyTarget = target
        _uiState.update { it.copy(hotkeyTarget = target) }
    }

    fun setHidExperimentalGbk(enabled: Boolean) {
        prefs.hidExperimentalGbk = enabled
        _uiState.update { it.copy(hidExperimentalGbk = enabled) }
    }

    fun setModelMirror(mirror: ModelMirror) {
        prefs.modelMirror = mirror
        _uiState.update { it.copy(modelMirror = mirror) }
    }

    fun startModelDownload() = localAsr.downloadModelAsync(_uiState.value.modelMirror)
    fun cancelModelDownload() = localAsr.cancelDownload()
    fun deleteLocalModel() = localAsr.deleteModel()

    fun setIdePreset(preset: IdePreset) {
        prefs.idePreset = preset
        _uiState.update { it.copy(idePreset = preset) }
    }

    fun setDeckLayoutSize(size: DeckLayoutSize) {
        prefs.deckLayoutSize = size
        _uiState.update { it.copy(deckLayoutSize = size) }
    }

    fun setShowPromptPage(enabled: Boolean) {
        prefs.showPromptPage = enabled
        _uiState.update { it.copy(showPromptPage = enabled) }
    }

    fun setShowTerminalPage(enabled: Boolean) {
        prefs.showTerminalPage = enabled
        _uiState.update { it.copy(showTerminalPage = enabled) }
    }

    fun setWindowAwareEnabled(enabled: Boolean) {
        prefs.windowAwareEnabled = enabled
        _uiState.update { it.copy(windowAwareEnabled = enabled) }
    }

    fun setAgentAlertEnabled(enabled: Boolean) {
        prefs.agentAlertEnabled = enabled
        _uiState.update { it.copy(agentAlertEnabled = enabled) }
    }

    fun setImageAutoEnter(enabled: Boolean) {
        prefs.imageAutoEnter = enabled
        _uiState.update { it.copy(imageAutoEnter = enabled) }
    }

    fun dismissAlert() {
        _uiState.update { it.copy(activeAlert = null) }
        val nm = getSystemService(NotificationManager::class.java)
        nm?.cancel(ALERT_NOTIF_ID)
    }

    fun updateCustomSlot(index: Int, action: VibeAction) {
        val current = _uiState.value.customSlots.toMutableList()
        if (index !in current.indices) return
        current[index] = action
        prefs.customSlots = current
        _uiState.update { it.copy(customSlots = current) }
    }

    fun resetCustomSlots() {
        prefs.customSlots = VibeAction.DEFAULT_SLOTS
        _uiState.update { it.copy(customSlots = VibeAction.DEFAULT_SLOTS) }
    }

    fun updatePromptMacro(index: Int, macro: PromptMacro) {
        val current = _uiState.value.promptMacros.toMutableList()
        if (index !in current.indices) return
        val cleanTitle = macro.title.trim().ifEmpty { "短语 ${index + 1}" }
        val cleanContent = macro.content.trim()
        if (cleanContent.isEmpty()) return
        current[index] = PromptMacro(cleanTitle, cleanContent, macro.autoEnter)
        prefs.promptMacros = current
        _uiState.update { it.copy(promptMacros = current) }
    }

    fun resetPromptMacros() {
        prefs.promptMacros = PromptMacro.DEFAULTS
        _uiState.update { it.copy(promptMacros = PromptMacro.DEFAULTS) }
    }

    fun setVolumeHijack(enabled: Boolean) {
        prefs.volumeKeyHijack = enabled
        _uiState.update { it.copy(volumeKeyHijack = enabled) }
    }

    fun setAutoEnter(enabled: Boolean) {
        prefs.autoEnterAfterVoice = enabled
        _uiState.update { it.copy(autoEnterAfterVoice = enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        prefs.keepScreenOn = enabled
        _uiState.update { it.copy(keepScreenOn = enabled) }
    }

    fun refreshCrashLog() {
        _uiState.update { it.copy(lastCrashLog = prefs.lastCrashLog) }
    }

    fun clearCrashLog() {
        prefs.lastCrashLog = ""
        _uiState.update { it.copy(lastCrashLog = "") }
    }

    fun clearVoiceHistory() {
        prefs.voiceHistory = emptyList()
        _uiState.update { it.copy(voiceHistory = emptyList(), statusNotice = "已清空语音历史") }
    }

    fun hapticBranchShift() = haptics.cursorTick()

    fun sendImageFromUri(uri: Uri) {
        val state = _uiState.value
        if (state.mode != ConnectionMode.LAN_WS || state.lanStatus != LinkStatus.CONNECTED) {
            _uiState.update { it.copy(statusNotice = "图片直贴需要连接局域网桌面端") }
            return
        }
        if (state.isSendingImage) return

        haptics.confirm()
        val autoEnter = state.imageAutoEnter
        _uiState.update { it.copy(isSendingImage = true, statusNotice = "正在压缩并推送图片至电脑") }

        scope.launch(Dispatchers.IO) {
            val jpegBytes = ImageCompressor.compressUriToJpeg(applicationContext, uri)
            scope.launch(Dispatchers.Main.immediate) {
                if (jpegBytes == null || jpegBytes.isEmpty()) {
                    _uiState.update { it.copy(isSendingImage = false, statusNotice = "读取或压缩图片失败") }
                    return@launch
                }
                val kb = (jpegBytes.size / 1024).coerceAtLeast(1)
                val ok = lanClient.sendImage(jpegBytes, autoEnter)
                _uiState.update {
                    it.copy(
                        isSendingImage = false,
                        actionCount = if (ok) it.actionCount + 1 else it.actionCount,
                        statusNotice = if (ok) "已发送图片（${kb} KB）并粘贴至电脑" else "局域网未连接，图片发送失败"
                    )
                }
            }
        }
    }

    private fun handleWindowContextUpdate(
        appName: String,
        contextType: String,
        suggestedPresetId: String?,
        suggestedPageId: String?
    ) {
        val state = _uiState.value
        val preset = IdePreset.fromId(suggestedPresetId)
        val page = DeckPage.fromId(suggestedPageId)

        _uiState.update { current ->
            val nextPreset = if (current.windowAwareEnabled && preset != null) preset else current.idePreset
            val shouldSwitchPage = current.windowAwareEnabled &&
                page != null &&
                page in current.visibleDeckPages &&
                current.pcActiveContext != contextType
            current.copy(
                pcActiveApp = appName,
                pcActiveContext = contextType,
                idePreset = nextPreset,
                requestedDeckPage = if (shouldSwitchPage) page else current.requestedDeckPage,
                requestedDeckPageSeq = if (shouldSwitchPage) current.requestedDeckPageSeq + 1L else current.requestedDeckPageSeq
            )
        }
    }

    private fun handleIncomingAgentAlert(title: String, body: String, level: String) {
        if (!_uiState.value.agentAlertEnabled) return
        haptics.agentAlert()
        val alert = AgentAlert(
            id = System.currentTimeMillis(),
            title = title,
            body = body,
            level = level
        )
        _uiState.update {
            it.copy(
                activeAlert = alert,
                statusNotice = "$title：$body"
            )
        }
        postAgentAlertNotification(title, body)
    }

    private fun postAgentAlertNotification(title: String, body: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(ALERT_NOTIF_ID, notif)
    }

    fun triggerAction(action: VibeAction, isRepeat: Boolean = false) {
        val state = _uiState.value
        when {
            isRepeat -> haptics.scrollTick()
            action == VibeAction.REJECT -> haptics.reject()
            else -> haptics.confirm()
        }

        val ok = when (state.mode) {
            ConnectionMode.BLUETOOTH_HID -> {
                val seq = HidKeyCodes.mapActionSequence(action, state.idePreset)
                hidController.sendKeySequence(seq)
            }
            ConnectionMode.LAN_WS -> lanClient.sendAction(action, state.idePreset)
        }

        _uiState.update {
            it.copy(
                actionCount = if (ok) it.actionCount + 1 else it.actionCount,
                transcriptPreview = if (ok) it.transcriptPreview else "",
                statusNotice = if (ok) {
                    "已执行：${action.label}"
                } else {
                    if (state.mode == ConnectionMode.BLUETOOTH_HID) "请先连接已配对蓝牙主机" else "请先连接局域网桌面服务"
                }
            )
        }
    }

    fun triggerPromptMacro(macro: PromptMacro) {
        haptics.confirm()
        sendVerbatimText(macro.content, macro.autoEnter, "短语宏：${macro.title}")
    }

    fun resendHistoryItem(item: VoiceHistoryItem, autoEnter: Boolean) {
        haptics.confirm()
        sendVerbatimText(item.text, autoEnter, if (autoEnter) "历史重发并回车" else "历史重发已粘贴")
    }

    private fun sendVerbatimText(text: String, autoEnter: Boolean, label: String) {
        val state = _uiState.value
        _uiState.update { it.copy(transcriptPreview = text) }

        when (state.mode) {
            ConnectionMode.LAN_WS -> {
                val ok = lanClient.sendText(text, autoEnter, skipPostprocess = true)
                _uiState.update {
                    it.copy(
                        actionCount = if (ok) it.actionCount + 1 else it.actionCount,
                        statusNotice = if (ok) label else "局域网未连接，无法发送文本"
                    )
                }
            }
            ConnectionMode.BLUETOOTH_HID -> {
                copyToPhoneClipboard(text)
                if (state.btStatus != LinkStatus.CONNECTED) {
                    _uiState.update { it.copy(statusNotice = "蓝牙未连接，文本已复制到手机剪贴板") }
                    return
                }
                hidController.typeTextAsync(text, autoEnter, state.hidExperimentalGbk) { res ->
                    val notice = if (res.skippedNonAscii == 0) {
                        "$label（蓝牙已键入 ${res.typedCount} 字符）"
                    } else {
                        "纯蓝牙 HID 无法直打中文短语，建议切换局域网模式"
                    }
                    _uiState.update { it.copy(actionCount = it.actionCount + 1, statusNotice = notice) }
                }
            }
        }
    }

    fun triggerTerminalAction(action: TerminalAction) {
        val state = _uiState.value
        if (action == TerminalAction.CTRL_C) haptics.reject() else haptics.confirm()

        when (state.mode) {
            ConnectionMode.LAN_WS -> {
                val ok = lanClient.sendTerminalAction(action)
                _uiState.update {
                    it.copy(
                        actionCount = if (ok) it.actionCount + 1 else it.actionCount,
                        statusNotice = if (ok) "终端：${action.label}" else "请先连接局域网桌面服务"
                    )
                }
            }
            ConnectionMode.BLUETOOTH_HID -> {
                if (state.btStatus != LinkStatus.CONNECTED) {
                    _uiState.update { it.copy(statusNotice = "请先连接已配对蓝牙主机") }
                    return
                }
                val cmd = action.commandText
                if (cmd != null) {
                    hidController.typeTextAsync(cmd, autoEnter = true, experimentalGbk = false) {
                        _uiState.update {
                            it.copy(actionCount = it.actionCount + 1, statusNotice = "蓝牙终端：$cmd")
                        }
                    }
                } else {
                    val ok = hidController.sendKeySequence(HidKeyCodes.mapTerminalSequence(action))
                    _uiState.update {
                        it.copy(
                            actionCount = if (ok) it.actionCount + 1 else it.actionCount,
                            statusNotice = if (ok) "终端：${action.label}" else "蓝牙发送失败"
                        )
                    }
                }
            }
        }
    }

    fun handleScrollStep(delta: Int) {
        haptics.scrollTick()
        val state = _uiState.value
        when (state.mode) {
            ConnectionMode.BLUETOOTH_HID -> hidController.sendScroll(delta)
            ConnectionMode.LAN_WS -> lanClient.sendScroll(delta)
        }
        scrollAccumulator += delta
        cursorAccumulator = 0
        _uiState.update {
            it.copy(touchStripTelemetry = String.format(Locale.US, "滚动 %+d", scrollAccumulator))
        }
    }

    fun handleCursorStep(direction: Int) {
        haptics.cursorTick()
        val state = _uiState.value
        when (state.mode) {
            ConnectionMode.BLUETOOTH_HID -> hidController.sendCursorStep(direction)
            ConnectionMode.LAN_WS -> lanClient.sendCursorStep(direction)
        }
        cursorAccumulator += if (direction >= 0) 1 else -1
        scrollAccumulator = 0
        val arrow = if (direction >= 0) "→" else "←"
        _uiState.update {
            it.copy(touchStripTelemetry = String.format(Locale.US, "光标 %s %+d", arrow, cursorAccumulator))
        }
    }

    fun handlePttDown(hasMicPermission: Boolean): Boolean {
        val state = _uiState.value
        if (state.isPttActive) return false

        val needsMic = when {
            state.voiceEngine == VoiceEngineMode.PC_HOTKEY -> false
            state.mode == ConnectionMode.BLUETOOTH_HID && state.voiceEngine == VoiceEngineMode.PC_LOCAL -> false
            else -> true
        }

        if (needsMic && !hasMicPermission) {
            haptics.reject()
            _uiState.update { it.copy(transcriptPreview = "", statusNotice = "请授予麦克风权限后再按住说话") }
            return false
        }

        if (state.voiceEngine == VoiceEngineMode.PHONE_LOCAL &&
            state.modelState != ModelDownloadState.READY &&
            !localAsr.isModelDownloaded()
        ) {
            haptics.reject()
            _uiState.update { it.copy(transcriptPreview = "", statusNotice = "手机本地模型尚未下载，请点右上角设置下载（约 228 MB）") }
            return false
        }

        if (state.mode == ConnectionMode.BLUETOOTH_HID && state.voiceEngine == VoiceEngineMode.PC_LOCAL) {
            haptics.reject()
            _uiState.update {
                it.copy(
                    transcriptPreview = "",
                    statusNotice = "蓝牙模式无法传音频给电脑，请在设置切到「手机本地引擎」或「电脑热键」"
                )
            }
            return false
        }

        val sessionId = ++pttSessionCounter
        activePttSessionId = sessionId
        pttStartedAtMs = System.currentTimeMillis()
        transcribingTimeoutJob?.cancel()

        // 0ms instant UI & haptic feedback before touching audio hardware
        haptics.pttDown()
        _uiState.update {
            it.copy(
                isPttActive = true,
                isTranscribing = false,
                pttDurationMs = 0L,
                audioLevel = 0.25f,
                transcriptPreview = ""
            )
        }
        startPttTimer(syntheticPulse = !needsMic)

        if (needsMic) {
            recorder.startSession(sessionId) { failedSessionId ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (activePttSessionId == failedSessionId && _uiState.value.isPttActive) {
                        activePttSessionId = 0L
                        pttTimerJob?.cancel()
                        _uiState.update {
                            it.copy(
                                isPttActive = false,
                                audioLevel = 0f,
                                statusNotice = "无法打开手机麦克风，请检查录音权限"
                            )
                        }
                    }
                }
            }
        } else {
            sendHotkeyDown(state)
        }
        return true
    }

    fun handlePttUp(branch: PttGestureBranch = PttGestureBranch.NORMAL) {
        val state = _uiState.value
        if (!state.isPttActive) return

        val sessionId = activePttSessionId
        activePttSessionId = 0L
        val heldMs = System.currentTimeMillis() - pttStartedAtMs

        // 0ms instant UI release so exit animation plays completely without stutter
        pttTimerJob?.cancel()
        _uiState.update { it.copy(isPttActive = false, audioLevel = 0f) }

        val usedMic = when {
            state.voiceEngine == VoiceEngineMode.PC_HOTKEY -> false
            state.mode == ConnectionMode.BLUETOOTH_HID && state.voiceEngine == VoiceEngineMode.PC_LOCAL -> false
            else -> true
        }

        if (branch == PttGestureBranch.CANCEL) {
            haptics.reject()
            if (usedMic) recorder.cancelSession(sessionId) else sendHotkeyUp(state)
            _uiState.update { it.copy(transcriptPreview = "", statusNotice = "已取消本次录音") }
            return
        }

        haptics.pttUp()
        if (!usedMic) {
            sendHotkeyUp(state)
            return
        }

        // Fast accidental tap (< 250ms): cancel off-thread immediately and show notice
        if (heldMs < 250L) {
            recorder.cancelSession(sessionId)
            _uiState.update { it.copy(transcriptPreview = "", statusNotice = "说话时间过短") }
            return
        }

        val voiceEngine = state.voiceEngine
        val effectiveAutoEnter = when (branch) {
            PttGestureBranch.SEND_ENTER -> true
            else -> state.autoEnterAfterVoice
        }

        recorder.finishSession(sessionId) { audio ->
            scope.launch(Dispatchers.Main.immediate) {
                handleRecordedAudio(audio, voiceEngine, effectiveAutoEnter)
            }
        }
    }

    private fun handleRecordedAudio(
        audio: RecordedAudio,
        voiceEngine: VoiceEngineMode,
        effectiveAutoEnter: Boolean
    ) {
        if (audio.floatSamples.isEmpty()) {
            if (!_uiState.value.isPttActive) {
                _uiState.update { it.copy(transcriptPreview = "", statusNotice = "说话时间过短") }
            }
            return
        }

        when (voiceEngine) {
            VoiceEngineMode.PHONE_LOCAL -> {
                _uiState.update { it.copy(isTranscribing = true, statusNotice = "手机端 SenseVoice 识别中") }
                startTranscribingTimeout()
                scope.launch(Dispatchers.Default) {
                    val t0 = System.currentTimeMillis()
                    val text = localAsr.transcribe(audio.floatSamples, audio.sampleRate)
                    val costMs = System.currentTimeMillis() - t0
                    scope.launch(Dispatchers.Main.immediate) {
                        transcribingTimeoutJob?.cancel()
                        handleLocalTranscript(text, costMs, effectiveAutoEnter)
                    }
                }
            }
            VoiceEngineMode.PC_LOCAL -> {
                val tag = if (effectiveAutoEnter) "音频已发往电脑（识别后自动发送）" else "音频已发往电脑端识别"
                _uiState.update { it.copy(isTranscribing = true, statusNotice = tag) }
                val ok = lanClient.sendPcmAudio(audio.pcm16LeBytes, audio.sampleRate, effectiveAutoEnter)
                if (!ok) {
                    _uiState.update {
                        it.copy(isTranscribing = false, transcriptPreview = "", statusNotice = "局域网未连接，无法发送音频给电脑")
                    }
                } else {
                    startTranscribingTimeout()
                }
            }
            VoiceEngineMode.PC_HOTKEY -> Unit
        }
    }

    private fun startTranscribingTimeout() {
        transcribingTimeoutJob?.cancel()
        transcribingTimeoutJob = scope.launch {
            delay(8000L)
            if (_uiState.value.isTranscribing) {
                _uiState.update { it.copy(isTranscribing = false) }
            }
        }
    }

    private fun handleLocalTranscript(text: String, costMs: Long, autoEnter: Boolean) {
        val state = _uiState.value
        if (text.isBlank()) {
            _uiState.update { it.copy(isTranscribing = false, transcriptPreview = "", statusNotice = "未识别到有效语音") }
            return
        }

        recordHistory(text, "手机引擎")
        _uiState.update { it.copy(isTranscribing = false, transcriptPreview = text) }

        when (state.mode) {
            ConnectionMode.LAN_WS -> {
                val sent = lanClient.sendText(text, autoEnter, skipPostprocess = false)
                val suffix = if (autoEnter) "已发送" else "已粘贴"
                _uiState.update {
                    it.copy(
                        actionCount = if (sent) it.actionCount + 1 else it.actionCount,
                        statusNotice = if (sent) "端侧识别 ${costMs} ms · $suffix" else "端侧识别完成（局域网未连接）"
                    )
                }
            }
            ConnectionMode.BLUETOOTH_HID -> {
                copyToPhoneClipboard(text)
                if (state.btStatus != LinkStatus.CONNECTED) {
                    _uiState.update { it.copy(statusNotice = "端侧识别 ${costMs} ms（蓝牙未连接，已复制）") }
                    return
                }
                hidController.typeTextAsync(text, autoEnter, state.hidExperimentalGbk) { res ->
                    val notice = when {
                        res.skippedNonAscii == 0 -> "端侧识别 ${costMs} ms · 蓝牙已键入 ${res.typedCount} 字符"
                        res.typedCount > 0 -> "蓝牙已键入 ${res.typedCount} 个英文字符，${res.skippedNonAscii} 个中文已留预览"
                        else -> "识别完成（${costMs} ms）· 纯蓝牙 HID 仅支持英文/符号键入"
                    }
                    _uiState.update {
                        it.copy(actionCount = it.actionCount + 1, statusNotice = notice)
                    }
                }
            }
        }
    }

    private fun recordHistory(text: String, source: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val now = System.currentTimeMillis()
        val item = VoiceHistoryItem(id = now, text = cleaned, timestampMs = now, source = source)
        val updated = (listOf(item) + _uiState.value.voiceHistory.filterNot { it.text == cleaned }).take(20)
        prefs.voiceHistory = updated
        _uiState.update { it.copy(voiceHistory = updated) }
    }

    private fun sendHotkeyDown(state: VibeUiState) {
        when (state.mode) {
            ConnectionMode.BLUETOOTH_HID -> {
                val ok = when (state.hotkeyTarget) {
                    HotkeyTarget.CTRL_SHIFT_D -> hidController.sendKeyTap(HidKeyCodes.MOD_CTRL_SHIFT, HidKeyCodes.KEY_D)
                    HotkeyTarget.WIN_H -> hidController.sendKeyTap(HidKeyCodes.MOD_LEFT_GUI, HidKeyCodes.KEY_H)
                    HotkeyTarget.F13 -> hidController.sendKeyDown(HidKeyCodes.MOD_NONE, HidKeyCodes.KEY_F13)
                }
                if (!ok) _uiState.update { it.copy(statusNotice = "蓝牙未连接") }
            }
            ConnectionMode.LAN_WS -> {
                val ok = lanClient.sendHotkeyPtt(state.hotkeyTarget, pressed = true)
                if (!ok) _uiState.update { it.copy(statusNotice = "局域网未连接") }
            }
        }
    }

    private fun sendHotkeyUp(state: VibeUiState) {
        when (state.mode) {
            ConnectionMode.BLUETOOTH_HID -> {
                when (state.hotkeyTarget) {
                    HotkeyTarget.CTRL_SHIFT_D -> hidController.sendKeyTap(HidKeyCodes.MOD_CTRL_SHIFT, HidKeyCodes.KEY_D)
                    HotkeyTarget.WIN_H -> hidController.sendKeyTap(HidKeyCodes.MOD_LEFT_GUI, HidKeyCodes.KEY_H)
                    HotkeyTarget.F13 -> hidController.sendKeyRelease()
                }
            }
            ConnectionMode.LAN_WS -> lanClient.sendHotkeyPtt(state.hotkeyTarget, pressed = false)
        }
    }

    private fun startPttTimer(syntheticPulse: Boolean) {
        pttTimerJob?.cancel()
        pttTimerJob = scope.launch {
            while (isActive) {
                val elapsed = System.currentTimeMillis() - pttStartedAtMs
                _uiState.update { state ->
                    val pulse = if (syntheticPulse) {
                        val phase = ((elapsed / 120L) % 6L).toInt()
                        0.3f + (if (phase <= 3) phase else 6 - phase) * 0.16f
                    } else {
                        state.audioLevel
                    }
                    state.copy(pttDurationMs = elapsed, audioLevel = pulse)
                }
                delay(50L)
            }
        }
    }

    private fun copyToPhoneClipboard(text: String) {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("VibePad", text))
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val linkChannel = NotificationChannel(
                CHANNEL_ID,
                "VibePad 连接保活",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持局域网与蓝牙控制器在分屏和后台时不断连"
                setShowBadge(false)
            }
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Agent 完工提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "电脑端 Agent 任务结束或等待审批时的强震动通知"
                enableVibration(true)
            }
            nm.createNotificationChannel(linkChannel)
            nm.createNotificationChannel(alertChannel)
        }
    }

    private fun buildNotification(subtitle: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VibeLinkService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("VibePad 后台保活中")
            .setContentText(subtitle)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "停止保活", stopIntent)
            .build()
    }

    private fun promoteToForeground(subtitle: String) {
        val notification = buildNotification(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification() {
        val state = _uiState.value
        val text = "${state.mode.label} · ${state.activeTargetLabel}"
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIF_ID, buildNotification(text))
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        pttTimerJob?.cancel()
        transcribingTimeoutJob?.cancel()
        recorder.release()
        scope.cancel()
        localAsr.release()
        hidController.release()
        lanClient.shutdown()
    }
}
