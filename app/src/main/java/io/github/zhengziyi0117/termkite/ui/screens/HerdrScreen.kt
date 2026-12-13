package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ActiveSession

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HerdrScreen(
    sessions: List<ActiveSession>,
    onRefreshHerdr: (Long) -> Unit,
    onAttachHerdr: (ActiveSession, sessionName: String?) -> Unit,
    onInstallHerdr: (ActiveSession) -> Unit,
    onOpenHosts: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // Deduplicate by hostId so multiple tabs to the same server show once in Herdr workspace list.
    val liveByHost = sessions.filter { it.connected }.distinctBy { it.hostId }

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
                    .background(cs.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = cs.onTertiaryContainer,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Herdr 工作区",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onBackground,
                )
                Text(
                    text = "自动扫描 hc (Core) 与 herdr (Legacy) 多路径",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        if (liveByHost.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = cs.surfaceContainerLow,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = "尚未连接任何主机",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "建立 SSH 连接后，Rust 引擎会自动搜索 ~/.local/bin、~/.cargo/bin、~/.herdr/bin、Homebrew、Nix 等常见路径，立即识别远端 Herdr 实例。",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onOpenHosts,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("连接主机")
                        }
                    }
                }
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(liveByHost, key = { it.hostId }) { session ->
                val herdr = session.herdr
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainer,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (herdr.installed) cs.secondary.copy(alpha = 0.45f) else cs.outlineVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = session.label.removeSuffix(" · Herdr"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    BadgePill(
                                        text = when {
                                            herdr.installed && herdr.backend == "core" -> "Herdr Core"
                                            herdr.installed -> "Herdr Legacy"
                                            else -> "未检测到"
                                        },
                                        containerColor = if (herdr.installed) cs.secondaryContainer else cs.surfaceContainerHigh,
                                        contentColor = if (herdr.installed) cs.onSecondaryContainer else cs.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = session.address,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onRefreshHerdr(session.sessionId) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Re-probe Herdr",
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                        }

                        if (herdr.installed) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = cs.secondary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = if (herdr.running) "守护进程运行中" else "已就绪（按需启动）",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = cs.onSurface,
                                        )
                                        if (herdr.version.isNotBlank()) {
                                            Text(
                                                text = "· ${herdr.version}",
                                                fontSize = 11.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (herdr.binaryPath.isNotBlank()) {
                                        Text(
                                            text = herdr.binaryPath,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            if (herdr.sessions.isNotEmpty()) {
                                Text(
                                    text = "活跃会话（点击直连）：",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    herdr.sessions.forEach { name ->
                                        AssistChip(
                                            onClick = { onAttachHerdr(session, name) },
                                            label = {
                                                Text(
                                                    text = name,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 12.sp,
                                                )
                                            },
                                            leadingIcon = {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(cs.secondary),
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = { onAttachHerdr(session, null) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("新标签连接 Herdr")
                                }
                                OutlinedButton(
                                    onClick = { onRefreshHerdr(session.sessionId) },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("重新探测")
                                }
                            }
                        } else {
                            Text(
                                text = "已扫描默认 PATH、~/.local/bin、~/.cargo/bin、~/.herdr/bin、Homebrew 与 Nix 路径，未发现 hc 或 herdr。",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = { onInstallHerdr(session) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("在终端安装 Herdr")
                                }
                                OutlinedButton(
                                    onClick = { onRefreshHerdr(session.sessionId) },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("重试")
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
