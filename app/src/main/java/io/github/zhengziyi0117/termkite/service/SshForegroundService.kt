package io.github.zhengziyi0117.termkite.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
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
import io.github.zhengziyi0117.termkite.ui.components.stripLeadingHarnessPrefix
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class LiveIslandState(
    val hostTitle: String = "TermKite",
    val subtitle: String = "",
    val sessionCount: Int = 1,
    val sourceSessionId: Long = -1L,
    val sourceHostId: String = "",
    val sourceItemId: String = "",
    val agentKind: String = "",
    val agentTitle: String = "",
    val agentStatus: String = "idle", // "waiting" | "working" | "idle"
    val agentStatusMessage: String = "",
    /** Context window occupancy 0..100 (-1 if unknown). Kept strictly separate from task completion. */
    val contextPercent: Int = -1,
    /** Authentic task completion progress 0..100 (-1 if indeterminate/unknown; never fabricated). */
    val taskProgress: Int = -1,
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

/**
 * Cancels only the standalone preview notification without touching or stopping the live SSH
 * foreground keep-alive service.
 */
class PreviewNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == SshForegroundService.ACTION_DISMISS_PREVIEW) {
            SshForegroundService.dismissPreview(context)
        }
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
            sourceSessionId = intent?.getLongExtra(EXTRA_SOURCE_SESSION_ID, -1L) ?: -1L,
            sourceHostId = intent?.getStringExtra(EXTRA_SOURCE_HOST_ID).orEmpty(),
            sourceItemId = intent?.getStringExtra(EXTRA_SOURCE_ITEM_ID).orEmpty(),
            agentKind = intent?.getStringExtra(EXTRA_AGENT_KIND).orEmpty(),
            agentTitle = intent?.getStringExtra(EXTRA_AGENT_TITLE).orEmpty(),
            agentStatus = intent?.getStringExtra(EXTRA_AGENT_STATUS).orEmpty().ifBlank { "idle" },
            agentStatusMessage = intent?.getStringExtra(EXTRA_AGENT_STATUS_MSG).orEmpty(),
            contextPercent = intent?.getIntExtra(EXTRA_CONTEXT_PERCENT, -1) ?: -1,
            taskProgress = intent?.getIntExtra(EXTRA_TASK_PROGRESS, -1) ?: -1,
            activeAgentCount = intent?.getIntExtra(EXTRA_ACTIVE_AGENT_COUNT, 0) ?: 0,
            isPreview = false,
        )

        ensureChannel(this)
        val notification = buildLiveNotification(this, state)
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

    /**
     * Android 15 (API 35) enforces a 6-hour rolling quota on `dataSync` foreground services.
     * Cleanly stop the service and preserve session metadata so the user can reconnect on foreground.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleSystemTimeout(startId)
    }

    @Deprecated("Required for API 34 compatibility")
    override fun onTimeout(startId: Int) {
        handleSystemTimeout(startId)
    }

    private fun handleSystemTimeout(startId: Int) {
        (application as? TermKiteApp)?.sessionManager?.onForegroundServiceTimeout()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    companion object {
        private const val CHANNEL_ID = "termkite_live_island"
        internal const val NOTIFICATION_ID = 3001
        internal const val PREVIEW_NOTIFICATION_ID = 3002
        private const val PREVIEW_TIMEOUT_MS = 15_000L

        private const val ACTION_DISCONNECT_ALL = "io.github.zhengziyi0117.termkite.DISCONNECT_ALL"
        private const val ACTION_STOP = "io.github.zhengziyi0117.termkite.STOP_SERVICE"
        const val ACTION_DISMISS_PREVIEW = "io.github.zhengziyi0117.termkite.DISMISS_PREVIEW"

        const val EXTRA_NAV_SESSION_ID = "nav_session_id"
        const val EXTRA_NAV_HOST_ID = "nav_host_id"
        const val EXTRA_NAV_ITEM_ID = "nav_item_id"
        const val EXTRA_NAV_OPEN_AI = "nav_open_ai"

        private const val PIC_AGENT_KEY = "miui.focus.pic_agent"
        private const val PIC_APP_KEY = "miui.focus.pic_app"
        private const val ACTION_OPEN_KEY = "miui.focus.action_open"
        private const val ACTION_STOP_KEY = "miui.focus.action_stop"

        private const val EXTRA_HOST_TITLE = "host_title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_SESSION_COUNT = "session_count"
        private const val EXTRA_SOURCE_SESSION_ID = "source_session_id"
        private const val EXTRA_SOURCE_HOST_ID = "source_host_id"
        private const val EXTRA_SOURCE_ITEM_ID = "source_item_id"
        private const val EXTRA_AGENT_KIND = "agent_kind"
        private const val EXTRA_AGENT_TITLE = "agent_title"
        private const val EXTRA_AGENT_STATUS = "agent_status"
        private const val EXTRA_AGENT_STATUS_MSG = "agent_status_msg"
        private const val EXTRA_CONTEXT_PERCENT = "context_percent"
        private const val EXTRA_TASK_PROGRESS = "task_progress"
        private const val EXTRA_ACTIVE_AGENT_COUNT = "active_agent_count"

        fun update(
            context: Context,
            enabled: Boolean,
            state: LiveIslandState?,
        ) {
            if (!enabled || state == null || state.sessionCount <= 0) {
                runCatching { context.stopService(Intent(context, SshForegroundService::class.java)) }
                return
            }
            val intent = Intent(context, SshForegroundService::class.java).apply {
                putExtra(EXTRA_HOST_TITLE, state.hostTitle)
                putExtra(EXTRA_SUBTITLE, state.subtitle)
                putExtra(EXTRA_SESSION_COUNT, state.sessionCount)
                putExtra(EXTRA_SOURCE_SESSION_ID, state.sourceSessionId)
                putExtra(EXTRA_SOURCE_HOST_ID, state.sourceHostId)
                putExtra(EXTRA_SOURCE_ITEM_ID, state.sourceItemId)
                putExtra(EXTRA_AGENT_KIND, state.agentKind)
                putExtra(EXTRA_AGENT_TITLE, state.agentTitle)
                putExtra(EXTRA_AGENT_STATUS, state.agentStatus)
                putExtra(EXTRA_AGENT_STATUS_MSG, state.agentStatusMessage)
                putExtra(EXTRA_CONTEXT_PERCENT, state.contextPercent)
                putExtra(EXTRA_TASK_PROGRESS, state.taskProgress)
                putExtra(EXTRA_ACTIVE_AGENT_COUNT, state.activeAgentCount)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        /**
         * Posts a standalone preview notification under [PREVIEW_NOTIFICATION_ID] with auto-timeout.
         * Never overwrites [NOTIFICATION_ID] and never starts or stops the live foreground service.
         */
        fun showPreview(context: Context, state: LiveIslandState) {
            ensureChannel(context)
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val notification = buildLiveNotification(context, state.copy(isPreview = true))
            runCatching { nm.notify(PREVIEW_NOTIFICATION_ID, notification) }
        }

        /**
         * Dismisses only the standalone preview notification; the live SSH service stays untouched.
         */
        fun dismissPreview(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.cancel(PREVIEW_NOTIFICATION_ID) }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, SshForegroundService::class.java))
            }
        }

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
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
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(channel)
        }

        private fun buildLiveNotification(context: Context, state: LiveIslandState): Notification {
            val hasAgent = state.agentKind.isNotBlank() || state.agentTitle.isNotBlank()
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!state.isPreview && state.sourceSessionId > 0L) {
                    putExtra(EXTRA_NAV_SESSION_ID, state.sourceSessionId)
                    putExtra(EXTRA_NAV_HOST_ID, state.sourceHostId)
                    putExtra(EXTRA_NAV_ITEM_ID, state.sourceItemId)
                    putExtra(EXTRA_NAV_OPEN_AI, hasAgent && state.sourceItemId.isNotBlank())
                }
            }
            val openReqCode = if (state.isPreview) 200 else 100
            val openPending = PendingIntent.getActivity(
                context,
                openReqCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val stopLabel = if (state.isPreview) "关闭预览" else "断开连接"
            val stopPending = if (state.isPreview) {
                val dismissIntent = Intent(context, PreviewNotificationReceiver::class.java).apply {
                    action = ACTION_DISMISS_PREVIEW
                }
                PendingIntent.getBroadcast(
                    context,
                    201,
                    dismissIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                val disconnectIntent = Intent(context, SshForegroundService::class.java).apply {
                    action = ACTION_DISCONNECT_ALL
                }
                PendingIntent.getService(
                    context,
                    101,
                    disconnectIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

            val brand = resolveAgentBrand(state.agentKind)
            val isWaiting = state.agentStatus == "waiting"
            val isWorking = state.agentStatus == "working"
            val hasRealTaskProgress = state.taskProgress in 0..100

            val accentHex = when {
                isWaiting -> "#F59E0B"
                hasAgent -> brand.accentHex
                else -> "#10B981"
            }
            val accentInt = runCatching { android.graphics.Color.parseColor(accentHex) }.getOrDefault(0xFF3186FF.toInt())

            val statusBadge = when {
                isWaiting -> "待确认"
                isWorking && hasRealTaskProgress -> "${state.taskProgress}%"
                isWorking -> "运行中"
                state.activeAgentCount > 0 -> "${state.activeAgentCount} AI"
                else -> "在线"
            }

            val pillText = when {
                isWaiting && hasAgent && brand.hasDistinctBrandIcon -> "待确认"
                isWaiting && hasAgent -> "${brand.shortTag} 待确认"
                isWaiting -> "AI 待确认"
                hasAgent && brand.hasDistinctBrandIcon -> statusBadge
                isWorking && hasAgent -> "${brand.shortTag} $statusBadge"
                hasAgent -> "${brand.shortTag} · $statusBadge"
                else -> state.hostTitle.take(10)
            }

            val contentTitle = when {
                hasAgent && state.agentTitle.isNotBlank() && brand.hasDistinctBrandIcon ->
                    stripLeadingHarnessPrefix(state.agentTitle, state.agentKind)
                hasAgent && state.agentTitle.isNotBlank() -> "${brand.displayName} · ${state.agentTitle}"
                hasAgent && brand.hasDistinctBrandIcon -> state.hostTitle
                hasAgent -> "${brand.displayName} · ${state.hostTitle}"
                else -> state.hostTitle
            }

            val contentText = buildString {
                when {
                    isWaiting -> append(state.agentStatusMessage.ifBlank { "等待你确认下一步操作" })
                    isWorking -> append(state.agentStatusMessage.ifBlank { "正在思考并执行任务…" })
                    hasAgent -> append(state.agentStatusMessage.ifBlank { "就绪" })
                    else -> append(state.subtitle.ifBlank { "SSH 已连接" })
                }
                if (state.contextPercent in 0..100 && hasAgent) {
                    append(" · 上下文 ${state.contextPercent}%")
                }
                if (state.sessionCount > 1 && !state.isPreview) {
                    append(" · ${state.sessionCount} 台主机")
                }
            }

            val subText = when {
                state.isPreview -> "灵动岛预览"
                isWaiting -> "${state.hostTitle} · 需要审批"
                isWorking -> "${state.hostTitle} · AI 运行中"
                state.activeAgentCount > 1 -> "${state.hostTitle} · ${state.activeAgentCount} 个 AI 会话"
                hasAgent -> state.hostTitle
                else -> "SSH 在线"
            }

            // Redacted lock-screen public notification to avoid leaking project paths or commands.
            val publicSummary = when {
                state.isPreview -> "TermKite · 灵动岛预览"
                isWaiting -> "TermKite · 有 AI 任务等待审批"
                isWorking -> "TermKite · AI 任务运行中"
                else -> "TermKite · ${state.sessionCount} 个 SSH 会话在线"
            }
            val publicNotification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_termkite)
                .setContentTitle("TermKite")
                .setContentText(publicSummary)
                .setOngoing(!state.isPreview)
                .setSilent(true)
                .build()

            val badgeBitmap = renderAgentNotificationBadge(
                context = context,
                agentKind = if (hasAgent) state.agentKind else null,
                status = state.agentStatus,
                sizePx = 96,
            )

            val extras = Bundle().apply {
                putString("android.shortCriticalText", pillText)
                putBoolean("android.requestPromotedOngoing", true)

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
                    putParcelable(PIC_APP_KEY, Icon.createWithResource(context, R.drawable.ic_stat_termkite))
                }
                putBundle("miui.focus.pics", picsBundle)

                val actionsBundle = Bundle().apply {
                    putParcelable(
                        ACTION_OPEN_KEY,
                        Notification.Action.Builder(
                            Icon.createWithResource(context, R.drawable.ic_stat_termkite),
                            if (isWaiting) "去审批" else "打开",
                            openPending,
                        ).build(),
                    )
                    putParcelable(
                        ACTION_STOP_KEY,
                        Notification.Action.Builder(
                            Icon.createWithResource(context, R.drawable.ic_stat_termkite),
                            stopLabel,
                            stopPending,
                        ).build(),
                    )
                }
                putBundle("miui.focus.actions", actionsBundle)
            }

            // Avoid setting largeIcon on the standard notification card: ROM lock-screen and
            // shade templates already render smallIcon prominently on the left, so adding
            // largeIcon duplicates the exact same agent logo on both left and right sides.
            // The circular badgeBitmap is kept exclusively for HyperIsland (`miui.focus.pics`).
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(
                    if (hasAgent && brand.monoDrawableRes != null) brand.monoDrawableRes else R.drawable.ic_stat_termkite,
                )
                .setColor(accentInt)
                .setColorized(false)
                .setContentTitle(contentTitle)
                .setContentText(contentText)
                .setSubText(subText)
                .setOngoing(!state.isPreview)
                .setAutoCancel(state.isPreview)
                .setOnlyAlertOnce(!isWaiting && !state.isPreview)
                .setSilent(true)
                .setCategory(if (isWaiting) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_PROGRESS)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicNotification)
                .setContentIntent(openPending)
                .addExtras(extras)
                .addAction(0, if (isWaiting) "立即审批" else "打开", openPending)
                .addAction(0, stopLabel, stopPending)

            if (state.isPreview) {
                builder.setTimeoutAfter(PREVIEW_TIMEOUT_MS)
            }

            if (isWorking) {
                if (hasRealTaskProgress) {
                    builder.setProgress(100, state.taskProgress, false)
                } else {
                    builder.setProgress(100, 0, true)
                }
            } else if (hasRealTaskProgress && hasAgent) {
                builder.setProgress(100, state.taskProgress, false)
            }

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

        internal fun buildHyperIslandJson(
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
            // Never fabricate a fake progress value (like 65); only emit progressInfo when authentic.
            val authenticProgress = state.taskProgress.takeIf { it in 0..100 }
            val rightSubtitle = when {
                isWaiting -> state.hostTitle.take(10).ifBlank { "点击审批" }
                isWorking && state.contextPercent in 0..100 -> "上下文 ${state.contextPercent}%"
                isWorking -> "AI 运行中"
                else -> state.hostTitle.take(10).ifBlank { "TermKite" }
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
                    // baseInfo already carries picFunction; hiding the extra small icon avoids
                    // rendering two competing icons on the focus card.
                    put("showSmallIcon", false)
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

                    if (authenticProgress != null) {
                        putJsonObject("progressInfo") {
                            put("progress", authenticProgress)
                            put("colorProgress", accentHex)
                        }
                    }

                    putJsonObject("param_island") {
                        put("islandProperty", 1)
                        put("islandPriority", if (isWaiting) 3 else 2)
                        put("highlightColor", accentHex)
                        put("needCloseAnimation", true)

                        putJsonObject("smallIslandArea") {
                            if (authenticProgress != null && isWorking) {
                                putJsonObject("combinePicInfo") {
                                    putJsonObject("picInfo") {
                                        put("type", 1)
                                        put("pic", PIC_AGENT_KEY)
                                    }
                                    putJsonObject("progressInfo") {
                                        put("progress", authenticProgress)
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
                                put("actionIntentType", if (state.isPreview) 2 else 3)
                            },
                        )
                    }
                }
            }
            return payload.toString()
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
