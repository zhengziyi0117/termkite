package io.github.zhengziyi0117.termkite.data

data class ChatProgressUiState(
    val showCompactingBanner: Boolean,
    val showThinkingIndicator: Boolean,
    val showCommandFeedback: Boolean,
    val compactingDisplayPercent: Int,
)

/**
 * Resolves which progress indicator should appear in the Herdr AI chat view so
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
        statusMessage.orEmpty().contains("压缩")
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
