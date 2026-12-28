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
            probe.acpProviders.filter { AgentHarness.isAcpProvider(it) && it != "acp:codex-acp" }.distinct()

    fun supportsContinueLast(harness: String): Boolean =
        harness.isNotBlank() && !harness.equals("claude", ignoreCase = true)

    fun launchRequest(
        harness: String,
        cwd: String,
        permissionMode: String = "default",
        continueLast: Boolean = false,
        resumeSessionId: String = "",
        model: String = "",
        sessionOptions: Map<String, String> = emptyMap(),
    ): AiLaunchRequest {
        val trimmedId = resumeSessionId.trim()
        val effContinue = trimmedId.isEmpty() && continueLast && supportsContinueLast(harness)
        val rawMode = permissionMode.trim().ifBlank { "default" }
        val effMode = if (
            AcpConfigMemory.isDangerousPermissionMode(rawMode) &&
            !AcpConfigMemory.supportsDangerousMode(harness)
        ) {
            "default"
        } else {
            rawMode
        }
        val effModel = model.trim()
            .takeIf { it.isNotEmpty() && !it.startsWith("-") && choiceValue(it) }
            .orEmpty()
        val effOptions = sessionOptions.entries
            .filter { (k, v) ->
                keyId(k) &&
                    !k.equals("model", ignoreCase = true) &&
                    !k.equals("mode", ignoreCase = true) &&
                    choiceValue(v)
            }
            .take(16)
            .associate { it.key to it.value }
        return AiLaunchRequest(
            harness = harness,
            cwd = cwd.trim().ifBlank { "~" },
            permissionMode = effMode,
            resumeSessionId = trimmedId,
            continueLast = effContinue,
            model = effModel,
            sessionOptions = effOptions,
        )
    }

    fun freshSession(harness: String, cwd: String) = launchRequest(harness, cwd)

    // Do not invent model IDs or normalize an opaque ACP choice before returning it.
    private fun keyId(value: String) = value.length in 1..256 && value.none { it.isWhitespace() || it.isISOControl() }
    private fun choiceValue(value: String) =
        value.length in 1..256 && value == value.trim() && value.none { it.isISOControl() || it == '\n' || it == '\r' || it == '\t' }

    private val codexModes = setOf("default", "approve-for-me", "full", "read-only", "plan")

    fun picker(context: ChatContextInfoDto, harness: AgentHarness = AgentHarness.GENERIC): SessionControls {
        val controls = context.supportedControls.toSet()
        val models = if ("model" in controls)
            (context.modelChoices + context.availableModels.map { ModelChoiceDto(it, it) })
                .filter { choiceValue(it.id) && !it.id.startsWith("-") }.distinctBy { it.id } else emptyList()

        // ACP can advertise e.g. permissionPolicy with category=mode. "option" alone
        // covers ordinary settings only, even when the provider includes a mode row.
        val codex = harness == AgentHarness.CODEX
        val options = context.sessionOptions.filter { keyId(it.id) }.groupBy { it.id }.values.mapNotNull { group ->
            val option = group.singleOrNull() ?: return@mapNotNull null
            option.copy(choices = option.choices.filter { choiceValue(it.value) }.distinctBy { it.value })
        }
        val mode = options.singleOrNull { it.category.ifEmpty { it.id } == "mode" }
            ?.takeIf { "mode" in controls && !it.id.equals("model", true) && (!codex || it.id == "mode") }
            ?.let { if (codex) it.copy(choices = it.choices.filter { c -> c.value in codexModes }) else it }
            ?.takeIf { it.choices.isNotEmpty() }
        val parameters = options.filter { option ->
            val reserved = listOf(option.id, option.category).any {
                it.equals("mode", ignoreCase = true) || it.equals("model", ignoreCase = true)
            }
            !reserved && option.choices.isNotEmpty() && when {
                codex -> option.id in controls && (option.id == "effort" ||
                    (option.id == "service_tier" && option.choices.any { it.value == "fast" }))
                else -> "option" in controls
            }
        }
        return SessionControls(harness, controls, models, mode, parameters)
    }

    // Full Access must go through fullAccessCommand and thread confirmation.
    fun canSelectCodexMode(mode: String, option: SessionOptionDto?): Boolean =
        mode in codexModes && mode != "full" && option?.id == "mode" && option.choices.any {
            it.value == mode || (mode == "plan" && it.value == "read-only")
        }

    fun fullAccessCommand(target: String, thread: String, live: AiChatSnapshotDto?): String? {
        if (target.isBlank() || live?.targetId != target || live.source != "codex_app_server" ||
            live.context.sessionId != thread || !Regex("[A-Za-z0-9_-]{1,256}").matches(thread) ||
            live.status !in setOf("idle", "done", "error", "interrupted") || live.pendingApproval != null || live.pendingQuestion != null
        ) return null
        val mode = picker(live.context, AgentHarness.CODEX).mode ?: return null
        return "/mode full $thread".takeIf { mode.choices.any { it.value == "full" } }
    }

    fun canReloadAcpDangerousMode(
        target: String,
        sessionId: String,
        live: AiChatSnapshotDto?,
    ): Boolean {
        if (target.isBlank() || sessionId.isBlank() || live == null || live.targetId != target) return false
        if (live.source != "acp_daemon" || !AcpConfigMemory.supportsDangerousMode(live.agentKind)) return false
        if (live.context.sessionId != sessionId) return false
        if (live.status !in setOf("idle", "done", "error", "interrupted")) return false
        if (live.pendingApproval != null || live.pendingQuestion != null || live.queuedPrompts.isNotEmpty()) return false
        val controls = live.context.supportedControls
        return "reload" in controls && "yolo" in controls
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

/** The menu and typed commands use the same choices from the current, verified session. */
internal data class SessionControls(
    private val harness: AgentHarness,
    private val supported: Set<String>,
    val modelChoices: List<ModelChoiceDto>,
    val mode: SessionOptionDto?,
    val parameters: List<SessionOptionDto>,
) {
    val canConfigureModel: Boolean get() = modelChoices.isNotEmpty() || parameters.isNotEmpty()

    fun permits(raw: String): Boolean {
        val text = raw.trim()
        if (!text.startsWith('/')) return true
        val head = text.takeWhile { !it.isWhitespace() }.lowercase()
        val args = text.drop(head.length).trimStart()
        return when (head) {
            "/model" -> when {
                args.isEmpty() -> modelChoices.isNotEmpty()
                harness == AgentHarness.CODEX -> permitsCodexModel(args)
                else -> modelChoices.any { it.id == args }
            }
            "/mode" -> when {
                mode == null -> false
                args.isEmpty() -> true
                harness == AgentHarness.CODEX -> {
                    val value = args.lowercase().replace('_', '-')
                    mode.choices.any { it.value == value || (value == "plan" && it.value == "read-only") }
                }
                else -> mode.choices.any { it.value == args }
            }
            "/permissions", "/approvals" -> mode != null
            "/plan" -> if (harness == AgentHarness.CODEX) "plan" in supported &&
                args.lowercase() in setOf("", "on", "off")
                else harness != AgentHarness.CURSOR || args.isNotEmpty() || mode != null
            "/option" -> {
                val id = args.takeWhile { !it.isWhitespace() }
                val value = args.drop(id.length).trimStart()
                "option" in supported && parameters.any { option ->
                    args.isEmpty() || (option.id == id && option.choices.any { it.value == value })
                }
            }
            "/effort" -> "effort" in supported && parameters.any { option ->
                (option.id == "effort" || option.category.ifEmpty { option.id } in setOf("thought_level", "reasoning_effort")) &&
                    (args.isEmpty() || option.choices.any { it.value.equals(args, ignoreCase = harness == AgentHarness.CODEX) })
            }
            "/fast" -> if (harness == AgentHarness.CODEX) parameters.any { it.id == "service_tier" }
                else "fast" in supported && parameters.any { option ->
                    option.id == "fast" && when (args) {
                        "" -> true
                        "on", "true" -> option.choices.any { it.value == "true" }
                        "off", "false" -> option.choices.any { it.value == "false" }
                        else -> false
                    }
                }
            "/resume", "/history", "/conversations" -> "history" in supported
            "/compact" -> "compact" in supported && (harness != AgentHarness.CODEX || args.isEmpty() ||
                args == "off" || (args.toIntOrNull() ?: 0) in 1..99)
            "/new", "/clear", "/reset" -> "reset" in supported
            else -> true
        }
    }

    private fun permitsCodexModel(args: String): Boolean {
        val change = CodexModelChange.parse(args) ?: return false
        return (change.model.isEmpty() || "model" in supported) &&
            (change.effort.isEmpty() || parameters.any { it.id == "effort" && it.choices.any { c -> c.value == change.effort } }) &&
            (change.speed.isEmpty() || (change.speed in setOf("fast", "standard") && parameters.any { it.id == "service_tier" }))
    }
}
