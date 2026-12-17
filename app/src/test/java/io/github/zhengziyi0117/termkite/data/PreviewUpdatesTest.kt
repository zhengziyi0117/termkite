package io.github.zhengziyi0117.termkite.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewUpdatesTest {
    @get:Rule val folder = TemporaryFolder()
    private val hash65 = "a".repeat(64)
    private val hash66 = "b".repeat(64)

    private fun metadata(build: Int = 65, digest: String = hash65) = """
        {"tag_name":"preview","name":"TermKite Preview (v3.14.1-preview #$build)","prerelease":true,
        "body":"Rolling native Android ARM64 preview built from `main` (v3.14.1-preview, versionCode 334, commit `c2ad3ca`, build #$build).\n- **APK SHA-256**: `$digest`",
        "assets":[{"name":"TermKite-arm64.apk","size":1200,"browser_download_url":"https://example.test/preview/TermKite-arm64.apk"},
        {"name":"TermKite-arm64.apk.sha256","browser_download_url":"https://example.test/preview/TermKite-arm64.apk.sha256"}]}
    """.trimIndent()

    @Test fun sameVersionPreviewUsesInstalledBuildNotTagTimestampOrPreferences() {
        val r = parseReleaseInfo(metadata(), true).getOrThrow()
        assertEquals("v3.14.1-preview #65", r.displayVersion)
        assertEquals(UpdateDecision.NEWER, r.compareWithInstalled("3.14.1-preview", 334, 64) { error("No hash needed") })
        assertEquals(UpdateDecision.NO_UPDATE, r.compareWithInstalled("3.14.1-preview", 334, 65) { error("No hash needed") })
        assertEquals(UpdateDecision.NO_UPDATE, r.compareWithInstalled("3.14.1-preview", 334, 66) { error("No rollback") })
        assertEquals(UpdateDecision.NO_UPDATE, r.compareWithInstalled("3.14.1", 335, 0) { null })
        assertEquals(UpdateDecision.NO_UPDATE, r.compareWithInstalled("3.14.0", 335, 0) { null })
        assertEquals(UpdateDecision.NEWER, r.compareWithInstalled("3.14.0", 333, 0) { null })
        assertEquals(UpdateDecision.NO_UPDATE, r.compareWithInstalled("3.14.1-preview", 334, 0) { hash65 })
        assertEquals(UpdateDecision.UNKNOWN_BUILD, r.compareWithInstalled("3.14.1-preview", 334, 0) { hash66 })
    }

    @Test fun versionedMachineManifestAndGithubAssetDigestAreValidated() {
        val body = """A future release description.
            |<!-- termkite-preview-v1 {"version":"3.14.1-preview","code":334,"run":65} -->
        """.trimMargin()
        assertEquals(PreviewBuild("3.14.1-preview", 334, 65), readPreviewBuild(body))
        assertTrue(runCatching { readPreviewBuild(body.replace("334", "-1")) }.isFailure)
        assertTrue(runCatching { readPreviewBuild(body.replace("v1 ", "v2 ")) }.isFailure)
        val stale = metadata().replace("\"size\":1200", "\"size\":1200,\"digest\":\"sha256:$hash66\"")
        assertTrue(parseReleaseInfo(stale, true).isFailure)
    }

    @Test fun wrongChannelMissingIdentityOrArtifactIsRejected() {
        assertTrue(parseReleaseInfo(metadata()).isFailure)
        for ((old, new) in listOf("334" to "?", "build #65" to "build #-1", hash65 to "not-a-digest",
            "\"prerelease\":true" to "\"prerelease\":false", "\"size\":1200" to "\"size\":0",
            "TermKite-arm64.apk" to "TermKite-x86.apk", "\"preview\"" to "\"v3.15.0\"")) {
            assertTrue(old, parseReleaseInfo(metadata().replace(old,new), true).isFailure)
        }
    }

    private class Fixture(var json: String) : UpdateTransport {
        val requests = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        var sidecar: String? = null
        var payload: ByteArray? = null
        var downloads = 0
        override suspend fun fetchText(url: String, acceptHeader: String?, maxBytes: Long): Result<String> {
            requests += url
            gate?.await()
            return when {
                url == AppUpdateCoordinator.PREVIEW_RELEASE_API_URL -> Result.success(json)
                url.endsWith(".sha256") -> Result.success(sidecar ?: error("No sidecar"))
                else -> Result.failure(IllegalStateException("No release"))
            }
        }
        override suspend fun downloadToFile(url: String, targetFile: File, onProgress: (Long, Long) -> Unit): Result<DownloadResult> {
            downloads++
            val bytes = checkNotNull(payload) { "Should not download unexpected bytes" }
            targetFile.writeBytes(bytes)
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            return Result.success(DownloadResult(digest, bytes.size.toLong()))
        }
    }

    @Test fun switchedChannelUsesOnlyItsEndpointAndPersistedBuildSpecificIgnore() = runTest {
        var prefs = AppPreferences(autoCheckUpdates = false)
        val fixtures = Fixture(metadata())
        var time = 100_000_000L
        fun coordinator() = AppUpdateCoordinator(this, folder.root, "3.14.1-preview", fixtures,
            ApkArchiveValidator { _, _ -> null }, { prefs }, { prefs = it(prefs) }, { time }, 334, 64)
        val c = coordinator()
        c.checkForUpdatesIfDue()
        assertTrue(fixtures.requests.isEmpty())
        c.setPreviewUpdates(true)
        assertFalse(prefs.autoCheckUpdates)
        c.checkForUpdates(manual = true)
        advanceUntilIdle()
        assertEquals(listOf(AppUpdateCoordinator.PREVIEW_RELEASE_API_URL), fixtures.requests)
        val first = (c.status.value as AppUpdateStatus.UpdateAvailable).release
        c.ignoreRelease(first.identity)
        prefs = prefs.copy(autoCheckUpdates = true)
        time += AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS
        val nextStart = coordinator()
        nextStart.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertNull(nextStart.pendingAutoPrompt.value)
        fixtures.json = metadata(66, hash66)
        time += AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS
        val newBuild = coordinator()
        newBuild.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertEquals(66L, newBuild.pendingAutoPrompt.value?.previewBuild?.run)
        time += AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS
        val restarted = coordinator()
        restarted.checkForUpdatesIfDue()
        advanceUntilIdle()
        assertNull(restarted.pendingAutoPrompt.value)
        restarted.setPreviewUpdates(false)
        assertEquals(AppUpdateStatus.Idle, restarted.status.value)
        restarted.downloadUpdate(first)
        assertEquals(AppUpdateStatus.Idle, restarted.status.value)
        restarted.checkForUpdates(true)
        advanceUntilIdle()
        assertEquals(AppUpdateCoordinator.LATEST_RELEASE_API_URL, fixtures.requests.last())
        assertTrue(restarted.status.value is AppUpdateStatus.Error)
    }

    @Test fun restartReusesOnlyTheSameVerifiedPreviewAndInstallNeverStartsHere() = runTest {
        val bytes = "verified-preview-fixture".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val fixtures = Fixture(metadata(digest = digest)).apply { payload = bytes; sidecar = digest }
        var prefs = AppPreferences(previewUpdates = true)
        var validations = 0
        fun coordinator() = AppUpdateCoordinator(this, folder.root, "3.14.1-preview", fixtures,
            ApkArchiveValidator { _, release -> validations++; assertEquals(65L, release.previewBuild?.run); null },
            { prefs }, { prefs = it(prefs) }, currentVersionCode = 334, installedPreviewBuild = 64)
        repeat(2) {
            val c = coordinator()
            c.checkForUpdates(true)
            advanceUntilIdle()
            val release = (c.status.value as AppUpdateStatus.UpdateAvailable).release
            c.downloadUpdate(release)
            advanceUntilIdle()
            val ready = c.status.value as AppUpdateStatus.ReadyToInstall
            assertTrue(ready.apkPath.contains(release.identity))
            assertEquals(digest, ready.verifiedSha256)
        }
        assertEquals(1, fixtures.downloads)
        assertEquals(2, validations)
    }

    @Test fun halfPublishedPreviewAndSwitchWhileCheckingFailClosed() = runTest {
        var prefs = AppPreferences(previewUpdates = true)
        val fixtures = Fixture(metadata()).apply { gate = CompletableDeferred() }
        val c = AppUpdateCoordinator(this, folder.root, "3.14.1-preview", fixtures,
            ApkArchiveValidator { _, _ -> null }, { prefs }, { prefs = it(prefs) },
            currentVersionCode = 334, installedPreviewBuild = 64)
        c.checkForUpdates(true)
        runCurrent()
        c.setPreviewUpdates(false)
        assertTrue(prefs.previewUpdates)
        fixtures.gate!!.complete(Unit)
        advanceUntilIdle()
        val release = (c.status.value as AppUpdateStatus.UpdateAvailable).release
        fixtures.sidecar = hash66
        c.downloadUpdate(release)
        advanceUntilIdle()
        assertTrue(c.status.value is AppUpdateStatus.Error)
        assertTrue(folder.root.listFiles().isNullOrEmpty())
        assertEquals(0, fixtures.downloads)
    }
}
