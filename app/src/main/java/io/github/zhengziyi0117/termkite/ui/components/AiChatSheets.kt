package io.github.zhengziyi0117.termkite.ui.components

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.CodexModelChange
import io.github.zhengziyi0117.termkite.data.CodexModelState
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.CommandExecutionMode
import io.github.zhengziyi0117.termkite.data.GroupedModelFamily
import io.github.zhengziyi0117.termkite.data.HarnessCommandAdapter
import io.github.zhengziyi0117.termkite.data.HarnessSlashSpec
import io.github.zhengziyi0117.termkite.data.MessageTelemetryFormatter
import io.github.zhengziyi0117.termkite.data.ModelCatalogGrouper
import io.github.zhengziyi0117.termkite.data.RemoteFileEditorController
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredCommandDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredModelDto
import io.github.zhengziyi0117.termkite.nativecore.ModelChoiceDto
import io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto
import io.github.zhengziyi0117.termkite.nativecore.OrchestratorConfigDto
import io.github.zhengziyi0117.termkite.nativecore.QuotaBucketDto
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import kotlinx.coroutines.launch
import net.engawapg.lib.zoomable.rememberZoomState
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import io.github.zhengziyi0117.termkite.R
import net.engawapg.lib.zoomable.zoomable

data class ModelOption(
    val id: String,
    val label: String,
    val hint: String,
    val commandValue: String = id,
)

fun normalizePermissionModeKey(rawMode: String): String {
    val clean = rawMode.trim().lowercase().replace("_", "-")
    return when (clean) {
        "", "default", "standard" -> "default"
        "yolo", "bypass", "bypasspermissions", "never" -> "yolo"
        "auto", "full-auto", "auto-review" -> "auto"
        "accept-edits", "acceptedits" -> "accept-edits"
        "plan", "architect" -> "plan"
        "ask", "chat", "search" -> "ask"
        "agent", "code" -> "agent"
        else -> "custom"
    }
}

fun isYoloPermissionMode(rawMode: String): Boolean =
    normalizePermissionModeKey(rawMode) == "yolo"

@Composable
fun permissionModeDisplay(rawMode: String): Triple<String, String, Color> =
    when (normalizePermissionModeKey(rawMode)) {
        "yolo" -> Triple(stringResource(R.string.ai_dangerous_mode_short), stringResource(R.string.ai_allow_all_tools_and_commands), MaterialTheme.colorScheme.error)
        "auto" -> Triple(stringResource(R.string.ai_auto_approvals), stringResource(R.string.ai_approve_routine_edits_and_safe_commands_automatically), SemanticColors.Emerald)
        "plan" -> Triple(stringResource(R.string.ai_plan_mode), stringResource(R.string.ai_make_a_plan_without_editing_files), SemanticColors.Indigo)
        "ask" -> Triple(stringResource(R.string.ai_ask_mode), stringResource(R.string.ai_answers_only_no_file_changes_or_commands), SemanticColors.Emerald)
        "agent" -> Triple("Agent", stringResource(R.string.ai_can_edit_files_and_run_commands), SemanticColors.Indigo)
        "accept-edits" -> Triple(stringResource(R.string.ai_edit_files_automatically), stringResource(R.string.ai_approve_changes_to_workspace_files_automatically), SemanticColors.Violet)
        "custom" -> Triple(rawMode.trim(), "", MaterialTheme.colorScheme.primary)
        else -> Triple(stringResource(R.string.ai_standard_approvals), stringResource(R.string.ai_ask_before_each_action), SemanticColors.Indigo)
    }

@Composable
fun permissionModeShortBadge(rawMode: String): Triple<ImageVector, String, Color> =
    when (normalizePermissionModeKey(rawMode)) {
        "yolo" -> Triple(Icons.Rounded.Bolt, "YOLO", MaterialTheme.colorScheme.error)
        "plan" -> Triple(Icons.Rounded.Map, stringResource(R.string.ai_plan), SemanticColors.Indigo)
        "ask" -> Triple(Icons.Rounded.QuestionAnswer, stringResource(R.string.ai_ask), SemanticColors.Emerald)
        "agent" -> Triple(Icons.Rounded.Terminal, "Agent", SemanticColors.Indigo)
        "auto" -> Triple(Icons.Rounded.AutoAwesome, stringResource(R.string.ai_auto), SemanticColors.Emerald)
        "accept-edits" -> Triple(Icons.Rounded.Edit, stringResource(R.string.ai_edit_files_automatically), SemanticColors.Violet)
        "custom" -> Triple(Icons.Rounded.Tune, rawMode.trim(), MaterialTheme.colorScheme.primary)
        else -> Triple(Icons.Rounded.Security, stringResource(R.string.ai_default), SemanticColors.Indigo)
    }

fun mergeSlashCommands(
    agentKind: String,
    discovered: List<DiscoveredCommandDto>,
): List<HarnessSlashSpec> =
    HarnessCommandAdapter.mergeCatalog(AgentHarness.fromAgentKind(agentKind), discovered)

fun modelOptionsForAgent(
    agentKind: String,
    activeModel: String,
    discoveredLive: List<DiscoveredModelDto>,
    transcriptModels: List<String>,
    stringValue: (Int) -> String,
): List<ModelOption> {
    val seenIds = LinkedHashSet<String>()
    val seenLabels = LinkedHashSet<String>()
    val seenCanonical = LinkedHashSet<String>()
    val result = mutableListOf<ModelOption>()

    fun sourceHint(src: String): String = when (src) {
        "agy_cli" -> "agy models"
        "cursor_cli" -> "Cursor CLI"
        "cursor_acp" -> stringValue(R.string.ai_cursor_account)
        "codex_catalog" -> stringValue(R.string.ai_codex_folder)
        "claude_settings" -> stringValue(R.string.ai_claude_settings)
        "proxy_api" -> stringValue(R.string.ai_remote_api)
        else -> stringValue(R.string.ai_remote)
    }

    for (m in discoveredLive) {
        val rawId = m.id.trim()
        val normId = rawId.lowercase()
        if (normId.isBlank() || !seenIds.add(normId)) continue
        val label = m.label.trim().ifBlank { rawId }
        seenLabels.add(label.lowercase())
        ModelCatalogGrouper.canonicalModelKey(rawId).takeIf { it.isNotEmpty() }?.let(seenCanonical::add)
        ModelCatalogGrouper.canonicalModelKey(label).takeIf { it.isNotEmpty() }?.let(seenCanonical::add)
        result += ModelOption(
            id = rawId,
            label = label,
            hint = sourceHint(m.source),
            commandValue = rawId,
        )
    }

    val isAgy = AgentHarness.fromAgentKind(agentKind) == AgentHarness.AGY
    val hasDiscoveredOrchestrator = discoveredLive.any {
        ModelCatalogGrouper.isOrchestratorModel(it.id, it.label)
    }
    val extraCandidates = buildList {
        if (activeModel.isNotBlank()) add(activeModel)
        if (!(isAgy && discoveredLive.isNotEmpty())) {
            addAll(transcriptModels)
        }
    }

    for (m in extraCandidates) {
        val norm = m.trim()
        val lower = norm.lowercase()
        if (norm.isBlank()) continue
        if (ModelCatalogGrouper.isInternalWorkerModel(norm)) continue
        if (hasDiscoveredOrchestrator && ModelCatalogGrouper.isOrchestratorModel(norm, norm)) continue
        val canon = ModelCatalogGrouper.canonicalModelKey(norm)
        if (lower in seenIds || lower in seenLabels || (canon.isNotEmpty() && canon in seenCanonical)) continue
        seenIds.add(lower)
        seenLabels.add(lower)
        if (canon.isNotEmpty()) seenCanonical.add(canon)
        result.add(0, ModelOption(norm, norm, stringValue(R.string.ai_active), norm))
    }

    if (result.isEmpty()) {
        val kind = agentKind.lowercase()
        val fallbacks = when {
            kind.contains("agy") -> listOf(
                ModelOption("gemini-4-neon-high", "Gemini 4 Neon (High)", stringValue(R.string.ai_preset)),
                ModelOption("claude-opus-5-5-high", "Claude Opus 5.5 (High)", stringValue(R.string.ai_preset)),
                ModelOption("claude-sonnet-5-5-high", "Claude Sonnet 5.5 (High)", stringValue(R.string.ai_preset)),
            )
            kind.contains("claude") -> listOf(
                ModelOption("opus", "Claude Opus", stringValue(R.string.ai_preset), "opus"),
                ModelOption("sonnet", "Claude Sonnet", stringValue(R.string.ai_preset), "sonnet"),
                ModelOption("haiku", "Claude Haiku", stringValue(R.string.ai_preset), "haiku"),
            )
            kind.contains("codex") -> listOf(
                ModelOption("gpt-6.2-sol", "GPT-6.2 Sol", stringValue(R.string.ai_preset)),
                ModelOption("gpt-5.4", "GPT-5.4", stringValue(R.string.ai_preset)),
            )
            kind.contains("cursor") -> listOf(
                ModelOption("auto", "Auto (default)", stringValue(R.string.ai_preset)),
                ModelOption("composer-2.5", "Composer 2.5", stringValue(R.string.ai_preset)),
                ModelOption("claude-sonnet-5-thinking-high", "Claude Sonnet 5 1M Thinking", stringValue(R.string.ai_preset)),
                ModelOption("gpt-5.3-codex-high", "Codex 5.3 High", stringValue(R.string.ai_preset)),
            )
            else -> listOf(
                ModelOption("sonnet", "Sonnet", stringValue(R.string.ai_preset)),
                ModelOption("opus", "Opus", stringValue(R.string.ai_preset)),
            )
        }
        result.addAll(fallbacks)
    }
    return result
}

fun effectiveContextPercent(contextInfo: ChatContextInfoDto): Int {
    if (contextInfo.contextPercent >= 0) return contextInfo.contextPercent.coerceIn(0, 100)
    if (contextInfo.contextTokens > 0L && contextInfo.contextWindow > 0L) {
        return ((contextInfo.contextTokens * 100L) / contextInfo.contextWindow).toInt().coerceIn(0, 100)
    }
    return -1
}

fun formatTokenCount(tokens: Long): String = when {
    tokens <= 0L -> "0"
    tokens >= 1_000_000L -> String.format("%.2fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format("%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
}

fun formatByteSize(bytes: Long): String = when {
    bytes < 1024L -> "${bytes}B"
    bytes < 1024L * 1024L -> String.format("%.1fKB", bytes / 1024.0)
    else -> String.format("%.1fMB", bytes / (1024.0 * 1024.0))
}

/**
 * Picks the primary quota bucket relevant to the current active model (e.g. Gemini 5h or Claude 5h)
 * for compact top-bar display.
 */
fun pickHeadlineQuota(quotas: List<QuotaBucketDto>, activeModel: String): QuotaBucketDto? {
    if (quotas.isEmpty()) return null
    val lowerModel = activeModel.lowercase()
    val preferredGroup = when {
        lowerModel.contains("claude") || lowerModel.contains("gpt") -> "claude"
        else -> "gemini"
    }
    return quotas.firstOrNull {
        it.group.lowercase().contains(preferredGroup) && it.window == "5h"
    } ?: quotas.firstOrNull {
        it.group.lowercase().contains(preferredGroup)
    } ?: quotas.firstOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeControlSheet(
    agentName: String,
    currentPermissionMode: String,
    executionMode: String = currentPermissionMode,
    negotiatedModeOption: SessionOptionDto? = null,
    onDismiss: () -> Unit,
    onSendCommand: (String) -> Unit,
    onPrefillCommand: (String) -> Unit,
    onStartNewSessionWithMode: ((AiPermissionMode) -> Unit)? = null,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val effectiveCurrentRaw = negotiatedModeOption?.currentValue?.takeIf { it.isNotBlank() } ?: currentPermissionMode
    val normMode = normalizePermissionModeKey(effectiveCurrentRaw)
    val isYoloNow = normMode == "yolo"
    val codex = AgentHarness.fromAgentKind(agentName) == AgentHarness.CODEX
    val access = if (codex) CodexAccess.from(effectiveCurrentRaw) else null
    val (badgeIcon, _, _) = if (codex) codexAccessBadge(effectiveCurrentRaw) else permissionModeShortBadge(normMode)
    val (badge, desc, accent) = if (access != null) {
        val applied = CodexAccess.from(currentPermissionMode)
        val title = stringResource(access.title)
        val detail = if (applied != null && applied != access) {
            stringResource(R.string.codex_mode_pending, stringResource(applied.title), title)
        } else stringResource(access.detail)
        Triple(title, detail, if (access == CodexAccess.Full) cs.error else cs.primary)
    } else permissionModeDisplay(effectiveCurrentRaw)
    val lower = agentName.lowercase()

    data class ModeChoiceRow(
        val id: String,
        val icon: ImageVector,
        val badgeBg: Color,
        val badgeTint: Color,
        val title: String,
        val subtitle: String,
    )

    fun buildNegotiatedRow(value: String, displayName: String): ModeChoiceRow {
        if (codex) CodexAccess.from(value)?.let { mode ->
            val full = mode == CodexAccess.Full
            return ModeChoiceRow(value, mode.icon,
                if (full) cs.errorContainer else cs.primaryContainer,
                if (full) cs.onErrorContainer else cs.onPrimaryContainer,
                localized.getString(mode.title), localized.getString(mode.detail))
        }
        val key = normalizePermissionModeKey(value)
        val fallbackTitle = displayName.trim().ifBlank { value }
        return when (key) {
            "agent" -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.Terminal,
                badgeBg = cs.primaryContainer,
                badgeTint = cs.onPrimaryContainer,
                title = if (displayName.isNotBlank() && !displayName.equals(value, ignoreCase = true)) displayName else "Agent",
                subtitle = localized.getString(R.string.ai_can_edit_files_and_run_commands),
            )
            "plan" -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.Map,
                badgeBg = if (isDark) SemanticColors.IndigoDarkBg else SemanticColors.IndigoLightBg,
                badgeTint = SemanticColors.Indigo,
                title = localized.getString(R.string.ai_plan_mode),
                subtitle = localized.getString(R.string.ai_plan_first_then_act),
            )
            "ask" -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.QuestionAnswer,
                badgeBg = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                badgeTint = SemanticColors.Emerald,
                title = localized.getString(R.string.ai_ask),
                subtitle = localized.getString(R.string.ai_answers_only_no_file_changes_or_commands),
            )
            "accept-edits" -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.Edit,
                badgeBg = if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg,
                badgeTint = SemanticColors.Violet,
                title = localized.getString(R.string.ai_edit_files_automatically),
                subtitle = localized.getString(R.string.ai_approve_changes_to_workspace_files_automatically),
            )
            "auto" -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.AutoAwesome,
                badgeBg = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                badgeTint = SemanticColors.Emerald,
                title = localized.getString(R.string.ai_auto_approvals),
                subtitle = localized.getString(R.string.ai_approve_edits_and_safe_commands_automatically),
            )
            "yolo" -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.Bolt,
                badgeBg = cs.errorContainer,
                badgeTint = cs.onErrorContainer,
                title = localized.getString(R.string.ai_dangerous_mode_short),
                subtitle = localized.getString(R.string.ai_skip_all_approval_prompts),
            )
            "default" -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.Security,
                badgeBg = cs.primaryContainer,
                badgeTint = cs.onPrimaryContainer,
                title = localized.getString(R.string.ai_standard_approvals),
                subtitle = localized.getString(R.string.ai_ask_before_each_action),
            )
            else -> ModeChoiceRow(
                id = value,
                icon = Icons.Rounded.Tune,
                badgeBg = cs.surfaceContainerHighest,
                badgeTint = cs.onSurfaceVariant,
                title = fallbackTitle,
                subtitle = if (!fallbackTitle.equals(value, ignoreCase = true)) value else "",
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Pixel-aligned header matching the exact 14dp + 36dp + 12dp grid of every card row below
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetLeadingIconBadge(
                    icon = badgeIcon,
                    containerColor = accent.copy(alpha = 0.16f),
                    contentColor = accent,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = if (codex) Int.MAX_VALUE else 1,
                    )
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = if (codex) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (negotiatedModeOption != null && negotiatedModeOption.choices.isNotEmpty()) {
                val choices = negotiatedModeOption.choices.map { buildNegotiatedRow(it.value, it.name) }
                Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    choices.forEachIndexed { idx, choice ->
                        val active = choice.id == negotiatedModeOption.currentValue ||
                            (negotiatedModeOption.currentValue.isBlank() &&
                                normMode != "custom" &&
                                normalizePermissionModeKey(choice.id) == normMode)
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(idx, choices.size),
                            modifier = Modifier.semantics { selected = active },
                            containerColor = if (active) cs.primaryContainer else cs.surfaceContainer,
                            onClick = {
                                onDismiss()
                                onSendCommand("/mode ${choice.id}")
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SheetLeadingIconBadge(
                                    icon = choice.icon,
                                    containerColor = choice.badgeBg,
                                    contentColor = choice.badgeTint,
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = choice.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (active) cs.onPrimaryContainer else cs.onSurface,
                                        maxLines = if (codex) Int.MAX_VALUE else 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (choice.subtitle.isNotBlank()) {
                                        Text(
                                            text = choice.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (active) cs.onPrimaryContainer.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                                            maxLines = if (codex) Int.MAX_VALUE else 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (active) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (isYoloNow) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isDark) SemanticColors.CoralDarkBg else SemanticColors.CoralLightBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = localized.getString(R.string.ai_this_session_skips_approvals_all_tools_and_commands_run),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
            } else if (lower.contains("cursor")) {
                val execution = normalizePermissionModeKey(executionMode)
                val choices = listOf(
                    ModeChoiceRow(
                        id = "agent",
                        icon = Icons.Rounded.Terminal,
                        badgeBg = cs.primaryContainer,
                        badgeTint = cs.onPrimaryContainer,
                        title = "Agent",
                        subtitle = localized.getString(R.string.ai_can_edit_files_and_run_commands),
                    ),
                    ModeChoiceRow(
                        id = "plan",
                        icon = Icons.Rounded.Map,
                        badgeBg = if (isDark) SemanticColors.IndigoDarkBg else SemanticColors.IndigoLightBg,
                        badgeTint = SemanticColors.Indigo,
                        title = localized.getString(R.string.ai_plan),
                        subtitle = localized.getString(R.string.ai_make_a_plan_without_editing_files),
                    ),
                    ModeChoiceRow(
                        id = "ask",
                        icon = Icons.Rounded.QuestionAnswer,
                        badgeBg = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                        badgeTint = SemanticColors.Emerald,
                        title = localized.getString(R.string.ai_ask),
                        subtitle = localized.getString(R.string.ai_answers_only_no_file_changes_or_commands),
                    ),
                )
                Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    choices.forEachIndexed { idx, choice ->
                        val active = execution == choice.id
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(idx, choices.size),
                            containerColor = if (active) cs.primaryContainer else cs.surfaceContainer,
                            onClick = {
                                onDismiss()
                                onSendCommand("/mode ${choice.id}")
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SheetLeadingIconBadge(
                                    icon = choice.icon,
                                    containerColor = choice.badgeBg,
                                    contentColor = choice.badgeTint,
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = choice.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (active) cs.onPrimaryContainer else cs.onSurface,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = choice.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (active) cs.onPrimaryContainer.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (active) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (lower.contains("agy") || lower.contains("antigravity")) {
                val choices = buildList {
                    add(
                        ModeChoiceRow(
                            id = "default",
                            icon = Icons.Rounded.Security,
                            badgeBg = cs.primaryContainer,
                            badgeTint = cs.onPrimaryContainer,
                            title = localized.getString(R.string.ai_standard_approvals),
                            subtitle = localized.getString(R.string.ai_ask_before_each_action),
                        ),
                    )
                    if (lower.contains("agy") || lower.contains("antigravity")) {
                        add(
                            ModeChoiceRow(
                                id = "accept-edits",
                                icon = Icons.Rounded.Edit,
                                badgeBg = if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg,
                                badgeTint = SemanticColors.Violet,
                                title = localized.getString(R.string.ai_edit_files_automatically),
                                subtitle = localized.getString(R.string.ai_approve_changes_to_workspace_files_automatically),
                            ),
                        )
                    }
                    add(
                        ModeChoiceRow(
                            id = "auto",
                            icon = Icons.Rounded.AutoAwesome,
                            badgeBg = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                            badgeTint = SemanticColors.Emerald,
                            title = localized.getString(R.string.ai_auto_approvals),
                            subtitle = localized.getString(R.string.ai_approve_edits_and_safe_commands_automatically),
                        ),
                    )
                    add(
                        ModeChoiceRow(
                            id = "plan",
                            icon = Icons.Rounded.Map,
                            badgeBg = if (isDark) SemanticColors.IndigoDarkBg else SemanticColors.IndigoLightBg,
                            badgeTint = SemanticColors.Indigo,
                            title = localized.getString(R.string.ai_plan_mode),
                            subtitle = localized.getString(R.string.ai_plan_first_then_act),
                        ),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    choices.forEachIndexed { idx, choice ->
                        val active = normMode == choice.id
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(idx, choices.size),
                            containerColor = if (active) cs.primaryContainer else cs.surfaceContainer,
                            onClick = {
                                onDismiss()
                                onSendCommand("/mode ${choice.id}")
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SheetLeadingIconBadge(
                                    icon = choice.icon,
                                    containerColor = choice.badgeBg,
                                    contentColor = choice.badgeTint,
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = choice.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (active) cs.onPrimaryContainer else cs.onSurface,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = choice.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (active) cs.onPrimaryContainer.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (active) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (lower.contains("agy") || lower.contains("antigravity")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModeActionPill(
                        icon = Icons.Rounded.Map,
                        iconTint = SemanticColors.Indigo,
                        label = "/plan",
                        onClick = {
                            onDismiss()
                            onPrefillCommand("/plan ")
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ModeActionPill(
                        icon = Icons.Rounded.Bolt,
                        iconTint = SemanticColors.Amber,
                        label = "/boost",
                        onClick = {
                            onDismiss()
                            onPrefillCommand("/boost ")
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ModeActionPill(
                        icon = Icons.Rounded.Flag,
                        iconTint = SemanticColors.Emerald,
                        label = "/goal",
                        onClick = {
                            onDismiss()
                            onPrefillCommand("/goal ")
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (onStartNewSessionWithMode != null) {
                // Borderless compact alternate-mode launch row (aligned to exact 14dp + 36dp + 12dp grid)
                val targetMode = if (isYoloNow) AiPermissionMode.DEFAULT else AiPermissionMode.YOLO
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SheetLeadingIconBadge(
                            icon = if (isYoloNow) Icons.Rounded.Security else Icons.Rounded.Bolt,
                            containerColor = if (isYoloNow) {
                                cs.primaryContainer
                            } else if (isDark) {
                                SemanticColors.CoralDarkBg
                            } else {
                                SemanticColors.CoralLightBg
                            },
                            contentColor = if (isYoloNow) cs.onPrimaryContainer else SemanticColors.Coral,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (isYoloNow) localized.getString(R.string.ai_new_session_with_standard_approvals) else localized.getString(R.string.ai_new_yolo_session),
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = if (isYoloNow) localized.getString(R.string.ai_start_a_chat_that_asks_before_acting) else localized.getString(R.string.ai_skip_all_approval_prompts),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                onDismiss()
                                onStartNewSessionWithMode(targetMode)
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(localized.getString(R.string.ai_new), maxLines = 1, softWrap = false, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SheetLeadingIconBadge(
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun ModeActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = cs.secondaryContainer,
        modifier = modifier
            .height(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSecondaryContainer,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatContextSheet(
    agentName: String,
    source: String,
    contextInfo: ChatContextInfoDto,
    quotas: List<QuotaBucketDto>,
    loadingQuotas: Boolean,
    onRefreshQuotas: () -> Unit,
    onDismiss: () -> Unit,
    onRunSlashCommand: (String) -> Unit,
    onOpenGitDiff: () -> Unit,
    onOpenResumeHistory: () -> Unit,
    canPickModel: Boolean,
    onOpenModelPicker: () -> Unit,
) {
    val localized = LocalResources.current
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pct = effectiveContextPercent(contextInfo)
    val meterColor = when {
        pct >= 85 -> cs.error
        pct >= 60 -> SemanticColors.Amber
        else -> SemanticColors.Emerald
    }
    val resetCommand = HarnessCommandAdapter.primaryResetCommand(AgentHarness.fromAgentKind(agentName))
    val permBadge = if (source == "codex_app_server") {
        CodexAccess.from(contextInfo.permissionMode)?.let { stringResource(it.title) } ?: contextInfo.permissionMode
    } else permissionModeDisplay(contextInfo.permissionMode).first

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 40.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(localized.getString(R.string.ai_context_and_usage), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = contextInfo.modelLabel.ifBlank { contextInfo.model }.ifBlank { localized.getString(R.string.ai_current_session) },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = localized.getString(R.string.ai_refresh_quota),
                    enabled = !loadingQuotas,
                    onClick = onRefreshQuotas,
                )
                if (canPickModel) FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onOpenModelPicker()
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(localized.getString(R.string.ai_model), fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }

            // 1. Current Session: Context Window + Tokens + TPS
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(localized.getString(R.string.ai_current_session_context), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                            val usageKnown = pct >= 0 || contextInfo.contextTokens > 0L
                            val usageLine = when {
                                contextInfo.contextWindow > 0L && usageKnown ->
                                    "${formatTokenCount(contextInfo.contextTokens)} / ${formatTokenCount(contextInfo.contextWindow)}"
                                contextInfo.contextWindow > 0L ->
                                    localized.getString(R.string.ai_window_tokens_used_not_reported, formatTokenCount(contextInfo.contextWindow))
                                else -> ""
                            }
                            if (usageLine.isNotBlank()) {
                                Text(
                                    text = usageLine,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = when {
                                pct >= 0 -> "$pct%"
                                contextInfo.contextWindow > 0L -> formatTokenCount(contextInfo.contextWindow)
                                else -> "—"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = if (pct >= 0) meterColor else cs.onSurfaceVariant,
                        )
                    }
                    ExpressiveWavyProgress(
                        progress = if (pct >= 0) pct / 100f else 0f,
                        color = meterColor,
                        trackColor = cs.surfaceContainerHighest,
                    )
                    val avgTpsText = MessageTelemetryFormatter.formatTps(contextInfo.avgTokensPerSecond)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ContextStatChip(
                            label = localized.getString(R.string.ai_context),
                            value = if (contextInfo.contextTokens > 0) formatTokenCount(contextInfo.contextTokens) else "—",
                            modifier = Modifier.weight(1f),
                        )
                        ContextStatChip(
                            label = localized.getString(R.string.ai_total_output),
                            value = if (contextInfo.outputTokens > 0) formatTokenCount(contextInfo.outputTokens) else "—",
                            modifier = Modifier.weight(1f),
                        )
                        ContextStatChip(
                            label = localized.getString(R.string.ai_average_speed),
                            value = avgTpsText.ifBlank { "—" },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    val costText = MessageTelemetryFormatter.formatUsd(contextInfo.totalCostUsd)
                    val lastTpsText = MessageTelemetryFormatter.formatTps(contextInfo.lastTokensPerSecond)
                    if (contextInfo.totalInputTokens > 0L ||
                        contextInfo.cacheReadTokens > 0L ||
                        costText.isNotEmpty() ||
                        lastTpsText.isNotEmpty()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ContextStatChip(
                                label = localized.getString(R.string.ai_total_input),
                                value = if (contextInfo.totalInputTokens > 0) formatTokenCount(contextInfo.totalInputTokens) else "—",
                                modifier = Modifier.weight(1f),
                            )
                            ContextStatChip(
                                label = localized.getString(R.string.ai_cache_reads),
                                value = if (contextInfo.cacheReadTokens > 0) formatTokenCount(contextInfo.cacheReadTokens) else "—",
                                modifier = Modifier.weight(1f),
                            )
                            ContextStatChip(
                                label = if (costText.isNotEmpty()) localized.getString(R.string.ai_estimated_cost) else localized.getString(R.string.ai_recent_speed),
                                value = costText.ifBlank { lastTpsText.ifBlank { "—" } },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 2. Account Quota Section (separated from current session)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(localized.getString(R.string.ai_account_quota_remaining), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        if (loadingQuotas) {
                            ExpressiveLoadingIndicator(size = 20.dp, color = cs.primary)
                        } else if (quotas.isEmpty()) {
                            Text(
                                text = localized.getString(R.string.ai_check_with_usage),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        onDismiss()
                                        onRunSlashCommand("/usage")
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    if (quotas.isEmpty() && !loadingQuotas) {
                        Text(
                            text = localized.getString(R.string.ai_no_cached_quota_tap_refresh_or_run_usage),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    } else {
                        quotas.forEach { q ->
                            QuotaProgressRow(q)
                        }
                    }
                }
            }

            // 3. Compact Meta Info
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    ContextMetaRow(localized.getString(R.string.ai_permissions), permBadge)
                    val sourceLabel = when (source) {
                        "acp_daemon" -> "ACP"
                        "codex_app_server" -> "Codex App Server"
                        "claude_stream_json" -> "Claude Code"
                        "new_session" -> localized.getString(R.string.ai_waiting_for_the_first_message)
                        else -> source
                    }
                    ContextMetaRow(localized.getString(R.string.ai_message), localized.getString(R.string.ai_turns, contextInfo.turnCount, sourceLabel))
                    if (contextInfo.cwd.isNotBlank()) {
                        ContextMetaRow(localized.getString(R.string.ai_folder), contextInfo.cwd, monospace = true)
                    }
                    if (contextInfo.sessionId.isNotBlank()) {
                        val copySessionId = {
                            clipboard.setText(AnnotatedString(contextInfo.sessionId))
                            Toast.makeText(
                                context,
                                localized.getString(R.string.ai_session_id_copied),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = copySessionId)
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = localized.getString(R.string.ai_session),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.width(52.dp),
                            )
                            Text(
                                text = contextInfo.sessionId,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                color = cs.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = copySessionId,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCopy,
                                    contentDescription = localized.getString(R.string.ai_copy_session_id),
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 4. Clean single-line action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if ("compact" in contextInfo.supportedControls) ModeActionPill(
                    icon = Icons.Rounded.Compress,
                    label = localized.getString(R.string.ai_compact),
                    onClick = {
                        onDismiss()
                        onRunSlashCommand("/compact")
                    },
                    modifier = Modifier.weight(1f),
                )
                if ("reset" in contextInfo.supportedControls) ModeActionPill(
                    icon = Icons.Rounded.DeleteSweep,
                    label = localized.getString(R.string.ai_new_session),
                    onClick = {
                        onDismiss()
                        onRunSlashCommand(resetCommand)
                    },
                    modifier = Modifier.weight(1f),
                )
                ModeActionPill(
                    icon = Icons.Rounded.Code,
                    label = "Diff",
                    onClick = {
                        onDismiss()
                        onOpenGitDiff()
                    },
                    modifier = Modifier.weight(1f),
                )
                if ("history" in contextInfo.supportedControls) ModeActionPill(
                    icon = Icons.Rounded.History,
                    label = localized.getString(R.string.ai_history),
                    onClick = {
                        onDismiss()
                        onOpenResumeHistory()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuotaProgressRow(quota: QuotaBucketDto) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val rem = quota.remainingPercent.coerceIn(0, 100)
    val barColor = when {
        rem <= 15 -> cs.error
        rem <= 35 -> SemanticColors.Amber
        else -> SemanticColors.Emerald
    }
    val winLabel = when (quota.window.lowercase()) {
        "5h" -> localized.getString(R.string.ai_5_hours)
        "weekly" -> localized.getString(R.string.ai_weekly_quota)
        "daily" -> localized.getString(R.string.ai_daily_quota)
        "cycle" -> localized.getString(R.string.ai_this_period)
        else -> quota.window
    }
    val resetText = if (quota.resetAt.isBlank()) localized.getString(R.string.ai_full) else localized.getString(R.string.ai_resets, quota.resetAt)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "${quota.group} · $winLabel",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = resetText,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = "$rem%",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                color = barColor,
                maxLines = 1,
            )
        }
        ExpressiveWavyProgress(
            progress = rem / 100f,
            color = barColor,
            trackColor = cs.surfaceContainerHighest,
        )
    }
}

@Composable
private fun ContextStatChip(label: String, value: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                color = cs.onSurface,
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ContextMetaRow(label: String, value: String, monospace: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(52.dp),
        )
        Text(
            text = value,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontSize = if (monospace) 11.5.sp else 13.sp,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    agentName: String,
    activeModel: String,
    activeEffort: String = "",
    activeFastMode: Boolean = false,
    codexModel: CodexModelState? = null,
    cliVersion: String = "",
    orchestratorConfig: OrchestratorConfigDto = OrchestratorConfigDto(),
    isSessionWorking: Boolean = false,
    discoveredLive: List<DiscoveredModelDto>,
    transcriptModels: List<String>,
    modelChoices: List<ModelChoiceDto> = emptyList(),
    sessionOptions: List<SessionOptionDto> = emptyList(),
    strictNegotiated: Boolean = false,
    loadingCapabilities: Boolean,
    onRefreshCapabilities: () -> Unit,
    onDismiss: () -> Unit,
    onSelectModelCommand: (command: String, displayLabel: String) -> Unit,
    onSelectEffort: (String) -> Unit = {},
    onToggleFastMode: (Boolean) -> Unit = {},
    onSelectSessionOption: (id: String, value: String) -> Unit = { _, _ -> },
    onApplyOrchestratorConfig: suspend (planner: ModelOption, executor: ModelOption) -> Result<Unit> = { _, _ ->
        Result.failure(IllegalStateException("Orchestrator role config not supported"))
    },
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val localeTags = LocalConfiguration.current.locales.toLanguageTags()
    val harness = remember(agentName) { AgentHarness.fromAgentKind(agentName) }
    val options = remember(agentName, activeModel, discoveredLive, transcriptModels, modelChoices, strictNegotiated, localeTags) {
        if (strictNegotiated || modelChoices.isNotEmpty()) {
            modelChoices.map { choice ->
                ModelOption(
                    id = choice.id,
                    label = choice.label.ifBlank { choice.id },
                    hint = "",
                    commandValue = choice.id,
                )
            }
        } else {
            modelOptionsForAgent(agentName, activeModel, discoveredLive, transcriptModels, localized::getString)
        }
    }
    val families = remember(options, agentName) {
        ModelCatalogGrouper.groupModels(options, agentName)
    }
    val detectedEffort = codexModel?.effort ?: remember(activeEffort, activeModel) {
        activeEffort.ifBlank { ModelCatalogGrouper.extractEffortFromModel(activeModel).orEmpty() }
    }

    var customModel by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var reasoningEffort by remember(activeModel, detectedEffort) { mutableStateOf(detectedEffort) }
    val fastEnabled = activeFastMode
    var familyFilter by remember { mutableStateOf("all") }

    val isCodex = harness == AgentHarness.CODEX
    val isAgy = ModelCatalogGrouper.isAgyAgent(agentName)
    val isClaude = harness == AgentHarness.CLAUDE
    val isCursor = harness == AgentHarness.CURSOR
    val effortSessionOption = remember(sessionOptions) {
        sessionOptions.firstOrNull {
            it.id.equals("thought_level", ignoreCase = true) ||
                it.category.equals("thought_level", ignoreCase = true) ||
                it.id.equals("reasoning_effort", ignoreCase = true) ||
                it.category.equals("reasoning_effort", ignoreCase = true) ||
                it.id.equals("effort", ignoreCase = true)
        }
    }
    val codexEffortOption = remember(sessionOptions, isCodex) {
        if (isCodex) sessionOptions.firstOrNull { it.id == "effort" && it.choices.isNotEmpty() } else null
    }
    val codexTierOption = remember(sessionOptions, isCodex) {
        if (isCodex) sessionOptions.firstOrNull { it.id == "service_tier" && it.choices.isNotEmpty() } else null
    }
    val supportsFastToggle = if (strictNegotiated) {
        isCodex && codexTierOption != null
    } else {
        isClaude || isCodex
    }
    val negotiatedParameters = remember(sessionOptions, isCodex) {
        if (isCodex) {
            emptyList()
        } else {
            sessionOptions.filter { opt ->
                opt.id.isNotBlank() &&
                    !opt.id.equals("mode", ignoreCase = true) &&
                    !opt.category.equals("mode", ignoreCase = true) &&
                    opt.choices.isNotEmpty()
            }
        }
    }

    val activeFamily = remember(families, activeModel) {
        families.firstOrNull { ModelCatalogGrouper.isFamilySelected(it, activeModel) }
    }
    val roleCandidates = remember(families, orchestratorConfig.planner, orchestratorConfig.executor, effortSessionOption) {
        ModelCatalogGrouper.resolveOrchestratorRoles(
            families = families,
            configuredPlanner = orchestratorConfig.planner,
            configuredExecutor = orchestratorConfig.executor,
            effortChoices = effortSessionOption?.choices.orEmpty().map { it.value to it.name },
        )
    }
    val effectiveSupportsRoleConfig = orchestratorConfig.supportsRoleConfig ||
        ModelCatalogGrouper.agyVersionSupportsOrchestratorRoles(cliVersion)
    val supportsAgyRoleEditor = isAgy &&
        effectiveSupportsRoleConfig &&
        families.any { it.isOrchestrator } &&
        roleCandidates.plannerFamilies.isNotEmpty() &&
        roleCandidates.executorFamilies.isNotEmpty()

    var editingOrchestrator by remember(activeFamily?.isOrchestrator, supportsAgyRoleEditor) {
        mutableStateOf(supportsAgyRoleEditor && activeFamily?.isOrchestrator == true)
    }
    var selectedPlanner by remember(roleCandidates.activePlanner?.id) {
        mutableStateOf(roleCandidates.activePlanner)
    }
    var selectedExecutor by remember(roleCandidates.activeExecutor?.id) {
        mutableStateOf(roleCandidates.activeExecutor)
    }
    var savingOrchestrator by remember { mutableStateOf(false) }
    var orchestratorError by remember { mutableStateOf<String?>(null) }

    val filteredFamilies = remember(families, search, familyFilter, isCursor) {
        val q = search.trim().lowercase()
        families.filter { fam ->
            val cursorGroup = ModelCatalogGrouper.cursorCatalogGroup(
                fam.standaloneOption?.id ?: fam.variants.firstOrNull()?.option?.id.orEmpty(),
                fam.displayName,
            )
            val filterMatch = when (familyFilter) {
                "gemini" -> if (isCursor) cursorGroup == "gemini" else fam.brandKey == "gemini" && !fam.isOrchestrator
                "orchestrator" -> fam.isOrchestrator
                "claude" -> if (isCursor) cursorGroup == "claude" else fam.brandKey == "claude"
                "auto", "composer", "grok", "gpt" -> cursorGroup == familyFilter
                else -> true
            }
            val queryMatch = q.isEmpty() ||
                fam.displayName.lowercase().contains(q) ||
                fam.familyKey.lowercase().contains(q) ||
                fam.variants.any { it.option.id.lowercase().contains(q) || it.option.label.lowercase().contains(q) } ||
                (fam.standaloneOption?.id?.lowercase()?.contains(q) == true)
            filterMatch && queryMatch
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (families.isNotEmpty()) Modifier.fillMaxHeight(0.84f) else Modifier)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 36.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(localized.getString(R.string.ai_model_and_reasoning), style = MaterialTheme.typography.titleLarge)
                    val cursorContext = sessionOptions.firstOrNull { it.id == "context" }?.currentValue.orEmpty()
                    val cursorName = modelChoices.firstOrNull { it.id.equals(activeModel, ignoreCase = true) }?.label
                        ?: activeModel
                    val summary = when {
                        codexModel != null -> codexModel.summary()
                        isCursor -> ModelCatalogGrouper.formatCursorModelSummary(
                            label = cursorName,
                            effort = reasoningEffort,
                            contextSize = cursorContext,
                            fast = fastEnabled,
                        )
                        else -> ModelCatalogGrouper.formatCompactHeaderModel(
                            activeModel = activeModel,
                            activeEffort = reasoningEffort,
                            fastMode = fastEnabled,
                            orchestratorPlanner = orchestratorConfig.planner,
                        )
                    }
                    Text(
                        text = summary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = localized.getString(R.string.ai_refresh),
                    enabled = !loadingCapabilities,
                    onClick = onRefreshCapabilities,
                )
            }

            // Context-aware Reasoning Effort & Fast Mode controls for harnesses with separate options.
            // Agy effort is encoded per model card (`Low / Med / High / xHigh`) rather than `/effort`.
            val effortOptions = when {
                isCodex && codexEffortOption != null -> codexEffortOption.choices.map { c ->
                    SegmentedOption(c.value, ModelCatalogGrouper.effortDisplayLabel(c.value))
                }
                isCodex && !strictNegotiated -> listOf(
                    SegmentedOption("", localized.getString(R.string.ai_default)),
                    SegmentedOption("low", "Low"),
                    SegmentedOption("medium", "Med"),
                    SegmentedOption("high", "High"),
                    SegmentedOption("xhigh", "xHigh"),
                )
                isClaude && !strictNegotiated -> listOf(
                    SegmentedOption("low", "Low"),
                    SegmentedOption("medium", "Med"),
                    SegmentedOption("high", "High"),
                    SegmentedOption("xhigh", "xHigh"),
                    SegmentedOption("max", "Max"),
                )
                else -> emptyList()
            }
            val showTopControlCard = effortOptions.isNotEmpty() || supportsFastToggle
            if (showTopControlCard) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (effortOptions.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = localized.getString(R.string.ai_reasoning_effort),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant,
                                )
                                if (isCodex && reasoningEffort != detectedEffort && activeModel.isNotBlank()) {
                                    Surface(
                                        shape = CircleShape,
                                        color = cs.primaryContainer,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                val cmd = if (reasoningEffort.isBlank()) {
                                                    "/model $activeModel"
                                                } else {
                                                    CodexModelChange(effort = reasoningEffort).command
                                                }
                                                onDismiss()
                                                onSelectModelCommand(cmd, activeModel)
                                            },
                                    ) {
                                        Text(
                                            text = localized.getString(R.string.ai_apply_to_current_model),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                } else if (reasoningEffort.isNotBlank()) {
                                    Text(
                                        text = ModelCatalogGrouper.effortDisplayLabel(reasoningEffort),
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        color = cs.primary,
                                    )
                                }
                            }

                            ExpressiveSegmentedGroup(
                                options = effortOptions,
                                selected = reasoningEffort,
                                onSelect = { level ->
                                    when {
                                        isClaude -> {
                                            reasoningEffort = level
                                            onDismiss()
                                            onSelectEffort(level)
                                        }
                                        isCodex -> {
                                            reasoningEffort = level
                                        }
                                    }
                                },
                                height = 34.dp,
                            )
                        }

                        if (supportsFastToggle) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        val next = !fastEnabled
                                        onDismiss()
                                        onToggleFastMode(next)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(SemanticColors.Amber.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = SemanticColors.Amber,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = localized.getString(R.string.ai_fast_mode),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = if (isCodex) localized.getString(R.string.ai_prioritize_low_latency) else localized.getString(R.string.ai_prioritize_low_latency_fast),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = fastEnabled,
                                    onCheckedChange = { next ->
                                        onDismiss()
                                        onToggleFastMode(next)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (negotiatedParameters.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        negotiatedParameters.forEach { opt ->
                            val isBoolFast = opt.id.equals("fast", ignoreCase = true) && opt.choices.size == 2 &&
                                opt.choices.any { it.value.equals("true", true) || it.value.equals("on", true) } &&
                                opt.choices.any { it.value.equals("false", true) || it.value.equals("off", true) }
                            if (isBoolFast) {
                                val onChoice = opt.choices.first { it.value.equals("true", true) || it.value.equals("on", true) }
                                val offChoice = opt.choices.first { it.value.equals("false", true) || it.value.equals("off", true) }
                                val checked = opt.currentValue.equals(onChoice.value, ignoreCase = true)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            onDismiss()
                                            onSelectSessionOption(opt.id, if (checked) offChoice.value else onChoice.value)
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(SemanticColors.Amber.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Rounded.Bolt,
                                            contentDescription = null,
                                            tint = SemanticColors.Amber,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = opt.name.ifBlank { localized.getString(R.string.ai_fast_mode) },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = cs.onSurface,
                                        )
                                        Text(
                                            text = localized.getString(R.string.ai_prioritize_low_latency),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = checked,
                                        onCheckedChange = { next ->
                                            onDismiss()
                                            onSelectSessionOption(opt.id, if (next) onChoice.value else offChoice.value)
                                        },
                                    )
                                }
                            } else if (opt.choices.size in 2..5 && opt.choices.all { it.name.ifBlank { it.value }.length <= 14 }) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = opt.name.ifBlank { opt.id },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                    ExpressiveSegmentedGroup(
                                        options = opt.choices.map { choice ->
                                            SegmentedOption(choice.value, choice.name.ifBlank { choice.value })
                                        },
                                        selected = opt.currentValue,
                                        onSelect = { value ->
                                            if (value != opt.currentValue) {
                                                onDismiss()
                                                onSelectSessionOption(opt.id, value)
                                            }
                                        },
                                        height = 34.dp,
                                    )
                                }
                            } else {
                                var expanded by remember(opt.id, opt.choices) { mutableStateOf(false) }
                                val chosen = opt.choices.firstOrNull { it.value == opt.currentValue }
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Surface(
                                        onClick = { expanded = true },
                                        shape = RoundedCornerShape(14.dp),
                                        color = cs.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = opt.name.ifBlank { opt.id },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = cs.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = chosen?.name?.ifBlank { chosen.value } ?: opt.currentValue.ifBlank { "—" },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = cs.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = cs.onSurfaceVariant)
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = expanded,
                                        onDismissRequest = { expanded = false },
                                        modifier = Modifier.heightIn(max = 320.dp),
                                    ) {
                                        opt.choices.forEach { choice ->
                                            DropdownMenuItem(
                                                text = { Text(choice.name.ifBlank { choice.value }) },
                                                onClick = {
                                                    expanded = false
                                                    if (choice.value != opt.currentValue) {
                                                        onDismiss()
                                                        onSelectSessionOption(opt.id, choice.value)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isCursor && families.size > 6) {
                val filterItems = buildList {
                    add("all" to localized.getString(R.string.ai_all))
                    val present = families.map { fam ->
                        ModelCatalogGrouper.cursorCatalogGroup(
                            fam.standaloneOption?.id ?: fam.variants.firstOrNull()?.option?.id.orEmpty(),
                            fam.displayName,
                        )
                    }.toSet()
                    listOf(
                        "auto" to "Auto",
                        "composer" to "Composer",
                        "claude" to "Claude",
                        "gpt" to "GPT",
                        "gemini" to "Gemini",
                        "grok" to "Grok",
                    ).filter { (key, _) -> key in present }.forEach { add(it) }
                }
                if (filterItems.size > 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        filterItems.forEach { (key, label) ->
                            val selected = familyFilter == key
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
                                    .clickable { familyFilter = key }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (isAgy) {
                val hasGemini = families.any { it.brandKey == "gemini" && !it.isOrchestrator }
                val hasOrch = families.any { it.isOrchestrator }
                val hasClaude = families.any { it.brandKey == "claude" }
                val filterItems = buildList {
                    add("all" to localized.getString(R.string.ai_all))
                    if (hasGemini) add("gemini" to "Gemini")
                    if (hasOrch) add("orchestrator" to "Orchestrator")
                    if (hasClaude) add("claude" to "Claude")
                }
                if (filterItems.size > 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        filterItems.forEach { (key, label) ->
                            val selected = familyFilter == key
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
                                    .clickable {
                                        familyFilter = key
                                        if (key == "orchestrator" && supportsAgyRoleEditor) {
                                            editingOrchestrator = true
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (families.size > 8) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text(localized.getString(R.string.ai_search_models)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (families.isEmpty() && negotiatedParameters.isEmpty() && !showTopControlCard) {
                Text(
                    text = localized.getString(R.string.acp_no_options),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else if (families.isNotEmpty()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                ) {
                if (supportsAgyRoleEditor && editingOrchestrator) {
                    item(key = "agy_orchestrator_role_editor") {
                        AgyOrchestratorConfigCard(
                            cliVersion = cliVersion,
                            plannerFamilies = roleCandidates.plannerFamilies,
                            executorFamilies = roleCandidates.executorFamilies,
                            selectedPlanner = selectedPlanner,
                            selectedExecutor = selectedExecutor,
                            saving = savingOrchestrator,
                            isSessionWorking = isSessionWorking,
                            errorMessage = orchestratorError,
                            onSelectPlanner = { opt ->
                                orchestratorError = null
                                selectedPlanner = opt
                            },
                            onSelectExecutor = { opt ->
                                orchestratorError = null
                                selectedExecutor = opt
                            },
                            onCollapse = if (familyFilter != "orchestrator") {
                                { editingOrchestrator = false }
                            } else {
                                null
                            },
                            onApply = {
                                val plannerOpt = selectedPlanner ?: return@AgyOrchestratorConfigCard
                                val executorOpt = selectedExecutor ?: return@AgyOrchestratorConfigCard
                                if (savingOrchestrator) return@AgyOrchestratorConfigCard
                                savingOrchestrator = true
                                orchestratorError = null
                                scope.launch {
                                    val result = onApplyOrchestratorConfig(plannerOpt, executorOpt)
                                    savingOrchestrator = false
                                    if (result.isSuccess) {
                                        onDismiss()
                                    } else {
                                        orchestratorError = result.exceptionOrNull()?.message
                                            ?.takeIf { it.isNotBlank() }
                                            ?: localized.getString(R.string.ai_could_not_save_orchestrator_settings)
                                    }
                                }
                            },
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                }

                itemsIndexed(filteredFamilies, key = { _, f -> f.familyKey }) { idx, family ->
                    val isSelected = ModelCatalogGrouper.isFamilySelected(family, activeModel)
                    val activeVariant = ModelCatalogGrouper.findActiveVariant(family, activeModel)
                    val defaultOption = ModelCatalogGrouper.pickBestVariant(family, reasoningEffort)
                    val isRoleConfigurableOrch = family.isOrchestrator && supportsAgyRoleEditor
                    val rowSubtitle = if (isRoleConfigurableOrch) {
                        val pLabel = selectedPlanner?.label ?: roleCandidates.activePlanner?.label
                        val eLabel = selectedExecutor?.label ?: roleCandidates.activeExecutor?.label
                        if (!pLabel.isNullOrBlank() && !eLabel.isNullOrBlank()) {
                            localized.getString(R.string.ai_planner_executor, pLabel, eLabel)
                        } else {
                            localized.getString(R.string.ai_planner_executor_8382c1)
                        }
                    } else if (family.isOrchestrator && isAgy && !supportsAgyRoleEditor) {
                        if (cliVersion.isNotBlank()) localized.getString(R.string.ai_preset_aliases_agy_v, cliVersion) else localized.getString(R.string.ai_preset_aliases_from_agy_models)
                    } else {
                        family.subtitle
                    }

                    ExpressiveGroupedRow(
                        shape = groupedItemShape(idx, filteredFamilies.size),
                        containerColor = if (isSelected) cs.primaryContainer else cs.surfaceContainer,
                        onClick = {
                            if (isRoleConfigurableOrch) {
                                editingOrchestrator = true
                                scope.launch { listState.animateScrollToItem(0) }
                                return@ExpressiveGroupedRow
                            }
                            val chosen = defaultOption ?: return@ExpressiveGroupedRow
                            val cmd = if (isCodex) {
                                CodexModelChange(model = chosen.commandValue, effort = reasoningEffort).command
                            } else {
                                "/model ${chosen.commandValue}"
                            }
                            onDismiss()
                            onSelectModelCommand(cmd, chosen.label)
                        },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(28.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AgentBrandGlyph(
                                        agentKind = family.brandKey,
                                        size = 20.dp,
                                        preferColor = !isSelected,
                                        tintOverride = if (isSelected) cs.onPrimaryContainer else null,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = family.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (isSelected) cs.onPrimaryContainer else cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (family.isFastModel) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(SemanticColors.Amber.copy(alpha = 0.16f))
                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                            ) {
                                                Text(
                                                    text = "Fast",
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = SemanticColors.Amber,
                                                )
                                            }
                                        }
                                    }
                                    if (rowSubtitle.isNotBlank()) {
                                        Text(
                                            text = rowSubtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    } else if (!family.hasEffortVariants) {
                                        val singleId = family.standaloneOption?.id.orEmpty()
                                        if (singleId.isNotBlank() && !singleId.equals(family.displayName, ignoreCase = true)) {
                                            Text(
                                                text = singleId,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = if (isSelected) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (isRoleConfigurableOrch) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected) cs.surface.copy(alpha = 0.55f) else cs.surfaceContainerHighest,
                                    ) {
                                        Text(
                                            text = if (editingOrchestrator) localized.getString(R.string.ai_editing) else localized.getString(R.string.ai_settings),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                } else if (isSelected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = localized.getString(R.string.ai_current_model),
                                        tint = cs.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            if (family.hasEffortVariants && !isRoleConfigurableOrch) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 38.dp)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    family.variants.forEach { variant ->
                                        val variantActive = activeVariant?.effortKey == variant.effortKey
                                        val pillBg = when {
                                            variantActive -> cs.primary
                                            isSelected -> cs.surface.copy(alpha = 0.55f)
                                            else -> cs.surfaceContainerHighest
                                        }
                                        val pillFg = when {
                                            variantActive -> cs.onPrimary
                                            isSelected -> cs.onPrimaryContainer
                                            else -> cs.onSurfaceVariant
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(pillBg)
                                                .clickable {
                                                    onDismiss()
                                                    onSelectModelCommand(
                                                        "/model ${variant.option.commandValue}",
                                                        variant.option.label,
                                                    )
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                text = variant.effortLabel,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = if (variantActive) FontWeight.Bold else FontWeight.Medium,
                                                fontSize = 11.sp,
                                                color = pillFg,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }

            if (!strictNegotiated) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = customModel,
                        onValueChange = { customModel = it },
                        placeholder = { Text(localized.getString(R.string.ai_custom_model_id)) },
                        singleLine = true,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = if (isCodex) CodexModelChange.validModelId(customModel.trim()) else customModel.isNotBlank(),
                        onClick = {
                            val target = customModel.trim()
                            val cmd = if (isCodex) {
                                CodexModelChange(model = target, effort = reasoningEffort).command
                            } else {
                                "/model $target"
                            }
                            onDismiss()
                            onSelectModelCommand(cmd, target)
                        },
                        shape = CircleShape,
                    ) {
                        Text(localized.getString(R.string.ai_apply), maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun AgyOrchestratorConfigCard(
    cliVersion: String,
    plannerFamilies: List<GroupedModelFamily>,
    executorFamilies: List<GroupedModelFamily>,
    selectedPlanner: ModelOption?,
    selectedExecutor: ModelOption?,
    saving: Boolean,
    isSessionWorking: Boolean,
    errorMessage: String?,
    onSelectPlanner: (ModelOption) -> Unit,
    onSelectExecutor: (ModelOption) -> Unit,
    onCollapse: (() -> Unit)?,
    onApply: () -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val isSingleModelPair = selectedPlanner != null &&
        selectedExecutor != null &&
        selectedPlanner.id.equals(selectedExecutor.id, ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = localized.getString(R.string.ai_orchestrator_two_models),
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (cliVersion.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerHighest,
                    ) {
                        Text(
                            text = "agy $cliVersion",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                if (onCollapse != null) {
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = !saving, onClick = onCollapse),
                    ) {
                        Text(
                            text = localized.getString(R.string.ai_collapse),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            OrchestratorRoleSelectorBlock(
                roleTitle = localized.getString(R.string.ai_planner_planning_and_review),
                families = plannerFamilies,
                selectedOption = selectedPlanner,
                enabled = !saving,
                onSelect = onSelectPlanner,
            )

            OrchestratorRoleSelectorBlock(
                roleTitle = localized.getString(R.string.ai_executor_search_and_execution),
                families = executorFamilies,
                selectedOption = selectedExecutor,
                enabled = !saving,
                onSelect = onSelectExecutor,
            )

            if (selectedPlanner != null && selectedExecutor != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (isSingleModelPair) {
                            localized.getString(R.string.ai_same_model_and_effort_running_alone, selectedPlanner.label)
                        } else {
                            localized.getString(R.string.ai_plan_with_execute_with, selectedPlanner.label, selectedExecutor.label)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }

            if (isSessionWorking) {
                Text(
                    text = localized.getString(R.string.ai_orchestrator_saved_next_turn),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.error,
                )
            }

            Button(
                enabled = !saving && selectedPlanner != null && selectedExecutor != null,
                onClick = onApply,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (saving) {
                    ExpressiveLoadingIndicator(size = 18.dp, color = cs.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(localized.getString(R.string.ai_writing_remote_settings), maxLines = 1, softWrap = false)
                } else {
                    Text(
                        text = if (isSingleModelPair) localized.getString(R.string.ai_use_one_model) else localized.getString(R.string.ai_apply_orchestrator_settings),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun OrchestratorRoleSelectorBlock(
    roleTitle: String,
    families: List<GroupedModelFamily>,
    selectedOption: ModelOption?,
    enabled: Boolean,
    onSelect: (ModelOption) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val activeFamily = remember(families, selectedOption?.id) {
        val target = selectedOption?.id.orEmpty()
        families.firstOrNull { fam ->
            target.isNotBlank() && (
                fam.variants.any { ModelCatalogGrouper.matchesActiveModel(it.option, target) } ||
                    fam.standaloneOption?.let { ModelCatalogGrouper.matchesActiveModel(it, target) } == true
                )
        } ?: families.firstOrNull()
    }
    val activeVariant = remember(activeFamily, selectedOption?.id) {
        val target = selectedOption?.id.orEmpty()
        activeFamily?.variants?.firstOrNull { ModelCatalogGrouper.matchesActiveModel(it.option, target) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = roleTitle,
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
            )
            if (activeVariant != null) {
                Text(
                    text = activeVariant.effortLabel,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = cs.primary,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            families.forEach { fam ->
                val famSelected = activeFamily?.familyKey == fam.familyKey
                Surface(
                    shape = CircleShape,
                    color = if (famSelected) cs.primaryContainer else cs.surfaceContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = enabled) {
                            val currentEffort = activeVariant?.effortKey.orEmpty()
                            val nextOpt = fam.variants.firstOrNull { it.effortKey == currentEffort }?.option
                                ?: ModelCatalogGrouper.pickOrchestratorRoleDefaultVariant(fam)
                            if (nextOpt != null) {
                                onSelect(nextOpt)
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AgentBrandGlyph(
                            agentKind = fam.brandKey,
                            size = 15.dp,
                            preferColor = !famSelected,
                            tintOverride = if (famSelected) cs.onPrimaryContainer else null,
                        )
                        Text(
                            text = fam.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (famSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (famSelected) cs.onPrimaryContainer else cs.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (activeFamily != null && activeFamily.hasEffortVariants) {
            ExpressiveSegmentedGroup(
                options = activeFamily.variants.map { SegmentedOption(it.effortKey, it.effortLabel) },
                selected = activeVariant?.effortKey.orEmpty(),
                onSelect = { effortKey ->
                    if (!enabled) return@ExpressiveSegmentedGroup
                    val matched = activeFamily.variants.firstOrNull { it.effortKey == effortKey }?.option
                    if (matched != null) {
                        onSelect(matched)
                    }
                },
                height = 32.dp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlashCommandSheet(
    agentName: String,
    commands: List<HarnessSlashSpec>,
    loadingCapabilities: Boolean,
    onRefreshCapabilities: () -> Unit,
    onDismiss: () -> Unit,
    onSelectCommand: (HarnessSlashSpec) -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val filtered = remember(commands, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) commands else commands.filter {
            it.command.lowercase().contains(q) ||
                it.title.lowercase().contains(q) ||
                it.description.lowercase().contains(q) ||
                it.category.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.8f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 36.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(localized.getString(R.string.ai_commands_and_skills), style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = localized.getString(R.string.ai_native_controls_and_ai_skills),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = localized.getString(R.string.ai_refresh),
                    enabled = !loadingCapabilities,
                    onClick = onRefreshCapabilities,
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(localized.getString(R.string.ai_search_commands_or_skills)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
            ) {
                itemsIndexed(filtered, key = { _, s -> s.command }) { idx, spec ->
                    val badgeBg = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> cs.primaryContainer
                        CommandExecutionMode.SILENT_CONTROL -> cs.secondaryContainer
                        CommandExecutionMode.PROMPT_TEMPLATE, CommandExecutionMode.AI_PROMPT -> cs.tertiaryContainer
                    }
                    val badgeFg = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> cs.onPrimaryContainer
                        CommandExecutionMode.SILENT_CONTROL -> cs.onSecondaryContainer
                        CommandExecutionMode.PROMPT_TEMPLATE, CommandExecutionMode.AI_PROMPT -> cs.onTertiaryContainer
                    }
                    val actionIcon = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> Icons.Rounded.Tune
                        CommandExecutionMode.SILENT_CONTROL -> Icons.Rounded.Bolt
                        CommandExecutionMode.PROMPT_TEMPLATE -> Icons.Rounded.Edit
                        CommandExecutionMode.AI_PROMPT -> Icons.Rounded.AutoAwesome
                    }
                    val actionTint = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> cs.primary
                        CommandExecutionMode.SILENT_CONTROL -> SemanticColors.Emerald
                        CommandExecutionMode.PROMPT_TEMPLATE -> cs.onSurfaceVariant
                        CommandExecutionMode.AI_PROMPT -> SemanticColors.Indigo
                    }

                    ExpressiveGroupedRow(
                        shape = groupedItemShape(idx, filtered.size),
                        onClick = {
                            onDismiss()
                            onSelectCommand(spec)
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(badgeBg)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = spec.command,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = badgeFg,
                                    maxLines = 1,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = spec.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Text(
                                        text = spec.category,
                                        fontSize = 10.sp,
                                        color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                                        maxLines = 1,
                                    )
                                }
                                if (spec.description.isNotBlank()) {
                                    Text(
                                        text = spec.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Icon(
                                imageVector = actionIcon,
                                contentDescription = null,
                                tint = actionTint,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentActionSheet(
    onDismiss: () -> Unit,
    onPickImage: () -> Unit,
    onPickLocalFile: () -> Unit,
    onPickRemoteFile: () -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            Text(
                text = localized.getString(R.string.ai_add_attachment),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.PhotoLibrary,
                iconBg = cs.primaryContainer,
                iconTint = cs.onPrimaryContainer,
                title = localized.getString(R.string.ai_image_or_screenshot),
                subtitle = localized.getString(R.string.ai_upload_to_the_remote_host_for_ai_analysis),
                shape = groupedItemShape(0, 3),
                onClick = {
                    onDismiss()
                    onPickImage()
                },
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.UploadFile,
                iconBg = cs.secondaryContainer,
                iconTint = cs.onSecondaryContainer,
                title = localized.getString(R.string.ai_local_file),
                subtitle = localized.getString(R.string.ai_upload_logs_documents_or_code),
                shape = groupedItemShape(1, 3),
                onClick = {
                    onDismiss()
                    onPickLocalFile()
                },
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.Code,
                iconBg = cs.tertiaryContainer,
                iconTint = cs.onTertiaryContainer,
                title = localized.getString(R.string.ai_project_files_path),
                subtitle = localized.getString(R.string.ai_browse_and_attach_a_remote_file),
                shape = groupedItemShape(2, 3),
                onClick = {
                    onDismiss()
                    onPickRemoteFile()
                },
            )
        }
    }
}

@Composable
private fun AttachmentOptionRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ExpressiveGroupedRow(shape = shape, onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteDirectoryPickerSheet(
    sessionId: Long,
    initialPath: String,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onSelectDirectory: (fullPath: String) -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentPath by remember(initialPath) { mutableStateOf(initialPath.ifBlank { "~" }) }
    var entries by remember { mutableStateOf<List<SftpEntryDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }

    LaunchedEffect(sessionId, currentPath) {
        loading = true
        errorMsg = null
        sessionManager.sftpListDir(sessionId, currentPath)
            .onSuccess { listing ->
                currentPath = listing.path
                entries = listing.entries
            }
            .onFailure { err ->
                errorMsg = err.message ?: localized.getString(R.string.ai_could_not_read_folder)
            }
        loading = false
    }

    val visibleDirs = remember(entries, filter) {
        val q = filter.trim().lowercase()
        entries.filter {
            it.isDir && !it.name.startsWith(".") && (q.isEmpty() || it.name.lowercase().contains(q))
        }.sortedBy { it.name.lowercase() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(localized.getString(R.string.ai_choose_project_folder), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = currentPath,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (currentPath != "/" && currentPath.contains('/')) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ArrowUpward,
                        contentDescription = localized.getString(R.string.ai_parent_folder),
                        size = 36.dp,
                        onClick = {
                            val parent = currentPath.trimEnd('/').substringBeforeLast('/', "/")
                            currentPath = parent.ifEmpty { "/" }
                        },
                    )
                }
                Button(
                    shape = CircleShape,
                    onClick = {
                        onSelectDirectory(currentPath)
                        onDismiss()
                    },
                ) {
                    Text(localized.getString(R.string.ai_select_this_folder))
                }
            }

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text(localized.getString(R.string.ai_search_folders)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )

            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExpressiveLoadingIndicator(size = 36.dp)
                    }
                }

                errorMsg != null -> {
                    Text(errorMsg.orEmpty(), color = cs.error, style = MaterialTheme.typography.bodySmall)
                }

                visibleDirs.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (filter.isNotBlank()) localized.getString(R.string.ai_no_matching_subfolders) else localized.getString(R.string.ai_no_subfolders_tap_select_this_folder_to_continue),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                    ) {
                        itemsIndexed(visibleDirs, key = { _, e -> e.path }) { idx, dir ->
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(idx, visibleDirs.size),
                                onClick = {
                                    filter = ""
                                    currentPath = dir.path
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(cs.primaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderOpen,
                                            contentDescription = null,
                                            tint = cs.onPrimaryContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Text(
                                        text = dir.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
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
fun RemoteFilePickerSheet(
    sessionId: Long,
    baseCwd: String,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onSelectRemoteFile: (displayRelPath: String, fullPath: String, sizeBytes: Long) -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentPath by remember(baseCwd) { mutableStateOf(baseCwd.ifBlank { "~" }) }
    var entries by remember { mutableStateOf<List<SftpEntryDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }

    LaunchedEffect(sessionId, currentPath) {
        loading = true
        errorMsg = null
        sessionManager.sftpListDir(sessionId, currentPath)
            .onSuccess { listing ->
                currentPath = listing.path
                entries = listing.entries
            }
            .onFailure { err ->
                errorMsg = err.message ?: localized.getString(R.string.ai_could_not_read_file)
            }
        loading = false
    }

    val visibleEntries = remember(entries, filter) {
        val q = filter.trim().lowercase()
        entries.filter {
            !it.name.startsWith(".") && (q.isEmpty() || it.name.lowercase().contains(q))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(localized.getString(R.string.ai_attach_project_file), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = currentPath,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (currentPath != "/" && currentPath.contains('/')) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ArrowUpward,
                        contentDescription = localized.getString(R.string.ai_parent_folder),
                        onClick = {
                            val parent = currentPath.trimEnd('/').substringBeforeLast('/', "/")
                            currentPath = parent.ifEmpty { "/" }
                        },
                    )
                }
            }

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text(localized.getString(R.string.ai_filter_by_filename)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )

            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMsg != null -> {
                    Text(errorMsg.orEmpty(), color = cs.error, style = MaterialTheme.typography.bodySmall)
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                    ) {
                        itemsIndexed(visibleEntries, key = { _, e -> e.path }) { idx, entry ->
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(idx, visibleEntries.size),
                                onClick = {
                                    if (entry.isDir) {
                                        filter = ""
                                        currentPath = entry.path
                                    } else {
                                        val cleanBase = baseCwd.trimEnd('/')
                                        val rel = if (cleanBase.isNotEmpty() && entry.path.startsWith("$cleanBase/")) {
                                            entry.path.removePrefix("$cleanBase/")
                                        } else {
                                            entry.path
                                        }
                                        onDismiss()
                                        onSelectRemoteFile(rel, entry.path, entry.size)
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isDir) Icons.Rounded.Folder else Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = if (entry.isDir) SemanticColors.Amber else cs.primary,
                                        modifier = Modifier.size(19.dp),
                                    )
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (!entry.isDir) {
                                        Text(
                                            text = formatByteSize(entry.size),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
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
fun ChatRemoteFileViewerSheet(
    sessionId: Long,
    fileLink: ParsedFileLink,
    baseCwd: String,
    codeFont: FontFamily,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onAttachToChat: ((relPath: String, fullPath: String, sizeBytes: Long) -> Unit)? = null,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editorController = rememberSoraEditorController()

    val fileExt = remember(fileLink.path) {
        fileLink.path.substringAfterLast('.', "").lowercase()
    }
    val isImageExt = remember(fileExt) {
        fileExt in setOf("png", "jpg", "jpeg", "webp", "gif")
    }
    val isMarkdownExt = remember(fileExt) {
        fileExt in setOf("md", "markdown", "mdx")
    }

    val fileEditor = remember(sessionId, fileLink.path) {
        RemoteFileEditorController(
            readFile = { sessionManager.sftpReadText(sessionId, fileLink.path) },
            writeFile = { content, expectedMtime, expectedSize ->
                sessionManager.sftpWriteText(sessionId, fileLink.path, content, expectedMtime, expectedSize)
            },
        )
    }
    val editorUi by fileEditor.state.collectAsStateWithLifecycle()

    var imageLoading by remember(fileLink.path) { mutableStateOf(isImageExt) }
    var imageError by remember(fileLink.path) { mutableStateOf<String?>(null) }
    var previewBitmap by remember(fileLink.path) { mutableStateOf<Bitmap?>(null) }
    var markdownPreview by remember(fileLink.path) { mutableStateOf(isMarkdownExt && fileLink.startLine == null) }
    var searchOpen by remember(fileLink.path) { mutableStateOf(false) }
    var wordWrap by remember(fileLink.path) { mutableStateOf(false) }
    var copyToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sessionId, fileLink.path) {
        copyToast = null
        if (isImageExt) {
            imageLoading = true
            imageError = null
            previewBitmap = null
            sessionManager.sftpLoadImagePreview(sessionId, fileLink.path)
                .onSuccess { bmp -> previewBitmap = bmp }
                .onFailure { err -> imageError = err.message ?: localized.getString(R.string.ai_could_not_load_image) }
            imageLoading = false
        } else {
            fileEditor.load()
        }
    }

    val isLoading = if (isImageExt) imageLoading else editorUi.loading
    val readError = if (isImageExt) imageError else editorUi.readError
    val loadedContent = editorUi.content
    val isBinary = isImageExt || loadedContent?.isBinary == true
    val fileSize = loadedContent?.size ?: 0L
    val editMode = editorUi.editMode
    val saving = editorUi.saving
    val textContent = if (editMode) editorUi.draftText else loadedContent?.content.orEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Single-row Header + Icon Actions (zero overflow / wrap)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = fileLink.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (fileLink.lineBadge.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(cs.primaryContainer)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = fileLink.lineBadge,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    color = cs.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    Text(
                        text = fileLink.path + if (fileSize > 0) " · ${formatByteSize(fileSize)}" else "",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!isImageExt && !isBinary && loadedContent != null) {
                    if (isMarkdownExt && !editMode) {
                        ExpressiveIconButton(
                            icon = if (markdownPreview) Icons.Rounded.Code else Icons.Rounded.Visibility,
                            contentDescription = if (markdownPreview) localized.getString(R.string.ai_view_source) else localized.getString(R.string.ai_markdown_preview),
                            containerColor = if (markdownPreview) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (markdownPreview) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { markdownPreview = !markdownPreview },
                        )
                    }
                    if (!markdownPreview) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Search,
                            contentDescription = localized.getString(R.string.ai_find),
                            containerColor = if (searchOpen) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (searchOpen) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { searchOpen = !searchOpen },
                        )
                        ExpressiveIconButton(
                            icon = Icons.Rounded.WrapText,
                            contentDescription = localized.getString(R.string.ai_line_break),
                            containerColor = if (wordWrap) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (wordWrap) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { wordWrap = !wordWrap },
                        )
                    }
                    if (editMode) {
                        ExpressiveIconButton(
                            icon = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = localized.getString(R.string.ai_undo),
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { editorController.undo() },
                        )
                        ExpressiveIconButton(
                            icon = Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = localized.getString(R.string.ai_redo),
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { editorController.redo() },
                        )
                    }
                }

                if (onAttachToChat != null) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Code,
                        contentDescription = localized.getString(R.string.ai_attach_with),
                        size = 34.dp,
                        iconSize = 18.dp,
                        onClick = {
                            val cleanBase = baseCwd.trimEnd('/')
                            val rel = if (cleanBase.isNotEmpty() && fileLink.path.startsWith("$cleanBase/")) {
                                fileLink.path.removePrefix("$cleanBase/")
                            } else {
                                fileLink.path
                            }
                            onAttachToChat(rel, fileLink.path, fileSize)
                            onDismiss()
                        },
                    )
                }
                if (!isImageExt && !isBinary && loadedContent != null) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = localized.getString(R.string.ai_copy),
                        size = 34.dp,
                        iconSize = 18.dp,
                        onClick = {
                            val latest = if (editMode) {
                                editorController.readTextOrNull() ?: editorUi.draftText
                            } else {
                                loadedContent.content
                            }
                            clipboard.setText(AnnotatedString(latest))
                            copyToast = localized.getString(R.string.ai_copied)
                        },
                    )
                    if (editorUi.canEdit) {
                        if (editMode) {
                            ExpressiveIconButton(
                                icon = Icons.Rounded.Save,
                                contentDescription = localized.getString(R.string.ai_save),
                                enabled = !saving && editorController.isAttached,
                                containerColor = cs.primaryContainer,
                                contentColor = cs.onPrimaryContainer,
                                size = 34.dp,
                                iconSize = 18.dp,
                                onClick = {
                                    val snapshot = editorController.readTextOrNull()
                                    scope.launch {
                                        copyToast = null
                                        fileEditor.save(snapshot)
                                    }
                                },
                            )
                        } else {
                            ExpressiveIconButton(
                                icon = Icons.Rounded.Edit,
                                contentDescription = localized.getString(R.string.ai_edit),
                                size = 34.dp,
                                iconSize = 18.dp,
                                onClick = {
                                    markdownPreview = false
                                    copyToast = null
                                    fileEditor.enterEditMode()
                                },
                            )
                        }
                    }
                }
            }

            if (!editorUi.saveError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = editorUi.saveError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = fileEditor::clearSaveError) {
                            Text(localized.getString(R.string.ai_got_it))
                        }
                    }
                }
            } else {
                val toastText = copyToast ?: editorUi.statusNotice
                if (!toastText.isNullOrBlank()) {
                    Text(
                        text = toastText,
                        style = MaterialTheme.typography.labelSmall,
                        color = SemanticColors.Emerald,
                    )
                }
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExpressiveLoadingIndicator(size = 42.dp)
                    }
                }

                readError != null -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = readError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                previewBitmap != null -> {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        val zoomState = rememberZoomState()
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cs.surfaceContainerLowest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = fileLink.fileName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zoomable(zoomState)
                                    .padding(8.dp),
                            )
                        }
                    }
                }

                isBinary -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = localized.getString(R.string.ai_binary_file, formatByteSize(fileSize)),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                markdownPreview && !editMode -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                        ) {
                            MarkdownMessage(
                                markdown = textContent,
                                codeFontFamily = codeFont,
                                baseCwd = baseCwd,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                else -> {
                    if (editorUi.readOnlyReason != null) {
                        Text(
                            text = editorUi.readOnlyReason.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = SemanticColors.Amber,
                        )
                    }
                    SoraCodeViewerEditor(
                        text = textContent,
                        fileNameOrLang = fileLink.fileName,
                        editable = editMode,
                        wordWrap = wordWrap,
                        searchVisible = searchOpen,
                        onCloseSearch = { searchOpen = false },
                        controller = editorController,
                        targetStartLine = fileLink.startLine,
                        targetEndLine = fileLink.endLine,
                        terminalFontFamily = preferences.terminalFontFamily,
                        customFontPath = preferences.customFontPath,
                        backgroundColor = cs.surfaceContainerLowest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolCallDetailSheet(
    tool: ChatToolCallDto,
    baseCwd: String,
    codeFont: FontFamily,
    onDismiss: () -> Unit,
    onOpenFileLink: (ParsedFileLink) -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var copiedMeta by remember(tool) { mutableStateOf(false) }
    var copiedOutput by remember(tool) { mutableStateOf(false) }
    var fullscreenTerminalOutput by remember(tool) { mutableStateOf<Pair<String, String>?>(null) }

    val presentation = remember(tool) { classifyToolPresentation(tool) }

    val fileLink = remember(presentation, baseCwd) {
        presentation.filePath?.let { rawPath ->
            val withRange = when {
                presentation.lineRangeStart != null && presentation.lineRangeEnd != null ->
                    "$rawPath#L${presentation.lineRangeStart}-L${presentation.lineRangeEnd}"
                presentation.lineRangeStart != null ->
                    "$rawPath#L${presentation.lineRangeStart}"
                else -> rawPath
            }
            parseFileLinkTarget(withRange, baseCwd)
        }
    }

    val isError = tool.status.equals("error", ignoreCase = true)
    val headerIcon = when (presentation.category) {
        ToolCategory.COMMAND -> Icons.Rounded.Terminal
        ToolCategory.EDIT -> Icons.Rounded.Edit
        ToolCategory.WRITE -> Icons.Rounded.Edit
        ToolCategory.READ -> Icons.Rounded.Description
        ToolCategory.SEARCH -> Icons.Rounded.Search
        ToolCategory.GENERIC -> Icons.Rounded.Build
    }
    val fileBaseName = presentation.filePath?.substringAfterLast('/')

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (isError) cs.errorContainer else cs.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = headerIcon,
                        contentDescription = null,
                        tint = if (isError) cs.onErrorContainer else cs.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = tool.name.ifBlank { "Tool" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (tool.status.isNotBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = if (isError) cs.errorContainer else cs.primaryContainer,
                            ) {
                                Text(
                                    text = when (tool.status.lowercase()) {
                                        "error" -> localized.getString(R.string.ai_error)
                                        "running" -> localized.getString(R.string.ai_running)
                                        "done" -> localized.getString(R.string.ai_completed)
                                        else -> localized.getString(R.string.ai_status_unknown)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isError) cs.onErrorContainer else cs.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (tool.summary.isNotBlank()) {
                        Text(
                            text = tool.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (fileLink != null) {
                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onOpenFileLink(fileLink)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.OpenInNew,
                            contentDescription = localized.getString(R.string.ai_open_file),
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(localized.getString(R.string.ai_open_file), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 1. Highlighted Command block (run_command / Bash / exec_command)
                if (!presentation.commandCode.isNullOrBlank()) {
                    RichCodeBlockCard(
                        code = presentation.commandCode,
                        language = "bash",
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = localized.getString(R.string.ai_bash_command),
                    )
                }

                // 2. Highlighted GitHub-style Diff block (edit_file / Edit / patch)
                if (!presentation.diffText.isNullOrBlank()) {
                    DiffCodeCard(
                        code = presentation.diffText,
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = if (!fileBaseName.isNullOrBlank()) "diff · $fileBaseName" else "diff",
                    )
                }

                // 3. Highlighted written file content (write_file / Write)
                if (!presentation.writtenCode.isNullOrBlank()) {
                    RichCodeBlockCard(
                        code = presentation.writtenCode,
                        language = presentation.fileLanguage,
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = fileBaseName ?: presentation.fileLanguage ?: "write",
                    )
                }

                // 4. Structured metadata key/value rows (Path, StartLine, EndLine, query, pattern, etc.)
                if (presentation.metaPairs.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = localized.getString(R.string.ai_argument_details),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = cs.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            val raw = tool.inputDetail.ifBlank { tool.summary }
                                            clipboard.setText(AnnotatedString(raw))
                                            copiedMeta = true
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (copiedMeta) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = localized.getString(R.string.ai_copy_arguments),
                                            tint = if (copiedMeta) SemanticColors.Emerald else cs.onSurfaceVariant,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = if (copiedMeta) localized.getString(R.string.ai_copied) else localized.getString(R.string.ai_copy),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (copiedMeta) SemanticColors.Emerald else cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    presentation.metaPairs.forEach { (k, v) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Text(
                                                text = k,
                                                fontFamily = codeFont,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.5.sp,
                                                color = cs.primary,
                                                modifier = Modifier.width(86.dp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = v,
                                                fontFamily = codeFont,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.5.sp,
                                                color = cs.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (!presentation.fallbackRawInput.isNullOrBlank()) {
                    val fallbackText = presentation.fallbackRawInput
                    RichCodeBlockCard(
                        code = fallbackText,
                        language = if (fallbackText.trimStart().startsWith("{")) "json" else presentation.fileLanguage,
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = localized.getString(R.string.ai_arguments),
                    )
                }

                // 5. Highlighted Execution Output (syntax-highlighted code for read_file, DiffCard for diffs, semantic terminal highlight for commands)
                when (val out = presentation.output) {
                    is ToolOutputPresentation.Diff -> {
                        DiffCodeCard(
                            code = out.diffText,
                            codeFontFamily = codeFont,
                            isDark = isDark,
                            headerLabel = out.label,
                        )
                    }

                    is ToolOutputPresentation.HighlightedCode -> {
                        RichCodeBlockCard(
                            code = out.code,
                            language = out.language,
                            codeFontFamily = codeFont,
                            isDark = isDark,
                            startLineNumber = out.startLine,
                            headerLabel = out.label ?: out.language ?: localized.getString(R.string.ai_output),
                        )
                    }

                    is ToolOutputPresentation.Terminal -> {
                        val highlightedOut = remember(out.text, isDark) {
                            highlightTerminalOutput(out.text, isDark)
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isError) cs.errorContainer.copy(alpha = 0.35f) else cs.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isError) cs.errorContainer.copy(alpha = 0.55f)
                                            else cs.surfaceContainerLow.copy(alpha = 0.7f),
                                        )
                                        .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = if (isError) localized.getString(R.string.ai_error_output) else localized.getString(R.string.ai_output_185191),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isError) cs.error else cs.onSurfaceVariant,
                                    )
                                    out.exitCode?.let { code ->
                                        val okExit = code == 0
                                        Surface(
                                            shape = CircleShape,
                                            color = if (okExit) {
                                                if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg
                                            } else {
                                                cs.errorContainer
                                            },
                                        ) {
                                            Text(
                                                text = "exit $code",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (okExit) SemanticColors.Emerald else cs.error,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = {
                                            fullscreenTerminalOutput = (tool.name.ifBlank { localized.getString(R.string.ai_output) }) to out.text
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInFull,
                                            contentDescription = localized.getString(R.string.ai_open_output_full_screen),
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(out.text))
                                            copiedOutput = true
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (copiedOutput) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = localized.getString(R.string.ai_copy_output),
                                            tint = if (copiedOutput) SemanticColors.Emerald else cs.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = highlightedOut,
                                            fontFamily = codeFont,
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.8.sp,
                                            color = cs.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    null -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cs.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = localized.getString(R.string.ai_no_output_was_captured_for_this_step_some_past_or_compac),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    fullscreenTerminalOutput?.let { (title, content) ->
        FullscreenCodeDialog(
            title = title,
            code = content,
            language = presentation.fileLanguage ?: "bash",
            onDismiss = { fullscreenTerminalOutput = null },
        )
    }
}
