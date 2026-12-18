package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Do not accept names, addresses, device IDs, log/terminal contents or file paths.
 * This is an allowlist schema, not a best-effort scrubber for free-form messages. */
internal fun daemonDiagnostic(build: Int, sdk: Int, connected: Boolean, probe: AiProbeDto): String {
    val knownPlatforms = setOf("linux-x86_64", "linux-aarch64", "darwin-x86_64", "darwin-aarch64")
    val states = setOf("unsupported_platform", "bundle_unavailable", "needs_deploy", "untrusted_install", "probe_failed", "no_agents")
    val state = when {
        probe.probeError in states -> probe.probeError
        probe.probeError.isNotEmpty() -> "unknown"
        probe.installed -> "ready"
        else -> "not_checked"
    }
    return buildJsonObject {
        put("schema", 1)
        put("app_build", build.coerceAtLeast(0))
        put("android_api", sdk.coerceIn(0, 999))
        put("connected", connected)
        put("host_platform", probe.hostPlatform.takeIf { it in knownPlatforms } ?: "unknown")
        put("last_probe", state)
        put("acp_config_error", probe.acpConfigError)
    }.toString()
}
