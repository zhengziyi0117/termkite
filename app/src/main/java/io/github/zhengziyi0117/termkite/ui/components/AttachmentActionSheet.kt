package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentActionSheet(
    onDismiss: () -> Unit,
    onPickImage: () -> Unit,
    onPickLocalFile: () -> Unit,
    onPickRemoteFile: () -> Unit,
    onHandoff: (() -> Unit)?,
    onConsult: (() -> Unit)?,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = ExpressiveTokens.ScreenPadding).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.SectionSpacing),
        ) {
            Text(
                stringResource(if (onHandoff != null) R.string.bot_consult_actions else R.string.ai_add_attachment),
                style = MaterialTheme.typography.titleLarge,
            )
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                ControlSheetRow(
                    icon = Icons.Outlined.PhotoLibrary,
                    title = stringResource(R.string.ai_image_or_screenshot),
                    shape = groupedItemShape(0, 3),
                    onClick = { onDismiss(); onPickImage() },
                )
                ControlSheetRow(
                    icon = Icons.Outlined.UploadFile,
                    title = stringResource(R.string.ai_local_file),
                    shape = groupedItemShape(1, 3),
                    onClick = { onDismiss(); onPickLocalFile() },
                )
                ControlSheetRow(
                    icon = Icons.Outlined.FolderOpen,
                    title = stringResource(R.string.ai_project_files_path),
                    shape = groupedItemShape(2, 3),
                    onClick = { onDismiss(); onPickRemoteFile() },
                )
            }
            if (onHandoff != null) CollaborationActions(onHandoff, onConsult, onDismiss)
        }
    }
}

@Composable
internal fun CollaborationActions(onHandoff: () -> Unit, onConsult: (() -> Unit)?, onDismiss: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
        ControlSheetRow(
            icon = Icons.Outlined.SwapHoriz,
            iconTint = MaterialTheme.colorScheme.primary,
            title = stringResource(R.string.ai_handoff_title),
            shape = groupedItemShape(0, if (onConsult == null) 1 else 2),
            onClick = { onDismiss(); onHandoff() },
        )
        if (onConsult != null) ControlSheetRow(
            icon = Icons.Outlined.Group,
            iconTint = MaterialTheme.colorScheme.primary,
            title = stringResource(R.string.bot_consult_title),
            subtitle = stringResource(R.string.bot_consult_menu_hint),
            shape = groupedItemShape(1, 2),
            onClick = { onDismiss(); onConsult() },
        )
    }
}
