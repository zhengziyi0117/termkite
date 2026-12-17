package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.installedBuildLabel
import io.github.zhengziyi0117.termkite.data.AppReleaseInfo
import io.github.zhengziyi0117.termkite.data.AppUpdateCoordinator
import io.github.zhengziyi0117.termkite.data.AppUpdateStatus
import io.github.zhengziyi0117.termkite.data.formatUpdateBytes
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppUpdateSheet(
    status: AppUpdateStatus,
    previewChannel: Boolean,
    installPermissionDeniedHint: Boolean,
    onStartDownload: (AppReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
    onOpenReleasesPage: (String) -> Unit,
    onRetryCheck: () -> Unit,
    onIgnoreVersion: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val release: AppReleaseInfo? = when (status) {
        is AppUpdateStatus.UpdateAvailable -> status.release
        is AppUpdateStatus.Downloading -> status.release
        is AppUpdateStatus.Verifying -> status.release
        is AppUpdateStatus.ReadyToInstall -> status.release
        is AppUpdateStatus.Error -> status.release
        else -> null
    }

    var showNotes by rememberSaveable(release?.identity) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = cs.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "GITHUB RELEASES · ARM64",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = cs.primary,
            )

            Text(
                text = if (release != null) stringResource(R.string.home_update_found, release.displayVersion) else stringResource(R.string.home_app_updates),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
            )

            if (release != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    UpdateMetaPill(
                        text = "${installedBuildLabel()} → ${release.displayVersion}",
                        containerColor = cs.secondaryContainer,
                        contentColor = cs.onSecondaryContainer,
                    )
                    if (release.apkSizeBytes > 0L) {
                        UpdateMetaPill(
                            text = formatUpdateBytes(release.apkSizeBytes),
                            containerColor = cs.surfaceContainerHigh,
                            contentColor = cs.onSurfaceVariant,
                        )
                    }
                }

                if (release.releaseNotes.isNotBlank()) {
                    TextButton(onClick = { showNotes = !showNotes }) {
                        Text(stringResource(if (showNotes) R.string.update_hide_notes else R.string.update_show_notes))
                    }
                    if (showNotes) Surface(color = cs.surfaceContainer, shape = RoundedCornerShape(16.dp)) {
                        Text(
                            text = release.releaseNotes,
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.home_verify_explanation),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            when (status) {
                is AppUpdateStatus.Checking -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressiveLoadingIndicator(size = 28.dp)
                        Text(
                            text = stringResource(R.string.home_checking_github),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                is AppUpdateStatus.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ExpressiveWavyProgress(progress = status.progress)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val totalText = if (status.totalBytes > 0L) {
                                formatUpdateBytes(status.totalBytes)
                            } else {
                                stringResource(R.string.home_unknown_size)
                            }
                            Text(
                                text = stringResource(R.string.home_downloading_status, formatUpdateBytes(status.downloadedBytes), totalText),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = cs.onSurfaceVariant,
                            )
                            status.progress?.let { pct ->
                                Text(
                                    text = "${(pct * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.primary,
                                )
                            }
                        }
                    }
                }

                is AppUpdateStatus.Verifying -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ExpressiveWavyProgress(progress = null)
                        Text(
                            text = stringResource(R.string.home_verifying_apk),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                is AppUpdateStatus.ReadyToInstall -> {
                    Surface(
                        color = if (installPermissionDeniedHint) cs.errorContainer else cs.primaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (installPermissionDeniedHint) Icons.Rounded.Warning else Icons.Rounded.InstallMobile,
                                contentDescription = null,
                                tint = if (installPermissionDeniedHint) cs.onErrorContainer else cs.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = if (installPermissionDeniedHint) {
                                    stringResource(R.string.home_unknown_sources_explanation)
                                } else {
                                    stringResource(R.string.home_download_verified)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (installPermissionDeniedHint) cs.onErrorContainer else cs.onPrimaryContainer,
                            )
                        }
                    }
                }

                is AppUpdateStatus.Error -> {
                    Surface(
                        color = cs.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = cs.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(status.issue.text),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onErrorContainer,
                            )
                        }
                    }
                }

                else -> Unit
            }

            Spacer(Modifier.height(2.dp))

            when (status) {
                is AppUpdateStatus.UpdateAvailable -> {
                    Button(
                        onClick = { onStartDownload(status.release) },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.update_download_only))
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = { onIgnoreVersion(status.release.identity) }) {
                            Text(stringResource(R.string.home_skip_version))
                        }
                        TextButton(onClick = { onOpenReleasesPage(status.release.htmlUrl) }) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.home_open_browser))
                        }
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.home_later))
                        }
                    }
                }

                is AppUpdateStatus.Downloading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.home_cancel_download))
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.home_background_download))
                        }
                    }
                }

                is AppUpdateStatus.Verifying -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.home_verifying))
                    }
                }

                is AppUpdateStatus.ReadyToInstall -> {
                    Button(
                        onClick = { onInstallApk(status.apkPath) },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.home_install_now))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.home_later))
                        }
                    }
                }

                is AppUpdateStatus.Error -> {
                    Button(
                        onClick = {
                            if (release != null) onStartDownload(release) else onRetryCheck()
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.home_retry))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            onClick = {
                                onOpenReleasesPage(release?.htmlUrl ?: if (previewChannel) AppUpdateCoordinator.PREVIEW_PAGE_URL else AppUpdateCoordinator.RELEASES_PAGE_URL)
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.home_open_github))
                        }
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.home_close))
                        }
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.home_close))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateMetaPill(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = contentColor,
        )
    }
}
