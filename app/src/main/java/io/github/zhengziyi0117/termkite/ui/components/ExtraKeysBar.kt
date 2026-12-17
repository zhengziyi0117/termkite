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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ModifierKeyState
import io.github.zhengziyi0117.termkite.data.TerminalKeySequence
import io.github.zhengziyi0117.termkite.data.TerminalKeyKind
import io.github.zhengziyi0117.termkite.data.TerminalKeySpec
import io.github.zhengziyi0117.termkite.data.TerminalModifierState
import io.github.zhengziyi0117.termkite.data.TerminalShortcutDefaults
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
    primaryKeys: List<TerminalKeySpec>,
    secondaryKeys: List<TerminalKeySpec>,
    onToggleKeyboard: () -> Unit,
    onPaste: () -> Unit,
    onToggleSelection: () -> Unit,
    onCopySelection: () -> Unit,
    onToggleSelectionMode: () -> Unit,
    onSelectAllVisible: () -> Unit,
    onOpenSelectedTarget: () -> Unit,
    onClearSelection: () -> Unit,
    onSendRawBytes: (ByteArray) -> Unit,
    onOpenShortcutEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var page by remember { mutableIntStateOf(0) }


    fun syncComposeShortcutMode() {
        composeController?.syncImeShortcutInputMode(modifierState.toImeShortcutInputMode())
    }

    fun dispatchVTermKey(vtermKey: Int, extraMods: Int = 0) {
        val mods = modifierState.toVTermModifierMask() or extraMods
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

    @Composable
    fun RenderDynamicKey(spec: TerminalKeySpec, keyModifier: Modifier) {
        val label = localizedTerminalKeyLabel(spec)
        val labelLen = label.length
        val fontSize = when {
            labelLen >= 4 -> 10.sp
            labelLen == 3 -> 10.5.sp
            label in setOf("←", "↓", "↑", "→", "⇧") -> 12.sp
            else -> 11.sp
        }
        val desc = localizedTerminalKeyDescription(spec)
        when (spec.kind) {
            TerminalKeyKind.MODIFIER -> {
                when (spec.value.uppercase()) {
                    "CTRL" -> ModifierKeyCap(
                        label = label,
                        state = modifierState.ctrlState,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onTap = {
                            modifierState.tapCtrl()
                            syncComposeShortcutMode()
                        },
                        onLongPress = {
                            modifierState.longPressCtrl()
                            syncComposeShortcutMode()
                        },
                    )
                    "ALT" -> ModifierKeyCap(
                        label = label,
                        state = modifierState.altState,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onTap = {
                            modifierState.tapAlt()
                            syncComposeShortcutMode()
                        },
                        onLongPress = {
                            modifierState.longPressAlt()
                            syncComposeShortcutMode()
                        },
                    )
                    else -> ModifierKeyCap(
                        label = label,
                        state = modifierState.shiftState,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onTap = {
                            modifierState.tapShift()
                            syncComposeShortcutMode()
                        },
                        onLongPress = {
                            modifierState.longPressShift()
                            syncComposeShortcutMode()
                        },
                    )
                }
            }

            TerminalKeyKind.VTERM_KEY -> {
                val trigger: () -> Unit = {
                    if (spec.value.equals("SHIFT_TAB", ignoreCase = true)) {
                        dispatchVTermKey(VTermKey.TAB, extraMods = 1)
                    } else {
                        val code = TerminalShortcutDefaults.resolveVTermKeyCode(spec.value)
                        if (code != null) {
                            dispatchVTermKey(code)
                        }
                    }
                }
                if (spec.repeatable) {
                    RepeatableKeyCap(
                        label = label,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onTrigger = trigger,
                    )
                } else {
                    ActionKeyCap(
                        label = label,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onClick = trigger,
                    )
                }
            }

            TerminalKeyKind.CTRL_CHAR -> {
                ActionKeyCap(
                    label = label,
                    contentDesc = desc,
                    fontSize = fontSize,
                    modifier = keyModifier,
                    onClick = {
                        val ch = spec.value.trim().lowercase().firstOrNull() ?: 'c'
                        dispatchChar(ch, forceCtrl = true)
                    },
                )
            }

            TerminalKeyKind.ACTION -> {
                when (spec.value.uppercase()) {
                    "COMPOSE" -> ActionKeyCap(
                        label = label,
                        contentDesc = if (composeActive) stringResource(R.string.workspace_disable_compose_overlay) else desc,
                        active = composeActive,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onClick = { composeController?.toggleComposeMode() },
                    )
                    "SELECTION" -> ActionKeyCap(
                        label = label,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onClick = onToggleSelection,
                    )
                    "PASTE" -> ActionKeyCap(
                        label = label,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onClick = onPaste,
                    )
                    else -> ActionKeyCap(
                        label = label,
                        contentDesc = desc,
                        fontSize = fontSize,
                        modifier = keyModifier,
                        onClick = {},
                    )
                }
            }

            TerminalKeyKind.SEQUENCE -> ActionKeyCap(
                label = label,
                contentDesc = desc,
                fontSize = fontSize,
                modifier = keyModifier,
                onClick = {
                    // The same emulator and its session-bound input queue handle every stroke.
                    // Latches must not turn the second "c" of a tmux binding into Ctrl+C.
                    try {
                        runCatching {
                            TerminalKeySequence.dispatch(
                                spec.value,
                                key = { mods, code -> emulator.dispatchKey(mods, code) },
                                character = { mods, cp -> emulator.dispatchCharacter(mods, cp) },
                            )
                        }
                    } finally {
                        modifierState.clearTransients()
                        syncComposeShortcutMode()
                    }
                },
            )

            TerminalKeyKind.TEXT -> {
                ActionKeyCap(
                    label = label,
                    contentDesc = desc,
                    fontSize = fontSize,
                    modifier = keyModifier,
                    onClick = {
                        if (!spec.sendEnter && spec.value.length == 1) {
                            dispatchChar(spec.value[0])
                        } else {
                            val bytes = TerminalShortcutDefaults.encodeTextShortcut(spec)
                            if (bytes.isNotEmpty()) {
                                onSendRawBytes(bytes)
                            }
                            modifierState.clearTransients()
                            syncComposeShortcutMode()
                        }
                    },
                )
            }
        }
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
                        label = stringResource(R.string.workspace_copy),
                        icon = Icons.Rounded.ContentCopy,
                        highlighted = true,
                        contentDesc = stringResource(R.string.workspace_copy_selection),
                        modifier = Modifier.weight(1.15f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCopySelection()
                        },
                    )
                    SelectionActionCap(
                        label = stringResource(R.string.workspace_selection_granularity),
                        icon = null,
                        highlighted = false,
                        contentDesc = stringResource(R.string.workspace_selection_granularity_desc),
                        modifier = Modifier.weight(1.15f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleSelectionMode()
                        },
                    )
                    SelectionActionCap(
                        label = stringResource(R.string.workspace_select_all),
                        icon = Icons.Rounded.SelectAll,
                        highlighted = false,
                        contentDesc = stringResource(R.string.workspace_select_current_screen),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAllVisible()
                        },
                    )
                    SelectionActionCap(
                        label = stringResource(R.string.workspace_open),
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        highlighted = false,
                        contentDesc = stringResource(R.string.workspace_open_selection),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenSelectedTarget()
                        },
                    )
                    SelectionActionCap(
                        label = stringResource(R.string.workspace_cancel),
                        icon = Icons.Rounded.Close,
                        highlighted = false,
                        contentDesc = stringResource(R.string.workspace_cancel_selection),
                        modifier = Modifier.weight(0.95f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClearSelection()
                        },
                    )
                }
            } else if (page == 0) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fits = maxWidth >= 8.dp + (48.dp + 3.dp) * (primaryKeys.size + 2)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (fits) {
                            primaryKeys.forEach { spec ->
                                RenderDynamicKey(
                                    spec = spec,
                                    keyModifier = Modifier.weight(keyCapWeight(spec)),
                                )
                            }
                            ActionKeyCap(
                                label = stringResource(R.string.workspace_symbols_key),
                                active = composeActive,
                                contentDesc = stringResource(R.string.workspace_symbols_key_desc),
                                modifier = Modifier.weight(0.9f),
                                onLongClick = onOpenShortcutEditor,
                                onClick = { page = 1 },
                            )
                            IconKeyCap(
                                icon = if (imeVisible) Icons.Rounded.KeyboardHide else Icons.Rounded.Keyboard,
                                contentDesc = if (imeVisible) stringResource(R.string.workspace_hide_keyboard) else stringResource(R.string.workspace_show_keyboard),
                                active = imeVisible,
                                modifier = Modifier.weight(0.95f),
                                onClick = onToggleKeyboard,
                            )
                        } else {
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                itemsIndexed(
                                    primaryKeys,
                                    key = { idx, item -> "p_${item.id}_$idx" },
                                ) { _, spec ->
                                    RenderDynamicKey(
                                        spec = spec,
                                        keyModifier = Modifier.defaultMinSize(minWidth = 48.dp),
                                    )
                                }
                            }
                            ActionKeyCap(
                                label = stringResource(R.string.workspace_symbols_key),
                                active = composeActive,
                                contentDesc = stringResource(R.string.workspace_symbols_key_desc),
                                modifier = Modifier.width(48.dp),
                                onLongClick = onOpenShortcutEditor,
                                onClick = { page = 1 },
                            )
                            IconKeyCap(
                                icon = if (imeVisible) Icons.Rounded.KeyboardHide else Icons.Rounded.Keyboard,
                                contentDesc = if (imeVisible) stringResource(R.string.workspace_hide_keyboard) else stringResource(R.string.workspace_show_keyboard),
                                active = imeVisible,
                                modifier = Modifier.width(48.dp),
                                onClick = onToggleKeyboard,
                            )
                        }
                    }
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fits = maxWidth >= 8.dp + (48.dp + 2.dp) * (secondaryKeys.size + 1)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (fits) {
                            secondaryKeys.forEach { spec ->
                                RenderDynamicKey(
                                    spec = spec,
                                    keyModifier = Modifier.weight(keyCapWeight(spec, compact = true)),
                                )
                            }
                            ActionKeyCap(
                                label = stringResource(R.string.workspace_main_key),
                                contentDesc = stringResource(R.string.workspace_main_key_desc),
                                fontSize = 11.sp,
                                modifier = Modifier.weight(0.9f),
                                onLongClick = onOpenShortcutEditor,
                                onClick = { page = 0 },
                            )
                        } else {
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                itemsIndexed(
                                    secondaryKeys,
                                    key = { idx, item -> "s_${item.id}_$idx" },
                                ) { _, spec ->
                                    RenderDynamicKey(
                                        spec = spec,
                                        keyModifier = Modifier.defaultMinSize(minWidth = 48.dp),
                                    )
                                }
                            }
                            ActionKeyCap(
                                label = stringResource(R.string.workspace_main_key),
                                contentDesc = stringResource(R.string.workspace_main_key_desc),
                                fontSize = 11.sp,
                                modifier = Modifier.width(48.dp),
                                onLongClick = onOpenShortcutEditor,
                                onClick = { page = 0 },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun keyCapWeight(spec: TerminalKeySpec, compact: Boolean = false): Float = when (spec.kind) {
    TerminalKeyKind.MODIFIER -> when (spec.value.uppercase()) {
        "CTRL" -> 1.2f
        "ALT" -> 1.0f
        else -> 0.95f
    }
    TerminalKeyKind.VTERM_KEY -> when (spec.value.uppercase()) {
        "ESCAPE", "TAB" -> 1.0f
        "HOME", "END", "PAGEUP", "PAGEDOWN", "SHIFT_TAB" -> 1.05f
        "LEFT", "DOWN", "UP", "RIGHT" -> 0.9f
        else -> 0.95f
    }
    TerminalKeyKind.SEQUENCE -> 1.15f
    TerminalKeyKind.CTRL_CHAR -> 0.95f
    TerminalKeyKind.ACTION -> 0.9f
    TerminalKeyKind.TEXT -> when {
        spec.label.length == 1 -> if (compact) 0.75f else 0.85f
        spec.label.length >= 3 -> 1.15f
        else -> 0.95f
    }
}

@Composable
private fun SelectionActionCap(
    label: String,
    icon: ImageVector?,
    highlighted: Boolean,
    contentDesc: String,
    modifier: Modifier = Modifier,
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
        modifier = modifier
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActionKeyCap(
    label: String,
    contentDesc: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    fontSize: TextUnit = 11.sp,
    horizontalPadding: Dp = 4.dp,
    onLongClick: (() -> Unit)? = null,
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
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .semantics {
                contentDescription = contentDesc
                selected = active
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onLongClick = if (onLongClick != null) {
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    }
                } else {
                    null
                },
            )
            .padding(horizontal = horizontalPadding),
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
private fun IconKeyCap(
    icon: ImageVector,
    contentDesc: String,
    active: Boolean,
    modifier: Modifier = Modifier,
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
        modifier = modifier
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
private fun ModifierKeyCap(
    label: String,
    state: ModifierKeyState,
    contentDesc: String,
    modifier: Modifier = Modifier,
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
        modifier = modifier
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
            )
            .padding(horizontal = 4.dp),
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
private fun RepeatableKeyCap(
    label: String,
    contentDesc: String,
    modifier: Modifier = Modifier,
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
        modifier = modifier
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
            )
            .padding(horizontal = 4.dp),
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

// Stored shortcut labels and key values are unchanged; only built-in actions get a localized caption.
@Composable
internal fun localizedTerminalKeyLabel(spec: TerminalKeySpec): String {
    if (spec.kind != TerminalKeyKind.ACTION) return spec.label
    return when (spec.value.uppercase()) {
        "COMPOSE" -> stringResource(R.string.workspace_key_compose)
        "SELECTION" -> stringResource(R.string.workspace_key_select)
        "PASTE" -> stringResource(R.string.workspace_key_paste)
        else -> spec.label
    }
}

@Composable
internal fun localizedTerminalKeyDescription(spec: TerminalKeySpec): String {
    val value = spec.value.uppercase()
    return when (spec.kind) {
        TerminalKeyKind.MODIFIER -> {
            val key = when (value) {
                "CTRL" -> "Ctrl"
                "ALT" -> "Alt"
                "SHIFT" -> "Shift"
                else -> spec.label
            }
            stringResource(R.string.workspace_key_modifier_help, key)
        }
        TerminalKeyKind.SEQUENCE -> stringResource(R.string.shortcut_sequence_description, TerminalKeySequence.normalized(spec.value, " → "))
        TerminalKeyKind.CTRL_CHAR -> stringResource(R.string.workspace_key_ctrl_combo, value)
        TerminalKeyKind.VTERM_KEY -> {
            val key = when (value) {
                "ESCAPE" -> "Escape"
                "TAB" -> "Tab"
                "ENTER" -> "Enter"
                "DEL" -> "Delete"
                "INS" -> "Insert"
                "LEFT" -> stringResource(R.string.workspace_key_arrow_left)
                "DOWN" -> stringResource(R.string.workspace_key_arrow_down)
                "UP" -> stringResource(R.string.workspace_key_arrow_up)
                "RIGHT" -> stringResource(R.string.workspace_key_arrow_right)
                "HOME" -> "Home"
                "END" -> "End"
                "PAGEUP" -> "Page Up"
                "PAGEDOWN" -> "Page Down"
                else -> value
            }
            when {
                value == "SHIFT_TAB" -> stringResource(R.string.workspace_key_shift_tab_help)
                spec.repeatable -> stringResource(R.string.workspace_key_repeat_help, key)
                else -> stringResource(R.string.workspace_key_key_help, key)
            }
        }
        TerminalKeyKind.ACTION -> when (value) {
            "COMPOSE" -> stringResource(R.string.workspace_key_compose_help)
            "SELECTION" -> stringResource(R.string.workspace_key_select_help)
            "PASTE" -> stringResource(R.string.workspace_key_paste_help)
            else -> spec.label
        }
        TerminalKeyKind.TEXT -> stringResource(
            if (spec.sendEnter) R.string.workspace_key_send_help else R.string.workspace_key_type_help,
            spec.value.replace("\r", "\\n").replace("\n", "\\n"),
        )
    }
}
