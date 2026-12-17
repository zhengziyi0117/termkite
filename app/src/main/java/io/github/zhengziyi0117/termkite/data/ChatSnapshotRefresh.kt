package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto

internal object ChatSnapshotRefresh {
    // New revisions only, from the existing SSH subscription cache. No network I/O.
    fun peekIntervalMs(working: Boolean): Long = if (working) 100L else 300L
    const val RECOVERY_INTERVAL_MS = 1_500L

    fun accepts(
        snapshot: AiChatSnapshotDto,
        expectedTarget: String,
        appliedRevision: Long,
        isCurrentConnection: Boolean,
        isResetSettled: Boolean = true,
    ): Boolean = isCurrentConnection && isResetSettled && snapshot.targetId == expectedTarget &&
        snapshot.cacheRevision > appliedRevision
}
