package io.github.zhengziyi0117.termkite.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.svg.SvgDecoder
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.RemotePreviewCache
import io.github.zhengziyi0117.termkite.data.RemotePreviewLimits
import io.github.zhengziyi0117.termkite.data.RemotePreviewRoute
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.StagedRemotePreview
import io.github.zhengziyi0117.termkite.data.openStagedFileExternally
import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.engawapg.lib.zoomable.rememberZoomState
import net.engawapg.lib.zoomable.zoomable
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_PDF_CACHE_KB = 32 * 1024 // 32 MB bitmap LRU cache
private const val MIN_PDF_RENDER_WIDTH_PX = 480
private const val MAX_PDF_RENDER_WIDTH_PX = 1800
private const val MAX_PDF_RENDER_HEIGHT_PX = 3600

private sealed interface PdfOpenResult {
    data class Ready(val session: PdfDocumentSession) : PdfOpenResult
    data object PasswordProtected : PdfOpenResult
    data class Failed(val message: String) : PdfOpenResult
}

private class PdfDocumentSession private constructor(
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val pageCount: Int,
    val defaultAspectRatio: Float,
) {
    private val mutex = Mutex()

    @Volatile
    private var closed = false

    private val cache = object : LruCache<Int, Bitmap>(MAX_PDF_CACHE_KB) {
        override fun sizeOf(key: Int, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    suspend fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int,
    ): Pair<Bitmap, Float>? = withContext(Dispatchers.IO) {
        if (closed || pageIndex !in 0 until pageCount) return@withContext null
        val desiredWidth = targetWidthPx.coerceIn(MIN_PDF_RENDER_WIDTH_PX, MAX_PDF_RENDER_WIDTH_PX)

        mutex.withLock {
            if (closed || pageIndex !in 0 until pageCount) return@withContext null
            val cached = cache.get(pageIndex)
            if (cached != null && !cached.isRecycled && abs(cached.width - desiredWidth) <= desiredWidth / 10) {
                val ratio = cached.width.toFloat() / cached.height.coerceAtLeast(1).toFloat()
                return@withContext cached to ratio
            }

            runCatching {
                renderer.openPage(pageIndex).use { page ->
                    val pageW = page.width.coerceAtLeast(1)
                    val pageH = page.height.coerceAtLeast(1)
                    val ratio = (pageW.toFloat() / pageH.toFloat()).coerceIn(0.25f, 4.0f)
                    val renderW = desiredWidth
                    val renderH = (renderW / ratio).roundToInt().coerceIn(1, MAX_PDF_RENDER_HEIGHT_PX)
                    val bitmap = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(pageIndex, bitmap)
                    bitmap to ratio
                }
            }.getOrNull()
        }
    }

    suspend fun close() {
        closed = true
        withContext(Dispatchers.IO) {
            mutex.withLock {
                cache.evictAll()
                runCatching { renderer.close() }
                runCatching { descriptor.close() }
            }
        }
    }

    companion object {
        suspend fun open(file: File): PdfOpenResult = withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val count = renderer.pageCount
                val firstRatio = if (count > 0) {
                    renderer.openPage(0).use { p ->
                        (p.width.coerceAtLeast(1).toFloat() / p.height.coerceAtLeast(1).toFloat())
                            .coerceIn(0.25f, 4.0f)
                    }
                } else {
                    0.707f
                }
                PdfOpenResult.Ready(
                    PdfDocumentSession(
                        descriptor = pfd,
                        renderer = renderer,
                        pageCount = count,
                        defaultAspectRatio = firstRatio,
                    ),
                )
            } catch (_: SecurityException) {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                PdfOpenResult.PasswordProtected
            } catch (e: Throwable) {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                PdfOpenResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }
}

private val pdfCloseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class RemoteBinaryPreviewState(
    val initialRoute: RemotePreviewRoute,
) {
    var loading by mutableStateOf(
        initialRoute == RemotePreviewRoute.PDF || initialRoute == RemotePreviewRoute.IMAGE,
    )
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    var previewBitmap by mutableStateOf<Bitmap?>(null)
        internal set
    var stagedPdf by mutableStateOf<StagedRemotePreview?>(null)
        internal set
    var stagedFallback by mutableStateOf<StagedRemotePreview?>(null)
        internal set
    var promotedToBinary by mutableStateOf(false)
        internal set
    var openingExternal by mutableStateOf(false)
        internal set
    var externalError by mutableStateOf<String?>(null)
        internal set
    internal var retainInlineForExternal: Boolean = false

    val hasInlineMedia: Boolean
        get() = previewBitmap != null || stagedPdf != null

    val stagedSizeBytes: Long
        get() = stagedPdf?.meta?.size ?: stagedFallback?.meta?.size ?: 0L

    val stagedMimeType: String
        get() = stagedPdf?.meta?.mimeType
            ?: stagedFallback?.meta?.mimeType
            ?: ""
}

@Composable
fun rememberRemoteBinaryPreviewState(
    sessionId: Long,
    remotePath: String,
    initialRoute: RemotePreviewRoute,
    loadedContent: SftpFileContentDto?,
    sessionManager: SessionManager,
): Pair<RemoteBinaryPreviewState, (mimeHint: String) -> Unit> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(sessionId, remotePath, initialRoute) {
        RemoteBinaryPreviewState(initialRoute)
    }

    suspend fun loadPdfStage() {
        state.loading = true
        state.error = null
        state.stagedPdf = null
        state.stagedFallback = null
        sessionManager.sftpStagePreviewFile(
            sessionId = sessionId,
            remotePath = remotePath,
            maxBytes = RemotePreviewLimits.PDF_MAX_BYTES,
            bucket = "inline",
        ).onSuccess { staged ->
            if (staged.meta.kind == "pdf") {
                state.stagedPdf = staged
            } else {
                state.stagedFallback = staged
                state.promotedToBinary = true
            }
        }.onFailure { err ->
            state.error = err.message ?: context.getString(R.string.workspace_pdf_open_failed, "SFTP")
        }
        state.loading = false
    }

    suspend fun loadImageStage() {
        state.loading = true
        state.error = null
        state.previewBitmap = null
        sessionManager.sftpLoadImagePreview(sessionId, remotePath)
            .onSuccess { bmp -> state.previewBitmap = bmp }
            .onFailure { err ->
                state.error = err.message ?: context.getString(R.string.workspace_load_image_failed)
            }
        state.loading = false
    }

    LaunchedEffect(sessionId, remotePath, initialRoute) {
        when (initialRoute) {
            RemotePreviewRoute.PDF -> loadPdfStage()
            RemotePreviewRoute.IMAGE -> loadImageStage()
            else -> {
                state.loading = false
            }
        }
    }

    // Automatic magic-byte promotion when Rust read_text discovers a PDF/image without a matching extension.
    LaunchedEffect(sessionId, remotePath, loadedContent?.isBinary, loadedContent?.detectedKind) {
        if (initialRoute == RemotePreviewRoute.PDF || initialRoute == RemotePreviewRoute.IMAGE) {
            return@LaunchedEffect
        }
        val content = loadedContent ?: return@LaunchedEffect
        if (!content.isBinary) return@LaunchedEffect
        when (content.detectedKind) {
            "pdf" -> if (state.stagedPdf == null && !state.loading) {
                state.promotedToBinary = true
                loadPdfStage()
            }
            "image" -> if (state.previewBitmap == null && !state.loading) {
                state.promotedToBinary = true
                loadImageStage()
            }
        }
    }

    DisposableEffect(sessionId, remotePath, state) {
        onDispose {
            if (!state.retainInlineForExternal) {
                RemotePreviewCache.deleteStagedFile(context, state.stagedPdf?.file)
                RemotePreviewCache.deleteStagedFile(context, state.stagedFallback?.file)
            }
        }
    }

    val openExternally: (String) -> Unit = { mimeHint ->
        if (!state.openingExternal) {
            scope.launch {
                state.openingExternal = true
                state.externalError = null
                val existing = state.stagedPdf ?: state.stagedFallback
                val targetResult: Result<Pair<File, String>> = if (existing != null && existing.file.isFile) {
                    state.retainInlineForExternal = true
                    Result.success(
                        existing.file to existing.meta.mimeType.ifBlank { mimeHint },
                    )
                } else {
                    sessionManager.sftpStagePreviewFile(
                        sessionId = sessionId,
                        remotePath = remotePath,
                        maxBytes = RemotePreviewLimits.EXTERNAL_OPEN_MAX_BYTES,
                        bucket = "external",
                    ).map { staged ->
                        staged.file to staged.meta.mimeType.ifBlank { mimeHint }
                    }
                }
                targetResult.onSuccess { (file, mime) ->
                    openStagedFileExternally(
                        context = context,
                        file = file,
                        mimeType = mime.ifBlank { "*/*" },
                        chooserTitle = context.getString(R.string.workspace_open_with_other_app),
                    ).onFailure { err ->
                        state.externalError = err.message ?: context.getString(R.string.workspace_no_app_for_file)
                    }
                }.onFailure { err ->
                    state.externalError = err.message ?: context.getString(R.string.workspace_no_app_for_file)
                }
                state.openingExternal = false
            }
        }
    }

    return state to openExternally
}

@Composable
fun PdfPreviewPane(
    file: File,
    fileName: String,
    modifier: Modifier = Modifier,
    onOpenExternally: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var openResult by remember(file.absolutePath) { mutableStateOf<PdfOpenResult?>(null) }

    LaunchedEffect(file.absolutePath) {
        openResult = PdfDocumentSession.open(file)
    }

    DisposableEffect(file.absolutePath) {
        onDispose {
            val session = (openResult as? PdfOpenResult.Ready)?.session
            if (session != null) {
                pdfCloseScope.launch { session.close() }
            }
        }
    }

    when (val result = openResult) {
        null -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExpressiveLoadingIndicator(size = 42.dp)
                    Text(
                        text = stringResource(R.string.workspace_pdf_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        PdfOpenResult.PasswordProtected -> {
            PdfFallbackCard(
                message = stringResource(R.string.workspace_pdf_password_protected),
                onOpenExternally = onOpenExternally,
                onDownload = onDownload,
                modifier = modifier,
            )
        }

        is PdfOpenResult.Failed -> {
            PdfFallbackCard(
                message = stringResource(R.string.workspace_pdf_open_failed, result.message),
                onOpenExternally = onOpenExternally,
                onDownload = onDownload,
                modifier = modifier,
            )
        }

        is PdfOpenResult.Ready -> {
            val session = result.session
            if (session.pageCount <= 0) {
                PdfFallbackCard(
                    message = stringResource(R.string.workspace_pdf_empty),
                    onOpenExternally = onOpenExternally,
                    onDownload = onDownload,
                    modifier = modifier,
                )
                return
            }

            val listState = rememberLazyListState()
            val zoomState = rememberZoomState()
            val pageRatios = remember(session) { mutableStateMapOf<Int, Float>() }
            val currentPage by remember(listState) {
                derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, session.pageCount - 1) }
            }
            val isZoomed by remember(zoomState) {
                derivedStateOf { zoomState.scale > 1.05f }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.surfaceContainerHigh,
                modifier = modifier,
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val targetWidthPx = remember(maxWidth, density) {
                        val contentDp = (maxWidth - 24.dp).coerceAtLeast(180.dp)
                        with(density) { contentDp.toPx().roundToInt() }
                            .coerceIn(MIN_PDF_RENDER_WIDTH_PX, MAX_PDF_RENDER_WIDTH_PX)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zoomable(zoomState),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 12.dp,
                                bottom = 72.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(
                                count = session.pageCount,
                                key = { idx -> idx },
                            ) { pageIndex ->
                                PdfPageCard(
                                    session = session,
                                    pageIndex = pageIndex,
                                    targetWidthPx = targetWidthPx,
                                    aspectRatio = pageRatios[pageIndex] ?: session.defaultAspectRatio,
                                    fileName = fileName,
                                    onMeasuredRatio = { ratio -> pageRatios[pageIndex] = ratio },
                                )
                            }
                        }
                    }

                    // Bottom floating M3E page navigation & zoom reset pill
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerHighest.copy(alpha = 0.94f),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            IconButton(
                                enabled = currentPage > 0,
                                onClick = {
                                    scope.launch {
                                        listState.animateScrollToItem((currentPage - 1).coerceAtLeast(0))
                                    }
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.ChevronLeft,
                                    contentDescription = stringResource(R.string.workspace_pdf_prev_page),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                text = stringResource(
                                    R.string.workspace_pdf_page_indicator,
                                    currentPage + 1,
                                    session.pageCount,
                                ),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = cs.onSurface,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                            IconButton(
                                enabled = currentPage < session.pageCount - 1,
                                onClick = {
                                    scope.launch {
                                        listState.animateScrollToItem(
                                            (currentPage + 1).coerceAtMost(session.pageCount - 1),
                                        )
                                    }
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = stringResource(R.string.workspace_pdf_next_page),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            AnimatedVisibility(visible = isZoomed) {
                                IconButton(
                                    onClick = { scope.launch { zoomState.reset() } },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.ZoomOutMap,
                                        contentDescription = stringResource(R.string.workspace_pdf_reset_zoom),
                                        tint = cs.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageCard(
    session: PdfDocumentSession,
    pageIndex: Int,
    targetWidthPx: Int,
    aspectRatio: Float,
    fileName: String,
    onMeasuredRatio: (Float) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var rendered by remember(session, pageIndex, targetWidthPx) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(session, pageIndex, targetWidthPx) {
        val result = session.renderPage(pageIndex, targetWidthPx)
        if (result != null) {
            rendered = result.first
            onMeasuredRatio(result.second)
        }
    }

    val pageLabel = "$fileName · ${pageIndex + 1}"
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .semantics { contentDescription = pageLabel },
    ) {
        val bmp = rendered
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cs.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

@Composable
private fun PdfFallbackCard(
    message: String,
    onOpenExternally: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(cs.errorContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PictureAsPdf,
                    contentDescription = null,
                    tint = cs.onErrorContainer,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onOpenExternally != null) {
                    Button(onClick = onOpenExternally) {
                        Icon(
                            Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.workspace_open_with_other_app))
                    }
                }
                if (onDownload != null) {
                    FilledTonalButton(onClick = onDownload) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.workspace_download_local))
                    }
                }
            }
        }
    }
}

@Composable
fun SvgPreviewPane(
    svgContent: String,
    fileName: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val zoomState = rememberZoomState()
    val svgImageLoader = remember(context) {
        ImageLoader.Builder(context)
            .components {
                add(SvgDecoder.Factory())
            }
            .build()
    }
    DisposableEffect(svgImageLoader) {
        onDispose { svgImageLoader.shutdown() }
    }
    val svgBytes = remember(svgContent) { svgContent.toByteArray(Charsets.UTF_8) }
    val request = remember(context, svgBytes) {
        ImageRequest.Builder(context)
            .data(svgBytes)
            .build()
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier,
    ) {
        SubcomposeAsyncImage(
            model = request,
            imageLoader = svgImageLoader,
            contentDescription = fileName,
            contentScale = ContentScale.Fit,
            loading = {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ExpressiveLoadingIndicator(size = 36.dp)
                }
            },
            error = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.workspace_load_image_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.error,
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .zoomable(zoomState)
                .padding(12.dp),
        )
    }
}

@Composable
fun BinaryFilePreviewFallback(
    sizeLabel: String,
    mimeType: String,
    openingExternal: Boolean,
    externalError: String?,
    onOpenExternally: () -> Unit,
    onDownload: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.InsertDriveFile,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = stringResource(R.string.workspace_binary_file, sizeLabel),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
                textAlign = TextAlign.Center,
            )
            if (mimeType.isNotBlank() && mimeType != "application/octet-stream") {
                Surface(
                    shape = CircleShape,
                    color = cs.secondaryContainer,
                ) {
                    Text(
                        text = mimeType,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
            if (!externalError.isNullOrBlank()) {
                Text(
                    text = externalError,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.error,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !openingExternal,
                    onClick = onOpenExternally,
                ) {
                    if (openingExternal) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = cs.onPrimary,
                        )
                    } else {
                        Icon(
                            Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (openingExternal) {
                            stringResource(R.string.workspace_opening_external)
                        } else {
                            stringResource(R.string.workspace_open_with_other_app)
                        },
                    )
                }
                if (onDownload != null) {
                    FilledTonalButton(onClick = onDownload) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.workspace_download_local))
                    }
                }
            }
        }
    }
}
