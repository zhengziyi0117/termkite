package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// The public tag and APK filename roll forward in place. Neither identifies an individual build.
@Serializable
data class PreviewBuild(val version: String, val code: Long, val run: Long)

private val publishedPreview = Regex(
    """^Rolling native Android ARM64 preview built from `main` \(v(\d+\.\d+\.\d+-preview), versionCode (\d+), commit `[0-9a-f]{7,40}`, build #(\d+)\)\.$""",
)

internal fun readPreviewBuild(body: String): PreviewBuild {
    val marker = "<!-- termkite-preview-v1 "
    val markers = body.lineSequence().map { it.trim() }.filter { it.startsWith("<!-- termkite-preview-") }.toList()
    if (markers.isNotEmpty()) {
        val line = markers.single()
        require(line.startsWith(marker) && line.endsWith(" -->")) { "Invalid preview manifest" }
        val build = Json.decodeFromString<PreviewBuild>(line.removePrefix(marker).removeSuffix(" -->"))
        require(Regex("""\d+\.\d+\.\d+-preview""").matches(build.version) && build.code > 0 && build.run > 0) {
            "Invalid preview manifest"
        }
        return build
    }
    // Existing release metadata produced by android.yml, also used by #64/#65.
    val match = requireNotNull(publishedPreview.matchEntire(body.lineSequence().first().trim())) {
        "Preview release does not contain valid version and build information"
    }
    val (version, code, run) = match.destructured
    return PreviewBuild(version, code.toLong(), run.toLong()).also { require(it.code > 0 && it.run > 0) }
}

enum class UpdateDecision { NEWER, NO_UPDATE, UNKNOWN_BUILD }

internal fun AppReleaseInfo.compareWithInstalled(
    currentVersion: String,
    currentCode: Long,
    currentPreviewBuild: Long,
    installedDigest: () -> String?,
): UpdateDecision {
    val current = requireNotNull(SemanticVersion.parse(currentVersion))
    val remote = requireNotNull(SemanticVersion.parse(versionName))
    val preview = previewBuild
    if (remote < current || (preview != null && preview.code < currentCode)) return UpdateDecision.NO_UPDATE
    if (remote > current) return UpdateDecision.NEWER
    if (preview == null || current.preRelease == null) return UpdateDecision.NO_UPDATE
    if (preview.code > currentCode) return UpdateDecision.NEWER
    if (currentPreviewBuild > 0L) {
        // A rerun of the same workflow build is not a newer build.
        return if (preview.run > currentPreviewBuild) UpdateDecision.NEWER else UpdateDecision.NO_UPDATE
    }
    // No build identity in local/legacy APKs: hash equality proves the current artifact,
    // inequality does not prove order. Never offer a potentially older same-version build.
    return if (fallbackSha256 != null && installedDigest() == fallbackSha256) UpdateDecision.NO_UPDATE
    else UpdateDecision.UNKNOWN_BUILD
}

internal fun installedBuildLabel(): String = "v${BuildConfig.VERSION_NAME}" +
    if (BuildConfig.PREVIEW_BUILD > 0) " #${BuildConfig.PREVIEW_BUILD}" else ""
