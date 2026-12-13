package io.github.zhengziyi0117.termkite.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.github.zhengziyi0117.termkite.MainActivity
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.TermKiteApp

class SshForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT_ALL -> {
                (application as? TermKiteApp)?.sessionManager?.disconnectAll()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val hostTitle = intent?.getStringExtra(EXTRA_HOST_TITLE).orEmpty().ifBlank { "TermKite" }
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty()
        val sessionCount = intent?.getIntExtra(EXTRA_SESSION_COUNT, 1) ?: 1
        val latencyMs = intent?.getLongExtra(EXTRA_LATENCY_MS, -1L) ?: -1L

        ensureChannel()
        val notification = buildLiveNotification(hostTitle, subtitle, sessionCount, latencyMs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Active SSH Sessions",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Live status and keep-alive for active TermKite SSH connections"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildLiveNotification(
        hostTitle: String,
        subtitle: String,
        sessionCount: Int,
        latencyMs: Long,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val disconnectIntent = Intent(this, SshForegroundService::class.java).apply {
            action = ACTION_DISCONNECT_ALL
        }
        val disconnectPending = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val chipText = buildString {
            append(hostTitle.take(12))
            if (latencyMs >= 0) append(" ${latencyMs}ms")
        }
        val statusLine = buildString {
            append(subtitle.ifBlank { "SSH Connected" })
            if (latencyMs >= 0) append(" · ${latencyMs}ms")
            if (sessionCount > 1) append(" · $sessionCount tabs")
        }

        // Extra hints for Android 16 Live Updates and OEM island surfaces (HyperIsland / Fluid Cloud).
        val islandExtras = Bundle().apply {
            putString("android.shortCriticalText", chipText)
            putBoolean("android.requestPromotedOngoing", true)
            putString("miui.focus.ticker", chipText)
            putBoolean("miui.focus.enableFloat", false)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_termkite)
            .setContentTitle(hostTitle)
            .setContentText(statusLine)
            .setSubText(if (sessionCount > 1) "$sessionCount sessions" else "SSH Live")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)
            .addExtras(islandExtras)
            .addAction(0, "Disconnect", disconnectPending)

        // Android 16+ promoted Live Update API (invoked via reflection so compileSdk 35 stays clean).
        runCatching {
            val method = NotificationCompat.Builder::class.java.getMethod(
                "setRequestPromotedOngoing",
                Boolean::class.javaPrimitiveType,
            )
            method.invoke(builder, true)
        }

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "termkite_ssh_live"
        private const val NOTIFICATION_ID = 3001
        private const val ACTION_DISCONNECT_ALL = "io.github.zhengziyi0117.termkite.DISCONNECT_ALL"
        private const val ACTION_STOP = "io.github.zhengziyi0117.termkite.STOP_SERVICE"
        private const val EXTRA_HOST_TITLE = "host_title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_SESSION_COUNT = "session_count"
        private const val EXTRA_LATENCY_MS = "latency_ms"

        fun update(
            context: Context,
            enabled: Boolean,
            hostTitle: String?,
            subtitle: String?,
            sessionCount: Int,
            latencyMs: Long?,
        ) {
            if (!enabled || sessionCount <= 0 || hostTitle.isNullOrBlank()) {
                runCatching { context.stopService(Intent(context, SshForegroundService::class.java)) }
                return
            }
            val intent = Intent(context, SshForegroundService::class.java).apply {
                putExtra(EXTRA_HOST_TITLE, hostTitle)
                putExtra(EXTRA_SUBTITLE, subtitle.orEmpty())
                putExtra(EXTRA_SESSION_COUNT, sessionCount)
                putExtra(EXTRA_LATENCY_MS, latencyMs ?: -1L)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
