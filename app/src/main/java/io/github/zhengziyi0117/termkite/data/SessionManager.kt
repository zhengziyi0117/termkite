package io.github.zhengziyi0117.termkite.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import org.connectbot.terminal.TerminalEmulator
import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.ApprovalBridgeStatusDto
import io.github.zhengziyi0117.termkite.nativecore.ApprovalDecisionResultDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ConnectRequestDto
import io.github.zhengziyi0117.termkite.nativecore.GitDiffSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HarnessQueryResultDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrOutputDto
import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto
import io.github.zhengziyi0117.termkite.nativecore.HostKeyVerifyPayloadDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.nativecore.SftpDirListingDto
import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.nativecore.SftpWriteResultDto
import io.github.zhengziyi0117.termkite.service.SshForegroundService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class ChatAttachment(
    val id: String,
    val displayName: String,
    val remotePath: String,
    val sizeBytes: Long = 0L,
    val isImage: Boolean = false,
    val isRemoteRef: Boolean = false,
    val thumbnail: Bitmap? = null,
    val localPreviewPath: String? = null,
)

data class PendingHostKeyPrompt(
    val profile: HostProfile,
    val initialCommand: String?,
    val isHerdrTab: Boolean,
    val onConnected: (ActiveSession) -> Unit,
    val payload: HostKeyVerifyPayloadDto,
) {
    val isMismatch: Boolean get() = payload.status == "mismatch"
    val hostPortKey: String get() = "${payload.host.lowercase()}:${payload.port}"
}

data class NotificationNavTarget(
    val sessionId: Long,
    val hostId: String,
    val itemId: String,
    val openAi: Boolean,
    val nonce: Long = System.nanoTime(),
)

class SessionManager(private val context: Context) {
    private val store = SecureStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val conversationStore = ConversationStateStore(
        initialDrafts = store.loadChatDrafts(),
        persistDrafts = { store.saveChatDrafts(it) },
    )

    private val _hosts = MutableStateFlow(store.loadHosts())
    val hosts: StateFlow<List<HostProfile>> = _hosts.asStateFlow()

    private val _keys = MutableStateFlow(store.loadKeys())
    val keys: StateFlow<List<SshKeyEntry>> = _keys.asStateFlow()

    private val _trustedHostKeys = MutableStateFlow(store.loadTrustedHostKeys())
    val trustedHostKeys: StateFlow<Map<String, TrustedHostKey>> = _trustedHostKeys.asStateFlow()

    private val _preferences = MutableStateFlow(
        store.loadPreferences().let { loaded ->
            if (loaded.defaultAiAgent.equals("opencode", ignoreCase = true)) {
                loaded.copy(defaultAiAgent = "agy")
            } else {
                loaded
            }
        },
    )
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    private val _sessions = MutableStateFlow<List<ActiveSession>>(emptyList())
    val sessions: StateFlow<List<ActiveSession>> = _sessions.asStateFlow()

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    val activeSessionId: StateFlow<Long?> = _activeSessionId.asStateFlow()

    private val _connectingHostIds = MutableStateFlow<Set<String>>(emptySet())
    val connectingHostIds: StateFlow<Set<String>> = _connectingHostIds.asStateFlow()

    private val _reconnectingHostIds = MutableStateFlow<Set<String>>(emptySet())
    val reconnectingHostIds: StateFlow<Set<String>> = _reconnectingHostIds.asStateFlow()

    private val _bannerError = MutableStateFlow<String?>(null)
    val bannerError: StateFlow<String?> = _bannerError.asStateFlow()

    private val _encryptionWarning = MutableStateFlow(store.encryptionWarning)
    val encryptionWarning: StateFlow<String?> = _encryptionWarning.asStateFlow()

    private val _fgsTimeoutNotice = MutableStateFlow<String?>(null)
    val fgsTimeoutNotice: StateFlow<String?> = _fgsTimeoutNotice.asStateFlow()

    private val _terminalNotice = MutableStateFlow<String?>(null)
    val terminalNotice: StateFlow<String?> = _terminalNotice.asStateFlow()

    private val _terminalBellNonce = MutableStateFlow(0L)
    val terminalBellNonce: StateFlow<Long> = _terminalBellNonce.asStateFlow()

    private val terminalHost = TerminalSessionHost(
        scope = scope,
        onOsc52Copy = ::handleOsc52Copy,
        onBell = { _terminalBellNonce.update { it + 1L } },
    )

    private val _pendingHostKeyPrompt = MutableStateFlow<PendingHostKeyPrompt?>(null)
    val pendingHostKeyPrompt: StateFlow<PendingHostKeyPrompt?> = _pendingHostKeyPrompt.asStateFlow()

    private val _pendingNotificationNav = MutableStateFlow<NotificationNavTarget?>(null)
    val pendingNotificationNav: StateFlow<NotificationNavTarget?> = _pendingNotificationNav.asStateFlow()

    private val _herdrDashboards = MutableStateFlow<Map<Long, HerdrDashboardDto>>(emptyMap())
    val herdrDashboards: StateFlow<Map<Long, HerdrDashboardDto>> = _herdrDashboards.asStateFlow()

    private val updateManager = AppUpdateManager(
        context = context,
        scope = scope,
        getPreferences = { _preferences.value },
        updatePreferences = ::updatePreferences,
    )
    val updateStatus: StateFlow<AppUpdateStatus> = updateManager.status
    val pendingUpdatePrompt: StateFlow<AppReleaseInfo?> = updateManager.pendingAutoPrompt

    val activeHerdrConversationKey: StateFlow<String?> = conversationStore.activeConversationKey
    val chatDrafts: StateFlow<Map<String, String>> = conversationStore.chatDrafts
    val chatPendingAttachments: StateFlow<Map<String, List<ChatAttachment>>> = conversationStore.pendingAttachments
    val outgoingMessages: StateFlow<Map<String, List<PendingOutgoingMessage>>> = conversationStore.outgoingMessages

    private val capabilitiesCache = ConcurrentHashMap<String, AgentCapabilitiesDto>()
    private val chatSnapshotCache = ConcurrentHashMap<String, HerdrChatSnapshotDto>()
    private val lastAutoReconnectMs = ConcurrentHashMap<String, Long>()

    // Single-flight deduplication & monotonic sequence protection for dashboard refreshes
    private val inFlightDashboards = ConcurrentHashMap<Long, Deferred<Result<HerdrDashboardDto>>>()
    private val lastDashboardFetchMs = ConcurrentHashMap<Long, Long>()
    private val dashboardSeq = AtomicLong(0L)
    private val appliedDashboardSeq = ConcurrentHashMap<Long, Long>()

    @Volatile
    private var activeChatTelemetry: ActiveChatLiveTelemetry? = null

    @Volatile
    private var appInForeground: Boolean = true

    @Volatile
    private var fgsTimedOutInBackground: Boolean = false

    init {
        startHealthLoop()
    }

    fun setAppForeground(inForeground: Boolean) {
        val wasInBackground = !appInForeground
        appInForeground = inForeground
        if (inForeground) {
            if (fgsTimedOutInBackground) {
                fgsTimedOutInBackground = false
                // Resume foreground service automatically if sessions are still alive.
                syncLiveService()
            }
            if (wasInBackground && _sessions.value.isNotEmpty()) {
                verifyAndRecoverSessionsOnResume()
            }
        }
    }

    fun getCachedChatSnapshot(hostId: String, targetId: String): HerdrChatSnapshotDto? =
        chatSnapshotCache[ConversationKeys.draftKey(hostId, targetId)]

    fun clearCachedChatSnapshot(hostId: String, targetId: String) {
        chatSnapshotCache.remove(ConversationKeys.draftKey(hostId, targetId))
    }

    private fun verifyAndRecoverSessionsOnResume() {
        val snapshot = _sessions.value
        if (snapshot.isEmpty()) return
        snapshot.forEach { session ->
            scope.launch {
                val status = RustBridge.getStatus(session.sessionId)
                if (status == null || status.state == "closed") {
                    markSessionDisconnected(session.sessionId, status?.error ?: session.error)
                    reconnectSession(session.sessionId, silent = true, isAuto = true)
                } else {
                    // Actively probe the SSH transport to catch half-open TCP sockets after screen-off / Wi-Fi switch.
                    val rtt = RustBridge.ping(session.sessionId)
                    if (rtt != null) {
                        _sessions.update { list ->
                            list.map { if (it.sessionId == session.sessionId) it.copy(connected = true, latencyMs = rtt, error = null) else it }
                        }
                    } else {
                        val afterStatus = RustBridge.getStatus(session.sessionId)
                        if (afterStatus == null || afterStatus.state == "closed") {
                            markSessionDisconnected(session.sessionId, afterStatus?.error ?: "连接已断开")
                            reconnectSession(session.sessionId, silent = true, isAuto = true)
                        }
                    }
                }
            }
        }
    }

    private fun markSessionDisconnected(sessionId: Long, error: String?) {
        var changed = false
        _sessions.update { list ->
            list.map { s ->
                if (s.sessionId == sessionId) {
                    if (s.connected || (error != null && s.error != error)) changed = true
                    s.copy(connected = false, error = error ?: s.error)
                } else s
            }
        }
        if (changed) {
            syncLiveService()
        }
    }

    private fun looksLikeTransportDrop(errorMessage: String?): Boolean {
        if (errorMessage.isNullOrBlank()) return false
        val lower = errorMessage.lowercase()
        return lower.contains("closed") ||
            lower.contains("disconnect") ||
            lower.contains("unknown session") ||
            lower.contains("broken pipe") ||
            lower.contains("connection reset") ||
            lower.contains("eof") ||
            lower.contains("channel")
    }

    private fun inspectSessionAfterRpcFailure(sessionId: Long, errorMessage: String?) {
        if (!looksLikeTransportDrop(errorMessage)) return
        scope.launch {
            val status = RustBridge.getStatus(sessionId)
            if (status == null || status.state == "closed") {
                markSessionDisconnected(sessionId, status?.error ?: errorMessage)
                if (appInForeground) {
                    reconnectSession(sessionId, silent = true, isAuto = true)
                }
            }
        }
    }

    fun onForegroundServiceTimeout() {
        fgsTimedOutInBackground = true
        val liveCount = _sessions.value.count { it.connected }
        if (liveCount > 0) {
            _fgsTimeoutNotice.value = "后台保活已达到 Android 系统配额并暂停，回到应用后可检查连接或一键重连。"
        }
    }

    fun clearFgsTimeoutNotice() {
        _fgsTimeoutNotice.value = null
    }

    fun clearTerminalNotice() {
        _terminalNotice.value = null
    }

    fun getTerminalEmulator(sessionId: Long): TerminalEmulator =
        terminalHost.getOrCreateEmulator(sessionId, _preferences.value)

    fun observeTerminalMouseState(sessionId: Long): StateFlow<TerminalMouseState> =
        terminalHost.observeMouseState(sessionId)

    fun sendTerminalRawInput(sessionId: Long, bytes: ByteArray) {
        terminalHost.sendRawInput(sessionId, bytes)
    }

    private fun handleOsc52Copy(text: String) {
        if (text.isEmpty()) return
        scope.launch(Dispatchers.Main) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Terminal OSC52", text))
                _terminalNotice.value = "远端已复制内容到剪贴板"
            }
        }
    }

    fun requestNavigationFromNotification(
        sessionId: Long,
        hostId: String,
        itemId: String,
        openAi: Boolean,
    ) {
        if (sessionId <= 0L && hostId.isBlank()) return
        _pendingNotificationNav.value = NotificationNavTarget(
            sessionId = sessionId,
            hostId = hostId,
            itemId = itemId,
            openAi = openAi,
        )
    }

    fun consumeNotificationNav() {
        _pendingNotificationNav.value = null
    }

    /**
     * Validates a notification navigation target against live sessions & dashboards before routing.
     * Returns the verified (sessionId, optional itemId) pair or null if the target no longer exists.
     */
    fun resolveValidNotificationTarget(target: NotificationNavTarget): Pair<Long, String?>? {
        val live = _sessions.value.filter { it.connected }
        val session = live.find { it.sessionId == target.sessionId }
            ?: live.find { target.hostId.isNotBlank() && it.hostId == target.hostId }
            ?: return null
        if (!target.openAi || target.itemId.isBlank()) {
            return session.sessionId to null
        }
        val dash = _herdrDashboards.value[session.sessionId]
        val itemStillExists = dash == null || dash.items.any { it.id == target.itemId }
        return session.sessionId to if (itemStillExists) target.itemId else null
    }

    private fun startHealthLoop() {
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(5_000)
                tick += 1
                val current = _sessions.value
                if (current.isEmpty()) continue
                var changed = false
                val newlyDropped = mutableListOf<Long>()
                val updated = current.map { s ->
                    val status = RustBridge.getStatus(s.sessionId)
                    if (status == null || status.state == "closed") {
                        if (s.connected) {
                            changed = true
                            newlyDropped += s.sessionId
                        }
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
                    if (appInForeground && newlyDropped.isNotEmpty()) {
                        newlyDropped.forEach { sid ->
                            reconnectSession(sid, silent = true, isAuto = true)
                        }
                    }
                }
                // Only run background Herdr summary sync when live notifications are enabled,
                // app is in background (foreground screens already drive shared single-flight refreshes),
                // and system FGS quota has not timed out.
                if (!appInForeground && !fgsTimedOutInBackground && tick % 2 == 0 && _preferences.value.liveNotificationEnabled) {
                    updated.filter { it.connected && it.herdr.installed }.distinctBy { it.hostId }.forEach { s ->
                        runCatching { refreshHerdrDashboard(s.sessionId, force = false) }
                    }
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
        var prevPrefs = _preferences.value
        val nextPrefs = _preferences.updateAndGet { prev ->
            prevPrefs = prev
            transform(prev)
        }
        store.savePreferences(nextPrefs)
        if (prevPrefs.terminalThemeId != nextPrefs.terminalThemeId ||
            prevPrefs.cursorStyle != nextPrefs.cursorStyle
        ) {
            terminalHost.applyThemeAndCursorToAll(nextPrefs)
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

    fun trustPendingHostKeyAndReconnect() {
        val pending = _pendingHostKeyPrompt.value ?: return
        _pendingHostKeyPrompt.value = null
        val key = pending.hostPortKey
        val trusted = TrustedHostKey(
            hostPort = key,
            fingerprint = pending.payload.fingerprint,
            keyType = pending.payload.keyType,
        )
        _trustedHostKeys.update { current ->
            val next = current + (key to trusted)
            store.saveTrustedHostKeys(next)
            next
        }
        connectInternal(
            profile = pending.profile,
            initialCommand = pending.initialCommand,
            isHerdrTab = pending.isHerdrTab,
            approvedFingerprint = pending.payload.fingerprint,
            onConnected = pending.onConnected,
        )
    }

    fun rejectPendingHostKey() {
        _pendingHostKeyPrompt.value = null
    }

    fun connect(
        profile: HostProfile,
        initialCommand: String? = null,
        isHerdrTab: Boolean = false,
        onConnected: (ActiveSession) -> Unit = {},
    ) {
        connectInternal(
            profile = profile,
            initialCommand = initialCommand,
            isHerdrTab = isHerdrTab,
            approvedFingerprint = null,
            onConnected = onConnected,
        )
    }

    fun openNewShellOnHost(
        hostId: String,
        onConnected: (ActiveSession) -> Unit = {},
    ) {
        val profile = _hosts.value.find { it.id == hostId } ?: return
        connectInternal(
            profile = profile,
            initialCommand = null,
            isHerdrTab = false,
            approvedFingerprint = null,
            onConnected = onConnected,
        )
    }

    /**
     * Reconnects a dropped SSH session IN PLACE: preserves the open Host Workspace, AI conversation,
     * cached dashboard/transcript, pending attachments, and outgoing messages by atomically migrating
     * runtime bindings from [deadSessionId] to the newly established SSH session ID.
     */
    fun reconnectSession(
        deadSessionId: Long,
        silent: Boolean = false,
        isAuto: Boolean = false,
    ) {
        val deadSession = _sessions.value.find { it.sessionId == deadSessionId } ?: return
        val profile = _hosts.value.find { it.id == deadSession.hostId } ?: return

        if (isAuto) {
            val now = System.currentTimeMillis()
            val last = lastAutoReconnectMs[profile.id] ?: 0L
            if (now - last < 8_000L) return
            lastAutoReconnectMs[profile.id] = now
        }
        if (_reconnectingHostIds.value.contains(profile.id) || _connectingHostIds.value.contains(profile.id)) {
            return
        }

        _reconnectingHostIds.update { it + profile.id }
        _connectingHostIds.update { it + profile.id }
        if (!silent) _bannerError.value = null

        scope.launch {
            val keyEntry = profile.keyId?.let { id -> _keys.value.find { it.id == id } }
            val privateKey = keyEntry?.privateKeyPem ?: profile.privateKeyInline
            val passphrase = keyEntry?.passphrase?.ifEmpty { profile.passphrase } ?: profile.passphrase
            val port = if (profile.port <= 0) 22 else profile.port
            val hostPortKey = "${profile.host.trim().lowercase()}:$port"
            val expectedHostKey = _trustedHostKeys.value[hostPortKey]?.fingerprint

            val request = ConnectRequestDto(
                host = profile.host.trim(),
                port = port,
                username = profile.username.trim(),
                authMode = if (profile.authMode == AuthMode.KEY) "key" else "password",
                password = profile.password,
                privateKey = privateKey,
                passphrase = passphrase,
                rows = 32,
                cols = 80,
                initialCommand = null,
                expectedHostKey = expectedHostKey,
                trustedFingerprint = null,
            )

            val result = RustBridge.connect(request)
            _reconnectingHostIds.update { it - profile.id }
            _connectingHostIds.update { it - profile.id }

            result.onSuccess { resp ->
                if (resp.hostKeyFingerprint.isNotBlank() && _trustedHostKeys.value[hostPortKey]?.fingerprint != resp.hostKeyFingerprint) {
                    val savedKey = TrustedHostKey(
                        hostPort = hostPortKey,
                        fingerprint = resp.hostKeyFingerprint,
                        keyType = resp.hostKeyType,
                    )
                    _trustedHostKeys.update { current ->
                        val next = current + (hostPortKey to savedKey)
                        store.saveTrustedHostKeys(next)
                        next
                    }
                }

                val newSessionId = resp.sessionId
                val replacement = deadSession.copy(
                    sessionId = newSessionId,
                    connected = true,
                    latencyMs = resp.latencyMs,
                    error = null,
                    herdr = if (resp.herdr.installed || resp.herdr.running) resp.herdr else deadSession.herdr,
                )

                // Migrate dashboard, capabilities, conversation store, and active session atomically
                val oldDash = _herdrDashboards.value[deadSessionId]
                _herdrDashboards.update { map ->
                    val withoutOld = map - deadSessionId
                    if (oldDash != null) withoutOld + (newSessionId to oldDash) else withoutOld
                }
                val oldCapPrefix = "$deadSessionId|"
                val newCapPrefix = "$newSessionId|"
                capabilitiesCache.keys.filter { it.startsWith(oldCapPrefix) }.forEach { oldKey ->
                    capabilitiesCache.remove(oldKey)?.let { cap ->
                        capabilitiesCache[newCapPrefix + oldKey.removePrefix(oldCapPrefix)] = cap
                    }
                }
                conversationStore.migrateSessionId(deadSessionId, newSessionId)

                lastDashboardFetchMs.remove(deadSessionId)
                appliedDashboardSeq.remove(deadSessionId)
                inFlightDashboards.remove(deadSessionId)

                _sessions.update { list ->
                    val hasOld = list.any { it.sessionId == deadSessionId }
                    if (hasOld) {
                        list.map { if (it.sessionId == deadSessionId) replacement else it }
                    } else {
                        list + replacement
                    }
                }
                if (_activeSessionId.value == deadSessionId || _activeSessionId.value == null) {
                    _activeSessionId.value = newSessionId
                }
                activeChatTelemetry?.let { tel ->
                    if (tel.sessionId == deadSessionId) {
                        activeChatTelemetry = tel.copy(sessionId = newSessionId)
                    }
                }

                // Dispose old native handle and emulator cleanly
                terminalHost.disposeSession(deadSessionId)
                terminalHost.getOrCreateEmulator(newSessionId, _preferences.value)
                runCatching { RustBridge.disconnect(deadSessionId) }

                fgsTimedOutInBackground = false
                _fgsTimeoutNotice.value = null
                syncLiveService()

                if (replacement.herdr.installed || oldDash != null) {
                    scope.launch { refreshHerdrDashboard(newSessionId, force = true) }
                }
            }.onFailure { err ->
                val hostKeyPrompt = RustBridge.parseHostKeyVerifyError(err.message)
                if (hostKeyPrompt != null && !silent) {
                    _pendingHostKeyPrompt.value = PendingHostKeyPrompt(
                        profile = profile,
                        initialCommand = null,
                        isHerdrTab = deadSession.isHerdrTab,
                        onConnected = {},
                        payload = hostKeyPrompt,
                    )
                } else {
                    val msg = err.message ?: "重连 ${profile.displayTitle} 失败"
                    markSessionDisconnected(deadSessionId, msg)
                    if (!silent) {
                        _bannerError.value = msg
                    }
                }
            }
        }
    }

    private fun connectInternal(
        profile: HostProfile,
        initialCommand: String?,
        isHerdrTab: Boolean,
        approvedFingerprint: String?,
        onConnected: (ActiveSession) -> Unit,
    ) {
        if (_connectingHostIds.value.contains(profile.id) && initialCommand == null && approvedFingerprint == null) return
        _bannerError.value = null
        _connectingHostIds.update { it + profile.id }

        scope.launch {
            val keyEntry = profile.keyId?.let { id -> _keys.value.find { it.id == id } }
            val privateKey = keyEntry?.privateKeyPem ?: profile.privateKeyInline
            val passphrase = keyEntry?.passphrase?.ifEmpty { profile.passphrase } ?: profile.passphrase
            val cmd = initialCommand ?: profile.startupCommand.trim().ifEmpty { null }
            val port = if (profile.port <= 0) 22 else profile.port
            val hostPortKey = "${profile.host.trim().lowercase()}:$port"
            val expectedHostKey = _trustedHostKeys.value[hostPortKey]?.fingerprint

            val request = ConnectRequestDto(
                host = profile.host.trim(),
                port = port,
                username = profile.username.trim(),
                authMode = if (profile.authMode == AuthMode.KEY) "key" else "password",
                password = profile.password,
                privateKey = privateKey,
                passphrase = passphrase,
                rows = 32,
                cols = 80,
                initialCommand = cmd,
                expectedHostKey = expectedHostKey,
                trustedFingerprint = approvedFingerprint,
            )

            val result = RustBridge.connect(request)
            _connectingHostIds.update { it - profile.id }

            result.onSuccess { resp ->
                if (resp.hostKeyFingerprint.isNotBlank() && _trustedHostKeys.value[hostPortKey]?.fingerprint != resp.hostKeyFingerprint) {
                    val savedKey = TrustedHostKey(
                        hostPort = hostPortKey,
                        fingerprint = resp.hostKeyFingerprint,
                        keyType = resp.hostKeyType,
                    )
                    _trustedHostKeys.update { current ->
                        val next = current + (hostPortKey to savedKey)
                        store.saveTrustedHostKeys(next)
                        next
                    }
                }

                val updatedHost = profile.copy(lastConnectedAt = System.currentTimeMillis())
                saveHost(updatedHost)

                val liveShellCount = _sessions.value.count { it.hostId == profile.id && it.connected && !it.isHerdrTab }
                val session = ActiveSession(
                    sessionId = resp.sessionId,
                    hostId = profile.id,
                    label = when {
                        isHerdrTab -> "${profile.displayTitle} · Herdr"
                        liveShellCount > 0 -> "${profile.displayTitle} · ${liveShellCount + 1}"
                        else -> profile.displayTitle
                    },
                    address = profile.addressLine,
                    connected = true,
                    latencyMs = resp.latencyMs,
                    herdr = resp.herdr,
                    isHerdrTab = isHerdrTab,
                )
                val staleDeadIds = _sessions.value
                    .filter { it.hostId == profile.id && !it.connected }
                    .map { it.sessionId }
                staleDeadIds.forEach { oldId ->
                    val oldDash = _herdrDashboards.value[oldId]
                    if (oldDash != null) {
                        _herdrDashboards.update { (it - oldId) + (session.sessionId to oldDash) }
                    }
                    conversationStore.migrateSessionId(oldId, session.sessionId)
                    terminalHost.disposeSession(oldId)
                    runCatching { RustBridge.disconnect(oldId) }
                }
                terminalHost.getOrCreateEmulator(session.sessionId, _preferences.value)
                _sessions.update { list ->
                    list.filterNot { it.hostId == profile.id && !it.connected } + session
                }
                _activeSessionId.value = session.sessionId
                fgsTimedOutInBackground = false
                _fgsTimeoutNotice.value = null
                syncLiveService()

                if (resp.herdr.installed) {
                    scope.launch { refreshHerdrDashboard(session.sessionId, force = true) }
                }

                withContext(Dispatchers.Main) { onConnected(session) }
            }.onFailure { err ->
                val hostKeyPrompt = RustBridge.parseHostKeyVerifyError(err.message)
                if (hostKeyPrompt != null) {
                    _pendingHostKeyPrompt.value = PendingHostKeyPrompt(
                        profile = profile,
                        initialCommand = initialCommand,
                        isHerdrTab = isHerdrTab,
                        onConnected = onConnected,
                        payload = hostKeyPrompt,
                    )
                } else {
                    _bannerError.value = err.message ?: "连接 ${profile.displayTitle} 失败"
                }
            }
        }
    }

    fun refreshHerdr(sessionId: Long) {
        scope.launch {
            RustBridge.probeHerdr(sessionId).onSuccess { probe ->
                _sessions.update { list ->
                    list.map { if (it.sessionId == sessionId) it.copy(herdr = probe) else it }
                }
                if (probe.installed) {
                    refreshHerdrDashboard(sessionId, force = true)
                }
            }
        }
    }

    /**
     * Shared single-flight dashboard refresh per SSH session with monotonic sequence guard so
     * manual refresh, list polling, chat view, and live notifications reuse one request and
     * older in-flight responses can never overwrite newer state.
     */
    suspend fun refreshHerdrDashboard(
        sessionId: Long,
        force: Boolean = false,
    ): Result<HerdrDashboardDto> {
        val now = System.currentTimeMillis()
        if (!force) {
            val lastMs = lastDashboardFetchMs[sessionId] ?: 0L
            val existingDash = _herdrDashboards.value[sessionId]
            if (existingDash != null && (now - lastMs) < 1_200L) {
                return Result.success(existingDash)
            }
            inFlightDashboards[sessionId]?.let { ongoing ->
                return ongoing.await()
            }
        }

        val deferred = CompletableDeferred<Result<HerdrDashboardDto>>()
        val previous = inFlightDashboards.putIfAbsent(sessionId, deferred)
        if (previous != null && !force) {
            return previous.await()
        }
        val activeDeferred = if (previous == null) deferred else {
            inFlightDashboards[sessionId] = deferred
            deferred
        }

        val seq = dashboardSeq.incrementAndGet()
        val result = withContext(Dispatchers.IO) {
            RustBridge.herdrDashboard(sessionId)
        }
        try {
            result.onSuccess { dash ->
                val stillAlive = _sessions.value.any { it.sessionId == sessionId && it.connected }
                val prevApplied = appliedDashboardSeq[sessionId] ?: 0L
                if (stillAlive && seq >= prevApplied) {
                    appliedDashboardSeq[sessionId] = seq
                    lastDashboardFetchMs[sessionId] = System.currentTimeMillis()
                    _herdrDashboards.update { it + (sessionId to dash) }
                    _sessions.update { list ->
                        list.map { s ->
                            if (s.sessionId == sessionId && dash.running) {
                                s.copy(herdr = s.herdr.copy(installed = true, running = true))
                            } else s
                        }
                    }
                    syncLiveService()
                }
            }.onFailure { err ->
                inspectSessionAfterRpcFailure(sessionId, err.message)
            }
            activeDeferred.complete(result)
        } finally {
            inFlightDashboards.remove(sessionId, activeDeferred)
        }
        return result
    }

    suspend fun fetchHerdrChatSnapshot(sessionId: Long, targetId: String): Result<HerdrChatSnapshotDto> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.herdrChatSnapshot(sessionId, targetId)
            res.onSuccess { snap ->
                val hostId = _sessions.value.find { it.sessionId == sessionId }?.hostId
                if (!hostId.isNullOrBlank()) {
                    chatSnapshotCache[ConversationKeys.draftKey(hostId, targetId)] = snap
                }
            }.onFailure { err ->
                inspectSessionAfterRpcFailure(sessionId, err.message)
            }
            res
        }

    suspend fun discoverHerdrAgentCapabilities(
        sessionId: Long,
        agentKind: String,
        cwd: String,
        forceRefresh: Boolean = false,
    ): Result<AgentCapabilitiesDto> = withContext(Dispatchers.IO) {
        val key = "$sessionId|${agentKind.lowercase()}|$cwd"
        if (!forceRefresh) {
            capabilitiesCache[key]?.let { return@withContext Result.success(it) }
        }
        val res = RustBridge.herdrAgentCapabilities(sessionId, agentKind, cwd)
        res.onSuccess { caps -> capabilitiesCache[key] = caps }
        res
    }

    suspend fun setAgyOrchestratorConfig(
        sessionId: Long,
        planner: String,
        executor: String,
    ): Result<io.github.zhengziyi0117.termkite.nativecore.OrchestratorConfigDto> = withContext(Dispatchers.IO) {
        val res = RustBridge.herdrSetAgyOrchestrator(sessionId, planner, executor)
        res.onSuccess { saved ->
            val prefix = "$sessionId|"
            capabilitiesCache.keys.toList().forEach { k ->
                if (k.startsWith(prefix)) {
                    capabilitiesCache[k]?.let { cached ->
                        capabilitiesCache[k] = cached.copy(orchestrator = saved)
                    }
                }
            }
        }
        res
    }

    suspend fun readHerdrOutput(sessionId: Long, targetId: String, lines: Int = 250): Result<HerdrOutputDto> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrReadOutput(sessionId, targetId, lines)
        }

    suspend fun sendHerdrInput(sessionId: Long, targetId: String, text: String, submit: Boolean = true): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrSendInput(sessionId, targetId, text, submit)
        }

    // Keep the one write alive if the chat closes. Only its UI acknowledgement is cancellable.
    fun sendCodexModelChange(sessionId: Long, targetId: String, change: CodexModelChange) =
        scope.async { sendHerdrInput(sessionId, targetId, change.command) }

    // Keep the single reset command alive if the user leaves the screen before it acknowledges.
    fun sendSessionReset(sessionId: Long, targetId: String, command: String) =
        scope.async { sendHerdrInput(sessionId, targetId, command, submit = true) }

    fun setActiveHerdrConversation(sessionId: Long?, targetId: String?) {
        conversationStore.setActiveConversation(sessionId, targetId)
    }

    fun updateChatDraft(hostId: String, targetId: String, text: String) {
        conversationStore.updateDraft(hostId, targetId, text)
    }

    fun addChatAttachment(sessionId: Long, targetId: String, attachment: ChatAttachment) {
        conversationStore.addAttachment(sessionId, targetId, attachment)
    }

    fun removeChatAttachment(sessionId: Long, targetId: String, attachmentId: String) {
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        val removed = chatPendingAttachments.value[memKey].orEmpty().find { it.id == attachmentId }
        conversationStore.removeAttachment(sessionId, targetId, attachmentId)
        removed?.localPreviewPath?.let { path -> runCatching { File(path).delete() } }
    }

    fun clearChatAttachments(sessionId: Long, targetId: String) {
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        val cleared = chatPendingAttachments.value[memKey].orEmpty()
        conversationStore.clearAttachments(sessionId, targetId)
        cleared.forEach { att ->
            att.localPreviewPath?.let { path -> runCatching { File(path).delete() } }
        }
    }

    /**
     * Dispatches a prompt ONCE inside SessionManager's long-lived IO scope so switching tabs
     * never cancels an in-flight SSH RPC, and timeouts NEVER trigger blind double-submits.
     */
    fun sendHerdrPromptReliable(
        sessionId: Long,
        hostId: String,
        targetId: String,
        text: String,
        trackOptimistic: Boolean = true,
    ) {
        conversationStore.dispatchPromptOnce(
            scope = scope,
            sessionId = sessionId,
            hostId = hostId,
            targetId = targetId,
            text = text,
            trackOptimistic = trackOptimistic,
            sendAction = { sid, tid, body -> RustBridge.herdrSendInput(sid, tid, body, true) },
            onAccepted = {
                delay(550)
                runCatching { refreshHerdrDashboard(sessionId, force = true) }
            },
            onReconcileRequested = {
                delay(650)
                RustBridge.herdrChatSnapshot(sessionId, targetId).onSuccess { snap ->
                    conversationStore.reconcileWithRemote(sessionId, targetId, snap.messages)
                }
            },
            onUntrackedFailure = { msg -> _bannerError.value = msg },
        )
    }

    fun sendHerdrPromptAfterDelay(
        sessionId: Long,
        hostId: String,
        targetId: String,
        text: String,
        delayMs: Long,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        scope.launch {
            delay(delayMs.coerceAtLeast(0L))
            sendHerdrPromptReliable(
                sessionId = sessionId,
                hostId = hostId,
                targetId = targetId,
                text = clean,
                trackOptimistic = true,
            )
        }
    }

    fun retryOutgoingMessage(sessionId: Long, hostId: String, targetId: String, msgId: String) {
        val memKey = ConversationKeys.memoryKey(sessionId, targetId)
        val targetMsg = outgoingMessages.value[memKey].orEmpty().find { it.id == msgId } ?: return
        conversationStore.dismissOutgoing(sessionId, targetId, msgId)
        sendHerdrPromptReliable(sessionId, hostId, targetId, targetMsg.text, trackOptimistic = true)
    }

    fun restoreOutgoingToDraft(sessionId: Long, hostId: String, targetId: String, msgId: String) {
        conversationStore.restoreFailedToDraft(sessionId, hostId, targetId, msgId)
    }

    fun dismissOutgoingMessage(sessionId: Long, targetId: String, msgId: String) {
        conversationStore.dismissOutgoing(sessionId, targetId, msgId)
    }

    fun clearOutgoingMessages(sessionId: Long, targetId: String) {
        conversationStore.clearOutgoing(sessionId, targetId)
    }

    fun reconcileOutgoingMessages(sessionId: Long, targetId: String, remoteMessages: List<ChatMessageDto>) {
        conversationStore.reconcileWithRemote(sessionId, targetId, remoteMessages)
    }

    suspend fun sendHerdrKeys(sessionId: Long, targetId: String, keys: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrSendKeys(sessionId, targetId, keys)
        }

    suspend fun runHerdrItem(sessionId: Long, name: String, command: String, cwd: String): Result<String> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.herdrRunItem(sessionId, name, command, cwd)
            if (res.isSuccess) {
                refreshHerdrDashboard(sessionId, force = true)
            }
            res
        }

    suspend fun killHerdrItem(sessionId: Long, targetId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.herdrKillItem(sessionId, targetId)
            if (res.isSuccess) {
                refreshHerdrDashboard(sessionId, force = true)
            }
            res
        }

    fun attachHerdrInNewTab(session: ActiveSession, targetId: String? = null, onOpened: () -> Unit) {
        val host = _hosts.value.find { it.id == session.hostId } ?: return
        if (session.herdr.backend == "daemon") {
            val targetCwd = targetId?.let { tid ->
                _herdrDashboards.value[session.sessionId]?.items?.find { it.id == tid }?.cwd
            }?.trim().orEmpty()
            val cmd = if (targetCwd.isNotEmpty() && targetCwd != "~") {
                "cd ${shellQuote(targetCwd)} && exec \"\${SHELL:-/bin/sh}\" -l"
            } else {
                null
            }
            connect(host, initialCommand = cmd, isHerdrTab = false) { onOpened() }
            return
        }
        val isHerdrServer = session.herdr.backend == "herdr" || session.herdr.binaryPath.endsWith("/herdr")
        val bin = shellQuote(session.herdr.binaryPath.ifBlank { if (isHerdrServer) "herdr" else "hc" })
        val cmd = if (isHerdrServer) {
            if (!targetId.isNullOrBlank()) "$bin agent attach ${shellQuote(targetId)} || $bin" else bin
        } else {
            if (!targetId.isNullOrBlank()) "$bin attach ${shellQuote(targetId)}" else "$bin attach"
        }
        connect(host, initialCommand = cmd, isHerdrTab = true) { onOpened() }
    }

    suspend fun fetchHerdrGitDiff(sessionId: Long, cwd: String): Result<GitDiffSnapshotDto> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrGitDiff(sessionId, cwd)
        }

    suspend fun listHerdrHistorySessions(
        sessionId: Long,
        agentKind: String,
        cwd: String,
    ): Result<List<HistorySessionDto>> = withContext(Dispatchers.IO) {
        RustBridge.herdrListHistory(sessionId, agentKind, cwd)
    }

    suspend fun runHerdrHarnessQuery(
        sessionId: Long,
        agentKind: String,
        queryKind: String,
        cwd: String,
    ): Result<HarnessQueryResultDto> = withContext(Dispatchers.IO) {
        RustBridge.herdrHarnessQuery(sessionId, agentKind, queryKind, cwd)
    }

    suspend fun fetchHerdrApprovalBridgeStatus(sessionId: Long): Result<ApprovalBridgeStatusDto> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.herdrApprovalBridgeStatus(sessionId)
            res.onFailure { err -> inspectSessionAfterRpcFailure(sessionId, err.message) }
            res
        }

    suspend fun installHerdrApprovalBridge(
        sessionId: Long,
        harnesses: List<String>,
    ): Result<ApprovalBridgeStatusDto> = withContext(Dispatchers.IO) {
        val res = RustBridge.herdrInstallApprovalBridge(sessionId, harnesses)
        res.onFailure { err -> inspectSessionAfterRpcFailure(sessionId, err.message) }
        res
    }

    suspend fun uninstallHerdrApprovalBridge(
        sessionId: Long,
        harnesses: List<String>,
    ): Result<ApprovalBridgeStatusDto> = withContext(Dispatchers.IO) {
        val res = RustBridge.herdrUninstallApprovalBridge(sessionId, harnesses)
        res.onFailure { err -> inspectSessionAfterRpcFailure(sessionId, err.message) }
        res
    }

    suspend fun respondHerdrApproval(
        sessionId: Long,
        requestId: String,
        decision: String,
        message: String = "",
    ): Result<ApprovalDecisionResultDto> = withContext(Dispatchers.IO) {
        val res = RustBridge.herdrRespondApproval(sessionId, requestId, decision, message)
        res.onFailure { err -> inspectSessionAfterRpcFailure(sessionId, err.message) }
        res
    }

    // --- Native SFTP Operations ---

    suspend fun sftpListDir(sessionId: Long, path: String): Result<SftpDirListingDto> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.sftpListDir(sessionId, path)
            res.onFailure { err -> inspectSessionAfterRpcFailure(sessionId, err.message) }
            res
        }

    suspend fun sftpReadText(sessionId: Long, path: String): Result<SftpFileContentDto> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpReadText(sessionId, path)
        }

    suspend fun sftpWriteText(
        sessionId: Long,
        path: String,
        content: String,
        expectedMtime: Long = -1L,
        expectedSize: Long = -1L,
    ): Result<SftpWriteResultDto> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpWriteText(sessionId, path, content, expectedMtime, expectedSize)
        }

    suspend fun sftpLoadImagePreview(sessionId: Long, remotePath: String): Result<Bitmap> =
        withContext(Dispatchers.IO) {
            runCatching {
                val temp = File.createTempFile("sftp_img_", ".tmp", context.cacheDir)
                try {
                    RustBridge.sftpDownloadFile(sessionId, remotePath, temp.absolutePath).getOrThrow()
                    decodeSafeThumbnail(temp, 1440) ?: error("无法解码远端图片")
                } finally {
                    temp.delete()
                }
            }
        }

    suspend fun sftpDownloadToUri(sessionId: Long, remotePath: String, destUri: Uri): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val temp = File.createTempFile("sftp_dl_", ".tmp", context.cacheDir)
                try {
                    val bytes = RustBridge.sftpDownloadFile(sessionId, remotePath, temp.absolutePath).getOrThrow()
                    context.contentResolver.openOutputStream(destUri)?.use { out ->
                        temp.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: error("无法写入所选保存路径")
                    bytes
                } finally {
                    temp.delete()
                }
            }
        }

    suspend fun sftpUploadFromUri(sessionId: Long, srcUri: Uri, remoteDir: String): Result<Pair<String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val fileName = resolveUriFileName(srcUri) ?: "upload_${System.currentTimeMillis()}"
                val remotePath = if (remoteDir == "/") "/$fileName" else "${remoteDir.trimEnd('/')}/$fileName"
                val temp = File.createTempFile("sftp_ul_", ".tmp", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(srcUri)?.use { inp ->
                        temp.outputStream().use { out -> inp.copyTo(out) }
                    } ?: error("无法读取所选本地文件")
                    val bytes = RustBridge.sftpUploadFile(sessionId, temp.absolutePath, remotePath).getOrThrow()
                    fileName to bytes
                } finally {
                    temp.delete()
                }
            }
        }

    suspend fun sftpUploadChatAttachment(
        sessionId: Long,
        srcUri: Uri,
        isImageHint: Boolean,
    ): Result<ChatAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            val remoteDir = "/tmp/termkite-uploads"
            RustBridge.sftpMkdir(sessionId, remoteDir)

            val mime = context.contentResolver.getType(srcUri).orEmpty()
            val isImage = isImageHint || mime.startsWith("image/")
            val rawName = resolveUriFileName(srcUri)?.takeIf { it.isNotBlank() }
            val extFromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                ?.takeIf { it.isNotBlank() }
                ?: if (isImage) "png" else "bin"

            val sanitizedBase = (rawName ?: "${if (isImage) "image" else "file"}.$extFromMime")
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .takeLast(64)
            val finalName = if (sanitizedBase.contains('.')) {
                sanitizedBase
            } else {
                "$sanitizedBase.$extFromMime"
            }

            val stamp = System.currentTimeMillis()
            val remoteName = "${if (isImage) "img" else "att"}_${stamp}_$finalName"
            val remotePath = "$remoteDir/$remoteName"

            val previewDir = File(context.cacheDir, "chat_previews").apply { mkdirs() }
            // Keep preview cache tidy (evict oldest files beyond 20 entries)
            runCatching {
                val existing = previewDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
                existing.drop(20).forEach { it.delete() }
            }

            val temp = File.createTempFile("chat_att_", "_$finalName", context.cacheDir)
            var keepPreviewFile: File? = null
            try {
                context.contentResolver.openInputStream(srcUri)?.use { inp ->
                    temp.outputStream().use { out -> inp.copyTo(out) }
                } ?: error("无法读取所选本地文件")

                val bytes = RustBridge.sftpUploadFile(sessionId, temp.absolutePath, remotePath).getOrThrow()
                val thumb = if (isImage) decodeSafeThumbnail(temp, 512) else null
                if (isImage) {
                    val dest = File(previewDir, "prev_${stamp}_$finalName")
                    runCatching {
                        temp.copyTo(dest, overwrite = true)
                        keepPreviewFile = dest
                    }
                }
                ChatAttachment(
                    id = "att_$stamp",
                    displayName = rawName ?: finalName,
                    remotePath = remotePath,
                    sizeBytes = bytes,
                    isImage = isImage,
                    isRemoteRef = false,
                    thumbnail = thumb,
                    localPreviewPath = keepPreviewFile?.absolutePath,
                )
            } finally {
                temp.delete()
            }
        }
    }

    private fun decodeSafeThumbnail(file: File, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    suspend fun sftpMkdir(sessionId: Long, path: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpMkdir(sessionId, path)
        }

    suspend fun sftpRename(sessionId: Long, oldPath: String, newPath: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpRename(sessionId, oldPath, newPath)
        }

    suspend fun sftpDelete(sessionId: Long, path: String, isDir: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpDelete(sessionId, path, isDir)
        }

    private fun resolveUriFileName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun runCommandInSession(sessionId: Long, command: String) {
        RustBridge.sendText(sessionId, "$command\n")
    }

    fun disconnect(sessionId: Long) {
        terminalHost.disposeSession(sessionId)
        scope.launch {
            RustBridge.disconnect(sessionId)
        }
        _sessions.update { list -> list.filterNot { it.sessionId == sessionId } }
        _herdrDashboards.update { it - sessionId }
        lastDashboardFetchMs.remove(sessionId)
        appliedDashboardSeq.remove(sessionId)
        inFlightDashboards.remove(sessionId)
        conversationStore.clearSessionRuntimeState(sessionId)
        if (activeChatTelemetry?.sessionId == sessionId) {
            activeChatTelemetry = null
        }
        if (_activeSessionId.value == sessionId) {
            _activeSessionId.value = _sessions.value.lastOrNull()?.sessionId
        }
        syncLiveService()
    }

    fun disconnectAll() {
        val ids = _sessions.value.map { it.sessionId }
        terminalHost.disposeAll()
        _sessions.value = emptyList()
        _herdrDashboards.value = emptyMap()
        lastDashboardFetchMs.clear()
        appliedDashboardSeq.clear()
        inFlightDashboards.clear()
        ids.forEach { conversationStore.clearSessionRuntimeState(it) }
        activeChatTelemetry = null
        _activeSessionId.value = null
        syncLiveService()
        scope.launch {
            ids.forEach { RustBridge.disconnect(it) }
        }
    }

    fun reportActiveChatLiveState(
        sessionId: Long,
        hostId: String,
        itemId: String,
        agentKind: String,
        title: String,
        status: String,
        statusMessage: String,
        contextPercent: Int,
    ) {
        val next = ActiveChatLiveTelemetry(
            sessionId = sessionId,
            hostId = hostId,
            itemId = itemId,
            agentKind = agentKind,
            title = title,
            status = status,
            statusMessage = statusMessage,
            contextPercent = contextPercent,
        )
        if (activeChatTelemetry != next) {
            activeChatTelemetry = next
            syncLiveService()
        }
    }

    fun clearActiveChatLiveState(sessionId: Long, itemId: String) {
        val cur = activeChatTelemetry
        if (cur != null && cur.sessionId == sessionId && cur.itemId == itemId) {
            activeChatTelemetry = null
            syncLiveService()
        }
    }

    fun checkForUpdatesIfDue() = updateManager.checkForUpdatesIfDue()

    fun checkForUpdatesManual() = updateManager.checkForUpdates(manual = true)

    fun downloadUpdate(release: AppReleaseInfo) = updateManager.downloadUpdate(release)

    fun cancelUpdateDownload() = updateManager.cancelDownload()

    fun dismissUpdatePrompt() = updateManager.dismissAutoPrompt()

    fun ignoreUpdateRelease(tagName: String) = updateManager.ignoreRelease(tagName)

    private fun syncLiveService() {
        val state = LiveIslandSelector.select(
            liveSessions = _sessions.value,
            activeSessionId = _activeSessionId.value,
            dashboards = _herdrDashboards.value,
            activeChat = activeChatTelemetry,
        )
        if (state == null) {
            activeChatTelemetry = null
        }
        SshForegroundService.update(
            context = context,
            enabled = _preferences.value.liveNotificationEnabled && !fgsTimedOutInBackground,
            state = state,
        )
    }

    private fun shellQuote(v: String): String = "'${v.replace("'", "'\"'\"'")}'"
}
