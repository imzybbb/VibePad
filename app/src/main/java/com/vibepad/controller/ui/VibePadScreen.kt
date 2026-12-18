package com.vibepad.controller.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibepad.controller.model.ActionDotKind
import com.vibepad.controller.model.ConnectionMode
import com.vibepad.controller.model.DeckLayoutSize
import com.vibepad.controller.model.IdePreset
import com.vibepad.controller.model.LinkStatus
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
    onPttDown: () -> Unit,
    onPttUp: () -> Unit,
    onScrollStep: (Int) -> Unit,
    onCursorStep: (Int) -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VibeColors.CanvasL0)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = VibeSpacing.Outer, vertical = VibeSpacing.Section),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.Section)
    ) {
        TopHeaderBar(
            mode = state.mode,
            onModeChange = onModeChange,
            onOpenSettings = onOpenSettings
        )

        StatusDeckCard(
            state = state,
            onClick = onOpenSettings
        )

        CustomActionGrid(
            slots = state.activeSlots,
            preset = state.idePreset,
            compact = state.deckLayoutSize == DeckLayoutSize.SIX,
            onActionTrigger = onActionTrigger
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
    onModeChange: (ConnectionMode) -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(VibeColors.SurfaceL1)
                    .border(1.dp, VibeColors.Hairline, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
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
                        .padding(horizontal = 12.dp),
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
            .padding(VibeSpacing.Section),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)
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
            state.volumeKeyHijack -> "实体音量键已接管：下键按住说话 · 上键发送"
            else -> "点击此处配置连接、语音引擎与自定义按键"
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
private fun CustomActionGrid(
    slots: List<VibeAction>,
    preset: IdePreset,
    compact: Boolean,
    onActionTrigger: (VibeAction, Boolean) -> Unit
) {
    val tileHeight: Dp = if (compact) 64.dp else 78.dp
    val rowGap: Dp = if (compact) VibeSpacing.Tight else VibeSpacing.Compact
    val rows = slots.chunked(2)

    Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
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
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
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
                            // Fire immediately, then repeat smoothly while held down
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
            .height(68.dp)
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
    onPttUp: () -> Unit,
    onSendTrigger: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestPttDown by rememberUpdatedState(onPttDown)
    val latestPttUp by rememberUpdatedState(onPttUp)
    val latestSend by rememberUpdatedState(onSendTrigger)

    var sendPressed by remember { mutableStateOf(false) }

    val pttBg by animateColorAsState(
        targetValue = if (state.isPttActive) VibeColors.AccentSurface else VibeColors.SurfaceL1,
        animationSpec = tween(120),
        label = "pttBg"
    )
    val pttBorder by animateColorAsState(
        targetValue = if (state.isPttActive) VibeColors.Accent else VibeColors.Hairline,
        animationSpec = tween(120),
        label = "pttBorder"
    )
    val sendBg by animateColorAsState(
        targetValue = if (sendPressed) VibeColors.ElevatedL2 else VibeColors.SurfaceL1,
        animationSpec = tween(90),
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
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            latestPttDown()
                            try {
                                tryAwaitRelease()
                            } finally {
                                latestPttUp()
                            }
                        }
                    )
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
                    tint = if (state.isPttActive) VibeColors.Accent else VibeColors.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )

                val engineBadge = when (state.voiceEngine) {
                    VoiceEngineMode.PHONE_LOCAL -> "端侧 SenseVoice"
                    VoiceEngineMode.PC_LOCAL -> "电脑 SenseVoice"
                    VoiceEngineMode.PC_HOTKEY -> state.hotkeyTarget.label
                }
                Text(text = engineBadge, style = VibeTypography.MonoBadge)
            }

            if (state.isPttActive) {
                Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Tight)) {
                    Text(
                        text = formatTimer(state.pttDurationMs),
                        style = VibeTypography.TabularTimer
                    )
                    AudioLevelMeter(level = state.audioLevel)
                }
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }

            Column(verticalArrangement = Arrangement.spacedBy(VibeSpacing.Micro)) {
                val primaryLabel = when {
                    state.isPttActive -> "正在聆听"
                    state.isTranscribing -> "识别处理中"
                    else -> "按住说话"
                }
                Text(text = primaryLabel, style = VibeTypography.PrimaryDeckLabel)
                Text(
                    text = if (state.volumeKeyHijack) "音量下键同效" else "松开自动识别上屏",
                    style = VibeTypography.MicroLabel
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(0.36f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(VibeRadius.Card))
                .background(sendBg)
                .border(1.dp, VibeColors.Hairline, RoundedCornerShape(VibeRadius.Card))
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
private fun AudioLevelMeter(level: Float) {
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
                    .background(VibeColors.Accent.copy(alpha = alpha))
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
