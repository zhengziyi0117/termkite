package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.AcpQuestionPayload
import io.github.zhengziyi0117.termkite.data.QuestionAnswerDraft
import io.github.zhengziyi0117.termkite.nativecore.PendingQuestionDto
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.nativecore.QuestionItemDto

/**
 * Material 3 Expressive interactive question card for unified ACP daemon questions
 * (single-select, multi-select, multi-question stepping, and custom free-text input).
 */
@Composable
fun AcpQuestionCard(
    question: PendingQuestionDto,
    submitting: Boolean,
    onSubmit: (answersJson: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val questions = question.questions
    if (questions.isEmpty()) return

    var currentIndex by remember(question.requestId) { mutableIntStateOf(0) }
    val safeIndex = currentIndex.coerceIn(0, questions.lastIndex)
    val drafts = remember(question.requestId) { mutableStateMapOf<String, QuestionAnswerDraft>() }

    val activeQ = questions[safeIndex]
    val activeDraft = drafts[activeQ.id] ?: QuestionAnswerDraft()
    val allComplete = AcpQuestionPayload.isComplete(question, drafts)
    val canAdvanceNext = questions.size > 1 && safeIndex < questions.lastIndex && !allComplete

    val harnessLabel = when (question.harness.lowercase()) {
        "claude" -> "Claude Code"
        "codex" -> "Codex"
        "agy" -> "Antigravity"
        "cursor" -> "Cursor"
        else -> question.harness.ifBlank { "Agent" }
    }

    fun updateDraft(q: QuestionItemDto, transform: (QuestionAnswerDraft) -> QuestionAnswerDraft) {
        val current = drafts[q.id] ?: QuestionAnswerDraft()
        drafts[q.id] = transform(current)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SheetLeadingIconBadge(
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = question.title.ifBlank { localized.getString(R.string.ai_please_answer_these_questions) },
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(cs.secondaryContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = harnessLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer,
                                maxLines = 1,
                            )
                        }
                        if (questions.size > 1) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(cs.surfaceContainerHighest)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "${safeIndex + 1}/${questions.size}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = localized.getString(R.string.ai_dismiss_question),
                    size = 36.dp,
                    iconSize = 18.dp,
                    enabled = !submitting,
                    onClick = onDismiss,
                )
            }

            if (questions.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    questions.forEachIndexed { idx, q ->
                        val isCurrent = idx == safeIndex
                        val answered = AcpQuestionPayload.isQuestionAnswered(
                            q,
                            drafts[q.id] ?: QuestionAnswerDraft(),
                        )
                        val chipBg = when {
                            isCurrent -> cs.primaryContainer
                            answered -> cs.secondaryContainer
                            else -> cs.surfaceContainer
                        }
                        val chipFg = when {
                            isCurrent -> cs.onPrimaryContainer
                            answered -> cs.onSecondaryContainer
                            else -> cs.onSurfaceVariant
                        }
                        Surface(
                            shape = CircleShape,
                            color = chipBg,
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !submitting) { currentIndex = idx },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (answered) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = chipFg,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Text(
                                    text = q.header.ifBlank { "Q${idx + 1}" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = chipFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = activeQ.question,
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    val modeTag = when {
                        activeQ.options.isEmpty() -> localized.getString(R.string.ai_input)
                        activeQ.multiSelect -> localized.getString(R.string.ai_select_multiple)
                        else -> localized.getString(R.string.ai_select_one)
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(cs.surfaceContainerHighest)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = modeTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                if (activeQ.options.isNotEmpty()) {
                    val showOtherRow = activeQ.allowOther
                    val totalRows = activeQ.options.size + if (showOtherRow) 1 else 0
                    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                        activeQ.options.forEachIndexed { optIdx, opt ->
                            val selected = opt.label in activeDraft.selectedOptions
                            val rowIcon = when {
                                activeQ.multiSelect && selected -> Icons.Rounded.CheckBox
                                activeQ.multiSelect -> Icons.Rounded.CheckBoxOutlineBlank
                                selected -> Icons.Rounded.CheckCircle
                                else -> Icons.Rounded.RadioButtonUnchecked
                            }
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(optIdx, totalRows),
                                containerColor = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                onClick = if (submitting) {
                                    null
                                } else {
                                    {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        updateDraft(activeQ) { prev ->
                                            if (activeQ.multiSelect) {
                                                val nextSet = if (opt.label in prev.selectedOptions) {
                                                    prev.selectedOptions - opt.label
                                                } else {
                                                    prev.selectedOptions + opt.label
                                                }
                                                prev.copy(selectedOptions = nextSet)
                                            } else {
                                                prev.copy(
                                                    selectedOptions = setOf(opt.label),
                                                    useOther = false,
                                                )
                                            }
                                        }
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = rowIcon,
                                        contentDescription = null,
                                        tint = if (selected) cs.primary else cs.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = opt.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                        )
                                        if (opt.description.isNotBlank()) {
                                            Text(
                                                text = opt.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (selected) {
                                                    cs.onPrimaryContainer.copy(alpha = 0.85f)
                                                } else {
                                                    cs.onSurfaceVariant
                                                },
                                            )
                                        }
                                    }
                                    if (opt.recommended) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(cs.tertiaryContainer)
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = localized.getString(R.string.ai_recommended),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.onTertiaryContainer,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (showOtherRow) {
                            val otherSelected = activeDraft.useOther
                            val otherIcon = when {
                                activeQ.multiSelect && otherSelected -> Icons.Rounded.CheckBox
                                activeQ.multiSelect -> Icons.Rounded.CheckBoxOutlineBlank
                                otherSelected -> Icons.Rounded.CheckCircle
                                else -> Icons.Rounded.Edit
                            }
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(activeQ.options.size, totalRows),
                                containerColor = if (otherSelected) cs.primaryContainer else cs.surfaceContainer,
                                onClick = if (submitting) {
                                    null
                                } else {
                                    {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        updateDraft(activeQ) { prev ->
                                            if (activeQ.multiSelect) {
                                                prev.copy(useOther = !prev.useOther)
                                            } else {
                                                prev.copy(selectedOptions = emptySet(), useOther = true)
                                            }
                                        }
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = otherIcon,
                                        contentDescription = null,
                                        tint = if (otherSelected) cs.primary else cs.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = localized.getString(R.string.ai_other_custom_response),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (otherSelected) cs.onPrimaryContainer else cs.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                val showTextInput = activeQ.options.isEmpty() || (activeQ.allowOther && activeDraft.useOther)
                if (showTextInput) {
                    OutlinedTextField(
                        value = activeDraft.otherText,
                        onValueChange = { next ->
                            updateDraft(activeQ) { prev ->
                                prev.copy(
                                    useOther = true,
                                    otherText = next,
                                    selectedOptions = if (activeQ.multiSelect) prev.selectedOptions else emptySet(),
                                )
                            }
                        },
                        enabled = !submitting,
                        label = { Text(if (activeQ.options.isEmpty()) localized.getString(R.string.ai_enter_an_answer) else localized.getString(R.string.ai_custom_response)) },
                        placeholder = { Text(localized.getString(R.string.ai_enter_text)) },
                        singleLine = activeQ.isSecret,
                        maxLines = if (activeQ.isSecret) 1 else 3,
                        visualTransformation = if (activeQ.isSecret) {
                            PasswordVisualTransformation()
                        } else {
                            VisualTransformation.None
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (questions.size > 1 && safeIndex > 0) {
                    OutlinedButton(
                        onClick = { currentIndex = (safeIndex - 1).coerceAtLeast(0) },
                        enabled = !submitting,
                        shape = CircleShape,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(localized.getString(R.string.ai_previous_question), maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !submitting,
                        shape = CircleShape,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(localized.getString(R.string.ai_skip), maxLines = 1)
                    }
                }

                Button(
                    onClick = {
                        if (canAdvanceNext) {
                            currentIndex = (safeIndex + 1).coerceAtMost(questions.lastIndex)
                        } else if (!allComplete) {
                            val missing = AcpQuestionPayload.firstUnansweredIndex(question, drafts)
                            if (missing >= 0) {
                                currentIndex = missing
                            }
                        } else {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSubmit(AcpQuestionPayload.encodeAnswersJson(question, drafts))
                        }
                    },
                    enabled = !submitting && (canAdvanceNext || allComplete || questions.size > 1),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    if (!canAdvanceNext && allComplete) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    val btnText = when {
                        submitting -> localized.getString(R.string.ai_sending_364970)
                        canAdvanceNext -> localized.getString(R.string.ai_next_question)
                        else -> localized.getString(R.string.ai_submit_answer)
                    }
                    Text(btnText, maxLines = 1)
                }
            }
        }
    }
}
