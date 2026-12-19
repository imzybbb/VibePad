package com.vibepad.controller.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibepad.controller.model.ActionDotKind
import com.vibepad.controller.model.ConnectionMode
import com.vibepad.controller.model.AgentAlert
import com.vibepad.controller.model.DeckLayoutSize
import com.vibepad.controller.model.DeckPage
import com.vibepad.controller.model.IdePreset
import com.vibepad.controller.model.LinkStatus
import com.vibepad.controller.model.PcAsrEngine
import com.vibepad.controller.model.PromptMacro
import com.vibepad.controller.model.PttGestureBranch
import com.vibepad.controller.model.TerminalAction
import com.vibepad.controller.model.VibeAction
import com.vibepad.controller.model.VibeUiState
import com.vibepad.controller.model.VoiceEngineMode
import com.vibepad.controller.ui.icons.VibeIcons
import com.vibepad.controller.ui.theme.VibeColors
import com.vibepad.controller.ui.theme.VibeRadius
import com.vibepad.controller.ui.theme.VibeSpacing
import com.vibepad.controller.ui.theme.VibeTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private enum class DragAxis { NONE, HORIZONTAL, VERTICAL }

@Composable
fun VibePadScreen(
    state: VibeUiState,
    onModeChange: (ConnectionMode) -> Unit,
    onActionTrigger: (VibeAction, Boolean) -> Unit,
    onPromptMacroTrigger: (PromptMacro) -> Unit,
    onTerminalActionTrigger: (TerminalAction) -> Unit,
    onPttDown: () -> Unit,
    onPttUp: (PttGestureBranch) -> Unit,
    onPttBranchShift: () -> Unit,
    onScrollStep: (Int) -> Unit,
    onCursorStep: (Int) -> Unit,
    onDismissAlert: () -> Unit,
    onOpenImageTransfer: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VibeColors.CanvasL0)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = VibeSpacing.Outer, vertical = VibeSpacing.Section),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
    ) {
        TopHeaderBar(
            mode = state.mode,
            hasHistory = state.voiceHistory.isNotEmpty(),
            isSendingImage = state.isSendingImage,
            onModeChange = onModeChange,
            onOpenImageTransfer = onOpenImageTransfer,
            onOpenHistory = onOpenHistory,
            onOpenSettings = onOpenSettings
        )

        state.activeAlert?.let { alert ->
            AgentAlertBanner(alert = alert, onDismiss = onDismissAlert)
        }

        StatusDeckCard(
            state = state,
            onClick = onOpenSettings
        )

        MultiPageDeckPager(
            state = state,
            onActionTrigger = onActionTrigger,
            onPromptMacroTrigger = onPromptMacroTrigger,
            onTerminalActionTrigger = onTerminalActionTrigger
        )

        TouchControlStrip(
            telemetry = state.touchStripTelemetry,
            onScrollStep = onScrollStep,
            onCursorStep = onCursorStep
        )

        PrimaryThumbDeck(
            state = state,
            onPttDown = onPttDown,
            onPttUp = onPttUp,
            onPttBranchShift = onPttBranchShift,
            onSendTrigger = { onActionTrigger(VibeAction.ENTER, false) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
private fun TopHeaderBar(
    mode: ConnectionMode,
    hasHistory: Boolean,
    isSendingImage: Boolean,
    onModeChange: (ConnectionMode) -> Unit,
    onOpenImageTransfer: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(VibeColors.SurfaceL1)
                    .border(1.dp, VibeColors.Hairline, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(VibeColors.Accent)
                )
            }
            Text(text = "VibePad", style = VibeTypography.BrandTitle)
        }

        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(CircleShape)
                .background(VibeColors.SurfaceL1)
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ConnectionMode.entries.forEach { item ->
                val active = item == mode
                val bg by animateColorAsState(
                    targetValue = if (active) VibeColors.ElevatedL2 else Color.Transparent,
                    animationSpec = tween(160),
                    label = "modeBg"
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(bg)
                        .clickable { onModeChange(item) }
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.label,
                        style = VibeTypography.MicroLabel.copy(
                            color = if (active) VibeColors.TextPrimary else VibeColors.TextTertiary
                        )
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (mode == ConnectionMode.LAN_WS) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(VibeRadius.Control))
                        .background(if (isSendingImage) VibeColors.AccentSurface else VibeColors.SurfaceL1)
                        .clickable(onClick = onOpenImageTransfer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = VibeIcons.Camera,
                        contentDescription = "传图直贴",
                        tint = if (isSendingImage) VibeColors.Accent else VibeColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(VibeRadius.Control))
                    .background(VibeColors.SurfaceL1)
                    .clickable(onClick = onOpenHistory),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = VibeIcons.Clock,
                    contentDescription = "语音历史",
                    tint = if (hasHistory) VibeColors.TextPrimary else VibeColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(VibeRadius.Control))
                    .background(VibeColors.SurfaceL1)
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = VibeIcons.Sliders,
                    contentDescription = "连接与配置",
                    tint = VibeColors.TextSecondary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun AgentAlertBanner(
    alert: AgentAlert,
    onDismiss: () -> Unit
) {
    val accentColor = if (alert.level == "attention") VibeColors.SemanticWarning else VibeColors.Accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(VibeRadius.Key))
            .background(VibeColors.SurfaceL1)
            .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(VibeRadius.Key))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = VibeIcons.Bell,
                contentDescription = "Agent 提醒",
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = alert.title,
                    style = VibeTypography.CardTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (alert.body.isNotBlank()) {
                    Text(
                        text = alert.body,
                        style = VibeTypography.MicroLabel.copy(color = VibeColors.TextSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "知道了",
            style = VibeTypography.MicroLabel.copy(color = accentColor)
        )
    }
}

@Composable
private fun StatusDeckCard(
    state: VibeUiState,
    onClick: () -> Unit
) {
    val dotColor = when (state.activeLinkStatus) {
        LinkStatus.CONNECTED -> VibeColors.SemanticPositive
        LinkStatus.CONNECTING -> VibeColors.SemanticWarning
        LinkStatus.DISCONNECTED -> VibeColors.TextTertiary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(VibeRadius.Card))
            .background(VibeColors.SurfaceL1)
            .clickable(onClick = onClick)
            .padding(horizontal = VibeSpacing.Section, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = state.activeTargetLabel,
                    style = VibeTypography.CardTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(VibeSpacing.Tight))

            val telemetry = when {
                state.mode == ConnectionMode.LAN_WS && state.pcActiveApp.isNotBlank() && state.lanLatencyMs != null ->
                    "${state.pcActiveApp} · ${state.lanLatencyMs} ms"
                state.mode == ConnectionMode.LAN_WS && state.pcActiveApp.isNotBlank() ->
                    state.pcActiveApp
                state.mode == ConnectionMode.LAN_WS && state.lanLatencyMs != null ->
                    "${state.lanLatencyMs} ms"
                else ->
                    "${state.actionCount} 次指令"
            }
            Text(text = telemetry, style = VibeTypography.TabularMetric)
        }

        val subline = when {
            state.transcriptPreview.isNotBlank() -> state.transcriptPreview
            state.statusNotice.isNotBlank() -> state.statusNotice
            state.volumeKeyHijack -> if (state.visibleDeckPages.size > 1) "音量下键说话 · 上键发送 · 按键区可左右翻页" else "实体音量键已接管：下键按住说话 · 上键发送"
            else -> "点击此处配置连接、语音引擎、自定义按键与短语宏"
        }
        Text(
            text = subline,
            style = VibeTypography.Body.copy(
                color = if (state.transcriptPreview.isNotBlank()) VibeColors.TextPrimary else VibeColors.TextTertiary
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MultiPageDeckPager(
    state: VibeUiState,
    onActionTrigger: (VibeAction, Boolean) -> Unit,
    onPromptMacroTrigger: (PromptMacro) -> Unit,
    onTerminalActionTrigger: (TerminalAction) -> Unit
) {
    val pages = state.visibleDeckPages
    if (pages.size <= 1) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(206.dp)
        ) {
            CustomActionGrid(
                slots = state.activeSlots,
                preset = state.idePreset,
                compact = state.deckLayoutSize == DeckLayoutSize.SIX,
                onActionTrigger = onActionTrigger
            )
        }
        return
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pages.size })
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.requestedDeckPageSeq, pages) {
        val target = state.requestedDeckPage ?: return@LaunchedEffect
        val idx = pages.indexOf(target)
        if (idx >= 0 && idx != pagerState.currentPage) {
            pagerState.animateScrollToPage(idx)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(206.dp),
            pageSpacing = VibeSpacing.Compact
        ) { pageIdx ->
            when (pages.getOrElse(pageIdx) { DeckPage.CUSTOM }) {
                DeckPage.CUSTOM -> CustomActionGrid(
                    slots = state.activeSlots,
                    preset = state.idePreset,
                    compact = state.deckLayoutSize == DeckLayoutSize.SIX,
                    onActionTrigger = onActionTrigger
                )
                DeckPage.PROMPT -> PromptMacroGrid(
                    macros = state.promptMacros,
                    onTrigger = onPromptMacroTrigger
                )
                DeckPage.TERMINAL -> TerminalActionGrid(
                    onTrigger = onTerminalActionTrigger
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            pages.forEachIndexed { idx, page ->
                val active = pagerState.currentPage == idx
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (active) 6.dp else 4.dp)
                            .clip(CircleShape)
                            .background(if (active) VibeColors.Accent else VibeColors.HandleGray)
                    )
                    Text(
                        text = page.label,
                        style = VibeTypography.MicroLabel.copy(
                            color = if (active) VibeColors.TextPrimary else VibeColors.TextTertiary
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomActionGrid(
    slots: List<VibeAction>,
    preset: IdePreset,
    compact: Boolean,
    onActionTrigger: (VibeAction, Boolean) -> Unit
) {
    val tileHeight: Dp = if (compact) 62.dp else 96.dp
    val rowGap: Dp = if (compact) VibeSpacing.Tight else VibeSpacing.Compact
    val rows = slots.chunked(2)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(rowGap)
    ) {
        rows.forEachIndexed { rowIdx, pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
            ) {
                pair.forEachIndexed { colIdx, action ->
                    ActionKeyTile(
                        slotKey = "${rowIdx}_${colIdx}_${action.id}",
                        action = action,
                        preset = preset,
                        tileHeight = tileHeight,
                        compact = compact,
                        onTrigger = { isRepeat -> onActionTrigger(action, isRepeat) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PromptMacroGrid(
    macros: List<PromptMacro>,
    onTrigger: (PromptMacro) -> Unit
) {
    val rows = macros.take(6).chunked(2)
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
    ) {
        rows.forEachIndexed { rIdx, pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
            ) {
                pair.forEachIndexed { cIdx, macro ->
                    PromptMacroTile(
                        key = "macro_${rIdx}_${cIdx}_${macro.title}",
                        macro = macro,
                        onClick = { onTrigger(macro) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PromptMacroTile(
    key: String,
    macro: PromptMacro,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val latestClick by rememberUpdatedState(onClick)
    val bg by animateColorAsState(
        targetValue = if (pressed) VibeColors.ElevatedL2 else VibeColors.SurfaceL1,
        animationSpec = tween(80),
        label = "macroBg"
    )

    Column(
        modifier = modifier
            .height(62.dp)
            .clip(RoundedCornerShape(VibeRadius.Key))
            .background(bg)
            .pointerInput(key) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        val released = tryAwaitRelease()
                        pressed = false
                        if (released) latestClick()
                    }
                )
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = macro.title,
                style = VibeTypography.CardTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (macro.autoEnter) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(VibeColors.Accent)
                )
            }
        }
        Text(
            text = macro.content,
            style = VibeTypography.MicroLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TerminalActionGrid(
    onTrigger: (TerminalAction) -> Unit
) {
    val rows = TerminalAction.entries.chunked(2)
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
    ) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
            ) {
                pair.forEach { action ->
                    TerminalTile(
                        action = action,
                        icon = when (action) {
                            TerminalAction.CTRL_C -> VibeIcons.StopSquare
                            TerminalAction.RERUN_LAST -> VibeIcons.RotateCcw
                            TerminalAction.GIT_STATUS, TerminalAction.GIT_DIFF -> VibeIcons.GitBranch
                            TerminalAction.CLEAR -> VibeIcons.Trash
                            TerminalAction.TAB_COMPLETE -> VibeIcons.Terminal
                        },
                        onClick = { onTrigger(action) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun TerminalTile(
    action: TerminalAction,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val latestClick by rememberUpdatedState(onClick)
    val bg by animateColorAsState(
        targetValue = if (pressed) VibeColors.ElevatedL2 else VibeColors.SurfaceL1,
        animationSpec = tween(80),
        label = "termBg"
    )

    Column(
        modifier = modifier
            .height(62.dp)
            .clip(RoundedCornerShape(VibeRadius.Key))
            .background(bg)
            .pointerInput(action.id) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        val released = tryAwaitRelease()
                        pressed = false
                        if (released) latestClick()
                    }
                )
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = action.label,
                tint = if (pressed) VibeColors.TextPrimary else VibeColors.IconMuted,
                modifier = Modifier.size(16.dp)
            )
            if (action == TerminalAction.CTRL_C) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(VibeColors.SemanticNegative.copy(alpha = 0.85f))
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = action.label,
                style = VibeTypography.CardTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = action.hint,
                style = VibeTypography.MonoBadge,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ActionKeyTile(
    slotKey: String,
    action: VibeAction,
    preset: IdePreset,
    tileHeight: Dp,
    compact: Boolean,
    onTrigger: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var pressed by remember { mutableStateOf(false) }
    val latestTrigger by rememberUpdatedState(onTrigger)
    val latestRepeatable by rememberUpdatedState(action.repeatable)
    val coroutineScope = rememberCoroutineScope()

    val bg by animateColorAsState(
        targetValue = if (pressed) VibeColors.ElevatedL2 else VibeColors.SurfaceL1,
        animationSpec = tween(80),
        label = "keyBg"
    )

    val dotColor = when (action.dotKind) {
        ActionDotKind.POSITIVE -> VibeColors.SemanticPositive
        ActionDotKind.NEGATIVE -> VibeColors.SemanticNegative
        ActionDotKind.NONE -> null
    }

    Column(
        modifier = modifier
            .height(tileHeight)
            .clip(RoundedCornerShape(VibeRadius.Key))
            .background(bg)
            .pointerInput(slotKey) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        if (latestRepeatable) {
                            latestTrigger(false)
                            val repeatJob = coroutineScope.launch {
                                delay(320L)
                                while (isActive) {
                                    latestTrigger(true)
                                    delay(75L)
                                }
                            }
                            try {
                                tryAwaitRelease()
                            } finally {
                                repeatJob.cancel()
                                pressed = false
                            }
                        } else {
                            val released = tryAwaitRelease()
                            pressed = false
                            if (released) latestTrigger(false)
                        }
                    }
                )
            }
            .padding(
                horizontal = if (compact) 14.dp else VibeSpacing.Section,
                vertical = if (compact) 10.dp else 14.dp
            ),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = VibeIcons.forAction(action),
                contentDescription = action.label,
                tint = if (pressed) VibeColors.TextPrimary else VibeColors.IconMuted,
                modifier = Modifier.size(16.dp)
            )
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = 0.85f))
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = action.label,
                style = VibeTypography.CardTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(VibeSpacing.Micro))
            Text(
                text = action.displayHint(preset),
                style = VibeTypography.MonoBadge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TouchControlStrip(
    telemetry: String,
    onScrollStep: (Int) -> Unit,
    onCursorStep: (Int) -> Unit
) {
    var axis by remember { mutableStateOf(DragAxis.NONE) }
    var rawDx by remember { mutableFloatStateOf(0f) }
    var rawDy by remember { mutableFloatStateOf(0f) }
    var accX by remember { mutableFloatStateOf(0f) }
    var accY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }

    val latestScroll by rememberUpdatedState(onScrollStep)
    val latestCursor by rememberUpdatedState(onCursorStep)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(VibeRadius.Card))
            .background(if (isDragging) VibeColors.SurfaceL1Pressed else VibeColors.SurfaceL1)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        isDragging = true
                        axis = DragAxis.NONE
                        rawDx = 0f
                        rawDy = 0f
                        accX = 0f
                        accY = 0f
                    },
                    onDragEnd = {
                        isDragging = false
                        axis = DragAxis.NONE
                    },
                    onDragCancel = {
                        isDragging = false
                        axis = DragAxis.NONE
                    },
                    onDrag = { _, dragAmount ->
                        if (axis == DragAxis.NONE) {
                            rawDx += dragAmount.x
                            rawDy += dragAmount.y
                            if (abs(rawDx) > 14f || abs(rawDy) > 14f) {
                                axis = if (abs(rawDx) >= abs(rawDy)) DragAxis.HORIZONTAL else DragAxis.VERTICAL
                            }
                        }
                        when (axis) {
                            DragAxis.HORIZONTAL -> {
                                accX += dragAmount.x
                                val stepPx = 26f
                                while (accX >= stepPx) {
                                    accX -= stepPx
                                    latestCursor(1)
                                }
                                while (accX <= -stepPx) {
                                    accX += stepPx
                                    latestCursor(-1)
                                }
                            }
                            DragAxis.VERTICAL -> {
                                accY += dragAmount.y
                                val stepPx = 28f
                                while (accY >= stepPx) {
                                    accY -= stepPx
                                    latestScroll(-2)
                                }
                                while (accY <= -stepPx) {
                                    accY += stepPx
                                    latestScroll(2)
                                }
                            }
                            DragAxis.NONE -> Unit
                        }
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 18.dp.toPx()
            val strokeColor = Color.White.copy(alpha = if (isDragging) 0.055f else 0.03f)
            var x = -size.height
            while (x < size.width + size.height) {
                drawLine(
                    color = strokeColor,
                    start = Offset(x, size.height),
                    end = Offset(x + size.height, 0f),
                    strokeWidth = 1.dp.toPx()
                )
                x += step
            }
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = VibeSpacing.Section),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
            ) {
                Icon(
                    imageVector = VibeIcons.Move2D,
                    contentDescription = "光标与滚轮触控区",
                    tint = when {
                        axis == DragAxis.HORIZONTAL -> VibeColors.Accent
                        isDragging -> VibeColors.TextPrimary
                        else -> VibeColors.IconMuted
                    },
                    modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(text = "光标与滚轮区", style = VibeTypography.CardTitle)
                    Text(text = "左右微调文字光标 · 上下滚动页面", style = VibeTypography.MicroLabel)
                }
            }

            Text(
                text = telemetry,
                style = VibeTypography.MonoBadge.copy(
                    color = if (isDragging) VibeColors.TextPrimary else VibeColors.TextTertiary
                )
            )
        }
    }
}

@Composable
private fun PrimaryThumbDeck(
    state: VibeUiState,
    onPttDown: () -> Unit,
    onPttUp: (PttGestureBranch) -> Unit,
    onPttBranchShift: () -> Unit,
    onSendTrigger: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestPttDown by rememberUpdatedState(onPttDown)
    val latestPttUp by rememberUpdatedState(onPttUp)
    val latestShift by rememberUpdatedState(onPttBranchShift)
    val latestSend by rememberUpdatedState(onSendTrigger)

    var sendPressed by remember { mutableStateOf(false) }
    var activeBranch by remember { mutableStateOf(PttGestureBranch.NORMAL) }
    val slideThresholdPx = with(LocalDensity.current) { 54.dp.toPx() }

    val pttTargetBg = when {
        !state.isPttActive -> VibeColors.SurfaceL1
        activeBranch == PttGestureBranch.CANCEL -> Color(0x1FFB7185)
        activeBranch == PttGestureBranch.SEND_ENTER -> Color(0x1F34D399)
        else -> VibeColors.AccentSurface
    }
    val pttTargetBorder = when {
        !state.isPttActive -> VibeColors.Hairline
        activeBranch == PttGestureBranch.CANCEL -> VibeColors.SemanticNegative
        activeBranch == PttGestureBranch.SEND_ENTER -> VibeColors.SemanticPositive
        else -> VibeColors.Accent
    }
    val pttAnimMs = if (state.isPttActive) 50 else 160
    val pttBg by animateColorAsState(targetValue = pttTargetBg, animationSpec = tween(pttAnimMs), label = "pttBg")
    val pttBorder by animateColorAsState(targetValue = pttTargetBorder, animationSpec = tween(pttAnimMs), label = "pttBorder")
    val sendBg by animateColorAsState(
        targetValue = if (sendPressed || (state.isPttActive && activeBranch == PttGestureBranch.SEND_ENTER)) {
            VibeColors.ElevatedL2
        } else {
            VibeColors.SurfaceL1
        },
        animationSpec = tween(if (sendPressed) 50 else 140),
        label = "sendBg"
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Compact)
    ) {
        Column(
            modifier = Modifier
                .weight(0.64f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(VibeRadius.Card))
                .background(pttBg)
                .border(1.dp, pttBorder, RoundedCornerShape(VibeRadius.Card))
                .pointerInput(slideThresholdPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val startPos = down.position
                        var currentBranch = PttGestureBranch.NORMAL
                        activeBranch = PttGestureBranch.NORMAL
                        latestPttDown()

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    break
                                }
                                val dx = change.position.x - startPos.x
                                val dy = change.position.y - startPos.y
                                val nextBranch = when {
                                    dy < -slideThresholdPx && abs(dy) >= abs(dx) -> PttGestureBranch.CANCEL
                                    dx > slideThresholdPx && abs(dx) > abs(dy) -> PttGestureBranch.SEND_ENTER
                                    else -> PttGestureBranch.NORMAL
                                }
                                if (nextBranch != currentBranch) {
                                    currentBranch = nextBranch
                                    activeBranch = nextBranch
                                    latestShift()
                                }
                                change.consume()
                            }
                        } finally {
                            val releaseBranch = currentBranch
                            activeBranch = PttGestureBranch.NORMAL
                            latestPttUp(releaseBranch)
                        }
                    }
                }
                .padding(VibeSpacing.Outer),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = VibeIcons.Mic,
                    contentDescription = "按住说话",
                    tint = when {
                        !state.isPttActive -> VibeColors.TextSecondary
                        activeBranch == PttGestureBranch.CANCEL -> VibeColors.SemanticNegative
                        activeBranch == PttGestureBranch.SEND_ENTER -> VibeColors.SemanticPositive
                        else -> VibeColors.Accent
                    },
                    modifier = Modifier.size(22.dp)
                )

                val engineBadge = when {
                    state.isPttActive && activeBranch == PttGestureBranch.CANCEL -> "上滑取消"
                    state.isPttActive && activeBranch == PttGestureBranch.SEND_ENTER -> "右滑直发"
                    state.mode == ConnectionMode.BLUETOOTH_HID && state.voiceEngine == VoiceEngineMode.PC_LOCAL -> "需切换引擎"
                    state.voiceEngine == VoiceEngineMode.PHONE_LOCAL -> "端侧 SenseVoice"
                    state.voiceEngine == VoiceEngineMode.PC_LOCAL -> if (state.pcAsrEngine == PcAsrEngine.WHISPER_GPU) "Whisper GPU" else "电脑 SenseVoice"
                    else -> state.hotkeyTarget.label
                }
                Text(
                    text = engineBadge,
                    style = VibeTypography.MonoBadge.copy(
                        color = when {
                            state.isPttActive && activeBranch == PttGestureBranch.CANCEL -> VibeColors.SemanticNegative
                            state.isPttActive && activeBranch == PttGestureBranch.SEND_ENTER -> VibeColors.SemanticPositive
                            else -> VibeColors.TextTertiary
                        }
                    )
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.isPttActive,
                    enter = fadeIn(animationSpec = tween(55)),
                    exit = fadeOut(animationSpec = tween(150))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                        Text(
                            text = formatTimer(state.pttDurationMs),
                            style = VibeTypography.TabularTimer
                        )
                        AudioLevelMeter(
                            level = state.audioLevel,
                            barColor = when (activeBranch) {
                                PttGestureBranch.CANCEL -> VibeColors.SemanticNegative
                                PttGestureBranch.SEND_ENTER -> VibeColors.SemanticPositive
                                PttGestureBranch.NORMAL -> VibeColors.Accent
                            }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Micro)) {
                val primaryLabel = when {
                    state.isPttActive && activeBranch == PttGestureBranch.CANCEL -> "松开取消"
                    state.isPttActive && activeBranch == PttGestureBranch.SEND_ENTER -> "松开直发"
                    state.isPttActive -> "正在聆听"
                    state.isTranscribing -> "识别处理中"
                    else -> "按住说话"
                }
                val subHint = when {
                    state.isPttActive && activeBranch == PttGestureBranch.CANCEL -> "不发送本次录音内容"
                    state.isPttActive && activeBranch == PttGestureBranch.SEND_ENTER -> "识别完成后自动回车发送"
                    state.isPttActive -> "上滑取消 · 右滑直发"
                    state.volumeKeyHijack -> "音量下键同效 · 上滑取消"
                    else -> "上滑取消 · 右滑直发"
                }
                Text(text = primaryLabel, style = VibeTypography.PrimaryDeckLabel)
                Text(text = subHint, style = VibeTypography.MicroLabel)
            }
        }

        Column(
            modifier = Modifier
                .weight(0.36f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(VibeRadius.Card))
                .background(sendBg)
                .border(
                    1.dp,
                    if (state.isPttActive && activeBranch == PttGestureBranch.SEND_ENTER) {
                        VibeColors.SemanticPositive
                    } else {
                        VibeColors.Hairline
                    },
                    RoundedCornerShape(VibeRadius.Card)
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            sendPressed = true
                            val released = tryAwaitRelease()
                            sendPressed = false
                            if (released) latestSend()
                        }
                    )
                }
                .padding(VibeSpacing.Section),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(
                imageVector = VibeIcons.CornerDownLeft,
                contentDescription = "发送回车",
                tint = if (sendPressed) VibeColors.TextPrimary else VibeColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )

            Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Micro)) {
                Text(text = "发送", style = VibeTypography.PrimaryDeckLabel)
                Text(
                    text = if (state.volumeKeyHijack) "音量上键" else "Enter",
                    style = VibeTypography.MonoBadge
                )
            }
        }
    }
}

@Composable
private fun AudioLevelMeter(level: Float, barColor: Color = VibeColors.Accent) {
    val safeLevel = if (level.isFinite()) level.coerceIn(0f, 1f) else 0.2f
    val bars = 10
    val activeBars = (safeLevel * bars).toInt().coerceIn(1, bars)
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until bars) {
            val active = i < activeBars
            val alpha = when {
                !active -> 0.14f
                i < 4 -> 0.55f
                i < 8 -> 0.82f
                else -> 1f
            }
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(if (active) 14.dp else 8.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(barColor.copy(alpha = alpha))
            )
        }
    }
}

private fun formatTimer(ms: Long): String {
    val totalTenths = (ms / 100L).coerceAtLeast(0L)
    val tenths = totalTenths % 10L
    val totalSec = totalTenths / 10L
    val sec = totalSec % 60L
    val min = totalSec / 60L
    return String.format(Locale.US, "%02d:%02d.%d", min, sec, tenths)
}
