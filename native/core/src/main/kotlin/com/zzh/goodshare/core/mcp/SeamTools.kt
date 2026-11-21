package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.ApplyAiResultCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.TaskActionCodec

/** AI 宿主 App 接缝族工具（ai-app-split.md §3，lib/mcp/tools.dart claim/touch/release/
 *  apply 逐字移植）。占位守卫保证远程任务不被本进程消费者吃掉（QueueConsumer SQL 层排除）；
 *  apply 走 ItemActionHandler 同一落库出口（actor=pipeline 特权主体，与进程内消费者同一身份）。 */
class SeamTools {

    @McpTool(name = "claim_ai_task")
    fun claimAiTask(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        // ai-app-split.md §3.2：原子认领最旧一条远程 pending 任务（占位守卫
        // 保证它不会被本进程消费者吃掉）。载荷纯文本、无附件（M0 拍板）。
        val claimed = ctx.repo.claimRemoteTask()
            ?: return listOf(textJson(linkedMapOf("status" to "idle")))
        val taskId = claimed["task_id"] as String
        val itemId = claimed["item_id"] as String
        val taskAction = claimed["task_action"] as String
        val block = TaskActionCodec.parseBlockAction(taskAction)
        // 条目可见性口径（ai-template.md §4 授权断点修复）：远程任务入队时已过 ai_visible
        // 主体门禁——**claim 信任已入队任务**，不再按 aiVisible 复检（复检放读取侧=门禁形同虚设）。
        // Vault / 已删仍天然挡（byId 默认过滤）+ not_found 兜底：不丢任务（保持 processing），
        // 宿主 apply 一个 failed 收尾，避免孤儿 processing 白等 30s 僵尸回收。
        val item = ctx.repo.byId(itemId)
        if (item == null) {
            return listOf(
                textJson(
                    linkedMapOf(
                        "status" to "not_found",
                        "task_id" to taskId,
                        "item_id" to itemId,
                        "task_action" to taskAction,
                        "note" to "条目已不可见（已删除或对 AI 不可见），请用 apply_ai_result 回写 failed 收尾",
                    )
                )
            )
        }
        var text: String
        var blockKey: String? = null
        if (block != null) {
            blockKey = block.blockKey
            // 块摘要源 = 块产物文本（transcript → ocr_text，与 QueueConsumer §2.5 同口径）。
            text = ""
            for (kind in listOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.OCR_TEXT)) {
                val t = ctx.repo.blockArtifacts.get(itemId, block.blockKey, kind)?.text
                if (!t.isNullOrBlank()) {
                    text = t
                    break
                }
            }
        } else {
            text = item.humanMd ?: item.rawContent ?: ""
        }
        return listOf(
            textJson(
                linkedMapOf<String, Any?>().apply {
                    put("status", "claimed")
                    put("task_id", taskId)
                    put("item_id", itemId)
                    put("task_action", taskAction)
                    put("text", text)
                    if (taskAction == TaskActionCodec.TASK_LLM_TAGS) put("human_tags", item.tags)
                    // 模板任务显式回 template_id（ai-template.md §6）：宿主免解析动作串，
                    // 直接 resources/read goodshare://templates/{id} 取 skill。
                    if (taskAction.startsWith("${TaskActionCodec.TASK_TEMPLATE_APPLY}:")) {
                        put("template_id", taskAction.substring(TaskActionCodec.TASK_TEMPLATE_APPLY.length + 1))
                    }
                    if (blockKey != null) put("block_key", blockKey)
                    put("version", item.version)
                }
            )
        )
    }

    @McpTool(name = "touch_ai_task")
    fun touchAiTask(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val tid = strArg(args["task_id"])
        if (tid == null || tid.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 task_id 不能为空")
        ctx.repo.touchTask(tid)
        val exists = ctx.repo.taskById(tid) != null
        return listOf(textJson(linkedMapOf("exists" to exists)))
    }

    @McpTool(name = "release_ai_task")
    fun releaseAiTask(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        // ai-app-split.md §3.12 Release 原语（W4-A）：processing → pending，宿主算力
        // 暂时不可用时主动让出——立即回收可认领，毒丸防护（apply failed）语义不变、与其正交。
        val rid = strArg(args["task_id"])
        if (rid == null || rid.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 task_id 不能为空")
        val released = ctx.repo.releaseRemoteTask(rid)
        return listOf(textJson(linkedMapOf("released" to released)))
    }

    @McpTool(name = "apply_ai_result")
    fun applyAiResult(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        // ai-app-split.md §3.4：与进程内 QueueConsumer 同一落库出口——镜像其
        // ReconstructResult 组装（摘要/关键词/块摘要三分支，rawEcho 保护自动保留正文）。
        // actor=pipeline：与管线同一特权主体（门控唯一放行者）。
        val taskId = strArg(args["task_id"])
        if (taskId == null || taskId.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 task_id 不能为空")
        val itemId = strArg(args["id"])
        if (itemId == null || itemId.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val task = ctx.repo.taskById(taskId)
            ?: throw McpRpcError(ERR_INVALID_PARAMS, "任务不存在：$taskId")
        val summaryMd = strArg(args["summary_md"])
        val tagsArg = (args["tags"] as? List<*>)?.map { "$it" }
        val templateOutput = strArg(args["template_output"])
        val note = strArg(args["note"])
        val hasSummary = !summaryMd.isNullOrBlank()
        val hasTags = tagsArg != null && tagsArg.isNotEmpty()
        val hasTemplateOutput = !templateOutput.isNullOrBlank()
        if (!hasSummary && !hasTags && !hasTemplateOutput && (note == null || note.trim().isEmpty())) {
            throw McpRpcError(
                ERR_INVALID_PARAMS,
                "summary_md / tags / template_output / note 至少给一个（无产出须带原因说明）",
            )
        }
        // 产出组装（按认领时 task_action 分叉；块摘要落块产物，条目字段零触碰）
        val taskAction = task["task_action"] as? String
        val block = TaskActionCodec.parseBlockAction(taskAction)
        val blockKey = block?.blockKey
        val base = ctx.repo.byId(itemId, aiVisible = true)?.rawContent ?: ""
        val result = if (block != null) {
            // 块分支：blockKey + 摘要产物；humanMd 回填 raw 走 rawEcho 保护不动正文。
            ReconstructResult(
                humanMd = base,
                note = note,
                blockKey = blockKey,
                blockArtifacts = if (hasSummary) {
                    listOf(BlockArtifactInput(BlockArtifactKind.SUMMARY, text = summaryMd!!.trim()))
                } else null,
            )
        } else {
            ReconstructResult(
                humanMd = base,
                summaryMd = if (hasSummary) summaryMd!!.trim() else null,
                tags = if (hasTags) tagsArg!! else emptyList(),
                note = note,
                templateOutput = if (hasTemplateOutput) templateOutput!!.trim() else null,
                templateId = strArg(args["template_id"]),
            )
        }
        // 任务记账与消费者同口径（queue_consumer catch 段）：落库成功 = completed
        //（note 透传「完成但无产出」原因）；落库被拒（乐观锁/Schema/编辑锁）= failed
        // + 原因 note（错误必须被人与 AI 感知，R1）后错误原样上抛（e.data.code
        // 供宿主自我纠正）。宿主重试 = 重新触发 summarize_item/extract_tags 入新任务。
        try {
            val r = guarded {
                ctx.handler.execute(
                    ApplyAiResultCommand(
                        itemId,
                        result,
                        taskAction = taskAction,
                        expectedVersion = intArg(args["expected_version"]),
                    ),
                    actor = CommandActor.pipeline,
                )
            }
            // note 取推理产物载荷（ReconstructResult.note），与 QueueConsumer 完成路径同口径——
            // handler 回执 note 是「已回写」提示，不是任务完成原因。
            ctx.repo.finishTask(taskId, "completed", note = result.note)
            val payload = linkedMapOf<String, Any?>("task_status" to "completed")
            payload.putAll(r.toJson())
            return listOf(textJson(payload))
        } catch (e: McpRpcError) {
            val code = (e.data as? Map<*, *>)?.get("code")
            // R1：note 必须带具体原因（例如命中的坏标签），不能只剩机器码；
            // code 附在末尾，既有 version_conflict 对账断言仍成立。
            ctx.repo.finishTask(
                taskId,
                "failed",
                note = "回写被拒：${e.message}" + if (code != null) "（$code）" else "",
            )
            throw e
        }
    }
}
