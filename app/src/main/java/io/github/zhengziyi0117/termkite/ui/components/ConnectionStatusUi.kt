package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import kotlinx.coroutines.delay

/**
 * Compact M3E connection indicator pill for TopBars (AI chat, AI list, SFTP).
 * Shows live SSH link state at a glance without cluttering the header.
 */
@Composable
fun ConnectionStatusPill(
    connected: Boolean,
    reconnecting: Boolean,
    hostLabel: String = "",
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f

    val bgColor = when {
        reconnecting -> if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg
        connected -> cs.surfaceContainerHigh
        else -> cs.errorContainer
    }
    val fgColor = when {
        reconnecting -> SemanticColors.Amber
        connected -> cs.onSurfaceVariant
        else -> cs.onErrorContainer
    }
    val dotColor = when {
        reconnecting -> SemanticColors.Amber
        connected -> SemanticColors.Emerald
        else -> cs.error
    }
    val connectedLabel = stringResource(R.string.home_connected)
    val text = when {
        reconnecting -> stringResource(R.string.home_reconnecting)
        connected -> hostLabel.ifBlank { connectedLabel }
        else -> stringResource(R.string.home_disconnected)
    }

    Surface(
        shape = CircleShape,
        color = bgColor,
        modifier = modifier
            .clip(CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 9.dp,
                vertical = if (compact) 3.dp else 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (reconnecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(if (compact) 9.dp else 10.dp),
                    strokeWidth = 1.6.dp,
                    color = dotColor,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(if (compact) 6.dp else 7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = text,
                fontSize = if (compact) 10.5.sp else 11.5.sp,
                fontWeight = if (!connected || reconnecting) FontWeight.SemiBold else FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (compact && connected) Modifier.widthIn(max = 78.dp) else Modifier,
            )
        }
    }
}

/**
 * Non-destructive connection status banner pinned cleanly under a workspace TopBar.
 * Keeps cached AI messages, session list, or SFTP files fully visible while disconnected
 * or automatically reconnecting after mobile screen-off / network transitions.
 */
@Composable
fun ConnectionStateBanner(
    hostId: String,
    hostLabel: String,
    connected: Boolean,
    reconnecting: Boolean,
    errorMessage: String? = null,
    cachedHint: String? = null,
    onReconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fallbackHost = stringResource(R.string.home_single_host)
    val displayHost = hostLabel.ifBlank { fallbackHost }
    val offlineHint = cachedHint ?: stringResource(R.string.home_offline_cache)
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f

    var sawDrop by remember(hostId) { mutableStateOf(!connected) }
    var showReconnectedFlash by remember(hostId) { mutableStateOf(false) }

    LaunchedEffect(connected, reconnecting) {
        if (!connected || reconnecting) {
            sawDrop = true
            showReconnectedFlash = false
        } else if (sawDrop) {
            sawDrop = false
            showReconnectedFlash = true
            delay(2_200)
            showReconnectedFlash = false
        }
    }

    val visible = !connected || reconnecting || showReconnectedFlash
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        when {
            reconnecting -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = SemanticColors.Amber,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_reconnecting_host, displayHost),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = offlineHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            !connected -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = cs.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_disconnected_host, displayHost),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onErrorContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = errorMessage?.takeIf { it.isNotBlank() && it.length <= 64 } ?: offlineHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onErrorContainer.copy(alpha = 0.84f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FilledTonalButton(
                            onClick = onReconnect,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = cs.surface,
                                contentColor = cs.error,
                            ),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.home_reconnect),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            showReconnectedFlash -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = SemanticColors.Emerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.home_reconnected_host, displayHost),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
