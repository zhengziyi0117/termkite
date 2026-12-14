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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FormatLineSpacing
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.github.zhengziyi0117.termkite.data.CursorStyle
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.service.LiveIslandState
import io.github.zhengziyi0117.termkite.service.SshForegroundService
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSectionHeader
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSegmentedGroup
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar
import io.github.zhengziyi0117.termkite.ui.components.SegmentedOption
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.theme.TerminalTheme
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import java.io.File
import java.util.Locale

@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    onUpdatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
    onImportCustomFont: (Uri, (Result<String>) -> Unit) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var fontImportStatus by remember { mutableStateOf<String?>(null) }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportCustomFont(uri) { result ->
                fontImportStatus = result.fold(
                    onSuccess = { name -> "已导入 $name" },
                    onFailure = { err -> err.message ?: "字体无效" },
                )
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
        ExpressiveTopBar(title = "设置")

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = ExpressiveTokens.ScreenPadding,
                vertical = 4.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            // 1. Appearance (compact M3E grouped section)
            item(key = "sec_appearance") {
                ExpressiveSectionHeader("外观")
            }
            item(key = "theme_mode") {
                val hasDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ExpressiveGroupedRow(shape = groupedItemShape(0, if (hasDynamic) 2 else 1)) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ExpressiveSegmentedGroup(
                            options = listOf(
                                SegmentedOption(AppThemeMode.SYSTEM, "自动", Icons.Rounded.BrightnessAuto),
                                SegmentedOption(AppThemeMode.DARK, "深色", Icons.Rounded.DarkMode),
                                SegmentedOption(AppThemeMode.LIGHT, "浅色", Icons.Rounded.LightMode),
                            ),
                            selected = preferences.themeMode,
                            onSelect = { mode -> onUpdatePreferences { it.copy(themeMode = mode) } },
                        )
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item(key = "dynamic_color") {
                    CompactSwitchRow(
                        icon = Icons.Rounded.Palette,
                        title = "动态取色",
                        checked = preferences.dynamicColor,
                        shape = groupedItemShape(1, 2),
                        onCheckedChange = { enabled ->
                            onUpdatePreferences { it.copy(dynamicColor = enabled) }
                        },
                    )
                }
            }

            // 2. Herdr AI Defaults (compact segmented controls)
            item(key = "sec_ai") {
                Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                ExpressiveSectionHeader("Herdr AI")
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
                                SegmentedOption("opencode", "Open", drawableRes = R.drawable.ic_agent_opencode),
                            ),
                            selected = preferences.defaultAiAgent,
                            onSelect = { id -> onUpdatePreferences { it.copy(defaultAiAgent = id) } },
                        )
                        ExpressiveSegmentedGroup(
                            options = listOf(
                                SegmentedOption(AiPermissionMode.DEFAULT, "默认", Icons.Rounded.Security),
                                SegmentedOption(AiPermissionMode.AUTO, "自动", Icons.Rounded.AutoAwesome),
                                SegmentedOption(AiPermissionMode.PLAN, "规划", Icons.Rounded.Map),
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
                    title = "默认续接上次会话",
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
                ExpressiveSectionHeader("终端")
            }
            item(key = "term_preview_and_palette") {
                ExpressiveGroupedRow(shape = groupedItemShape(0, 3)) {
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
                            val lineHeightSp = (preferences.terminalFontSizeSp * preferences.terminalLineHeight).sp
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
                                    append("$ herdr ")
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
                                lineHeight = lineHeightSp,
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
                ExpressiveGroupedRow(shape = groupedItemShape(1, 3)) {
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
                            val fontOpts = buildList {
                                add(SegmentedOption(TerminalFontFamily.JETBRAINS_MONO, "JetBrains"))
                                add(SegmentedOption(TerminalFontFamily.SYSTEM_MONO, "系统等宽"))
                                if (preferences.customFontPath != null) {
                                    add(SegmentedOption(TerminalFontFamily.CUSTOM, preferences.customFontName ?: "自定义"))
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
                                contentDescription = "导入字体",
                                containerColor = cs.surfaceContainerHigh,
                                contentColor = cs.primary,
                                size = 38.dp,
                                onClick = { fontPicker.launch(arrayOf("*/*")) },
                            )
                        }
                        if (fontImportStatus != null) {
                            Text(
                                text = fontImportStatus.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                        }
                        // Cursor style
                        ExpressiveSegmentedGroup(
                            options = listOf(
                                SegmentedOption(CursorStyle.BAR, "│ 竖线"),
                                SegmentedOption(CursorStyle.BLOCK, "█ 方块"),
                                SegmentedOption(CursorStyle.UNDERLINE, "_ 下划线"),
                            ),
                            selected = preferences.cursorStyle,
                            onSelect = { style -> onUpdatePreferences { it.copy(cursorStyle = style) } },
                            height = 34.dp,
                        )
                    }
                }
            }
            item(key = "term_sliders") {
                ExpressiveGroupedRow(shape = groupedItemShape(2, 3)) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.FormatSize, contentDescription = "字号", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Slider(
                                value = preferences.terminalFontSizeSp,
                                onValueChange = { v -> onUpdatePreferences { it.copy(terminalFontSizeSp = v) } },
                                valueRange = 9.5f..22f,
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.FormatLineSpacing, contentDescription = "行高", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Slider(
                                value = preferences.terminalLineHeight,
                                onValueChange = { v -> onUpdatePreferences { it.copy(terminalLineHeight = v) } },
                                valueRange = 1.05f..1.55f,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = String.format(Locale.US, "%.2f", preferences.terminalLineHeight),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary,
                                modifier = Modifier.width(30.dp),
                            )
                        }
                    }
                }
            }

            // 4. System, Background Keep-Alive & Dynamic Island
            item(key = "sec_system") {
                Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                ExpressiveSectionHeader("系统与灵动岛")
            }
            item(key = "keep_screen_on") {
                CompactSwitchRow(
                    icon = Icons.Rounded.ScreenLockPortrait,
                    title = "终端常亮",
                    checked = preferences.keepScreenOn,
                    shape = groupedItemShape(0, 3),
                    onCheckedChange = { enabled ->
                        onUpdatePreferences { it.copy(keepScreenOn = enabled) }
                    },
                )
            }
            item(key = "live_notify") {
                val diag = remember(context) { SshForegroundService.inspectCapabilities(context) }
                CompactSwitchRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "后台保活与灵动岛",
                    subtitle = diag.summaryLabel,
                    checked = preferences.liveNotificationEnabled,
                    shape = groupedItemShape(1, 3),
                    onCheckedChange = { enabled ->
                        onUpdatePreferences { it.copy(liveNotificationEnabled = enabled) }
                    },
                )
            }
            item(key = "island_tools") {
                var previewStep by remember { mutableIntStateOf(0) }
                ExpressiveGroupedRow(shape = groupedItemShape(2, 3)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                previewStep = (previewStep + 1) % 3
                                when (previewStep) {
                                    1 -> SshForegroundService.update(
                                        context = context,
                                        enabled = true,
                                        state = LiveIslandState(
                                            hostTitle = "dev-box",
                                            subtitle = "root@dev-box",
                                            sessionCount = 1,
                                            latencyMs = 18,
                                            agentKind = "agy",
                                            agentTitle = "重构灵动岛适配",
                                            agentStatus = "working",
                                            agentStatusMessage = "正在编译并验证 Android Release…",
                                            contextPercent = 68,
                                            activeAgentCount = 2,
                                            isPreview = true,
                                        ),
                                    )
                                    2 -> SshForegroundService.update(
                                        context = context,
                                        enabled = true,
                                        state = LiveIslandState(
                                            hostTitle = "dev-box",
                                            subtitle = "root@dev-box",
                                            sessionCount = 1,
                                            latencyMs = 18,
                                            agentKind = "claude",
                                            agentTitle = "发布 v3.8.0",
                                            agentStatus = "waiting",
                                            agentStatusMessage = "等待确认执行 git push origin main",
                                            contextPercent = 42,
                                            activeAgentCount = 2,
                                            isPreview = true,
                                        ),
                                    )
                                    else -> SshForegroundService.stop(context)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (previewStep == 0) Icons.Rounded.PlayArrow else Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = when (previewStep) {
                                    1 -> "预览: Agy 运行中"
                                    2 -> "预览: Claude 待审批"
                                    else -> "测试灵动岛效果"
                                },
                                maxLines = 1,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "权限",
                                maxLines = 1,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }

            // 5. Minimal About footer
            item(key = "about") {
                Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                ExpressiveGroupedRow(shape = groupedItemShape(0, 1)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "TermKite",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · Compose + Rust",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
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
