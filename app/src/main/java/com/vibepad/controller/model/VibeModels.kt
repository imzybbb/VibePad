package com.vibepad.controller.model

enum class ConnectionMode(val label: String) {
    BLUETOOTH_HID("蓝牙 HID"),
    LAN_WS("局域网")
}

enum class PcAsrEngine(val id: String, val label: String, val desc: String) {
    SENSEVOICE("sensevoice", "SenseVoice CPU", "低占用极速响应 · 无需独显"),
    WHISPER_GPU("whisper_gpu", "Whisper v3-Turbo", "RTX 独显高精度中英混说 + 术语引导");

    companion object {
        fun fromId(id: String?): PcAsrEngine = entries.firstOrNull { it.id == id } ?: SENSEVOICE
    }
}

data class DiscoveredHost(
    val name: String,
    val ip: String,
    val port: Int,
    val version: String,
    val authRequired: Boolean,
    val asrEngine: String
)

enum class VoiceEngineMode(val label: String, val desc: String) {
    PHONE_LOCAL("手机本地引擎", "端侧 SenseVoice 离线转写后传文字"),
    PC_LOCAL("电脑本地引擎", "手机录音推流至电脑 SenseVoice 识别"),
    PC_HOTKEY("电脑热键", "触发软件语音热键、Win+H 或 F13")
}

enum class HotkeyTarget(val id: String, val label: String) {
    CTRL_SHIFT_D("ctrl_shift_d", "Ctrl+Shift+D"),
    WIN_H("win_h", "Win+H"),
    F13("f13", "F13")
}

enum class ModelMirror(val label: String, val baseUrl: String) {
    HF_MIRROR(
        "国内镜像",
        "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main"
    ),
    HUGGINGFACE(
        "HuggingFace",
        "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main"
    )
}

enum class ModelDownloadState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    LOADING,
    READY,
    ERROR
}

enum class IdePreset(val id: String, val label: String) {
    CHAT_APP("chat_app", "对话客户端"),
    ANTIGRAVITY("antigravity", "Antigravity"),
    CURSOR("cursor", "Cursor"),
    VSCODE("vscode", "VS Code");

    companion object {
        fun fromId(id: String?): IdePreset? = entries.firstOrNull { it.id == id }
    }
}

enum class DeckLayoutSize(val count: Int, val label: String) {
    FOUR(4, "4 键（2×2）"),
    SIX(6, "6 键（3×2）")
}

enum class DeckPage(val id: String, val label: String) {
    CUSTOM("custom", "自定义键"),
    PROMPT("prompt", "Prompt 宏"),
    TERMINAL("terminal", "终端与 Git");

    companion object {
        fun fromId(id: String?): DeckPage? = entries.firstOrNull { it.id == id }
    }
}

enum class ActionDotKind {
    NONE,
    POSITIVE,
    NEGATIVE
}

enum class PttGestureBranch {
    NORMAL,
    CANCEL,
    SEND_ENTER
}

data class AgentAlert(
    val id: Long,
    val title: String,
    val body: String,
    val level: String = "done",
    val timestampMs: Long = System.currentTimeMillis()
)

data class PromptMacro(
    val title: String,
    val content: String,
    val autoEnter: Boolean = false
) {
    companion object {
        val DEFAULTS: List<PromptMacro> = listOf(
            PromptMacro("分析原因", "先分析根本原因，不要直接修改代码", false),
            PromptMacro("仅改关键", "只修改关键代码，不要全量重写", false),
            PromptMacro("补充测试", "为刚才的改动补充单元测试并验证", false),
            PromptMacro("解释报错", "解释这段报错的原因并给出修复方案", false),
            PromptMacro("精简重构", "重构这段代码，提升可读性并保持逻辑不变", false),
            PromptMacro("检查边界", "检查边界条件和潜在的空指针或并发隐患", false)
        )
    }
}

data class VoiceHistoryItem(
    val id: Long,
    val text: String,
    val timestampMs: Long,
    val source: String
)

enum class TerminalAction(
    val id: String,
    val label: String,
    val hint: String,
    val commandText: String? = null
) {
    CTRL_C("term_ctrl_c", "强停进程", "Ctrl+C"),
    RERUN_LAST("term_rerun", "重跑上条", "Up+Enter"),
    GIT_STATUS("term_git_status", "git status", "git status", "git status"),
    GIT_DIFF("term_git_diff", "git diff", "git diff", "git diff"),
    CLEAR("term_clear", "清屏", "Ctrl+L"),
    TAB_COMPLETE("term_tab", "补全", "Tab")
}

enum class VibeAction(
    val id: String,
    val label: String,
    val defaultHint: String,
    val repeatable: Boolean = false,
    val dotKind: ActionDotKind = ActionDotKind.NONE
) {
    BACKSPACE("backspace", "退格", "Backspace", repeatable = true),
    SPACE("space", "空格", "Space"),
    TOGGLE_CN_EN("toggle_cn_en", "中英切换", "Shift"),
    ENTER("enter", "发送", "Enter"),
    NEW_LINE("new_line", "换行", "Shift+Enter"),
    NEW_CHAT("new_chat", "新对话", "Ctrl+Shift+O"),
    REJECT("reject", "停止回答", "Esc", dotKind = ActionDotKind.NEGATIVE),
    ACCEPT("accept", "采纳", "Ctrl+Enter", dotKind = ActionDotKind.POSITIVE),
    FOCUS("focus", "回输入框", "Shift+Esc"),
    SWITCH_MODEL("switch_model", "切换模型", "Ctrl+Shift+M"),
    OPEN_AGENT("open_agent", "Open Agent", "Ctrl+Shift+X"),
    TOGGLE_SIDEBAR("toggle_sidebar", "开关边栏", "Ctrl+\\"),
    VOICE_TOGGLE("voice_toggle", "语音开关", "Ctrl+Shift+D"),
    CLEAR_INPUT("clear_input", "全选清空", "Ctrl+A Del");

    fun displayHint(preset: IdePreset): String {
        return when (this) {
            ACCEPT -> if (preset == IdePreset.VSCODE) "Tab" else "Ctrl+Enter"
            FOCUS -> if (preset == IdePreset.CHAT_APP) "Shift+Esc" else "Ctrl+L"
            NEW_CHAT -> when (preset) {
                IdePreset.CHAT_APP -> "Ctrl+Shift+O"
                IdePreset.ANTIGRAVITY -> "Ctrl+Shift+L"
                IdePreset.CURSOR, IdePreset.VSCODE -> "Ctrl+N"
            }
            else -> defaultHint
        }
    }

    companion object {
        val CUSTOMIZABLE_CATALOG: List<VibeAction> = listOf(
            BACKSPACE,
            SPACE,
            TOGGLE_CN_EN,
            NEW_CHAT,
            REJECT,
            SWITCH_MODEL,
            FOCUS,
            ACCEPT,
            NEW_LINE,
            OPEN_AGENT,
            TOGGLE_SIDEBAR,
            VOICE_TOGGLE,
            CLEAR_INPUT
        )

        val DEFAULT_SLOTS: List<VibeAction> = listOf(
            BACKSPACE,
            SPACE,
            TOGGLE_CN_EN,
            NEW_CHAT,
            REJECT,
            SWITCH_MODEL
        )

        fun fromId(id: String): VibeAction? = entries.firstOrNull { it.id == id }
    }
}

enum class LinkStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class BondedHost(
    val name: String,
    val address: String
)

data class VibeUiState(
    val mode: ConnectionMode = ConnectionMode.LAN_WS,
    val btStatus: LinkStatus = LinkStatus.DISCONNECTED,
    val btRegistered: Boolean = false,
    val btDiagnostic: String = "未初始化",
    val btConnectedDeviceName: String? = null,
    val bondedHosts: List<BondedHost> = emptyList(),
    val lanStatus: LinkStatus = LinkStatus.DISCONNECTED,
    val lanHost: String = "192.168.1.100",
    val lanPort: Int = 8765,
    val lanAuthToken: String = "",
    val lanLatencyMs: Int? = null,
    val discoveredHosts: List<DiscoveredHost> = emptyList(),
    val isScanningLan: Boolean = false,
    val pcAsrReady: Boolean = false,
    val pcAsrEngine: PcAsrEngine = PcAsrEngine.SENSEVOICE,
    val pcWhisperAvailable: Boolean = false,
    val pcAsrStatusText: String = "",
    val pcActiveApp: String = "",
    val pcActiveContext: String = "",
    val voiceEngine: VoiceEngineMode = VoiceEngineMode.PC_LOCAL,
    val hotkeyTarget: HotkeyTarget = HotkeyTarget.CTRL_SHIFT_D,
    val hidExperimentalGbk: Boolean = false,
    val modelMirror: ModelMirror = ModelMirror.HF_MIRROR,
    val modelState: ModelDownloadState = ModelDownloadState.NOT_DOWNLOADED,
    val modelProgress: Float = 0f,
    val modelDownloadedMb: Int = 0,
    val modelTotalMb: Int = 228,
    val modelStatusText: String = "未下载（约 228 MB）",
    val idePreset: IdePreset = IdePreset.CHAT_APP,
    val deckLayoutSize: DeckLayoutSize = DeckLayoutSize.SIX,
    val showPromptPage: Boolean = false,
    val showTerminalPage: Boolean = false,
    val windowAwareEnabled: Boolean = true,
    val agentAlertEnabled: Boolean = true,
    val imageAutoEnter: Boolean = false,
    val isSendingImage: Boolean = false,
    val activeAlert: AgentAlert? = null,
    val requestedDeckPage: DeckPage? = null,
    val requestedDeckPageSeq: Long = 0L,
    val customSlots: List<VibeAction> = VibeAction.DEFAULT_SLOTS,
    val promptMacros: List<PromptMacro> = PromptMacro.DEFAULTS,
    val voiceHistory: List<VoiceHistoryItem> = emptyList(),
    val volumeKeyHijack: Boolean = true,
    val autoEnterAfterVoice: Boolean = false,
    val keepScreenOn: Boolean = true,
    val isPttActive: Boolean = false,
    val isTranscribing: Boolean = false,
    val pttDurationMs: Long = 0L,
    val audioLevel: Float = 0f,
    val transcriptPreview: String = "",
    val statusNotice: String = "",
    val actionCount: Int = 0,
    val touchStripTelemetry: String = "0",
    val lastCrashLog: String = ""
) {
    val activeLinkStatus: LinkStatus
        get() = if (mode == ConnectionMode.BLUETOOTH_HID) btStatus else lanStatus

    val activeSlots: List<VibeAction>
        get() = customSlots.take(deckLayoutSize.count)

    val visibleDeckPages: List<DeckPage>
        get() = buildList {
            add(DeckPage.CUSTOM)
            if (showPromptPage) add(DeckPage.PROMPT)
            if (showTerminalPage) add(DeckPage.TERMINAL)
        }

    val activeTargetLabel: String
        get() = when (mode) {
            ConnectionMode.BLUETOOTH_HID -> when (btStatus) {
                LinkStatus.CONNECTED -> btConnectedDeviceName ?: "已配对蓝牙主机"
                LinkStatus.CONNECTING -> "正在连接蓝牙主机"
                LinkStatus.DISCONNECTED -> if (btRegistered) "蓝牙待连接 · 点击选择主机" else "蓝牙 HID 未就绪"
            }
            ConnectionMode.LAN_WS -> when (lanStatus) {
                LinkStatus.CONNECTED -> "$lanHost:$lanPort"
                LinkStatus.CONNECTING -> "正在重连 $lanHost"
                LinkStatus.DISCONNECTED -> "未连接 · $lanHost:$lanPort"
            }
        }
}
