package io.github.zhengziyi0117.termkite.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun semanticVersionParsesAndComparesCorrectly() {
        assertTrue(isNewerVersion("v3.12.10", "3.12.3"))
        assertTrue(isNewerVersion("v3.13.0", "3.12.3"))
        assertTrue(isNewerVersion("3.12.4", "3.12.4-rc.1"))
        assertTrue(isNewerVersion("v3.12.4-rc.10", "3.12.4-rc.2"))
        assertFalse(isNewerVersion("v3.12.3", "3.12.3"))
        assertFalse(isNewerVersion("v3.12.2", "3.12.3"))
        assertFalse(isNewerVersion("v3.12.3-rc.1", "3.12.3"))
        assertFalse(isNewerVersion("preview", "3.12.3"))
        assertFalse(isNewerVersion("", "3.12.3"))
        assertEquals(SemanticVersion(3, 12, 0), SemanticVersion.parse("v3.12"))
    }

    @Test
    fun parseSha256FileAndBodyFallbackWork() {
        val hex = "a".repeat(64)
        assertEquals(hex, parseSha256File("${hex.uppercase()}  TermKite-arm64.apk\n"))
        assertNull(parseSha256File("not-a-sha256  TermKite-arm64.apk"))
        assertNull(parseSha256File("${"a".repeat(63)}  TermKite-arm64.apk"))

        val body = """
            TermKite **v3.13.0**
            - **APK Size**: `18M`
            - **APK SHA-256**: `${hex.uppercase()}`
        """.trimIndent()
        assertEquals(hex, extractSha256FromReleaseBody(body))
        assertNull(extractSha256FromReleaseBody("No checksum here"))
    }

    @Test
    fun parseReleaseInfoSelectsArm64ApkAndRejectsDraftOrHttp() {
        val validJson = """
            {
              "tag_name": "v3.13.0",
              "name": "TermKite v3.13.0",
              "body": "- **APK SHA-256**: `${"b".repeat(64)}`",
              "draft": false,
              "html_url": "https://github.com/zhengziyi0117/termkite/releases/tag/v3.13.0",
              "published_at": "2026-12-15T00:00:00Z",
              "assets": [
                {
                  "name": "TermKite-universal.apk",
                  "size": 20000000,
                  "browser_download_url": "https://github.com/zhengziyi0117/termkite/releases/download/v3.13.0/TermKite-universal.apk"
                },
                {
                  "name": "TermKite-arm64.apk",
                  "size": 18000000,
                  "browser_download_url": "https://github.com/zhengziyi0117/termkite/releases/download/v3.13.0/TermKite-arm64.apk"
                },
                {
                  "name": "TermKite-arm64.apk.sha256",
                  "size": 90,
                  "browser_download_url": "https://github.com/zhengziyi0117/termkite/releases/download/v3.13.0/TermKite-arm64.apk.sha256"
                }
              ]
            }
        """.trimIndent()

        val parsed = parseReleaseInfo(validJson).getOrThrow()
        assertEquals("v3.13.0", parsed.tagName)
        assertEquals("TermKite-arm64.apk", parsed.apkName)
        assertEquals(
            "https://github.com/zhengziyi0117/termkite/releases/download/v3.13.0/TermKite-arm64.apk.sha256",
            parsed.sha256AssetUrl,
        )
        assertEquals("b".repeat(64), parsed.fallbackSha256)

        val draftJson = validJson.replace("\"draft\": false", "\"draft\": true")
        assertTrue(parseReleaseInfo(draftJson).isFailure)

        val httpJson = validJson.replace(
            "https://github.com/zhengziyi0117/termkite/releases/download/v3.13.0/TermKite-arm64.apk",
            "http://github.com/zhengziyi0117/termkite/releases/download/v3.13.0/TermKite-arm64.apk",
        )
        assertTrue(parseReleaseInfo(httpJson).isFailure)
    }

    @Test
    fun manualCheckUpToDateAndNetworkErrorStates() = runTest {
        var prefs = AppPreferences()
        val transport = FakeUpdateTransport()
        transport.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson("v3.12.3"))

        val coordinator = createCoordinator(
            scope = this,
            transport = transport,
            getPrefs = { prefs },
            updatePrefs = { prefs = it(prefs) },
            nowMillis = { 10_000L },
        )

        coordinator.checkForUpdates(manual = true)
        advanceUntilIdle()
        assertEquals(AppUpdateStatus.UpToDate(10_000L), coordinator.status.value)
        assertEquals(10_000L, prefs.lastUpdateCheckAt)

        // Manual check failure emits Error
        transport.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.failure(IllegalStateException("网络超时"))
        coordinator.checkForUpdates(manual = true)
        advanceUntilIdle()
        val err = coordinator.status.value
        assertTrue(err is AppUpdateStatus.Error)
        assertEquals("网络超时", (err as AppUpdateStatus.Error).message)
    }

    @Test
    fun autoCheckPromptsUnlessIgnoredAndStaysSilentOnError() = runTest {
        var prefs = AppPreferences(autoCheckUpdates = true, ignoredUpdateTag = "")
        val transport = FakeUpdateTransport()
        transport.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.failure(IllegalStateException("offline"))

        val coordinator1 = createCoordinator(
            scope = this,
            transport = transport,
            getPrefs = { prefs },
            updatePrefs = { prefs = it(prefs) },
            nowMillis = { AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS + 1L },
        )
        coordinator1.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertEquals(AppUpdateStatus.Idle, coordinator1.status.value)
        assertNull(coordinator1.pendingAutoPrompt.value)

        // Failed checks also respect the startup interval; manual checks are not throttled.
        val immediatelyReopened = createCoordinator(this, transport, { prefs }, { prefs = it(prefs) }) {
            AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS + 2L
        }
        immediatelyReopened.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertEquals(1, transport.fetchCalls)
        assertEquals(0L, prefs.lastUpdateCheckAt)

        // Newer version triggers auto prompt
        transport.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson("v3.13.0"))
        val coordinator2 = createCoordinator(
            scope = this,
            transport = transport,
            getPrefs = { prefs },
            updatePrefs = { prefs = it(prefs) },
            nowMillis = { 2L * AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS + 2L },
        )
        coordinator2.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertTrue(coordinator2.status.value is AppUpdateStatus.UpdateAvailable)
        assertEquals("v3.13.0", coordinator2.pendingAutoPrompt.value?.tagName)

        // Ignoring release suppresses auto prompt on next check
        coordinator2.ignoreRelease("v3.13.0")
        assertNull(coordinator2.pendingAutoPrompt.value)
        assertEquals("v3.13.0", prefs.ignoredUpdateTag)

        val coordinator3 = createCoordinator(
            scope = this,
            transport = transport,
            getPrefs = { prefs },
            updatePrefs = { prefs = it(prefs) },
            nowMillis = { prefs.lastUpdateCheckAt + AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS + 10L },
        )
        coordinator3.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertTrue(coordinator3.status.value is AppUpdateStatus.UpdateAvailable)
        assertNull(coordinator3.pendingAutoPrompt.value)
    }

    @Test
    fun checkForUpdatesIfDueRespectsThrottleAndToggle() = runTest {
        val now = 1_000_000_000L
        var prefs = AppPreferences(
            autoCheckUpdates = false,
            lastUpdateCheckAt = 0L,
        )
        val transport = FakeUpdateTransport()
        transport.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson("v3.13.0"))

        val disabledCoord = createCoordinator(
            scope = this,
            transport = transport,
            getPrefs = { prefs },
            updatePrefs = { prefs = it(prefs) },
            nowMillis = { now },
        )
        disabledCoord.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertEquals(0, transport.fetchCalls)

        prefs = AppPreferences(
            autoCheckUpdates = true,
            lastUpdateCheckAt = now - 1000L,
        )
        val throttledCoord = createCoordinator(
            scope = this,
            transport = transport,
            getPrefs = { prefs },
            updatePrefs = { prefs = it(prefs) },
            nowMillis = { now },
        )
        throttledCoord.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertEquals(0, transport.fetchCalls)
    }

    @Test
    fun downloadVerifiesSha256AndArchiveAndReusesCachedApk() = runTest {
        var prefs = AppPreferences()
        val updatesDir = tempFolder.newFolder("updates-cache-reuse")
        val apkBytes = "fake-valid-apk-payload-v3.13.0".toByteArray()
        val apkSha = sha256Hex(apkBytes)
        val release = parseReleaseInfo(sampleReleaseJson("v3.13.0", sha256 = apkSha)).getOrThrow()

        val transport = FakeUpdateTransport()
        transport.textResponses[release.sha256AssetUrl!!] = Result.success("$apkSha  TermKite-arm64.apk\n")
        transport.downloadBytes[release.apkDownloadUrl] = apkBytes

        val coordinator = AppUpdateCoordinator(
            scope = this,
            updatesDir = updatesDir,
            currentVersionName = "3.12.3",
            transport = transport,
            archiveValidator = ApkArchiveValidator { _, _ -> null },
            getPreferences = { prefs },
            updatePreferences = { prefs = it(prefs) },
        )

        transport.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson(release.tagName, sha256 = release.fallbackSha256!!))
        coordinator.checkForUpdates(true)
        advanceUntilIdle()
        coordinator.downloadUpdate(release)
        advanceUntilIdle()

        val ready = coordinator.status.value as? AppUpdateStatus.ReadyToInstall
        assertNotNull(ready)
        assertEquals(apkSha, ready!!.verifiedSha256)
        assertTrue(File(ready.apkPath).isFile)
        assertEquals(1, transport.downloadCalls)

        // Downloading again in the same updatesDir reuses the cached verified APK without network transfer
        val coordinator2 = AppUpdateCoordinator(
            scope = this,
            updatesDir = updatesDir,
            currentVersionName = "3.12.3",
            transport = transport,
            archiveValidator = ApkArchiveValidator { _, _ -> null },
            getPreferences = { prefs },
            updatePreferences = { prefs = it(prefs) },
        )
        transport.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson(release.tagName, sha256 = release.fallbackSha256!!))
        coordinator2.checkForUpdates(true)
        advanceUntilIdle()
        coordinator2.downloadUpdate(release)
        advanceUntilIdle()
        assertTrue(coordinator2.status.value is AppUpdateStatus.ReadyToInstall)
        assertEquals(1, transport.downloadCalls)
    }

    @Test
    fun downloadFailsSafelyOnShaMismatchShaFetchFailureAndBadArchive() = runTest {
        var prefs = AppPreferences()
        val updatesDir = tempFolder.newFolder("updates-sec")
        val apkBytes = "fake-apk-bytes".toByteArray()
        val realSha = sha256Hex(apkBytes)
        val wrongSha = "0".repeat(64)
        val release = parseReleaseInfo(sampleReleaseJson("v3.13.0", sha256 = realSha)).getOrThrow()

        val shaUrl = release.sha256AssetUrl!!

        // 1. Mismatched SHA-256 deletes .part and emits Error
        val transport1 = FakeUpdateTransport().apply {
            textResponses[shaUrl] = Result.success("$wrongSha  TermKite-arm64.apk\n")
            downloadBytes[release.apkDownloadUrl] = apkBytes
        }
        val coord1 = AppUpdateCoordinator(
            scope = this,
            updatesDir = updatesDir,
            currentVersionName = "3.12.3",
            transport = transport1,
            archiveValidator = ApkArchiveValidator { _, _ -> null },
            getPreferences = { prefs },
            updatePreferences = { prefs = it(prefs) },
        )
        transport1.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson(release.tagName, sha256 = release.fallbackSha256!!))
        coord1.checkForUpdates(true)
        advanceUntilIdle()
        coord1.downloadUpdate(release)
        advanceUntilIdle()
        assertTrue(coord1.status.value is AppUpdateStatus.Error)
        assertEquals(0, updatesDir.listFiles()?.size ?: 0)

        // 2. Missing/failed .sha256 asset fetch must abort instead of skipping checksum
        val transport2 = FakeUpdateTransport().apply {
            textResponses[shaUrl] = Result.failure(IllegalStateException("404"))
            downloadBytes[release.apkDownloadUrl] = apkBytes
        }
        val coord2 = AppUpdateCoordinator(
            scope = this,
            updatesDir = updatesDir,
            currentVersionName = "3.12.3",
            transport = transport2,
            archiveValidator = ApkArchiveValidator { _, _ -> null },
            getPreferences = { prefs },
            updatePreferences = { prefs = it(prefs) },
        )
        transport2.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson(release.tagName, sha256 = release.fallbackSha256!!))
        coord2.checkForUpdates(true)
        advanceUntilIdle()
        coord2.downloadUpdate(release)
        advanceUntilIdle()
        assertTrue(coord2.status.value is AppUpdateStatus.Error)
        assertEquals(0, transport2.downloadCalls)

        // 3. Archive validator error deletes .part and emits Error
        val transport3 = FakeUpdateTransport().apply {
            textResponses[shaUrl] = Result.success("$realSha  TermKite-arm64.apk\n")
            downloadBytes[release.apkDownloadUrl] = apkBytes
        }
        val coord3 = AppUpdateCoordinator(
            scope = this,
            updatesDir = updatesDir,
            currentVersionName = "3.12.3",
            transport = transport3,
            archiveValidator = ApkArchiveValidator { _, _ -> UpdateIssue.INVALID_APK },
            getPreferences = { prefs },
            updatePreferences = { prefs = it(prefs) },
        )
        transport3.textResponses[AppUpdateCoordinator.LATEST_RELEASE_API_URL] =
            Result.success(sampleReleaseJson(release.tagName, sha256 = release.fallbackSha256!!))
        coord3.checkForUpdates(true)
        advanceUntilIdle()
        coord3.downloadUpdate(release)
        advanceUntilIdle()
        val err3 = coord3.status.value as? AppUpdateStatus.Error
        assertNotNull(err3)
        assertEquals(UpdateIssue.INVALID_APK, err3!!.issue)
        assertEquals(0, updatesDir.listFiles()?.size ?: 0)
    }

    @Test
    fun cleanupStaleApksRemovesOlderAndPartFilesOnly() = runTest {
        val updatesDir = tempFolder.newFolder("updates-clean")
        val oldApk = File(updatesDir, "TermKite-v3.12.3.apk").apply { writeText("old") }
        val olderApk = File(updatesDir, "TermKite-v3.11.0.apk").apply { writeText("older") }
        val partFile = File(updatesDir, "TermKite-v3.13.0.apk.part").apply { writeText("partial") }
        val newerApk = File(updatesDir, "TermKite-v3.13.0.apk").apply { writeText("newer") }

        var prefs = AppPreferences()
        val coordinator = AppUpdateCoordinator(
            scope = this,
            updatesDir = updatesDir,
            currentVersionName = "3.12.3",
            transport = FakeUpdateTransport(),
            archiveValidator = ApkArchiveValidator { _, _ -> null },
            getPreferences = { prefs },
            updatePreferences = { prefs = it(prefs) },
        )

        coordinator.cleanupStaleApks()
        assertFalse(oldApk.exists())
        assertFalse(olderApk.exists())
        assertFalse(partFile.exists())
        assertTrue(newerApk.exists())
    }

    private fun createCoordinator(
        scope: CoroutineScope,
        transport: UpdateTransport,
        getPrefs: () -> AppPreferences,
        updatePrefs: ((AppPreferences) -> AppPreferences) -> Unit,
        nowMillis: () -> Long = { System.currentTimeMillis() },
    ): AppUpdateCoordinator = AppUpdateCoordinator(
        scope = scope,
        updatesDir = tempFolder.newFolder("updates-${System.nanoTime()}"),
        currentVersionName = "3.12.3",
        transport = transport,
        archiveValidator = ApkArchiveValidator { _, _ -> null },
        getPreferences = getPrefs,
        updatePreferences = updatePrefs,
        nowMillis = nowMillis,
    )

    private fun sampleReleaseJson(tag: String, sha256: String = "c".repeat(64)): String = """
        {
          "tag_name": "$tag",
          "name": "TermKite $tag",
          "body": "- **APK SHA-256**: `$sha256`",
          "draft": false,
          "html_url": "https://github.com/zhengziyi0117/termkite/releases/tag/$tag",
          "published_at": "2026-12-15T00:00:00Z",
          "assets": [
            {
              "name": "TermKite-arm64.apk",
              "size": 1024,
              "browser_download_url": "https://github.com/zhengziyi0117/termkite/releases/download/$tag/TermKite-arm64.apk"
            },
            {
              "name": "TermKite-arm64.apk.sha256",
              "size": 84,
              "browser_download_url": "https://github.com/zhengziyi0117/termkite/releases/download/$tag/TermKite-arm64.apk.sha256"
            }
          ]
        }
    """.trimIndent()

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeUpdateTransport : UpdateTransport {
        val textResponses = mutableMapOf<String, Result<String>>()
        val downloadBytes = mutableMapOf<String, ByteArray>()
        var fetchCalls = 0
        var downloadCalls = 0

        override suspend fun fetchText(url: String, acceptHeader: String?, maxBytes: Long): Result<String> {
            fetchCalls++
            return textResponses[url] ?: Result.failure(IllegalStateException("Unexpected URL: $url"))
        }

        override suspend fun downloadToFile(
            url: String,
            targetFile: File,
            onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        ): Result<DownloadResult> {
            downloadCalls++
            val bytes = downloadBytes[url] ?: return Result.failure(IllegalStateException("Missing payload: $url"))
            targetFile.parentFile?.mkdirs()
            targetFile.writeBytes(bytes)
            onProgress(bytes.size.toLong(), bytes.size.toLong())
            val hex = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            return Result.success(DownloadResult(sha256Hex = hex, bytesWritten = bytes.size.toLong()))
        }
    }
}
