package io.github.zhengziyi0117.termkite.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.AppSettingsAlt
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.service.IslandDiagnostics
import io.github.zhengziyi0117.termkite.service.SshForegroundService
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun LazyListScope.notificationSettingsItems(
    preferences: AppPreferences,
    onUpdatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
) {
    val showQuickApproval = preferences.liveNotificationEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val rowCount = if (showQuickApproval) 4 else 3
    item(key = "keep_screen_on") {
        CompactSwitchRow(
            icon = Icons.Outlined.ScreenLockPortrait,
            title = stringResource(R.string.home_keep_screen_on),
            checked = preferences.keepScreenOn,
            shape = groupedItemShape(0, rowCount),
            onCheckedChange = { enabled -> onUpdatePreferences { it.copy(keepScreenOn = enabled) } },
        )
    }
    item(key = "live_notify") {
        CompactSwitchRow(
            icon = Icons.Outlined.NotificationsActive,
            title = stringResource(R.string.home_live_notifications),
            checked = preferences.liveNotificationEnabled,
            shape = groupedItemShape(1, rowCount),
            onCheckedChange = { enabled -> onUpdatePreferences { it.copy(liveNotificationEnabled = enabled) } },
        )
    }
    if (showQuickApproval) {
        item(key = "quick_approval") {
            CompactSwitchRow(
                icon = Icons.AutoMirrored.Outlined.Rule,
                title = stringResource(R.string.tk_quick_title),
                subtitle = stringResource(R.string.tk_quick_summary),
                checked = preferences.quickNotificationApproval,
                shape = groupedItemShape(2, rowCount),
                onCheckedChange = { enabled -> onUpdatePreferences { it.copy(quickNotificationApproval = enabled) } },
            )
        }
    }
    item(key = "notification_permissions") {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val diagnostics by produceState<IslandDiagnostics?>(null, context, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                value = withContext(Dispatchers.IO) { SshForegroundService.inspectCapabilities(context) }
            }
        }
        SettingsLinkRow(
            icon = Icons.Outlined.AppSettingsAlt,
            title = stringResource(R.string.home_open_notification_settings),
            subtitle = notificationSummary(diagnostics),
            shape = groupedItemShape(rowCount - 1, rowCount),
            external = true,
        ) {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            runCatching { context.startActivity(intent) }.onFailure {
                Toast.makeText(context, R.string.notification_open_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
private fun notificationSummary(status: IslandDiagnostics?): String = when {
    status == null -> stringResource(R.string.notification_checking)
    !status.notificationsEnabled -> stringResource(R.string.notification_disabled)
    status.isXiaomiRom && status.hyperFocusAllowed -> stringResource(R.string.notification_hyperos_ready)
    status.isXiaomiRom -> stringResource(R.string.notification_hyperos_enable)
    Build.VERSION.SDK_INT >= 36 && status.android16PromotedAllowed -> stringResource(R.string.notification_live_ready)
    Build.VERSION.SDK_INT >= 36 -> stringResource(R.string.notification_live_enable)
    else -> stringResource(R.string.notification_standard, status.romFamily.substringBefore(" / "))
}
