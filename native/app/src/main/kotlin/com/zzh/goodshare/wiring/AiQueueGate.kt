package com.zzh.goodshare.wiring

import android.content.Context
import com.zzh.goodshare.core.ai.QueueConsumer
import com.zzh.goodshare.core.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Timer
import java.util.TimerTask

/**
 * AI 队列后台常驻引擎门控（lib/ai/ai_queue_service.dart 逐字移植；behavior §8）：
 * OCR/端侧转写/链接抓取等离线推理退后台仍能消费 ai_task_queue；按设备状态
 * （电量/充电）调度，内存压力下优雅中断（不崩溃）。前景保活归 [AiForegroundHolder]，
 * 电量探针归 [BatteryProbe]。
 *
 * 生命周期（逐字）：
 * - 退后台且有待处理且设备允许 → 拉起前台服务（3s 轮询继续），通知「剩余 N 条」；
 * - 回前台 → 释放 AI 保活声明（前台照常跑，服务去留由协调器按剩余持有者决定）；
 * - 内存压力 → 停认领 + processing 回滚 pending，60s 后自动恢复续跑。
 */
class AiQueueGate(
    private val context: Context,
    private val repo: Repository,
    private val consumer: QueueConsumer,
    private val hub: AppLifecycleHub,
) {

    companion object {
        /** 设置键：退后台是否继续 AI 处理（默认开；C5 键位逐字——flutter. 前缀见 PrefsPort）。 */
        const val PREF_BG_PROCESS = "ai_bg_process"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val foreground = AiForegroundHolder(context)

    private var memoryPressure = false
    private var backgrounded = false

    /** 设置开关：退后台是否继续 AI 处理（默认开）。 */
    var backgroundProcessingEnabled: Boolean = true
        private set

    /** 设置页订阅刷新（Dart AiQueueService ChangeNotifier 对位——内存压力/开关变化通知 UI）。 */
    val listeners = mutableListOf<() -> Unit>()

    private fun notifyListeners() {
        for (l in listeners) l()
    }

    private var progressTimer: Timer? = null
    private var memoryResumeTimer: Timer? = null

    private val battery = BatteryProbe(context) { onBatteryChanged() }

    val isMemoryPressure: Boolean get() = memoryPressure

    /** 设备状态是否允许推理。前台始终允许——用户主动操作不被省电门控静默丢弃；
     *  仅退后台的自动处理受电量/内存约束。 */
    val inferenceAllowed: Boolean
        get() = !backgrounded || (battery.deviceOk && !memoryPressure)

    /** 用户在前台主动触发（重新处理等）：绕过省电/内存门控，立即认领一次任务。 */
    fun kick() {
        if (!consumer.isRunning) consumer.start()
        consumer.pollOnce(force = true)
    }

    /** 装配：设备状态探测 + 生命周期订阅（替代 main 内联的 consumer 启动/回收）。 */
    fun init() {
        backgroundProcessingEnabled = PrefsPort.getBoolean(PREF_BG_PROCESS) ?: true
        battery.start()

        // 注入推理门控：低电量/内存压力下暂停认领新任务，任务停留 pending
        consumer.canProcess = { inferenceAllowed }

        consumer.start()
        consumer.reclaimStaleTasks()

        scope.launch { hub.onBackgrounded.collect { onBackgrounded() } }
        scope.launch { hub.onResumed.collect { onResumed() } }
        scope.launch { hub.onMemoryPressure.collect { onMemoryPressure() } }
    }

    fun setBackgroundProcessingEnabled(v: Boolean) {
        backgroundProcessingEnabled = v
        PrefsPort.putBoolean(PREF_BG_PROCESS, v)
        if (!v && foreground.held) foreground.release()
        notifyListeners()
    }

    /** 退后台：有待处理任务且设备允许 → 保活前台服务让队列继续消费。 */
    private fun onBackgrounded() {
        backgrounded = true
        if (!backgroundProcessingEnabled) return
        if (!battery.deviceOk) return // 低电量不保活，任务留待下次时机
        val pending = repo.pendingCount()
        if (pending == 0L) return
        foreground.hold(pending)
        startProgressTimer()
    }

    /** 回前台：释放 AI 保活声明；前台继续处理（并回收可能的僵尸任务）。 */
    private fun onResumed() {
        backgrounded = false
        stopProgressTimer()
        foreground.release()
        consumer.reclaimStaleTasks()
        consumer.pollOnce()
    }

    private fun onBatteryChanged() {
        if (!battery.deviceOk && foreground.held && backgrounded) {
            // 退后台期间电量跌破阈值：释放保活以省电，任务留待充电后续跑
            foreground.release()
        }
    }

    /** 内存压力：暂停新任务认领 + 当前 processing 回滚 pending，60s 后恢复续跑。 */
    private fun onMemoryPressure() {
        memoryPressure = true
        notifyListeners()
        consumer.stop()
        repo.reclaimStaleTasks() // 当前处理中任务退回 pending，下次续跑
        memoryResumeTimer?.cancel()
        memoryResumeTimer = Timer().apply {
            schedule(object : TimerTask() {
                override fun run() {
                    memoryPressure = false
                    // 恢复前再 reclaim 一次（2026-12-16 评审）：压力期间 stop() 只停轮询不中断
                    // 进行中的 process，若有任务卡在 processing（压力触发时恰在跑），60s 后
                    // 仅 start() 不回收会滞留；reclaim 把它退回 pending 交还续跑。
                    repo.reclaimStaleTasks()
                    if (!consumer.isRunning) consumer.start()
                }
            }, 60_000L)
        }
    }

    private fun stopService() {
        stopProgressTimer()
        foreground.release()
    }

    /** 3s 进度 timer：队列空 → 停保活；否则刷新通知剩余数。 */
    private fun startProgressTimer() {
        stopProgressTimer()
        progressTimer = Timer().apply {
            schedule(object : TimerTask() {
                override fun run() {
                    if (!foreground.held) return
                    val pending = repo.pendingCount()
                    if (pending == 0L) {
                        stopService() // 队列已空：停止保活（进程回前台或交还系统调度）
                    } else {
                        foreground.updateProgress(pending)
                    }
                }
            }, 3000L, 3000L)
        }
    }

    private fun stopProgressTimer() {
        progressTimer?.cancel()
        progressTimer = null
    }

    fun dispose() {
        scope.cancel()
        stopProgressTimer()
        memoryResumeTimer?.cancel()
        battery.stop()
    }
}
