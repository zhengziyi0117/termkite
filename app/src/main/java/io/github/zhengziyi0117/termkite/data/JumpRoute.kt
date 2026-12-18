package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.JumpBindingDto
import java.security.MessageDigest
import java.util.Locale

internal data class JumpRoute(val binding: JumpBindingDto?, val trustScope: String)

// Resolve saved profile IDs only against a live, verified chain; never try a direct connection on miss.
internal fun resolveJumpRoute(target: HostProfile, saved: List<HostProfile>, live: List<ActiveSession>): Result<JumpRoute> = runCatching {
    val byId = saved.associateBy { it.id }
    fun route(host: HostProfile, seen: Set<String>): JumpRoute {
        require(host.id !in seen && seen.size <= 3)
        val endpoint = "${host.host.trim().lowercase(Locale.ROOT)}:${if (host.port <= 0) 22 else host.port}"
        val via = host.jumpHostId ?: return JumpRoute(null, endpoint)
        val parent = requireNotNull(byId[via])
        val parentScope = route(parent, seen + host.id).trustScope
        val candidates = live.filter { it.connected && it.hostId == via && it.address == parent.addressLine &&
            it.verifiedFingerprint.isNotBlank() && it.hostKeyScope == parentScope }
        // Multiple shell tabs for the same user+verified peer+route are interchangeable.
        val fp = candidates.map { it.verifiedFingerprint }.distinct().single()
        val digest = MessageDigest.getInstance("SHA-256").digest(
            listOf(parent.id, parentScope, parent.username, fp).joinToString("\u0000").toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
        return JumpRoute(JumpBindingDto(candidates.first().sessionId, fp), "jump:$digest:$endpoint")
    }
    route(target, emptySet())
}
