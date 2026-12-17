package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalUriHandler
import io.github.zhengziyi0117.termkite.data.AppUpdateCoordinator
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.AppUpdateStatus
import io.github.zhengziyi0117.termkite.data.formatUpdateBytes
import io.github.zhengziyi0117.termkite.data.installedBuildLabel
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSectionHeader
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveWavyProgress
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.updateSettingsItems(
    prefs: AppPreferences,
    status: AppUpdateStatus,
    changeChannel: (Boolean) -> Unit,
    changeAutoCheck: (Boolean) -> Unit,
    checkNow: () -> Unit,
    viewRelease: () -> Unit,
    cancelDownload: () -> Unit,
    install: (String) -> Unit,
) {
    val busy = status is AppUpdateStatus.Checking || status is AppUpdateStatus.Downloading || status is AppUpdateStatus.Verifying
    item(key = "sec_update") {
        Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
        ExpressiveSectionHeader(stringResource(R.string.home_app_updates))
    }
    item(key = "preview_updates") {
        CompactSwitchRow(
            icon = Icons.Rounded.Science,
            title = stringResource(R.string.update_preview_channel),
            subtitle = stringResource(if (prefs.previewUpdates) R.string.update_preview_on else R.string.update_preview_off),
            checked = prefs.previewUpdates, enabled = !busy, shape = groupedItemShape(0, 3), onCheckedChange = changeChannel,
        )
    }
    item(key = "auto_check_updates") {
        CompactSwitchRow(
            icon = Icons.Rounded.SystemUpdate,
            title = stringResource(R.string.home_auto_check_updates),
            subtitle = stringResource(R.string.update_auto_hint),
            checked = prefs.autoCheckUpdates, shape = groupedItemShape(1, 3), onCheckedChange = changeAutoCheck,
        )
    }
    item(key = "about_update_row") {
        val links = LocalUriHandler.current
        ExpressiveGroupedRow(shape = groupedItemShape(2, 3)) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.update_installed_version, installedBuildLabel()), style = MaterialTheme.typography.titleSmall)
                val message = updateStatusText(status)
                if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodyMedium,
                    color = if (status is AppUpdateStatus.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                if (prefs.lastUpdateCheckAt > 0) {
                    val stamp = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(prefs.lastUpdateCheckAt))
                    Text(stringResource(R.string.update_last_check, stamp), style = MaterialTheme.typography.labelMedium)
                }
                if (busy) ExpressiveWavyProgress(progress = (status as? AppUpdateStatus.Downloading)?.progress)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (status) {
                        AppUpdateStatus.UnknownBuild -> TextButton(onClick = { links.openUri(AppUpdateCoordinator.PREVIEW_PAGE_URL) }) {
                            Text(stringResource(R.string.update_open_preview))
                        }
                        is AppUpdateStatus.UpdateAvailable -> TextButton(onClick = viewRelease) { Text(stringResource(R.string.update_view)) }
                        is AppUpdateStatus.Downloading -> TextButton(onClick = cancelDownload) { Text(stringResource(R.string.home_cancel_download)) }
                        is AppUpdateStatus.ReadyToInstall -> TextButton(onClick = { install(status.apkPath) }) { Text(stringResource(R.string.home_install_now)) }
                        is AppUpdateStatus.Error -> if (status.release != null) TextButton(onClick = viewRelease) { Text(stringResource(R.string.update_view)) }
                        else -> Unit
                    }
                    TextButton(enabled = !busy, onClick = checkNow) { Text(stringResource(R.string.home_check_updates)) }
                }
            }
        }
    }
}

@Composable
private fun updateStatusText(status: AppUpdateStatus): String = when (status) {
    AppUpdateStatus.Idle -> ""
    is AppUpdateStatus.Checking -> stringResource(R.string.home_checking_updates)
    is AppUpdateStatus.UpToDate -> stringResource(R.string.update_none_newer)
    AppUpdateStatus.UnknownBuild -> stringResource(R.string.update_unknown_build)
    is AppUpdateStatus.UpdateAvailable -> stringResource(R.string.home_update_found_view, status.release.displayVersion)
    is AppUpdateStatus.Downloading -> stringResource(R.string.home_downloading_status, formatUpdateBytes(status.downloadedBytes),
        if (status.totalBytes > 0) formatUpdateBytes(status.totalBytes) else stringResource(R.string.home_unknown_size))
    is AppUpdateStatus.Verifying -> stringResource(R.string.home_verifying_apk)
    is AppUpdateStatus.ReadyToInstall -> stringResource(R.string.home_update_ready, status.release.displayVersion)
    is AppUpdateStatus.Error -> stringResource(status.issue.text)
}
