package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ApplyAiResultCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.model.InboxItem
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** ai_task_queue 消费者（PRD 模块二 v1 脚手架；lib/ai/queue_consumer.dart 同步化移植）：
 *  轮询 pending 任务，经 ReconstructorRegistry 取实现做双态重构，把产出写回条目。
 *  失败：任务置 failed、条目 is_processed=-1（退避重试/死信属 V2 §3.5 范畴）。
 *
 *  平台移位（devlog 留痕）：Dart Timer.periodic 轮询与心跳 → JVM ScheduledExecutorService
 *  （daemon）；Future.timeout → 子线程 future.get(timeout)。其余语义逐字。 */
class QueueConsumer(
    private val repo: Repository,
    private val registry: ReconstructorRegistry,
    private val handler: ItemActionHandler,
    val pollIntervalMs: Long = 3_000,
    /** documents 沙箱基目录（块媒体 local:// → 绝对路径解析用）；null = 未注入（块媒体解析 fail-closed）。 */
    private val documentsDir: String? = null,
) {

    /** 推理门控（第 3 档设备状态感知调度）：返回 false 时本次 poll 停止认领新任务，
     *  任务停留 pending 等待时机（如低电量 / 内存压力下暂停，不抛异常）。null = 不门控。 */
    var canProcess: (() -> Boolean)? = null

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "queue-consumer-poll").apply { isDaemon = true }
    }
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "queue-consumer-task").apply { isDaemon = true }
    }
    private var pollFuture: java.util.concurrent.ScheduledFuture<*>? = null
    /** 僵尸回收周期巡检（P1-3）：不再只靠前台 resume/内存压力单点触发——processing 任务
     *  心跳停摆（心跳线程 Error 死亡等）而无人切前后台时，由巡检兜底回收。与 pollOnce 同在
     *  单线程 scheduler 上串行执行，无 JDBC 并发写竞争。 */
    private var reclaimSweepFuture: java.util.concurrent.ScheduledFuture<*>? = null
    private var running = false

    @Volatile
    private var busy = false

    val isRunning: Boolean get() = running

    /** 启动轮询；与 app 同生命周期（前台服务保活场景下持续消费）。 */
    fun start() {
        if (running) return
        running = true
        pollFuture = scheduler.scheduleWithFixedDelay(
            { try { pollOnce() } catch (e: Exception) { println("[QueueConsumer] poll failed: $e") } },
            pollIntervalMs, pollIntervalMs, TimeUnit.MILLISECONDS,
        )
        reclaimSweepFuture = scheduler.scheduleWithFixedDelay(
            { try { reclaimStaleTasks() } catch (e: Exception) { println("[QueueConsumer] reclaim sweep failed: $e") } },
            RECLAIM_SWEEP_INTERVAL_S, RECLAIM_SWEEP_INTERVAL_S, TimeUnit.SECONDS,
        )
    }

    fun stop() {
        pollFuture?.cancel(false)
        pollFuture = null
        reclaimSweepFuture?.cancel(false)
        reclaimSweepFuture = null
        running = false
    }

    /** 回收僵尸任务（delegate Repository.reclaimStaleTasks）：将卡在 processing 的超时任务
     *  重置为 pending，供前台轮询重新认领。冷启动与生命周期 resumed 各调一次 + start() 起周期
     *  巡检兜底（P1-3：processing 卡死且无人切前后台时不再无限滞留）。 */
    fun reclaimStaleTasks(): Int = repo.reclaimStaleTasks()

    /** 排空当前 pending 任务（单条串行，防止并发写同一条目）。返回处理条数。
     *  [force] = true 用于用户在前台主动触发（如「重新处理」）：跳过设备状态门控立即处理。 */
    fun pollOnce(force: Boolean = false): Int {
        if (busy) return 0
        busy = true
        var processed = 0
        try {
            while (true) {
                // force=true 时无视 canProcess（省电/内存门控），确保用户主动操作有响应
                if (!force && canProcess != null && !canProcess!!()) break // 设备状态不允许则停手
                val tasks = repo.pendingTasks(limit = 1)
                if (tasks.isEmpty()) break
                process(tasks.first())
                processed++
            }
        } finally {
            busy = false
        }
        return processed
    }

    /** 块媒体 url（local://…）→ 沙箱绝对路径（lib/media/block_media.dart resolveBlockMediaPath 对位）。
     *  非 local:// 原样返回；local:// 而 [documentsDir] 未注入 → fail-closed 抛错（任务按 failed 落 note，
     *  与 Dart 侧 path_provider 异常同归宿），严禁静默返回原文冒充路径。 */
    private fun resolveBlockMediaPath(url: String): String {
        if (!url.startsWith("local://")) return url
        val dir = documentsDir ?: throw IllegalStateException("documents 目录未注入，无法解析块媒体路径：$url")
        return "$dir/${url.substring("local://".length)}"
    }

    private fun process(task: Map<String, Any?>) {
        val taskId = task["task_id"] as String
        val itemId = task["item_id"] as String
        val taskAction = task["task_action"] as String?
        // 块附件通道（§2.5）：block_* 任务失败不标条目 is_processed（块任务的产物在块级，条目状态零触碰）。
        val blockParsed = TaskActionCodec.parseBlockAction(taskAction)
        val isBlock = blockParsed != null
        if (!repo.claimTask(taskId)) return // 已被取消/认领，跳过

        val item = repo.byId(itemId, includeDeleted = true)
        if (item == null || item.isDeleted) {
            // 条目在入队后被删（软删已会取消任务，此处兜底竞态）
            repo.finishTask(taskId, "cancelled")
            return
        }

        // §6.1 防呆兜底：block 前缀但解析非法（伪造 key / 格式坏——动作层是唯一合法入队口，
        // 此为纵深防御）→ failed + note，**不得**静默落占位实现把 rawContent 写进 human_md。
        if (!isBlock && taskAction != null && TaskActionCodec.BLOCK_ACTION_HEADS.any { taskAction.startsWith("$it:") }) {
            repo.finishTask(
                taskId,
                "failed",
                note = "block 任务动作串非法（block_key 须为正文媒体行的 local:// 路径），未执行",
            )
            return
        }

        // 块任务输入源解析（§2.5）：块媒体绝对路径 + 块翻译/摘要的源产物文本。
        var blockFilePath: String? = null
        var blockSourceText: String? = null
        if (blockParsed != null) {
            // 顶级条目统一（§2.7）：block_key='item' 的媒体源就是条目 rawFilePath；行内块仍按 key 解析。
            blockFilePath = if (blockParsed.blockKey == BlockArtifactKind.TOP_LEVEL_KEY) {
                item.rawFilePath
            } else {
                resolveBlockMediaPath(blockParsed.blockKey)
            }
            if (blockParsed.head == "block_translate") {
                val src = TaskActionCodec.blockTranslateSourceKindOf(taskAction)
                if (src != null) {
                    blockSourceText = repo.blockArtifacts.get(itemId, blockParsed.blockKey, src)?.text
                }
            } else if (blockParsed.head == "block_summarize") {
                for (kind in listOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.OCR_TEXT)) {
                    val t = repo.blockArtifacts.get(itemId, blockParsed.blockKey, kind)?.text
                    if (!t.isNullOrEmpty() && t.trim().isNotEmpty()) {
                        blockSourceText = t
                        break
                    }
                }
            }
        }

        // 心跳：端侧 AI 任务可能耗时较长，每 [HEARTBEAT_INTERVAL_S]s 刷新 updated_at，避免被 reclaimStaleTasks 误判为僵尸任务。
        // ⚠ 2026-12-16 修复：此前 executor 创建后从未 schedule（死代码）——长任务（转写 600s）
        // updated_at 停在认领时刻，任何回收触发点（前台 resume/内存压力）都会误回收重跑（循环放大）。
        // ⚠ 2026-12-26 P1-3：reclaim 阈值 30s→60s——30s = 心跳 6 拍余量，DB 写锁竞争/GC 停顿
        // 延迟 >25s 即误回收活跃长任务重跑（循环放大）；60s = 12 拍余量，真死任务检测延迟的
        // 代价由周期巡检（RECLAIM_SWEEP_INTERVAL_S）兜底吸收。
        val heartbeat = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "queue-heartbeat").apply { isDaemon = true }
        }
        heartbeat.scheduleAtFixedRate({
            try {
                repo.touchTask(taskId)
            } catch (_: Exception) {
                // 心跳刷新失败不阻断主流程（下次 tick 重试；任务真死由 reclaim 兜底）
            }
        }, HEARTBEAT_INTERVAL_S, HEARTBEAT_INTERVAL_S, TimeUnit.SECONDS)
        try {
            val input = ReconstructInput(
                itemId = item.id!!,
                itemType = item.itemType,
                sourceType = item.sourceType,
                rawContent = item.rawContent,
                humanMd = item.humanMd,
                rawFilePath = item.rawFilePath,
                taskAction = taskAction,
                humanTags = item.tags,
                blockKey = blockParsed?.blockKey,
                blockFilePath = blockFilePath,
                blockSourceText = blockSourceText,
            )
            val impl = registry.resolve(input)
            // 超时兜底：任一实现挂起都会永久占住 _busy 与任务心跳，导致队列堵死。超时降级为
            // 「占位完成」，与项目「降级不卡死」口径一致。分档：clip 180s / 转写 600s / LLM 120s / 默认 60s。
            val isLlmTask = input.taskAction == TaskActionCodec.TASK_LLM_SUMMARIZE ||
                input.taskAction == TaskActionCodec.TASK_LLM_TAGS
            // 切片任务 = 提区间音轨 + ASR + LLM 摘要三段串行（video-clips.md）
            val isClipTask = input.taskAction?.startsWith(TaskActionCodec.TASK_CLIP_PREFIX) == true
            // 转写任务（条目级 transcribe_audio* / 块级 block_transcribe*）放宽到 600s（2026-10-06 根因修复）。
            val isTranscribeTask = TaskActionCodec.isTranscribeAction(input.taskAction) ||
                input.taskAction?.startsWith("block_transcribe") == true
            val timeoutSeconds = when {
                isClipTask -> TASK_TIMEOUT_CLIP_S
                isTranscribeTask -> TASK_TIMEOUT_TRANSCRIBE_S
                isLlmTask -> TASK_TIMEOUT_LLM_S
                else -> TASK_TIMEOUT_DEFAULT_S
            }
            // 执行侧计时（§4 卡头耗时）：耗时在重建器执行处实测，注入各产物 meta_json.elapsed_ms。
            val sw = System.nanoTime()
            var result: ReconstructResult
            try {
                val future = executor.submit(java.util.concurrent.Callable { impl.reconstruct(input) })
                result = future.get(timeoutSeconds, TimeUnit.SECONDS)
            } catch (e: java.util.concurrent.TimeoutException) {
                result = ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    // 超时也是「静默成功」：任务记 completed 却零产出，用户/AI 会误判正常。
                    // 按 R1/R3 必须明说——降级完成也要带原因（2026-09-28 决策）。
                    note = "处理超时（${timeoutSeconds}s 未结束），已降级为占位完成，未执行 AI 重构" +
                        "（可手动重试，或在设置中触发对应 AI 动作）",
                )
            }
            val elapsedMs = (System.nanoTime() - sw) / 1_000_000
            // §4 卡头耗时注入：块任务把实测耗时合入各产物 meta_json.elapsed_ms（读旧值防覆盖元数据）。
            if (result.blockKey != null && result.blockArtifacts != null) {
                result = ReconstructResult(
                    humanMd = result.humanMd,
                    machineJson = result.machineJson,
                    tags = result.tags,
                    itemType = result.itemType,
                    facets = result.facets,
                    translatedMd = result.translatedMd,
                    translateLang = result.translateLang,
                    summaryMd = result.summaryMd,
                    note = result.note,
                    clip = result.clip,
                    docMetaJson = result.docMetaJson,
                    blockKey = result.blockKey,
                    blockResetKinds = result.blockResetKinds,
                    blockArtifacts = result.blockArtifacts!!.map { a ->
                        BlockArtifactInput(
                            a.kind,
                            text = a.text,
                            filePath = a.filePath,
                            metaJson = mergeElapsed(a.metaJson, elapsedMs),
                        )
                    },
                )
            }
            // 经 Handler 特权入口回写（machine_json 过 Schema、item_type 变更受 AI 特权约束），
            // 与 UI / MCP 共用同一落库出口；actor=pipeline 由本文件（管线传输层）指定，命令载荷无法伪造；
            // taskAction 透传供动作层识别模板任务走只追加分支（ai-template.md §3）。
            handler.execute(
                ApplyAiResultCommand(item.id!!, result, taskAction = taskAction),
                actor = CommandActor.pipeline,
            )
            // 完成也带 note：「跑完了但没产出」必须有原因，否则用户分不清成功与失败
            repo.finishTask(taskId, "completed", note = result.note)
            // R1 URL 摘要已改串联式单任务（2026-10-09 二次收敛）：跨任务链逻辑删除。
        } catch (e: Exception) {
            println("[QueueConsumer] task failed: $e")
            // 块任务不写条目 is_processed（§2.5「条目字段零触碰」）：条目级任务才标失败位。
            if (!isBlock) repo.markItemFailed(item.id!!)
            // 错误原因必须落库：否则人和 AI 都看不到到底为什么失败
            repo.finishTask(taskId, "failed", note = "处理异常：$e")
        } finally {
            heartbeat.shutdownNow()
        }
    }

    /** 实测耗时合入产物 meta_json（保留重建器已写的 cues/mode 等键）。
     *  meta_json 为空 / 非 JSON 对象时新建（坏值直接覆盖——耗时展示不为其让路）。 */
    private fun mergeElapsed(metaJson: String?, elapsedMs: Long): String {
        val m = LinkedHashMap<String, Any?>()
        if (!metaJson.isNullOrEmpty()) {
            try {
                val decoded = DartJson.decodeStrict(metaJson)
                if (decoded.isJsonObject) m.putAll(InboxItem.entryMap(decoded.asJsonObject))
            } catch (e: Exception) {
                // [DEGRADE] 旧 meta_json 解析失败：丢弃旧键仅写 elapsed_ms（耗时展示不为其让路），异常留痕
                println("[QueueConsumer] [DEGRADE] meta_json decode failed: $e")
            }
        }
        m["elapsed_ms"] = elapsedMs
        return DartJson.encode(m)
    }

    companion object {
        /** 任务超时档（2026-10-06 分档拍板）：clip 三段串行 180s / 转写 600s / LLM 120s / 默认 60s。 */
        const val TASK_TIMEOUT_CLIP_S = 180L
        const val TASK_TIMEOUT_TRANSCRIBE_S = 600L
        const val TASK_TIMEOUT_LLM_S = 120L
        const val TASK_TIMEOUT_DEFAULT_S = 60L

        /** 心跳间隔（touchTask 刷 updated_at）：reclaim 阈值须为其 12 倍余量（P1-3）。 */
        const val HEARTBEAT_INTERVAL_S = 5L

        /** 僵尸回收周期巡检间隔：processing 心跳停摆的任务最迟 ~此间隔内被巡检回收。 */
        const val RECLAIM_SWEEP_INTERVAL_S = 60L
    }
}
