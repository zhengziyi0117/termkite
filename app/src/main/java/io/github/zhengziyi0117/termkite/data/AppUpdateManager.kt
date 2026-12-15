package io.github.zhengziyi0117.termkite.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.zhengziyi0117.termkite.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
)

private val releaseJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

fun parseReleaseInfo(jsonText: String): Result<AppReleaseInfo> = runCatching {
    val dto = releaseJson.decodeFromString<GitHubReleaseDto>(jsonText)
    if (dto.draft) error("发布尚处于草稿状态")
    val tag = dto.tagName.trim()
    if (tag.isEmpty()) error("发布版本标签为空")
    val versionName = tag.removePrefix("v").removePrefix("V")

    val apkAssets = dto.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
    val apkAsset = apkAssets.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
        ?: apkAssets.firstOrNull()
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
    } ?: AppUpdateCoordinator.RELEASES_PAGE_URL

    AppReleaseInfo(
        tagName = tag,
        versionName = versionName,
        title = dto.name.trim().ifBlank { "TermKite $tag" },
        releaseNotes = dto.body.trim(),
        htmlUrl = safeHtmlUrl,
        publishedAt = dto.publishedAt.trim(),
        apkName = apkAsset.name,
        apkDownloadUrl = apkUrl,
        apkSizeBytes = apkAsset.size.coerceAtLeast(0L),
        sha256AssetUrl = shaUrl,
        fallbackSha256 = extractSha256FromReleaseBody(dto.body),
    )
}

sealed interface AppUpdateStatus {
    data object Idle : AppUpdateStatus
    data class Checking(val manual: Boolean) : AppUpdateStatus
    data class UpToDate(val checkedAtMillis: Long) : AppUpdateStatus
    data class UpdateAvailable(val release: AppReleaseInfo) : AppUpdateStatus
    data class Downloading(
        val release: AppReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateStatus {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class Verifying(val release: AppReleaseInfo) : AppUpdateStatus
    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val apkPath: String,
        val verifiedSha256: String?,
    ) : AppUpdateStatus
    data class Error(
        val message: String,
        val release: AppReleaseInfo? = null,
    ) : AppUpdateStatus
}

data class DownloadResult(
    val sha256Hex: String,
    val bytesWritten: Long,
)

interface UpdateTransport {
    suspend fun fetchText(url: String, acceptHeader: String?, maxBytes: Long): Result<String>
    suspend fun downloadToFile(
        url: String,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<DownloadResult>
}

fun interface ApkArchiveValidator {
    /** Returns null when the APK is valid for this app, or a human-readable error message. */
    fun validate(apkFile: File): String?
}

class OkHttpUpdateTransport(
    private val userAgent: String,
) : UpdateTransport {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    override suspend fun fetchText(
        url: String,
        acceptHeader: String?,
        maxBytes: Long,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(url.startsWith("https://", ignoreCase = true)) { "仅支持 HTTPS 更新地址" }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
            if (!acceptHeader.isNullOrBlank()) {
                reqBuilder.header("Accept", acceptHeader)
            }
            val call = client.newCall(reqBuilder.build())
            executeCancellable(call).use { response ->
                if (!response.request.url.isHttps) {
                    error("更新连接被重定向至非 HTTPS 地址")
                }
                ensureHttpSuccess(response)
                val body = response.body ?: error("服务端未返回内容")
                val source = body.source()
                source.request(maxBytes + 1)
                val buffer = source.buffer
                if (buffer.size > maxBytes) {
                    error("响应体积超出限制")
                }
                buffer.readUtf8()
            }
        }
    }

    override suspend fun downloadToFile(
        url: String,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<DownloadResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(url.startsWith("https://", ignoreCase = true)) { "仅支持 HTTPS 下载地址" }
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .build()
            val call = client.newCall(req)
            executeCancellable(call).use { response ->
                if (!response.request.url.isHttps) {
                    error("下载连接被重定向至非 HTTPS 地址")
                }
                ensureHttpSuccess(response)
                val body = response.body ?: error("下载响应体为空")
                val totalBytes = body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                var lastEmitTime = 0L
                var lastEmitBytes = 0L
                onProgress(0L, totalBytes)

                targetFile.parentFile?.mkdirs()
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            if (read == 0) continue
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 100L || written - lastEmitBytes >= 64L * 1024L) {
                                lastEmitTime = now
                                lastEmitBytes = written
                                onProgress(written, totalBytes)
                            }
                        }
                        output.fd.sync()
                    }
                }
                onProgress(written, totalBytes)
                DownloadResult(
                    sha256Hex = digest.digest().joinToString("") { "%02x".format(it) },
                    bytesWritten = written,
                )
            }
        }
    }

    private suspend fun executeCancellable(call: Call): Response =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (cont.isActive) {
                            cont.resume(response)
                        } else {
                            response.close()
                        }
                    }
                },
            )
        }

    private fun ensureHttpSuccess(response: Response) {
        if (response.isSuccessful) return
        when (response.code) {
            403, 429 -> error("GitHub API 请求受限，请稍后再试或前往 Releases 页面下载")
            404 -> error("暂未找到正式版发布记录")
            else -> error("请求失败（HTTP ${response.code}）")
        }
    }
}

class AppUpdateCoordinator(
    private val scope: CoroutineScope,
    private val updatesDir: File,
    private val currentVersionName: String,
    private val transport: UpdateTransport,
    private val archiveValidator: ApkArchiveValidator,
    private val getPreferences: () -> AppPreferences,
    private val updatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val _status = MutableStateFlow<AppUpdateStatus>(AppUpdateStatus.Idle)
    val status: StateFlow<AppUpdateStatus> = _status.asStateFlow()

    private val _pendingAutoPrompt = MutableStateFlow<AppReleaseInfo?>(null)
    val pendingAutoPrompt: StateFlow<AppReleaseInfo?> = _pendingAutoPrompt.asStateFlow()

    private val startupChecked = AtomicBoolean(false)
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    fun cleanupStaleApks() {
        runCatching {
            if (!updatesDir.isDirectory) return
            val files = updatesDir.listFiles() ?: return
            for (file in files) {
                val name = file.name
                if (name.endsWith(".part", ignoreCase = true)) {
                    file.delete()
                    continue
                }
                if (name.endsWith(".apk", ignoreCase = true)) {
                    val verTag = name.removePrefix("TermKite-").removeSuffix(".apk")
                    if (!isNewerVersion(verTag, currentVersionName)) {
                        file.delete()
                    }
                }
            }
        }
    }

    fun checkForUpdatesIfDue() {
        scope.launch { cleanupStaleApks() }
        if (!startupChecked.compareAndSet(false, true)) return
        val prefs = getPreferences()
        if (!prefs.autoCheckUpdates) return
        if (nowMillis() - prefs.lastUpdateCheckAt < AUTO_CHECK_INTERVAL_MS) return
        checkForUpdates(manual = false)
    }

    fun checkForUpdates(manual: Boolean) {
        val current = _status.value
        if (current is AppUpdateStatus.Checking ||
            current is AppUpdateStatus.Downloading ||
            current is AppUpdateStatus.Verifying
        ) {
            return
        }
        if (checkJob?.isActive == true) return

        checkJob = scope.launch {
            if (manual) {
                _status.value = AppUpdateStatus.Checking(manual = true)
            }
            val textResult = transport.fetchText(
                url = LATEST_RELEASE_API_URL,
                acceptHeader = "application/vnd.github+json",
                maxBytes = MAX_RELEASE_JSON_BYTES,
            )
            val jsonText = textResult.getOrElse { err ->
                if (manual) {
                    _status.value = AppUpdateStatus.Error(err.message ?: "检查更新失败")
                }
                return@launch
            }

            val checkedAt = nowMillis()
            updatePreferences { it.copy(lastUpdateCheckAt = checkedAt) }

            val release = parseReleaseInfo(jsonText).getOrElse { err ->
                if (manual) {
                    _status.value = AppUpdateStatus.Error(err.message ?: "解析版本信息失败")
                }
                return@launch
            }

            if (isNewerVersion(release.tagName, currentVersionName)) {
                _status.value = AppUpdateStatus.UpdateAvailable(release)
                if (!manual && release.tagName != getPreferences().ignoredUpdateTag) {
                    _pendingAutoPrompt.value = release
                }
            } else {
                _status.value = if (manual) AppUpdateStatus.UpToDate(checkedAt) else AppUpdateStatus.Idle
            }
        }
    }

    fun downloadUpdate(release: AppReleaseInfo) {
        val current = _status.value
        if (current is AppUpdateStatus.Downloading || current is AppUpdateStatus.Verifying) return
        if (downloadJob?.isActive == true) return

        downloadJob = scope.launch {
            val safeTag = sanitizeTag(release.tagName)
            val targetFile = File(updatesDir, "TermKite-$safeTag.apk")
            val partFile = File(updatesDir, "TermKite-$safeTag.apk.part")

            try {
                updatesDir.mkdirs()
                _status.value = AppUpdateStatus.Downloading(
                    release = release,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes,
                )

                val expectedSha256 = resolveExpectedSha256(release).getOrElse { err ->
                    _status.value = AppUpdateStatus.Error(
                        message = err.message ?: "校验文件下载失败，已取消安装",
                        release = release,
                    )
                    return@launch
                }

                // Reuse cached APK only if its SHA-256 matches and the package archive passes validation.
                if (targetFile.isFile && expectedSha256 != null) {
                    val cachedSha = computeFileSha256(targetFile)
                    if (cachedSha == expectedSha256 && archiveValidator.validate(targetFile) == null) {
                        _status.value = AppUpdateStatus.ReadyToInstall(
                            release = release,
                            apkPath = targetFile.absolutePath,
                            verifiedSha256 = cachedSha,
                        )
                        return@launch
                    }
                }

                cleanDirectoryExcept(updatesDir, keepFile = null)

                val dlResult = transport.downloadToFile(
                    url = release.apkDownloadUrl,
                    targetFile = partFile,
                ) { downloaded, total ->
                    val effectiveTotal = if (total > 0L) total else release.apkSizeBytes
                    _status.value = AppUpdateStatus.Downloading(
                        release = release,
                        downloadedBytes = downloaded,
                        totalBytes = effectiveTotal,
                    )
                }.getOrElse { err ->
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = err.message ?: "安装包下载失败",
                        release = release,
                    )
                    return@launch
                }

                _status.value = AppUpdateStatus.Verifying(release)

                if (expectedSha256 != null && dlResult.sha256Hex != expectedSha256) {
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = "安装包 SHA-256 校验失败，已取消安装",
                        release = release,
                    )
                    return@launch
                }

                val archiveError = archiveValidator.validate(partFile)
                if (archiveError != null) {
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = archiveError,
                        release = release,
                    )
                    return@launch
                }

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!partFile.renameTo(targetFile)) {
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = "无法保存校验后的安装包",
                        release = release,
                    )
                    return@launch
                }

                _status.value = AppUpdateStatus.ReadyToInstall(
                    release = release,
                    apkPath = targetFile.absolutePath,
                    verifiedSha256 = dlResult.sha256Hex,
                )
            } catch (ce: CancellationException) {
                partFile.delete()
                _status.value = AppUpdateStatus.UpdateAvailable(release)
                throw ce
            } catch (t: Throwable) {
                partFile.delete()
                _status.value = AppUpdateStatus.Error(
                    message = t.message ?: "更新过程中出现异常",
                    release = release,
                )
            }
        }
    }

    fun cancelDownload() {
        val currentRelease = when (val st = _status.value) {
            is AppUpdateStatus.Downloading -> st.release
            is AppUpdateStatus.Verifying -> st.release
            else -> null
        }
        downloadJob?.cancel()
        downloadJob = null
        runCatching {
            updatesDir.listFiles()?.filter { it.name.endsWith(".part", ignoreCase = true) }?.forEach { it.delete() }
        }
        _status.value = if (currentRelease != null) {
            AppUpdateStatus.UpdateAvailable(currentRelease)
        } else {
            AppUpdateStatus.Idle
        }
    }

    fun dismissAutoPrompt() {
        _pendingAutoPrompt.value = null
    }

    fun ignoreRelease(tagName: String) {
        updatePreferences { it.copy(ignoredUpdateTag = tagName) }
        _pendingAutoPrompt.value = null
    }

    private suspend fun resolveExpectedSha256(release: AppReleaseInfo): Result<String?> {
        val url = release.sha256AssetUrl
        if (url != null) {
            val text = transport.fetchText(
                url = url,
                acceptHeader = null,
                maxBytes = MAX_SHA256_BYTES,
            ).getOrElse {
                return Result.failure(IllegalStateException("校验文件下载失败，已取消安装"))
            }
            val parsed = parseSha256File(text)
                ?: return Result.failure(IllegalStateException("校验文件格式无效，已取消安装"))
            return Result.success(parsed)
        }
        return Result.success(release.fallbackSha256)
    }

    private fun cleanDirectoryExcept(dir: File, keepFile: File?) {
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (keepFile == null || file.absolutePath != keepFile.absolutePath) {
                    file.delete()
                }
            }
        }
    }

    private fun sanitizeTag(tag: String): String =
        tag.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    private fun computeFileSha256(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                if (read > 0) digest.update(buf, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    companion object {
        const val LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/zhengziyi0117/termkite/releases/latest"
        const val RELEASES_PAGE_URL =
            "https://github.com/zhengziyi0117/termkite/releases/latest"
        const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
        private const val MAX_RELEASE_JSON_BYTES = 512L * 1024L
        private const val MAX_SHA256_BYTES = 4L * 1024L
    }
}

class AppUpdateManager(
    context: Context,
    scope: CoroutineScope,
    getPreferences: () -> AppPreferences,
    updatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
) {
    private val appContext = context.applicationContext

    private val coordinator = AppUpdateCoordinator(
        scope = scope,
        updatesDir = File(appContext.cacheDir, "updates"),
        currentVersionName = BuildConfig.VERSION_NAME,
        transport = OkHttpUpdateTransport("TermKite/${BuildConfig.VERSION_NAME}"),
        archiveValidator = ApkArchiveValidator { apkFile ->
            validateApkArchive(appContext, apkFile)
        },
        getPreferences = getPreferences,
        updatePreferences = updatePreferences,
    )

    val status: StateFlow<AppUpdateStatus> = coordinator.status
    val pendingAutoPrompt: StateFlow<AppReleaseInfo?> = coordinator.pendingAutoPrompt

    fun checkForUpdatesIfDue() = coordinator.checkForUpdatesIfDue()
    fun checkForUpdates(manual: Boolean) = coordinator.checkForUpdates(manual)
    fun downloadUpdate(release: AppReleaseInfo) = coordinator.downloadUpdate(release)
    fun cancelDownload() = coordinator.cancelDownload()
    fun dismissAutoPrompt() = coordinator.dismissAutoPrompt()
    fun ignoreRelease(tagName: String) = coordinator.ignoreRelease(tagName)

    companion object {
        fun canInstallPackages(context: Context): Boolean =
            context.packageManager.canRequestPackageInstalls()

        fun buildUnknownSourcesSettingsIntent(context: Context): Intent =
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            )

        fun launchApkInstaller(context: Context, apkPath: String): Result<Unit> = runCatching {
            val file = File(apkPath)
            require(file.isFile) { "安装包文件不存在" }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        private fun validateApkArchive(context: Context, apkFile: File): String? {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
            if (info == null) {
                return "安装包解析失败，文件可能已损坏"
            }
            if (info.packageName != context.packageName) {
                return "安装包包名不匹配（${info.packageName}）"
            }
            return null
        }
    }
}
