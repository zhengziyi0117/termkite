package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.PendingQuestionDto
import io.github.zhengziyi0117.termkite.nativecore.QuestionItemDto
import io.github.zhengziyi0117.termkite.nativecore.QuestionOptionDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpQuestionPayloadTest {
    @Test
    fun resolvesSingleMultiFreeTextAndOtherAnswersInOrder() {
        val qSingle = QuestionItemDto(
            id = "q1",
            question = "Pick one",
            options = listOf(QuestionOptionDto("Alpha"), QuestionOptionDto("Beta")),
            multiSelect = false,
            allowOther = true,
        )
        val qMulti = QuestionItemDto(
            id = "q2",
            question = "Pick many",
            options = listOf(QuestionOptionDto("One"), QuestionOptionDto("Two")),
            multiSelect = true,
            allowOther = true,
        )
        val qFree = QuestionItemDto(
            id = "q3",
            question = "Enter secret",
            options = emptyList(),
            allowOther = true,
            isSecret = true,
        )
        val pending = PendingQuestionDto(
            requestId = "acp:q:1",
            harness = "agy",
            questions = listOf(qSingle, qMulti, qFree),
        )

        val partialDrafts = mapOf(
            "q1" to QuestionAnswerDraft(selectedOptions = setOf("Alpha")),
            "q2" to QuestionAnswerDraft(selectedOptions = setOf("Two", "One"), useOther = true, otherText = "  Three  "),
        )
        assertFalse(AcpQuestionPayload.isComplete(pending, partialDrafts))
        assertEquals(2, AcpQuestionPayload.firstUnansweredIndex(pending, partialDrafts))

        val completeDrafts = partialDrafts + (
            "q3" to QuestionAnswerDraft(otherText = "  secret-val ")
        )
        assertTrue(AcpQuestionPayload.isComplete(pending, completeDrafts))
        assertEquals(-1, AcpQuestionPayload.firstUnansweredIndex(pending, completeDrafts))

        val encoded = AcpQuestionPayload.encodeAnswersJson(pending, completeDrafts)
        val parsed = Json.parseToJsonElement(encoded).jsonObject["answers"]!!.jsonObject
        assertEquals(listOf("Alpha"), parsed["q1"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("One", "Two", "Three"), parsed["q2"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("secret-val"), parsed["q3"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun ignoresBlankOtherTextWhenAllowOtherIsFalseOrBlank() {
        val qNoOther = QuestionItemDto(
            id = "q1",
            question = "Pick",
            options = listOf(QuestionOptionDto("Only")),
            multiSelect = false,
            allowOther = false,
        )
        val draft = QuestionAnswerDraft(useOther = true, otherText = "custom")
        assertTrue(AcpQuestionPayload.resolvedAnswersFor(qNoOther, draft).isEmpty())
    }
}
