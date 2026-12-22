package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge

sealed interface SessionResetGuard {
    data object Allowed : SessionResetGuard
    data class Blocked(
        val message: String,
        val shouldReconnect: Boolean = false,
    ) : SessionResetGuard
}

enum class SessionResetSendOutcomeKind {
    CONFIRMED,
    AMBIGUOUS,
    FAILED,
}

sealed interface SessionResetSendOutcome {
    val kind: SessionResetSendOutcomeKind

    data object Confirmed : SessionResetSendOutcome {
        override val kind = SessionResetSendOutcomeKind.CONFIRMED
    }

    data object Ambiguous : SessionResetSendOutcome {
        override val kind = SessionResetSendOutcomeKind.AMBIGUOUS
    }

    data class Failed(val message: String) : SessionResetSendOutcome {
        override val kind = SessionResetSendOutcomeKind.FAILED
    }
}

/**
 * Pure guards, send outcome classification, and clean reset snapshot builder for `/new` & `/clear`.
 */
object SessionResetPolicy {
    fun checkGuard(
        connected: Boolean,
        resetting: Boolean,
        liveStatus: String,
        hasPendingApproval: Boolean,
    ): SessionResetGuard {
        if (!connected) {
            return SessionResetGuard.Blocked(
                message = "连接已断开，正在重连，请稍后再新建会话",
                shouldReconnect = true,
            )
        }
        if (resetting) {
            return SessionResetGuard.Blocked("正在新建会话，请稍候…")
        }
        return when (liveStatus.trim().lowercase()) {
            "exited" -> SessionResetGuard.Blocked("会话已结束，请返回列表新建会话")
            "working" -> SessionResetGuard.Blocked("会话正在运行，请先停止后再新建会话")
            "waiting" -> SessionResetGuard.Blocked("当前有待处理审批，请先处理后再新建会话")
            else -> if (hasPendingApproval) {
                SessionResetGuard.Blocked("当前有待处理审批，请先处理后再新建会话")
            } else {
                SessionResetGuard.Allowed
            }
        }
    }

    fun classifySendOutcome(result: Result<Unit>): SessionResetSendOutcome {
        if (result.isSuccess) return SessionResetSendOutcome.Confirmed
        val raw = result.exceptionOrNull()?.message.orEmpty().trim()
        val isAmbiguous = raw.startsWith(RustBridge.SEND_AMBIGUOUS_PREFIX) ||
            raw.contains("timed out", ignoreCase = true)
        if (isAmbiguous) return SessionResetSendOutcome.Ambiguous
        val clean = raw.removePrefix(RustBridge.SEND_AMBIGUOUS_PREFIX).trim()
        return SessionResetSendOutcome.Failed(clean.ifBlank { "网络或连接异常" })
    }

    fun buildResetSnapshot(
        previous: AiChatSnapshotDto?,
        targetId: String,
        agentKind: String,
        cwd: String,
        fallbackPermissionMode: String,
    ): AiChatSnapshotDto {
        val prevCtx = previous?.context
        val effectiveCwd = cwd.ifBlank { prevCtx?.cwd.orEmpty() }
        val codex = previous?.source == "codex_app_server" || AgentHarness.fromAgentKind(agentKind) == AgentHarness.CODEX
        val previousMode = prevCtx?.permissionMode.orEmpty().ifBlank { fallbackPermissionMode }
        val effectivePerm = when {
            codex && previousMode in setOf("auto", "approve-for-me", "full") -> "default"
            AcpConfigMemory.isDangerousPermissionMode(previousMode) -> "default"
            else -> previousMode
        }
        val resetSessionOptions = if (codex) {
            emptyList()
        } else {
            prevCtx?.sessionOptions.orEmpty().map { opt ->
                if ((opt.id.equals("mode", ignoreCase = true) || opt.category.equals("mode", ignoreCase = true)) &&
                    AcpConfigMemory.isDangerousPermissionMode(opt.currentValue)
                ) {
                    opt.copy(currentValue = "default")
                } else {
                    opt
                }
            }
        }
        return AiChatSnapshotDto(
            targetId = targetId,
            source = "new_session",
            agentKind = agentKind.ifBlank { previous?.agentKind.orEmpty() },
            status = "idle",
            statusMessage = "",
            sessionTitle = "",
            sessionSummary = "",
            messages = emptyList(),

            context = ChatContextInfoDto(
                model = prevCtx?.model.orEmpty(),
                reasoningEffort = prevCtx?.reasoningEffort,
                serviceTier = prevCtx?.serviceTier,
                sessionId = "",
                cwd = effectiveCwd,
                contextTokens = 0L,
                contextWindow = prevCtx?.contextWindow ?: 0L,
                contextPercent = -1,
                outputTokens = 0L,
                turnCount = 0,
                permissionMode = effectivePerm,
                availableModels = prevCtx?.availableModels.orEmpty(),
                modelLabel = prevCtx?.modelLabel.orEmpty(),
                fastMode = prevCtx?.fastMode == true,
                modelChoices = prevCtx?.modelChoices.orEmpty(),
                sessionOptions = resetSessionOptions,
            ),
            pendingQuestion = null,
            pendingApproval = null,
            activities = emptyList(),
        )
    }
}
