package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiConsultRequest
import io.github.zhengziyi0117.termkite.nativecore.AiHandoffRequest
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import java.util.UUID

/** Binds handoffs and consultations to the selected native sessions on one host. */
internal object BotHandoff {
    fun canQuote(message: ChatMessageDto): Boolean =
        message.role == "assistant" && message.id.isNotBlank() && message.text.isNotBlank() &&
            !message.textTruncated && !message.handoffBlocked

    private fun identified(item: AiItemDto) = item.isAgent && item.id.isNotBlank() &&
        item.sessionId.isNotBlank() && item.agentKind.isNotBlank() && item.cwd.isNotBlank()

    fun sameSession(a: AiItemDto, b: AiItemDto): Boolean =
        identified(a) && identified(b) && a.id == b.id && a.sessionId == b.sessionId &&
            a.agentKind == b.agentKind && a.cwd == b.cwd

    fun source(item: AiItemDto, snapshot: AiChatSnapshotDto?): AiItemDto? {
        if (snapshot == null || snapshot.targetId != item.id || snapshot.agentKind != item.agentKind ||
            snapshot.context.cwd != item.cwd || snapshot.status == "starting" || snapshot.status == "exited"
        ) return null
        // The dashboard can still show the pre-reset session while the chat is open.
        return item.copy(
            sessionId = snapshot.context.sessionId,
            status = snapshot.status,
            sleeping = snapshot.sleeping,
        ).takeIf(::identified)
    }

    fun isReady(item: AiItemDto): Boolean = identified(item) && item.runningActivities == 0 &&
        (item.status == "idle" || item.status == "done")

    private fun distinctSessions(a: AiItemDto, b: AiItemDto): Boolean =
        a.id != b.id && (a.agentKind != b.agentKind || a.sessionId != b.sessionId)

    fun targets(items: List<AiItemDto>, from: AiItemDto): List<AiItemDto>? {
        val current = items.singleOrNull { it.id == from.id } ?: return null
        if (!sameSession(current, from)) return null
        return items.filter { it.isAgent && distinctSessions(from, it) }.sortedByDescending(::isReady)
    }

    fun prompt(sourceLabel: String, instruction: String, quote: String): String {
        val quoted = quote.lineSequence().joinToString("\n") { "> $it" }
        return "[TermKite] $sourceLabel\n${instruction.trim()}\n\n$quoted"
    }

    fun fits(text: String): Boolean = text.encodeToByteArray().size <= 16_384

    fun validConsultRole(role: String): Boolean =
        role.encodeToByteArray().size <= 256 && role.none { it.isISOControl() || it == '\u2028' || it == '\u2029' }

    fun validConsultText(text: String): Boolean =
        text.isNotBlank() && fits(text) && !text.trimStart().startsWith('/')

    fun consult(from: AiItemDto, to: AiItemDto, role: String, text: String): AiConsultRequest? {
        if (from.agentKind != AgentHarness.CODEX.id || !isReady(from) || !isReady(to) ||
            !distinctSessions(from, to) || !validConsultRole(role) || !validConsultText(text)
        ) return null
        return AiConsultRequest(
            targetId = from.id, targetSessionId = from.sessionId, targetAgent = from.agentKind, targetCwd = from.cwd,
            peerId = to.id, peerSessionId = to.sessionId, peerAgent = to.agentKind, peerCwd = to.cwd,
            role = role, text = text, clientMsgId = "consult-${UUID.randomUUID()}",
        )
    }

    fun request(
        from: AiItemDto,
        to: AiItemDto,
        message: ChatMessageDto,
        sourceLabel: String,
        instruction: String,
    ): AiHandoffRequest? {
        if (!identified(from) || !isReady(to) || !canQuote(message) || instruction.isBlank() ||
            !distinctSessions(from, to)
        ) return null
        val text = prompt(sourceLabel, instruction, message.text)
        if (!fits(text)) return null
        return AiHandoffRequest(
            targetId = to.id, targetSessionId = to.sessionId, targetAgent = to.agentKind, targetCwd = to.cwd,
            sourceId = from.id, sourceSessionId = from.sessionId, sourceAgent = from.agentKind, sourceCwd = from.cwd,
            messageId = message.id, quote = message.text, text = text, clientMsgId = "handoff-${UUID.randomUUID()}",
        )
    }
}
