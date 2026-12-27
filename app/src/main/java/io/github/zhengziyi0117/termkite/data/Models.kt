package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.util.UUID

@Serializable
enum class AuthMode {
    PASSWORD,
    KEY,
}

@Serializable
data class HostProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val host: String = "",
    val port: Int = 22,
    val username: String = "root",
    val authMode: AuthMode = AuthMode.PASSWORD,
    val password: String = "",
    val keyId: String? = null,
    val privateKeyInline: String = "",
    val passphrase: String = "",
    val isTailscale: Boolean = false,
    val startupCommand: String = "",
    val jumpHostId: String? = null,
    val lastConnectedAt: Long = 0L,
) {
    val displayTitle: String
        get() = name.trim().ifEmpty { host.trim().ifEmpty { "Unnamed Host" } }

    val addressLine: String
        get() = if (port == 22) "$username@$host" else "$username@$host:$port"
}

@Serializable
data class SshKeyEntry(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val privateKeyPem: String,
    val publicKeyOpenssh: String,
    val fingerprint: String,
    val passphrase: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class TrustedHostKey(
    val hostPort: String,
    val fingerprint: String,
    val keyType: String = "",
    val trustedAt: Long = System.currentTimeMillis(),
)

@Serializable
enum class AppThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
}

@Serializable
enum class TerminalFontFamily {
    JETBRAINS_MONO,
    SYSTEM_MONO,
    CUSTOM,
}

@Serializable
enum class CursorStyle {
    BAR,
    BLOCK,
    UNDERLINE,
}

@Serializable
enum class AiPermissionMode(
    val label: String,
    val badge: String,
    val description: String,
) {
    DEFAULT("标准安全审批", "🔒 默认", "按 CLI 默认权限策略逐步确认"),
    AUTO("自动放行安全操作", "🤖 自动", "自动批准常规编辑/命令，高危操作再确认"),
    PLAN("规划模式 (Plan)", "📋 规划", "先制定方案再动手，不直接改动文件"),
    YOLO("权限全放开 (YOLO)", "⚡ 全放开", "自动附带 --dangerously-skip-permissions 等全放行参数"),
    ASK("提问模式 (Ask)", "💬 提问", "只回答问题，不改文件、不执行命令"),
}

@Serializable
data class AppPreferences(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val terminalThemeId: String = "tokyo_night",
    val terminalFontFamily: TerminalFontFamily = TerminalFontFamily.JETBRAINS_MONO,
    val customFontPath: String? = null,
    val customFontName: String? = null,
    val terminalFontSizeSp: Float = 13.5f,
    val terminalLineHeight: Float = 1.25f,
    val cursorStyle: CursorStyle = CursorStyle.BAR,
    val terminalMouseReporting: Boolean = true,
    val terminalPrimaryKeys: List<TerminalKeySpec> = TerminalShortcutDefaults.defaultPrimaryKeys,
    val keepScreenOn: Boolean = true,
    val liveNotificationEnabled: Boolean = true,
    val quickNotificationApproval: Boolean = false,
    val defaultAiAgent: String = "agy",
    val defaultAiPermissionMode: AiPermissionMode = AiPermissionMode.DEFAULT,
    val defaultAiContinueLast: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val previewUpdates: Boolean = false,
    val lastPromptedUpdateKey: String = "",
    val ignoredUpdateTag: String = "",
    val lastUpdateCheckAt: Long = 0L,
    val lastAutoUpdateAttemptAt: Long = 0L,
    /** Null keeps the original recent-connection ordering. Contains only opaque host IDs. */
    val hostOrderIds: List<String>? = null,
    /** Per-(hostId::harness) last confirmed ACP model, ordinary permission mode, and options. */
    val acpSavedConfigs: Map<String, AcpSavedConfig> = emptyMap(),
    private val savedTerminalShortcuts: TerminalShortcutLayout? = null,
) {
    @Transient
    val terminalShortcutLayout = savedTerminalShortcuts?.takeIf { it.isUsable() }
        ?: TerminalShortcutLayout.fromLegacy(terminalPrimaryKeys)

    // Older versions only understand the flat key list.
    fun withShortcutLayout(layout: TerminalShortcutLayout) =
        copy(savedTerminalShortcuts = layout, terminalPrimaryKeys = layout.pinned.keys)
}

data class ActiveSession(
    val sessionId: Long,
    val hostId: String,
    val label: String,
    val address: String,
    val verifiedFingerprint: String = "",
    val hostKeyScope: String = "",
    val connected: Boolean = true,
    val latencyMs: Long? = null,
    val ai: AiProbeDto = AiProbeDto(),
    val error: String? = null,

)
