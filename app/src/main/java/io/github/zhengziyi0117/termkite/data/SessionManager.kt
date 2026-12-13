package io.github.zhengziyi0117.termkite.data

import android.content.Context
import android.net.Uri
import io.github.zhengziyi0117.termkite.nativecore.ConnectRequestDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.service.SshForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SessionManager(private val context: Context) {
    private val store = SecureStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _hosts = MutableStateFlow(store.loadHosts())
    val hosts: StateFlow<List<HostProfile>> = _hosts.asStateFlow()

    private val _keys = MutableStateFlow(store.loadKeys())
    val keys: StateFlow<List<SshKeyEntry>> = _keys.asStateFlow()

    private val _preferences = MutableStateFlow(store.loadPreferences())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    private val _sessions = MutableStateFlow<List<ActiveSession>>(emptyList())
    val sessions: StateFlow<List<ActiveSession>> = _sessions.asStateFlow()

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    val activeSessionId: StateFlow<Long?> = _activeSessionId.asStateFlow()

    private val _connectingHostIds = MutableStateFlow<Set<String>>(emptySet())
    val connectingHostIds: StateFlow<Set<String>> = _connectingHostIds.asStateFlow()

    private val _bannerError = MutableStateFlow<String?>(null)
    val bannerError: StateFlow<String?> = _bannerError.asStateFlow()

    init {
        startHealthLoop()
    }

    private fun startHealthLoop() {
        scope.launch {
            while (isActive) {
                delay(4_000)
                val current = _sessions.value
                if (current.isEmpty()) continue
                var changed = false
                val updated = current.map { s ->
                    val status = RustBridge.getStatus(s.sessionId)
                    if (status == null || status.state == "closed") {
                        if (s.connected) changed = true
                        s.copy(connected = false, error = status?.error ?: s.error)
                    } else if (status.latencyMs != null && status.latencyMs != s.latencyMs) {
                        changed = true
                        s.copy(latencyMs = status.latencyMs)
                    } else {
                        s
                    }
                }
                if (changed) {
                    _sessions.value = updated
                    syncLiveService()
                }
            }
        }
    }

    fun clearError() {
        _bannerError.value = null
    }

    fun saveHost(profile: HostProfile) {
        _hosts.update { list ->
            val exists = list.any { it.id == profile.id }
            val next = if (exists) list.map { if (it.id == profile.id) profile else it } else listOf(profile) + list
            store.saveHosts(next)
            next
        }
    }

    fun deleteHost(hostId: String) {
        _hosts.update { list ->
            val next = list.filterNot { it.id == hostId }
            store.saveHosts(next)
            next
        }
        _sessions.value.filter { it.hostId == hostId }.forEach { disconnect(it.sessionId) }
    }

    fun generateEd25519Key(name: String, onDone: (Result<SshKeyEntry>) -> Unit) {
        scope.launch {
            val result = RustBridge.generateEd25519Key(name.ifBlank { "termkite@android" }).map { kp ->
                val entry = SshKeyEntry(
                    name = name.ifBlank { "TermKite Ed25519" },
                    privateKeyPem = kp.privateKeyPem,
                    publicKeyOpenssh = kp.publicKeyOpenssh,
                    fingerprint = kp.fingerprint,
                )
                _keys.update { list ->
                    val next = listOf(entry) + list
                    store.saveKeys(next)
                    next
                }
                entry
            }
            withContext(Dispatchers.Main) { onDone(result) }
        }
    }

    fun importKey(name: String, privateKeyPem: String, passphrase: String) {
        val entry = SshKeyEntry(
            name = name.ifBlank { "Imported Key" },
            privateKeyPem = privateKeyPem.trim(),
            publicKeyOpenssh = "",
            fingerprint = "Imported PEM/OpenSSH",
            passphrase = passphrase,
        )
        _keys.update { list ->
            val next = listOf(entry) + list
            store.saveKeys(next)
            next
        }
    }

    fun deleteKey(keyId: String) {
        _keys.update { list ->
            val next = list.filterNot { it.id == keyId }
            store.saveKeys(next)
            next
        }
    }

    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        _preferences.update { prev ->
            val next = transform(prev)
            store.savePreferences(next)
            next
        }
        syncLiveService()
    }

    fun importCustomTerminalFont(uri: Uri, onResult: (Result<String>) -> Unit) {
        scope.launch {
            val res = store.importCustomFont(uri).map { (path, name) ->
                updatePreferences {
                    it.copy(
                        terminalFontFamily = TerminalFontFamily.CUSTOM,
                        customFontPath = path,
                        customFontName = name,
                    )
                }
                name
            }
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun selectSession(sessionId: Long) {
        if (_sessions.value.any { it.sessionId == sessionId }) {
            _activeSessionId.value = sessionId
            syncLiveService()
        }
    }

    fun connect(
        profile: HostProfile,
        initialCommand: String? = null,
        isHerdrTab: Boolean = false,
        onConnected: (Long) -> Unit = {},
    ) {
        if (_connectingHostIds.value.contains(profile.id) && initialCommand == null) return
        _bannerError.value = null
        _connectingHostIds.update { it + profile.id }

        scope.launch {
            val keyEntry = profile.keyId?.let { id -> _keys.value.find { it.id == id } }
            val privateKey = keyEntry?.privateKeyPem ?: profile.privateKeyInline
            val passphrase = keyEntry?.passphrase?.ifEmpty { profile.passphrase } ?: profile.passphrase
            val cmd = initialCommand ?: profile.startupCommand.trim().ifEmpty { null }

            val request = ConnectRequestDto(
                host = profile.host.trim(),
                port = profile.port,
                username = profile.username.trim(),
                authMode = if (profile.authMode == AuthMode.KEY) "key" else "password",
                password = profile.password,
                privateKey = privateKey,
                passphrase = passphrase,
                rows = 32,
                cols = 80,
                initialCommand = cmd,
            )

            val result = RustBridge.connect(request)
            _connectingHostIds.update { it - profile.id }

            result.onSuccess { resp ->
                val updatedHost = profile.copy(lastConnectedAt = System.currentTimeMillis())
                saveHost(updatedHost)

                val session = ActiveSession(
                    sessionId = resp.sessionId,
                    hostId = profile.id,
                    label = if (isHerdrTab) "${profile.displayTitle} · Herdr" else profile.displayTitle,
                    address = profile.addressLine,
                    connected = true,
                    latencyMs = resp.latencyMs,
                    herdr = resp.herdr,
                    isHerdrTab = isHerdrTab,
                )
                _sessions.update { it + session }
                _activeSessionId.value = session.sessionId
                syncLiveService()
                withContext(Dispatchers.Main) { onConnected(session.sessionId) }
            }.onFailure { err ->
                _bannerError.value = err.message ?: "Failed to connect to ${profile.displayTitle}"
            }
        }
    }

    fun refreshHerdr(sessionId: Long) {
        scope.launch {
            RustBridge.probeHerdr(sessionId).onSuccess { probe ->
                _sessions.update { list ->
                    list.map { if (it.sessionId == sessionId) it.copy(herdr = probe) else it }
                }
            }
            RustBridge.ping(sessionId)?.let { rtt ->
                _sessions.update { list ->
                    list.map { if (it.sessionId == sessionId) it.copy(latencyMs = rtt) else it }
                }
                syncLiveService()
            }
        }
    }

    fun attachHerdrInNewTab(session: ActiveSession, sessionName: String? = null, onOpened: () -> Unit) {
        val host = _hosts.value.find { it.id == session.hostId } ?: return
        val cmd = when (session.herdr.backend) {
            "core" -> {
                val bin = shellQuote(session.herdr.binaryPath.ifBlank { "hc" })
                if (!sessionName.isNullOrBlank()) "$bin attach --session ${shellQuote(sessionName)}"
                else "$bin attach"
            }
            "legacy" -> shellQuote(session.herdr.binaryPath.ifBlank { "herdr" })
            else -> session.herdr.attachCommand
        }
        connect(host, initialCommand = cmd, isHerdrTab = true) { onOpened() }
    }

    fun runCommandInSession(sessionId: Long, command: String) {
        RustBridge.sendText(sessionId, "$command\n")
    }

    fun disconnect(sessionId: Long) {
        scope.launch {
            RustBridge.disconnect(sessionId)
        }
        _sessions.update { list -> list.filterNot { it.sessionId == sessionId } }
        if (_activeSessionId.value == sessionId) {
            _activeSessionId.value = _sessions.value.lastOrNull()?.sessionId
        }
        syncLiveService()
    }

    fun disconnectAll() {
        val ids = _sessions.value.map { it.sessionId }
        _sessions.value = emptyList()
        _activeSessionId.value = null
        syncLiveService()
        scope.launch {
            ids.forEach { RustBridge.disconnect(it) }
        }
    }

    private fun syncLiveService() {
        val liveSessions = _sessions.value.filter { it.connected }
        val active = liveSessions.find { it.sessionId == _activeSessionId.value } ?: liveSessions.firstOrNull()
        SshForegroundService.update(
            context = context,
            enabled = _preferences.value.liveNotificationEnabled,
            hostTitle = active?.label,
            subtitle = active?.address,
            sessionCount = liveSessions.size,
            latencyMs = active?.latencyMs,
        )
    }

    private fun shellQuote(v: String): String = "'${v.replace("'", "'\"'\"'")}'"
}
