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
    @SerialName("expected_host_key") val expectedHostKey: String? = null,
    @SerialName("trusted_fingerprint") val trustedFingerprint: String? = null,
)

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
data class HerdrProbeDto(
    val installed: Boolean = false,
    val backend: String = "",
    @SerialName("binary_path") val binaryPath: String = "",
    val version: String = "",
    val running: Boolean = false,
    val sessions: List<String> = emptyList(),
    @SerialName("attach_command") val attachCommand: String = "",
    @SerialName("socket_path") val socketPath: String = "",
)

@Serializable
data class HerdrItemDto(
    val id: String,
    val name: String = "",
    val title: String = "",
    val summary: String = "",
    val workspace: String = "Default",
    val command: String = "",
    val cwd: String = "",
    val pid: Int? = null,
    @SerialName("is_agent") val isAgent: Boolean = false,
    @SerialName("agent_kind") val agentKind: String = "",
    val status: String = "idle",
    @SerialName("status_message") val statusMessage: String = "",
    val progress: Int? = null,
    @SerialName("exit_code") val exitCode: Int? = null,
    @SerialName("created_ms") val createdMs: Long = 0L,
)

@Serializable
data class HerdrDashboardDto(
    val version: String = "",
    val running: Boolean = false,
    val workspaces: List<String> = emptyList(),
    val items: List<HerdrItemDto> = emptyList(),
    val note: String = "",
)

@Serializable
data class HerdrOutputDto(
    val id: String,
    @SerialName("plain_text") val plainText: String = "",
    val complete: Boolean = true,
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
)

@Serializable
data class ChatContextInfoDto(
    val model: String = "",
    @SerialName("session_id") val sessionId: String = "",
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
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
    @SerialName("service_tier") val serviceTier: String? = null,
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
    @SerialName("credits_summary") val creditsSummary: String = "",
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
    @SerialName("pane_id") val paneId: String = "",
    @SerialName("session_id") val sessionId: String = "",
    val cwd: String = "",
    @SerialName("tool_name") val toolName: String = "",
    val summary: String = "",
    @SerialName("input_detail") val inputDetail: String = "",
    @SerialName("created_at_ms") val createdAtMs: Long = 0L,
    @SerialName("expires_at_ms") val expiresAtMs: Long = 0L,
)

@Serializable
data class ApprovalHookHarnessStatusDto(
    val harness: String = "",
    @SerialName("display_name") val displayName: String = "",
    @SerialName("cli_detected") val cliDetected: Boolean = false,
    val installed: Boolean = false,
    @SerialName("config_path") val configPath: String = "",
    @SerialName("hook_version") val hookVersion: Int = 0,
    val note: String = "",
)

@Serializable
data class ApprovalBridgeStatusDto(
    @SerialName("script_installed") val scriptInstalled: Boolean = false,
    @SerialName("script_path") val scriptPath: String = "",
    @SerialName("script_version") val scriptVersion: Int = 0,
    @SerialName("python3_available") val python3Available: Boolean = true,
    val harnesses: List<ApprovalHookHarnessStatusDto> = emptyList(),
)

@Serializable
data class ApprovalDecisionResultDto(
    val delivered: Boolean = false,
    val status: String = "",
    val message: String = "",
)

@Serializable
data class HerdrChatSnapshotDto(
    @SerialName("target_id") val targetId: String = "",
    val source: String = "terminal_parsed",
    @SerialName("agent_kind") val agentKind: String = "",
    val status: String = "idle",
    @SerialName("status_message") val statusMessage: String = "",
    @SerialName("session_title") val sessionTitle: String = "",
    @SerialName("session_summary") val sessionSummary: String = "",
    val messages: List<ChatMessageDto> = emptyList(),
    @SerialName("raw_tail") val rawTail: String = "",
    val context: ChatContextInfoDto = ChatContextInfoDto(),
    @SerialName("pending_question") val pendingQuestion: PendingQuestionDto? = null,
    @SerialName("pending_approval") val pendingApproval: PendingApprovalDto? = null,
    val activities: List<BackgroundActivityDto> = emptyList(),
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
    val herdr: HerdrProbeDto = HerdrProbeDto(),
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
    private external fun nativeProbeHerdr(sessionId: Long): String

    @JvmStatic
    private external fun nativePing(sessionId: Long): String

    @JvmStatic
    private external fun nativeDisconnect(sessionId: Long)

    @JvmStatic
    private external fun nativeGenerateEd25519Key(comment: String): String

    @JvmStatic
    private external fun nativeHerdrDashboard(sessionId: Long): String

    @JvmStatic
    private external fun nativeHerdrReadOutput(sessionId: Long, targetId: String, lines: Int): String

    @JvmStatic
    private external fun nativeHerdrSendInput(sessionId: Long, targetId: String, text: String, submit: Boolean): String

    @JvmStatic
    private external fun nativeHerdrSendKeys(sessionId: Long, targetId: String, keysJson: String): String

    @JvmStatic
    private external fun nativeHerdrRunItem(sessionId: Long, name: String, command: String, cwd: String): String

    @JvmStatic
    private external fun nativeHerdrKillItem(sessionId: Long, targetId: String): String

    @JvmStatic
    private external fun nativeHerdrChatSnapshot(sessionId: Long, targetId: String): String

    @JvmStatic
    private external fun nativeHerdrAgentCapabilities(sessionId: Long, agentKind: String, cwd: String): String

    @JvmStatic
    private external fun nativeHerdrSetAgyOrchestrator(sessionId: Long, planner: String, executor: String): String

    @JvmStatic
    private external fun nativeHerdrGitDiff(sessionId: Long, cwd: String): String

    @JvmStatic
    private external fun nativeHerdrListHistory(sessionId: Long, agentKind: String, cwd: String): String

    @JvmStatic
    private external fun nativeHerdrHarnessQuery(
        sessionId: Long,
        agentKind: String,
        queryKind: String,
        cwd: String,
    ): String

    @JvmStatic
    private external fun nativeHerdrApprovalBridgeStatus(sessionId: Long): String

    @JvmStatic
    private external fun nativeHerdrInstallApprovalBridge(sessionId: Long, harnessesJson: String): String

    @JvmStatic
    private external fun nativeHerdrUninstallApprovalBridge(sessionId: Long, harnessesJson: String): String

    @JvmStatic
    private external fun nativeHerdrRespondApproval(
        sessionId: Long,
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

    fun probeHerdr(sessionId: Long): Result<HerdrProbeDto> =
        decodeResult(nativeProbeHerdr(sessionId), "Herdr probe failed")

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

    // --- Native Herdr Data Capture & Control ---

    fun herdrDashboard(sessionId: Long): Result<HerdrDashboardDto> =
        decodeResult(nativeHerdrDashboard(sessionId), "Failed to capture Herdr data")

    fun herdrReadOutput(sessionId: Long, targetId: String, lines: Int = 250): Result<HerdrOutputDto> =
        decodeResult(nativeHerdrReadOutput(sessionId, targetId, lines), "Failed to read Herdr output")

    fun herdrSendInput(sessionId: Long, targetId: String, text: String, submit: Boolean = true): Result<Unit> =
        decodeResult<Boolean>(nativeHerdrSendInput(sessionId, targetId, text, submit), "Failed to send input").map { }

    fun herdrSendKeys(sessionId: Long, targetId: String, keys: List<String>): Result<Unit> =
        decodeResult<Boolean>(nativeHerdrSendKeys(sessionId, targetId, json.encodeToString(keys)), "Failed to send keys").map { }

    fun herdrRunItem(sessionId: Long, name: String, command: String, cwd: String): Result<String> =
        decodeResult(nativeHerdrRunItem(sessionId, name, command, cwd), "Failed to start Herdr item")

    fun herdrKillItem(sessionId: Long, targetId: String): Result<Unit> =
        decodeResult<Boolean>(nativeHerdrKillItem(sessionId, targetId), "Failed to stop Herdr item").map { }

    fun herdrChatSnapshot(sessionId: Long, targetId: String): Result<HerdrChatSnapshotDto> =
        decodeResult(nativeHerdrChatSnapshot(sessionId, targetId), "Failed to fetch AI chat transcript")

    fun herdrAgentCapabilities(sessionId: Long, agentKind: String, cwd: String): Result<AgentCapabilitiesDto> =
        decodeResult(nativeHerdrAgentCapabilities(sessionId, agentKind, cwd), "Failed to discover remote agent capabilities")

    fun herdrSetAgyOrchestrator(sessionId: Long, planner: String, executor: String): Result<OrchestratorConfigDto> =
        decodeResult(nativeHerdrSetAgyOrchestrator(sessionId, planner, executor), "Failed to save Agy orchestrator settings")

    fun herdrGitDiff(sessionId: Long, cwd: String): Result<GitDiffSnapshotDto> =
        decodeResult(nativeHerdrGitDiff(sessionId, cwd), "Failed to read remote Git diff")

    fun herdrListHistory(sessionId: Long, agentKind: String, cwd: String): Result<List<HistorySessionDto>> =
        decodeResult(nativeHerdrListHistory(sessionId, agentKind, cwd), "Failed to list history sessions")

    fun herdrHarnessQuery(
        sessionId: Long,
        agentKind: String,
        queryKind: String,
        cwd: String,
    ): Result<HarnessQueryResultDto> =
        decodeResult(nativeHerdrHarnessQuery(sessionId, agentKind, queryKind, cwd), "Failed to run harness query")

    fun herdrApprovalBridgeStatus(sessionId: Long): Result<ApprovalBridgeStatusDto> =
        decodeResult(nativeHerdrApprovalBridgeStatus(sessionId), "Failed to inspect approval bridge status")

    fun herdrInstallApprovalBridge(sessionId: Long, harnesses: List<String>): Result<ApprovalBridgeStatusDto> =
        decodeResult(
            nativeHerdrInstallApprovalBridge(sessionId, json.encodeToString(harnesses)),
            "Failed to install approval bridge",
        )

    fun herdrUninstallApprovalBridge(sessionId: Long, harnesses: List<String>): Result<ApprovalBridgeStatusDto> =
        decodeResult(
            nativeHerdrUninstallApprovalBridge(sessionId, json.encodeToString(harnesses)),
            "Failed to uninstall approval bridge",
        )

    fun herdrRespondApproval(
        sessionId: Long,
        requestId: String,
        decision: String,
        message: String = "",
    ): Result<ApprovalDecisionResultDto> =
        decodeResult(
            nativeHerdrRespondApproval(sessionId, requestId, decision, message),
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

    fun sftpUploadFile(sessionId: Long, localPath: String, remotePath: String): Result<Long> =
        decodeResult(nativeSftpUploadFile(sessionId, localPath, remotePath), "Failed to upload file")

    fun sftpMkdir(sessionId: Long, path: String): Result<Unit> =
        decodeResult<Boolean>(nativeSftpMkdir(sessionId, path), "Failed to create folder").map { }

    fun sftpRename(sessionId: Long, oldPath: String, newPath: String): Result<Unit> =
        decodeResult<Boolean>(nativeSftpRename(sessionId, oldPath, newPath), "Failed to rename item").map { }

    fun sftpDelete(sessionId: Long, path: String, isDir: Boolean): Result<Unit> =
        decodeResult<Boolean>(nativeSftpDelete(sessionId, path, isDir), "Failed to delete item").map { }
}
