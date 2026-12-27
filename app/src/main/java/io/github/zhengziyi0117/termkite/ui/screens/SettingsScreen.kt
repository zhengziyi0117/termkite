package io.github.zhengziyi0117.termkite.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.AppThemeMode
import io.github.zhengziyi0117.termkite.data.AppUpdateStatus
import io.github.zhengziyi0117.termkite.data.installedBuildLabel
import io.github.zhengziyi0117.termkite.ui.components.AgentBrandGlyph
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSectionHeader
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSegmentedGroup
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon
import io.github.zhengziyi0117.termkite.ui.components.SegmentedOption
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes

internal enum class SettingsPage(@StringRes val title: Int, val icon: ImageVector) {
    APPEARANCE(R.string.home_appearance, Icons.Outlined.Palette),
    AI(R.string.home_ai_chats, Icons.Outlined.AutoAwesome),
    TERMINAL(R.string.home_terminal, Icons.Outlined.Terminal),
    SYSTEM(R.string.home_system_live_notifications, Icons.Outlined.Notifications),
    UPDATES(R.string.home_app_updates, Icons.Outlined.SystemUpdate),
}

internal val settingsGroups = listOf(
    listOf(SettingsPage.APPEARANCE, SettingsPage.AI, SettingsPage.TERMINAL),
    listOf(SettingsPage.SYSTEM, SettingsPage.UPDATES),
)

@Composable
internal fun SettingsScreen(
    page: SettingsPage?,
    onNavigate: (SettingsPage?) -> Unit,
    preferences: AppPreferences,
    updateStatus: AppUpdateStatus,
    onUpdatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
    onImportCustomFont: (Uri, (Result<String>) -> Unit) -> Unit,
    onCheckUpdates: () -> Unit,
    onPreviewUpdates: (Boolean) -> Unit,
    onOpenUpdateSheet: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdate: (String) -> Unit,
) {
    val overviewState = rememberLazyListState()
    BackHandler(enabled = page != null) { onNavigate(null) }
    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ExpressiveTopBar(
            title = stringResource(page?.title ?: R.string.home_settings),
            leading = if (page == null) null else {
                {
                    ExpressiveIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.ai_back),
                        size = 48.dp,
                        iconSize = 24.dp,
                        onClick = { onNavigate(null) },
                    )
                }
            },
        )
        Crossfade(
            targetState = page,
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            animationSpec = tween(160),
            label = "settings_page",
        ) { current ->
            when (current) {
                null -> SettingsList(overviewState) {
                    settingsGroups.forEachIndexed { groupIndex, group ->
                        if (groupIndex > 0) item { Spacer(Modifier.height(ExpressiveTokens.SectionSpacing)) }
                        group.forEachIndexed { index, destination ->
                            item(key = destination.name) {
                                SettingsLinkRow(
                                    icon = destination.icon,
                                    title = stringResource(destination.title),
                                    subtitle = settingsSummary(destination, preferences, updateStatus),
                                    shape = groupedItemShape(index, group.size),
                                    onClick = { onNavigate(destination) },
                                )
                            }
                        }
                    }
                }
                SettingsPage.APPEARANCE -> SettingsList { appearanceItems(preferences, onUpdatePreferences) }
                SettingsPage.AI -> SettingsList {
                    item {
                        DefaultAgentSetting(preferences.defaultAiAgent) { agent ->
                            onUpdatePreferences { it.copy(defaultAiAgent = agent) }
                        }
                    }
                }
                SettingsPage.TERMINAL -> TerminalSettings(preferences, onUpdatePreferences, onImportCustomFont)
                SettingsPage.SYSTEM -> SettingsList { notificationSettingsItems(preferences, onUpdatePreferences) }
                SettingsPage.UPDATES -> SettingsList {
                    updateSettingsItems(
                        preferences, updateStatus, onPreviewUpdates,
                        { enabled -> onUpdatePreferences { it.copy(autoCheckUpdates = enabled) } },
                        onCheckUpdates, onOpenUpdateSheet, onCancelUpdateDownload, onInstallUpdate,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsList(
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(
            start = ExpressiveTokens.ScreenPadding, end = ExpressiveTokens.ScreenPadding,
            top = 4.dp, bottom = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        content = content,
    )
}

@Composable
private fun settingsSummary(page: SettingsPage, prefs: AppPreferences, status: AppUpdateStatus): String =
    when (page) {
        SettingsPage.APPEARANCE -> {
            val mode = when (prefs.themeMode) {
                AppThemeMode.SYSTEM -> R.string.home_auto
                AppThemeMode.DARK -> R.string.home_dark
                AppThemeMode.LIGHT -> R.string.home_light
            }
            stringResource(R.string.home_appearance_summary, stringResource(mode), appLanguageLabel())
        }
        SettingsPage.AI -> stringResource(R.string.home_default_agent_summary, resolveAgentBrand(prefs.defaultAiAgent).displayName)
        SettingsPage.TERMINAL -> stringResource(
            R.string.home_terminal_summary,
            TerminalThemes.byId(prefs.terminalThemeId).name, terminalSizeLabel(prefs.terminalFontSizeSp),
        )
        SettingsPage.SYSTEM -> stringResource(
            if (prefs.liveNotificationEnabled) R.string.home_live_enabled else R.string.home_live_disabled,
        )
        SettingsPage.UPDATES -> when (status) {
            AppUpdateStatus.Idle, is AppUpdateStatus.UpToDate -> installedBuildLabel()
            else -> updateStatusText(status)
        }
    }

@Composable
internal fun SettingsLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    shape: Shape,
    external: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ExpressiveGroupedRow(shape = shape, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ListLeadingIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = if (external) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                if (external) Icons.AutoMirrored.Rounded.OpenInNew else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

private fun LazyListScope.appearanceItems(
    preferences: AppPreferences,
    onUpdatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
) {
    val dynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val count = if (dynamic) 3 else 2
    item(key = "theme_mode") {
        ExpressiveGroupedRow(shape = groupedItemShape(0, count)) {
            ExpressiveSegmentedGroup(
                options = listOf(
                    SegmentedOption(AppThemeMode.SYSTEM, stringResource(R.string.home_auto), Icons.Outlined.BrightnessAuto),
                    SegmentedOption(AppThemeMode.DARK, stringResource(R.string.home_dark), Icons.Outlined.DarkMode),
                    SegmentedOption(AppThemeMode.LIGHT, stringResource(R.string.home_light), Icons.Outlined.LightMode),
                ),
                selected = preferences.themeMode,
                onSelect = { mode -> onUpdatePreferences { it.copy(themeMode = mode) } },
                modifier = Modifier.padding(12.dp),
                height = 48.dp,
            )
        }
    }
    if (dynamic) {
        item(key = "dynamic_color") {
            CompactSwitchRow(
                icon = Icons.Outlined.Wallpaper,
                title = stringResource(R.string.home_dynamic_color),
                checked = preferences.dynamicColor,
                shape = groupedItemShape(1, count),
                onCheckedChange = { enabled -> onUpdatePreferences { it.copy(dynamicColor = enabled) } },
            )
        }
    }
    item(key = "app_language") { AppLanguageSetting(shape = groupedItemShape(count - 1, count)) }
}

@Composable
private fun DefaultAgentSetting(current: String, onSelect: (String) -> Unit) {
    val agents = listOf("agy", "claude", "codex", "cursor")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
        ExpressiveSectionHeader(stringResource(R.string.home_default_agent))
        agents.forEachIndexed { index, agent ->
            val selected = agent == current
            ExpressiveGroupedRow(shape = groupedItemShape(index, agents.size)) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(agent) })
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AgentBrandGlyph(agent, size = 24.dp, modifier = Modifier.clearAndSetSemantics { })
                    Text(resolveAgentBrand(agent).displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    RadioButton(selected = selected, onClick = null)
                }
            }
        }
        Text(
            text = stringResource(R.string.daemon_settings_hint),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun CompactSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    shape: Shape,
    subtitle: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ExpressiveGroupedRow(shape = shape) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ListLeadingIcon(icon)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}
