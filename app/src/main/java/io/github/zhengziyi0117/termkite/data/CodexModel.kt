package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull

/** Keep the command ID separate from the text displayed in the chat header. */
data class CodexModelState(val id: String, val effort: String, val speed: String) {
    val fast: Boolean get() = speed == "fast" || speed == "ultrafast"

    fun summary(): String {
        if (id.isBlank()) return "选择模型"
        val name = if (id.startsWith("gpt-")) {
            "GPT " + id.removePrefix("gpt-").split('-').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        } else id
        return listOfNotNull(
            name,
            effort.takeIf { it.isNotBlank() }?.let(ModelCatalogGrouper::effortDisplayLabel),
            speed.takeUnless { it.isBlank() || it == "standard" }?.replaceFirstChar(Char::uppercase),
        ).joinToString(" · ")
    }

    companion object {
        fun resolve(context: ChatContextInfoDto, defaults: AgentCapabilitiesDto?): CodexModelState {
            val id = context.model.ifBlank { defaults?.defaultModel.orEmpty() }
            val effort = context.reasoningEffort ?: defaults?.defaultEffort.orEmpty()
            val speed = context.serviceTier ?: if (defaults?.fastMode == true) "fast" else "standard"
            return CodexModelState(id, effort.takeUnless { it == "default" }.orEmpty(), speed)
        }
    }
}

enum class CodexChangeResult { CONFIRMED, UNCONFIRMED, FAILED }

/** Codex 0.177 accepts one positional model ID. Options belong to the current session. */
data class CodexModelChange(
    val model: String = "",
    val effort: String = "",
    val speed: String = "",
) : HarnessCommandAction {
    private val toggleFast get() = model.isEmpty() && effort.isEmpty() && speed.isEmpty()
    val command: String get() = if (toggleFast) "/fast" else buildString {
        append("/model")
        if (model.isNotEmpty()) append(" $model")
        if (effort.isNotEmpty()) append(" --reasoning=$effort")
        if (speed.isNotEmpty()) append(" --speed=$speed")
    }

    // A transport timeout may still mean the command reached the pane. Observe the
    // normal poll stream in either case, without repeating the write.
    suspend fun checkResult(
        sent: Result<Unit>,
        before: ChatContextInfoDto,
        snapshots: Flow<ChatContextInfoDto?>,
    ): CodexChangeResult {
        if (sent.isFailure) {
            val message = sent.exceptionOrNull()?.message.orEmpty()
            if (!message.startsWith(RustBridge.SEND_AMBIGUOUS_PREFIX) && !message.contains("timed out", ignoreCase = true)) {
                return CodexChangeResult.FAILED
            }
        }
        val observed = withTimeoutOrNull(8_000) {
            snapshots.firstOrNull { it != null && confirmed(before, it) }
        }
        return if (observed != null) CodexChangeResult.CONFIRMED else CodexChangeResult.UNCONFIRMED
    }

    // Compare session evidence only, never the configuration fallback.
    fun confirmed(before: ChatContextInfoDto, after: ChatContextInfoDto): Boolean {
        if (before.sessionId.isNotBlank() && before.sessionId != after.sessionId) return false
        if (model.isNotEmpty() && after.model != model) return false
        val expectedEffort = if (effort == "none") "default" else effort
        if (expectedEffort.isNotEmpty() && after.reasoningEffort != expectedEffort) return false
        if (speed.isNotEmpty() && after.serviceTier != speed) return false
        if (toggleFast) {
            return before.serviceTier != null && after.serviceTier != null &&
                (before.serviceTier == "fast") != (after.serviceTier == "fast")
        }
        val effortChanged = after.reasoningEffort != null && before.reasoningEffort != after.reasoningEffort
        return (model.isNotEmpty() && before.model != after.model) ||
            ((effort.isNotEmpty() || model.isNotEmpty()) && effortChanged) ||
            (speed.isNotEmpty() && before.serviceTier != after.serviceTier)
    }

    companion object {
        private val id = Regex("""[A-Za-z0-9][A-Za-z0-9._:/-]*""")
        private val efforts = setOf("minimal", "low", "medium", "high", "xhigh", "max", "ultra", "none")

        fun validModelId(value: String) = id.matches(value)

        fun forEffort(value: String) = value.lowercase().takeIf { it in efforts }?.let { CodexModelChange(effort = it) }

        fun parse(args: String): CodexModelChange? {
            val tokens = args.split(Regex("""[ \t]+""")).iterator()
            var model = ""
            var effort = ""
            var speed = ""
            while (tokens.hasNext()) {
                val token = tokens.next()
                val key = token.substringBefore('=')
                if (key == "--reasoning" || key == "--speed") {
                    val value = when {
                        '=' in token -> token.substringAfter('=')
                        tokens.hasNext() -> tokens.next()
                        else -> return null
                    }.lowercase()
                    when {
                        key == "--reasoning" && effort.isEmpty() && value in efforts -> effort = value
                        key == "--speed" && speed.isEmpty() && id.matches(value) -> speed = value
                        else -> return null
                    }
                } else if (model.isEmpty() && id.matches(token)) {
                    model = token
                } else if (model.isNotEmpty() && effort.isEmpty() && token.lowercase() in efforts) {
                    // Accept the old TermKite shorthand, but never send it verbatim.
                    effort = token.lowercase()
                } else return null
            }
            return CodexModelChange(model, effort, speed)
        }
    }
}
