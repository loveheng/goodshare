package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.data.listTemplates
import com.zzh.goodshare.core.data.listWorkspaces
import com.zzh.goodshare.core.action.AddToWorkspaceCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.CreateTemplateCommand
import com.zzh.goodshare.core.action.CreateWorkspaceCommand
import com.zzh.goodshare.core.action.DeleteTemplateCommand
import com.zzh.goodshare.core.action.DeleteWorkspaceCommand
import com.zzh.goodshare.core.action.RemoveFromWorkspaceCommand
import com.zzh.goodshare.core.action.RenameWorkspaceCommand
import com.zzh.goodshare.core.action.UpdateTemplateCommand

/** 工作区与模板族工具（lib/mcp/tools.dart 工作区 CRUD + 模板 CRUD 逐字移植；
 *  ai-template：AI 托管——人类端只读预览，管理权归 AI）。 */
class WorkspaceTools {

    // ── 工作区 ──

    @McpTool(name = "list_workspaces")
    fun listWorkspaces(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val ws = ctx.repo.listWorkspaces()
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "count" to ws.size,
                    "workspaces" to ws.map { w ->
                        linkedMapOf<String, Any?>("id" to w.id, "name" to w.name, "createdAt" to isoOf(w.createdAt))
                    },
                )
            )
        )
    }

    @McpTool(name = "create_workspace")
    fun createWorkspace(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val name = strArg(args["name"])
        if (name == null || name.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 name 不能为空")
        val r = guarded { ctx.handler.execute(CreateWorkspaceCommand(name.trim()), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "rename_workspace")
    fun renameWorkspace(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val wsId = strArg(args["workspace_id"])
        if (wsId == null || wsId.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 workspace_id 不能为空")
        val name = strArg(args["name"])
        if (name == null || name.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 name 不能为空")
        val r = guarded { ctx.handler.execute(RenameWorkspaceCommand(wsId, name.trim()), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "delete_workspace")
    fun deleteWorkspace(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val wsId = strArg(args["workspace_id"])
        if (wsId == null || wsId.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 workspace_id 不能为空")
        val r = guarded { ctx.handler.execute(DeleteWorkspaceCommand(wsId), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "add_to_workspace")
    fun addToWorkspace(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val wsId = strArg(args["workspace_id"])
        if (wsId == null || wsId.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 workspace_id 不能为空")
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id（条目 uuid）不能为空")
        val r = guarded {
            ctx.handler.execute(
                AddToWorkspaceCommand(wsId, id, expectedVersion = intArg(args["expected_version"])),
                actor = CommandActor.ai,
            )
        }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "remove_from_workspace")
    fun removeFromWorkspace(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val wsId = strArg(args["workspace_id"])
        if (wsId == null || wsId.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 workspace_id 不能为空")
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id（条目 uuid）不能为空")
        val r = guarded { ctx.handler.execute(RemoveFromWorkspaceCommand(wsId, id), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    // ── 模板（AI 托管） ──

    @McpTool(name = "list_template")
    fun listTemplate(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val wsId = strArg(args["workspace_id"])
        val ts = ctx.repo.listTemplates(workspaceId = wsId?.trim())
        return listOf(
            textJson(
                linkedMapOf<String, Any?>(
                    "count" to ts.size,
                    "templates" to ts.map { t ->
                        linkedMapOf<String, Any?>().apply {
                            put("id", t.id)
                            put("workspace_id", t.workspaceId)
                            put("name", t.name)
                            if (t.description != null) put("description", t.description)
                            put("origin", t.origin)
                            put("version", t.version)
                            put("updated_at", isoOf(t.updatedAt))
                        }
                    },
                )
            )
        )
    }

    @McpTool(name = "create_template")
    fun createTemplate(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val wsId = strArg(args["workspace_id"])
        val name = strArg(args["name"])
        val bodyMd = strArg(args["body_md"])
        if (wsId == null || wsId.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 workspace_id 不能为空")
        if (name == null || name.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 name 不能为空")
        if (bodyMd == null || bodyMd.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 body_md 不能为空")
        val r = guarded {
            ctx.handler.execute(
                CreateTemplateCommand(
                    wsId.trim(),
                    name.trim(),
                    description = strArg(args["description"]),
                    bodyMd = bodyMd,
                    origin = strArg(args["origin"]) ?: "ai",
                ),
                actor = CommandActor.ai,
            )
        }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "update_template")
    fun updateTemplate(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val r = guarded {
            ctx.handler.execute(
                UpdateTemplateCommand(
                    id.trim(),
                    name = strArg(args["name"]),
                    description = strArg(args["description"]),
                    bodyMd = strArg(args["body_md"]),
                    expectedVersion = intArg(args["expected_version"]),
                ),
                actor = CommandActor.ai,
            )
        }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "delete_template")
    fun deleteTemplate(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val r = guarded { ctx.handler.execute(DeleteTemplateCommand(id.trim()), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }
}
