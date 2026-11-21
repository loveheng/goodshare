package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.TodoMark

/** 命令协议基类（lib/action/commands.dart sealed ItemCommand 逐字移植）。
 *  新增命令必须在本文件登记并同步到动作层 switch；op=JSON 判别字段与 MCP 工具名解耦。 */
sealed class ItemCommand {
    /** 乐观锁断言：发起方「看到的」条目 version；非空动作层做 CAS，空=不校验渐进接入。 */
    abstract val expectedVersion: Long?

    /** 命令字：JSON 载荷判别字段。 */
    abstract val op: String

    /** 目标条目 id；创建类命令为 null。 */
    abstract val targetId: String?

    abstract fun toJson(): Map<String, Any?>
}

/** 编辑（= MCP update_item patch）：title/tldr/tags/human_md/machine_json/item_type 等。
 *  summaryMd/summaryAnchor=可选摘要回写通道（UI「忽略即时摘要」回滚），均 null=不动摘要。
 *  todoState=UI 专属字段（fromJson 不解析——AI 不许翻用户的勾选本）；null=不动，空表=清空。 */
class UpdateItemCommand(
    val id: String,
    val title: String? = null,
    val tldr: String? = null,
    val tags: List<String>? = null,
    val humanMd: String? = null,
    val machineJson: String? = null,
    val itemType: String? = null,
    val inspirationMd: String? = null,
    val todoState: List<TodoMark>? = null,
    val summaryMd: String? = null,
    val summaryAnchor: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    val isEmpty: Boolean
        get() = title == null && tldr == null && tags == null && humanMd == null && machineJson == null &&
            itemType == null && inspirationMd == null && todoState == null && summaryMd == null && summaryAnchor == null

    override val op: String = "update"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (title != null) put("title", title)
        if (tldr != null) put("tldr", tldr)
        if (tags != null) put("tags", tags)
        if (humanMd != null) put("human_md", humanMd)
        if (machineJson != null) put("machine_json", machineJson)
        if (itemType != null) put("item_type", itemType)
        if (inspirationMd != null) put("inspiration_md", inspirationMd)
        if (summaryMd != null) put("summary_md", summaryMd)
        if (summaryAnchor != null) put("summary_anchor", summaryAnchor)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 软删除（= MCP delete_item）：30 天内可恢复。 */
class DeleteItemCommand(val id: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "delete"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 移入/移出保险箱。移出（on=false）须 CommandActor.ui——AI 不得自行解除 Vault 隔离。 */
class SetVaultCommand(val id: String, val on: Boolean, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "set_vault"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("on", on)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 置顶/取消置顶（显示层能力，无隐私语义：UI 与 AI 均可双向）。 */
class PinCommand(val id: String, val on: Boolean, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "set_pin"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("on", on)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 重新处理：重置处理态并入队。 */
class ReprocessCommand(val id: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "reprocess"
override val targetId: String get() = id
override fun toJson(): Map<String, Any?> = buildMap {
    put("op", op); put("id", id)
    if (expectedVersion != null) put("expected_version", expectedVersion)
}
}

/** 手动 OCR（唯一真正跑 ML Kit 识别的入口）；blockKey 非空=行内图片块 OCR（块通道）。 */
class OcrCommand(val id: String, val blockKey: String? = null, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "ocr"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (blockKey != null) put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 手动图片分类；blockKey 非空=块分类（产出落 block_artifacts 不写 facets）。 */
class ClassifyCommand(val id: String, val blockKey: String? = null, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "classify"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (blockKey != null) put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 手动扫描条码/二维码；blockKey 非空=图片块条码。识别只标注不动作。 */
class ScanBarcodeCommand(val id: String, val blockKey: String? = null, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "scan_barcode"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (blockKey != null) put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 手动文本分析（笔记条目：语言识别+实体提取→facets）。 */
class AnalyzeTextCommand(val id: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "analyze_text"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 翻译（唯一真正跑翻译引擎的入口）；blockKey+sourceKind=块产物翻译。 */
class TranslateCommand(
    val id: String,
    val targetLang: String? = null,
    val blockKey: String? = null,
    val sourceKind: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "translate"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (targetLang != null) put("target_lang", targetLang)
        if (blockKey != null) put("block_key", blockKey)
        if (sourceKind != null) put("source_kind", sourceKind)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 端侧 LLM 摘要（唯一真正跑端侧摘要的入口）；blockKey=块产物摘要。 */
class SummarizeCommand(val id: String, val blockKey: String? = null, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "summarize"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (blockKey != null) put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 端侧 LLM 关键词提取：入队 llm_tags 产出并入既有标签体系。 */
class ExtractTagsCommand(val id: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "extract_tags"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 手动转写音频/视频（唯一真正跑 Sherpa 转写的入口）；mode/lang 编码进动作串任务级覆盖。 */
class TranscribeCommand(
    val id: String,
    val subtitleMode: String? = null,
    val targetLang: String? = null,
    val blockKey: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "transcribe"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (subtitleMode != null) put("subtitle_mode", subtitleMode)
        if (targetLang != null) put("target_lang", targetLang)
        if (blockKey != null) put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 行内视频块提取音轨（仅块级，fromJson 强制 blockKey）。 */
class ExtractAudioCommand(val id: String, val blockKey: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "extract_audio"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 解除合并项编辑锁（单向，不重锁）。 */
class UnlockEditCommand(val id: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "unlock_edit"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 恢复一条软删除条目。 */
class RestoreCommand(val id: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "restore"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 物理彻底删除（含附件不可恢复）。仅 CommandActor.ui。 */
class DeleteForeverCommand(val id: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "delete_forever"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 引用附件迁移 ref→owned（复制已在锁外完成，本命令只做持有态交换）。 */
class MigrateAttachCommand(val id: String, val ownedPath: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "migrate_attach"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("owned_path", ownedPath)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

// ───────────────────────────── 工作区（2026-09-30） ─────────────────────────────
// Human-AI 对称性铁律：工作区若 UI 能建，AI 也必须能建（试金石）；不是隐私边界。

/** 新建工作区（= UI「新建工作区」/ MCP create_workspace）。 */
class CreateWorkspaceCommand(val name: String) : ItemCommand() {
    override val expectedVersion: Long? = null
    override val op: String = "create_workspace"
    override val targetId: String? = null
    override fun toJson(): Map<String, Any?> = mapOf("op" to op, "name" to name)
}

class RenameWorkspaceCommand(val workspaceId: String, val name: String) : ItemCommand() {
    override val expectedVersion: Long? = null
    override val op: String = "rename_workspace"
    override val targetId: String? = null
    override fun toJson(): Map<String, Any?> = mapOf("op" to op, "workspace_id" to workspaceId, "name" to name)
}

/** 删除工作区：非空删除必须 ackNonEmpty=true（ack 只能由人类 UI 弹窗产生；非 ui actor 携 ack 被动作层拒绝）。 */
class DeleteWorkspaceCommand(val workspaceId: String, val ackNonEmpty: Boolean = false) : ItemCommand() {
    override val expectedVersion: Long? = null
    override val op: String = "delete_workspace"
    override val targetId: String? = null
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("workspace_id", workspaceId)
        if (ackNonEmpty) put("ack_non_empty", true)
    }
}

/** 把条目加入工作区（重复加入幂等）；Vault 条目对 AI 不可见——不得成为隐私后门。 */
class AddToWorkspaceCommand(val workspaceId: String, val itemId: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "add_to_workspace"
    override val targetId: String get() = itemId
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("workspace_id", workspaceId); put("id", itemId)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 把条目移出工作区（= MCP remove_from_workspace）。 */
class RemoveFromWorkspaceCommand(val workspaceId: String, val itemId: String) : ItemCommand() {
    override val expectedVersion: Long? = null
    override val op: String = "remove_from_workspace"
    override val targetId: String get() = itemId
    override fun toJson(): Map<String, Any?> = mapOf("op" to op, "workspace_id" to workspaceId, "id" to itemId)
}

/** 新建内容生产模板（= MCP create_template；AI 托管，人类无创建入口）。 */
class CreateTemplateCommand(
    val workspaceId: String,
    val name: String,
    val description: String? = null,
    val bodyMd: String,
    val origin: String = "ai",
) : ItemCommand() {
    override val expectedVersion: Long? = null
    override val op: String = "create_template"
    override val targetId: String? = null
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("workspace_id", workspaceId); put("name", name)
        if (description != null) put("description", description)
        put("body_md", bodyMd); put("origin", origin)
    }
}

/** 更新模板：expectedVersion 携带模板 version（handler 转交 repo CAS）。 */
class UpdateTemplateCommand(
    val id: String,
    val name: String? = null,
    val description: String? = null,
    val bodyMd: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "update_template"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id)
        if (name != null) put("name", name)
        if (description != null) put("description", description)
        if (bodyMd != null) put("body_md", bodyMd)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 删除模板：不影响已产出的 template_output（产出作归档内容永久保留）。 */
class DeleteTemplateCommand(val id: String) : ItemCommand() {
    override val expectedVersion: Long? = null
    override val op: String = "delete_template"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = mapOf("op" to op, "id" to id)
}

/** 消费模板（人类 ui 可触发；管理权归 AI）：入队 template_apply:<templateId>。 */
class TemplateApplyCommand(val id: String, val templateId: String, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "apply_template"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("template_id", templateId)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 收集入库一条并立即入队（分享摄入/手动添加/MCP add_item 同源）。merge 模式建合并链（默认锁定）。 */
class CollectCommand(
    val itemType: String,
    val sourceApp: String = "unknown",
    val author: String = InboxItem.AUTHOR_HUMAN,
    val rawContent: String? = null,
    val rawFilePath: String? = null,
    val humanTitle: String? = null,
    val tags: List<String>? = null,
    val collectMode: String = InboxItem.MODE_SCATTER,
    val attachState: String = InboxItem.ATTACH_OWNED,
    val aspectRatio: Double? = null,
    val mediaDurationMs: Long? = null,
) : ItemCommand() {
    val isMerge: Boolean get() = collectMode == InboxItem.MODE_MERGE
    override val expectedVersion: Long? = null
    override val op: String = "collect"
    override val targetId: String? = null
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("item_type", itemType); put("source_app", sourceApp); put("author", author)
        if (rawContent != null) put("content", rawContent)
        if (rawFilePath != null) put("file", rawFilePath)
        if (humanTitle != null) put("title", humanTitle)
        if (tags != null) put("tags", tags)
        put("collect_mode", collectMode); put("attach_state", attachState)
        if (aspectRatio != null) put("aspect_ratio", aspectRatio)
        if (mediaDurationMs != null) put("media_duration_ms", mediaDurationMs)
    }
}

/** AI 可见性开关（v20）：仅 UI 修改——不入 fromJson（外部不可构造，AI 翻权限属提权）。 */
class SetAiVisibleCommand(val id: String, val on: Boolean, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "set_ai_visible"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = mapOf("op" to op, "id" to id, "on" to on)
}

class SetAiEditableCommand(val id: String, val on: Boolean, override val expectedVersion: Long? = null) : ItemCommand() {
    override val op: String = "set_ai_editable"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = mapOf("op" to op, "id" to id, "on" to on)
}

/** 往合并链末尾追加一段：合并条目 edit_locked=1 仍允许追加（显式领域规则，链的持续生长）。 */
class AppendSegmentCommand(
    val id: String,
    val text: String,
    val sourceApp: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "append_segment"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("text", text)
        if (sourceApp != null) put("source_app", sourceApp)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 视频切片标记（只登记区间不触发处理——标记≠完成，处理由 ClipProcessCommand 显式触发）。 */
class ClipCommand(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val blockKey: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "clip"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("start_ms", startMs); put("end_ms", endMs)
        if (blockKey != null) put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** 视频切片处理：对区间执行勾选链路子集（E2 摘要自动带动转写前置）；区间必须已标记。 */
class ClipProcessCommand(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val steps: List<String> = emptyList(),
    val blockKey: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "clip_process"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("start_ms", startMs); put("end_ms", endMs); put("steps", steps)
        if (blockKey != null) put("block_key", blockKey)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}

/** AI 管线回写重构产出。**仅 CommandActor.pipeline**（特权入口；AI 开放即绕过 edit_locked）。
 *  taskAction=回写对应的队列任务动作串（模板任务走只追加分支）；由传输层注入不可伪造。 */
class ApplyAiResultCommand(
    val id: String,
    val result: ReconstructResult,
    val taskAction: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "apply_ai_result"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("human_md", result.humanMd)
        if (result.machineJson != null) put("machine_json", result.machineJson)
        if (result.tags.isNotEmpty()) put("tags", result.tags)
        if (result.itemType != null) put("item_type", result.itemType)
        if (result.facets != null) put("facets", result.facets)
        if (result.translatedMd != null) put("translated_md", result.translatedMd)
        if (result.translateLang != null) put("translate_lang", result.translateLang)
        if (result.summaryMd != null) put("summary_md", result.summaryMd)
        if (result.templateOutput != null) put("template_output", result.templateOutput)
        if (result.templateId != null) put("template_id", result.templateId)
        if (result.clip != null) put("clip", result.clip!!.toJson())
        if (taskAction != null) put("task_action", taskAction)
    }
}

/** AI 写回会话态变更（ai-writeback-revert §4/§5）：仅 ui——AI 不得自行声明会话关闭。
 *  restored/pending 要求基线非空；idle 统一基线置 null 并同轮落库当前文本（§8.3）。 */
class AiSessionCommand(
    val id: String,
    val phase: AiSessionPhase,
    val humanMd: String? = null,
    override val expectedVersion: Long? = null,
) : ItemCommand() {
    override val op: String = "ai_session"
    override val targetId: String get() = id
    override fun toJson(): Map<String, Any?> = buildMap {
        put("op", op); put("id", id); put("phase", phase.name)
        if (humanMd != null) put("human_md", humanMd)
        if (expectedVersion != null) put("expected_version", expectedVersion)
    }
}
