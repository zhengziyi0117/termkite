package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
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
import io.github.zhengziyi0117.termkite.nativecore.CancelQueuedPromptResultDto
import io.github.zhengziyi0117.termkite.nativecore.ReloadSessionResultDto
import io.github.zhengziyi0117.termkite.nativecore.ApprovalDecisionResultDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ConnectRequestDto
import io.github.zhengziyi0117.termkite.nativecore.GitDiffSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HarnessQueryResultDto
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.AiConsultRequest
import io.github.zhengziyi0117.termkite.nativecore.AiHandoffRequest
import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto
import io.github.zhengziyi0117.termkite.nativecore.HostKeyVerifyPayloadDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.nativecore.SftpDirListingDto
import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.nativecore.SftpWriteResultDto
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
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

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
    val onConnected: (ActiveSession) -> Unit,
    val payload: HostKeyVerifyPayloadDto,
    val hostPortKey: String = "${payload.host.lowercase()}:${payload.port}",
) {
    val isMismatch: Boolean get() = payload.status == "mismatch"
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

    private val preferenceWriteLock = Any()
    private val _preferences = MutableStateFlow(store.loadPreferences())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    private val _sessions = MutableStateFlow<List<ActiveSession>>(emptyList())
    val sessions: StateFlow<List<ActiveSession>> = _sessions.asStateFlow()

    internal val sftpBatches by lazy { SftpBatchController(context.applicationContext, scope) { owner ->
        sessions.value.any { it.hostId == owner.hostId && it.sessionId == owner.sessionId && it.connected }
    } }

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

    private val dashboardStore = AiDashboardStore(
        scope = scope,
        isConnected = { id -> _sessions.value.any { it.sessionId == id && it.connected } },
        fetch = { id -> RustBridge.aiDashboard(id) },
        onApplied = ::onDashboardApplied,
        onFailure = { id, error -> inspectSessionAfterRpcFailure(id, error.message) },
        nowMs = android.os.SystemClock::elapsedRealtime,
    )
    val aiDashboards: StateFlow<Map<Long, AiDashboardDto>> = dashboardStore.dashboards

    private val updateManager = AppUpdateManager(
        context = context,
        scope = scope,
        getPreferences = { _preferences.value },
        updatePreferences = ::updatePreferences,
    )
    val updateStatus: StateFlow<AppUpdateStatus> = updateManager.status
    val pendingUpdatePrompt: StateFlow<AppReleaseInfo?> = updateManager.pendingAutoPrompt

    val activeAiConversationKey: StateFlow<String?> = conversationStore.activeConversationKey
    val chatDrafts: StateFlow<Map<String, String>> = conversationStore.chatDrafts
    val chatPendingAttachments: StateFlow<Map<String, List<ChatAttachment>>> = conversationStore.pendingAttachments
    val outgoingMessages: StateFlow<Map<String, List<PendingOutgoingMessage>>> = conversationStore.outgoingMessages

    private val capabilitiesCache = ConcurrentHashMap<String, AgentCapabilitiesDto>()
    private data class CachedChat(val sessionId: Long, val snapshot: AiChatSnapshotDto)
    private val chatSnapshotCache = ConcurrentHashMap<String, CachedChat>()
    private val lastAutoReconnectMs = ConcurrentHashMap<String, Long>()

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

    fun getCachedChatSnapshot(hostId: String, targetId: String): AiChatSnapshotDto? =
        chatSnapshotCache[ConversationKeys.draftKey(hostId, targetId)]?.snapshot

    internal fun cachedChatRevision(hostId: String, targetId: String, sessionId: Long): Long =
        chatSnapshotCache[ConversationKeys.draftKey(hostId, targetId)]
            ?.takeIf { it.sessionId == sessionId }
            ?.snapshot?.cacheRevision ?: 0L

    internal fun rememberChatSnapshot(hostId: String, sessionId: Long, snapshot: AiChatSnapshotDto) {
        chatSnapshotCache[ConversationKeys.draftKey(hostId, snapshot.targetId)] = CachedChat(sessionId, snapshot)
    }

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
        val dash = aiDashboards.value[session.sessionId]
        val itemStillExists = dash == null || dash.items.any { it.id == target.itemId }
        return session.sessionId to if (itemStillExists) target.itemId else null
    }

    private fun startHealthLoop() {
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(5_000)
                tick += 1
                if (_sessions.value.isEmpty()) continue
                refreshSessionHealth(_sessions, RustBridge::getStatus) { newlyDropped ->
                    syncLiveService()
                    if (appInForeground && newlyDropped.isNotEmpty()) {
                        newlyDropped.forEach { sid ->
                            reconnectSession(sid, silent = true, isAuto = true)
                        }
                    }
                }
                // Only run background Ai summary sync when live notifications are enabled,
                // app is in background (foreground screens already drive shared single-flight refreshes),
                // and system FGS quota has not timed out.
                if (!appInForeground && !fgsTimedOutInBackground && tick % 2 == 0 && _preferences.value.liveNotificationEnabled) {
                    _sessions.value.filter { it.connected && it.ai.installed }.distinctBy { it.hostId }.forEach { s ->
                        runCatching { refreshAiDashboard(s.sessionId, force = false) }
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

    fun setHostOrder(ids: List<String>?) {
        // Resolve against the latest models, never write a snapshot of a host (or its credentials).
        val normalized = ids?.let { HostListOrder.sorted(_hosts.value, it).map(HostProfile::id) }
        persistPreferences(reportOrderFailure = true) { it.copy(hostOrderIds = normalized) }
    }

    fun deleteHost(hostId: String) {
        _hosts.update { list ->
            val next = list.filterNot { it.id == hostId }
            store.saveHosts(next)
            next
        }
        if (_preferences.value.hostOrderIds?.contains(hostId) == true ||
            _preferences.value.acpSavedConfigs.keys.any { it.startsWith("$hostId::") }
        ) {
            updatePreferences { prefs ->
                prefs.copy(
                    hostOrderIds = prefs.hostOrderIds?.minus(hostId),
                    acpSavedConfigs = AcpConfigMemory.pruneHost(prefs.acpSavedConfigs, hostId),
                )
            }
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
        persistPreferences(reportOrderFailure = false, transform = transform)
    }

    private fun persistPreferences(reportOrderFailure: Boolean, transform: (AppPreferences) -> AppPreferences) {
        // UI edits and background update checks share one preferences record. A stale commit must
        // never land after a newer one, even when a network check finishes while reordering hosts.
        val (prevPrefs, nextPrefs) = synchronized(preferenceWriteLock) {
            val prev = _preferences.value
            val next = transform(prev)
            val persisted = store.savePreferences(next)
            _preferences.value = next
            if (reportOrderFailure || prev.hostOrderIds != next.hostOrderIds) {
                val warning = context.getString(io.github.zhengziyi0117.termkite.R.string.host_order_not_persisted)
                if (!persisted) _bannerError.value = warning
                else _bannerError.compareAndSet(warning, null)
            }
            prev to next
        }
        if (prevPrefs.terminalThemeId != nextPrefs.terminalThemeId ||
            prevPrefs.cursorStyle != nextPrefs.cursorStyle
        ) {
            terminalHost.applyThemeAndCursorToAll(nextPrefs)
        }
        syncLiveService()
    }

    private val fontImportLock = Mutex()

    fun importCustomTerminalFont(uri: Uri, onResult: (Result<String>) -> Unit) {
        scope.launch {
            val res = fontImportLock.withLock {
                store.importCustomFont(uri).map { (path, name) ->
                    val previousPath = _preferences.value.customFontPath
                    updatePreferences {
                        it.copy(
                            terminalFontFamily = TerminalFontFamily.CUSTOM,
                            customFontPath = path,
                            customFontName = name,
                        )
                    }
                    store.pruneOldFontFiles(previousPath, path)
                    name
                }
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
            approvedFingerprint = pending.payload.fingerprint,
            approvedScope = key,
            onConnected = pending.onConnected,
        )
    }

    fun rejectPendingHostKey() {
        _pendingHostKeyPrompt.value = null
    }

    fun connect(
        profile: HostProfile,
        initialCommand: String? = null,
        onConnected: (ActiveSession) -> Unit = {},
    ) {
        connectInternal(
            profile = profile,
            initialCommand = initialCommand,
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
            approvedFingerprint = null,
            onConnected = onConnected,
        )
    }

    /**
     * Reconnects a dropped or manually selected SSH session in place. Runtime bindings move only
     * if the original tab still owns [deadSessionId] when the new connection is ready.
     */
    fun reconnectSession(
        deadSessionId: Long,
        silent: Boolean = false,
        isAuto: Boolean = false,
    ) {
        val deadSession = _sessions.value.find { it.sessionId == deadSessionId } ?: return
        if (isAuto && deadSession.connected) return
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
            val route = resolveJumpRoute(profile, _hosts.value, _sessions.value).getOrElse {
                _reconnectingHostIds.update { ids -> ids - profile.id }
                _connectingHostIds.update { ids -> ids - profile.id }
                if (!silent) _bannerError.value = context.getString(io.github.zhengziyi0117.termkite.R.string.route_jump_unavailable)
                return@launch
            }
            val hostPortKey = route.trustScope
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
                jump = route.binding,
                expectedHostKey = expectedHostKey,
                trustedFingerprint = null,
            )

            val result = RustBridge.connect(request)
            _reconnectingHostIds.update { it - profile.id }
            _connectingHostIds.update { it - profile.id }

            result.onSuccess { resp ->
                val newSessionId = resp.sessionId
                val replacement = deadSession.copy(
                    sessionId = newSessionId,
                    verifiedFingerprint = resp.hostKeyFingerprint,
                    hostKeyScope = hostPortKey,
                    address = profile.addressLine,
                    connected = true,
                    latencyMs = resp.latencyMs,
                    error = null,
                    ai = resp.ai,
                )

                if (!replaceReconnectedSession(_sessions, _activeSessionId, deadSession, replacement)) {
                    runCatching { RustBridge.disconnect(newSessionId) }
                    return@onSuccess
                }

                dashboardStore.remove(deadSessionId, migrateTo = newSessionId.takeIf { resp.ai.installed })
                val oldCapPrefix = "$deadSessionId|"
                val newCapPrefix = "$newSessionId|"
                capabilitiesCache.keys.filter { it.startsWith(oldCapPrefix) }.forEach { oldKey ->
                    capabilitiesCache.remove(oldKey)?.let { cap ->
                        capabilitiesCache[newCapPrefix + oldKey.removePrefix(oldCapPrefix)] = cap
                    }
                }
                conversationStore.migrateSessionId(deadSessionId, newSessionId)

                activeChatTelemetry?.let { tel ->
                    if (tel.sessionId == deadSessionId) {
                        activeChatTelemetry = tel.copy(sessionId = newSessionId)
                    }
                }

                // Dispose old native handle and emulator cleanly
                terminalHost.disposeSession(deadSessionId)
                terminalHost.getOrCreateEmulator(newSessionId, _preferences.value)
                runCatching { RustBridge.disconnect(deadSessionId) }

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

                fgsTimedOutInBackground = false
                _fgsTimeoutNotice.value = null
                syncLiveService()

                if (replacement.ai.installed) {
                    scope.launch { refreshAiDashboard(newSessionId, force = true) }
                }
            }.onFailure { err ->
                if (_sessions.value.none { it.matchesReconnectSource(deadSession) }) return@onFailure
                val hostKeyPrompt = RustBridge.parseHostKeyVerifyError(err.message)
                if (hostKeyPrompt != null && !silent) {
                    _pendingHostKeyPrompt.value = PendingHostKeyPrompt(
                        profile = profile,
                        initialCommand = null,
                        onConnected = {},
                        payload = hostKeyPrompt,
                        hostPortKey = hostPortKey,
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
        approvedFingerprint: String?,
        approvedScope: String? = null,
        account: AccountTerminal? = null,
        onConnected: (ActiveSession) -> Unit,
    ) {
        if (_connectingHostIds.value.contains(profile.id) && initialCommand == null && approvedFingerprint == null) return
        _bannerError.value = null
        _connectingHostIds.update { it + profile.id }

        scope.launch {
            val keyEntry = profile.keyId?.let { id -> _keys.value.find { it.id == id } }
            val privateKey = keyEntry?.privateKeyPem ?: profile.privateKeyInline
            val passphrase = keyEntry?.passphrase?.ifEmpty { profile.passphrase } ?: profile.passphrase
            val cmd = if (account == null) initialCommand ?: profile.startupCommand.trim().ifEmpty { null } else null
            val port = if (profile.port <= 0) 22 else profile.port
            val route = resolveJumpRoute(profile, _hosts.value, _sessions.value).getOrElse {
                _connectingHostIds.update { ids -> ids - profile.id }
                _bannerError.value = context.getString(io.github.zhengziyi0117.termkite.R.string.route_jump_unavailable)
                return@launch
            }
            val hostPortKey = route.trustScope
            if (approvedFingerprint != null && approvedScope != hostPortKey) {
                _connectingHostIds.update { ids -> ids - profile.id }
                _bannerError.value = context.getString(io.github.zhengziyi0117.termkite.R.string.route_jump_unavailable)
                return@launch
            }
            val expectedHostKey = _trustedHostKeys.value[hostPortKey]?.fingerprint
            if (account != null && !account.source.canOpenAccountTerminal(profile, _sessions.value, hostPortKey, expectedHostKey)) {
                _connectingHostIds.update { it - profile.id }
                _bannerError.value = context.getString(io.github.zhengziyi0117.termkite.R.string.accounts_changed)
                return@launch
            }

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
                accountTerminal = account?.arguments,
                jump = route.binding,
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

                val liveShellCount = _sessions.value.count { it.hostId == profile.id && it.connected }
                val session = ActiveSession(
                    sessionId = resp.sessionId,
                    hostId = profile.id,
                    verifiedFingerprint = resp.hostKeyFingerprint,
                    hostKeyScope = hostPortKey,
                    label = when {
                        liveShellCount > 0 -> "${profile.displayTitle} · ${liveShellCount + 1}"
                        else -> profile.displayTitle
                    },
                    address = profile.addressLine,
                    connected = true,
                    latencyMs = resp.latencyMs,
                    ai = resp.ai,
                )
                val staleDeadIds = _sessions.value
                    .filter { it.hostId == profile.id && !it.connected }
                    .map { it.sessionId }
                staleDeadIds.forEach { oldId ->
                    dashboardStore.remove(oldId, migrateTo = session.sessionId.takeIf { resp.ai.installed })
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

                if (resp.ai.installed) {
                    scope.launch { refreshAiDashboard(session.sessionId, force = true) }
                }

                withContext(Dispatchers.Main) { onConnected(session) }
            }.onFailure { err ->
                val hostKeyPrompt = RustBridge.parseHostKeyVerifyError(err.message)
                if (hostKeyPrompt != null && account != null) {
                    // Never resume an install or sign-in after a host key change.
                    _bannerError.value = context.getString(io.github.zhengziyi0117.termkite.R.string.accounts_changed)
                } else if (hostKeyPrompt != null) {
                    _pendingHostKeyPrompt.value = PendingHostKeyPrompt(
                        profile = profile,
                        initialCommand = initialCommand,
                        onConnected = onConnected,
                        payload = hostKeyPrompt,
                        hostPortKey = hostPortKey,
                    )
                } else {
                    _bannerError.value = err.message ?: "连接 ${profile.displayTitle} 失败"
                }
            }
        }
    }

    private val probingHosts = ConcurrentHashMap.newKeySet<Long>()

    suspend fun refreshAi(sessionId: Long) {
        if (!probingHosts.add(sessionId)) return
        try {
            val probe = withContext(Dispatchers.IO) { RustBridge.probeAi(sessionId) }
                .getOrElse { io.github.zhengziyi0117.termkite.nativecore.AiProbeDto(probeError = "probe_failed") }
            _sessions.update { list ->
                list.map { if (it.sessionId == sessionId) it.copy(ai = probe) else it }
            }
            if (probe.installed) {
                refreshAiDashboard(sessionId, force = true)
            } else {
                dashboardStore.remove(sessionId)
            }
        } finally {
            probingHosts.remove(sessionId)
        }
    }

    suspend fun refreshAiDashboard(sessionId: Long, force: Boolean = false): Result<AiDashboardDto> =
        dashboardStore.refresh(sessionId, force)

    private fun onDashboardApplied(sessionId: Long, dashboard: AiDashboardDto) {
        if (dashboard.running) {
            _sessions.update { list ->
                list.map { session ->
                    if (session.sessionId == sessionId && session.connected && !session.ai.installed) {
                        session.copy(ai = session.ai.copy(installed = true))
                    } else session
                }
            }
        }
        syncLiveService()
    }

    suspend fun fetchAiChatSnapshot(sessionId: Long, targetId: String): Result<AiChatSnapshotDto> =
        withContext(Dispatchers.IO) {
            RustBridge.aiChatSnapshot(sessionId, targetId).onFailure { err ->
                inspectSessionAfterRpcFailure(sessionId, err.message)
            }
        }

    /** Notification decisions must re-read the exact current request from the host, not the chat cache. */
    internal suspend fun fetchLiveApprovalReview(sessionId: Long, targetId: String): Result<AiChatSnapshotDto> =
        withContext(Dispatchers.IO) { RustBridge.liveApprovalReview(sessionId, targetId) }

    internal suspend fun peekAiChatSnapshot(
        sessionId: Long,
        targetId: String,
        afterRevision: Long,
    ): AiChatSnapshotDto? = withContext(Dispatchers.IO) {
        RustBridge.peekAiChatSnapshot(sessionId, targetId, afterRevision)
    }

    suspend fun discoverAiAgentCapabilities(
        sessionId: Long,
        agentKind: String,
        cwd: String,
        forceRefresh: Boolean = false,
    ): Result<AgentCapabilitiesDto> = withContext(Dispatchers.IO) {
        val key = "$sessionId|${agentKind.lowercase()}|$cwd"
        if (!forceRefresh) {
            capabilitiesCache[key]?.let { cached ->
                val staleAgy = ModelCatalogGrouper.isAgyAgent(agentKind) &&
                    cached.cliVersion.isBlank() &&
                    cached.quotas.isEmpty() &&
                    !cached.orchestrator.supportsRoleConfig
                if (!staleAgy) {
                    return@withContext Result.success(cached)
                }
            }
        }
        val res = RustBridge.aiAgentCapabilities(sessionId, agentKind, cwd)
        res.onSuccess { caps -> capabilitiesCache[key] = caps }
        res
    }

    suspend fun reloadAiSession(
        sessionId: Long,
        targetId: String,
        model: String = "",
        permissionMode: String = "",
    ): Result<ReloadSessionResultDto> = withContext(Dispatchers.IO) {
        RustBridge.aiReloadSession(sessionId, targetId, model, permissionMode)
    }

    fun rememberAcpConfig(hostId: String, harness: String, context: ChatContextInfoDto) {
        val current = _preferences.value.acpSavedConfigs
        val next = AcpConfigMemory.put(current, hostId, harness, context)
        if (next != current) {
            updatePreferences {
                it.copy(acpSavedConfigs = AcpConfigMemory.put(it.acpSavedConfigs, hostId, harness, context))
            }
        }
    }

    fun clearAcpConfig(hostId: String, harness: String) {
        val current = _preferences.value.acpSavedConfigs
        val next = AcpConfigMemory.clear(current, hostId, harness)
        if (next != current) {
            updatePreferences {
                it.copy(acpSavedConfigs = AcpConfigMemory.clear(it.acpSavedConfigs, hostId, harness))
            }
        }
    }

    suspend fun setAgyOrchestratorConfig(
        sessionId: Long,
        planner: String,
        executor: String,
    ): Result<io.github.zhengziyi0117.termkite.nativecore.OrchestratorConfigDto> = withContext(Dispatchers.IO) {
        val res = RustBridge.aiSetAgyOrchestrator(sessionId, planner, executor)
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

    suspend fun sendAiInput(sessionId: Long, targetId: String, text: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.aiSendInput(sessionId, targetId, text)
        }

    // Keep the one write alive if the chat closes. Only its UI acknowledgement is cancellable.
    fun sendCodexModelChange(sessionId: Long, targetId: String, change: CodexModelChange) =
        scope.async { sendAiInput(sessionId, targetId, change.command) }

    // Keep the single reset command alive if the user leaves the screen before it acknowledges.
    fun sendSessionReset(sessionId: Long, targetId: String, command: String) =
        scope.async { sendAiInput(sessionId, targetId, command) }

    internal fun handoffIsCurrent(session: ActiveSession, sourceId: String): Boolean =
        activeAiConversationKey.value == ConversationKeys.memoryKey(session.sessionId, sourceId) &&
            sessions.value.any { it.connected && it.sessionId == session.sessionId && it.hostId == session.hostId }

    // A confirmed handoff survives closing the sheet. Never replay it as a normal chat message.
    internal fun sendHandoff(session: ActiveSession, request: AiHandoffRequest) = scope.async {
        if (!handoffIsCurrent(session, request.sourceId)) {
            return@async Result.failure<Unit>(IllegalStateException("Handoff source changed"))
        }
        RustBridge.aiSendHandoff(session.sessionId, request)
    }

    internal fun sendAiConsult(session: ActiveSession, request: AiConsultRequest) = scope.async {
        // A consultation starts on the current Codex thread. The peer never becomes the active target.
        if (!handoffIsCurrent(session, request.targetId)) {
            return@async Result.failure<Unit>(IllegalStateException("Consultation target changed"))
        }
        RustBridge.aiSendConsult(session.sessionId, request).onSuccess {
            scope.launch { refreshAiDashboard(session.sessionId, force = true) }
        }
    }

    fun setActiveAiConversation(sessionId: Long?, targetId: String?) {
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
    fun sendAiPromptReliable(
        sessionId: Long,
        hostId: String,
        targetId: String,
        text: String,
        trackOptimistic: Boolean = true,
        onAccepted: suspend () -> Unit = {},
        onUntrackedFailure: ((String) -> Unit)? = null,
        images: List<String> = emptyList(),
    ) {
        conversationStore.dispatchPromptOnce(
            scope = scope,
            sessionId = sessionId,
            hostId = hostId,
            targetId = targetId,
            text = text,
            trackOptimistic = trackOptimistic,
            images = images,
            sendAction = { sid, tid, body -> RustBridge.aiSendInput(sid, tid, body, images) },
            onAccepted = {
                delay(550)
                runCatching { refreshAiDashboard(sessionId, force = true) }
                onAccepted()
            },
            onReconcileRequested = {
                delay(650)
                RustBridge.aiChatSnapshot(sessionId, targetId).onSuccess { snap ->
                    conversationStore.reconcileWithRemote(
                        sessionId,
                        targetId,
                        snap.messages,
                        snap.queuedPrompts.map { it.text },
                    )
                }
            },
            onUntrackedFailure = { msg ->
                if (onUntrackedFailure != null) onUntrackedFailure(msg) else _bannerError.value = msg
            },
        )
    }

    fun sendAiPromptAfterDelay(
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
            sendAiPromptReliable(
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
        sendAiPromptReliable(sessionId, hostId, targetId, targetMsg.text, trackOptimistic = true, images = targetMsg.images)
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

    fun reconcileOutgoingMessages(
        sessionId: Long,
        targetId: String,
        remoteMessages: List<ChatMessageDto>,
        remoteQueuedTexts: List<String> = emptyList(),
    ) {
        conversationStore.reconcileWithRemote(sessionId, targetId, remoteMessages, remoteQueuedTexts)
    }

    suspend fun cancelAiTurn(sessionId: Long, targetId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.aiCancelTurn(sessionId, targetId)
        }

    suspend fun cancelQueuedPrompt(
        sessionId: Long,
        targetId: String,
        queuedId: String,
    ): Result<CancelQueuedPromptResultDto> =
        withContext(Dispatchers.IO) {
            RustBridge.aiCancelQueuedPrompt(sessionId, targetId, queuedId)
        }

    suspend fun createAiSession(sessionId: Long, request: AiLaunchRequest): Result<AiItemDto> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.createAiSession(sessionId, request)
            if (res.isSuccess) {
                refreshAiDashboard(sessionId, force = true)
            }
            res
        }

    suspend fun killAiItem(sessionId: Long, targetId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.aiKillItem(sessionId, targetId)
            if (res.isSuccess) {
                refreshAiDashboard(sessionId, force = true)
            }
            res
        }

    internal suspend fun aiAccounts(session: ActiveSession, request: String?) = withContext(Dispatchers.IO) {
        RustBridge.aiAccounts(session.sessionId, request ?: """{"action":"list"}""").also {
            if (request != null) {
                // All shells for the same SSH login share the CLI default, even if the reply was lost.
                val ids = _sessions.value.filter { it.hostId == session.hostId && it.address == session.address }
                    .map { it.sessionId.toString() }.toSet()
                capabilitiesCache.keys.removeAll { key -> key.substringBefore('|') in ids }
            }
        }
    }

    internal fun openAccountTerminal(session: ActiveSession, login: AccountLogin, onOpened: () -> Unit): Boolean {
        val host = _hosts.value.singleOrNull { it.id == session.hostId && it.addressLine == session.address }
            ?: return false
        if (host.id in _connectingHostIds.value) return false
        val route = resolveJumpRoute(host, _hosts.value, _sessions.value).getOrNull() ?: return false
        val key = _trustedHostKeys.value[route.trustScope]?.fingerprint
        if (!session.canOpenAccountTerminal(host, _sessions.value, route.trustScope, key)) return false
        val account = AccountTerminal(session, login.arguments() ?: return false)
        connectInternal(host, initialCommand = null, approvedFingerprint = null, account = account) { onOpened() }
        return true
    }

    fun openProjectTerminal(session: ActiveSession, targetId: String? = null, onOpened: () -> Unit) {
        val host = _hosts.value.find { it.id == session.hostId } ?: return
        val targetCwd = targetId?.let { tid ->
            aiDashboards.value[session.sessionId]?.items?.find { it.id == tid }?.cwd
        }?.trim().orEmpty()
        val cmd = if (targetCwd.isNotEmpty() && targetCwd != "~") {
            "cd ${shellQuote(targetCwd)} && exec \"\${SHELL:-/bin/sh}\" -l"
        } else {
            null
        }
        connect(host, initialCommand = cmd) { onOpened() }
    }

    suspend fun fetchAiGitDiff(sessionId: Long, cwd: String): Result<GitDiffSnapshotDto> =
        withContext(Dispatchers.IO) {
            RustBridge.aiGitDiff(sessionId, cwd)
        }

    suspend fun listAiHistorySessions(
        sessionId: Long,
        agentKind: String,
        cwd: String,
    ): Result<List<HistorySessionDto>> = withContext(Dispatchers.IO) {
        RustBridge.aiListHistory(sessionId, agentKind, cwd)
    }

    suspend fun runAiHarnessQuery(
        sessionId: Long,
        agentKind: String,
        queryKind: String,
        cwd: String,
    ): Result<HarnessQueryResultDto> = withContext(Dispatchers.IO) {
        RustBridge.aiHarnessQuery(sessionId, agentKind, queryKind, cwd)
    }

    suspend fun respondAiApproval(
        sessionId: Long,
        targetId: String,
        requestId: String,
        decision: String,
        message: String = "",
    ): Result<ApprovalDecisionResultDto> = withContext(Dispatchers.IO) {
        val res = RustBridge.aiRespondApproval(sessionId, targetId, requestId, decision, message)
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
                    RustBridge.sftpDownloadPreview(
                        sessionId,
                        remotePath,
                        temp.absolutePath,
                        RemotePreviewLimits.IMAGE_MAX_BYTES,
                    ).getOrThrow()
                    decodeSafeThumbnail(temp, 1440) ?: error("无法解码远端图片")
                } finally {
                    temp.delete()
                }
            }
        }

    suspend fun sftpStagePreviewFile(
        sessionId: Long,
        remotePath: String,
        maxBytes: Long = RemotePreviewLimits.PDF_MAX_BYTES,
        bucket: String = "inline",
    ): Result<StagedRemotePreview> =
        withContext(Dispatchers.IO) {
            runCatching {
                RemotePreviewCache.pruneStaleFiles(context)
                val target = RemotePreviewCache.allocateStagedFile(context, remotePath, bucket)
                try {
                    val meta = RustBridge.sftpDownloadPreview(
                        sessionId = sessionId,
                        remotePath = remotePath,
                        localPath = target.absolutePath,
                        maxBytes = maxBytes,
                    ).getOrThrow()
                    StagedRemotePreview(file = target, meta = meta)
                } catch (e: Throwable) {
                    RemotePreviewCache.deleteStagedFile(context, target)
                    throw e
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
        dashboardStore.remove(sessionId)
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
        dashboardStore.clear()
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

    fun setPreviewUpdates(enabled: Boolean) = updateManager.setPreviewUpdates(enabled)

    fun checkForUpdatesManual() = updateManager.checkForUpdates(manual = true)

    fun downloadUpdate(release: AppReleaseInfo) = updateManager.downloadUpdate(release)

    fun cancelUpdateDownload() = updateManager.cancelDownload()

    fun dismissUpdatePrompt() = updateManager.dismissAutoPrompt()

    fun ignoreUpdateRelease(tagName: String) = updateManager.ignoreRelease(tagName)

    private fun syncLiveService() {
        val state = LiveIslandSelector.select(
            liveSessions = _sessions.value,
            activeSessionId = _activeSessionId.value,
            dashboards = aiDashboards.value,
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
