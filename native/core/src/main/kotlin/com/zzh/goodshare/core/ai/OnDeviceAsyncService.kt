package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.mcp.McpJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * W6-a 端侧异步消费服务（behavior/e4-nav-vault.md §5 逐字；lib/service/on_device_service.dart
 * 同步化移植）。职责：① 联合态回执解析（[OnDeviceOutcome]）；② Deferred 任务登记与持久化
 * （重启可续拉）；③ **Pull 轮询**——回前台批量拉 + 前台 30s 定时器（No Active Polling 纪律：
 * 退后台即停）；④ 结果归属与时效收敛（bodyMd5 比对）→ [events] 事件流供 UI 消费。
 *
 * 分层边界：本服务**不读 Repository**——正文指纹经 [init] 注入的只读端口取得
 * （组合根装配），保持服务与数据层解耦（测试可注入 fake）。
 * 生命周期控制不内嵌（:core 无平台面）：前台开关经 [onForeground]/[onBackgrounded]
 * 由组合根挂 AppLifecycleHub（AiQueueGate 同款）。
 *
 * SSOT：ai-app-split.md §3.11.2 / goodhub on-device-residency.md §7（引擎侧反向通道
 * E3 T3.6 已落）；桥端口语义 = null（宿主未连入，环境态）/ 抛错（宿主错误帧，本轮跳过
 * 下轮重试）/ Map 信封 `{content:{text}}`（ToolRegistry 解包同款）。
 */

/** W6-a 端侧算力联合态回执。解析纪律：text 须为**含 `execution_mode` 键且值为
 *  `"deferred"` 的 JSON 对象**才判联合态——同步产出本身可能是 JSON（模型输出），
 *  禁 JSON 嗅探误判；deferred 回执缺 `task_id` = 宿主契约违约，抛错显式暴露（禁静默降级）。 */
sealed interface OnDeviceOutcome {
    /** 同步直出（温热态）：[text] 即最终推理结果。 */
    data class Immediate(val text: String) : OnDeviceOutcome

    /** 冷态入池回执（queued）：不阻塞调用方，后续按 [taskId] 经 Pull 取结果
     *  （Pull = 交付真理源）。 */
    data class Deferred(
        val taskId: String,
        val status: String,
        /** 宿主下发的剩余保质期（毫秒）；未携带为 -1（**不可作过期判据，以 status 为准**）。 */
        val expiryMs: Int,
    ) : OnDeviceOutcome

    companion object {
        fun parse(text: String): OnDeviceOutcome {
            val decoded: Any? = try {
                McpJson.decodeTree(text)
            } catch (_: Exception) {
                return Immediate(text)
            }
            if (decoded !is Map<*, *> || decoded["execution_mode"] != "deferred") {
                return Immediate(text)
            }
            val taskId = decoded["task_id"]
            if (taskId !is String || taskId.isEmpty()) {
                throw IllegalArgumentException("on_device_complete deferred 回执缺 task_id（宿主契约违约）：$text")
            }
            val status = (decoded["status"] as? String) ?: "queued"
            val expiryMs = (decoded["expiry_ms"] as? Number)?.toInt() ?: -1
            return Deferred(taskId, status, expiryMs)
        }
    }
}

/** 宿主不可用（环境态）：桥未就绪 / 宿主未连入——UI 按「宿主离线」降级，
 *  与宿主侧失败（配额/拒绝，桥端口抛错路径）区分。 */
class OnDeviceHostUnavailable(message: String = "宿主未连入") : Exception(message)

/** Deferred 任务本地登记：宿主侧 WAL 是唯一任务事实，本表是**消费端占位上下文**——
 *  App 重启后仍能按 taskId 续 Pull，并据此做结果归属（itemId）与时效校验（bodyMd5）。
 *  不存 input 全文（宿主已持有请求载荷；本地只留可观测摘要）。 */
data class OnDeviceTaskRecord(
    val taskId: String,
    val itemId: String,
    /** 提交时刻条目正文指纹（bodyMd5）：结果到达时比对，正文已变 → stale 收敛。 */
    val bodyMd5: String,
    /** 任务指令摘要（日志/调试展示用，非交付载荷）。 */
    val instruction: String,
    val createdAtMs: Long,
    val expiryAtMs: Long,
) {
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "taskId" to taskId,
        "itemId" to itemId,
        "bodyMd5" to bodyMd5,
        "instruction" to instruction,
        "createdAtMs" to createdAtMs,
        "expiryAtMs" to expiryAtMs,
    )

    companion object {
        fun fromJson(j: Map<*, *>): OnDeviceTaskRecord? {
            val taskId = j["taskId"] as? String ?: return null
            val itemId = j["itemId"] as? String ?: return null
            val bodyMd5 = j["bodyMd5"] as? String ?: return null
            val createdAt = (j["createdAtMs"] as? Number)?.toLong() ?: return null
            val expiryAt = (j["expiryAtMs"] as? Number)?.toLong() ?: return null
            return OnDeviceTaskRecord(
                taskId = taskId,
                itemId = itemId,
                bodyMd5 = bodyMd5,
                instruction = j["instruction"] as? String ?: "",
                createdAtMs = createdAt,
                expiryAtMs = expiryAt,
            )
        }
    }
}

enum class OnDeviceTaskEventKind { RESULT, FAILED, STALE }

/** Deferred 任务终态事件（UI 收敛占位 → 结果/失败卡）。 */
data class OnDeviceTaskEvent(
    val kind: OnDeviceTaskEventKind,
    val taskId: String,
    val itemId: String,
    val result: String? = null,
    val reason: String? = null,
) {
    val isResult: Boolean get() = kind == OnDeviceTaskEventKind.RESULT
    val isFailed: Boolean get() = kind == OnDeviceTaskEventKind.FAILED
    val isStale: Boolean get() = kind == OnDeviceTaskEventKind.STALE

    companion object {
        fun resultOf(taskId: String, itemId: String, result: String) =
            OnDeviceTaskEvent(OnDeviceTaskEventKind.RESULT, taskId, itemId, result = result)

        fun failedOf(taskId: String, itemId: String, reason: String) =
            OnDeviceTaskEvent(OnDeviceTaskEventKind.FAILED, taskId, itemId, reason = reason)

        fun staleOf(taskId: String, itemId: String) =
            OnDeviceTaskEvent(
                OnDeviceTaskEventKind.STALE, taskId, itemId,
                reason = "条目正文已变化，分析结果已过期",
            )
    }
}

/** 端侧算力桥端口（:app 装配 `McpEngine.reverseRequest` 适配器）。
 *  契约：返回 null = 宿主未连入（环境态）；抛异常 = 宿主错误帧（本轮跳过下轮重试）；
 *  返回 Map = result 信封 `{content:{text}}`。 */
interface OnDeviceBridgePort {
    fun call(method: String, params: Map<String, Any?>): Map<String, Any?>?
}

/** W6-a 端侧异步消费服务单点（:app 组合根装配单例；纯件可多实例测试）。 */
class OnDeviceAsyncService(
    private val bridge: OnDeviceBridgePort,
    private val prefs: PreferencesPort,
    /** 时钟注入（测试可驱动过期/保质期路径；生产 = 系统时钟）。 */
    private val now: () -> Long = { System.currentTimeMillis() },
    /** 轮询间隔（W6 指令拍板：30s；退后台即停，不占后台资源）。 */
    private val pollIntervalMs: Long = 30_000L,
) {
    companion object {
        /** 登记表存储键（Dart 逐字；C5 同款纪律：raw key，前缀由平台端口加 `flutter.`）。 */
        const val PREF_KEY = "on_device.deferred.v1"

        /** 宿主未携带 expiry_ms 时的本地兜底保质期（与宿主缺省 24h 同源）。 */
        const val DEFAULT_EXPIRY_MS: Long = 24 * 60 * 60 * 1000L

        /** 事件环形日志容量（调试快照面；broadcast 流无回放的机械取证）。 */
        const val EVENT_LOG_CAP = 10
    }

    private val tasks = mutableListOf<OnDeviceTaskRecord>()
    private val inflight = mutableSetOf<String>()
    private val mutex = Mutex()
    private var inited = false
    @Volatile
    private var foreground = false

    /** 结果到达时读当前正文指纹的端口（组合根注入 repo.byId → bodyMd5）。 */
    @Volatile
    private var readBodyMd5: (suspend (String) -> String?)? = null

    /** 轮询器（前台 + 有待处理任务时运行；No Active Polling）。 */
    private var timer: Job? = null
    private val scope = CoroutineScope(SupervisorJob())

    private val _events = MutableSharedFlow<OnDeviceTaskEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<OnDeviceTaskEvent> = _events

    /** 事件环形快照（禁旁路 emit；调试/e2e 断言面）。 */
    private val eventLog = mutableListOf<OnDeviceTaskEvent>()

    /** 装配（组合根一次）：载入持久化登记 + 过期清账先于事件消费就位。 */
    suspend fun init(readBodyMd5: (suspend (String) -> String?)?) {
        mutex.withLock {
            if (inited) return
            inited = true
            this.readBodyMd5 = readBodyMd5
            load()
        }
        // 过期清账先于事件订阅就位（重启后已过期任务直接收敛失败事件，防占位悬挂）。
        pruneExpired()
    }

    /** 发起端侧推理（标准原语 `ai/complete`；契约 = goodhub-mcp-sdk api.md §8/§8.7 0.5.0）。
     *  [allowDeferred] = false 时宿主冷态走同步 failFast（存量语义零变化）。
     *  抛错语义：[OnDeviceHostUnavailable]（环境态）/ 桥端口异常（宿主失败帧）。 */
    suspend fun complete(instruction: String, input: String, allowDeferred: Boolean = false): OnDeviceOutcome {
        val env = bridge.call(
            "ai/complete",
            linkedMapOf(
                "instruction" to instruction,
                "input" to input,
                "allow_deferred" to allowDeferred,
            ),
        ) ?: throw OnDeviceHostUnavailable()
        val text = extractText(env) ?: throw IllegalStateException("ai/complete 回程缺 content.text（宿主契约违约）")
        return OnDeviceOutcome.parse(text)
    }

    /** Deferred 回执登记（持久化）+ 确保轮询器就绪。 */
    suspend fun registerDeferred(
        taskId: String,
        itemId: String,
        bodyMd5: String,
        instruction: String,
        expiryMs: Int? = null,
    ) {
        val n = now()
        val expiry = if (expiryMs != null && expiryMs > 0) n + expiryMs else n + DEFAULT_EXPIRY_MS
        mutex.withLock {
            tasks.add(
                OnDeviceTaskRecord(taskId, itemId, bodyMd5, instruction, n, expiry),
            )
            saveLocked()
        }
        ensureTimer()
    }

    /** 撤销本地占位（用户忽略/手动取消——宿主侧 queued 可撤接口未开放，本地摘除后
     *  该任务结果到达即无人认领，宿主到期清账兜底）。 */
    suspend fun dropTask(taskId: String) {
        var changed = false
        mutex.withLock {
            val before = tasks.size
            tasks.removeAll { it.taskId == taskId }
            changed = tasks.size != before
            if (changed) saveLocked()
        }
        if (changed) ensureTimer()
    }

    /** 调试清表（联调设施；残留登记会让「登记数=1」类断言不可重复；生产路径零调用）。 */
    suspend fun clearForDebug() {
        mutex.withLock {
            if (tasks.isEmpty()) return
            tasks.clear()
            saveLocked()
        }
        ensureTimer()
    }

    /** 待处理任务快照（UI 占位恢复用：页面打开时查本条目是否有在途 deferred）。 */
    suspend fun tasksForItem(itemId: String): List<OnDeviceTaskRecord> =
        mutex.withLock { tasks.filter { it.itemId == itemId } }

    /** 登记表快照（调试桥 /debug/state 消费）：值拷贝；空表 = 无在途 deferred。 */
    suspend fun tasksSnapshot(): List<Map<String, Any?>> =
        mutex.withLock { tasks.map { it.toJson() } }

    /** 事件环形快照（迟接入观察者的机械取证）。 */
    fun eventsSnapshot(): List<Map<String, Any?>> = eventLog.map { e ->
        buildMap {
            put("kind", e.kind.name.lowercase())
            put("taskId", e.taskId)
            put("itemId", e.itemId)
            if (e.result != null) put("result", e.result)
            if (e.reason != null) put("reason", e.reason)
        }
    }

    /** 回前台（批量拉一次 + 确保周期轮询器就绪）。 */
    suspend fun onForeground() {
        foreground = true
        ensureTimer()
        pollOnce()
    }

    /** 退后台（停轮询器；No Active Polling）。 */
    suspend fun onBackgrounded() {
        foreground = false
        mutex.withLock {
            timer?.cancel()
            timer = null
        }
    }

    /** 单轮 Pull（回前台触发 + 前台 30s 周期）：逐任务拉取状态，终态收敛 + 持久化。 */
    suspend fun pollOnce() {
        pruneExpired()
        val targets = mutex.withLock { tasks.filter { it.taskId !in inflight } }
        if (targets.isEmpty()) return
        // 并发拉取（各任务独立，宿主侧 M5 身份过滤互不可见）；单任务失败不影响其余。
        val jobs = targets.map { rec -> scope.launch { pollOne(rec) } }
        jobs.forEach { it.join() }
    }

    private suspend fun pollOne(rec: OnDeviceTaskRecord) {
        mutex.withLock { inflight.add(rec.taskId) }
        try {
            val env = bridge.call("host/onDeviceTaskStatus", linkedMapOf("task_id" to rec.taskId))
                ?: return // 宿主未连入：本轮跳过，下轮重试（不摘登记）
            val proj = extractProjection(env) ?: return
            val status = proj["status"]
            val failReason = proj["failReason"]
            when (status) {
                "pendingDelivery", "delivered" -> {
                    // Pull 即交付（宿主 pendingDelivery 查询已置 delivered 并回结果）。
                    val result = proj["result"]
                    if (result !is String || result.isEmpty()) {
                        return // 产物未落账（理论不可达）
                    }
                    deliver(rec, result)
                }
                "queued", "running" -> {
                    // 在途：保持占位
                }
                "expired" -> conclude(
                    rec,
                    OnDeviceTaskEvent.failedOf(rec.taskId, rec.itemId, "任务已过期（宿主超过保质期清账）"),
                )
                "failedExhausted" -> conclude(
                    rec,
                    OnDeviceTaskEvent.failedOf(
                        rec.taskId, rec.itemId,
                        if (failReason is String && failReason.isNotEmpty()) {
                            "端侧推理失败（重试超限）：$failReason"
                        } else {
                            "端侧推理失败（重试超限）"
                        },
                    ),
                )
                "not_found" -> conclude(
                    rec,
                    OnDeviceTaskEvent.failedOf(rec.taskId, rec.itemId, "任务不存在（宿主侧已清账）"),
                )
                else -> println("[DEGRADE] on_device_status_unknown status=$status task=${rec.taskId}")
            }
        } catch (e: OnDeviceHostUnavailable) {
            // 宿主未连入：本轮跳过，下轮重试（不摘登记）。
        } catch (e: Exception) {
            // 宿主错误帧（身份不可辨/桥超时等）：本轮跳过，下轮重试（显式留痕不吞）。
            println("[DEGRADE] on_device_poll_failed task=${rec.taskId} error=${e.message}")
        } finally {
            mutex.withLock { inflight.remove(rec.taskId) }
        }
    }

    /** 结果交付：bodyMd5 时效校验 → result 事件 + 摘登记。 */
    private suspend fun deliver(rec: OnDeviceTaskRecord, result: String) {
        val reader = readBodyMd5
        if (reader != null) {
            val current = reader(rec.itemId)
            if (current == null) {
                // 条目已删：无人认领，静默清账（页面不存在，事件无人消费）。
                conclude(rec, null)
                return
            }
            if (current != rec.bodyMd5) {
                conclude(rec, OnDeviceTaskEvent.staleOf(rec.taskId, rec.itemId))
                return
            }
        }
        conclude(rec, OnDeviceTaskEvent.resultOf(rec.taskId, rec.itemId, result))
    }

    private suspend fun conclude(rec: OnDeviceTaskRecord, event: OnDeviceTaskEvent?) {
        mutex.withLock {
            tasks.removeAll { it.taskId == rec.taskId }
            saveLocked()
        }
        ensureTimer()
        if (event != null) emit(event)
    }

    /** 本地过期清账（expiryAtMs 已过 → failed 事件 + 摘登记）。 */
    suspend fun pruneExpired() {
        val n = now()
        val expired = mutex.withLock { tasks.filter { it.expiryAtMs <= n } }
        for (t in expired) {
            conclude(t, OnDeviceTaskEvent.failedOf(t.taskId, t.itemId, "任务已过期"))
        }
    }

    /** 轮询器纪律：仅前台 + 有待处理任务时运行（No Active Polling）。 */
    private suspend fun ensureTimer() {
        mutex.withLock {
            if (foreground && tasks.isNotEmpty() && timer == null) {
                timer = scope.launch {
                    while (true) {
                        delay(pollIntervalMs)
                        pollOnce()
                    }
                }
            }
            if (!foreground || tasks.isEmpty()) {
                timer?.cancel()
                timer = null
            }
        }
    }

    private fun emit(e: OnDeviceTaskEvent) {
        eventLog.add(e)
        if (eventLog.size > EVENT_LOG_CAP) eventLog.removeAt(0)
        _events.tryEmit(e)
    }

    /** 载入持久化登记；脏数据兜底 = 清表重建（任务宿主侧为准，本地丢表不伤正确性，仅丢占位）。 */
    private suspend fun load() {
        val raw = prefs.getString(PREF_KEY) ?: return
        if (raw.isEmpty()) return
        try {
            val decoded = McpJson.decodeTree(raw)
            if (decoded is List<*>) {
                for (e in decoded) {
                    if (e is Map<*, *>) {
                        OnDeviceTaskRecord.fromJson(e)?.let { tasks.add(it) }
                    }
                }
            }
        } catch (e: Exception) {
            println("[DEGRADE] on_device_load_failed error=$e（已清表）")
            tasks.clear()
        }
    }

    /** 调用方持有 [mutex]。 */
    private fun saveLocked() {
        prefs.setString(PREF_KEY, McpJson.encode(tasks.map { it.toJson() }))
    }

    /** 宿主 result 信封 → content.text（联合态/投影的承载）。 */
    private fun extractText(env: Map<*, *>): String? {
        val content = env["content"]
        if (content is Map<*, *> && content["text"] is String) return content["text"] as String
        return null
    }

    /** 宿主 result 信封 → content.text 的 JSON 投影（status 拉取）。 */
    private fun extractProjection(env: Map<*, *>): Map<*, *>? {
        val text = extractText(env) ?: return null
        val proj = try {
            McpJson.decodeTree(text)
        } catch (_: Exception) {
            return null
        }
        return proj as? Map<*, *>
    }

    /** 测试/进程收尾：停轮询器 + 关事件流。 */
    fun dispose() {
        scope.cancel()
    }
}
