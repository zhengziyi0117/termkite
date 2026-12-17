package io.github.zhengziyi0117.termkite.ui.screens

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.BuildConfig
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.AppThemeMode
import io.github.zhengziyi0117.termkite.data.AppUpdateStatus
import io.github.zhengziyi0117.termkite.data.CursorStyle
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.data.formatUpdateBytes
import io.github.zhengziyi0117.termkite.service.SshForegroundService
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSectionHeader
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSegmentedGroup
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveWavyProgress
import io.github.zhengziyi0117.termkite.ui.components.SegmentedOption
import io.github.zhengziyi0117.termkite.ui.components.TerminalShortcutEditorSheet
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.theme.TerminalTheme
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import java.io.File
import java.util.Locale

@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    updateStatus: AppUpdateStatus,
    onUpdatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
    onImportCustomFont: (Uri, (Result<String>) -> Unit) -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenUpdateSheet: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdate: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val hasDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var fontImportResult by remember { mutableStateOf<Result<String>?>(null) }
    var showShortcutEditor by remember { mutableStateOf(false) }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportCustomFont(uri) { result ->
                fontImportResult = result
            }
        }
    }

    val selectedTerminalTheme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }

    val previewFontFamily = remember(preferences.terminalFontFamily, preferences.customFontPath) {
        when (preferences.terminalFontFamily) {
            TerminalFontFamily.JETBRAINS_MONO -> runCatching {
                FontFamily(Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf"))
            }.getOrElse { FontFamily.Monospace }
            TerminalFontFamily.CUSTOM -> preferences.customFontPath
                ?.takeIf { File(it).isFile }
                ?.let { runCatching { FontFamily(Typeface.createFromFile(it)) }.getOrNull() }
                ?: FontFamily.Monospace
            TerminalFontFamily.SYSTEM_MONO -> FontFamily.Monospace
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        ExpressiveTopBar(title = stringResource(R.string.home_settings))

        LazyColumn(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = ExpressiveTokens.ScreenPadding,
                vertical = 4.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            // 1. Appearance (compact M3E grouped section)
            item(key = "sec_appearance") {
                ExpressiveSectionHeader(stringResource(R.string.home_appearance))
            }
            item(key = "theme_mode") {
                ExpressiveGroupedRow(shape = groupedItemShape(0, if (hasDynamicColor) 3 else 2)) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ExpressiveSegmentedGroup(
                            options = listOf(
                                SegmentedOption(AppThemeMode.SYSTEM, stringResource(R.string.home_auto), Icons.Rounded.BrightnessAuto),
                                SegmentedOption(AppThemeMode.DARK, stringResource(R.string.home_dark), Icons.Rounded.DarkMode),
                                SegmentedOption(AppThemeMode.LIGHT, stringResource(R.string.home_light), Icons.Rounded.LightMode),
                            ),
                            selected = preferences.themeMode,
                            onSelect = { mode -> onUpdatePreferences { it.copy(themeMode = mode) } },
                        )
                    }
                }
            }
            if (hasDynamicColor) {
                item(key = "dynamic_color") {
                    CompactSwitchRow(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.home_dynamic_color),
                        checked = preferences.dynamicColor,
                        shape = groupedItemShape(1, 3),
                        onCheckedChange = { enabled ->
                            onUpdatePreferences { it.copy(dynamicColor = enabled) }
                        },
                    )
                }
            }

            item(key = "app_language") {
                AppLanguageSetting(shape = groupedItemShape(if (hasDynamicColor) 2 else 1, if (hasDynamicColor) 3 else 2))
            }

            // 2. AI Defaults (compact segmented controls)
            item(key = "sec_ai") {
                Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                ExpressiveSectionHeader(stringResource(R.string.home_ai_chats))
            }
            item(key = "ai_agent_mode") {
                ExpressiveGroupedRow(shape = groupedItemShape(0, 2)) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ExpressiveSegmentedGroup(
                            options = listOf(
                                SegmentedOption("agy", "Agy", drawableRes = R.drawable.ic_agent_agy_color, preserveDrawableColor = true),
                                SegmentedOption("claude", "Claude", drawableRes = R.drawable.ic_agent_claude),
                                SegmentedOption("codex", "Codex", drawableRes = R.drawable.ic_agent_codex),
                                SegmentedOption("cursor", "Cursor", drawableRes = R.drawable.ic_agent_cursor),
                            ),
                            selected = preferences.defaultAiAgent,
                            onSelect = { id -> onUpdatePreferences { it.copy(defaultAiAgent = id) } },
                        )
                        ExpressiveSegmentedGroup(
                            options = listOf(
                                SegmentedOption(AiPermissionMode.DEFAULT, stringResource(R.string.home_default), Icons.Rounded.Security),
                                SegmentedOption(AiPermissionMode.AUTO, stringResource(R.string.home_auto), Icons.Rounded.AutoAwesome),
                                SegmentedOption(AiPermissionMode.PLAN, stringResource(R.string.home_plan), Icons.Rounded.Map),
                                SegmentedOption(AiPermissionMode.YOLO, "YOLO", Icons.Rounded.Bolt),
                            ),
                            selected = preferences.defaultAiPermissionMode,
                            onSelect = { mode -> onUpdatePreferences { it.copy(defaultAiPermissionMode = mode) } },
                        )
                    }
                }
            }
            item(key = "ai_continue") {
                CompactSwitchRow(
                    icon = Icons.Rounded.History,
                    title = stringResource(R.string.home_resume_last),
                    checked = preferences.defaultAiContinueLast,
                    shape = groupedItemShape(1, 2),
                    onCheckedChange = { enabled ->
                        onUpdatePreferences { it.copy(defaultAiContinueLast = enabled) }
                    },
                )
            }

            // 3. Terminal (compact live preview + palette + typography in one clean group)
            item(key = "sec_terminal") {
                Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                ExpressiveSectionHeader(stringResource(R.string.home_terminal))
            }
            item(key = "term_preview_and_palette") {
                ExpressiveGroupedRow(shape = groupedItemShape(0, 4)) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Compact 2-line live terminal preview
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(selectedTerminalTheme.background))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            val promptText = buildAnnotatedString {
                                withStyle(SpanStyle(color = Color(selectedTerminalTheme.ansi[2]), fontWeight = FontWeight.Bold)) {
                                    append("dev@kite")
                                }
                                withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                    append(":")
                                }
                                withStyle(SpanStyle(color = Color(selectedTerminalTheme.ansi[4]), fontWeight = FontWeight.Bold)) {
                                    append("~/app")
                                }
                                withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                    append("$ ")
                                }
                                withStyle(SpanStyle(color = Color(selectedTerminalTheme.cursor))) {
                                    append(
                                        when (preferences.cursorStyle) {
                                            CursorStyle.BAR -> "│"
                                            CursorStyle.BLOCK -> "█"
                                            CursorStyle.UNDERLINE -> "_"
                                        },
                                    )
                                }
                            }
                            Text(
                                text = promptText,
                                fontFamily = previewFontFamily,
                                fontSize = preferences.terminalFontSizeSp.sp,
                                maxLines = 1,
                            )
                        }

                        // Compact color swatch strip
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(TerminalThemes.all, key = { it.id }) { theme ->
                                CompactThemeChip(
                                    theme = theme,
                                    selected = preferences.terminalThemeId == theme.id,
                                    onClick = { onUpdatePreferences { it.copy(terminalThemeId = theme.id) } },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "term_font_cursor") {
                ExpressiveGroupedRow(shape = groupedItemShape(1, 4)) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Font family segmented + import icon
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val systemFontLabel = stringResource(R.string.home_system_monospace)
                            val customFontLabel = preferences.customFontName ?: stringResource(R.string.home_custom)
                            val fontOpts = buildList {
                                add(SegmentedOption(TerminalFontFamily.JETBRAINS_MONO, "JetBrains"))
                                add(SegmentedOption(TerminalFontFamily.SYSTEM_MONO, systemFontLabel))
                                if (preferences.customFontPath != null) {
                                    add(SegmentedOption(TerminalFontFamily.CUSTOM, customFontLabel))
                                }
                            }
                            ExpressiveSegmentedGroup(
                                options = fontOpts,
                                selected = preferences.terminalFontFamily,
                                onSelect = { f -> onUpdatePreferences { it.copy(terminalFontFamily = f) } },
                                modifier = Modifier.weight(1f),
                            )
                            ExpressiveIconButton(
                                icon = Icons.Rounded.UploadFile,
                                contentDescription = stringResource(R.string.home_import_font),
                                containerColor = cs.surfaceContainerHigh,
                                contentColor = cs.primary,
                                size = 38.dp,
                                onClick = { fontPicker.launch(arrayOf("*/*")) },
                            )
                        }
                        fontImportResult?.let { result ->
                            val message = if (result.isSuccess) {
                                stringResource(R.string.home_font_imported, result.getOrThrow())
                            } else {
                                result.exceptionOrNull()?.message ?: stringResource(R.string.home_font_invalid)
                            }
                            Text(
                                text = message,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                        }
                        // Cursor style
                        ExpressiveSegmentedGroup(
                            options = listOf(
                                SegmentedOption(CursorStyle.BAR, stringResource(R.string.home_cursor_bar)),
                                SegmentedOption(CursorStyle.BLOCK, stringResource(R.string.home_cursor_block)),
                                SegmentedOption(CursorStyle.UNDERLINE, stringResource(R.string.home_cursor_underline)),
                            ),
                            selected = preferences.cursorStyle,
                            onSelect = { style -> onUpdatePreferences { it.copy(cursorStyle = style) } },
                            height = 34.dp,
                        )
                    }
                }
            }
            item(key = "term_sliders") {
                ExpressiveGroupedRow(shape = groupedItemShape(2, 4)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.FormatSize, contentDescription = stringResource(R.string.home_font_size), tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Slider(
                            value = preferences.terminalFontSizeSp,
                            onValueChange = { v -> onUpdatePreferences { it.copy(terminalFontSizeSp = v) } },
                            valueRange = 8.5f..24f,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = String.format(Locale.US, "%.0f", preferences.terminalFontSizeSp),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary,
                            modifier = Modifier.width(30.dp),
                        )
                    }
                }
            }
            item(key = "term_shortcuts") {
                ExpressiveGroupedRow(
                    shape = groupedItemShape(3, 4),
                    onClick = { showShortcutEditor = true },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_terminal_shortcuts),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.home_shortcut_key_counts, preferences.terminalPrimaryKeys.size, preferences.terminalSecondaryKeys.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // 4. System & Background Keep-Alive
            item(key = "sec_system") {
                Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                ExpressiveSectionHeader(stringResource(R.string.home_system_live_notifications))
            }
            item(key = "keep_screen_on") {
                CompactSwitchRow(
                    icon = Icons.Rounded.ScreenLockPortrait,
                    title = stringResource(R.string.home_keep_screen_on),
                    checked = preferences.keepScreenOn,
                    shape = groupedItemShape(0, 2),
                    onCheckedChange = { enabled ->
                        onUpdatePreferences { it.copy(keepScreenOn = enabled) }
                    },
                )
            }
            item(key = "live_notify") {
                val diag = remember(context) { SshForegroundService.inspectCapabilities(context) }
                ExpressiveGroupedRow(
                    shape = groupedItemShape(1, 2),
                    onClick = {
                        onUpdatePreferences { it.copy(liveNotificationEnabled = !it.liveNotificationEnabled) }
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
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_live_notifications),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                            )
                            Text(
                                text = diag.summaryLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        ExpressiveIconButton(
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = stringResource(R.string.home_open_notification_settings),
                            containerColor = cs.surfaceContainerHigh,
                            contentColor = cs.primary,
                            size = 34.dp,
                            iconSize = 17.dp,
                            onClick = {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                        )
                        Switch(
                            checked = preferences.liveNotificationEnabled,
                            onCheckedChange = { enabled ->
                                onUpdatePreferences { it.copy(liveNotificationEnabled = enabled) }
                            },
                        )
                    }
                }
            }

            // 5. App Updates & Version
            item(key = "sec_update") {
                Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                ExpressiveSectionHeader(stringResource(R.string.home_app_updates))
            }
            item(key = "auto_check_updates") {
                CompactSwitchRow(
                    icon = Icons.Rounded.SystemUpdate,
                    title = stringResource(R.string.home_auto_check_updates),
                    subtitle = stringResource(R.string.home_releases_description),
                    checked = preferences.autoCheckUpdates,
                    shape = groupedItemShape(0, 2),
                    onCheckedChange = { enabled ->
                        onUpdatePreferences { it.copy(autoCheckUpdates = enabled) }
                    },
                )
            }
            item(key = "about_update_row") {
                val rowOnClick: () -> Unit = when (updateStatus) {
                    is AppUpdateStatus.Checking,
                    is AppUpdateStatus.Verifying -> ({})
                    is AppUpdateStatus.UpdateAvailable,
                    is AppUpdateStatus.Downloading -> onOpenUpdateSheet
                    is AppUpdateStatus.ReadyToInstall -> ({ onInstallUpdate(updateStatus.apkPath) })
                    is AppUpdateStatus.Error -> if (updateStatus.release != null) onOpenUpdateSheet else onCheckUpdates
                    is AppUpdateStatus.Idle,
                    is AppUpdateStatus.UpToDate -> onCheckUpdates
                }
                val subtitleText = when (updateStatus) {
                    is AppUpdateStatus.Idle -> stringResource(R.string.home_update_idle)
                    is AppUpdateStatus.Checking -> stringResource(R.string.home_checking_updates)
                    is AppUpdateStatus.UpToDate -> stringResource(R.string.home_up_to_date)
                    is AppUpdateStatus.UpdateAvailable -> stringResource(R.string.home_update_found_view, updateStatus.release.tagName)
                    is AppUpdateStatus.Downloading -> {
                        val totalText = if (updateStatus.totalBytes > 0L) {
                            formatUpdateBytes(updateStatus.totalBytes)
                        } else {
                            stringResource(R.string.home_unknown_size)
                        }
                        stringResource(R.string.home_downloading_status, formatUpdateBytes(updateStatus.downloadedBytes), totalText)
                    }
                    is AppUpdateStatus.Verifying -> stringResource(R.string.home_verifying_apk)
                    is AppUpdateStatus.ReadyToInstall -> stringResource(R.string.home_update_ready, updateStatus.release.tagName)
                    is AppUpdateStatus.Error -> updateStatus.message
                }
                ExpressiveGroupedRow(
                    shape = groupedItemShape(1, 2),
                    onClick = rowOnClick,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "TermKite",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = cs.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            text = "v${BuildConfig.VERSION_NAME}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (updateStatus is AppUpdateStatus.Error) cs.error else cs.onSurfaceVariant,
                                )
                            }

                            when (updateStatus) {
                                is AppUpdateStatus.Checking,
                                is AppUpdateStatus.Verifying -> {
                                    ExpressiveLoadingIndicator(size = 24.dp)
                                }
                                is AppUpdateStatus.UpdateAvailable -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = cs.primaryContainer,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = onOpenUpdateSheet),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = null,
                                                tint = cs.onPrimaryContainer,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.home_update_found_short, updateStatus.release.tagName),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = cs.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                                is AppUpdateStatus.Downloading -> {
                                    ExpressiveIconButton(
                                        icon = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.home_cancel_download),
                                        containerColor = cs.surfaceContainerHigh,
                                        contentColor = cs.onSurfaceVariant,
                                        size = 34.dp,
                                        iconSize = 17.dp,
                                        onClick = onCancelUpdateDownload,
                                    )
                                }
                                is AppUpdateStatus.ReadyToInstall -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = cs.primaryContainer,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { onInstallUpdate(updateStatus.apkPath) },
                                    ) {
                                        Text(
                                            text = stringResource(R.string.home_install_now),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = cs.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                                is AppUpdateStatus.Error -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = cs.surfaceContainerHigh,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = rowOnClick),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                tint = cs.primary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.home_retry),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = cs.primary,
                                            )
                                        }
                                    }
                                }
                                is AppUpdateStatus.Idle,
                                is AppUpdateStatus.UpToDate -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = cs.surfaceContainerHigh,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = onCheckUpdates),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.home_check_updates),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = cs.primary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (updateStatus is AppUpdateStatus.Downloading) {
                            ExpressiveWavyProgress(progress = updateStatus.progress)
                        } else if (updateStatus is AppUpdateStatus.Verifying) {
                            ExpressiveWavyProgress(progress = null)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showShortcutEditor) {
        TerminalShortcutEditorSheet(
            primaryKeys = preferences.terminalPrimaryKeys,
            secondaryKeys = preferences.terminalSecondaryKeys,
            onSaveKeys = { primary, secondary ->
                onUpdatePreferences {
                    it.copy(
                        terminalPrimaryKeys = primary,
                        terminalSecondaryKeys = secondary,
                    )
                }
            },
            onDismiss = { showShortcutEditor = false },
        )
    }
}

@Composable
private fun CompactSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    shape: Shape,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ExpressiveGroupedRow(
        shape = shape,
        onClick = { onCheckedChange(!checked) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun CompactThemeChip(
    theme: TerminalTheme,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val shape = CircleShape
    Row(
        modifier = Modifier
            .clip(shape)
            .background(Color(theme.background))
            .then(
                if (selected) Modifier.border(2.dp, cs.primary, shape)
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(theme.ansi[1], theme.ansi[2], theme.ansi[4]).forEach { c ->
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(c)),
                )
            }
        }
        Text(
            text = theme.name,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(theme.foreground),
            maxLines = 1,
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color(theme.cursor),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}
