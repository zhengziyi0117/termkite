package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ModelChoiceDto
import io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto
import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto

internal object DaemonUiPolicy {
    private val nativeOrder = listOf("agy", "claude", "codex", "cursor")

    fun launchable(probe: AiProbeDto): List<String> =
        if (!probe.installed) emptyList() else nativeOrder.filter { it in probe.installedHarnesses } +
            probe.acpProviders.filter(AgentHarness::isAcpProvider).distinct()

    fun supportsContinueLast(harness: String): Boolean =
        harness.isNotBlank() && !harness.equals("claude", ignoreCase = true)

    fun launchRequest(
        harness: String,
        cwd: String,
        continueLast: Boolean = false,
        resumeSessionId: String = "",
    ): AiLaunchRequest {
        val trimmedId = resumeSessionId.trim()
        val effContinue = trimmedId.isEmpty() && continueLast && supportsContinueLast(harness)
        return AiLaunchRequest(
            harness = harness,
            cwd = cwd.trim().ifBlank { "~" },
            permissionMode = "default",
            resumeSessionId = trimmedId,
            continueLast = effContinue,
        )
    }

    fun freshSession(harness: String, cwd: String) = launchRequest(harness, cwd)

    // Do not invent model IDs or normalize an opaque ACP choice before returning it.
    private fun keyId(value: String) = value.length in 1..256 && value.none { it.isWhitespace() || it.isISOControl() }
    private fun choiceValue(value: String) =
        value.length in 1..256 && value == value.trim() && value.none { it.isISOControl() || it == '\n' || it == '\r' || it == '\t' }

    fun picker(context: ChatContextInfoDto): ChatContextInfoDto {
        val controls = context.supportedControls.toSet()
        val models = if ("model" in controls)
            (context.modelChoices + context.availableModels.map { ModelChoiceDto(it, it) })
                .filter { choiceValue(it.id) && !it.id.startsWith("-") }.distinctBy { it.id } else emptyList()
        val options = context.sessionOptions.filter {
            keyId(it.id) && (it.id in controls || ("option" in controls && it.id !in setOf("mode", "model")))
        }.map { opt -> opt.copy(choices = opt.choices.filter { choiceValue(it.value) }.distinctBy { it.value }) }
            .filter { it.choices.isNotEmpty() }.distinctBy { it.id }
        return context.copy(modelChoices = models, sessionOptions = options)
    }

    private val codexModes = setOf("default", "approve-for-me", "full", "read-only", "plan")

    fun codexPicker(context: ChatContextInfoDto): ChatContextInfoDto {
        val options = picker(context)
        return options.copy(sessionOptions = options.sessionOptions.map { option ->
            if (option.id != "mode") option else option.copy(
                choices = option.choices.filter { it.value in codexModes },
            )
        }.filter { it.choices.isNotEmpty() })
    }

    // Full Access must go through fullAccessCommand and thread confirmation.
    fun canSelectCodexMode(mode: String, option: SessionOptionDto?): Boolean =
        mode in codexModes && mode != "full" && option?.id == "mode" && option.choices.any {
            it.value == mode || (mode == "plan" && it.value == "read-only")
        }

    fun fullAccessCommand(target: String, thread: String, live: AiChatSnapshotDto?): String? {
        if (target.isBlank() || live?.targetId != target || live.source != "codex_app_server" ||
            live.context.sessionId != thread || !Regex("[A-Za-z0-9_-]{1,256}").matches(thread) ||
            live.status !in setOf("idle", "done", "error") || live.pendingApproval != null || live.pendingQuestion != null
        ) return null
        val mode = picker(live.context).sessionOptions.singleOrNull { it.id == "mode" } ?: return null
        return "/mode full $thread".takeIf { mode.choices.any { it.value == "full" } }
    }

    fun permitsControl(raw: String, controls: List<String>): Boolean {
        val head = raw.trimStart().takeWhile { !it.isWhitespace() }.lowercase()
        return when (head) {
            "/model" -> {
                val args = raw.trim().split(Regex("\\s+")).drop(1)
                ("model" in controls || (args.isNotEmpty() && args.all { it.startsWith("--") })) &&
                    args.all { when {
                        it.startsWith("--reasoning=") -> "effort" in controls
                        it.startsWith("--speed=") -> "service_tier" in controls || "fast" in controls
                        it.startsWith("--") -> false
                        else -> "model" in controls
                    } }
            }
            "/mode", "/approvals", "/permissions" -> "mode" in controls || "option" in controls
            "/effort" -> "effort" in controls
            "/fast" -> "service_tier" in controls || "fast" in controls
            "/option" -> "option" in controls
            "/resume", "/history", "/conversations" -> "history" in controls
            "/compact" -> "compact" in controls
            "/new", "/clear", "/reset" -> "reset" in controls
            else -> true // Local presentation and ordinary prompts are not daemon controls.
        }
    }

    // An approval carries an explicit target; a question is scoped by its enclosing live snapshot.
    fun permitsDecision(targetId: String, snapshot: AiChatSnapshotDto?, requestId: String, decision: String): Boolean {
        if (targetId.isBlank() || requestId.isBlank() || snapshot == null || snapshot.targetId != targetId) return false
        return when (decision) {
            "allow", "deny" -> snapshot.pendingApproval?.let { it.targetId == targetId && it.requestId == requestId } == true
            "answer", "cancel" -> snapshot.pendingQuestion?.requestId == requestId
            else -> false
        }
    }
}
