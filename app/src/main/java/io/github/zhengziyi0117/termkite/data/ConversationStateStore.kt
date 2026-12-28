package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class OutgoingMessageState {
    SENDING,
    SENT_PENDING_SYNC,
    AMBIGUOUS_NEED_RECONCILE,
    FAILED,
}

data class PendingOutgoingMessage(
    val id: String,
    val sessionId: Long,
    val hostId: String,
    val targetId: String,
    val text: String,
    val state: OutgoingMessageState = OutgoingMessageState.SENDING,
    val error: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val images: List<String> = emptyList(),
)

object ConversationKeys {
    /** Runtime key uniquely bound to a live SSH connection + remote pane/target. */
    fun memoryKey(sessionId: Long, targetId: String): String = "$sessionId|$targetId"

    /** Persistent draft key bound to a stable host profile + remote pane/target. */
    fun draftKey(hostId: String, targetId: String): String = "$hostId::$targetId"
}

/**
 * Isolated state store for conversation identity, host-scoped persistent drafts,
 * session-scoped pending attachments, and single-submit outgoing message tracking.
 */
class ConversationStateStore(
    initialDrafts: Map<String, String>,
    private val persistDrafts: (Map<String, String>) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _activeConversationKey = MutableStateFlow<String?>(null)
    val activeConversationKey: StateFlow<String?> = _activeConversationKey.asStateFlow()

    // Only keep properly host-scoped drafts in active lookup; legacy unscoped keys (without "::")
    // remain untouched in map until cleaned, never auto-attached to an arbitrary host's pane.
    private val _chatDrafts = MutableStateFlow(initialDrafts)
    val chatDrafts: StateFlow<Map<String, String>> = _chatDrafts.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<Map<String, List<ChatAttachment>>>(emptyMap())
    val pendingAttachments: StateFlow<Map<String, List<ChatAttachment>>> = _pendingAttachments.asStateFlow()

    private val _outgoingMessages = MutableStateFlow<Map<String, List<PendingOutgoingMessage>>>(emptyMap())
    val outgoingMessages: StateFlow<Map<String, List<PendingOutgoingMessage>>> = _outgoingMessages.asStateFlow()

    fun setActiveConversation(sessionId: Long?, targetId: String?) {
        _activeConversationKey.value = if (sessionId != null && !targetId.isNullOrBlank()) {
            ConversationKeys.memoryKey(sessionId, targetId)
        } else {
            null
        }
    }

    fun getDraft(hostId: String, targetId: String): String =
        _chatDrafts.value[ConversationKeys.draftKey(hostId, targetId)].orEmpty()

    fun updateDraft(hostId: String, targetId: String, text: String) {
        val key = ConversationKeys.draftKey(hostId, targetId)
        _chatDrafts.update { current ->
            val next = if (text.isEmpty()) current - key else current + (key to text)
            if (next != current) {
                persistDrafts(next)
            }
            next
        }
    }

    fun addAttachment(sessionId: Long, targetId: String, attachment: ChatAttachment) {
        val key = ConversationKeys.memoryKey(sessionId, targetId)
        _pendingAttachments.update { current ->
            current + (key to (current[key].orEmpty() + attachment))
        }
    }

    fun removeAttachment(sessionId: Long, targetId: String, attachmentId: String) {
        val key = ConversationKeys.memoryKey(sessionId, targetId)
        _pendingAttachments.update { current ->
            val list = current[key].orEmpty().filterNot { it.id == attachmentId }
            if (list.isEmpty()) current - key else current + (key to list)
        }
    }

    fun clearAttachments(sessionId: Long, targetId: String) {
        val key = ConversationKeys.memoryKey(sessionId, targetId)
        _pendingAttachments.update { it - key }
    }

    fun clearSessionRuntimeState(sessionId: Long) {
        val prefix = "$sessionId|"
        if (_activeConversationKey.value?.startsWith(prefix) == true) {
            _activeConversationKey.value = null
        }
        _pendingAttachments.update { map -> map.filterKeys { !it.startsWith(prefix) } }
        _outgoingMessages.update { map -> map.filterKeys { !it.startsWith(prefix) } }
    }

    /**
     * Atomically migrates runtime conversation bindings from a dropped SSH session ID to its
     * reconnected replacement so the open chat, pending attachments, and outgoing status survive
     * mobile screen-off / network transitions seamlessly.
     */
    fun migrateSessionId(oldSessionId: Long, newSessionId: Long) {
        if (oldSessionId == newSessionId) return
        val oldPrefix = "$oldSessionId|"
        val newPrefix = "$newSessionId|"

        val curActive = _activeConversationKey.value
        if (curActive != null && curActive.startsWith(oldPrefix)) {
            _activeConversationKey.value = newPrefix + curActive.removePrefix(oldPrefix)
        }

        _pendingAttachments.update { map ->
            if (map.keys.none { it.startsWith(oldPrefix) }) return@update map
            val next = LinkedHashMap<String, List<ChatAttachment>>(map.size)
            for ((k, v) in map) {
                if (k.startsWith(oldPrefix)) {
                    val migratedKey = newPrefix + k.removePrefix(oldPrefix)
                    next[migratedKey] = (next[migratedKey].orEmpty() + v)
                } else {
                    next[k] = (next[k].orEmpty() + v)
                }
            }
            next
        }

        _outgoingMessages.update { map ->
            if (map.keys.none { it.startsWith(oldPrefix) }) return@update map
            val next = LinkedHashMap<String, List<PendingOutgoingMessage>>(map.size)
            for ((k, v) in map) {
                if (k.startsWith(oldPrefix)) {
                    val migratedKey = newPrefix + k.removePrefix(oldPrefix)
                    val migratedItems = v.map { it.copy(sessionId = newSessionId) }
                    next[migratedKey] = (next[migratedKey].orEmpty() + migratedItems)
                } else {
                    next[k] = (next[k].orEmpty() + v)
                }
            }
            next
        }
    }

    /**
     * Dispatches a prompt ONCE inside [scope].
     * Never automatically re-submits on timeout/ambiguous errors; instead marks the item as
     * [OutgoingMessageState.AMBIGUOUS_NEED_RECONCILE] and triggers [onReconcileRequested] so
     * the caller fetches the latest remote transcript before the user decides whether to resend.
     */
    fun dispatchPromptOnce(
        scope: CoroutineScope,
        sessionId: Long,
        hostId: String,
        targetId: String,
        text: String,
        trackOptimistic: Boolean,
        sendAction: suspend (Long, String, String) -> Result<Unit>,
        onAccepted: suspend () -> Unit = {},
        onReconcileRequested: suspend () -> Unit = {},
        onUntrackedFailure: (String) -> Unit = {},
        images: List<String> = emptyList(),
    ): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        val msgId = "out-${nowMs()}-${UUID.randomUUID().toString().take(6)}"

        if (trackOptimistic) {
            _outgoingMessages.update { current ->
                val item = PendingOutgoingMessage(
                    id = msgId,
                    sessionId = sessionId,
                    hostId = hostId,
                    targetId = targetId,
                    text = clean,
                    state = OutgoingMessageState.SENDING,
                    createdAtMs = nowMs(),
                    images = images,
                )
                current + (memKey to (current[memKey].orEmpty() + item))
            }
        }

        scope.launch {
            val res = runCatching { sendAction(sessionId, targetId, clean) }.getOrElse { Result.failure(it) }
            if (res.isSuccess) {
                if (trackOptimistic) {
                    updateOutgoingState(memKey, msgId, OutgoingMessageState.SENT_PENDING_SYNC, null)
                }
                runCatching { onAccepted() }
            } else {
                val rawErr = res.exceptionOrNull()?.message ?: "网络或连接异常"
                val isAmbiguous = rawErr.startsWith(RustBridge.SEND_AMBIGUOUS_PREFIX) ||
                    rawErr.contains("timed out", ignoreCase = true)
                val cleanErr = rawErr.removePrefix(RustBridge.SEND_AMBIGUOUS_PREFIX).trim()
                if (trackOptimistic) {
                    val nextState = if (isAmbiguous) {
                        OutgoingMessageState.AMBIGUOUS_NEED_RECONCILE
                    } else {
                        OutgoingMessageState.FAILED
                    }
                    updateOutgoingState(memKey, msgId, nextState, cleanErr)
                    if (isAmbiguous) {
                        runCatching { onReconcileRequested() }
                    }
                } else {
                    onUntrackedFailure(if (isAmbiguous) "结果待确认：$cleanErr" else "发送失败：$cleanErr")
                }
            }
        }
        return msgId
    }

    private fun updateOutgoingState(
        memKey: String,
        msgId: String,
        newState: OutgoingMessageState,
        error: String?,
    ) {
        _outgoingMessages.update { current ->
            val list = current[memKey].orEmpty()
            if (list.none { it.id == msgId }) return@update current
            val updated = list.map { m ->
                if (m.id == msgId) m.copy(state = newState, error = error) else m
            }
            current + (memKey to updated)
        }
    }

    fun dismissOutgoing(sessionId: Long, targetId: String, msgId: String) {
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        _outgoingMessages.update { current ->
            val next = current[memKey].orEmpty().filterNot { it.id == msgId }
            if (next.isEmpty()) current - memKey else current + (memKey to next)
        }
    }

    fun clearOutgoing(sessionId: Long, targetId: String) {
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        _outgoingMessages.update { it - memKey }
    }

    fun restoreFailedToDraft(sessionId: Long, hostId: String, targetId: String, msgId: String) {
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        val item = _outgoingMessages.value[memKey].orEmpty().find { it.id == msgId } ?: return
        val existingDraft = getDraft(hostId, targetId)
        val restored = if (existingDraft.isBlank()) item.text else "$existingDraft\n${item.text}"
        updateDraft(hostId, targetId, restored)
        dismissOutgoing(sessionId, targetId, msgId)
    }

    fun reconcileWithRemote(
        sessionId: Long,
        targetId: String,
        remoteMessages: List<ChatMessageDto>,
        remoteQueuedTexts: List<String> = emptyList(),
    ) {
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        val existing = _outgoingMessages.value[memKey].orEmpty()
        if (existing.isEmpty()) return
        val now = nowMs()
        val recentUserTexts = remoteMessages.takeLast(16).filter { it.role == "user" }.map { it.text } +
            remoteQueuedTexts
        val filtered = existing.filter { pending ->
            when (pending.state) {
                OutgoingMessageState.SENDING, OutgoingMessageState.FAILED -> true
                OutgoingMessageState.SENT_PENDING_SYNC -> {
                    val matched = matchesRemoteUserText(pending.text, recentUserTexts)
                    val expiredSlash = pending.text.startsWith("/") && (now - pending.createdAtMs) > 6_000L
                    val expiredNormal = (now - pending.createdAtMs) > 45_000L
                    !(matched || expiredSlash || expiredNormal)
                }
                OutgoingMessageState.AMBIGUOUS_NEED_RECONCILE -> {
                    // Only auto-dismiss ambiguous messages when we actually observe them in remote history.
                    !matchesRemoteUserText(pending.text, recentUserTexts)
                }
            }
        }
        if (filtered.size != existing.size) {
            _outgoingMessages.update { current ->
                if (filtered.isEmpty()) current - memKey else current + (memKey to filtered)
            }
        }
    }

    private fun matchesRemoteUserText(pendingText: String, recentUserTexts: List<String>): Boolean {
        val needle = pendingText.lines().firstOrNull { it.isNotBlank() }?.take(36)?.trim().orEmpty()
        return needle.isNotEmpty() && recentUserTexts.any { it.contains(needle) }
    }
}
