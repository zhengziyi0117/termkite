package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AccountProfileDto
import io.github.zhengziyi0117.termkite.nativecore.AccountToolDto
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal val AccountProfileDto.displayName: String
    get() = if (label.isBlank() || label == name) name else "$label · $name"

internal fun AccountToolDto.nextName(): String =
    generateSequence(1) { it + 1 }.map { "account-$it" }.first { id -> profiles.none { it.name == id } }

internal val AccountToolDto.supportsLogin: Boolean
    get() = available && tool in setOf("agy", "claude", "codex")

internal val AccountToolDto.canSaveCurrent: Boolean
    get() = supportsLogin && !applied

internal fun AccountToolDto.newLogin(label: String = "") = AccountLogin(tool, nextName(), label)

internal fun AccountToolDto.switchRequest(profile: AccountProfileDto) = buildJsonObject {
    put("action", "switch")
    put("tool", tool)
    put("previous", active)
    put("name", profile.name)
    put("label", profile.label)
}.toString()

internal data class AccountTerminal(val source: ActiveSession, val arguments: List<String>)

internal fun ActiveSession.canOpenAccountTerminal(
    host: HostProfile,
    live: List<ActiveSession>,
    scope: String,
    trustedKey: String?,
): Boolean = connected && host.id == hostId && host.addressLine == address &&
    verifiedFingerprint.isNotBlank() && trustedKey == verifiedFingerprint && scope == hostKeyScope &&
    live.any { it.sessionId == sessionId && it.connected && it.hostId == hostId && it.address == address &&
        it.verifiedFingerprint == verifiedFingerprint && it.hostKeyScope == scope }

internal data class AccountLogin(val tool: String, val name: String, val label: String) {
    fun importRequest() = buildJsonObject {
        put("action", "import")
        put("tool", tool)
        put("name", name)
        put("label", label.ifBlank { name })
    }.toString()

    fun arguments(): List<String>? {
        if (tool !in setOf("agy", "claude", "codex")) return null
        if (!name.matches(Regex("account-[0-9]{1,5}")) || !validAccountLabel(label)) return null
        return listOf("login", tool, name, label)
    }
}

internal fun validAccountLabel(label: String) =
    label.length <= 80 && !label.startsWith("-") && label.all {
        it.isLetterOrDigit() || it in "._+@-"
    } && label.toByteArray().size <= 160
