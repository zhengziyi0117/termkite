package io.github.zhengziyi0117.termkite.nativecore

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ConnectRequestDto(
    val host: String,
    val port: Int,
    val username: String,
    @SerialName("auth_mode") val authMode: String,
    val password: String = "",
    @SerialName("private_key") val privateKey: String = "",
    val passphrase: String = "",
    val rows: Int = 32,
    val cols: Int = 80,
    @SerialName("initial_command") val initialCommand: String? = null,
    @SerialName("account_terminal") val accountTerminal: List<String>? = null,
    val jump: JumpBindingDto? = null,
    @SerialName("expected_host_key") val expectedHostKey: String? = null,
    @SerialName("trusted_fingerprint") val trustedFingerprint: String? = null,
)

@Serializable
data class JumpBindingDto(@SerialName("session_id") val sessionId: Long, val fingerprint: String)
@Serializable
data class LoopbackForwardDto(val id: Long, val direction: String, @SerialName("listen_port") val listenPort: Int, @SerialName("destination_port") val destinationPort: Int)

@Serializable
data class HostKeyVerifyPayloadDto(
    val status: String = "unknown", // "unknown" | "mismatch"
    val host: String = "",
    val port: Int = 22,
    @SerialName("key_type") val keyType: String = "",
    val fingerprint: String = "",
    @SerialName("expected_fingerprint") val expectedFingerprint: String? = null,
)

@Serializable
data class AiLaunchRequest(
    val harness: String,
    val cwd: String,
    @SerialName("permission_mode") val permissionMode: String,
    @SerialName("resume_session_id") val resumeSessionId: String,
    @SerialName("continue_last") val continueLast: Boolean,
    val model: String = "",
    @SerialName("session_options") val sessionOptions: Map<String, String> = emptyMap(),
)

@Serializable
data class AiHandoffRequest(
    @SerialName("target_id") val targetId: String,
    @SerialName("target_session_id") val targetSessionId: String,
    @SerialName("target_agent") val targetAgent: String,
    @SerialName("target_cwd") val targetCwd: String,
    @SerialName("source_id") val sourceId: String,
    @SerialName("source_session_id") val sourceSessionId: String,
    @SerialName("source_agent") val sourceAgent: String,
    @SerialName("source_cwd") val sourceCwd: String,
    @SerialName("message_id") val messageId: String,
    @SerialName("quote") val quote: String,
    @SerialName("text") val text: String,
    @SerialName("client_msg_id") val clientMsgId: String,
)

@Serializable
data class AiConsultRequest(
    @SerialName("target_id") val targetId: String,
    @SerialName("target_session_id") val targetSessionId: String,
    @SerialName("target_agent") val targetAgent: String,
    @SerialName("target_cwd") val targetCwd: String,
    @SerialName("peer_id") val peerId: String,
    @SerialName("peer_session_id") val peerSessionId: String,
    @SerialName("peer_agent") val peerAgent: String,
    @SerialName("peer_cwd") val peerCwd: String,
    @SerialName("role") val role: String,
    @SerialName("text") val text: String,
    @SerialName("client_msg_id") val clientMsgId: String,
)

@Serializable
data class AiProbeDto(
    @SerialName("host_platform") val hostPlatform: String = "",
    @SerialName("installed_harnesses") val installedHarnesses: List<String> = emptyList(),
    @SerialName("probe_error") val probeError: String = "",
    val installed: Boolean = false,
    @SerialName("acp_providers") val acpProviders: List<String> = emptyList(),
    @SerialName("acp_config_error") val acpConfigError: Boolean = false,
)

@Serializable
data class AiItemDto(
    val id: String,
    val name: String = "",
    val title: String = "",
    val summary: String = "",
    val workspace: String = "Default",
    val cwd: String = "",
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("running_activities") val runningActivities: Int = 0,
    @SerialName("total_activities") val totalActivities: Int = 0,
    val pid: Int? = null,
    @SerialName("is_agent") val isAgent: Boolean = false,
    @SerialName("agent_kind") val agentKind: String = "",
    val status: String = "idle",
    @SerialName("status_message") val statusMessage: String = "",
    val progress: Int? = null,
    @SerialName("exit_code") val exitCode: Int? = null,
    @SerialName("created_ms") val createdMs: Long = 0L,
    val sleeping: Boolean = false,
)

@Serializable
data class AiDashboardDto(
    val version: String = "",
    val running: Boolean = false,
    val workspaces: List<String> = emptyList(),
    val items: List<AiItemDto> = emptyList(),
    val note: String = "",
)

@Serializable
data class ChatToolCallDto(
    val name: String = "",
    val summary: String = "",
    @SerialName("input_detail") val inputDetail: String = "",
    @SerialName("output_detail") val outputDetail: String = "",
    val status: String = "",
)

@Serializable
data class ChatMessageDto(
    val id: String = "",
    val role: String = "assistant",
    val text: String = "",
    val thinking: String = "",
    val tools: List<ChatToolCallDto> = emptyList(),
    @SerialName("input_tokens") val inputTokens: Long = 0L,
    @SerialName("cache_read_tokens") val cacheReadTokens: Long = 0L,
    @SerialName("output_tokens") val outputTokens: Long = 0L,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("tokens_per_second") val tokensPerSecond: Double = 0.0,
    @SerialName("text_truncated") val textTruncated: Boolean = false,
    @SerialName("thinking_truncated") val thinkingTruncated: Boolean = false,
    @SerialName("tools_truncated") val toolsTruncated: Boolean = false,
    @SerialName("handoff_blocked") val handoffBlocked: Boolean = false,
) {
    val hasTruncatedContent: Boolean get() = textTruncated || thinkingTruncated || toolsTruncated
}

@Serializable
data class ChatContextInfoDto(
    @SerialName("supported_controls") val supportedControls: List<String> = emptyList(),
    val model: String = "",
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("agent_version") val agentVersion: String = "",
    val cwd: String = "",
    @SerialName("context_tokens") val contextTokens: Long = 0L,
    @SerialName("context_window") val contextWindow: Long = 0L,
    @SerialName("context_percent") val contextPercent: Int = -1,
    @SerialName("output_tokens") val outputTokens: Long = 0L,
    @SerialName("total_input_tokens") val totalInputTokens: Long = 0L,
    @SerialName("cache_read_tokens") val cacheReadTokens: Long = 0L,
    @SerialName("avg_tokens_per_second") val avgTokensPerSecond: Double = 0.0,
    @SerialName("last_tokens_per_second") val lastTokensPerSecond: Double = 0.0,
    @SerialName("total_cost_usd") val totalCostUsd: Double = 0.0,
    @SerialName("turn_count") val turnCount: Int = 0,
    @SerialName("permission_mode") val permissionMode: String = "",
    @SerialName("available_models") val availableModels: List<String> = emptyList(),
    @SerialName("model_label") val modelLabel: String = "",
    @SerialName("fast_mode") val fastMode: Boolean = false,
    @SerialName("model_choices") val modelChoices: List<ModelChoiceDto> = emptyList(),
    @SerialName("session_options") val sessionOptions: List<SessionOptionDto> = emptyList(),
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
    @SerialName("service_tier") val serviceTier: String? = null,
)

@Serializable
data class ModelChoiceDto(
    val id: String = "",
    val label: String = "",
)

@Serializable
data class SessionChoiceDto(
    val value: String = "",
    val name: String = "",
)

@Serializable
data class SessionOptionDto(
    val id: String = "",
    val name: String = "",
    val category: String = "",
    @SerialName("current_value") val currentValue: String = "",
    val choices: List<SessionChoiceDto> = emptyList(),
)

@Serializable
data class QuestionOptionDto(
    val label: String = "",
    val description: String = "",
    val recommended: Boolean = false,
)

@Serializable
data class QuestionItemDto(
    val id: String = "",
    val header: String = "",
    val question: String = "",
    val options: List<QuestionOptionDto> = emptyList(),
    @SerialName("multi_select") val multiSelect: Boolean = false,
    @SerialName("allow_other") val allowOther: Boolean = false,
    @SerialName("is_secret") val isSecret: Boolean = false,
)

@Serializable
data class PendingQuestionDto(
    @SerialName("request_id") val requestId: String = "",
    val harness: String = "",
    val title: String = "",
    val questions: List<QuestionItemDto> = emptyList(),
)

@Serializable
data class DiscoveredModelDto(
    val id: String = "",
    val label: String = "",
    val source: String = "",
)

@Serializable
data class DiscoveredCommandDto(
    val command: String = "",
    val title: String = "",
    val description: String = "",
    val source: String = "",
    val immediate: Boolean = false,
)

@Serializable
data class QuotaBucketDto(
    val group: String = "",
    val window: String = "",
    @SerialName("remaining_percent") val remainingPercent: Int = -1,
    @SerialName("reset_at") val resetAt: String = "",
)

@Serializable
data class OrchestratorConfigDto(
    val planner: String = "",
    val executor: String = "",
    @SerialName("supports_role_config") val supportsRoleConfig: Boolean = false,
)

@Serializable
data class AgentCapabilitiesDto(
    @SerialName("agent_kind") val agentKind: String = "",
    @SerialName("default_model") val defaultModel: String = "",
    @SerialName("default_permission_mode") val defaultPermissionMode: String = "",
    @SerialName("default_effort") val defaultEffort: String = "",
    @SerialName("fast_mode") val fastMode: Boolean = false,
    @SerialName("cli_version") val cliVersion: String = "",
    val orchestrator: OrchestratorConfigDto = OrchestratorConfigDto(),
    val models: List<DiscoveredModelDto> = emptyList(),
    val commands: List<DiscoveredCommandDto> = emptyList(),
    val quotas: List<QuotaBucketDto> = emptyList(),
)

@Serializable
data class GitDiffFileDto(
    val path: String = "",
    val status: String = "M",
    val additions: Int = 0,
    val deletions: Int = 0,
    val diff: String = "",
)

@Serializable
data class GitDiffSnapshotDto(
    val branch: String = "",
    @SerialName("is_repo") val isRepo: Boolean = false,
    val clean: Boolean = true,
    val summary: String = "",
    val files: List<GitDiffFileDto> = emptyList(),
)

@Serializable
data class HistorySessionDto(
    val id: String = "",
    val title: String = "",
    val cwd: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("step_count") val stepCount: Int = 0,
    val status: String = "",
)

@Serializable
data class HarnessQueryResultDto(
    val kind: String = "",
    val title: String = "",
    val subtitle: String = "",
    val content: String = "",
    @SerialName("is_code") val isCode: Boolean = false,
    val language: String = "",
)

@Serializable
data class BackgroundActivityDto(
    val id: String = "",
    val kind: String = "task", // "subagent" | "task" | "swarm" | "schedule" | "workflow"
    val title: String = "",
    val status: String = "running", // "running" | "done" | "error" | "killed"
    val subtitle: String = "",
    @SerialName("log_path") val logPath: String = "",
    @SerialName("output_preview") val outputPreview: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class PendingApprovalDto(
    @SerialName("request_id") val requestId: String = "",
    val harness: String = "",
    @SerialName("target_id") val targetId: String = "",
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("agent_version") val agentVersion: String = "",
    val cwd: String = "",
    @SerialName("tool_name") val toolName: String = "",
    val summary: String = "",
    @SerialName("input_detail") val inputDetail: String = "",
    @SerialName("created_at_ms") val createdAtMs: Long = 0L,
    @SerialName("expires_at_ms") val expiresAtMs: Long = 0L,
)

@Serializable
data class ApprovalDecisionResultDto(
    val delivered: Boolean = false,
    val status: String = "",
    val message: String = "",
)

@Serializable
data class QueuedPromptDto(
    val id: String = "",
    val text: String = "",
    @SerialName("created_ms") val createdMs: Long = 0L,
)

@Serializable
data class CancelQueuedPromptResultDto(
    val removed: Boolean = false,
    val text: String = "",
)

@Serializable
data class ReloadSessionResultDto(
    val reloaded: Boolean = false,
    @SerialName("session_id") val sessionId: String = "",
)

@Serializable
data class AiConsultDto(
    val id: String,
    @SerialName("peer_id") val peerId: String,
    val status: String,
)

@Serializable
data class AiChatSnapshotDto(
    @SerialName("target_id") val targetId: String = "",
    @SerialName("cache_revision") val cacheRevision: Long = 0L,
    val source: String = "new_session",
    @SerialName("agent_kind") val agentKind: String = "",
    val status: String = "idle",
    @SerialName("status_message") val statusMessage: String = "",
    @SerialName("session_title") val sessionTitle: String = "",
    @SerialName("session_summary") val sessionSummary: String = "",
    val messages: List<ChatMessageDto> = emptyList(),
    val context: ChatContextInfoDto = ChatContextInfoDto(),
    @SerialName("pending_question") val pendingQuestion: PendingQuestionDto? = null,
    @SerialName("pending_approval") val pendingApproval: PendingApprovalDto? = null,
    val activities: List<BackgroundActivityDto> = emptyList(),
    @SerialName("queued_prompts") val queuedPrompts: List<QueuedPromptDto> = emptyList(),
    @SerialName("omitted_messages") val omittedMessages: ULong = 0uL,
    val sleeping: Boolean = false,
    @SerialName("can_consult") val canConsult: Boolean = false,
    val consult: AiConsultDto? = null,
)

@Serializable
data class SftpEntryDto(
    val name: String,
    val path: String,
    @SerialName("is_dir") val isDir: Boolean = false,
    @SerialName("is_symlink") val isSymlink: Boolean = false,
    val size: Long = 0L,
    val permissions: String = "",
    @SerialName("modified_sec") val modifiedSec: Long = 0L,
)

@Serializable
data class SftpDirListingDto(
    val path: String,
    val entries: List<SftpEntryDto> = emptyList(),
)

@Serializable
data class SftpFileContentDto(
    val path: String,
    val content: String = "",
    val size: Long = 0L,
    val truncated: Boolean = false,
    @SerialName("is_binary") val isBinary: Boolean = false,
    @SerialName("modified_sec") val modifiedSec: Long = 0L,
    @SerialName("is_symlink") val isSymlink: Boolean = false,
    @SerialName("is_lossy_utf8") val isLossyUtf8: Boolean = false,
    @SerialName("detected_kind") val detectedKind: String = "",
    @SerialName("mime_type") val mimeType: String = "",
)

@Serializable
data class SftpPreviewFileDto(
    val path: String = "",
    @SerialName("local_path") val localPath: String = "",
    val size: Long = 0L,
    @SerialName("modified_sec") val modifiedSec: Long = 0L,
    val kind: String = "",
    @SerialName("mime_type") val mimeType: String = "",
)

@Serializable
data class SftpWriteResultDto(
    val path: String = "",
    val size: Long = 0L,
    @SerialName("modified_sec") val modifiedSec: Long = 0L,
)

@Serializable
data class ConnectResponseDto(
    @SerialName("session_id") val sessionId: Long,
    @SerialName("latency_ms") val latencyMs: Long,
    val ai: AiProbeDto = AiProbeDto(),
    @SerialName("host_key_fingerprint") val hostKeyFingerprint: String = "",
    @SerialName("host_key_type") val hostKeyType: String = "",
)

@Serializable
data class SessionStatusDto(
    @SerialName("session_id") val sessionId: Long,
    val state: String,
    @SerialName("latency_ms") val latencyMs: Long? = null,
    val error: String? = null,
)

@Serializable
data class GeneratedKeypairDto(
    @SerialName("private_key_pem") val privateKeyPem: String,
    @SerialName("public_key_openssh") val publicKeyOpenssh: String,
    val fingerprint: String,
)

@Serializable
private data class ApiEnvelope<T>(
    val ok: Boolean,
    val data: T? = null,
    val error: String? = null,
)

@Serializable
data class TailPeerDto(val name:String, val address:String, val online:Boolean)
@Serializable
data class TailPeersDto(val peers:List<TailPeerDto>)

object RustBridge {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        System.loadLibrary("termkite_core")
    }

    @JvmStatic
    private external fun nativeConnect(requestJson: String): String

    @JvmStatic
    private external fun nativeSendInput(sessionId: Long, data: ByteArray)

    @JvmStatic
    private external fun nativeResize(sessionId: Long, rows: Int, cols: Int)

    @JvmStatic
    private external fun nativeDrainOutput(sessionId: Long, maxBytes: Int): ByteArray?

    @JvmStatic
    private external fun nativeGetStatus(sessionId: Long): String

    @JvmStatic
    private external fun nativeProbeAi(sessionId: Long): String

    @JvmStatic
    private external fun nativePing(sessionId: Long): String

    @JvmStatic private external fun nativeStartRemoteForward(sessionId: Long, listen: Int, destination: Int): String
    @JvmStatic private external fun nativeStartLocalForward(sessionId: Long, listen: Int, destination: Int): String
    @JvmStatic private external fun nativeStopLocalForward(sessionId: Long, forward: Long): String
    @JvmStatic private external fun nativeListLocalForwards(sessionId: Long): String
    fun startRemoteForward(id: Long, listen: Int, dest: Int) =
        decodeResult<LoopbackForwardDto>(nativeStartRemoteForward(id, listen, dest), "Could not start remote forwarding")
    fun startLocalForward(id: Long, listen: Int, dest: Int) =
        decodeResult<LoopbackForwardDto>(nativeStartLocalForward(id, listen, dest), "Could not start forwarding")
    fun stopLocalForward(id: Long, forward: Long) =
        decodeResult<Boolean>(nativeStopLocalForward(id, forward), "Could not stop forwarding")
    fun listLocalForwards(id: Long) =
        decodeResult<List<LoopbackForwardDto>>(nativeListLocalForwards(id), "Could not list forwarding")

    @JvmStatic
    private external fun nativeDisconnect(sessionId: Long)

    @JvmStatic
    private external fun nativeGenerateEd25519Key(comment: String): String

    @JvmStatic
    private external fun nativeAiDashboard(sessionId: Long): String

    @JvmStatic
    private external fun nativeAiSendInput(sessionId: Long, targetId: String, text: String, images: String): String

    @JvmStatic
    private external fun nativeAiSendHandoff(sessionId: Long, request: String): String

    @JvmStatic
    private external fun nativeAiSendConsult(sessionId: Long, request: String): String

    @JvmStatic
    private external fun nativeAiCancelTurn(sessionId: Long, targetId: String): String

    @JvmStatic
    private external fun nativeAiCancelQueuedPrompt(sessionId: Long, targetId: String, queuedId: String): String

    @JvmStatic
    private external fun nativeAiReloadSession(
        sessionId: Long,
        targetId: String,
        model: String,
        permissionMode: String,
    ): String

    @JvmStatic
    private external fun nativeCreateAiSession(sessionId: Long, request: String): String

    @JvmStatic
    private external fun nativeAiKillItem(sessionId: Long, targetId: String): String

    @JvmStatic
    private external fun nativeLiveApprovalReview(sessionId: Long, targetId: String): String
    private external fun nativeAiChatSnapshot(sessionId: Long, targetId: String): String

    @JvmStatic
    private external fun nativePeekAiChatSnapshot(sessionId: Long, targetId: String, afterRevision: Long): String?

    @JvmStatic
    private external fun nativeAiAgentCapabilities(sessionId: Long, agentKind: String, cwd: String): String

    @JvmStatic
    private external fun nativeAiSetAgyOrchestrator(sessionId: Long, planner: String, executor: String): String

    @JvmStatic
    private external fun nativeAiGitDiff(sessionId: Long, cwd: String): String

    @JvmStatic
    private external fun nativeAiListHistory(sessionId: Long, agentKind: String, cwd: String): String

    @JvmStatic
    private external fun nativeAiHarnessQuery(
        sessionId: Long,
        agentKind: String,
        queryKind: String,
        cwd: String,
    ): String

    @JvmStatic
    private external fun nativeAiRespondApproval(
        sessionId: Long,
        targetId: String,
        requestId: String,
        decision: String,
        message: String,
    ): String

    @JvmStatic
    private external fun nativeSftpListDir(sessionId: Long, path: String): String

    @JvmStatic
    private external fun nativeSftpReadText(sessionId: Long, path: String, maxBytes: Int): String

    @JvmStatic
    private external fun nativeSftpWriteText(
        sessionId: Long,
        path: String,
        content: String,
        expectedMtime: Long,
        expectedSize: Long,
    ): String

    @JvmStatic
    private external fun nativeSftpDownloadFile(sessionId: Long, remotePath: String, localPath: String): String

    @JvmStatic
    private external fun nativeSftpDownloadPreview(
        sessionId: Long,
        remotePath: String,
        localPath: String,
        maxBytes: Long,
    ): String

    @JvmStatic
    private external fun nativeSftpUploadFile(sessionId: Long, localPath: String, remotePath: String): String

    @JvmStatic
    private external fun nativeSftpMkdir(sessionId: Long, path: String): String

    @JvmStatic
    private external fun nativeSftpRename(sessionId: Long, oldPath: String, newPath: String): String

    @JvmStatic
    private external fun nativeSftpDelete(sessionId: Long, path: String, isDir: Boolean): String

    private inline fun <reified T> decodeResult(raw: String, fallbackError: String): Result<T> = runCatching {
        val envelope = json.decodeFromString<ApiEnvelope<T>>(raw)
        if (envelope.ok && envelope.data != null) {
            envelope.data
        } else {
            error(envelope.error ?: fallbackError)
        }
    }

    fun connect(request: ConnectRequestDto): Result<ConnectResponseDto> =
        decodeResult(nativeConnect(json.encodeToString(request)), "Connection failed")

    fun sendInput(sessionId: Long, data: ByteArray) {
        if (data.isNotEmpty()) nativeSendInput(sessionId, data)
    }

    fun sendText(sessionId: Long, text: String) {
        sendInput(sessionId, text.toByteArray(Charsets.UTF_8))
    }

    fun resize(sessionId: Long, rows: Int, cols: Int) {
        nativeResize(sessionId, rows, cols)
    }

    fun drainOutput(sessionId: Long, maxBytes: Int = 65536): ByteArray? =
        nativeDrainOutput(sessionId, maxBytes)

    fun getStatus(sessionId: Long): SessionStatusDto? = runCatching {
        val raw = nativeGetStatus(sessionId)
        val envelope = json.decodeFromString<ApiEnvelope<SessionStatusDto>>(raw)
        if (envelope.ok) envelope.data else null
    }.getOrNull()

    @JvmStatic
    private external fun nativeAiAccounts(sessionId: Long, request: String): String

    internal fun aiAccounts(sessionId: Long, request: String): Result<AiAccountsDto> =
        decodeResult(nativeAiAccounts(sessionId, request), "AI account status unavailable")

    @JvmStatic
    private external fun nativeTailscalePeers(sessionId: Long): String
    fun discoverTailscalePeers(sessionId: Long): Result<TailPeersDto> =
        decodeResult(nativeTailscalePeers(sessionId), "Tailscale discovery unavailable")

    fun probeAi(sessionId: Long): Result<AiProbeDto> =
        decodeResult(nativeProbeAi(sessionId), "Ai probe failed")

    fun ping(sessionId: Long): Long? = runCatching {
        val raw = nativePing(sessionId)
        val envelope = json.decodeFromString<ApiEnvelope<Long>>(raw)
        if (envelope.ok) envelope.data else null
    }.getOrNull()

    fun disconnect(sessionId: Long) {
        nativeDisconnect(sessionId)
    }

    fun generateEd25519Key(comment: String): Result<GeneratedKeypairDto> =
        decodeResult(nativeGenerateEd25519Key(comment), "Key generation failed")

    // --- Native Ai Data Capture & Control ---

    fun aiDashboard(sessionId: Long): Result<AiDashboardDto> =
        decodeResult(nativeAiDashboard(sessionId), "Failed to capture Ai data")

    fun aiSendInput(sessionId: Long, targetId: String, text: String, images: List<String> = emptyList()): Result<Unit> =
        decodeResult<Boolean>(nativeAiSendInput(sessionId, targetId, text, json.encodeToString(images)), "Failed to send input").map { }

    fun aiSendHandoff(sessionId: Long, request: AiHandoffRequest): Result<Unit> =
        decodeResult<Boolean>(nativeAiSendHandoff(sessionId, json.encodeToString(request)), "Failed to send handoff")
            .mapCatching { check(it) { "Handoff was not confirmed" } }

    fun aiSendConsult(sessionId: Long, request: AiConsultRequest): Result<Unit> =
        decodeResult<Boolean>(nativeAiSendConsult(sessionId, json.encodeToString(request)), "Failed to send consultation")
            .mapCatching { check(it) { "Consultation was not confirmed" } }

    fun aiCancelTurn(sessionId: Long, targetId: String): Result<Unit> =
        decodeResult<Boolean>(nativeAiCancelTurn(sessionId, targetId), "Failed to cancel turn").map { }

    fun aiCancelQueuedPrompt(sessionId: Long, targetId: String, queuedId: String): Result<CancelQueuedPromptResultDto> =
        decodeResult(nativeAiCancelQueuedPrompt(sessionId, targetId, queuedId), "Failed to cancel queued message")

    fun aiReloadSession(
        sessionId: Long,
        targetId: String,
        model: String = "",
        permissionMode: String = "",
    ): Result<ReloadSessionResultDto> =
        decodeResult(nativeAiReloadSession(sessionId, targetId, model, permissionMode), "Failed to reload AI session")

    fun createAiSession(sessionId: Long, request: AiLaunchRequest): Result<AiItemDto> =
        decodeResult(nativeCreateAiSession(sessionId, json.encodeToString(request)), "Failed to start AI session")

    fun aiKillItem(sessionId: Long, targetId: String): Result<Unit> =
        decodeResult<Boolean>(nativeAiKillItem(sessionId, targetId), "Failed to stop Ai item").map { }

    internal fun liveApprovalReview(sessionId: Long, targetId: String): Result<AiChatSnapshotDto> =
        decodeResult(nativeLiveApprovalReview(sessionId, targetId), "Cannot verify current approval")

    fun aiChatSnapshot(sessionId: Long, targetId: String): Result<AiChatSnapshotDto> =
        decodeResult(nativeAiChatSnapshot(sessionId, targetId), "Failed to fetch AI chat transcript")

    fun peekAiChatSnapshot(sessionId: Long, targetId: String, afterRevision: Long): AiChatSnapshotDto? =
        nativePeekAiChatSnapshot(sessionId, targetId, afterRevision)?.let { raw ->
            decodeResult<AiChatSnapshotDto>(raw, "Failed to read cached AI chat transcript").getOrNull()
        }

    fun aiAgentCapabilities(sessionId: Long, agentKind: String, cwd: String): Result<AgentCapabilitiesDto> =
        decodeResult(nativeAiAgentCapabilities(sessionId, agentKind, cwd), "Failed to discover remote agent capabilities")

    fun aiSetAgyOrchestrator(sessionId: Long, planner: String, executor: String): Result<OrchestratorConfigDto> =
        decodeResult(nativeAiSetAgyOrchestrator(sessionId, planner, executor), "Failed to save Agy orchestrator settings")

    fun aiGitDiff(sessionId: Long, cwd: String): Result<GitDiffSnapshotDto> =
        decodeResult(nativeAiGitDiff(sessionId, cwd), "Failed to read remote Git diff")

    fun aiListHistory(sessionId: Long, agentKind: String, cwd: String): Result<List<HistorySessionDto>> =
        decodeResult(nativeAiListHistory(sessionId, agentKind, cwd), "Failed to list history sessions")

    fun aiHarnessQuery(
        sessionId: Long,
        agentKind: String,
        queryKind: String,
        cwd: String,
    ): Result<HarnessQueryResultDto> =
        decodeResult(nativeAiHarnessQuery(sessionId, agentKind, queryKind, cwd), "Failed to run harness query")

    fun aiRespondApproval(
        sessionId: Long,
        targetId: String,
        requestId: String,
        decision: String,
        message: String = "",
    ): Result<ApprovalDecisionResultDto> =
        decodeResult(
            nativeAiRespondApproval(sessionId, targetId, requestId, decision, message),
            "Failed to send approval decision",
        )

    // --- Native SFTP Operations ---

    fun sftpListDir(sessionId: Long, path: String): Result<SftpDirListingDto> =
        decodeResult(nativeSftpListDir(sessionId, path), "Failed to list directory")

    fun sftpReadText(sessionId: Long, path: String, maxBytes: Int = 512 * 1024): Result<SftpFileContentDto> =
        decodeResult(nativeSftpReadText(sessionId, path, maxBytes), "Failed to read remote file")

    const val HOST_KEY_VERIFY_PREFIX = "HOST_KEY_VERIFY:"
    const val SEND_AMBIGUOUS_PREFIX = "SEND_AMBIGUOUS:"

    fun parseHostKeyVerifyError(message: String?): HostKeyVerifyPayloadDto? {
        if (message == null || !message.startsWith(HOST_KEY_VERIFY_PREFIX)) return null
        val payload = message.removePrefix(HOST_KEY_VERIFY_PREFIX)
        return runCatching { json.decodeFromString<HostKeyVerifyPayloadDto>(payload) }.getOrNull()
    }

    fun sftpWriteText(
        sessionId: Long,
        path: String,
        content: String,
        expectedMtime: Long = -1L,
        expectedSize: Long = -1L,
    ): Result<SftpWriteResultDto> =
        decodeResult(
            nativeSftpWriteText(sessionId, path, content, expectedMtime, expectedSize),
            "Failed to save remote file",
        )

    fun sftpDownloadFile(sessionId: Long, remotePath: String, localPath: String): Result<Long> =
        decodeResult(nativeSftpDownloadFile(sessionId, remotePath, localPath), "Failed to download file")

    fun sftpDownloadPreview(
        sessionId: Long,
        remotePath: String,
        localPath: String,
        maxBytes: Long,
    ): Result<SftpPreviewFileDto> =
        decodeResult(
            nativeSftpDownloadPreview(sessionId, remotePath, localPath, maxBytes),
            "Failed to download preview file",
        )

    fun sftpUploadFile(sessionId: Long, localPath: String, remotePath: String): Result<Long> =
        decodeResult(nativeSftpUploadFile(sessionId, localPath, remotePath), "Failed to upload file")

    fun sftpMkdir(sessionId: Long, path: String): Result<Unit> =
        decodeResult<Boolean>(nativeSftpMkdir(sessionId, path), "Failed to create folder").map { }

    fun sftpRename(sessionId: Long, oldPath: String, newPath: String): Result<Unit> =
        decodeResult<Boolean>(nativeSftpRename(sessionId, oldPath, newPath), "Failed to rename item").map { }

    fun sftpDelete(sessionId: Long, path: String, isDir: Boolean): Result<Unit> =
        decodeResult<Boolean>(nativeSftpDelete(sessionId, path, isDir), "Failed to delete item").map { }
}
