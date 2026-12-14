package io.github.zhengziyi0117.termkite.ui.screens

import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.BuildConfig
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.AppThemeMode
import io.github.zhengziyi0117.termkite.data.CursorStyle
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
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
                    onSuccess = { name -> "已导入终端字体：$name" },
                    onFailure = { err -> "导入失败：${err.message ?: "无效的字体文件"}" },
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text("设置", style = MaterialTheme.typography.titleLarge, color = cs.onBackground)
                Text(
                    "界面使用系统默认字体 · 终端字体与配色完全可自定义",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. App Appearance
            item(key = "appearance") {
                SettingsCard(title = "界面外观") {
                    Text(
                        "主题模式",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            AppThemeMode.SYSTEM to "跟随系统",
                            AppThemeMode.DARK to "深色",
                            AppThemeMode.LIGHT to "浅色",
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = preferences.themeMode == mode,
                                onClick = { onUpdatePreferences { it.copy(themeMode = mode) } },
                                label = { Text(label) },
                            )
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingsToggleRow(
                            title = "Material You 动态取色",
                            subtitle = "自动跟随系统壁纸生成 Material 3 配色方案",
                            checked = preferences.dynamicColor,
                            onCheckedChange = { enabled ->
                                onUpdatePreferences { it.copy(dynamicColor = enabled) }
                            },
                        )
                    }
                }
            }

            // 2. Terminal Color Scheme
            item(key = "terminal_theme") {
                SettingsCard(title = "终端配色主题") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(TerminalThemes.all, key = { it.id }) { theme ->
                            TerminalThemeTile(
                                theme = theme,
                                selected = preferences.terminalThemeId == theme.id,
                                onClick = {
                                    onUpdatePreferences { it.copy(terminalThemeId = theme.id) }
                                },
                            )
                        }
                    }
                }
            }

            // 3. Terminal Font & Typography
            item(key = "terminal_font") {
                SettingsCard(title = "终端字体与排版") {
                    // Live Terminal Preview
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(selectedTerminalTheme.background),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val lineHeightSp = (preferences.terminalFontSizeSp * preferences.terminalLineHeight).sp
                        val promptText = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.ansi[2]), fontWeight = FontWeight.Bold)) {
                                append("dev@termkite")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                append(":")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.ansi[4]), fontWeight = FontWeight.Bold)) {
                                append("~/app")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                append("$ hc status\n")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.ansi[6]))) {
                                append("● ")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                append("Herdr Core v0.9 · 60fps Canvas · 中文对齐测试")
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
                            modifier = Modifier.padding(14.dp),
                        )
                    }

                    Text(
                        "终端字体来源",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = preferences.terminalFontFamily == TerminalFontFamily.JETBRAINS_MONO,
                            onClick = {
                                onUpdatePreferences { it.copy(terminalFontFamily = TerminalFontFamily.JETBRAINS_MONO) }
                            },
                            label = { Text("JetBrains Mono") },
                        )
                        FilterChip(
                            selected = preferences.terminalFontFamily == TerminalFontFamily.SYSTEM_MONO,
                            onClick = {
                                onUpdatePreferences { it.copy(terminalFontFamily = TerminalFontFamily.SYSTEM_MONO) }
                            },
                            label = { Text("系统等宽") },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (preferences.customFontPath != null) {
                            FilterChip(
                                selected = preferences.terminalFontFamily == TerminalFontFamily.CUSTOM,
                                onClick = {
                                    onUpdatePreferences { it.copy(terminalFontFamily = TerminalFontFamily.CUSTOM) }
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.FontDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text(preferences.customFontName ?: "自定义字体")
                                },
                            )
                        }
                        OutlinedButton(
                            onClick = { fontPicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导入本地 .ttf / .otf")
                        }
                    }

                    if (fontImportStatus != null) {
                        Text(
                            text = fontImportStatus.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.primary,
                        )
                    }

                    // Font size slider
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("字号（支持终端内双指缩放）", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = String.format(Locale.US, "%.1f sp", preferences.terminalFontSizeSp),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary,
                            )
                        }
                        Slider(
                            value = preferences.terminalFontSizeSp,
                            onValueChange = { v ->
                                onUpdatePreferences { it.copy(terminalFontSizeSp = v) }
                            },
                            valueRange = 9.5f..22f,
                        )
                    }

                    // Line height slider
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("行高倍率", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = String.format(Locale.US, "%.2f×", preferences.terminalLineHeight),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary,
                            )
                        }
                        Slider(
                            value = preferences.terminalLineHeight,
                            onValueChange = { v ->
                                onUpdatePreferences { it.copy(terminalLineHeight = v) }
                            },
                            valueRange = 1.05f..1.55f,
                        )
                    }

                    // Cursor style
                    Text(
                        "光标样式",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            CursorStyle.BAR to "竖线",
                            CursorStyle.BLOCK to "方块",
                            CursorStyle.UNDERLINE to "下划线",
                        ).forEach { (style, label) ->
                            FilterChip(
                                selected = preferences.cursorStyle == style,
                                onClick = { onUpdatePreferences { it.copy(cursorStyle = style) } },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }

            // 4. Default AI Agent & Permission Mode
            item(key = "ai_defaults") {
                SettingsCard(title = "Herdr AI 默认启动策略") {
                    Text(
                        "默认 AI 助手",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "agy" to "Agy",
                            "claude" to "Claude Code",
                            "codex" to "Codex",
                            "opencode" to "OpenCode",
                        ).forEach { (id, label) ->
                            FilterChip(
                                selected = preferences.defaultAiAgent == id,
                                onClick = { onUpdatePreferences { it.copy(defaultAiAgent = id) } },
                                label = { Text(label) },
                            )
                        }
                    }

                    Text(
                        "默认权限与运行模式",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AiPermissionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = preferences.defaultAiPermissionMode == mode,
                                onClick = { onUpdatePreferences { it.copy(defaultAiPermissionMode = mode) } },
                                label = { Text(mode.badge) },
                            )
                        }
                    }
                    Text(
                        text = preferences.defaultAiPermissionMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )

                    SettingsToggleRow(
                        title = "新建对话默认继续上次会话",
                        subtitle = "自动附加 --continue / resume --last",
                        checked = preferences.defaultAiContinueLast,
                        onCheckedChange = { enabled ->
                            onUpdatePreferences { it.copy(defaultAiContinueLast = enabled) }
                        },
                    )
                }
            }

            // 5. Connection & Live Updates / Island
            item(key = "connection_live") {
                SettingsCard(title = "连接保活与实况通知") {
                    SettingsToggleRow(
                        title = "终端界面保持屏幕常亮",
                        subtitle = "查看日志或长任务输出时防止自动息屏",
                        checked = preferences.keepScreenOn,
                        onCheckedChange = { enabled ->
                            onUpdatePreferences { it.copy(keepScreenOn = enabled) }
                        },
                    )
                    SettingsToggleRow(
                        title = "后台保活与灵动岛 / 实况通知",
                        subtitle = "启用 Android 16 Live Updates、小米澎湃焦点通知及常驻保活服务，显示主机状态与延迟",
                        checked = preferences.liveNotificationEnabled,
                        onCheckedChange = { enabled ->
                            onUpdatePreferences { it.copy(liveNotificationEnabled = enabled) }
                        },
                    )
                }
            }

            // 5. About
            item(key = "about") {
                SettingsCard(title = "关于 TermKite") {
                    AboutLine("版本", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    AboutLine("架构", "Kotlin Jetpack Compose + Rust (russh + vt100)")
                    AboutLine("包名", BuildConfig.APPLICATION_ID)
                    AboutLine("许可证", "AGPL-3.0-or-later")
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun TerminalThemeTile(
    theme: TerminalTheme,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(theme.background),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) cs.primary else cs.outlineVariant,
        ),
        modifier = Modifier
            .width(134.dp)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(theme.ansi[1], theme.ansi[2], theme.ansi[4], theme.ansi[5]).forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(c)),
                        )
                    }
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color(theme.cursor),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = "$ ssh prod",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = Color(theme.foreground),
                maxLines = 1,
            )
            Text(
                text = theme.name,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(theme.foreground).copy(alpha = 0.85f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AboutLine(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = cs.onSurface,
        )
    }
}
