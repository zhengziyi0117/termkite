package io.github.zhengziyi0117.termkite.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import io.github.zhengziyi0117.termkite.MainActivity
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.TermKiteApp
import io.github.zhengziyi0117.termkite.ui.components.renderAgentNotificationBadge
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class LiveIslandState(
    val hostTitle: String = "TermKite",
    val subtitle: String = "",
    val sessionCount: Int = 1,
    val latencyMs: Long = -1L,
    val agentKind: String = "",
    val agentTitle: String = "",
    val agentStatus: String = "idle", // "waiting" | "working" | "idle"
    val agentStatusMessage: String = "",
    val contextPercent: Int = -1,
    val activeAgentCount: Int = 0,
    val isPreview: Boolean = false,
)

data class IslandDiagnostics(
    val romFamily: String,
    val notificationsEnabled: Boolean,
    val isXiaomiRom: Boolean,
    val hyperFocusAllowed: Boolean,
    val android16PromotedAllowed: Boolean,
) {
    val summaryLabel: String
        get() = when {
            !notificationsEnabled -> "未开启通知权限"
            isXiaomiRom && hyperFocusAllowed -> "澎湃超级岛 / 焦点通知已就绪"
            isXiaomiRom -> "澎湃设备 · 请开启焦点通知权限"
            Build.VERSION.SDK_INT >= 36 && android16PromotedAllowed -> "Android 16 实况通知已就绪"
            Build.VERSION.SDK_INT >= 36 -> "Android 16 · 请开启实况更新权限"
            else -> "$romFamily · 实况通知已适配"
        }
}

class SshForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT_ALL -> {
                (application as? TermKiteApp)?.sessionManager?.disconnectAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val state = LiveIslandState(
            hostTitle = intent?.getStringExtra(EXTRA_HOST_TITLE).orEmpty().ifBlank { "TermKite" },
            subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty(),
            sessionCount = intent?.getIntExtra(EXTRA_SESSION_COUNT, 1) ?: 1,
            latencyMs = intent?.getLongExtra(EXTRA_LATENCY_MS, -1L) ?: -1L,
            agentKind = intent?.getStringExtra(EXTRA_AGENT_KIND).orEmpty(),
            agentTitle = intent?.getStringExtra(EXTRA_AGENT_TITLE).orEmpty(),
            agentStatus = intent?.getStringExtra(EXTRA_AGENT_STATUS).orEmpty().ifBlank { "idle" },
            agentStatusMessage = intent?.getStringExtra(EXTRA_AGENT_STATUS_MSG).orEmpty(),
            contextPercent = intent?.getIntExtra(EXTRA_CONTEXT_PERCENT, -1) ?: -1,
            activeAgentCount = intent?.getIntExtra(EXTRA_ACTIVE_AGENT_COUNT, 0) ?: 0,
            isPreview = intent?.getBooleanExtra(EXTRA_IS_PREVIEW, false) ?: false,
        )

        ensureChannel()
        val notification = buildLiveNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return if (state.isPreview) START_NOT_STICKY else START_STICKY
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        // IMPORTANCE_DEFAULT with silent audio/vibration ensures Android 16 Live Updates,
        // Xiaomi HyperIsland / Focus Notifications, ColorOS Fluid Cloud & OriginOS Atomic Island
        // allow full top-bar pill promotion without disturbing the user with sounds.
        val channel = NotificationChannel(
            CHANNEL_ID,
            "TermKite 实况与灵动岛",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "SSH 后台保活、Herdr AI 运行进度与等待确认实况通知"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildLiveNotification(state: LiveIslandState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopAction = if (state.isPreview) ACTION_STOP else ACTION_DISCONNECT_ALL
        val stopLabel = if (state.isPreview) "关闭预览" else "断开连接"
        val stopIntent = Intent(this, SshForegroundService::class.java).apply {
            action = stopAction
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val hasAgent = state.agentKind.isNotBlank() || state.agentTitle.isNotBlank()
        val brand = resolveAgentBrand(state.agentKind)
        val isWaiting = state.agentStatus == "waiting"
        val isWorking = state.agentStatus == "working"

        val accentHex = when {
            isWaiting -> "#F59E0B"
            hasAgent -> brand.accentHex
            else -> "#10B981"
        }
        val accentInt = runCatching { android.graphics.Color.parseColor(accentHex) }.getOrDefault(0xFF3186FF.toInt())

        val statusBadge = when {
            isWaiting -> "待确认"
            isWorking && state.contextPercent in 0..100 -> "${state.contextPercent}%"
            isWorking -> "运行中"
            state.latencyMs >= 0 -> "${state.latencyMs}ms"
            state.activeAgentCount > 0 -> "${state.activeAgentCount} AI"
            else -> "在线"
        }

        // Compact status bar pill text (Android 16 setShortCriticalText / OEM island capsule)
        val pillText = when {
            isWaiting && hasAgent -> "${brand.shortTag} 待确认"
            isWaiting -> "AI 待确认"
            isWorking && hasAgent -> "${brand.shortTag} $statusBadge"
            hasAgent -> "${brand.shortTag} · $statusBadge"
            state.latencyMs >= 0 -> "${state.hostTitle.take(8)} ${state.latencyMs}ms"
            else -> state.hostTitle.take(10)
        }

        val contentTitle = when {
            hasAgent && state.agentTitle.isNotBlank() -> "${brand.displayName} · ${state.agentTitle}"
            hasAgent -> brand.displayName
            else -> state.hostTitle
        }

        val contentText = buildString {
            when {
                isWaiting -> append(state.agentStatusMessage.ifBlank { "等待你确认下一步操作" })
                isWorking -> append(state.agentStatusMessage.ifBlank { "正在思考并执行任务…" })
                hasAgent -> append(state.agentStatusMessage.ifBlank { "${state.hostTitle} · 就绪" })
                else -> append(state.subtitle.ifBlank { "SSH 已连接" })
            }
            if (state.contextPercent in 0..100 && hasAgent) {
                append(" · 上下文 ${state.contextPercent}%")
            } else if (state.latencyMs >= 0 && !isWaiting) {
                append(" · ${state.latencyMs}ms")
            }
            if (state.sessionCount > 1 && !state.isPreview) {
                append(" · ${state.sessionCount} 会话")
            }
        }

        val subText = when {
            state.isPreview -> "灵动岛预览"
            isWaiting -> "需要审批"
            isWorking -> "AI 运行中"
            state.activeAgentCount > 0 -> "${state.activeAgentCount} 个 AI 会话"
            else -> "SSH 在线"
        }

        val badgeBitmap = renderAgentNotificationBadge(
            context = this,
            agentKind = if (hasAgent) state.agentKind else null,
            status = state.agentStatus,
            sizePx = 96,
        )

        val extras = Bundle().apply {
            // Android 16 Live Updates / Promoted Ongoing hints
            putString("android.shortCriticalText", pillText)
            putBoolean("android.requestPromotedOngoing", true)

            // Xiaomi HyperOS Focus Notification + HyperIsland (protocol v3)
            val hyperJson = buildHyperIslandJson(
                state = state,
                brandDisplayName = if (hasAgent) brand.displayName else state.hostTitle,
                brandShortTag = if (hasAgent) brand.shortTag else state.hostTitle.take(8),
                pillText = pillText,
                contentTitle = contentTitle,
                contentText = contentText,
                statusBadge = statusBadge,
                accentHex = accentHex,
                stopLabel = stopLabel,
            )
            putString("miui.focus.param", hyperJson)
            putString("miui.focus.ticker", pillText)
            putBoolean("miui.focus.enableFloat", isWaiting || state.isPreview)

            val picsBundle = Bundle().apply {
                putParcelable(PIC_AGENT_KEY, Icon.createWithBitmap(badgeBitmap))
                putParcelable(PIC_APP_KEY, Icon.createWithResource(this@SshForegroundService, R.drawable.ic_stat_termkite))
            }
            putBundle("miui.focus.pics", picsBundle)

            val actionsBundle = Bundle().apply {
                putParcelable(
                    ACTION_OPEN_KEY,
                    Notification.Action.Builder(
                        Icon.createWithResource(this@SshForegroundService, R.drawable.ic_stat_termkite),
                        if (isWaiting) "去审批" else "打开",
                        openPending,
                    ).build(),
                )
                putParcelable(
                    ACTION_STOP_KEY,
                    Notification.Action.Builder(
                        Icon.createWithResource(this@SshForegroundService, R.drawable.ic_stat_termkite),
                        stopLabel,
                        stopPending,
                    ).build(),
                )
            }
            putBundle("miui.focus.actions", actionsBundle)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(
                if (hasAgent && brand.monoDrawableRes != null) brand.monoDrawableRes else R.drawable.ic_stat_termkite,
            )
            .setLargeIcon(badgeBitmap)
            .setColor(accentInt)
            .setColorized(false) // Required to be false for Android 16 Live Updates promotion
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setSubText(subText)
            .setOngoing(true)
            .setOnlyAlertOnce(!isWaiting && !state.isPreview)
            .setSilent(true)
            .setCategory(if (isWaiting) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)
            .addExtras(extras)
            .addAction(0, if (isWaiting) "立即审批" else "打开", openPending)
            .addAction(0, stopLabel, stopPending)

        if (isWorking) {
            if (state.contextPercent in 0..100) {
                builder.setProgress(100, state.contextPercent, false)
            } else {
                builder.setProgress(100, 0, true)
            }
        } else if (state.contextPercent in 1..100 && hasAgent) {
            builder.setProgress(100, state.contextPercent, false)
        }

        // Android 16+ promoted Live Update APIs (via reflection so compileSdk 35 builds cleanly).
        runCatching {
            val method = NotificationCompat.Builder::class.java.getMethod(
                "setRequestPromotedOngoing",
                Boolean::class.javaPrimitiveType,
            )
            method.invoke(builder, true)
        }
        runCatching {
            val method = NotificationCompat.Builder::class.java.getMethod(
                "setShortCriticalText",
                String::class.java,
            )
            method.invoke(builder, pillText)
        }

        return builder.build()
    }

    private fun buildHyperIslandJson(
        state: LiveIslandState,
        brandDisplayName: String,
        brandShortTag: String,
        pillText: String,
        contentTitle: String,
        contentText: String,
        statusBadge: String,
        accentHex: String,
        stopLabel: String,
    ): String {
        val isWaiting = state.agentStatus == "waiting"
        val isWorking = state.agentStatus == "working"
        val progressValue = when {
            state.contextPercent in 0..100 -> state.contextPercent
            isWorking -> 65
            else -> -1
        }
        val rightSubtitle = when {
            isWaiting -> "点击审批"
            isWorking -> "AI 执行中"
            state.latencyMs >= 0 -> state.hostTitle.take(10)
            else -> "TermKite"
        }

        val payload = buildJsonObject {
            put("isShowNotification", true)
            put("title", contentTitle)
            put("content", contentText)
            put("colorTitle", accentHex)
            putJsonObject("param_v2") {
                put("protocol", 3)
                put("business", "termkite_ai")
                put("updatable", true)
                put("ticker", pillText)
                put("tickerPic", PIC_AGENT_KEY)
                put("enableFloat", isWaiting || state.isPreview)
                put("isShowNotification", true)
                put("islandFirstFloat", isWaiting || state.isPreview)
                put("showSmallIcon", true)
                put("aodTitle", pillText)
                put("aodPic", PIC_AGENT_KEY)

                putJsonObject("baseInfo") {
                    put("type", 1)
                    put("title", contentTitle)
                    put("subTitle", statusBadge)
                    put("content", contentText)
                    put("picFunction", PIC_AGENT_KEY)
                    put("colorSubTitle", accentHex)
                    put("colorSubTitleDark", accentHex)
                }

                if (progressValue in 0..100) {
                    putJsonObject("progressInfo") {
                        put("progress", progressValue)
                        put("colorProgress", accentHex)
                    }
                }

                putJsonObject("param_island") {
                    put("islandProperty", 1)
                    put("islandPriority", if (isWaiting) 3 else 2)
                    put("highlightColor", accentHex)
                    put("needCloseAnimation", true)

                    putJsonObject("smallIslandArea") {
                        if (progressValue in 0..100 && isWorking) {
                            putJsonObject("combinePicInfo") {
                                putJsonObject("picInfo") {
                                    put("type", 1)
                                    put("pic", PIC_AGENT_KEY)
                                }
                                putJsonObject("progressInfo") {
                                    put("progress", progressValue)
                                    put("colorReach", accentHex)
                                    put("colorUnReach", "#33FFFFFF")
                                    put("isCCW", false)
                                }
                            }
                        } else {
                            putJsonObject("picInfo") {
                                put("type", 1)
                                put("pic", PIC_AGENT_KEY)
                            }
                        }
                    }

                    putJsonObject("bigIslandArea") {
                        putJsonObject("imageTextInfoLeft") {
                            put("type", 1)
                            putJsonObject("picInfo") {
                                put("type", 1)
                                put("pic", PIC_AGENT_KEY)
                            }
                            putJsonObject("textInfo") {
                                put("title", brandShortTag)
                                put("content", state.agentTitle.ifBlank { brandDisplayName }.take(14))
                                put("showHighlightColor", false)
                            }
                        }
                        putJsonObject("imageTextInfoRight") {
                            put("type", 2)
                            putJsonObject("textInfo") {
                                put("title", statusBadge)
                                put("content", rightSubtitle)
                                put("showHighlightColor", true)
                            }
                        }
                    }
                }

                putJsonArray("actions") {
                    add(
                        buildJsonObject {
                            put("type", 0)
                            put("action", ACTION_OPEN_KEY)
                            put("actionTitle", if (isWaiting) "去审批" else "打开")
                            put("actionIntentType", 1)
                            put("actionBgColor", accentHex)
                        },
                    )
                    add(
                        buildJsonObject {
                            put("type", 0)
                            put("action", ACTION_STOP_KEY)
                            put("actionTitle", stopLabel)
                            put("actionIntentType", 3)
                        },
                    )
                }
            }
        }
        return payload.toString()
    }

    companion object {
        private const val CHANNEL_ID = "termkite_live_island"
        private const val NOTIFICATION_ID = 3001
        private const val ACTION_DISCONNECT_ALL = "io.github.zhengziyi0117.termkite.DISCONNECT_ALL"
        private const val ACTION_STOP = "io.github.zhengziyi0117.termkite.STOP_SERVICE"
        private const val PIC_AGENT_KEY = "miui.focus.pic_agent"
        private const val PIC_APP_KEY = "miui.focus.pic_app"
        private const val ACTION_OPEN_KEY = "miui.focus.action_open"
        private const val ACTION_STOP_KEY = "miui.focus.action_stop"

        private const val EXTRA_HOST_TITLE = "host_title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_SESSION_COUNT = "session_count"
        private const val EXTRA_LATENCY_MS = "latency_ms"
        private const val EXTRA_AGENT_KIND = "agent_kind"
        private const val EXTRA_AGENT_TITLE = "agent_title"
        private const val EXTRA_AGENT_STATUS = "agent_status"
        private const val EXTRA_AGENT_STATUS_MSG = "agent_status_msg"
        private const val EXTRA_CONTEXT_PERCENT = "context_percent"
        private const val EXTRA_ACTIVE_AGENT_COUNT = "active_agent_count"
        private const val EXTRA_IS_PREVIEW = "is_preview"

        fun update(
            context: Context,
            enabled: Boolean,
            state: LiveIslandState?,
        ) {
            if (!enabled || state == null || (!state.isPreview && state.sessionCount <= 0)) {
                runCatching { context.stopService(Intent(context, SshForegroundService::class.java)) }
                return
            }
            val intent = Intent(context, SshForegroundService::class.java).apply {
                putExtra(EXTRA_HOST_TITLE, state.hostTitle)
                putExtra(EXTRA_SUBTITLE, state.subtitle)
                putExtra(EXTRA_SESSION_COUNT, state.sessionCount)
                putExtra(EXTRA_LATENCY_MS, state.latencyMs)
                putExtra(EXTRA_AGENT_KIND, state.agentKind)
                putExtra(EXTRA_AGENT_TITLE, state.agentTitle)
                putExtra(EXTRA_AGENT_STATUS, state.agentStatus)
                putExtra(EXTRA_AGENT_STATUS_MSG, state.agentStatusMessage)
                putExtra(EXTRA_CONTEXT_PERCENT, state.contextPercent)
                putExtra(EXTRA_ACTIVE_AGENT_COUNT, state.activeAgentCount)
                putExtra(EXTRA_IS_PREVIEW, state.isPreview)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, SshForegroundService::class.java))
            }
        }

        fun inspectCapabilities(context: Context): IslandDiagnostics {
            val mfr = Build.MANUFACTURER.orEmpty()
            val brand = Build.BRAND.orEmpty()
            val isXiaomi = mfr.equals("Xiaomi", ignoreCase = true) ||
                brand.equals("Redmi", ignoreCase = true) ||
                brand.equals("POCO", ignoreCase = true)
            val romFamily = when {
                isXiaomi -> "Xiaomi HyperOS"
                mfr.equals("OPPO", ignoreCase = true) || mfr.equals("OnePlus", ignoreCase = true) || mfr.equals("realme", ignoreCase = true) -> "ColorOS / 流体云"
                mfr.equals("vivo", ignoreCase = true) || brand.equals("iQOO", ignoreCase = true) -> "OriginOS / 原子岛"
                mfr.equals("HONOR", ignoreCase = true) -> "MagicOS / 灵动胶囊"
                Build.VERSION.SDK_INT >= 36 -> "Android 16+"
                else -> "Android ${Build.VERSION.RELEASE}"
            }
            val notificationsEnabled = runCatching {
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            }.getOrDefault(false)

            val hyperFocusAllowed = if (isXiaomi) {
                runCatching {
                    val result = context.contentResolver.call(
                        "content://miui.statusbar.notification.public".toUri(),
                        "canShowFocus",
                        null,
                        Bundle().apply { putString("package", context.packageName) },
                    )
                    result?.getBoolean("canShowFocus", false) ?: false
                }.getOrDefault(false)
            } else {
                false
            }

            val android16Promoted = if (Build.VERSION.SDK_INT >= 36) {
                runCatching {
                    val nm = context.getSystemService(NotificationManager::class.java)
                    val method = NotificationManager::class.java.getMethod("canPostPromotedNotifications")
                    method.invoke(nm) as? Boolean ?: false
                }.getOrDefault(false)
            } else {
                false
            }

            return IslandDiagnostics(
                romFamily = romFamily,
                notificationsEnabled = notificationsEnabled,
                isXiaomiRom = isXiaomi,
                hyperFocusAllowed = hyperFocusAllowed,
                android16PromotedAllowed = android16Promoted,
            )
        }
    }
}
