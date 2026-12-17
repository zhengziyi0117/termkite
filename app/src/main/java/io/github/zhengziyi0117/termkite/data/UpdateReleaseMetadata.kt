package io.github.zhengziyi0117.termkite.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val a = preRelease
        val b = other.preRelease
        if (a == null && b == null) return 0
        if (a == null) return 1
        if (b == null) return -1

        val aParts = a.split('.')
        val bParts = b.split('.')
        val count = maxOf(aParts.size, bParts.size)
        for (i in 0 until count) {
            if (i >= aParts.size) return -1
            if (i >= bParts.size) return 1
            val pa = aParts[i]
            val pb = bParts[i]
            val na = pa.toIntOrNull()
            val nb = pb.toIntOrNull()
            val cmp = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1 // numeric identifiers have lower precedence than non-numeric
                nb != null -> 1
                else -> pa.compareTo(pb)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    companion object {
        fun parse(raw: String): SemanticVersion? {
            val trimmed = raw.trim().removePrefix("v").removePrefix("V")
            if (trimmed.isEmpty()) return null
            val withoutBuild = trimmed.substringBefore('+')
            val dashIdx = withoutBuild.indexOf('-')
            val corePart = if (dashIdx >= 0) withoutBuild.substring(0, dashIdx) else withoutBuild
            val prePart = if (dashIdx >= 0) {
                withoutBuild.substring(dashIdx + 1).takeIf { it.isNotBlank() }
            } else {
                null
            }
            val segments = corePart.split('.')
            if (segments.size !in 2..3) return null
            val major = segments[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val minor = segments[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val patch = if (segments.size == 3) {
                segments[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            } else {
                0
            }
            return SemanticVersion(major = major, minor = minor, patch = patch, preRelease = prePart)
        }
    }
}

fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
    val remote = SemanticVersion.parse(remoteTag) ?: return false
    val current = SemanticVersion.parse(currentVersion) ?: return false
    return remote > current
}

private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
private val RELEASE_BODY_SHA256_REGEX = Regex(
    """APK\s+SHA-256\*{0,2}\s*:\s*`([0-9a-fA-F]{64})`""",
    RegexOption.IGNORE_CASE,
)

fun parseSha256File(content: String): String? {
    val firstToken = content.trim().split(Regex("\\s+"), limit = 2).firstOrNull()?.lowercase(Locale.US)
        ?: return null
    return firstToken.takeIf { SHA256_HEX_REGEX.matches(it) }
}

fun extractSha256FromReleaseBody(body: String): String? {
    val match = RELEASE_BODY_SHA256_REGEX.find(body) ?: return null
    return match.groupValues.getOrNull(1)?.lowercase(Locale.US)?.takeIf { SHA256_HEX_REGEX.matches(it) }
}

fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return if (bytes < 1024L) "$bytes B" else String.format(Locale.US, "%.1f KB", kb)
    }
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    val assets: List<GitHubReleaseAssetDto> = emptyList(),
)

@Serializable
data class GitHubReleaseAssetDto(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    @SerialName("content_type") val contentType: String = "",
    val digest: String? = null,
)

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val sha256AssetUrl: String?,
    val fallbackSha256: String?,
    val previewBuild: PreviewBuild? = null,
    val requiresEmbeddedRun: Boolean = false,
) {
    val displayVersion: String get() = previewBuild?.let { "v${it.version} #${it.run}" } ?: tagName
    // Keep existing stable ignores/cache entries. A rolling preview is keyed by build and exact bytes.
    val identity: String get() = previewBuild?.let { "preview-${it.run}-$fallbackSha256" } ?: tagName
}

private val releaseJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

fun parseReleaseInfo(jsonText: String, previewChannel: Boolean = false): Result<AppReleaseInfo> = runCatching {
    val dto = releaseJson.decodeFromString<GitHubReleaseDto>(jsonText)
    if (dto.draft) error("发布尚处于草稿状态")
    val tag = dto.tagName.trim()
    if (tag.isEmpty()) error("发布版本标签为空")
    require(if (previewChannel) dto.prerelease && tag == "preview"
            else !dto.prerelease && SemanticVersion.parse(tag)?.let { it.preRelease == null } == true) {
        "GitHub returned a release from a different update channel"
    }
    val preview = if (previewChannel) readPreviewBuild(dto.body) else null
    val versionName = preview?.version ?: tag.removePrefix("v").removePrefix("V")

    val apkAssets = dto.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
    val apkAsset = (if (previewChannel) apkAssets.singleOrNull { it.name == "TermKite-arm64.apk" && it.size > 0 }
        else apkAssets.firstOrNull { it.name.contains("arm64", ignoreCase = true) } ?: apkAssets.firstOrNull())
        ?: error("当前版本未附带 Android APK 安装包")

    val apkUrl = apkAsset.browserDownloadUrl.trim()
    if (!apkUrl.startsWith("https://", ignoreCase = true)) {
        error("安装包下载地址不是安全的 HTTPS 链接")
    }

    val shaAsset = dto.assets.firstOrNull { it.name.equals("${apkAsset.name}.sha256", ignoreCase = true) }
        ?: dto.assets.firstOrNull { it.name.endsWith(".sha256", ignoreCase = true) }
    val shaUrl = shaAsset?.browserDownloadUrl?.trim()?.takeIf {
        it.startsWith("https://", ignoreCase = true)
    }

    val safeHtmlUrl = dto.htmlUrl.trim().takeIf {
        it.startsWith("https://", ignoreCase = true)
    } ?: if (previewChannel) AppUpdateCoordinator.PREVIEW_PAGE_URL else AppUpdateCoordinator.RELEASES_PAGE_URL

    val snapshotDigest = extractSha256FromReleaseBody(dto.body)
    if (previewChannel && apkAsset.digest != null) {
        require(apkAsset.digest.equals("sha256:$snapshotDigest", ignoreCase = true)) {
            "Release is being updated; check again later"
        }
    }
    if (previewChannel) require(snapshotDigest != null) { "Missing preview APK fingerprint; check again later" }
    AppReleaseInfo(
        tagName = tag,
        versionName = versionName,
        title = dto.name.trim().ifBlank { "TermKite $tag" },
        releaseNotes = dto.body.lineSequence().filterNot { it.trimStart().startsWith("<!-- termkite-preview-") }.joinToString("\n").trim(),
        htmlUrl = safeHtmlUrl,
        publishedAt = dto.publishedAt.trim(),
        apkName = apkAsset.name,
        apkDownloadUrl = apkUrl,
        apkSizeBytes = apkAsset.size.coerceAtLeast(0L),
        sha256AssetUrl = shaUrl,
        fallbackSha256 = snapshotDigest,
        previewBuild = preview,
        requiresEmbeddedRun = preview != null && dto.body.lineSequence().any { it.trimStart().startsWith("<!-- termkite-preview-v1 ") },
    )
}
