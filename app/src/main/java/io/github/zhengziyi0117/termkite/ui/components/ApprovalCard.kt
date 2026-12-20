package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.nativecore.PendingApprovalDto

@Composable
internal fun ApprovalCard(
    approval: PendingApprovalDto,
    submittingDecision: String?,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val turnGrant = approval.harness == "codex" && approval.toolName == "Permissions"
    var detailExpanded by remember(approval.requestId) { mutableStateOf(false) }
    val harnessLabel = when (approval.harness.lowercase()) {
        "claude" -> "Claude Code"
        "codex" -> "Codex"
        "agy" -> "Antigravity"
        "cursor" -> "Cursor"
        else -> approval.harness.ifBlank { "Agent" }
    }
    val busy = submittingDecision != null

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SheetLeadingIconBadge(
                    icon = Icons.Rounded.Security,
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = localized.getString(
                                R.string.ai_permission_approval,
                                if (turnGrant) localized.getString(R.string.codex_permissions) else approval.toolName.ifBlank { localized.getString(R.string.ai_tool) },
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(cs.secondaryContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = harnessLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer,
                                maxLines = 1,
                            )
                        }
                    }
                    if (approval.cwd.isNotBlank()) {
                        Text(
                            text = approval.cwd,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = approval.summary.ifBlank { approval.toolName },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = cs.onSurface,
                        modifier = if (turnGrant) Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()) else Modifier,
                        maxLines = if (turnGrant) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (approval.inputDetail.isNotBlank() && approval.inputDetail != approval.summary) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { detailExpanded = !detailExpanded }
                                .padding(vertical = 2.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (detailExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (detailExpanded) localized.getString(R.string.ai_hide_argument_details) else localized.getString(R.string.ai_show_argument_details),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary,
                            )
                        }
                        if (detailExpanded) {
                            SelectionContainer {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    Text(
                                        text = approval.inputDetail,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    enabled = !busy,
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (submittingDecision == "deny") localized.getString(R.string.ai_denying) else localized.getString(R.string.ai_deny), maxLines = 1)
                }
                Button(
                    onClick = onAllow,
                    enabled = !busy,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (submittingDecision == "allow") localized.getString(R.string.ai_sending_364970) else localized.getString(if (turnGrant) R.string.codex_allow_turn else R.string.ai_allow_once))
                }
            }
        }
    }
}
