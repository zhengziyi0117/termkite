package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.SessionChoiceDto

@Composable
internal fun AcpProviderPicker(
    providers: List<String>,
    selected: String,
    configError: Boolean,
    onSelect: (String) -> Unit,
) {
    if (configError) {
        Text(
            stringResource(R.string.acp_config_error),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (providers.isEmpty()) return
    AcpSelector(
        label = stringResource(R.string.acp_installed),
        choices = providers.map { SessionChoiceDto(it, it.removePrefix("acp:")) },
        current = selected.takeIf { it in providers }.orEmpty(),
        onSelect = onSelect,
    )
    if (selected in providers) {
        Text(
            stringResource(R.string.acp_permissions_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Use only the current session's negotiated choices, never another CLI's model or mode catalog. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AcpSessionOptionsSheet(
    provider: String,
    context: ChatContextInfoDto,
    codex: Boolean = false,
    onDismiss: () -> Unit,
    onCommand: (String) -> Unit,
) {
    val options = context.sessionOptions.filter { option ->
        option.id.isNotBlank() && option.id.none { it.isWhitespace() } && option.choices.isNotEmpty()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(provider, style = MaterialTheme.typography.titleLarge)
            if (context.modelChoices.isEmpty() && options.isEmpty()) {
                Text(
                    stringResource(R.string.acp_no_options),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (context.modelChoices.isNotEmpty()) {
                AcpSelector(
                    label = stringResource(R.string.ai_model),
                    choices = context.modelChoices.map { SessionChoiceDto(it.id, it.label) },
                    current = context.model,
                    onSelect = { model ->
                        onDismiss()
                        onCommand("/model $model")
                    },
                )
            }
            options.forEach { option ->
                AcpSelector(
                    label = if (option.id == "mode") stringResource(R.string.ai_permission_mode)
                        else option.name.ifBlank { option.id },
                    choices = option.choices,
                    current = option.currentValue,
                    onSelect = { value ->
                        onDismiss()
                        onCommand(when {
                            option.id == "mode" -> "/mode $value"
                            codex && option.id == "effort" -> "/model --reasoning=$value"
                            codex && option.id == "service_tier" -> "/model --speed=$value"
                            else -> "/option " + option.id + " $value"
                        })
                    },
                )
            }
        }
    }
}

@Composable
private fun AcpSelector(
    label: String,
    choices: List<SessionChoiceDto>,
    current: String,
    onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember(choices) { mutableStateOf(false) }
    val chosen = choices.firstOrNull { it.value == current }
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = true },
            shape = MaterialTheme.shapes.large,
            color = if (chosen == null) colors.surfaceContainer else colors.primaryContainer,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    if (chosen != null) {
                        Text(
                            chosen.name.ifBlank { chosen.value },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(Icons.Rounded.ExpandMore, contentDescription = null)
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 320.dp),
        ) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.name.ifBlank { choice.value }) },
                    onClick = {
                        expanded = false
                        if (choice.value != current) onSelect(choice.value)
                    },
                )
            }
        }
    }
}
