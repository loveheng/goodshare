package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.ActionErrorCode
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.AppendSegmentCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.action.DeleteItemCommand
import com.zzh.goodshare.core.action.ItemCommandJson
import com.zzh.goodshare.core.action.PinCommand
import com.zzh.goodshare.core.action.ReprocessCommand
import com.zzh.goodshare.core.action.SetVaultCommand
import com.zzh.goodshare.core.action.UnlockEditCommand
import com.zzh.goodshare.core.action.UpdateItemCommand
import com.zzh.goodshare.core.model.InboxItem

/** 读写族工具（lib/mcp/tools.dart add_item/update_item/delete_item/set_vault/set_pin/
 *  reprocess_item/unlock_edit/batch_items/append_segment 逐字移植）。
 *  本层只做三件事，**不做任何业务判断**（防呆全在动作层）：
 *  ① 把大模型输出的 JSON 反序列化成 [com.zzh.goodshare.core.action.ItemCommand]（与 UI 组装的同一类对象）；
 *  ② 以 CommandActor.ai 调用动作层；
 *  ③ 把 CommandResult（含最新条目快照）序列化回 JSON，让大模型上下文与数据库对齐。 */
class WriteTools {

    @McpTool(name = "add_item")
    fun addItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val content = args["content"]
        if (content !is String || content.trim().isEmpty()) {
            throw McpRpcError(ERR_INVALID_PARAMS, "参数 content 不能为空")
        }
        val tags = (args["tags"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        val type = detectType(content.trim())
        val r = guarded {
            ctx.handler.execute(
                CollectCommand(
                    itemType = type,
                    sourceApp = "MCP (AI 写入)",
                    author = InboxItem.AUTHOR_AI, // AI 建条入口：标记作者为 AI（默认对 AI 可见且可编辑）
                    rawContent = content.trim(),
                    humanTitle = strArg(args["title"]),
                    tags = tags,
                ),
                actor = CommandActor.ai,
            )
        }
        // add_item 不参与合并模式（F6 决策），永远独立成条
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "update_item")
    fun updateItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        val patch = args["patch"]
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        if (patch !is Map<*, *>) throw McpRpcError(ERR_INVALID_PARAMS, "参数 patch 必须是对象")
        @Suppress("UNCHECKED_CAST")
        val p = patch as Map<String, Any?>
        val machineRaw = if (p["machine_json"] == null) {
            null
        } else {
            if (p["machine_json"] is String) p["machine_json"] as String else McpJson.encode(p["machine_json"])
        }
        val r = guarded {
            ctx.handler.execute(
                UpdateItemCommand(
                    id,
                    title = strArg(p["title"]),
                    tldr = strArg(p["tldr"]),
                    tags = (p["tags"] as? List<*>)?.filterIsInstance<String>(),
                    humanMd = strArg(p["human_md"]),
                    machineJson = machineRaw,
                    itemType = strArg(p["item_type"]),
                    expectedVersion = intArg(args["expected_version"]),
                ),
                actor = CommandActor.ai,
            )
        }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "delete_item")
    fun deleteItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val r = guarded { ctx.handler.execute(DeleteItemCommand(id), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "set_vault")
    fun setVault(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        val on = args["on"]
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        if (on !is Boolean) throw McpRpcError(ERR_INVALID_PARAMS, "参数 on 必须是布尔值")
        // 移出校验不在本层：已下沉到动作层（AI 换个入口也绕不过）
        val r = guarded { ctx.handler.execute(SetVaultCommand(id, on), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "set_pin")
    fun setPin(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        val on = args["on"]
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        if (on !is Boolean) throw McpRpcError(ERR_INVALID_PARAMS, "参数 on 必须是布尔值")
        val r = guarded { ctx.handler.execute(PinCommand(id, on), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "reprocess_item")
    fun reprocessItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val r = guarded { ctx.handler.execute(ReprocessCommand(id), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "unlock_edit")
    fun unlockEdit(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val r = guarded { ctx.handler.execute(UnlockEditCommand(id), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "batch_items")
    fun batchItems(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val raw = args["commands"]
        if (raw !is List<*> || raw.isEmpty()) {
            throw McpRpcError(ERR_INVALID_PARAMS, "参数 commands 必须是非空数组")
        }
        if (raw.size > 20) throw McpRpcError(ERR_INVALID_PARAMS, "一次最多 20 条命令")
        val cmds = guarded {
            raw.map { e ->
                if (e is Map<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    ItemCommandJson.fromJson(e as Map<String, Any?>)
                } else {
                    throw ActionException("命令必须是对象", code = ActionErrorCode.INVALID_REQUEST)
                }
            }
        }
        val results = guarded { ctx.handler.executeAll(cmds, actor = CommandActor.ai) }
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "ok" to true,
                    "count" to results.size,
                    "results" to results.map { it.toJson() },
                )
            )
        )
    }

    @McpTool(name = "append_segment")
    fun appendSegment(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        val text = strArg(args["text"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        if (text == null || text.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 text 不能为空")
        val r = guarded {
            ctx.handler.execute(
                AppendSegmentCommand(
                    id,
                    text,
                    sourceApp = strArg(args["source_app"]),
                    expectedVersion = intArg(args["expected_version"]),
                ),
                actor = CommandActor.ai,
            )
        }
        return listOf(textJson(r.toJson()))
    }
}
