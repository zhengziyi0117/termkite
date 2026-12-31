package io.github.zhengziyi0117.termkite.data

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.zhengziyi0117.termkite.nativecore.SftpPreviewFileDto
import java.io.File
import java.util.UUID

enum class RemotePreviewRoute {
    PDF,
    IMAGE,
    SVG,
    MARKDOWN,
    TEXT,
}

object RemotePreviewLimits {
    const val PDF_MAX_BYTES: Long = 50L * 1024L * 1024L
    const val EXTERNAL_OPEN_MAX_BYTES: Long = 50L * 1024L * 1024L
    const val IMAGE_MAX_BYTES: Long = 25L * 1024L * 1024L
    const val STALE_CACHE_MS: Long = 15L * 60L * 1000L
}

data class StagedRemotePreview(
    val file: File,
    val meta: SftpPreviewFileDto,
)

private val RASTER_IMAGE_EXTENSIONS = setOf(
    "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif",
)

private val MARKDOWN_EXTENSIONS = setOf("md", "markdown", "mdx")

fun classifyPreviewRouteByName(fileNameOrPath: String): RemotePreviewRoute {
    val name = fileNameOrPath.substringAfterLast('/')
    val dotIdx = name.lastIndexOf('.')
    val ext = if (dotIdx > 0 && dotIdx < name.lastIndex) {
        name.substring(dotIdx + 1).lowercase()
    } else {
        ""
    }
    return when {
        ext == "pdf" -> RemotePreviewRoute.PDF
        ext in RASTER_IMAGE_EXTENSIONS -> RemotePreviewRoute.IMAGE
        ext == "svg" -> RemotePreviewRoute.SVG
        ext in MARKDOWN_EXTENSIONS -> RemotePreviewRoute.MARKDOWN
        else -> RemotePreviewRoute.TEXT
    }
}

fun sanitizePreviewFileName(rawName: String, fallback: String = "preview.bin"): String {
    val leaf = rawName
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace('\u0000', '_')
        .trim()
    val cleaned = buildString(leaf.length) {
        for (ch in leaf) {
            when {
                ch.isISOControl() -> append('_')
                ch == '/' || ch == '\\' || ch == ':' || ch == '*' || ch == '?' || ch == '"' || ch == '<' || ch == '>' || ch == '|' -> append('_')
                else -> append(ch)
            }
        }
    }.trim().trimStart('.')
    if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
        return fallback
    }
    if (cleaned.length <= 96) {
        return cleaned
    }
    val dotIdx = cleaned.lastIndexOf('.')
    if (dotIdx > 0 && cleaned.length - dotIdx <= 16) {
        val ext = cleaned.substring(dotIdx)
        val stem = cleaned.substring(0, (96 - ext.length).coerceAtLeast(1))
        return stem + ext
    }
    return cleaned.take(96)
}

object RemotePreviewCache {
    private const val PREVIEW_ROOT_DIR = "preview"

    fun rootDir(context: Context): File = File(context.cacheDir, PREVIEW_ROOT_DIR)

    fun allocateStagedFile(
        context: Context,
        remotePath: String,
        bucket: String = "inline",
    ): File {
        val safeBucket = bucket.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "inline" }
        val token = UUID.randomUUID().toString().replace("-", "").take(16)
        val dir = File(File(rootDir(context), safeBucket), token)
        dir.mkdirs()
        val safeName = sanitizePreviewFileName(remotePath)
        return File(dir, safeName)
    }

    fun deleteStagedFile(context: Context, file: File?) {
        if (file == null) return
        runCatching {
            val rootCanonical = rootDir(context).canonicalPath
            val fileCanonical = file.canonicalPath
            if (!fileCanonical.startsWith("$rootCanonical${File.separator}")) {
                return
            }
            file.delete()
            val parent = file.parentFile
            if (parent != null && parent.canonicalPath.startsWith("$rootCanonical${File.separator}")) {
                parent.deleteRecursively()
            }
        }
    }

    fun pruneStaleFiles(
        context: Context,
        maxAgeMs: Long = RemotePreviewLimits.STALE_CACHE_MS,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        runCatching {
            val root = rootDir(context)
            if (!root.isDirectory) return
            root.listFiles()?.forEach { bucketDir ->
                if (!bucketDir.isDirectory) {
                    if (nowMs - bucketDir.lastModified() > maxAgeMs) bucketDir.delete()
                } else {
                    bucketDir.listFiles()?.forEach { entry ->
                        if (nowMs - entry.lastModified() > maxAgeMs) {
                            entry.deleteRecursively()
                        }
                    }
                }
            }
        }
    }
}

fun openStagedFileExternally(
    context: Context,
    file: File,
    mimeType: String,
    chooserTitle: String? = null,
): Result<Unit> = runCatching {
    require(file.isFile) { "Preview file is missing" }
    val authority = "${context.packageName}.fileprovider"
    val uri = FileProvider.getUriForFile(context, authority, file)
    val effectiveMime = mimeType.trim().ifEmpty { "*/*" }
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, effectiveMime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val launchIntent = if (chooserTitle != null) {
        Intent.createChooser(viewIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    } else {
        viewIntent.apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
    try {
        context.startActivity(launchIntent)
    } catch (e: ActivityNotFoundException) {
        throw IllegalStateException("No installed app can open this file ($effectiveMime)", e)
    }
}
