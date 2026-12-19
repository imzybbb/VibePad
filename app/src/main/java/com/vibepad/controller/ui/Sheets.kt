package com.vibepad.controller.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibepad.controller.model.BondedHost
import com.vibepad.controller.model.ConnectionMode
import com.vibepad.controller.model.DeckLayoutSize
import com.vibepad.controller.model.HotkeyTarget
import com.vibepad.controller.model.IdePreset
import com.vibepad.controller.model.LinkStatus
import com.vibepad.controller.model.ModelDownloadState
import com.vibepad.controller.model.ModelMirror
import com.vibepad.controller.model.PcAsrEngine
import com.vibepad.controller.model.PromptMacro
import com.vibepad.controller.model.VibeAction
import com.vibepad.controller.model.VoiceHistoryItem
import com.vibepad.controller.model.VibeUiState
import com.vibepad.controller.model.VoiceEngineMode
import com.vibepad.controller.ui.icons.VibeIcons
import com.vibepad.controller.ui.theme.VibeColors
import com.vibepad.controller.ui.theme.VibeRadius
import com.vibepad.controller.ui.theme.VibeSpacing
import com.vibepad.controller.ui.theme.VibeTypography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    state: VibeUiState,
    onDismiss: () -> Unit,
    onRefreshBonded: () -> Unit,
    onRequestBtDiscoverable: () -> Unit,
    onConnectBtHost: (BondedHost) -> Unit,
    onDisconnectBt: () -> Unit,
    onConnectLan: (String, Int, String) -> Unit,
    onScanLanHosts: () -> Unit,
    onPcAsrEngineChange: (PcAsrEngine) -> Unit,
    onDisconnectLan: () -> Unit,
    onVoiceEngineChange: (VoiceEngineMode) -> Unit,
    onHotkeyTargetChange: (HotkeyTarget) -> Unit,
    onHidGbkChange: (Boolean) -> Unit,
    onModelMirrorChange: (ModelMirror) -> Unit,
    onDownloadModel: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    onIdePresetChange: (IdePreset) -> Unit,
    onDeckLayoutSizeChange: (DeckLayoutSize) -> Unit,
    onShowPromptPageChange: (Boolean) -> Unit,
    onShowTerminalPageChange: (Boolean) -> Unit,
    onWindowAwareChange: (Boolean) -> Unit,
    onAgentAlertChange: (Boolean) -> Unit,
    onCustomSlotChange: (Int, VibeAction) -> Unit,
    onResetCustomSlots: () -> Unit,
    onPromptMacroChange: (Int, PromptMacro) -> Unit,
    onResetPromptMacros: () -> Unit,
    onVolumeHijackChange: (Boolean) -> Unit,
    onAutoEnterChange: (Boolean) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onClearCrashLog: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var hostInput by remember(state.lanHost) { mutableStateOf(state.lanHost) }
    var portInput by remember(state.lanPort) { mutableStateOf(state.lanPort.toString()) }
    var tokenInput by remember(state.lanAuthToken) { mutableStateOf(state.lanAuthToken) }
    var editingSlotIndex by remember { mutableStateOf<Int?>(null) }
    var editingMacroIndex by remember { mutableStateOf<Int?>(null) }
    var macroTitleDraft by remember { mutableStateOf("") }
    var macroContentDraft by remember { mutableStateOf("") }
    var macroAutoEnterDraft by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VibeColors.SurfaceL1,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        // Capped at 84% screen height with sticky header so close button never collides with status bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Centered grabber pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(VibeColors.HandleGray)
                )
            }

            // Sticky Header with large 40dp hit-target Close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = VibeSpacing.Outer, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "连接与自定义配置", style = VibeTypography.BrandTitle)
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(VibeRadius.Control))
                        .background(VibeColors.ElevatedL2)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = VibeIcons.Close,
                        contentDescription = "关闭设置",
                        tint = VibeColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(VibeColors.Hairline)
            )

            // Scrollable Settings Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = VibeSpacing.Outer, vertical = VibeSpacing.Section),
                verticalArrangement = Arrangement.spacedBy(VibeSpacing.Section)
            ) {
                // 1. Connection Section
                if (state.mode == ConnectionMode.BLUETOOTH_HID) {
                    SectionLabel("蓝牙 HID 主机连接")
                    Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                        Text(text = state.btDiagnostic, style = VibeTypography.MicroLabel)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                        ) {
                            ActionPillButton(
                                text = "开启 120 秒可发现",
                                accent = true,
                                onClick = onRequestBtDiscoverable,
                                modifier = Modifier.weight(1f)
                            )
                            ActionPillButton(
                                text = "刷新主机列表",
                                accent = false,
                                onClick = onRefreshBonded,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (state.bondedHosts.isEmpty()) {
                            Text(
                                text = "请先点击「开启 120 秒可发现」，然后由电脑端蓝牙搜索配对本机",
                                style = VibeTypography.Body
                            )
                        } else {
                            state.bondedHosts.forEach { host ->
                                val isCurrent = state.btStatus == LinkStatus.CONNECTED &&
                                    state.btConnectedDeviceName == host.name
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(VibeRadius.Control))
                                        .background(VibeColors.ElevatedL2)
                                        .clickable {
                                            if (isCurrent) onDisconnectBt() else onConnectBtHost(host)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(text = host.name, style = VibeTypography.CardTitle)
                                        Text(text = host.address, style = VibeTypography.MonoBadge)
                                    }
                                    Text(
                                        text = if (isCurrent) "断开" else "连接",
                                        style = VibeTypography.MicroLabel.copy(
                                            color = if (isCurrent) VibeColors.SemanticNegative else VibeColors.Accent
                                        )
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionLabel("局域网桌面服务")
                        Text(
                            text = if (state.isScanningLan) "扫描中..." else "扫描局域网电脑",
                            style = VibeTypography.MicroLabel.copy(
                                color = if (state.isScanningLan) VibeColors.TextTertiary else VibeColors.Accent
                            ),
                            modifier = Modifier.clickable(enabled = !state.isScanningLan, onClick = onScanLanHosts)
                        )
                    }

                    if (state.discoveredHosts.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                            state.discoveredHosts.forEach { host ->
                                val isCurrent = state.lanStatus == LinkStatus.CONNECTED &&
                                    state.lanHost == host.ip && state.lanPort == host.port
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(VibeRadius.Control))
                                        .background(if (isCurrent) VibeColors.AccentSurface else VibeColors.ElevatedL2)
                                        .border(
                                            1.dp,
                                            if (isCurrent) VibeColors.Accent else VibeColors.Hairline,
                                            RoundedCornerShape(VibeRadius.Control)
                                        )
                                        .clickable {
                                            hostInput = host.ip
                                            portInput = host.port.toString()
                                            if (!host.authRequired || tokenInput.isNotBlank()) {
                                                onConnectLan(host.ip, host.port, tokenInput)
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (host.authRequired) "${host.name} · 需密码" else host.name,
                                            style = VibeTypography.CardTitle
                                        )
                                        Text(
                                            text = "${host.ip}:${host.port} · ${host.asrEngine}",
                                            style = VibeTypography.MonoBadge
                                        )
                                    }
                                    Text(
                                        text = if (isCurrent) "已连" else "点选连接",
                                        style = VibeTypography.MicroLabel.copy(
                                            color = if (isCurrent) VibeColors.SemanticPositive else VibeColors.Accent
                                        )
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                    ) {
                        DarkInputField(
                            value = hostInput,
                            onValueChange = { hostInput = it },
                            placeholder = "192.168.1.100",
                            modifier = Modifier.weight(0.68f)
                        )
                        DarkInputField(
                            value = portInput,
                            onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                            placeholder = "8765",
                            modifier = Modifier.weight(0.32f)
                        )
                    }

                    DarkInputField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        placeholder = "连接密码（可选，电脑端未设则留空）",
                        modifier = Modifier.fillMaxWidth()
                    )

                    val connected = state.lanStatus == LinkStatus.CONNECTED
                    ActionPillButton(
                        text = if (connected) "断开局域网连接" else "连接桌面端",
                        accent = !connected,
                        onClick = {
                            if (connected) {
                                onDisconnectLan()
                            } else {
                                onConnectLan(hostInput, portInput.toIntOrNull() ?: 8765, tokenInput)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // 2. Custom Action Deck Layout Editor
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionLabel("自定义按键布局")
                    Text(
                        text = "恢复默认",
                        style = VibeTypography.MicroLabel.copy(color = VibeColors.Accent),
                        modifier = Modifier.clickable {
                            editingSlotIndex = null
                            onResetCustomSlots()
                        }
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(VibeRadius.Control))
                        .background(VibeColors.ElevatedL2)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
                ) {
                    // 4 keys vs 6 keys toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                    ) {
                        DeckLayoutSize.entries.forEach { sz ->
                            val active = state.deckLayoutSize == sz
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(VibeRadius.Badge))
                                    .background(if (active) VibeColors.AccentSurface else VibeColors.SurfaceL1)
                                    .border(
                                        1.dp,
                                        if (active) VibeColors.Accent else Color.Transparent,
                                        RoundedCornerShape(VibeRadius.Badge)
                                    )
                                    .clickable {
                                        editingSlotIndex = null
                                        onDeckLayoutSizeChange(sz)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = sz.label,
                                    style = VibeTypography.MicroLabel.copy(
                                        color = if (active) VibeColors.TextPrimary else VibeColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }

                    Text(
                        text = "点击任意键位，在下方选择要绑定的功能",
                        style = VibeTypography.MicroLabel
                    )

                    // Visual Slot Selector Grid
                    val visibleSlots = state.activeSlots
                    val slotRows = visibleSlots.indices.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                        slotRows.forEach { rowIndices ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                            ) {
                                rowIndices.forEach { idx ->
                                    val act = visibleSlots[idx]
                                    val selected = editingSlotIndex == idx
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(VibeRadius.Badge))
                                            .background(if (selected) VibeColors.AccentSurface else VibeColors.SurfaceL1)
                                            .border(
                                                1.dp,
                                                if (selected) VibeColors.Accent else VibeColors.Hairline,
                                                RoundedCornerShape(VibeRadius.Badge)
                                            )
                                            .clickable {
                                                editingSlotIndex = if (selected) null else idx
                                            }
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${idx + 1}. ${act.label}",
                                            style = VibeTypography.Body.copy(color = VibeColors.TextPrimary),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = act.displayHint(state.idePreset),
                                            style = VibeTypography.MonoBadge,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Action Catalog Picker when a slot is selected
                    val targetIdx = editingSlotIndex
                    if (targetIdx != null && targetIdx < visibleSlots.size) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(VibeRadius.Badge))
                                .background(VibeColors.SurfaceL1)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                        ) {
                            Text(
                                text = "为键位 ${targetIdx + 1} 选择功能",
                                style = VibeTypography.MicroLabel.copy(color = VibeColors.TextPrimary)
                            )
                            val catalogRows = VibeAction.CUSTOMIZABLE_CATALOG.chunked(2)
                            catalogRows.forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                                ) {
                                    rowItems.forEach { candidate ->
                                        val isBound = visibleSlots[targetIdx] == candidate
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(VibeRadius.Badge))
                                                .background(if (isBound) VibeColors.AccentSurface else VibeColors.ElevatedL2)
                                                .border(
                                                    1.dp,
                                                    if (isBound) VibeColors.Accent else Color.Transparent,
                                                    RoundedCornerShape(VibeRadius.Badge)
                                                )
                                                .clickable {
                                                    onCustomSlotChange(targetIdx, candidate)
                                                    editingSlotIndex = null
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = candidate.label,
                                                style = VibeTypography.MicroLabel.copy(
                                                    color = if (isBound) VibeColors.TextPrimary else VibeColors.TextSecondary
                                                ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = candidate.displayHint(state.idePreset),
                                                style = VibeTypography.MonoBadge,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    if (rowItems.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                // 2.4 Extension Pages & Smart Reverse Link Toggles
                SectionLabel("扩展页与反向联动")
                Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                    ToggleRow(
                        title = "显示 Prompt 宏页面",
                        subtitle = "关闭时主界面仅保留简洁单页自定义键",
                        checked = state.showPromptPage,
                        onCheckedChange = onShowPromptPageChange
                    )
                    ToggleRow(
                        title = "显示终端与 Git 页面",
                        subtitle = "按需开启命令行快捷键专页",
                        checked = state.showTerminalPage,
                        onCheckedChange = onShowTerminalPageChange
                    )
                    ToggleRow(
                        title = "窗口感知自动适配",
                        subtitle = "局域网下跟随电脑前台窗口自动切换预设与页面",
                        checked = state.windowAwareEnabled,
                        onCheckedChange = onWindowAwareChange
                    )
                    ToggleRow(
                        title = "Agent 完工震动提醒",
                        subtitle = "自动转发 Windows 通知中心（键鼠空闲触发）与 8766 接口",
                        checked = state.agentAlertEnabled,
                        onCheckedChange = onAgentAlertChange
                    )
                }

                // 2.5 Custom Prompt Macros Editor (visible only when Prompt page is enabled)
                if (state.showPromptPage) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionLabel("自定义 Prompt 短语宏（第 2 页）")
                    Text(
                        text = "恢复默认",
                        style = VibeTypography.MicroLabel.copy(color = VibeColors.Accent),
                        modifier = Modifier.clickable {
                            editingMacroIndex = null
                            onResetPromptMacros()
                        }
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(VibeRadius.Control))
                        .background(VibeColors.ElevatedL2)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
                ) {
                    Text(
                        text = "点击任意短语槽位自定义标题、内容与是否自动回车",
                        style = VibeTypography.MicroLabel
                    )
                    val macroRows = state.promptMacros.indices.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                        macroRows.forEach { rowIndices ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                            ) {
                                rowIndices.forEach { idx ->
                                    val macro = state.promptMacros[idx]
                                    val selected = editingMacroIndex == idx
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(VibeRadius.Badge))
                                            .background(if (selected) VibeColors.AccentSurface else VibeColors.SurfaceL1)
                                            .border(
                                                1.dp,
                                                if (selected) VibeColors.Accent else VibeColors.Hairline,
                                                RoundedCornerShape(VibeRadius.Badge)
                                            )
                                            .clickable {
                                                if (selected) {
                                                    editingMacroIndex = null
                                                } else {
                                                    editingMacroIndex = idx
                                                    macroTitleDraft = macro.title
                                                    macroContentDraft = macro.content
                                                    macroAutoEnterDraft = macro.autoEnter
                                                }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "${idx + 1}. ${macro.title}",
                                            style = VibeTypography.Body.copy(color = VibeColors.TextPrimary),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = macro.content,
                                            style = VibeTypography.MicroLabel,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val activeMacroIdx = editingMacroIndex
                    if (activeMacroIdx != null && activeMacroIdx in state.promptMacros.indices) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(VibeRadius.Badge))
                                .background(VibeColors.SurfaceL1)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                        ) {
                            Text(
                                text = "编辑短语 ${activeMacroIdx + 1}",
                                style = VibeTypography.MicroLabel.copy(color = VibeColors.TextPrimary)
                            )
                            DarkInputField(
                                value = macroTitleDraft,
                                onValueChange = { macroTitleDraft = it },
                                placeholder = "短语按钮标题（建议 2-6 字）",
                                modifier = Modifier.fillMaxWidth()
                            )
                            DarkInputField(
                                value = macroContentDraft,
                                onValueChange = { macroContentDraft = it },
                                placeholder = "点击后粘贴到电脑的完整 Prompt 内容",
                                singleLine = false,
                                modifier = Modifier.fillMaxWidth().height(80.dp)
                            )
                            ToggleRow(
                                title = "粘贴后自动回车发送",
                                subtitle = "关闭时仅粘贴进输入框便于补充上下文",
                                checked = macroAutoEnterDraft,
                                onCheckedChange = { macroAutoEnterDraft = it }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                            ) {
                                ActionPillButton(
                                    text = "取消",
                                    accent = false,
                                    onClick = { editingMacroIndex = null },
                                    modifier = Modifier.weight(1f)
                                )
                                ActionPillButton(
                                    text = "保存短语",
                                    accent = true,
                                    onClick = {
                                        if (macroContentDraft.isNotBlank()) {
                                            onPromptMacroChange(
                                                activeMacroIdx,
                                                PromptMacro(macroTitleDraft, macroContentDraft, macroAutoEnterDraft)
                                            )
                                            editingMacroIndex = null
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                }

                // 3. Voice Engine Selector
                SectionLabel("语音识别引擎")
                Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                    VoiceEngineMode.entries.forEach { engine ->
                        val active = state.voiceEngine == engine
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(VibeRadius.Control))
                                .background(if (active) VibeColors.AccentSurface else VibeColors.ElevatedL2)
                                .border(
                                    1.dp,
                                    if (active) VibeColors.Accent else Color.Transparent,
                                    RoundedCornerShape(VibeRadius.Control)
                                )
                                .clickable { onVoiceEngineChange(engine) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(text = engine.label, style = VibeTypography.CardTitle)
                                Text(text = engine.desc, style = VibeTypography.MicroLabel)
                            }
                            if (engine == VoiceEngineMode.PC_LOCAL && state.lanStatus == LinkStatus.CONNECTED) {
                                Text(
                                    text = if (state.pcAsrReady) "桌面已就绪" else "桌面加载中",
                                    style = VibeTypography.MonoBadge.copy(
                                        color = if (state.pcAsrReady) VibeColors.SemanticPositive else VibeColors.SemanticWarning
                                    )
                                )
                            }
                        }
                    }
                }

                if (state.voiceEngine == VoiceEngineMode.PC_LOCAL && state.mode == ConnectionMode.LAN_WS) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionLabel("电脑端推理后端")
                        if (state.pcAsrStatusText.isNotBlank()) {
                            Text(
                                text = state.pcAsrStatusText,
                                style = VibeTypography.MonoBadge.copy(
                                    color = if (state.pcAsrReady) VibeColors.SemanticPositive else VibeColors.SemanticWarning
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                    ) {
                        PcAsrEngine.entries.forEach { backend ->
                            val active = state.pcAsrEngine == backend
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(VibeRadius.Control))
                                    .background(if (active) VibeColors.AccentSurface else VibeColors.ElevatedL2)
                                    .border(
                                        1.dp,
                                        if (active) VibeColors.Accent else Color.Transparent,
                                        RoundedCornerShape(VibeRadius.Control)
                                    )
                                    .clickable { onPcAsrEngineChange(backend) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = backend.label,
                                    style = VibeTypography.Body.copy(
                                        color = if (active) VibeColors.TextPrimary else VibeColors.TextSecondary
                                    ),
                                    maxLines = 1
                                )
                                Text(
                                    text = if (backend == PcAsrEngine.WHISPER_GPU && state.lanStatus == LinkStatus.CONNECTED && !state.pcWhisperAvailable) {
                                        "需运行 install-whisper-gpu.bat"
                                    } else {
                                        backend.desc
                                    },
                                    style = VibeTypography.MicroLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (state.voiceEngine == VoiceEngineMode.PC_HOTKEY) {
                    SectionLabel("电脑热键目标")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                    ) {
                        HotkeyTarget.entries.forEach { target ->
                            val active = state.hotkeyTarget == target
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(VibeRadius.Control))
                                    .background(if (active) VibeColors.AccentSurface else VibeColors.ElevatedL2)
                                    .border(
                                        1.dp,
                                        if (active) VibeColors.Accent else Color.Transparent,
                                        RoundedCornerShape(VibeRadius.Control)
                                    )
                                    .clickable { onHotkeyTargetChange(target) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = target.label,
                                    style = VibeTypography.MicroLabel.copy(
                                        color = if (active) VibeColors.TextPrimary else VibeColors.TextSecondary
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // 4. On-Device SenseVoice Model Download Manager
                SectionLabel("手机端离线 SenseVoice 模型")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(VibeRadius.Control))
                        .background(VibeColors.ElevatedL2)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "SenseVoice int8（中英混说）", style = VibeTypography.CardTitle)
                        Text(
                            text = state.modelStatusText,
                            style = VibeTypography.MonoBadge.copy(
                                color = when (state.modelState) {
                                    ModelDownloadState.READY -> VibeColors.SemanticPositive
                                    ModelDownloadState.ERROR -> VibeColors.SemanticNegative
                                    else -> VibeColors.TextSecondary
                                }
                            )
                        )
                    }

                    if (state.modelState == ModelDownloadState.DOWNLOADING || state.modelState == ModelDownloadState.LOADING) {
                        LinearProgressIndicator(
                            progress = { state.modelProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = VibeColors.Accent,
                            trackColor = VibeColors.SurfaceL1
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                    ) {
                        ModelMirror.entries.forEach { mirror ->
                            val active = state.modelMirror == mirror
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(VibeRadius.Badge))
                                    .background(if (active) VibeColors.AccentSurface else VibeColors.SurfaceL1)
                                    .border(
                                        1.dp,
                                        if (active) VibeColors.Accent else Color.Transparent,
                                        RoundedCornerShape(VibeRadius.Badge)
                                    )
                                    .clickable { onModelMirrorChange(mirror) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mirror.label,
                                    style = VibeTypography.MicroLabel.copy(
                                        color = if (active) VibeColors.TextPrimary else VibeColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }

                    when (state.modelState) {
                        ModelDownloadState.DOWNLOADING -> ActionPillButton(
                            text = "取消下载",
                            accent = false,
                            onClick = onCancelDownload,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ModelDownloadState.READY -> ActionPillButton(
                            text = "删除本地模型释放空间",
                            accent = false,
                            onClick = onDeleteModel,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ModelDownloadState.LOADING -> ActionPillButton(
                            text = "模型加载中",
                            accent = false,
                            onClick = {},
                            modifier = Modifier.fillMaxWidth()
                        )
                        ModelDownloadState.NOT_DOWNLOADED, ModelDownloadState.ERROR -> ActionPillButton(
                            text = "下载端侧 SenseVoice 模型",
                            accent = true,
                            onClick = onDownloadModel,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 5. IDE / Client Shortcut Preset
                SectionLabel("目标客户端快捷键预设")
                val presetRows = IdePreset.entries.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                    presetRows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                        ) {
                            row.forEach { preset ->
                                val active = state.idePreset == preset
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(VibeRadius.Control))
                                        .background(if (active) VibeColors.AccentSurface else VibeColors.ElevatedL2)
                                        .border(
                                            1.dp,
                                            if (active) VibeColors.Accent else Color.Transparent,
                                            RoundedCornerShape(VibeRadius.Control)
                                        )
                                        .clickable { onIdePresetChange(preset) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = VibeTypography.Body.copy(
                                            color = if (active) VibeColors.TextPrimary else VibeColors.TextSecondary
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // 6. Options
                SectionLabel("盲操与输入行为")
                Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                    ToggleRow(
                        title = "实体音量键盲操",
                        subtitle = "按住音量下键说话，单按音量上键发送",
                        checked = state.volumeKeyHijack,
                        onCheckedChange = onVolumeHijackChange
                    )
                    ToggleRow(
                        title = "语音上屏后自动回车",
                        subtitle = "关闭时仅输入文本，审阅后再确认发送",
                        checked = state.autoEnterAfterVoice,
                        onCheckedChange = onAutoEnterChange
                    )
                    if (state.mode == ConnectionMode.BLUETOOTH_HID) {
                        ToggleRow(
                            title = "蓝牙中文 Alt-GBK 键入（实验性）",
                            subtitle = "无伴侣电脑尝试通过 Alt+小键盘输汉字，Electron 窗口可能忽略",
                            checked = state.hidExperimentalGbk,
                            onCheckedChange = onHidGbkChange
                        )
                    }
                    ToggleRow(
                        title = "前台保持屏幕常亮",
                        subtitle = "纯黑 OLED 桌面副屏模式",
                        checked = state.keepScreenOn,
                        onCheckedChange = onKeepScreenOnChange
                    )
                }

                if (state.lastCrashLog.isNotBlank()) {
                    SectionLabel("最近异常诊断日志")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(VibeRadius.Control))
                            .background(VibeColors.ElevatedL2)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                    ) {
                        Text(
                            text = state.lastCrashLog.lines().take(5).joinToString("\n"),
                            style = VibeTypography.MonoBadge,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(VibeRadius.Badge))
                                    .background(VibeColors.SurfaceL1)
                                    .clickable { clipboard.setText(AnnotatedString(state.lastCrashLog)) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(text = "复制完整日志", style = VibeTypography.MicroLabel.copy(color = VibeColors.TextPrimary))
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(VibeRadius.Badge))
                                    .background(VibeColors.SurfaceL1)
                                    .clickable(onClick = onClearCrashLog)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(text = "清空", style = VibeTypography.MicroLabel)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPillButton(
    text: String,
    accent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(VibeRadius.Control))
            .background(if (accent) VibeColors.Accent else VibeColors.SurfaceL1)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = VibeTypography.Body.copy(color = VibeColors.TextPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text = text, style = VibeTypography.MicroLabel)
}

@Composable
private fun DarkInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(VibeRadius.Control))
            .background(VibeColors.ElevatedL2)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
    ) {
        if (value.isEmpty()) {
            Text(text = placeholder, style = VibeTypography.Body.copy(color = VibeColors.TextTertiary))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = VibeTypography.TabularMetric.copy(color = VibeColors.TextPrimary),
            cursorBrush = SolidColor(VibeColors.Accent),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(VibeRadius.Control))
            .background(VibeColors.ElevatedL2)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, style = VibeTypography.CardTitle)
            Text(text = subtitle, style = VibeTypography.MicroLabel)
        }
        Spacer(modifier = Modifier.size(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = VibeColors.TextPrimary,
                checkedTrackColor = VibeColors.Accent,
                uncheckedThumbColor = VibeColors.TextSecondary,
                uncheckedTrackColor = VibeColors.SurfaceL1,
                uncheckedBorderColor = VibeColors.Hairline
            )
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryBottomSheet(
    items: List<VoiceHistoryItem>,
    onDismiss: () -> Unit,
    onResend: (VoiceHistoryItem, Boolean) -> Unit,
    onClearAll: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VibeColors.SurfaceL1,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .navigationBarsPadding()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(VibeColors.HandleGray)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = VibeSpacing.Outer, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                ) {
                    Text(text = "语音转写历史", style = VibeTypography.BrandTitle)
                    Text(text = "${items.size} / 20", style = VibeTypography.MonoBadge)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                ) {
                    if (items.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(VibeRadius.Badge))
                                .background(VibeColors.ElevatedL2)
                                .clickable(onClick = onClearAll)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = "清空", style = VibeTypography.MicroLabel)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(VibeRadius.Control))
                            .background(VibeColors.ElevatedL2)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = VibeIcons.Close,
                            contentDescription = "关闭历史",
                            tint = VibeColors.TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(VibeColors.Hairline)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = VibeSpacing.Outer, vertical = VibeSpacing.Section),
                verticalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
            ) {
                if (items.isEmpty()) {
                    Text(
                        text = "暂无转写记录，使用本地或电脑引擎语音输入后将自动保存最近 20 条",
                        style = VibeTypography.Body
                    )
                } else {
                    items.forEach { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(VibeRadius.Control))
                                .background(VibeColors.ElevatedL2)
                                .clickable { onResend(item, false) }
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = item.source, style = VibeTypography.MicroLabel)
                                Text(
                                    text = if (item.timestampMs > 0L) timeFmt.format(Date(item.timestampMs)) else "--:--:--",
                                    style = VibeTypography.MonoBadge
                                )
                            }
                            Text(
                                text = item.text,
                                style = VibeTypography.Body.copy(color = VibeColors.TextPrimary),
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(VibeRadius.Badge))
                                        .background(VibeColors.SurfaceL1)
                                        .clickable { onResend(item, false) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(text = "粘贴上屏", style = VibeTypography.MicroLabel.copy(color = VibeColors.TextPrimary))
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(VibeRadius.Badge))
                                        .background(VibeColors.AccentSurface)
                                        .clickable { onResend(item, true) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(text = "粘贴并回车", style = VibeTypography.MicroLabel.copy(color = VibeColors.Accent))
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(VibeRadius.Badge))
                                        .background(VibeColors.SurfaceL1)
                                        .clickable { clipboard.setText(AnnotatedString(item.text)) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(text = "复制", style = VibeTypography.MicroLabel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageTransferBottomSheet(
    state: VibeUiState,
    onDismiss: () -> Unit,
    onCapturePhoto: () -> Unit,
    onPickGallery: () -> Unit,
    onImageAutoEnterChange: (Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lanConnected = state.mode == ConnectionMode.LAN_WS && state.lanStatus == LinkStatus.CONNECTED

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VibeColors.SurfaceL1,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = VibeSpacing.Outer, vertical = VibeSpacing.Section),
            verticalArrangement = Arrangement.spacedBy(VibeSpacing.Section)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(VibeColors.HandleGray)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(text = "图片直贴电脑输入框", style = VibeTypography.BrandTitle)
                    Text(
                        text = if (lanConnected) {
                            "压缩后写入电脑剪贴板并自动 Ctrl+V"
                        } else {
                            "请先在局域网模式连接桌面服务"
                        },
                        style = VibeTypography.MicroLabel
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(VibeRadius.Control))
                        .background(VibeColors.ElevatedL2)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = VibeIcons.Close,
                        contentDescription = "关闭",
                        tint = VibeColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(104.dp)
                        .clip(RoundedCornerShape(VibeRadius.Key))
                        .background(if (lanConnected) VibeColors.AccentSurface else VibeColors.ElevatedL2)
                        .border(
                            1.dp,
                            if (lanConnected) VibeColors.Accent else VibeColors.Hairline,
                            RoundedCornerShape(VibeRadius.Key)
                        )
                        .clickable(enabled = lanConnected, onClick = onCapturePhoto)
                        .padding(VibeSpacing.Section),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = VibeIcons.Camera,
                        contentDescription = "拍照直贴",
                        tint = if (lanConnected) VibeColors.Accent else VibeColors.IconMuted,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(text = "拍照直贴", style = VibeTypography.CardTitle)
                        Text(text = "草稿纸或屏幕报错", style = VibeTypography.MicroLabel)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(104.dp)
                        .clip(RoundedCornerShape(VibeRadius.Key))
                        .background(VibeColors.ElevatedL2)
                        .border(1.dp, VibeColors.Hairline, RoundedCornerShape(VibeRadius.Key))
                        .clickable(enabled = lanConnected, onClick = onPickGallery)
                        .padding(VibeSpacing.Section),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = VibeIcons.Photo,
                        contentDescription = "相册选图",
                        tint = if (lanConnected) VibeColors.TextPrimary else VibeColors.IconMuted,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(text = "相册选图", style = VibeTypography.CardTitle)
                        Text(text = "手机截屏或已有照片", style = VibeTypography.MicroLabel)
                    }
                }
            }

            ToggleRow(
                title = "图片粘贴后自动回车",
                subtitle = "默认关闭，方便粘贴图片后再用语音补充提问",
                checked = state.imageAutoEnter,
                onCheckedChange = onImageAutoEnterChange
            )
        }
    }
}
