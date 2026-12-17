package io.github.zhengziyi0117.termkite.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.zhengziyi0117.termkite.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface AppUpdateStatus {
    data object Idle : AppUpdateStatus
    data class Checking(val manual: Boolean) : AppUpdateStatus
    data class UpToDate(val checkedAtMillis: Long) : AppUpdateStatus
    data object UnknownBuild : AppUpdateStatus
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
        val issue: UpdateIssue = UpdateIssue.CHECK,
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
    /** Returns a localized rejection category, or null for a matching APK. */
    fun validate(apkFile: File, release: AppReleaseInfo): UpdateIssue?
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
            404 -> error("GitHub did not find the requested release or asset (HTTP 404)")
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
    private val currentVersionCode: Long = 0,
    private val installedPreviewBuild: Long = 0,
    private val installedSha256: () -> String? = { null },
) {
    private val _status = MutableStateFlow<AppUpdateStatus>(AppUpdateStatus.Idle)
    val status: StateFlow<AppUpdateStatus> = _status.asStateFlow()

    private val _pendingAutoPrompt = MutableStateFlow<AppReleaseInfo?>(null)
    val pendingAutoPrompt: StateFlow<AppReleaseInfo?> = _pendingAutoPrompt.asStateFlow()

    private val startupChecked = AtomicBoolean(false)
    private val cacheCleaned = AtomicBoolean(false)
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
                    // Keep the verified rolling package through a restart. On a new download
                    // the whole cache is pruned, and unused previews expire after a week.
                    val obsolete = if (PREVIEW_CACHE_KEY.matches(verTag)) {
                        nowMillis() - file.lastModified() > PREVIEW_CACHE_TTL_MS
                    } else !isNewerVersion(verTag, currentVersionName)
                    if (obsolete) file.delete()
                }
            }
        }
    }

    fun checkForUpdatesIfDue() {
        if (!startupChecked.compareAndSet(false, true)) return
        val prefs = getPreferences()
        if (!prefs.autoCheckUpdates) return
        val elapsed = nowMillis() - maxOf(prefs.lastUpdateCheckAt, prefs.lastAutoUpdateAttemptAt)
        if (elapsed in 0 until AUTO_CHECK_INTERVAL_MS) return
        checkForUpdates(manual = false)
    }

    /** Do not retarget an in-flight check, download or verification. UI disables the same switch. */
    @Synchronized
    fun setPreviewUpdates(enabled: Boolean) {
        if (_status.value.busy || checkJob?.isActive == true || downloadJob?.isCompleted == false) return
        if (getPreferences().previewUpdates == enabled) return
        _pendingAutoPrompt.value = null
        _status.value = AppUpdateStatus.Idle
        updatePreferences { it.copy(previewUpdates = enabled, lastUpdateCheckAt = 0L, lastAutoUpdateAttemptAt = 0L) }
    }

    private val AppUpdateStatus.busy: Boolean
        get() = this is AppUpdateStatus.Checking || this is AppUpdateStatus.Downloading || this is AppUpdateStatus.Verifying

    @Synchronized
    fun checkForUpdates(manual: Boolean) {
        if (_status.value.busy || checkJob?.isActive == true || downloadJob?.isCompleted == false) return
        val preview = getPreferences().previewUpdates
        _pendingAutoPrompt.value = null
        _status.value = AppUpdateStatus.Checking(manual)
        checkJob = scope.launch {
            if (!manual) updatePreferences { it.copy(lastAutoUpdateAttemptAt = nowMillis()) }
            if (cacheCleaned.compareAndSet(false, true)) cleanupStaleApks()
            var issue = UpdateIssue.CHECK
            val result = runCatching {
                val json = transport.fetchText(
                    if (preview) PREVIEW_RELEASE_API_URL else LATEST_RELEASE_API_URL,
                    "application/vnd.github+json", MAX_RELEASE_JSON_BYTES,
                ).getOrThrow()
                issue = UpdateIssue.METADATA
                val release = parseReleaseInfo(json, preview).getOrThrow()
                release to release.compareWithInstalled(
                    currentVersionName, currentVersionCode, installedPreviewBuild, installedSha256,
                )
            }
            if (getPreferences().previewUpdates != preview) return@launch
            val (release, decision) = result.getOrElse {
                if (it is CancellationException) throw it
                _status.value = if (manual) AppUpdateStatus.Error(it.message ?: "Update check failed", issue = issue) else AppUpdateStatus.Idle
                return@launch
            }
            val checkedAt = nowMillis()
            updatePreferences { it.copy(lastUpdateCheckAt = checkedAt) }
            when (decision) {
                UpdateDecision.NEWER -> {
                    _status.value = AppUpdateStatus.UpdateAvailable(release)
                    val prefs = getPreferences()
                    if (!manual && prefs.autoCheckUpdates && release.identity != prefs.ignoredUpdateTag &&
                        release.identity != prefs.lastPromptedUpdateKey) {
                        updatePreferences { it.copy(lastPromptedUpdateKey = release.identity) }
                        _pendingAutoPrompt.value = release
                    }
                }
                UpdateDecision.NO_UPDATE -> _status.value = if (manual) AppUpdateStatus.UpToDate(checkedAt) else AppUpdateStatus.Idle
                UpdateDecision.UNKNOWN_BUILD -> _status.value = if (manual) AppUpdateStatus.UnknownBuild else AppUpdateStatus.Idle
            }
        }
    }

    @Synchronized
    fun downloadUpdate(release: AppReleaseInfo) {
        val current = _status.value
        if ((release.previewBuild != null) != getPreferences().previewUpdates) return
        val offered = when (current) {
            is AppUpdateStatus.UpdateAvailable -> current.release
            is AppUpdateStatus.ReadyToInstall -> current.release
            is AppUpdateStatus.Error -> current.release
            else -> null
        }
        if (offered != release) return // stale sheet, unverified offer, or wrong channel
        if (downloadJob?.isCompleted == false) return

        _status.value = AppUpdateStatus.Downloading(release, 0L, release.apkSizeBytes)
        downloadJob = scope.launch {
            val safeTag = sanitizeTag(release.identity)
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
                    currentCoroutineContext().ensureActive()
                    _status.value = AppUpdateStatus.Error(
                        message = err.message ?: "校验文件下载失败，已取消安装",
                        issue = UpdateIssue.CHECKSUM,
                        release = release,
                    )
                    return@launch
                }

                currentCoroutineContext().ensureActive()
                // Reuse cached APK only if its SHA-256 matches and the package archive passes validation.
                if (targetFile.isFile) {
                    val cachedSha = computeFileSha256(targetFile)
                    if (cachedSha == expectedSha256 && archiveValidator.validate(targetFile, release) == null) {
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
                    currentCoroutineContext().ensureActive()
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = err.message ?: "安装包下载失败",
                        issue = UpdateIssue.DOWNLOAD,
                        release = release,
                    )
                    return@launch
                }

                currentCoroutineContext().ensureActive()
                _status.value = AppUpdateStatus.Verifying(release)

                if (dlResult.sha256Hex != expectedSha256) {
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = "安装包 SHA-256 校验失败，已取消安装",
                        issue = UpdateIssue.CHECKSUM,
                        release = release,
                    )
                    return@launch
                }

                val archiveError = archiveValidator.validate(partFile, release)
                if (archiveError != null) {
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = archiveError.name,
                        issue = archiveError,
                        release = release,
                    )
                    return@launch
                }

                currentCoroutineContext().ensureActive()
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!partFile.renameTo(targetFile)) {
                    partFile.delete()
                    _status.value = AppUpdateStatus.Error(
                        message = "无法保存校验后的安装包",
                        issue = UpdateIssue.STORAGE,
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
                throw ce
            } catch (t: Throwable) {
                partFile.delete()
                _status.value = AppUpdateStatus.Error(
                    message = t.message ?: "更新过程中出现异常",
                    issue = UpdateIssue.DOWNLOAD,
                    release = release,
                )
            }
        }
    }

    @Synchronized
    fun cancelDownload() {
        val job = downloadJob ?: return
        val release = when (val st = _status.value) {
            is AppUpdateStatus.Downloading -> st.release
            is AppUpdateStatus.Verifying -> st.release
            else -> return
        }
        job.invokeOnCompletion {
            synchronized(this) {
                if (downloadJob === job && job.isCancelled) {
                    File(updatesDir, "TermKite-${sanitizeTag(release.identity)}.apk.part").delete()
                    _status.value = AppUpdateStatus.UpdateAvailable(release)
                }
            }
        }
        job.cancel()
    }

    fun dismissAutoPrompt() {
        _pendingAutoPrompt.value = null
    }

    fun ignoreRelease(tagName: String) {
        updatePreferences { it.copy(ignoredUpdateTag = tagName) }
        _pendingAutoPrompt.value = null
    }

    private suspend fun resolveExpectedSha256(release: AppReleaseInfo): Result<String> {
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
            if (release.fallbackSha256 != null && release.fallbackSha256 != parsed) {
                return Result.failure(IllegalStateException("Release checksum changed; check for updates again"))
            }
            return Result.success(parsed)
        }
        return release.fallbackSha256?.let { Result.success(it) }
            ?: Result.failure(IllegalStateException("No APK checksum is available"))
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

    companion object {
        private val PREVIEW_CACHE_KEY = Regex("preview-[1-9][0-9]*-[0-9a-f]{64}")
        private const val PREVIEW_CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/zhengziyi0117/termkite/releases/latest"
        const val PREVIEW_RELEASE_API_URL =
            "https://api.github.com/repos/zhengziyi0117/termkite/releases/tags/preview"
        const val PREVIEW_PAGE_URL =
            "https://github.com/zhengziyi0117/termkite/releases/tag/preview"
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

    private val installedSha256 by lazy { computeFileSha256(File(appContext.applicationInfo.sourceDir)) }
    private val coordinator = AppUpdateCoordinator(
        scope = scope,
        updatesDir = File(appContext.cacheDir, "updates"),
        currentVersionName = BuildConfig.VERSION_NAME,
        transport = OkHttpUpdateTransport("TermKite/${BuildConfig.VERSION_NAME}"),
        archiveValidator = ApkArchiveValidator { apkFile, release -> validateUpdateArchive(appContext, apkFile, release) },
        currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
        installedPreviewBuild = BuildConfig.PREVIEW_BUILD,
        installedSha256 = { installedSha256 },
        getPreferences = getPreferences,
        updatePreferences = updatePreferences,
    )

    val status: StateFlow<AppUpdateStatus> = coordinator.status
    val pendingAutoPrompt: StateFlow<AppReleaseInfo?> = coordinator.pendingAutoPrompt

    fun setPreviewUpdates(enabled: Boolean) = coordinator.setPreviewUpdates(enabled)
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
    }
}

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
