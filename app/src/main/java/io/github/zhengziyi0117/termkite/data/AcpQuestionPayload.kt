package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.PendingQuestionDto
import io.github.zhengziyi0117.termkite.nativecore.QuestionItemDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

data class QuestionAnswerDraft(
    val selectedOptions: Set<String> = emptySet(),
    val useOther: Boolean = false,
    val otherText: String = "",
)

/** Builds, validates, and serializes structured answers for ACP daemon `pending_question` requests. */
object AcpQuestionPayload {
    fun resolvedAnswersFor(
        question: QuestionItemDto,
        draft: QuestionAnswerDraft,
    ): List<String> {
        val out = LinkedHashSet<String>()
        if (question.options.isNotEmpty()) {
            for (opt in question.options) {
                if (opt.label in draft.selectedOptions && opt.label.isNotBlank()) {
                    out.add(opt.label)
                }
            }
        }
        val includeOther = question.options.isEmpty() || (question.allowOther && draft.useOther)
        if (includeOther) {
            val trimmed = draft.otherText.trim()
            if (trimmed.isNotEmpty()) {
                out.add(trimmed)
            }
        }
        return out.toList()
    }

    fun isQuestionAnswered(
        question: QuestionItemDto,
        draft: QuestionAnswerDraft,
    ): Boolean = resolvedAnswersFor(question, draft).isNotEmpty()

    fun isComplete(
        pending: PendingQuestionDto,
        drafts: Map<String, QuestionAnswerDraft>,
    ): Boolean {
        if (pending.questions.isEmpty()) return false
        return pending.questions.all { q ->
            isQuestionAnswered(q, drafts[q.id] ?: QuestionAnswerDraft())
        }
    }

    fun firstUnansweredIndex(
        pending: PendingQuestionDto,
        drafts: Map<String, QuestionAnswerDraft>,
    ): Int {
        return pending.questions.indexOfFirst { q ->
            !isQuestionAnswered(q, drafts[q.id] ?: QuestionAnswerDraft())
        }
    }

    fun encodeAnswersJson(
        pending: PendingQuestionDto,
        drafts: Map<String, QuestionAnswerDraft>,
    ): String {
        val payload = buildJsonObject {
            put(
                "answers",
                buildJsonObject {
                    for (q in pending.questions) {
                        val ans = resolvedAnswersFor(q, drafts[q.id] ?: QuestionAnswerDraft())
                        if (ans.isNotEmpty()) {
                            put(q.id, JsonArray(ans.map { JsonPrimitive(it) }))
                        }
                    }
                },
            )
        }
        return Json.encodeToString(payload)
    }
}
