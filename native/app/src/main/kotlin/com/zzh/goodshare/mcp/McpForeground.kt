package com.zzh.goodshare.mcp

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock

/** 前台服务统一通道（foreground_task_init.dart 语义平移；MCP 服务与 AI 队列共用
 *  同一前台服务单实例，按「谁在拉起」分档通知通道）。
 *
 *  - **MCP**：专用 mcpFgChannelId（DEFAULT 重要性——用户显式开启、期待可感知）；
 *  - **AI 队列**：fgChannelId（LOW，后台长任务安静为宜）；
 *  - 通道在 Android 8+ 首建后重要性不可改，init 按通道幂等；
 *  - **Doze 防线**：CPU 锁防 accept 线程挂起 + Wi-Fi 锁防断链（实测 force-idle 下无锁即假死超时）；
 *  - **Binder 主机制无需前台服务**（goodhub 随调随起）——本服务仅承载 HTTP 回退通道（#2 解绑）。 */
object ForegroundKeys {
    const val FG_CHANNEL_ID = "goodshare_fg"
    const val FG_CHANNEL_NAME = "拾贝后台任务"
    const val FG_CHANNEL_DESC = "拾贝收集器后台 AI 离线推理通知"

    const val MCP_FG_CHANNEL_ID = "goodshare_fg_mcp"
    const val MCP_FG_CHANNEL_NAME = "拾贝 MCP 服务"
    const val MCP_FG_CHANNEL_DESC = "MCP 服务运行状态与端点通知"

    const val MCP_TAG = "mcp"
    const val AI_TAG = "ai"
}

/** 持有者规格（通知渲染参数）。 */
data class FgSpec(val channelId: String, val title: String, val text: String)

/** 统一协调器（单实例前台服务；持有者集合 + 按优先级 mcp>ai 渲染）。
 *  acquire/release 与 Flutter 版 ForegroundServiceCoordinator 同语义：最后 release 停服务。 */
object ForegroundCoordinator {

    internal val holders = linkedSetOf<String>()
    internal val specs = linkedMapOf<String, FgSpec>()

    fun acquire(context: Context, tag: String, spec: FgSpec) {
        val wasEmpty = holders.isEmpty()
        holders.add(tag)
        specs[tag] = spec
        // 配额暂停快照作废：正常拉起即恢复，自动恢复闹钟下次触发空转
        pausedHolders = null
        pausedSpecs = null
        if (wasEmpty) {
            ensureChannel(context, spec.channelId, spec)
            val intent = Intent(context, McpForegroundService::class.java)
            context.startForegroundService(intent)
        } else {
            render(context)
        }
    }

    fun release(context: Context, tag: String) {
        if (!holders.remove(tag)) return
        specs.remove(tag)
        if (holders.isEmpty()) {
            context.stopService(Intent(context, McpForegroundService::class.java))
        } else {
            render(context)
        }
    }

    fun update(context: Context, tag: String, title: String, text: String) {
        val s = specs[tag] ?: return
        specs[tag] = s.copy(title = title, text = text)
        if (holders.contains(tag)) render(context)
    }

    // ── dataSync 6h/24h 配额防线（P1-4；onTimeout 仅 Android 15+ 回调） ──

    /** 配额暂停快照：onTimeout 时的持有者集合与通知规格——自动恢复拉起或下次 acquire 前保留。 */
    private var pausedHolders: Set<String>? = null
    private var pausedSpecs: Map<String, FgSpec>? = null

    /** 系统配额超时处理（Service.onTimeout → 调用）：清持有者态 + 发可观测降级通知 +
     *  排定自动恢复闹钟。HTTP 服务本体不在前台服务内（本服务仅保活锁）——被暂停的是
     *  后台保活面（Doze 下进程可能冻结，HTTP 回退通道后台不可达风险上升）；Binder 主通道
     *  不受影响。R1/R3：降级必须可观测且带可行动下一步。 */
    fun systemTimeout(context: Context) {
        if (holders.isNotEmpty()) {
            pausedHolders = LinkedHashSet(holders)
            pausedSpecs = LinkedHashMap(specs)
        }
        holders.clear()
        specs.clear()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelSpec = FgSpec(
            ForegroundKeys.MCP_FG_CHANNEL_ID,
            ForegroundKeys.MCP_FG_CHANNEL_NAME,
            ForegroundKeys.MCP_FG_CHANNEL_DESC,
        )
        ensureChannel(context, channelSpec.channelId, channelSpec)
        val notification = Notification.Builder(context, ForegroundKeys.MCP_FG_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("后台保活已按系统配额暂停")
            .setContentText(
                "Android 15 前台服务 6h/24h 配额用尽：桌面 MCP HTTP 回退通道在后台可能不可达" +
                    "（Binder 主通道不受影响）。打开拾贝即恢复保活；系统也将每小时自动重试。"
            )
            .setAutoCancel(true)
            .build()
        nm.notify(QUOTA_PAUSE_NOTIFY_ID, notification)
        scheduleQuotaRestart(context, RESTART_RETRY_DELAY_MS)
    }

    /** 排定配额暂停后的自动恢复闹钟（inexact，无需精确闹钟权限；进程被杀也照常触发）。 */
    fun scheduleQuotaRestart(context: Context, delayMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, McpForegroundRestartReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        am.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delayMs,
            pi,
        )
    }

    /** 闹钟触发（[McpForegroundRestartReceiver]）：按暂停快照重新拉起前台服务。
     *  后台 FGS 启动受限（Android 12+）或配额未重置时抛异常 → 保留快照下一小时再试；
     *  用户打开 App（前台）或系统豁免窗口时即恢复。 */
    fun restartFromQuotaPause(context: Context) {
        val h = pausedHolders ?: return
        val s = pausedSpecs ?: return
        try {
            holders.clear()
            specs.clear()
            holders.addAll(h)
            specs.putAll(s)
            val first = s.values.first()
            ensureChannel(context, first.channelId, first)
            context.startForegroundService(Intent(context, McpForegroundService::class.java))
            pausedHolders = null
            pausedSpecs = null
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(QUOTA_PAUSE_NOTIFY_ID)
        } catch (e: Exception) {
            println("[ForegroundCoordinator] quota restart failed, retry in ${RESTART_RETRY_DELAY_MS}ms: $e")
            scheduleQuotaRestart(context, RESTART_RETRY_DELAY_MS)
        }
    }

    /** 按优先级选当前展示通知（mcp > ai）并重渲染；无持有者则不动。 */
    private fun render(context: Context) {
        if (holders.isEmpty()) return
        val tag = if (holders.contains(ForegroundKeys.MCP_TAG)) ForegroundKeys.MCP_TAG else holders.first()
        val s = specs[tag] ?: return
        ensureChannel(context, s.channelId, s)
        val notification = buildNotification(context, s)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFY_ID, notification)
    }

    private fun ensureChannel(context: Context, channelId: String, spec: FgSpec) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(channelId) != null) return
        val importance = if (channelId == ForegroundKeys.MCP_FG_CHANNEL_ID) {
            NotificationManager.IMPORTANCE_DEFAULT
        } else {
            NotificationManager.IMPORTANCE_LOW
        }
        nm.createNotificationChannel(
            NotificationChannel(channelId, spec.title, importance).apply { description = spec.text }
        )
    }

    private fun buildNotification(context: Context, s: FgSpec): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, s.channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(s.title)
            .setContentText(s.text)
            .setOngoing(true)
            .build()
    }

    const val NOTIFY_ID = 20260101

    /** dataSync 配额降级通知 id（与前台服务常驻通知分开，避免互覆盖）。 */
    const val QUOTA_PAUSE_NOTIFY_ID = NOTIFY_ID + 1

    /** 配额暂停后的自动恢复重试间隔（配额窗口重置时刻不可知，小时级 inexact 重试代价极低）。 */
    const val RESTART_RETRY_DELAY_MS = 60L * 60 * 1000
}

/** 前台服务本体（dataSync 类型 + CPU/Wi-Fi 锁；通知按持有者优先级渲染）。 */
class McpForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        // Doze 防线：CPU 锁 + Wi-Fi 锁（Dart ForegroundTaskOptions allowWakeLock/allowWifiLock 对位）
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "goodshare:mcp_fg").apply {
            setReferenceCounted(false)
            acquire()
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "goodshare:mcp_fg_wifi").apply {
            setReferenceCounted(false)
            acquire()
        }
        // startForeground 立即（canonical）：任何 startForegroundService→onCreate 即达前台，
        // 消除 enable 失败路径 stopService 抢跑的 ForegroundServiceDidNotStartInTime 崩溃面（T4.7 实录）
        startForeground(ForegroundCoordinator.NOTIFY_ID, currentNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(ForegroundCoordinator.NOTIFY_ID, currentNotification()) // 持有者可能已变：重渲染
        return START_STICKY
    }

    /** Android 15+ dataSync 6h/24h 配额用尽回调（P1-4）：优雅自停 + 可观测降级 + 自动恢复闹钟。
     *  系统要求数秒内停服否则强停——锁释放走 onDestroy 统一路径。 */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ForegroundCoordinator.systemTimeout(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun currentNotification(): Notification {
        val tag = if (ForegroundCoordinator.holders.contains(ForegroundKeys.MCP_TAG)) {
            ForegroundKeys.MCP_FG_CHANNEL_ID
        } else {
            ForegroundKeys.FG_CHANNEL_ID
        }
        val spec = ForegroundCoordinator.specs[tag]
            ?: ForegroundCoordinator.specs.values.firstOrNull()
            ?: FgSpec(ForegroundKeys.FG_CHANNEL_ID, "拾贝", "后台任务运行中")
        return runCatching { notifyViaCoordinator(spec) }
            .getOrElse { notifyViaCoordinator(FgSpec(ForegroundKeys.FG_CHANNEL_ID, "拾贝", "后台任务运行中")) }
    }

    private fun notifyViaCoordinator(spec: FgSpec): Notification {
        // 与协调器渲染同通道同文案（ensureChannel 幂等）
        ForegroundCoordinator.javaClass // 类型锚
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = if (spec.channelId == ForegroundKeys.MCP_FG_CHANNEL_ID) {
                NotificationManager.IMPORTANCE_DEFAULT
            } else {
                NotificationManager.IMPORTANCE_LOW
            }
            if (nm.getNotificationChannel(spec.channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(spec.channelId, spec.title, importance).apply { description = spec.text }
                )
            }
            Notification.Builder(this, spec.channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(spec.title)
                .setContentText(spec.text)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(spec.title)
                .setContentText(spec.text)
                .setOngoing(true)
                .build()
        }
    }


    override fun onBind(intent: Intent?): android.os.IBinder? = null

    override fun onDestroy() {
        wakeLock?.release()
        wifiLock?.release()
        wakeLock = null
        wifiLock = null
        super.onDestroy()
    }
}

/** dataSync 配额暂停后的自动恢复闹钟接收器（P1-4；exported=false，仅本 app 的 PendingIntent 触发）。 */
class McpForegroundRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ForegroundCoordinator.restartFromQuotaPause(context)
    }
}
