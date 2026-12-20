package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.nativecore.QueuedPromptDto

@Composable
fun QueuedPromptsStrip(
    queuedPrompts: List<QueuedPromptDto>,
    paused: Boolean,
    cancellingIds: Set<String>,
    onCancel: (QueuedPromptDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (queuedPrompts.isEmpty()) return
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (paused) cs.secondaryContainer else cs.surfaceContainerHigh,
        modifier = modifier
            .widthIn(max = 840.dp)
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = if (paused) cs.onSecondaryContainer else cs.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = localized.getString(
                        if (paused) R.string.ai_queued_messages_paused else R.string.ai_queued_messages_count,
                        queuedPrompts.size,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (paused) cs.onSecondaryContainer else cs.onSurface,
                )
            }
            queuedPrompts.forEach { prompt ->
                val isCancelling = prompt.id in cancellingIds
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (paused) cs.surface.copy(alpha = 0.72f) else cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = prompt.text.lineSequence().joinToString(" ").trim(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onCancel(prompt) },
                            enabled = !isCancelling,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = localized.getString(R.string.ai_cancel_queued_message),
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
