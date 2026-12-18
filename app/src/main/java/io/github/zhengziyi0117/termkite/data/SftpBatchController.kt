package io.github.zhengziyi0117.termkite.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.nativecore.BatchSftpBridge
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** One bounded queue at a time. Runs in the connection owner's scope, never in a Compose row. */
internal class SftpBatchController(
    private val app: Context,
    private val scope: CoroutineScope,
    private val online: (BatchOwner) -> Boolean,
) {
    private val results = MutableStateFlow<Map<BatchOwner, BatchProgress>>(emptyMap())
    val state = results.asStateFlow()
    private var active: BatchOwner? = null
    private var stop = AtomicBoolean(false)
    private val manager
        get() = app.getSystemService(NotificationManager::class.java)

    private var lastNotice = 0L

    @Synchronized
    fun cancel(owner: BatchOwner) {
        if (owner == active) stop.set(true)
    }

    @Synchronized
    fun clear(owner: BatchOwner) {
        if (active != owner) results.update { it - owner }
    }

    @Synchronized
    fun start(plan: BatchPlan, destination: Uri? = null): Boolean {
        if (
            active != null ||
                !online(plan.owner) ||
                (plan.action == BatchAction.DOWNLOAD && destination == null)
        )
            return false
        active = plan.owner
        val token = AtomicBoolean(false)
        stop = token
        // Keep recent reports bounded across reconnects.
        results.update {
            (it - plan.owner).entries.takeLastEntries(7).associate { e -> e.key to e.value } +
                (plan.owner to BatchProgress(plan))
        }
        scope.launch(Dispatchers.IO) {
            var p = BatchProgress(plan)
            var committed = 0L
            fun publish(inFile: Long = 0) {
                p =
                    p.copy(
                        bytes =
                            (committed + inFile.coerceIn(0, plan.totalBytes - committed))
                                .coerceAtMost(plan.totalBytes)
                    )
                results.update { it + (plan.owner to p) }
                notify(p)
            }
            fun stopped() = token.get() || !online(plan.owner)
            try {
                for (entry in plan.files) {
                    if (stopped()) break
                    p = p.copy(current = entry.path)
                    publish()
                    try {
                        if (plan.action == BatchAction.DOWNLOAD) {
                            download(
                                entry,
                                plan.owner,
                                requireNotNull(destination),
                                ::stopped,
                                ::publish,
                            )
                            committed += entry.size
                        } else {
                            // Do not cancel or retry an in-flight mutation; keep the actual
                            // acknowledgement.
                            val err =
                                BatchSftpBridge.checkedItem(
                                    plan.owner.sessionId,
                                    entry.path,
                                    kind(entry),
                                    entry.size,
                                    entry.modifiedSec,
                                    "",
                                    "",
                                )
                            check(err.isEmpty()) { err }
                        }
                        p = p.copy(done = p.done + entry.path)
                    } catch (e: BatchStopped) {
                        break
                    } catch (e: Exception) {
                        p =
                            p.copy(
                                failed =
                                    p.failed +
                                        (entry.path to (e.localizedMessage ?: "Failed").take(300))
                            )
                    }
                    publish()
                }
            } finally {
                p = p.copy(current = null, running = false, cancelled = stopped())
                publish()
                synchronized(this@SftpBatchController) { active = null }
            }
        }
        return true
    }

    private fun <T> Iterable<T>.takeLastEntries(count: Int) = toList().takeLast(count)

    private class BatchStopped : Exception()

    private fun kind(e: SftpEntryDto) = if (e.isSymlink) 2 else if (e.isDir) 1 else 0

    private suspend fun download(
        e: SftpEntryDto,
        owner: BatchOwner,
        tree: Uri,
        stopped: () -> Boolean,
        progress: (Long) -> Unit,
    ) = coroutineScope {
        val resolver = app.contentResolver
        val id = DocumentsContract.getTreeDocumentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        // Only publish a newly created document. Never open an existing name for truncation.
        fun conflict(): Boolean =
            resolver
                .query(
                    children,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null,
                )
                ?.use { c ->
                    var seen = 0
                    while (c.moveToNext()) {
                        check(++seen <= 16_384) {
                            app.getString(R.string.batch_destination_too_large)
                        }
                        if (c.getString(0) == e.name) return@use true
                    }
                    false
                } ?: error("Cannot check destination")
        check(!conflict()) { app.getString(R.string.batch_name_exists) }
        check(app.cacheDir.usableSpace >= e.size) { app.getString(R.string.batch_not_enough_space) }
        val temp = File.createTempFile("sftp-batch-", ".part", app.cacheDir)
        try {
            val lease = File.createTempFile("sftp-batch-", ".lease", app.cacheDir)
            try {
                val worker =
                    async(Dispatchers.IO) {
                        BatchSftpBridge.checkedItem(
                            owner.sessionId,
                            e.path,
                            0,
                            e.size,
                            e.modifiedSec,
                            temp.absolutePath,
                            lease.absolutePath,
                        )
                    }
                while (!worker.isCompleted) {
                    if (stopped()) {
                        lease.delete()
                    } else {
                        progress(temp.length().coerceAtMost(e.size))
                    }
                    delay(150)
                }
                val error = worker.await()
                if (stopped()) throw BatchStopped()
                check(error.isEmpty()) { error }
            } finally {
                lease.delete()
            }
            if (stopped()) throw BatchStopped()
            check(!conflict()) { app.getString(R.string.batch_name_exists) }
            val child =
                DocumentsContract.createDocument(
                    resolver,
                    parent,
                    "application/octet-stream",
                    e.name,
                ) ?: error("Cannot create document")
            try {
                val out = resolver.openOutputStream(child, "w") ?: error("Cannot write document")
                out.use { to ->
                    temp.inputStream().buffered().use { from ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (stopped()) throw BatchStopped()
                            val n = from.read(buf)
                            if (n < 0) break
                            to.write(buf, 0, n)
                        }
                    }
                }
            } catch (ex: Exception) {
                if (
                    !runCatching { DocumentsContract.deleteDocument(resolver, child) }
                        .getOrDefault(false)
                )
                    error(app.getString(R.string.batch_partial_destination))
                throw ex
            }
        } finally {
            temp.delete()
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun notify(p: BatchProgress) {
        // Only counts reach lock screens. Denied notifications never block an in-app transfer.
        val now = android.os.SystemClock.elapsedRealtime()
        if (p.running && p.current != null && now - lastNotice < 1_000L) return
        lastNotice = now
        runCatching {
            val m = manager ?: return
            if (!m.areNotificationsEnabled()) return
            val channel = "sftp-batch"
            m.createNotificationChannel(
                NotificationChannel(
                    channel,
                    app.getString(R.string.batch_title),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
            val n =
                NotificationCompat.Builder(app, channel)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setOnlyAlertOnce(true)
                    .setOngoing(p.running)
                    .setAutoCancel(!p.running)
                    .setContentTitle(
                        app.getString(
                            if (p.running) R.string.batch_title else R.string.batch_finished
                        )
                    )
                    .setContentText(
                        app.getString(R.string.batch_summary, p.done.size, p.failed.size, p.skipped)
                    )
            if (p.running) {
                val percent =
                    if (p.plan.totalBytes > 0)
                        (100.0 * p.bytes / p.plan.totalBytes).toInt().coerceIn(0, 100)
                    else 0
                n.setProgress(100, percent, p.plan.totalBytes == 0L)
            }
            m.notify(7302, n.build())
        }
    }
}
