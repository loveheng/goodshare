package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.data.TaskActionCodec
// P1-1 拆解：Repository 工作区/模板方法迁为扩展（RepositoryWorkspaceTemplate.kt），跨包调用须显式 import
import com.zzh.goodshare.core.data.addToWorkspace
import com.zzh.goodshare.core.data.byIdTemplate
import com.zzh.goodshare.core.data.byIdWorkspace
import com.zzh.goodshare.core.data.createTemplate
import com.zzh.goodshare.core.data.createWorkspace
import com.zzh.goodshare.core.data.deleteTemplate
import com.zzh.goodshare.core.data.deleteWorkspace
import com.zzh.goodshare.core.data.listWorkspaceItems
import com.zzh.goodshare.core.data.removeFromWorkspace
import com.zzh.goodshare.core.data.renameWorkspace
import com.zzh.goodshare.core.data.updateTemplate

/** 工作区与内容生产模板命令——自 ItemActionHandler 巨石类原样迁出（P1-1 拆解第一刀）。
 *  internal 扩展函数形态：dispatch() 调用点零改动、行为零变化（:core:test 564 例安全网）。
 *  共享 helper（repo/require/result/requireAiReadable/queuedNote）由 private 放宽为
 *  internal，仅 :core 模块内可见；对外 API（execute/executeAll）不变。
 *
 *  工作区操作对象不是条目，无乐观锁语义；add/remove 对条目走 require 可见性校验——
 *  Vault 条目对 AI 不可见，工作区不得成为隐私隔离的后门（ui-design §4.11）。 */

internal fun ItemActionHandler.createWorkspace(cmd: CreateWorkspaceCommand): CommandResult {
    val name = cmd.name.trim()
    if (name.isEmpty()) {
        throw ActionException("工作区名称不能为空", code = ActionErrorCode.INVALID_REQUEST)
    }
    val ws = repo.createWorkspace(name)
    return CommandResult(op = "create_workspace", targetId = ws.id, note = "已创建工作区「${ws.name}」")
}

internal fun ItemActionHandler.renameWorkspace(cmd: RenameWorkspaceCommand): CommandResult {
    val name = cmd.name.trim()
    if (name.isEmpty()) {
        throw ActionException("工作区名称不能为空", code = ActionErrorCode.INVALID_REQUEST)
    }
    val existing = repo.byIdWorkspace(cmd.workspaceId)
        ?: throw ActionException(
            "工作区不存在：id=${cmd.workspaceId}",
            code = ActionErrorCode.NOT_FOUND,
            hint = "先执行 list_workspaces 确认 id",
        )
    repo.renameWorkspace(cmd.workspaceId, name)
    return CommandResult(op = "rename_workspace", targetId = cmd.workspaceId, note = "已重命名为「$name」")
}

/** 删除工作区（docs/design/workspace.md §3.2 拍板 B：非空守门下沉动作层，UI/MCP/AI 同口径）。
 *  计数与工作区列表同口径——排除 Vault 与已删，不泄露保险箱条目数。 */
internal fun ItemActionHandler.deleteWorkspace(cmd: DeleteWorkspaceCommand, actor: CommandActor): CommandResult {
    val existing = repo.byIdWorkspace(cmd.workspaceId)
        ?: throw ActionException(
            "工作区不存在：id=${cmd.workspaceId}",
            code = ActionErrorCode.NOT_FOUND,
            hint = "先执行 list_workspaces 确认 id",
        )
    val count = repo.listWorkspaceItems(cmd.workspaceId).size
    if (count > 0 && !cmd.ackNonEmpty) {
        throw ActionException(
            "工作区「${existing.name}」还有 $count 条内容，删除被拦下",
            code = ActionErrorCode.INVALID_REQUEST,
            hint = "删除工作区只解除归属，条目保留在「全部」；非空删除须人类在" +
                "手机端工作区卡长按弹层确认（明示条数），AI 端不可代删非空工作区",
        )
    }
    if (count > 0 && actor != CommandActor.ui) {
        throw ActionException(
            "非空工作区删除的确认仅人类 UI 可给",
            code = ActionErrorCode.FORBIDDEN,
            hint = "与用户确认后引导其在手机端删除，或先移空归属再来删除",
        )
    }
    repo.deleteWorkspace(cmd.workspaceId)
    return CommandResult(
        op = "delete_workspace",
        targetId = cmd.workspaceId,
        note = if (count > 0) "已删除工作区「${existing.name}」，$count 条内容保留在「全部」"
        else "已删除工作区「${existing.name}」",
    )
}

internal fun ItemActionHandler.addToWorkspace(cmd: AddToWorkspaceCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
    val ws = repo.byIdWorkspace(cmd.workspaceId, inTxn = inTxn)
        ?: throw ActionException(
            "工作区不存在：id=${cmd.workspaceId}",
            code = ActionErrorCode.NOT_FOUND,
            hint = "先执行 list_workspaces 确认 id",
        )
    require(cmd.itemId, seeVault = seeVault, inTxn = inTxn)
    repo.addToWorkspace(cmd.workspaceId, cmd.itemId, inTxn = inTxn)
    return result("add_to_workspace", cmd.itemId, seeVault = seeVault, inTxn = inTxn,
        note = "已加入工作区「${ws.name}」")
}

internal fun ItemActionHandler.removeFromWorkspace(cmd: RemoveFromWorkspaceCommand): CommandResult {
    val ws = repo.byIdWorkspace(cmd.workspaceId)
        ?: throw ActionException(
            "工作区不存在：id=${cmd.workspaceId}",
            code = ActionErrorCode.NOT_FOUND,
            hint = "先执行 list_workspaces 确认 id",
        )
    repo.removeFromWorkspace(cmd.workspaceId, cmd.itemId)
    return result("remove_from_workspace", cmd.itemId, seeVault = false, note = "已移出工作区「${ws.name}」")
}

/** 新建内容生产模板（AI 托管，人类无创建入口，ai-template）：校验 workspace 存在 +
 *  name/body_md 非空 → repo.createTemplate。管理权归 AI（R2 写出口同守）。 */
internal fun ItemActionHandler.createTemplate(cmd: CreateTemplateCommand): CommandResult {
    val name = cmd.name.trim()
    if (name.isEmpty()) {
        throw ActionException("模板名称不能为空", code = ActionErrorCode.INVALID_REQUEST)
    }
    if (cmd.bodyMd.trim().isEmpty()) {
        throw ActionException("模板内容 body_md 不能为空", code = ActionErrorCode.INVALID_REQUEST)
    }
    val ws = repo.byIdWorkspace(cmd.workspaceId)
        ?: throw ActionException(
            "工作区不存在：id=${cmd.workspaceId}",
            code = ActionErrorCode.NOT_FOUND,
            hint = "先执行 list_workspaces 确认 id",
        )
    val t = repo.createTemplate(
        workspaceId = cmd.workspaceId,
        name = name,
        description = cmd.description,
        bodyMd = cmd.bodyMd,
        origin = cmd.origin,
    )
    return CommandResult(op = "create_template", targetId = t.id, note = "已创建模板「${t.name}」")
}

/** 更新模板：存在性校验 + 乐观锁 CAS（repo.updateTemplate 冲突抛 IllegalStateException，
 *  转 version_conflict、与条目乐观锁同码，宿主/AI 可统一重试）。 */
internal fun ItemActionHandler.updateTemplate(cmd: UpdateTemplateCommand): CommandResult {
    val cur = repo.byIdTemplate(cmd.id)
        ?: throw ActionException(
            "模板不存在：id=${cmd.id}",
            code = ActionErrorCode.NOT_FOUND,
            hint = "先执行 list_template 确认 id",
        )
    try {
        repo.updateTemplate(
            cmd.id,
            name = cmd.name,
            description = cmd.description,
            bodyMd = cmd.bodyMd,
            expectedVersion = cmd.expectedVersion,
        )
    } catch (e: IllegalStateException) {
        throw ActionException(
            e.message ?: "模板版本冲突",
            code = ActionErrorCode.VERSION_CONFLICT,
            hint = "重新读取模板取最新 version，再带 expected_version 重试",
        )
    }
    val updated = repo.byIdTemplate(cmd.id)!!
    return CommandResult(
        op = "update_template",
        targetId = updated.id,
        note = "已更新模板「${updated.name}」（v${updated.version}）",
    )
}

/** 删除模板：存在性校验；**不影响已产出的 template_output**（松散关联、无 FK 级联）。 */
internal fun ItemActionHandler.deleteTemplate(cmd: DeleteTemplateCommand): CommandResult {
    val cur = repo.byIdTemplate(cmd.id)
        ?: throw ActionException(
            "模板不存在：id=${cmd.id}",
            code = ActionErrorCode.NOT_FOUND,
            hint = "先执行 list_template 确认 id",
        )
    repo.deleteTemplate(cmd.id)
    return CommandResult(
        op = "delete_template",
        targetId = cmd.id,
        note = "已删除模板「${cur.name}」（已产出的模板产出不受影响）",
    )
}

/** 内容生产模板（ai-template P2）：对存量条目应用某模板 → 入队 `template_apply:<templateId>`。
 *  校验条目与模板均存在 + 正文非空；入队即过 ai_visible 主体门禁；同条目同模板 active 任务在队即拒。 */
internal fun ItemActionHandler.templateApply(cmd: TemplateApplyCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
    val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
    requireAiReadable(item, actor)
    val tpl = repo.byIdTemplate(cmd.templateId)
    if (tpl == null) {
        throw ActionException(
            "模板不存在或已删除",
            code = ActionErrorCode.INVALID_REQUEST,
            hint = "刷新模板列表后重试",
        )
    }
    if (item.bodyText.trim().isEmpty()) {
        throw ActionException(
            "该条目没有可处理的正文",
            code = ActionErrorCode.INVALID_REQUEST,
            hint = "图片 / 音视频请先「识别文字」或「转写」出文本，再按模板处理",
        )
    }
    val action = "${TaskActionCodec.TASK_TEMPLATE_APPLY}:${cmd.templateId}"
    if (repo.hasActiveTaskAction(cmd.id, action)) {
        throw ActionException(
            "该条目已有一个进行中的同名模板任务",
            code = ActionErrorCode.INVALID_REQUEST,
            hint = "等当前任务完成后再重试，或在「AI 任务队列」查看进度",
        )
    }
    val jobId = repo.enqueueTask(cmd.id, action, inTxn = inTxn)
    onEnqueued?.invoke()
    return result("apply_template", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
        note = queuedNote("已按模板「${tpl.name}」提交处理"))
}
