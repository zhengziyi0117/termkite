package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import kotlin.math.abs

/** Only a fresh, matching terminal menu can generate keystrokes. A Hook takes precedence. */
internal fun verifiedMenuKeys(
    displayed: HerdrChatSnapshotDto,
    fresh: HerdrChatSnapshotDto,
    targetId: String,
    selection: Int?, // null means dismiss with Escape
): List<String>? {
    val prompt = displayed.interactivePrompt ?: return null
    if (targetId.isBlank() || displayed.targetId != targetId || fresh.targetId != targetId ||
        displayed.context.sessionId != fresh.context.sessionId || displayed.context.cwd != fresh.context.cwd ||
        displayed.agentKind != fresh.agentKind || displayed.status != fresh.status ||
        displayed.pendingApproval != null || fresh.pendingApproval != null ||
        fresh.interactivePrompt != prompt || displayed.rawTail.isBlank() || displayed.rawTail != fresh.rawTail
    ) return null
    if (prompt.options.size !in 2..18 || prompt.selectedIndex !in prompt.options.indices ||
        prompt.options.withIndex().any { (i, option) ->
            option.index != i || option.selected != (i == prompt.selectedIndex)
        }
    ) return null
    if (selection == null) return listOf("esc")
    if (selection !in prompt.options.indices) return null
    val delta = selection - prompt.selectedIndex
    return List(abs(delta)) { if (delta < 0) "up" else "down" } + "enter"
}
