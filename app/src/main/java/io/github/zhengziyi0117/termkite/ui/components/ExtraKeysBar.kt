package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ModifierKeyState
import io.github.zhengziyi0117.termkite.data.TerminalModifierState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.connectbot.terminal.ComposeController
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.VTermKey

@Composable
fun ExtraKeysBar(
    emulator: TerminalEmulator,
    modifierState: TerminalModifierState,
    composeController: ComposeController?,
    imeVisible: Boolean,
    selectionActive: Boolean,
    composeActive: Boolean,
    onToggleKeyboard: () -> Unit,
    onPaste: () -> Unit,
    onToggleSelection: () -> Unit,
    onCopySelection: () -> Unit,
    onToggleSelectionMode: () -> Unit,
    onSelectAllVisible: () -> Unit,
    onOpenSelectedTarget: () -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var page by remember { mutableIntStateOf(0) }

    fun syncComposeShortcutMode() {
        composeController?.syncImeShortcutInputMode(modifierState.toImeShortcutInputMode())
    }

    fun dispatchVTermKey(vtermKey: Int) {
        val mods = modifierState.toVTermModifierMask()
        runCatching { emulator.dispatchKey(mods, vtermKey) }
        modifierState.clearTransients()
        syncComposeShortcutMode()
    }

    fun dispatchChar(ch: Char, forceCtrl: Boolean = false) {
        val mods = modifierState.toVTermModifierMask() or (if (forceCtrl) 4 else 0)
        runCatching { emulator.dispatchCharacter(mods, ch.code) }
        modifierState.clearTransients()
        syncComposeShortcutMode()
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = cs.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        AnimatedContent(
            targetState = selectionActive,
            transitionSpec = {
                fadeIn(ExpressiveTokens.effectsSpring()) togetherWith fadeOut(ExpressiveTokens.effectsSpring())
            },
            label = "extra_keys_mode",
        ) { inSelection ->
            if (inSelection) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SelectionActionCap(
                        label = "复制",
                        icon = Icons.Rounded.ContentCopy,
                        highlighted = true,
                        contentDesc = "复制选中文本",
                        weight = 1.15f,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCopySelection()
                        },
                    )
                    SelectionActionCap(
                        label = "字/词/行",
                        icon = null,
                        highlighted = false,
                        contentDesc = "切换按字、按词或按行选择",
                        weight = 1.15f,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleSelectionMode()
                        },
                    )
                    SelectionActionCap(
                        label = "全选",
                        icon = Icons.Rounded.SelectAll,
                        highlighted = false,
                        contentDesc = "全选当前屏幕",
                        weight = 1f,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAllVisible()
                        },
                    )
                    SelectionActionCap(
                        label = "打开",
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        highlighted = false,
                        contentDesc = "打开选中链接或文件",
                        weight = 1f,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenSelectedTarget()
                        },
                    )
                    SelectionActionCap(
                        label = "取消",
                        icon = Icons.Rounded.Close,
                        highlighted = false,
                        contentDesc = "取消文本选择",
                        weight = 0.95f,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClearSelection()
                        },
                    )
                }
            } else if (page == 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActionKeyCap(
                        label = "ESC",
                        contentDesc = "Escape",
                        weight = 1.0f,
                        onClick = { dispatchVTermKey(VTermKey.ESCAPE) },
                    )
                    ActionKeyCap(
                        label = "TAB",
                        contentDesc = "Tab",
                        weight = 1.0f,
                        onClick = { dispatchVTermKey(VTermKey.TAB) },
                    )
                    ModifierKeyCap(
                        label = "CTRL",
                        state = modifierState.ctrlState,
                        contentDesc = "Ctrl 修饰键，双击或长按锁定",
                        weight = 1.2f,
                        onTap = {
                            modifierState.tapCtrl()
                            syncComposeShortcutMode()
                        },
                        onLongPress = {
                            modifierState.longPressCtrl()
                            syncComposeShortcutMode()
                        },
                    )
                    ModifierKeyCap(
                        label = "ALT",
                        state = modifierState.altState,
                        contentDesc = "Alt 修饰键，双击或长按锁定",
                        weight = 1.0f,
                        onTap = {
                            modifierState.tapAlt()
                            syncComposeShortcutMode()
                        },
                        onLongPress = {
                            modifierState.longPressAlt()
                            syncComposeShortcutMode()
                        },
                    )
                    RepeatableKeyCap(
                        label = "←",
                        contentDesc = "左方向键，长按连发",
                        weight = 0.9f,
                        onTrigger = { dispatchVTermKey(VTermKey.LEFT) },
                    )
                    RepeatableKeyCap(
                        label = "↓",
                        contentDesc = "下方向键，长按连发",
                        weight = 0.9f,
                        onTrigger = { dispatchVTermKey(VTermKey.DOWN) },
                    )
                    RepeatableKeyCap(
                        label = "↑",
                        contentDesc = "上方向键，长按连发",
                        weight = 0.9f,
                        onTrigger = { dispatchVTermKey(VTermKey.UP) },
                    )
                    RepeatableKeyCap(
                        label = "→",
                        contentDesc = "右方向键，长按连发",
                        weight = 0.9f,
                        onTrigger = { dispatchVTermKey(VTermKey.RIGHT) },
                    )
                    ActionKeyCap(
                        label = "^C",
                        contentDesc = "发送中断 Ctrl+C",
                        weight = 0.95f,
                        onClick = { dispatchChar('c', forceCtrl = true) },
                    )
                    ActionKeyCap(
                        label = "符",
                        active = composeActive,
                        contentDesc = "更多符号与工具键",
                        weight = 0.9f,
                        onClick = { page = 1 },
                    )
                    IconKeyCap(
                        icon = if (imeVisible) Icons.Rounded.KeyboardHide else Icons.Rounded.Keyboard,
                        contentDesc = if (imeVisible) "收起系统键盘" else "展开系统键盘",
                        active = imeVisible,
                        weight = 0.95f,
                        onClick = onToggleKeyboard,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModifierKeyCap(
                        label = "⇧",
                        state = modifierState.shiftState,
                        contentDesc = "Shift 修饰键，双击或长按锁定",
                        weight = 0.95f,
                        fontSize = 12.sp,
                        onTap = {
                            modifierState.tapShift()
                            syncComposeShortcutMode()
                        },
                        onLongPress = {
                            modifierState.longPressShift()
                            syncComposeShortcutMode()
                        },
                    )
                    RepeatableKeyCap(
                        label = "Home",
                        contentDesc = "Home 键，长按连发",
                        weight = 1.1f,
                        fontSize = 10.sp,
                        onTrigger = { dispatchVTermKey(VTermKey.HOME) },
                    )
                    RepeatableKeyCap(
                        label = "End",
                        contentDesc = "End 键，长按连发",
                        weight = 1.0f,
                        fontSize = 10.sp,
                        onTrigger = { dispatchVTermKey(VTermKey.END) },
                    )
                    RepeatableKeyCap(
                        label = "PgU",
                        contentDesc = "Page Up，长按连发",
                        weight = 1.05f,
                        fontSize = 10.sp,
                        onTrigger = { dispatchVTermKey(VTermKey.PAGEUP) },
                    )
                    RepeatableKeyCap(
                        label = "PgD",
                        contentDesc = "Page Down，长按连发",
                        weight = 1.05f,
                        fontSize = 10.sp,
                        onTrigger = { dispatchVTermKey(VTermKey.PAGEDOWN) },
                    )
                    ActionKeyCap(
                        label = "|",
                        contentDesc = "管道符",
                        weight = 0.75f,
                        fontSize = 11.5.sp,
                        onClick = { dispatchChar('|') },
                    )
                    ActionKeyCap(
                        label = "/",
                        contentDesc = "斜杠",
                        weight = 0.75f,
                        fontSize = 11.5.sp,
                        onClick = { dispatchChar('/') },
                    )
                    ActionKeyCap(
                        label = "-",
                        contentDesc = "连字符",
                        weight = 0.75f,
                        fontSize = 11.5.sp,
                        onClick = { dispatchChar('-') },
                    )
                    ActionKeyCap(
                        label = "~",
                        contentDesc = "波浪号",
                        weight = 0.75f,
                        fontSize = 11.5.sp,
                        onClick = { dispatchChar('~') },
                    )
                    ActionKeyCap(
                        label = "拼",
                        active = composeActive,
                        contentDesc = if (composeActive) "关闭中文组合输入浮层" else "开启中文组合输入浮层",
                        weight = 0.9f,
                        fontSize = 11.sp,
                        onClick = {
                            composeController?.toggleComposeMode()
                        },
                    )
                    ActionKeyCap(
                        label = "选",
                        contentDesc = "文本选择模式",
                        weight = 0.9f,
                        fontSize = 11.sp,
                        onClick = onToggleSelection,
                    )
                    ActionKeyCap(
                        label = "贴",
                        contentDesc = "粘贴剪贴板",
                        weight = 0.9f,
                        fontSize = 11.sp,
                        onClick = onPaste,
                    )
                    ActionKeyCap(
                        label = "主",
                        contentDesc = "返回主快捷键页",
                        weight = 0.9f,
                        fontSize = 11.sp,
                        onClick = { page = 0 },
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.SelectionActionCap(
    label: String,
    icon: ImageVector?,
    highlighted: Boolean,
    contentDesc: String,
    weight: Float,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 12.dp else 20.dp,
        animationSpec = ExpressiveTokens.spatialSpring(),
        label = "sel_cap_corner",
    )
    val bg by animateColorAsState(
        targetValue = if (highlighted) cs.primaryContainer else cs.surfaceContainerHigh,
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "sel_cap_bg",
    )
    val fg = if (highlighted) cs.onPrimaryContainer else cs.onSurface

    Box(
        modifier = Modifier
            .weight(weight)
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .semantics { contentDescription = contentDesc }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(3.dp))
            }
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

@Composable
private fun RowScope.ActionKeyCap(
    label: String,
    contentDesc: String,
    weight: Float,
    active: Boolean = false,
    fontSize: TextUnit = 11.sp,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = when {
            active -> 20.dp
            pressed -> 14.dp
            else -> 10.dp
        },
        animationSpec = ExpressiveTokens.spatialSpring(),
        label = "key_corner",
    )
    val bg by animateColorAsState(
        targetValue = if (active) cs.primaryContainer else cs.surfaceContainerHigh,
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "key_bg",
    )
    val fg by animateColorAsState(
        targetValue = if (active) cs.onPrimaryContainer else cs.onSurface,
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "key_fg",
    )

    Box(
        modifier = Modifier
            .weight(weight)
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .semantics {
                contentDescription = contentDesc
                selected = active
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun RowScope.IconKeyCap(
    icon: ImageVector,
    contentDesc: String,
    active: Boolean,
    weight: Float,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = when {
            active -> 20.dp
            pressed -> 14.dp
            else -> 10.dp
        },
        animationSpec = ExpressiveTokens.spatialSpring(),
        label = "icon_key_corner",
    )
    val bg by animateColorAsState(
        targetValue = if (active) cs.secondaryContainer else cs.surfaceContainerHigh,
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "icon_key_bg",
    )
    val fg by animateColorAsState(
        targetValue = if (active) cs.onSecondaryContainer else cs.onSurfaceVariant,
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "icon_key_fg",
    )

    Box(
        modifier = Modifier
            .weight(weight)
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .semantics {
                contentDescription = contentDesc
                selected = active
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.ModifierKeyCap(
    label: String,
    state: ModifierKeyState,
    contentDesc: String,
    weight: Float,
    fontSize: TextUnit = 11.sp,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val isActive = state != ModifierKeyState.OFF
    val isLocked = state == ModifierKeyState.LOCKED
    val corner by animateDpAsState(
        targetValue = if (isActive) 20.dp else 10.dp,
        animationSpec = ExpressiveTokens.spatialSpring(),
        label = "mod_corner",
    )
    val bg by animateColorAsState(
        targetValue = when (state) {
            ModifierKeyState.OFF -> cs.surfaceContainerHigh
            ModifierKeyState.STICKY -> cs.primaryContainer
            ModifierKeyState.LOCKED -> cs.primary
        },
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "mod_bg",
    )
    val fg by animateColorAsState(
        targetValue = when (state) {
            ModifierKeyState.OFF -> cs.onSurface
            ModifierKeyState.STICKY -> cs.onPrimaryContainer
            ModifierKeyState.LOCKED -> cs.onPrimary
        },
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "mod_fg",
    )

    Box(
        modifier = Modifier
            .weight(weight)
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .semantics {
                contentDescription = contentDesc
                selected = isActive
            }
            .combinedClickable(
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTap()
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (isLocked) "$label•" else label,
            fontSize = fontSize,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun RowScope.RepeatableKeyCap(
    label: String,
    contentDesc: String,
    weight: Float,
    fontSize: TextUnit = 12.sp,
    onTrigger: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val corner by animateDpAsState(
        targetValue = if (pressed) 14.dp else 10.dp,
        animationSpec = ExpressiveTokens.spatialSpring(),
        label = "rep_corner",
    )
    val bg by animateColorAsState(
        targetValue = if (pressed) cs.surfaceContainerHighest else cs.surfaceContainerHigh,
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "rep_bg",
    )

    Box(
        modifier = Modifier
            .weight(weight)
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .semantics { contentDescription = contentDesc }
            .repeatablePress(
                onPressChanged = { isDown ->
                    if (isDown && !pressed) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    pressed = isDown
                },
                onTrigger = onTrigger,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun Modifier.repeatablePress(
    initialDelayMs: Long = 380L,
    repeatIntervalMs: Long = 65L,
    onPressChanged: (Boolean) -> Unit,
    onTrigger: () -> Unit,
): Modifier {
    val currentTrigger by rememberUpdatedState(onTrigger)
    val currentPressChanged by rememberUpdatedState(onPressChanged)
    val scope = rememberCoroutineScope()
    return this.pointerInput(initialDelayMs, repeatIntervalMs) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            currentPressChanged(true)
            currentTrigger()
            val repeatJob = scope.launch {
                delay(initialDelayMs)
                while (isActive) {
                    currentTrigger()
                    delay(repeatIntervalMs)
                }
            }
            try {
                waitForUpOrCancellation()
            } finally {
                repeatJob.cancel()
                currentPressChanged(false)
            }
        }
    }
}
