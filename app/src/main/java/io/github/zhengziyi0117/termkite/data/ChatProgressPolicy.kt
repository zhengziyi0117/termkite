package io.github.zhengziyi0117.termkite.data

// Compatibility with the old daemon progress detail; translated UI and provider prose
// must never be treated as control signals.
internal const val LEGACY_COMPACTION_IN_PROGRESS = "正在压缩上下文…"

internal fun isLegacyCompactionInProgress(statusMessage: String?): Boolean =
    statusMessage == LEGACY_COMPACTION_IN_PROGRESS

data class ChatProgressUiState(
    val showCompactingBanner: Boolean,
    val showThinkingIndicator: Boolean,
    val showCommandFeedback: Boolean,
    val compactingDisplayPercent: Int,
)

/**
 * Resolves which progress indicator should appear in the AI chat view so
 * compaction and generic working/feedback banners never duplicate each other.
 */
fun resolveChatProgressUiState(
    liveStatus: String,
    statusMessage: String?,
    compactingActive: Boolean,
    compactingBaselinePct: Int,
    currentContextPct: Int,
    commandFeedback: String?,
): ChatProgressUiState {
    val backendCompacting = liveStatus == "working" &&
        isLegacyCompactionInProgress(statusMessage)
    val showCompactingBanner = compactingActive || backendCompacting
    val showThinkingIndicator = liveStatus == "working" && !showCompactingBanner
    val showCommandFeedback = !commandFeedback.isNullOrBlank() && !showCompactingBanner
    val compactingDisplayPercent = when {
        compactingBaselinePct in 0..100 -> compactingBaselinePct
        currentContextPct in 0..100 -> currentContextPct
        else -> -1
    }
    return ChatProgressUiState(
        showCompactingBanner = showCompactingBanner,
        showThinkingIndicator = showThinkingIndicator,
        showCommandFeedback = showCommandFeedback,
        compactingDisplayPercent = compactingDisplayPercent,
    )
}
