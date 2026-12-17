package io.github.zhengziyi0117.termkite.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.zhengziyi0117.termkite.data.ChatAttachment
import io.github.zhengziyi0117.termkite.data.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.engawapg.lib.zoomable.rememberZoomState
import net.engawapg.lib.zoomable.zoomable
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.R
import java.io.File

data class ParsedUserMessage(
    val cleanText: String,
    val imagePaths: List<String>,
    val filePaths: List<String>,
)

object UserMessageAttachmentParser {
    private val IMAGE_TAG_REGEX = Regex("""(?m)^\[图片]\s+(\S+)\s*$""")
    private val FILE_TAG_REGEX = Regex("""(?m)^\[附件]\s+(\S+)\s*$""")
    private val UPLOAD_PREFIX_REGEX = Regex("""^(?:img|att)_\d+_""")
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic")

    fun parse(rawText: String): ParsedUserMessage {
        val images = IMAGE_TAG_REGEX.findAll(rawText)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val files = FILE_TAG_REGEX.findAll(rawText)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val cleaned = FILE_TAG_REGEX.replace(IMAGE_TAG_REGEX.replace(rawText, ""), "").trim()
        return ParsedUserMessage(
            cleanText = cleaned,
            imagePaths = images,
            filePaths = files,
        )
    }

    fun displayFileName(remotePath: String): String {
        val base = remotePath.substringAfterLast('/').ifBlank { remotePath }
        return UPLOAD_PREFIX_REGEX.replaceFirst(base, "").ifBlank { base }
    }

    fun isImagePath(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in IMAGE_EXTENSIONS
    }
}

data class ImagePreviewRequest(
    val title: String,
    val remotePath: String,
    val localPreviewPath: String? = null,
    val fallbackThumbnail: Bitmap? = null,
    val sizeBytes: Long = 0L,
    val pendingAttachmentId: String? = null,
)

/**
 * ChatGPT-style pending attachment strip shown directly above the composer dock.
 * Images render as crisp 74dp square thumbnails with overlaid remove badge;
 * files and @remote references render as tappable preview cards.
 */
@Composable
fun ChatAttachmentPendingStrip(
    uploading: Boolean,
    attachments: List<ChatAttachment>,
    onPreviewImage: (ChatAttachment) -> Unit,
    onPreviewFile: (ChatAttachment) -> Unit,
    onRemove: (ChatAttachment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        if (uploading) {
            item(key = "uploading_card") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.primaryContainer,
                    modifier = Modifier.height(74.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = cs.onPrimaryContainer,
                        )
                        Text(
                            text = localized.getString(R.string.ai_uploading),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onPrimaryContainer,
                        )
                    }
                }
            }
        }
        items(attachments, key = { it.id }) { att ->
            if (att.isImage) {
                PendingImageTile(
                    attachment = att,
                    onClick = { onPreviewImage(att) },
                    onRemove = { onRemove(att) },
                )
            } else {
                PendingFileCard(
                    attachment = att,
                    onClick = { onPreviewFile(att) },
                    onRemove = { onRemove(att) },
                )
            }
        }
    }
}

@Composable
private fun PendingImageTile(
    attachment: ChatAttachment,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(74.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerHigh)
            .clickable(onClick = onClick),
    ) {
        val thumb = attachment.thumbnail
        if (thumb != null) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = attachment.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        // Subtle bottom size pill so users know it's tappable + uploaded
        if (attachment.sizeBytes > 0L) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)),
                        ),
                    )
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = formatByteSize(attachment.sizeBytes),
                    fontSize = 9.5.sp,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }

        // Floating circular remove button at top-right
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = localized.getString(R.string.ai_remove_image),
                tint = Color.White,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun PendingFileCard(
    attachment: ChatAttachment,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier
            .height(74.dp)
            .widthIn(min = 136.dp, max = 196.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, end = 28.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (attachment.isRemoteRef) cs.tertiaryContainer else cs.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (attachment.isRemoteRef) Icons.Rounded.Code else Icons.Rounded.Description,
                        contentDescription = null,
                        tint = if (attachment.isRemoteRef) cs.onTertiaryContainer else cs.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (attachment.isRemoteRef) "@${attachment.displayName}" else attachment.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 15.sp,
                    )
                    Text(
                        text = when {
                            attachment.isRemoteRef -> localized.getString(R.string.ai_tap_to_preview)
                            attachment.sizeBytes > 0L -> localized.getString(R.string.ai_preview, formatByteSize(attachment.sizeBytes))
                            else -> localized.getString(R.string.ai_tap_to_preview)
                        },
                        fontSize = 10.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHighest)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = localized.getString(R.string.ai_remove_file),
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

/**
 * Full-screen pinch-to-zoom image preview lightbox using net.engawapg.lib.zoomable.
 * Works for both local pending uploads (instant load) and remote SFTP images in sent bubbles.
 */
@Composable
fun FullScreenImagePreviewDialog(
    request: ImagePreviewRequest,
    sessionId: Long,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onRemovePending: (() -> Unit)? = null,
) {
    val localized = LocalResources.current
    var bitmap by remember(request.remotePath, request.localPreviewPath) {
        mutableStateOf<Bitmap?>(request.fallbackThumbnail)
    }
    var loading by remember(request.remotePath, request.localPreviewPath) { mutableStateOf(true) }
    var errorMsg by remember(request.remotePath, request.localPreviewPath) { mutableStateOf<String?>(null) }

    LaunchedEffect(sessionId, request.remotePath, request.localPreviewPath) {
        loading = true
        errorMsg = null
        val localBmp = request.localPreviewPath?.let { path ->
            withContext(Dispatchers.IO) { decodeLocalHighRes(File(path), maxDim = 2048) }
        }
        if (localBmp != null) {
            bitmap = localBmp
            loading = false
            return@LaunchedEffect
        }
        sessionManager.sftpLoadImagePreview(sessionId, request.remotePath)
            .onSuccess { bmp -> bitmap = bmp }
            .onFailure { err ->
                if (bitmap == null) {
                    errorMsg = err.message ?: localized.getString(R.string.ai_could_not_load_image)
                }
            }
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f)),
        ) {
            val loaded = bitmap
            when {
                loaded != null -> {
                    val zoomState = rememberZoomState(
                        contentSize = androidx.compose.ui.geometry.Size(
                            loaded.width.toFloat(),
                            loaded.height.toFloat(),
                        ),
                    )
                    Image(
                        bitmap = loaded.asImageBitmap(),
                        contentDescription = request.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .zoomable(zoomState),
                    )
                }
                loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                        )
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = errorMsg ?: localized.getString(R.string.ai_cannot_preview_image),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            // Top overlay bar with title, optional remove button, and close button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent),
                        ),
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = request.title.ifBlank { UserMessageAttachmentParser.displayFileName(request.remotePath) },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = buildString {
                            if (request.sizeBytes > 0L) {
                                append(formatByteSize(request.sizeBytes))
                                append(" · ")
                            }
                            append(request.remotePath)
                        }
                        Text(
                            text = meta,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (onRemovePending != null) {
                        IconButton(
                            onClick = {
                                onRemovePending()
                                onDismiss()
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = localized.getString(R.string.ai_remove_attachment),
                                tint = Color(0xFFFF8A80),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = localized.getString(R.string.ai_close_preview),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Bottom zoom hint while loading high-res over thumbnail
            if (loading && loaded != null) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 28.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp,
                            color = Color.White,
                        )
                        Text(
                            text = localized.getString(R.string.ai_loading_full_resolution_image),
                            fontSize = 11.5.sp,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

private fun decodeLocalHighRes(file: File, maxDim: Int): Bitmap? {
    if (!file.exists() || !file.isFile) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()
}
