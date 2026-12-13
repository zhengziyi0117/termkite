package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ExtraKeysBar(
    ctrlActive: Boolean,
    altActive: Boolean,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onSendBytes: (ByteArray) -> Unit,
    onPaste: () -> Unit,
    onToggleKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = cs.surfaceContainer,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KeyCap("ESC") {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSendBytes(byteArrayOf(0x1B))
            }
            KeyCap("TAB") {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSendBytes(byteArrayOf('\t'.code.toByte()))
            }
            KeyCap("CTRL", active = ctrlActive) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleCtrl()
            }
            KeyCap("ALT", active = altActive) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleAlt()
            }
            KeyCap("↑") { onSendBytes("\u001b[A".toByteArray()) }
            KeyCap("↓") { onSendBytes("\u001b[B".toByteArray()) }
            KeyCap("←") { onSendBytes("\u001b[D".toByteArray()) }
            KeyCap("→") { onSendBytes("\u001b[C".toByteArray()) }
            KeyCap("Ctrl+C") { onSendBytes(byteArrayOf(0x03)) }
            KeyCap("|") { onSendBytes("|".toByteArray()) }
            KeyCap("/") { onSendBytes("/".toByteArray()) }
            KeyCap("-") { onSendBytes("-".toByteArray()) }
            KeyCap("~") { onSendBytes("~".toByteArray()) }
            KeyCap("Paste") { onPaste() }
            KeyCap("KB") { onToggleKeyboard() }
        }
    }
}

@Composable
private fun KeyCap(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (active) cs.primary else cs.surfaceContainerHigh)
            .border(
                width = 1.dp,
                color = if (active) cs.primary else cs.outlineVariant,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = if (active) cs.onPrimary else cs.onSurface,
        )
    }
}
