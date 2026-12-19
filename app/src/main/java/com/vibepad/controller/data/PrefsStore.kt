package com.vibepad.controller.data

import android.content.Context
import com.vibepad.controller.model.ConnectionMode
import com.vibepad.controller.model.DeckLayoutSize
import com.vibepad.controller.model.HotkeyTarget
import com.vibepad.controller.model.IdePreset
import com.vibepad.controller.model.ModelMirror
import com.vibepad.controller.model.PcAsrEngine
import com.vibepad.controller.model.PromptMacro
import com.vibepad.controller.model.VibeAction
import com.vibepad.controller.model.VoiceEngineMode
import com.vibepad.controller.model.VoiceHistoryItem
import org.json.JSONArray
import org.json.JSONObject

class PrefsStore(context: Context) {
    companion object {
        const val DEFAULT_LAN_HOST = "192.168.1.100"
        const val DEFAULT_LAN_PORT = 8765
    }

    private val prefs = context.getSharedPreferences("vibepad_prefs", Context.MODE_PRIVATE)

    var mode: ConnectionMode
        get() = runCatching {
            ConnectionMode.valueOf(prefs.getString("mode", ConnectionMode.LAN_WS.name)!!)
        }.getOrDefault(ConnectionMode.LAN_WS)
        set(value) = prefs.edit().putString("mode", value.name).apply()

    var lanHost: String
        get() = prefs.getString("lan_host", DEFAULT_LAN_HOST) ?: DEFAULT_LAN_HOST
        set(value) = prefs.edit().putString("lan_host", value.trim().ifEmpty { DEFAULT_LAN_HOST }).apply()

    var lanPort: Int
        get() = prefs.getInt("lan_port", DEFAULT_LAN_PORT)
        set(value) = prefs.edit().putInt("lan_port", value).apply()

    var lanAuthToken: String
        get() = prefs.getString("lan_auth_token", "") ?: ""
        set(value) = prefs.edit().putString("lan_auth_token", value.trim()).apply()

    var pcAsrEngine: PcAsrEngine
        get() = PcAsrEngine.fromId(prefs.getString("pc_asr_engine", PcAsrEngine.SENSEVOICE.id))
        set(value) = prefs.edit().putString("pc_asr_engine", value.id).apply()

    var lanAutoConnect: Boolean
        get() = prefs.getBoolean("lan_auto_connect", false)
        set(value) = prefs.edit().putBoolean("lan_auto_connect", value).apply()

    var voiceEngine: VoiceEngineMode
        get() = runCatching {
            VoiceEngineMode.valueOf(prefs.getString("voice_engine", VoiceEngineMode.PC_LOCAL.name)!!)
        }.getOrDefault(VoiceEngineMode.PC_LOCAL)
        set(value) = prefs.edit().putString("voice_engine", value.name).apply()

    var hotkeyTarget: HotkeyTarget
        get() = runCatching {
            HotkeyTarget.valueOf(prefs.getString("hotkey_target", HotkeyTarget.CTRL_SHIFT_D.name)!!)
        }.getOrDefault(HotkeyTarget.CTRL_SHIFT_D)
        set(value) = prefs.edit().putString("hotkey_target", value.name).apply()

    var hidExperimentalGbk: Boolean
        get() = prefs.getBoolean("hid_exp_gbk", false)
        set(value) = prefs.edit().putBoolean("hid_exp_gbk", value).apply()

    var modelMirror: ModelMirror
        get() = runCatching {
            ModelMirror.valueOf(prefs.getString("model_mirror", ModelMirror.HF_MIRROR.name)!!)
        }.getOrDefault(ModelMirror.HF_MIRROR)
        set(value) = prefs.edit().putString("model_mirror", value.name).apply()

    var idePreset: IdePreset
        get() = runCatching {
            IdePreset.valueOf(prefs.getString("ide_preset", IdePreset.CHAT_APP.name)!!)
        }.getOrDefault(IdePreset.CHAT_APP)
        set(value) = prefs.edit().putString("ide_preset", value.name).apply()

    var deckLayoutSize: DeckLayoutSize
        get() = runCatching {
            DeckLayoutSize.valueOf(prefs.getString("deck_layout_size", DeckLayoutSize.SIX.name)!!)
        }.getOrDefault(DeckLayoutSize.SIX)
        set(value) = prefs.edit().putString("deck_layout_size", value.name).apply()

    var customSlots: List<VibeAction>
        get() {
            val raw = prefs.getString("custom_slots", null) ?: return VibeAction.DEFAULT_SLOTS
            val parsed = raw.split(",").mapNotNull { VibeAction.fromId(it.trim()) }
            return if (parsed.size >= 6) {
                parsed.take(6)
            } else {
                val merged = parsed.toMutableList()
                for (fallback in VibeAction.DEFAULT_SLOTS) {
                    if (merged.size >= 6) break
                    merged.add(fallback)
                }
                merged
            }
        }
        set(value) {
            val serialized = value.take(6).joinToString(",") { it.id }
            prefs.edit().putString("custom_slots", serialized).apply()
        }

    var promptMacros: List<PromptMacro>
        get() {
            val raw = prefs.getString("prompt_macros_json", null) ?: return PromptMacro.DEFAULTS
            return runCatching {
                val arr = JSONArray(raw)
                val list = mutableListOf<PromptMacro>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val title = obj.optString("title", "").trim()
                    val content = obj.optString("content", "").trim()
                    val autoEnter = obj.optBoolean("auto_enter", false)
                    if (title.isNotEmpty() && content.isNotEmpty()) {
                        list += PromptMacro(title, content, autoEnter)
                    }
                }
                if (list.size >= 6) list.take(6) else {
                    val merged = list.toMutableList()
                    for (d in PromptMacro.DEFAULTS) {
                        if (merged.size >= 6) break
                        merged += d
                    }
                    merged
                }
            }.getOrDefault(PromptMacro.DEFAULTS)
        }
        set(value) {
            val arr = JSONArray()
            value.take(6).forEach { m ->
                arr.put(JSONObject().apply {
                    put("title", m.title)
                    put("content", m.content)
                    put("auto_enter", m.autoEnter)
                })
            }
            prefs.edit().putString("prompt_macros_json", arr.toString()).apply()
        }

    var voiceHistory: List<VoiceHistoryItem>
        get() {
            val raw = prefs.getString("voice_history_json", null) ?: return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                val list = mutableListOf<VoiceHistoryItem>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val text = obj.optString("text", "")
                    if (text.isNotBlank()) {
                        list += VoiceHistoryItem(
                            id = obj.optLong("id", i.toLong()),
                            text = text,
                            timestampMs = obj.optLong("ts", 0L),
                            source = obj.optString("src", "语音")
                        )
                    }
                }
                list.take(20)
            }.getOrDefault(emptyList())
        }
        set(value) {
            val arr = JSONArray()
            value.take(20).forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("text", item.text)
                    put("ts", item.timestampMs)
                    put("src", item.source)
                })
            }
            prefs.edit().putString("voice_history_json", arr.toString()).apply()
        }


    var showPromptPage: Boolean
        get() = prefs.getBoolean("show_prompt_page", false)
        set(value) = prefs.edit().putBoolean("show_prompt_page", value).apply()

    var showTerminalPage: Boolean
        get() = prefs.getBoolean("show_terminal_page", false)
        set(value) = prefs.edit().putBoolean("show_terminal_page", value).apply()

    var windowAwareEnabled: Boolean
        get() = prefs.getBoolean("window_aware_enabled", true)
        set(value) = prefs.edit().putBoolean("window_aware_enabled", value).apply()

    var agentAlertEnabled: Boolean
        get() = prefs.getBoolean("agent_alert_enabled", true)
        set(value) = prefs.edit().putBoolean("agent_alert_enabled", value).apply()

    var imageAutoEnter: Boolean
        get() = prefs.getBoolean("image_auto_enter", false)
        set(value) = prefs.edit().putBoolean("image_auto_enter", value).apply()

    var volumeKeyHijack: Boolean
        get() = prefs.getBoolean("volume_hijack", true)
        set(value) = prefs.edit().putBoolean("volume_hijack", value).apply()

    var autoEnterAfterVoice: Boolean
        get() = prefs.getBoolean("auto_enter_voice", false)
        set(value) = prefs.edit().putBoolean("auto_enter_voice", value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keep_screen_on", true)
        set(value) = prefs.edit().putBoolean("keep_screen_on", value).apply()

    var lastCrashLog: String
        get() = prefs.getString("last_crash_log", "") ?: ""
        set(value) = prefs.edit().putString("last_crash_log", value).apply()
}
