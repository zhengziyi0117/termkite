package io.github.zhengziyi0117.termkite.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ConnectRequestDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrOutputDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.nativecore.SftpDirListingDto
import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.service.LiveIslandState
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
import java.io.File

data class ChatAttachment(
    val id: String,
    val displayName: String,
    val remotePath: String,
    val sizeBytes: Long = 0L,
    val isImage: Boolean = false,
    val isRemoteRef: Boolean = false,
    val thumbnail: Bitmap? = null,
)

enum class OutgoingMessageState {
    SENDING,
    SENT_PENDING_SYNC,
    FAILED,
}

data class PendingOutgoingMessage(
    val id: String,
    val text: String,
    val state: OutgoingMessageState = OutgoingMessageState.SENDING,
    val error: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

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

    private val _herdrDashboards = MutableStateFlow<Map<Long, HerdrDashboardDto>>(emptyMap())
    val herdrDashboards: StateFlow<Map<Long, HerdrDashboardDto>> = _herdrDashboards.asStateFlow()

    // Persisted UI state so switching tabs / leaving chat never loses active conversation, typing drafts, or outgoing prompts
    private val _activeHerdrConversationKey = MutableStateFlow<String?>(null)
    val activeHerdrConversationKey: StateFlow<String?> = _activeHerdrConversationKey.asStateFlow()

    private val _chatDrafts = MutableStateFlow(store.loadChatDrafts())
    val chatDrafts: StateFlow<Map<String, String>> = _chatDrafts.asStateFlow()

    private val _chatPendingAttachments = MutableStateFlow<Map<String, List<ChatAttachment>>>(emptyMap())
    val chatPendingAttachments: StateFlow<Map<String, List<ChatAttachment>>> = _chatPendingAttachments.asStateFlow()

    private val _outgoingMessages = MutableStateFlow<Map<String, List<PendingOutgoingMessage>>>(emptyMap())
    val outgoingMessages: StateFlow<Map<String, List<PendingOutgoingMessage>>> = _outgoingMessages.asStateFlow()

    private val capabilitiesCache = java.util.concurrent.ConcurrentHashMap<String, AgentCapabilitiesDto>()

    private data class ActiveChatLiveTelemetry(
        val sessionId: Long,
        val itemId: String,
        val agentKind: String,
        val title: String,
        val status: String,
        val statusMessage: String,
        val contextPercent: Int,
    )

    @Volatile
    private var activeChatTelemetry: ActiveChatLiveTelemetry? = null

    init {
        startHealthLoop()
    }

    private fun startHealthLoop() {
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(4_000)
                tick += 1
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
                // Keep Dynamic Island / Live Updates synced with background Herdr AI tasks every ~8s
                if (tick % 2 == 0 && _preferences.value.liveNotificationEnabled) {
                    updated.filter { it.connected && it.herdr.installed }.distinctBy { it.hostId }.forEach { s ->
                        runCatching { refreshHerdrDashboard(s.sessionId) }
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
        onConnected: (ActiveSession) -> Unit = {},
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

                // Immediately capture structured Herdr data in the background if installed.
                if (resp.herdr.installed) {
                    scope.launch { refreshHerdrDashboard(session.sessionId) }
                }

                withContext(Dispatchers.Main) { onConnected(session) }
            }.onFailure { err ->
                _bannerError.value = err.message ?: "连接 ${profile.displayTitle} 失败"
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
                    refreshHerdrDashboard(sessionId)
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

    suspend fun refreshHerdrDashboard(sessionId: Long): Result<HerdrDashboardDto> = withContext(Dispatchers.IO) {
        val result = RustBridge.herdrDashboard(sessionId)
        result.onSuccess { dash ->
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
        result
    }

    suspend fun fetchHerdrChatSnapshot(sessionId: Long, targetId: String): Result<HerdrChatSnapshotDto> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrChatSnapshot(sessionId, targetId)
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

    suspend fun readHerdrOutput(sessionId: Long, targetId: String, lines: Int = 250): Result<HerdrOutputDto> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrReadOutput(sessionId, targetId, lines)
        }

    suspend fun sendHerdrInput(sessionId: Long, targetId: String, text: String, submit: Boolean = true): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrSendInput(sessionId, targetId, text, submit)
        }

    fun setActiveHerdrConversation(conversationKey: String?) {
        _activeHerdrConversationKey.value = conversationKey
    }

    fun updateChatDraft(itemId: String, text: String) {
        _chatDrafts.update { current ->
            val next = if (text.isEmpty()) current - itemId else current + (itemId to text)
            if (next != current) {
                store.saveChatDrafts(next)
            }
            next
        }
    }

    fun addChatAttachment(itemId: String, attachment: ChatAttachment) {
        _chatPendingAttachments.update { current ->
            val list = current[itemId].orEmpty() + attachment
            current + (itemId to list)
        }
    }

    fun removeChatAttachment(itemId: String, attachmentId: String) {
        _chatPendingAttachments.update { current ->
            val list = current[itemId].orEmpty().filterNot { it.id == attachmentId }
            if (list.isEmpty()) current - itemId else current + (itemId to list)
        }
    }

    fun clearChatAttachments(itemId: String) {
        _chatPendingAttachments.update { it - itemId }
    }

    /**
     * Dispatches a prompt inside SessionManager's long-lived IO scope so switching tabs,
     * navigating back, or backgrounding the app NEVER cancels an in-flight SSH RPC.
     */
    fun sendHerdrPromptReliable(
        sessionId: Long,
        targetId: String,
        text: String,
        trackOptimistic: Boolean = true,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val msgId = "out-${System.currentTimeMillis()}-${java.util.UUID.randomUUID().toString().take(6)}"
        if (trackOptimistic) {
            _outgoingMessages.update { current ->
                val list = current[targetId].orEmpty() + PendingOutgoingMessage(
                    id = msgId,
                    text = clean,
                    state = OutgoingMessageState.SENDING,
                )
                current + (targetId to list)
            }
        }
        scope.launch {
            var res = RustBridge.herdrSendInput(sessionId, targetId, clean, true)
            if (res.isFailure) {
                // Single automatic retry for transient SSH/Herdr hiccups
                delay(700)
                res = RustBridge.herdrSendInput(sessionId, targetId, clean, true)
            }
            if (res.isSuccess) {
                if (trackOptimistic) {
                    _outgoingMessages.update { current ->
                        val updated = current[targetId].orEmpty().map { m ->
                            if (m.id == msgId) m.copy(state = OutgoingMessageState.SENT_PENDING_SYNC, error = null) else m
                        }
                        if (updated.isEmpty()) current - targetId else current + (targetId to updated)
                    }
                }
                delay(550)
                runCatching { refreshHerdrDashboard(sessionId) }
            } else {
                val errMsg = res.exceptionOrNull()?.message ?: "网络或连接异常"
                if (trackOptimistic) {
                    _outgoingMessages.update { current ->
                        val updated = current[targetId].orEmpty().map { m ->
                            if (m.id == msgId) m.copy(state = OutgoingMessageState.FAILED, error = errMsg) else m
                        }
                        if (updated.isEmpty()) current - targetId else current + (targetId to updated)
                    }
                } else {
                    _bannerError.value = "发送失败：$errMsg"
                }
            }
        }
    }

    fun retryOutgoingMessage(sessionId: Long, targetId: String, msgId: String) {
        val targetMsg = _outgoingMessages.value[targetId].orEmpty().find { it.id == msgId } ?: return
        dismissOutgoingMessage(targetId, msgId)
        sendHerdrPromptReliable(sessionId, targetId, targetMsg.text, trackOptimistic = true)
    }

    fun dismissOutgoingMessage(targetId: String, msgId: String) {
        _outgoingMessages.update { current ->
            val next = current[targetId].orEmpty().filterNot { it.id == msgId }
            if (next.isEmpty()) current - targetId else current + (targetId to next)
        }
    }

    fun reconcileOutgoingMessages(targetId: String, remoteMessages: List<ChatMessageDto>) {
        val existing = _outgoingMessages.value[targetId].orEmpty()
        if (existing.isEmpty()) return
        val now = System.currentTimeMillis()
        val recentUserTexts = remoteMessages.takeLast(12).filter { it.role == "user" }.map { it.text }
        val filtered = existing.filter { pending ->
            when (pending.state) {
                OutgoingMessageState.SENDING, OutgoingMessageState.FAILED -> true
                OutgoingMessageState.SENT_PENDING_SYNC -> {
                    val needle = pending.text.lines().firstOrNull { it.isNotBlank() }?.take(28)?.trim().orEmpty()
                    val matched = needle.isNotEmpty() && recentUserTexts.any { it.contains(needle) }
                    val expiredSlash = pending.text.startsWith("/") && (now - pending.createdAtMs) > 6_000L
                    val expiredNormal = (now - pending.createdAtMs) > 45_000L
                    !(matched || expiredSlash || expiredNormal)
                }
            }
        }
        if (filtered.size != existing.size) {
            _outgoingMessages.update { current ->
                if (filtered.isEmpty()) current - targetId else current + (targetId to filtered)
            }
        }
    }

    suspend fun sendHerdrKeys(sessionId: Long, targetId: String, keys: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.herdrSendKeys(sessionId, targetId, keys)
        }

    suspend fun runHerdrItem(sessionId: Long, name: String, command: String, cwd: String): Result<String> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.herdrRunItem(sessionId, name, command, cwd)
            if (res.isSuccess) {
                refreshHerdrDashboard(sessionId)
            }
            res
        }

    suspend fun killHerdrItem(sessionId: Long, targetId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val res = RustBridge.herdrKillItem(sessionId, targetId)
            if (res.isSuccess) {
                refreshHerdrDashboard(sessionId)
            }
            res
        }

    fun attachHerdrInNewTab(session: ActiveSession, targetId: String? = null, onOpened: () -> Unit) {
        val host = _hosts.value.find { it.id == session.hostId } ?: return
        val isHerdrServer = session.herdr.backend == "herdr" || session.herdr.binaryPath.endsWith("/herdr")
        val bin = shellQuote(session.herdr.binaryPath.ifBlank { if (isHerdrServer) "herdr" else "hc" })
        val cmd = if (isHerdrServer) {
            if (!targetId.isNullOrBlank()) "$bin agent attach ${shellQuote(targetId)} || $bin" else bin
        } else {
            if (!targetId.isNullOrBlank()) "$bin attach ${shellQuote(targetId)}" else "$bin attach"
        }
        connect(host, initialCommand = cmd, isHerdrTab = true) { onOpened() }
    }

    // --- Native SFTP Operations ---

    suspend fun sftpListDir(sessionId: Long, path: String): Result<SftpDirListingDto> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpListDir(sessionId, path)
        }

    suspend fun sftpReadText(sessionId: Long, path: String): Result<SftpFileContentDto> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpReadText(sessionId, path)
        }

    suspend fun sftpWriteText(sessionId: Long, path: String, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            RustBridge.sftpWriteText(sessionId, path, content)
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
            // Create upload dir if it doesn't already exist; ignore error if present.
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

            val temp = File.createTempFile("chat_att_", "_$finalName", context.cacheDir)
            try {
                context.contentResolver.openInputStream(srcUri)?.use { inp ->
                    temp.outputStream().use { out -> inp.copyTo(out) }
                } ?: error("无法读取所选本地文件")

                val bytes = RustBridge.sftpUploadFile(sessionId, temp.absolutePath, remotePath).getOrThrow()
                val thumb = if (isImage) decodeSafeThumbnail(temp, 160) else null
                ChatAttachment(
                    id = "att_$stamp",
                    displayName = rawName ?: finalName,
                    remotePath = remotePath,
                    sizeBytes = bytes,
                    isImage = isImage,
                    isRemoteRef = false,
                    thumbnail = thumb,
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
        scope.launch {
            RustBridge.disconnect(sessionId)
        }
        _sessions.update { list -> list.filterNot { it.sessionId == sessionId } }
        _herdrDashboards.update { it - sessionId }
        if (_activeSessionId.value == sessionId) {
            _activeSessionId.value = _sessions.value.lastOrNull()?.sessionId
        }
        syncLiveService()
    }

    fun disconnectAll() {
        val ids = _sessions.value.map { it.sessionId }
        _sessions.value = emptyList()
        _herdrDashboards.value = emptyMap()
        _activeSessionId.value = null
        syncLiveService()
        scope.launch {
            ids.forEach { RustBridge.disconnect(it) }
        }
    }

    fun reportActiveChatLiveState(
        sessionId: Long,
        itemId: String,
        agentKind: String,
        title: String,
        status: String,
        statusMessage: String,
        contextPercent: Int,
    ) {
        val next = ActiveChatLiveTelemetry(
            sessionId = sessionId,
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

    fun clearActiveChatLiveState(itemId: String) {
        if (activeChatTelemetry?.itemId == itemId) {
            activeChatTelemetry = null
            syncLiveService()
        }
    }

    fun previewLiveIsland(state: LiveIslandState?) {
        if (state == null) {
            syncLiveService()
        } else {
            SshForegroundService.update(
                context = context,
                enabled = true,
                state = state.copy(isPreview = true),
            )
        }
    }

    private fun syncLiveService() {
        val liveSessions = _sessions.value.filter { it.connected }
        val active = liveSessions.find { it.sessionId == _activeSessionId.value } ?: liveSessions.firstOrNull()
        if (active == null) {
            activeChatTelemetry = null
            SshForegroundService.update(
                context = context,
                enabled = false,
                state = null,
            )
            return
        }

        val liveIds = liveSessions.map { it.sessionId }.toSet()
        val allAgents = _herdrDashboards.value
            .filterKeys { it in liveIds }
            .values
            .flatMap { it.items }
            .filter { it.isAgent }

        val chat = activeChatTelemetry?.takeIf { it.sessionId in liveIds }
        val waitingItem = allAgents.firstOrNull { it.status == "waiting" }
        val workingItem = allAgents.firstOrNull { it.status == "working" }
        val fallbackAgent = allAgents.firstOrNull()

        val state = when {
            chat != null && chat.status == "waiting" -> LiveIslandState(
                hostTitle = active.label,
                subtitle = active.address,
                sessionCount = liveSessions.size,
                latencyMs = active.latencyMs ?: -1L,
                agentKind = chat.agentKind,
                agentTitle = chat.title,
                agentStatus = "waiting",
                agentStatusMessage = chat.statusMessage,
                contextPercent = chat.contextPercent,
                activeAgentCount = allAgents.size,
            )
            waitingItem != null -> LiveIslandState(
                hostTitle = active.label,
                subtitle = active.address,
                sessionCount = liveSessions.size,
                latencyMs = active.latencyMs ?: -1L,
                agentKind = waitingItem.agentKind,
                agentTitle = waitingItem.title.ifBlank { waitingItem.name },
                agentStatus = "waiting",
                agentStatusMessage = waitingItem.statusMessage,
                contextPercent = waitingItem.progress ?: -1,
                activeAgentCount = allAgents.size,
            )
            chat != null -> LiveIslandState(
                hostTitle = active.label,
                subtitle = active.address,
                sessionCount = liveSessions.size,
                latencyMs = active.latencyMs ?: -1L,
                agentKind = chat.agentKind,
                agentTitle = chat.title,
                agentStatus = chat.status,
                agentStatusMessage = chat.statusMessage,
                contextPercent = chat.contextPercent,
                activeAgentCount = allAgents.size,
            )
            workingItem != null -> LiveIslandState(
                hostTitle = active.label,
                subtitle = active.address,
                sessionCount = liveSessions.size,
                latencyMs = active.latencyMs ?: -1L,
                agentKind = workingItem.agentKind,
                agentTitle = workingItem.title.ifBlank { workingItem.name },
                agentStatus = "working",
                agentStatusMessage = workingItem.statusMessage,
                contextPercent = workingItem.progress ?: -1,
                activeAgentCount = allAgents.size,
            )
            fallbackAgent != null -> LiveIslandState(
                hostTitle = active.label,
                subtitle = active.address,
                sessionCount = liveSessions.size,
                latencyMs = active.latencyMs ?: -1L,
                agentKind = fallbackAgent.agentKind,
                agentTitle = fallbackAgent.title.ifBlank { fallbackAgent.name },
                agentStatus = fallbackAgent.status,
                agentStatusMessage = fallbackAgent.statusMessage,
                contextPercent = fallbackAgent.progress ?: -1,
                activeAgentCount = allAgents.size,
            )
            else -> LiveIslandState(
                hostTitle = active.label,
                subtitle = active.address,
                sessionCount = liveSessions.size,
                latencyMs = active.latencyMs ?: -1L,
            )
        }

        SshForegroundService.update(
            context = context,
            enabled = _preferences.value.liveNotificationEnabled,
            state = state,
        )
    }

    private fun shellQuote(v: String): String = "'${v.replace("'", "'\"'\"'")}'"
}
