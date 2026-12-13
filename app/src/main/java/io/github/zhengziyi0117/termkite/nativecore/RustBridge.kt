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
)

@Serializable
data class HerdrProbeDto(
    val installed: Boolean = false,
    val backend: String = "none",
    @SerialName("binary_path") val binaryPath: String = "",
    val version: String = "",
    val running: Boolean = false,
    val sessions: List<String> = emptyList(),
    @SerialName("attach_command") val attachCommand: String = "",
)

@Serializable
data class ConnectResponseDto(
    @SerialName("session_id") val sessionId: Long,
    @SerialName("latency_ms") val latencyMs: Long,
    val herdr: HerdrProbeDto = HerdrProbeDto(),
)

@Serializable
data class SessionStatusDto(
    @SerialName("session_id") val sessionId: Long,
    val state: String,
    @SerialName("latency_ms") val latencyMs: Long? = null,
    val error: String? = null,
)

@Serializable
data class TerminalSpanDto(
    val col: Int,
    val text: String,
    val fg: Long,
    val bg: Long,
    val flags: Int,
)

@Serializable
data class TerminalSnapshotDto(
    val generation: Long,
    val rows: Int,
    val cols: Int,
    @SerialName("cursor_row") val cursorRow: Int,
    @SerialName("cursor_col") val cursorCol: Int,
    @SerialName("cursor_visible") val cursorVisible: Boolean,
    @SerialName("alternate_screen") val alternateScreen: Boolean,
    @SerialName("scrollback_offset") val scrollbackOffset: Int,
    val title: String,
    val lines: List<List<TerminalSpanDto>>,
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
    private external fun nativeSetScrollback(sessionId: Long, offset: Int)

    @JvmStatic
    private external fun nativePollSnapshot(sessionId: Long, lastGeneration: Long): String?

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

    fun connect(request: ConnectRequestDto): Result<ConnectResponseDto> = runCatching {
        val raw = nativeConnect(json.encodeToString(request))
        val envelope = json.decodeFromString<ApiEnvelope<ConnectResponseDto>>(raw)
        if (envelope.ok && envelope.data != null) {
            envelope.data
        } else {
            error(envelope.error ?: "Connection failed")
        }
    }

    fun sendInput(sessionId: Long, data: ByteArray) {
        if (data.isNotEmpty()) nativeSendInput(sessionId, data)
    }

    fun sendText(sessionId: Long, text: String) {
        sendInput(sessionId, text.toByteArray(Charsets.UTF_8))
    }

    fun resize(sessionId: Long, rows: Int, cols: Int) {
        nativeResize(sessionId, rows, cols)
    }

    fun setScrollback(sessionId: Long, offset: Int) {
        nativeSetScrollback(sessionId, offset)
    }

    fun pollSnapshot(sessionId: Long, lastGeneration: Long): TerminalSnapshotDto? {
        val raw = nativePollSnapshot(sessionId, lastGeneration) ?: return null
        return runCatching { json.decodeFromString<TerminalSnapshotDto>(raw) }.getOrNull()
    }

    fun getStatus(sessionId: Long): SessionStatusDto? = runCatching {
        val raw = nativeGetStatus(sessionId)
        val envelope = json.decodeFromString<ApiEnvelope<SessionStatusDto>>(raw)
        if (envelope.ok) envelope.data else null
    }.getOrNull()

    fun probeHerdr(sessionId: Long): Result<HerdrProbeDto> = runCatching {
        val raw = nativeProbeHerdr(sessionId)
        val envelope = json.decodeFromString<ApiEnvelope<HerdrProbeDto>>(raw)
        if (envelope.ok && envelope.data != null) {
            envelope.data
        } else {
            error(envelope.error ?: "Herdr probe failed")
        }
    }

    fun ping(sessionId: Long): Long? = runCatching {
        val raw = nativePing(sessionId)
        val envelope = json.decodeFromString<ApiEnvelope<Long>>(raw)
        if (envelope.ok) envelope.data else null
    }.getOrNull()

    fun disconnect(sessionId: Long) {
        nativeDisconnect(sessionId)
    }

    fun generateEd25519Key(comment: String): Result<GeneratedKeypairDto> = runCatching {
        val raw = nativeGenerateEd25519Key(comment)
        val envelope = json.decodeFromString<ApiEnvelope<GeneratedKeypairDto>>(raw)
        if (envelope.ok && envelope.data != null) {
            envelope.data
        } else {
            error(envelope.error ?: "Key generation failed")
        }
    }
}
