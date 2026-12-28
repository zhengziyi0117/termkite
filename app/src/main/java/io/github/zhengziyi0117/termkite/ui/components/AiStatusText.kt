package io.github.zhengziyi0117.termkite.ui.components

import android.content.res.Resources
import androidx.annotation.StringRes
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.LEGACY_COMPACTION_IN_PROGRESS

internal data class AiStatusLabel(@StringRes val resource: Int, val detail: String? = null)

/*
 * The current daemon protocol has a stable coarse status, but no detail code. Translate only
 * exact messages and parse only known wrappers emitted by TermKite itself. Keep opaque provider
 * messages, tool names, and error detail unchanged. Do not use displayed text to drive state.
 */
private val exactDaemonStatusLabels = mapOf(
    "正在思考…" to R.string.ai_thinking,
    "正在执行…" to R.string.status_ai_executing,
    "等待回答问题" to R.string.status_ai_waiting_answer,
    "已开启新会话" to R.string.status_ai_session_restarted,
    "已发送中断" to R.string.status_ai_interrupt_sent,
    "进程已退出" to R.string.status_ai_process_exited,
    "任务已中断" to R.string.status_ai_turn_interrupted,
    "任务失败" to R.string.status_ai_turn_failed,
    "任务已结束，结果未知" to R.string.status_ai_turn_unknown,
    "Codex 启动结果未知，请勿重发；若一直无响应，请关闭后重新打开会话" to
        R.string.status_ai_codex_start_unknown,
    "pending approval or question must be resolved first" to
        R.string.ai_pending_approval_or_question_first,
    "too many queued messages" to R.string.ai_too_many_queued_messages,
    "Codex context full. Compact or start a new thread." to R.string.codex_context_full,
    "Codex limit reached. Check usage before retrying." to R.string.codex_limit,
    "Codex connection failed. Check the host and service." to R.string.codex_conn_error,
    "Codex model unavailable. Select another model." to R.string.codex_model_missing,
    "Codex authentication failed. Check host sign-in." to R.string.codex_login_error,
    "Codex turn failed. Check the session before retrying." to R.string.codex_turn_error,
    "Codex compaction unconfirmed" to R.string.codex_compact_unknown,
    LEGACY_COMPACTION_IN_PROGRESS to R.string.ai_compacting_context,
)

private val daemonStatusWrappers = mapOf(
    "等待审批 · " to R.string.status_ai_waiting_approval,
    "发送失败: " to R.string.status_ai_send_failed,
    "请求失败: " to R.string.status_ai_request_failed,
    "切换会话失败: " to R.string.status_ai_switch_failed,
    "任务失败: " to R.string.status_ai_turn_failed_detail,
)

private val daemonExitStatus = Regex("""进程已退出 \((-?\d+)\)""")

internal fun daemonStatusLabel(raw: String): AiStatusLabel? {
    exactDaemonStatusLabels[raw]?.let { return AiStatusLabel(it) }
    for ((prefix, resource) in daemonStatusWrappers) {
        if (raw.startsWith(prefix)) return AiStatusLabel(resource, raw.removePrefix(prefix))
    }
    return daemonExitStatus.matchEntire(raw)?.let {
        AiStatusLabel(R.string.status_ai_process_exit_code, it.groupValues[1])
    }
}

internal fun Resources.localizeDaemonStatus(raw: String): String {
    val label = daemonStatusLabel(raw) ?: return raw
    return if (label.detail == null) getString(label.resource) else getString(label.resource, label.detail)
}
