package io.github.zhengziyi0117.termkite.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.zhengziyi0117.termkite.R
import java.io.File

enum class UpdateIssue(val text: Int) {
    CHECK(R.string.update_error_check), METADATA(R.string.update_error_metadata),
    CHECKSUM(R.string.update_error_checksum), DOWNLOAD(R.string.update_error_download),
    INVALID_APK(R.string.update_error_invalid), WRONG_SIGNER(R.string.update_error_signer),
    WRONG_VERSION(R.string.update_error_version), STORAGE(R.string.update_error_storage),
}

/** Android still asks the user to approve the install. Check identity before offering the installer. */
@Suppress("DEPRECATION")
internal fun validateUpdateArchive(context: Context, file: File, release: AppReleaseInfo): UpdateIssue? {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES
    val archive = pm.getPackageArchiveInfo(file.absolutePath, flags or PackageManager.GET_META_DATA) ?: return UpdateIssue.INVALID_APK
    val installed = pm.getPackageInfo(context.packageName, flags)
    if (archive.packageName != installed.packageName) return UpdateIssue.INVALID_APK
    fun signers(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28)
        info.signingInfo?.apkContentsSigners?.toSet().orEmpty() else info.signatures?.toSet().orEmpty()
    val trusted = signers(installed)
    if (trusted.isEmpty() || signers(archive) != trusted) return UpdateIssue.WRONG_SIGNER
    fun code(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    val packageCode = code(archive)
    if (packageCode < code(installed) || (release.previewBuild == null && packageCode <= code(installed))) {
        return UpdateIssue.WRONG_VERSION
    }
    if (archive.versionName != release.versionName ||
        release.previewBuild?.code?.let { it != packageCode } == true) return UpdateIssue.WRONG_VERSION
    if (release.requiresEmbeddedRun) {
        val embedded = archive.applicationInfo?.metaData?.getString("io.github.zhengziyi0117.termkite.PREVIEW_BUILD")
        if (embedded != "run:${release.previewBuild?.run}") return UpdateIssue.WRONG_VERSION
    }
    return null
}
