package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import kotlinx.serialization.Serializable

@Serializable
data class AcpSavedConfig(
    val model: String = "",
    val permissionMode: String = "",
    val sessionOptions: Map<String, String> = emptyMap(),
)

/**
 * Per-(host, ACP client) memory of last confirmed model, ordinary permission mode, and extra
 * session options. Dangerous / YOLO modes are never stored or auto-inherited across sessions.
 */
object AcpConfigMemory {
    private const val MAX_ENTRIES = 64
    private const val MAX_OPTIONS = 16
    private const val MAX_FIELD_LEN = 256

    fun isAcpHarness(harness: String): Boolean {
        val clean = harness.trim()
        return clean.equals("agy", ignoreCase = true) ||
            clean.equals("cursor", ignoreCase = true) ||
            AgentHarness.isAcpProvider(clean)
    }

    fun supportsDangerousMode(harness: String): Boolean {
        val clean = harness.trim()
        return clean.equals("agy", ignoreCase = true) ||
            clean.equals("cursor", ignoreCase = true)
    }

    fun isDangerousPermissionMode(rawMode: String): Boolean =
        when (rawMode.trim().lowercase().replace("_", "-")) {
            "yolo", "bypass", "bypasspermissions", "never" -> true
            else -> false
        }

    fun storageKey(hostId: String, harness: String): String? {
        val h = hostId.trim()
        val a = harness.trim()
        if (h.isEmpty() || !isAcpHarness(a)) return null
        val normHarness = if (AgentHarness.isAcpProvider(a)) a else a.lowercase()
        return "$h::$normHarness"
    }

    private fun validKey(raw: String): Boolean =
        raw.length in 1..MAX_FIELD_LEN &&
            raw.none { it.isWhitespace() || it.isISOControl() } &&
            !raw.equals("model", ignoreCase = true) &&
            !raw.equals("mode", ignoreCase = true)

    private fun validValue(raw: String): Boolean =
        raw.length in 1..MAX_FIELD_LEN &&
            raw == raw.trim() &&
            raw.none(Char::isISOControl)

    fun extractFromContext(
        context: ChatContextInfoDto,
        previous: AcpSavedConfig? = null,
    ): AcpSavedConfig? {
        val rawModel = context.model.trim()
        val model = rawModel.takeIf {
            it.isNotEmpty() &&
                !it.startsWith("-") &&
                validValue(it) &&
                !ModelCatalogGrouper.isInternalWorkerModel(it)
        } ?: previous?.model.orEmpty()

        val rawMode = context.permissionMode.trim()
        val prevSafeMode = previous?.permissionMode.orEmpty()
            .takeUnless(::isDangerousPermissionMode).orEmpty()
        val permissionMode = when {
            rawMode.isNotEmpty() &&
                !isDangerousPermissionMode(rawMode) &&
                !rawMode.startsWith("-") &&
                validValue(rawMode) -> rawMode
            else -> prevSafeMode
        }

        val extractedOptions = LinkedHashMap<String, String>()
        if (context.sessionOptions.isNotEmpty()) {
            for (opt in context.sessionOptions) {
                if (extractedOptions.size >= MAX_OPTIONS) break
                if (!validKey(opt.id)) continue
                if (opt.category.equals("model", ignoreCase = true) ||
                    opt.category.equals("mode", ignoreCase = true)
                ) {
                    continue
                }
                val value = opt.currentValue
                if (!validValue(value)) continue
                extractedOptions[opt.id] = value
            }
        }
        val sessionOptions = if (context.sessionOptions.isNotEmpty()) {
            extractedOptions
        } else {
            previous?.sessionOptions.orEmpty().filter { (k, v) -> validKey(k) && validValue(v) }
        }

        if (model.isEmpty() && permissionMode.isEmpty() && sessionOptions.isEmpty()) {
            return null
        }
        return AcpSavedConfig(
            model = model,
            permissionMode = permissionMode,
            sessionOptions = sessionOptions,
        )
    }

    fun get(
        existing: Map<String, AcpSavedConfig>,
        hostId: String,
        harness: String,
    ): AcpSavedConfig? {
        val key = storageKey(hostId, harness) ?: return null
        val saved = existing[key] ?: return null
        val safeMode = saved.permissionMode.takeUnless(::isDangerousPermissionMode).orEmpty()
        val clean = saved.copy(
            permissionMode = safeMode,
            sessionOptions = saved.sessionOptions.filter { (k, v) -> validKey(k) && validValue(v) },
        )
        return clean.takeIf {
            it.model.isNotBlank() || it.permissionMode.isNotBlank() || it.sessionOptions.isNotEmpty()
        }
    }

    fun put(
        existing: Map<String, AcpSavedConfig>,
        hostId: String,
        harness: String,
        context: ChatContextInfoDto,
    ): Map<String, AcpSavedConfig> {
        val key = storageKey(hostId, harness) ?: return existing
        val previous = existing[key]?.let {
            it.copy(permissionMode = it.permissionMode.takeUnless(::isDangerousPermissionMode).orEmpty())
        }
        val next = extractFromContext(context, previous) ?: return existing
        if (existing[key] == next) return existing
        val updated = LinkedHashMap<String, AcpSavedConfig>(existing.size + 1)
        for ((k, v) in existing) {
            if (k != key) updated[k] = v
        }
        updated[key] = next
        while (updated.size > MAX_ENTRIES) {
            val oldest = updated.keys.firstOrNull() ?: break
            updated.remove(oldest)
        }
        return updated
    }

    fun clear(
        existing: Map<String, AcpSavedConfig>,
        hostId: String,
        harness: String,
    ): Map<String, AcpSavedConfig> {
        val key = storageKey(hostId, harness) ?: return existing
        if (key !in existing) return existing
        return existing - key
    }

    fun pruneHost(
        existing: Map<String, AcpSavedConfig>,
        hostId: String,
    ): Map<String, AcpSavedConfig> {
        if (hostId.isBlank() || existing.isEmpty()) return existing
        val prefix = "$hostId::"
        val filtered = existing.filterKeys { !it.startsWith(prefix) }
        return if (filtered.size == existing.size) existing else filtered
    }

    fun applyToLaunchRequest(
        request: AiLaunchRequest,
        saved: AcpSavedConfig?,
    ): AiLaunchRequest {
        if (saved == null ||
            !isAcpHarness(request.harness) ||
            request.resumeSessionId.isNotBlank() ||
            request.continueLast
        ) {
            return request
        }
        val model = request.model.ifBlank {
            saved.model.takeIf { !it.startsWith("-") && validValue(it) }.orEmpty()
        }
        val requestedMode = request.permissionMode.trim()
        val savedSafeMode = saved.permissionMode.trim()
            .takeIf { it.isNotEmpty() && !isDangerousPermissionMode(it) && !it.startsWith("-") && validValue(it) }
            .orEmpty()
        val permissionMode = when {
            requestedMode.isNotEmpty() && !requestedMode.equals("default", ignoreCase = true) -> requestedMode
            savedSafeMode.isNotEmpty() -> savedSafeMode
            else -> requestedMode.ifBlank { "default" }
        }
        val sessionOptions = if (request.sessionOptions.isNotEmpty()) {
            request.sessionOptions
        } else {
            saved.sessionOptions
                .entries
                .filter { (k, v) -> validKey(k) && validValue(v) }
                .take(MAX_OPTIONS)
                .associate { it.key to it.value }
        }
        return request.copy(
            model = model,
            permissionMode = permissionMode,
            sessionOptions = sessionOptions,
        )
    }

    fun summaryParts(
        saved: AcpSavedConfig?,
        formatMode: (String) -> String,
    ): List<String> {
        if (saved == null) return emptyList()
        val parts = mutableListOf<String>()
        if (saved.model.isNotBlank()) parts += saved.model
        if (saved.permissionMode.isNotBlank() &&
            !saved.permissionMode.equals("default", ignoreCase = true) &&
            !isDangerousPermissionMode(saved.permissionMode)
        ) {
            parts += formatMode(saved.permissionMode)
        }
        saved.sessionOptions.values.take(2).forEach { value ->
            if (value.isNotBlank()) parts += value
        }
        return parts
    }
}
