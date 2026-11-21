package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.itemToJson
import com.zzh.goodshare.core.data.TaskActionCodec
import java.io.File
import java.util.Base64
import java.net.URLEncoder

/** 只读查询族工具（lib/mcp/tools.dart list_items/get_item/query_machine_data/
 *  get_timeline_context/get_job_status/list_jobs 逐字移植）。
 *  隐私硬约束由 Repository 默认查询保证：aiVisible=true 全线，Vault 与已删条目物理不可见。 */
class ReadTools {

    @McpTool(name = "list_items")
    fun listItems(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val query = strArg(args["query"])
        val type = strArg(args["type"])
        val limit = clampInt(args["limit"], 20, 1, 100)
        val offset = clampInt(args["offset"], 0, 0, 1 shl 30)
        val items = ctx.repo.list(query = query, type = type, limit = limit, offset = offset, aiVisible = true)
        val total = ctx.repo.count(query = query, type = type, aiVisible = true)
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "total" to total,
                    "count" to items.size,
                    "offset" to offset,
                    "items" to items.map {
                        linkedMapOf<String, Any?>().apply {
                            put("id", it.id)
                            put("type", it.itemType)
                            put("title", it.humanTitle)
                            put("preview", previewOf(it))
                            put("tags", it.tags)
                            put("source", it.sourceApp)
                            put("createdAt", isoOf(it.createdAt))
                            if (it.hasAttachment) put("attachments", 1)
                        }
                    },
                ),
            )
        )
    }

    @McpTool(name = "get_item")
    fun getItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"]) ?: "${args["id"]}"
        if (id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val it = ctx.repo.byId(id, aiVisible = true) // 排除 Vault 与已删，且 AI 仅可见 ai_visible=1 条目
            ?: throw McpRpcError(ERR_INVALID_PARAMS, "条目不存在: id=$id")
        // 与命令结果共用同一序列化口径：AI 上下文里只有一种 item 形状
        val itemJson = itemToJson(it).toMutableMap()
        // 最近一次 AI 任务的原因（失败原因 / 「完成但无产出」说明）一并回传：
        // 同一份文字既给人看（任务队列页）也给 AI 读，避免 AI 只能猜「为什么没译文」
        val task = ctx.repo.lastTaskOf(it.id ?: "")
        if (task != null) {
            itemJson["last_task"] = linkedMapOf<String, Any?>(
                "action" to (task["task_action"] ?: ""),
                "status" to (task["status"] ?: ""),
            ).apply { if (task["last_note"] != null) put("note", task["last_note"]) }
        }
        // 字幕产物内联（asr-subtitle.md §10 拍板方案 1）：字幕是纯文件产物不进条目表。
        // 文件极小直接内联；超长音源超帽只报大小防响应膨胀。
        // DEGRADE: 字幕目录不可得（docsDir null）跳过字段——字幕是增强层，不得拖挂条目主读取路径。
        try {
            val subs = mutableListOf<Map<String, Any?>>()
            for (f in listSubtitleFiles(ctx.docsDir, it.id ?: "")) {
                val file = File(f.path)
                if (!file.exists()) continue
                subs.add(
                    linkedMapOf<String, Any?>().apply {
                        put("ext", f.ext)
                        if (f.lang != null) put("lang", f.lang)
                        put("size", f.size)
                        if (f.size <= K_SUBTITLE_INLINE_MAX_BYTES) put("content", file.readText())
                    }
                )
            }
            if (subs.isNotEmpty()) itemJson["subtitles"] = subs
        } catch (e: Exception) {
            println("[McpTools] subtitle list failed (ignored): $e")
        }
        // 块附件通道摘要（block-artifact-workflow.md §7）：状态可见性走兄弟字段
        // block_tasks（拍板：不混进产物清单——产物是数据、任务是进度，两类信息分轨）。
        try {
            val arts = ctx.repo.blockArtifacts.listForItem(it.id ?: "")
            if (arts.isNotEmpty()) {
                itemJson["block_artifacts"] = arts.map { a ->
                    linkedMapOf<String, Any?>().apply {
                        put("block_key", a.blockKey)
                        put("kind", a.kind)
                        if (!a.text.isNullOrBlank()) put("text_size", a.text!!.length)
                        if (!a.filePath.isNullOrEmpty()) put("file_path", a.filePath)
                        if (!a.metaJson.isNullOrEmpty()) put("meta", a.metaJson)
                    }
                }
            }
            // block_tasks 只报 active（pending/processing）：回答「还在跑吗」，
            // 已产出 / 失败态归 block_artifacts 与 last_note 两条通道（§7）。
            val blockTasks = mutableListOf<Map<String, Any?>>()
            for (t in ctx.repo.activeBlockTasksOf(it.id ?: "")) {
                val parsed = TaskActionCodec.parseBlockAction(t["task_action"] as? String) ?: continue
                blockTasks.add(
                    linkedMapOf<String, Any?>(
                        "job_id" to t["task_id"],
                        "action" to parsed.head,
                        "block_key" to parsed.blockKey,
                        "status" to (t["status"] ?: ""),
                        "enqueued_at" to isoOf((t["updated_at"] as? Number)?.toLong() ?: 0L),
                    ).apply { if (t["last_note"] != null) put("note", t["last_note"]) }
                )
            }
            if (blockTasks.isNotEmpty()) itemJson["block_tasks"] = blockTasks
        } catch (e: Exception) {
            println("[McpTools] block artifacts/tasks list failed (ignored): $e")
        }
        val blocks = mutableListOf<Map<String, Any?>>(linkedMapOf("type" to "text", "text" to McpJson.encode(itemJson)))
        val f = it.rawFilePath
        if (!f.isNullOrEmpty()) {
            val file = File(f)
            if (file.exists()) {
                val mime = mimeOf(f)
                val len = file.length()
                if (mime.startsWith("image/") && len <= K_INLINE_MAX_BYTES) {
                    // 小图直接内联（Binder 1MB 事务安全）；大图/非图片改 mcp-blob URI，
                    // 宿主经 resources/read(mcp-blob://) 取字节（#3，严禁 $ref://）。
                    blocks.add(
                        linkedMapOf(
                            "type" to "image",
                            "data" to Base64.getEncoder().encodeToString(file.readBytes()),
                            "mimeType" to mime,
                        )
                    )
                } else {
                    blocks.add(
                        linkedMapOf(
                            "type" to "resource_link",
                            // URLEncoder 与 readBlob 的 URLDecoder 自洽（+↔空格双向还原）；
                            // Dart 侧 Uri.encodeComponent 仅产生不落盘的运行期 URI，无跨端持久面。
                            "uri" to (K_BLOB_URI_PREFIX + URLEncoder.encode(f, "UTF-8")),
                            "mimeType" to mime,
                        )
                    )
                }
            }
        }
        return blocks
    }

    @McpTool(name = "query_machine_data")
    fun queryMachineData(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val query = strArg(args["query"])
        val type = strArg(args["type"])
        val limit = clampInt(args["limit"], 20, 1, 100)
        val offset = clampInt(args["offset"], 0, 0, 1 shl 30)
        val all = ctx.repo.list(query = query, type = type, limit = limit, offset = offset, aiVisible = true)
        val withMachine = all.filter { !it.machineJson.isNullOrEmpty() }
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "total" to withMachine.size,
                    "items" to withMachine.map {
                        linkedMapOf<String, Any?>(
                            "id" to it.id,
                            "type" to it.itemType,
                            "machine_json" to McpJson.decodeTree(it.machineJson!!),
                            "createdAt" to isoOf(it.createdAt),
                        )
                    },
                )
            )
        )
    }

    @McpTool(name = "get_timeline_context")
    fun getTimelineContext(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val date = args["date"]
        if (date !is String || !Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(date)) {
            throw McpRpcError(ERR_INVALID_PARAMS, "参数 date 必须是 YYYY-MM-DD")
        }
        val items = ctx.repo.listByDate(date, aiVisible = true)
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "date" to date,
                    // 健康/日历随 V3 健康接入填充（F1：MVP/V2 恒空）
                    "health" to null,
                    "events" to emptyList<Any?>(),
                    "ingested_items" to items.map {
                        linkedMapOf<String, Any?>(
                            "id" to it.id,
                            "type" to it.itemType,
                            "title" to it.humanTitle,
                            "preview" to previewOf(it),
                            "createdAt" to isoOf(it.createdAt),
                        )
                    },
                )
            )
        )
    }

    @McpTool(name = "get_job_status")
    fun getJobStatus(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val jobId = strArg(args["job_id"])
        val itemId = strArg(args["id"])
        if ((jobId == null || jobId.trim().isEmpty()) && (itemId == null || itemId.trim().isEmpty())) {
            throw McpRpcError(ERR_INVALID_PARAMS, "参数 job_id 与 id 至少提供一个")
        }
        val task: Map<String, Any?>?
        if (jobId != null && jobId.trim().isNotEmpty()) {
            task = ctx.repo.taskById(jobId.trim()).let { t ->
                // job_id 查到的任务若其条目不可见（Vault/已删），不回传内容
                val owner = t?.get("item_id") as? String
                if (owner != null && ctx.repo.byId(owner, aiVisible = true) == null) null else t
            }
        } else {
            // 按条目查最近任务：条目可见才回传（byId 默认排除 Vault 与已删）
            val it = ctx.repo.byId(itemId!!.trim(), aiVisible = true)
            if (it == null) {
                return listOf(
                    textJson(
                        linkedMapOf(
                            "found" to false,
                            "hint" to "条目不存在或不可见（Vault/已删）；可先 list_jobs 查看最近任务",
                        )
                    )
                )
            }
            task = ctx.repo.lastTaskOf(it.id ?: "")
        }
        if (task == null) {
            return listOf(
                textJson(
                    linkedMapOf(
                        "found" to false,
                        "hint" to "任务不存在或条目不可见；可先 list_jobs 查看最近任务",
                    )
                )
            )
        }
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "found" to true,
                    "job_id" to task["task_id"],
                    "item_id" to task["item_id"],
                    "action" to (task["task_action"] ?: ""),
                    "status" to (task["status"] ?: ""),
                    "updated_at" to isoOf((task["updated_at"] as? Number)?.toLong() ?: 0L),
                ).apply { if (task["last_note"] != null) put("note", task["last_note"]) }
            )
        )
    }

    @McpTool(name = "list_jobs")
    fun listJobs(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val limit = clampInt(args["limit"], 20, 1, 50)
        val rows = ctx.repo.listTasks(limit = limit)
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "count" to rows.size,
                    "jobs" to rows.map { t ->
                        linkedMapOf<String, Any?>(
                            "job_id" to t["task_id"],
                            "item_id" to t["item_id"],
                            "item_title" to t["human_title"],
                            "action" to (t["task_action"] ?: ""),
                            "status" to (t["status"] ?: ""),
                            "updated_at" to isoOf((t["updated_at"] as? Number)?.toLong() ?: 0L),
                        ).apply { if (t["last_note"] != null) put("note", t["last_note"]) }
                    },
                )
            )
        )
    }
}
