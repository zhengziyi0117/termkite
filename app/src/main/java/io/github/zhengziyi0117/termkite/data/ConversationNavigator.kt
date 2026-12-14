package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto

data class ConversationTurn(
    val turnNumber: Int,
    val firstItemIndex: Int,
    val lastItemIndex: Int,
    val userMessageIndex: Int?,
    val assistantMessageIndex: Int?,
    val userSummary: String,
    val assistantSummary: String,
    val assistantPreview: String,
    val toolCount: Int,
    val hasReply: Boolean,
) {
    /**
     * Jumps directly to the turn start so both question and reply opening are visible,
     * unless the user prompt is very long (in which case jumping to the assistant reply is cleaner).
     */
    val jumpTargetIndex: Int
        get() = when {
            assistantMessageIndex != null && userMessageIndex != null && userSummary.length > 140 ->
                assistantMessageIndex
            else -> firstItemIndex
        }

    val replyTargetIndex: Int
        get() = assistantMessageIndex ?: firstItemIndex
}

data class StickyTurnBannerState(
    val displayedTurn: ConversationTurn,
    val activeTurnIndex: Int,
    val totalTurns: Int,
    val isShowingPreviousReply: Boolean,
    val canJumpPrev: Boolean,
    val canJumpNext: Boolean,
    val prevJumpIndex: Int?,
    val nextJumpIndex: Int?,
    val latestReplyTurn: ConversationTurn?,
)

object ConversationNavigator {
    private val IMAGE_TAG_RE = Regex("""(?m)^\[(?:图片|附件)]\s+\S+\s*$""")
    private val CODE_FENCE_RE = Regex("""```[\w+-]*""")
    private val MD_LINK_RE = Regex("""\[([^]]+)]\([^)]+\)""")
    private val MD_PREFIX_RE = Regex("""^\s*(?:#{1,6}\s+|[-*+]\s+|\d+\.\s+|>\s+)+""")
    private val MD_INLINE_RE = Regex("""[*_`~]+""")
    private val MULTI_SPACE_RE = Regex("""\s+""")

    fun buildTurns(messages: List<ChatMessageDto>): List<ConversationTurn> {
        if (messages.isEmpty()) return emptyList()

        val turns = mutableListOf<ConversationTurn>()
        var idx = 0
        while (idx < messages.size) {
            val firstIdx = idx
            var userIdx: Int? = null
            val userParts = mutableListOf<String>()

            if (messages[idx].role == "user") {
                userIdx = idx
                userParts += cleanUserText(messages[idx].text)
                idx++
            }

            var assistantIdx: Int? = null
            val assistantTexts = mutableListOf<String>()
            var toolCount = 0
            val toolNames = LinkedHashSet<String>()

            while (idx < messages.size && messages[idx].role != "user") {
                val m = messages[idx]
                if (assistantIdx == null || m.text.isNotBlank()) {
                    assistantIdx = idx
                }
                if (m.text.isNotBlank()) {
                    assistantTexts += m.text
                }
                toolCount += m.tools.size
                for (t in m.tools) {
                    if (t.name.isNotBlank()) toolNames += t.name
                }
                idx++
            }

            val lastIdx = (idx - 1).coerceAtLeast(firstIdx)
            val userSummary = summarizeSingleLine(userParts.joinToString(" "), maxChars = 72)

            val combinedReply = assistantTexts.joinToString("\n").trim()
            val hasTextReply = combinedReply.isNotBlank()
            val hasReply = hasTextReply || toolCount > 0

            val assistantSummary = when {
                hasTextReply -> summarizeMarkdownLine(combinedReply, maxChars = 84)
                toolCount > 0 -> {
                    val names = toolNames.take(3).joinToString(" · ")
                    if (names.isNotBlank()) "已执行 $toolCount 步 · $names" else "已执行 $toolCount 步工具"
                }
                else -> "等待回复…"
            }

            val assistantPreview = when {
                hasTextReply -> summarizeMarkdownPreview(combinedReply, maxChars = 220)
                toolCount > 0 -> assistantSummary
                else -> "等待回复…"
            }

            turns += ConversationTurn(
                turnNumber = turns.size + 1,
                firstItemIndex = firstIdx,
                lastItemIndex = lastIdx,
                userMessageIndex = userIdx,
                assistantMessageIndex = assistantIdx,
                userSummary = userSummary,
                assistantSummary = assistantSummary,
                assistantPreview = assistantPreview,
                toolCount = toolCount,
                hasReply = hasReply,
            )
        }
        return turns
    }

    fun resolveStickyState(
        turns: List<ConversationTurn>,
        firstVisibleItemIndex: Int,
        isNearBottom: Boolean,
    ): StickyTurnBannerState? {
        if (turns.isEmpty()) return null

        val activeIdx = if (isNearBottom) {
            turns.lastIndex
        } else {
            turns.indexOfLast { it.firstItemIndex <= firstVisibleItemIndex }.coerceAtLeast(0)
        }

        val activeTurn = turns[activeIdx]
        val latestReplyTurn = turns.lastOrNull { it.hasReply }

        // If the current turn at bottom has no reply yet (e.g., user just sent a prompt),
        // show the previous turn's reply so the user can immediately glance at the last reply.
        val previousReplyTurn = if (!activeTurn.hasReply && activeIdx > 0) {
            turns.subList(0, activeIdx).lastOrNull { it.hasReply }
        } else {
            null
        }

        val displayed = previousReplyTurn ?: activeTurn
        val isShowingPrev = previousReplyTurn != null

        val prevTurn = turns.getOrNull(activeIdx - 1)
        val nextTurn = turns.getOrNull(activeIdx + 1)

        return StickyTurnBannerState(
            displayedTurn = displayed,
            activeTurnIndex = activeIdx,
            totalTurns = turns.size,
            isShowingPreviousReply = isShowingPrev,
            canJumpPrev = prevTurn != null,
            canJumpNext = nextTurn != null || !isNearBottom,
            prevJumpIndex = prevTurn?.jumpTargetIndex,
            nextJumpIndex = nextTurn?.jumpTargetIndex,
            latestReplyTurn = latestReplyTurn,
        )
    }

    private fun cleanUserText(raw: String): String {
        val stripped = IMAGE_TAG_RE.replace(raw, "").trim()
        return stripped.ifBlank { if (raw.contains("[图片]")) "[图片]" else if (raw.contains("[附件]")) "[附件]" else "" }
    }

    private fun summarizeSingleLine(raw: String, maxChars: Int): String {
        val clean = MULTI_SPACE_RE.replace(raw.trim(), " ")
        return if (clean.length <= maxChars) clean else clean.take(maxChars - 1) + "…"
    }

    private fun cleanMarkdownText(raw: String): List<String> {
        val noFences = CODE_FENCE_RE.replace(raw, "")
        return noFences.lineSequence()
            .map { line ->
                val noLink = MD_LINK_RE.replace(line, "$1")
                val noPrefix = MD_PREFIX_RE.replace(noLink, "")
                val noInline = MD_INLINE_RE.replace(noPrefix, "")
                MULTI_SPACE_RE.replace(noInline.trim(), " ")
            }
            .filter { it.isNotBlank() && !it.all { ch -> ch == '-' || ch == '=' || ch == '|' || ch == ':' || ch == ' ' } }
            .toList()
    }

    private fun summarizeMarkdownLine(raw: String, maxChars: Int): String {
        val lines = cleanMarkdownText(raw)
        val joined = lines.take(2).joinToString(" ")
        return if (joined.length <= maxChars) joined else joined.take(maxChars - 1) + "…"
    }

    private fun summarizeMarkdownPreview(raw: String, maxChars: Int): String {
        val lines = cleanMarkdownText(raw)
        val joined = lines.take(4).joinToString("\n")
        return if (joined.length <= maxChars) joined else joined.take(maxChars - 1) + "…"
    }
}
