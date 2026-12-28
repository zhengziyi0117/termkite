package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.nativecore.SessionChoiceDto
import io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto

// Use an alias only for display, and only if it identifies one of the advertised choices.
internal fun selectedModeValue(option: SessionOptionDto, applied: String): String? {
    val value = option.currentValue.ifBlank { applied }
    option.choices.firstOrNull { it.value == value }?.let { return it.value }
    if (option.currentValue.isNotBlank() || applied.isBlank()) return null
    val key = normalizePermissionModeKey(applied)
    if (key == "custom") return null
    return option.choices.singleOrNull { normalizePermissionModeKey(it.value) == key }?.value
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModeControlSheet(
    agentName: String,
    currentPermissionMode: String,
    negotiatedModeOption: SessionOptionDto,
    onDismiss: () -> Unit,
    onSendCommand: (String) -> Unit,
    onPrefillCommand: (String) -> Unit,
    onStartNewSessionWithMode: ((AiPermissionMode) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val current = negotiatedModeOption.currentValue.ifBlank { currentPermissionMode }
    val active = selectedModeValue(negotiatedModeOption, currentPermissionMode)
    val codex = AgentHarness.fromAgentKind(agentName) == AgentHarness.CODEX
    val choices = negotiatedModeOption.choices
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = ExpressiveTokens.ScreenPadding).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.ai_permission_mode), style = MaterialTheme.typography.titleLarge)
            val applied = if (codex) CodexAccess.from(currentPermissionMode) else null
            val access = if (codex) CodexAccess.from(current) else null
            if (applied != null && access != null && applied != access) {
                Text(
                    stringResource(R.string.codex_mode_pending, stringResource(applied.title), stringResource(access.title)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (access == CodexAccess.Full) colors.error else colors.onSurfaceVariant,
                )
            } else if (active == null && current.isNotBlank()) {
                val (icon, label, tint) = if (codex) codexAccessBadge(current) else permissionModeShortBadge(current)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ListLeadingIcon(icon, tint)
                    Text(label, color = tint)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                choices.forEachIndexed { index, choice ->
                    PermissionChoice(choice, codex, active == choice.value, index, choices.size) {
                        onDismiss()
                        onSendCommand("/mode ${choice.value}")
                    }
                }
            }
            if (agentName.contains("agy", true) || agentName.contains("antigravity", true)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    fun prefill(command: String) {
                        onDismiss()
                        onPrefillCommand("$command ")
                    }
                    ModeActionPill(Icons.Outlined.Map, "/plan", { prefill("/plan") }, Modifier.weight(1f))
                    ModeActionPill(Icons.Outlined.Bolt, "/boost", { prefill("/boost") }, Modifier.weight(1f))
                    ModeActionPill(Icons.Outlined.Flag, "/goal", { prefill("/goal") }, Modifier.weight(1f))
                }
            }
            if (onStartNewSessionWithMode != null) {
                val yolo = isYoloPermissionMode(current)
                ControlSheetRow(
                    icon = if (yolo) Icons.Outlined.Security else Icons.Outlined.Bolt,
                    iconTint = if (yolo) colors.onSurfaceVariant else colors.error,
                    title = stringResource(
                        if (yolo) R.string.ai_new_session_with_standard_approvals else R.string.ai_new_yolo_session,
                    ),
                    shape = groupedItemShape(0, 1),
                    onClick = {
                        onDismiss()
                        onStartNewSessionWithMode(if (yolo) AiPermissionMode.DEFAULT else AiPermissionMode.YOLO)
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionChoice(
    choice: SessionChoiceDto,
    codex: Boolean,
    active: Boolean,
    index: Int,
    count: Int,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mode = normalizePermissionModeKey(choice.value)
    val access = if (codex) CodexAccess.from(choice.value) else null
    val (icon, _, tint) = if (codex) codexAccessBadge(choice.value) else permissionModeShortBadge(choice.value)
    val label = choice.name.trim().ifEmpty { choice.value }
    val (title, detail) = when {
        access != null -> stringResource(access.title) to stringResource(access.detail)
        mode == "yolo" -> stringResource(R.string.ai_dangerous_mode_title) to ""
        mode == "custom" -> label to choice.value.takeUnless { it.equals(label, true) }.orEmpty()
        else -> {
            val (name, description) = permissionModeDisplay(choice.value)
            val useLabel = mode == "agent" && !label.equals(choice.value, true)
            (if (useLabel) label else name) to description
        }
    }
    ExpressiveGroupedRow(
        shape = groupedItemShape(index, count),
        modifier = Modifier.semantics { selected = active },
        containerColor = if (active) colors.primaryContainer else colors.surfaceContainer,
        onClick = onSelect,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ListLeadingIcon(icon, when {
                mode == "yolo" || access == CodexAccess.Full -> tint
                active -> colors.onPrimaryContainer
                else -> colors.onSurfaceVariant
            })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (detail.isNotBlank()) Text(
                    detail, style = MaterialTheme.typography.bodyMedium,
                    color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
            if (active) Icon(Icons.Rounded.Check, null, tint = colors.primary, modifier = Modifier.size(18.dp))
        }
    }
}
