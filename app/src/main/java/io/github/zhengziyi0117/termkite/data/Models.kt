package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.HerdrProbeDto
import kotlinx.serialization.Serializable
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
    val keepScreenOn: Boolean = true,
    val liveNotificationEnabled: Boolean = true,
)

data class ActiveSession(
    val sessionId: Long,
    val hostId: String,
    val label: String,
    val address: String,
    val connected: Boolean = true,
    val latencyMs: Long? = null,
    val herdr: HerdrProbeDto = HerdrProbeDto(),
    val error: String? = null,
    val isHerdrTab: Boolean = false,
)
