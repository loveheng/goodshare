package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.model.ClipSegment
import com.zzh.goodshare.core.model.InboxItem

/** JSON → 命令（lib/action/commands.dart ItemCommand.fromJson 逐字移植）。
 *  AI 侧唯一入口：大模型输出什么就反序列成什么，不做「只有 UI 才懂」的隐转换。 */
object ItemCommandJson {

    /** 所有合法命令字（错误提示与文档同步用）。仅列 AI 可经 fromJson 构造的 op——
     *  set_ai_visible/set_ai_editable 是 UI 专属（fromJson 无 case，AI 翻自己的权限开关属提权）。 */
    val supportedOps = listOf(
        "update", "delete", "set_vault", "set_pin", "reprocess", "transcribe", "summarize",
        "clip", "clip_process", "extract_tags", "ocr", "translate", "unlock_edit", "restore",
        "delete_forever", "collect", "append_segment", "apply_ai_result", "classify",
        "scan_barcode", "analyze_text", "extract_audio", "create_workspace", "rename_workspace",
        "delete_workspace", "add_to_workspace", "remove_from_workspace", "migrate_attach",
        "create_template", "update_template", "delete_template", "apply_template",
    )

    fun fromJson(json: Map<String, Any?>): ItemCommand {
        val op = json["op"]
        if (op !is String || op.isEmpty()) {
            throw ActionException(
                "命令缺少 op 字段",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "可选 op：${supportedOps.joinToString(", ")}",
            )
        }
        // 工作区类命令的操作对象不是条目（无条目 id）——先于「强制 id」校验处理
        when (op) {
            "create_workspace" -> return CreateWorkspaceCommand(reqField(json, "name", op))
            "rename_workspace" -> return RenameWorkspaceCommand(
                reqField(json, "workspace_id", op), reqField(json, "name", op),
            )
            "delete_workspace" -> return DeleteWorkspaceCommand(
                reqField(json, "workspace_id", op), ackNonEmpty = json["ack_non_empty"] == true,
            )
            "create_template" -> return CreateTemplateCommand(
                reqField(json, "workspace_id", op), reqField(json, "name", op),
                description = str(json["description"]), bodyMd = reqField(json, "body_md", op),
                origin = str(json["origin"]) ?: "ai",
            )
            "update_template" -> return UpdateTemplateCommand(
                reqField(json, "id", op),
                name = str(json["name"]), description = str(json["description"]),
                bodyMd = str(json["body_md"]), expectedVersion = intOf(json["expected_version"]),
            )
            "delete_template" -> return DeleteTemplateCommand(reqField(json, "id", op))
            "apply_template" -> return TemplateApplyCommand(
                reqField(json, "id", op), reqField(json, "template_id", op),
                expectedVersion = intOf(json["expected_version"]),
            )
        }
        val id = reqId(json, op)
        val ev = intOf(json["expected_version"])
        return when (op) {
            "update" -> UpdateItemCommand(
                id = id,
                title = str(json["title"]), tldr = str(json["tldr"]),
                tags = strList(json["tags"]), humanMd = str(json["human_md"]),
                machineJson = jsonField(json["machine_json"]), itemType = str(json["item_type"]),
                summaryMd = str(json["summary_md"]), summaryAnchor = str(json["summary_anchor"]),
                expectedVersion = ev,
            )
            "delete" -> DeleteItemCommand(id, expectedVersion = ev)
            "set_vault" -> {
                val on = boolOf(json["on"]) ?: throw ActionException(
                    "set_vault 需要布尔字段 on", code = ActionErrorCode.INVALID_REQUEST,
                )
                SetVaultCommand(id, on, expectedVersion = ev)
            }
            "set_pin" -> {
                val on = boolOf(json["on"]) ?: throw ActionException(
                    "set_pin 需要布尔字段 on", code = ActionErrorCode.INVALID_REQUEST,
                )
                PinCommand(id, on, expectedVersion = ev)
            }
            "reprocess" -> ReprocessCommand(id, expectedVersion = ev)
            "transcribe" -> TranscribeCommand(
                id, subtitleMode = str(json["subtitle_mode"]), targetLang = str(json["target_lang"]),
                blockKey = str(json["block_key"]), expectedVersion = ev,
            )
            "summarize" -> SummarizeCommand(id, blockKey = str(json["block_key"]), expectedVersion = ev)
            "extract_audio" -> {
                val bk = str(json["block_key"])
                if (bk.isNullOrEmpty()) throw ActionException(
                    "extract_audio 需要 block_key 字段（行内视频块的 local:// 路径）",
                    code = ActionErrorCode.INVALID_REQUEST,
                )
                ExtractAudioCommand(id, blockKey = bk, expectedVersion = ev)
            }
            "clip" -> ClipCommand(
                id, startMs = intOf(json["start_ms"]) ?: -1L, endMs = intOf(json["end_ms"]) ?: -1L,
                blockKey = str(json["block_key"]), expectedVersion = ev,
            )
            "clip_process" -> ClipProcessCommand(
                id, startMs = intOf(json["start_ms"]) ?: -1L, endMs = intOf(json["end_ms"]) ?: -1L,
                steps = strList(json["steps"]) ?: emptyList(),
                blockKey = str(json["block_key"]), expectedVersion = ev,
            )
            "extract_tags" -> ExtractTagsCommand(id, expectedVersion = ev)
            "ocr" -> OcrCommand(id, blockKey = str(json["block_key"]), expectedVersion = ev)
            "translate" -> TranslateCommand(
                id, targetLang = str(json["target_lang"]) ?: str(json["lang"]),
                blockKey = str(json["block_key"]), sourceKind = str(json["source_kind"]),
                expectedVersion = ev,
            )
            "unlock_edit" -> UnlockEditCommand(id, expectedVersion = ev)
            "restore" -> RestoreCommand(id, expectedVersion = ev)
            "delete_forever" -> DeleteForeverCommand(id, expectedVersion = ev)
            "migrate_attach" -> MigrateAttachCommand(
                id = str(json["id"]) ?: "", ownedPath = str(json["owned_path"]) ?: "",
                expectedVersion = ev,
            )
            "collect" -> CollectCommand(
                itemType = str(json["item_type"]) ?: InboxItem.TYPE_NOTE,
                sourceApp = str(json["source_app"]) ?: "unknown",
                author = str(json["author"]) ?: InboxItem.AUTHOR_HUMAN,
                rawContent = str(json["content"]) ?: str(json["raw_content"]),
                rawFilePath = str(json["file"]) ?: str(json["raw_file_path"]),
                humanTitle = str(json["title"]),
                tags = strList(json["tags"]),
                collectMode = str(json["collect_mode"]) ?: InboxItem.MODE_SCATTER,
            )
            "append_segment" -> {
                val text = str(json["text"]) ?: str(json["content"])
                if (text.isNullOrEmpty() || text.trim().isEmpty()) throw ActionException(
                    "append_segment 需要非空 text 字段", code = ActionErrorCode.INVALID_REQUEST,
                )
                AppendSegmentCommand(id, text, sourceApp = str(json["source_app"]), expectedVersion = ev)
            }
            "apply_ai_result" -> ApplyAiResultCommand(
                id,
                ReconstructResult(
                    humanMd = str(json["human_md"]) ?: "",
                    machineJson = (json["machine_json"] as? Map<*, *>)
                        ?.entries?.associate { it.key.toString() to it.value },
                    tags = strList(json["tags"]) ?: emptyList(),
                    itemType = str(json["item_type"]),
                    facets = facetsOf(json["facets"]),
                    translatedMd = str(json["translated_md"]),
                    translateLang = str(json["translate_lang"]),
                    summaryMd = str(json["summary_md"]),
                    templateOutput = str(json["template_output"]),
                    templateId = str(json["template_id"]),
                    clip = clipSeg(json["clip"]),
                ),
                taskAction = str(json["task_action"]),
            )
            "classify" -> ClassifyCommand(id, blockKey = str(json["block_key"]), expectedVersion = ev)
            "scan_barcode" -> ScanBarcodeCommand(id, blockKey = str(json["block_key"]), expectedVersion = ev)
            "analyze_text" -> AnalyzeTextCommand(id, expectedVersion = ev)
            "add_to_workspace" -> AddToWorkspaceCommand(reqField(json, "workspace_id", op), id, expectedVersion = ev)
            "remove_from_workspace" -> RemoveFromWorkspaceCommand(reqField(json, "workspace_id", op), id)
            else -> throw ActionException(
                "未知命令：$op",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "可选 op：${supportedOps.joinToString(", ")}",
            )
        }
    }

    // ── 解析小工具（宽容读取 + 明确报错，不做静默兜底） ──

    private fun str(v: Any?): String? = v as? String

    /** 必填字符串字段（工作区类命令用；明确报错）。 */
    private fun reqField(json: Map<String, Any?>, field: String, op: String): String {
        val v = str(json[field])
        if (v == null || v.trim().isEmpty()) {
            throw ActionException("命令 $op 缺少 $field 字段", code = ActionErrorCode.INVALID_REQUEST)
        }
        return v.trim()
    }

    private fun reqId(json: Map<String, Any?>, op: String): String {
        val id = str(json["id"])
        if (id == null || id.trim().isEmpty()) {
            throw ActionException("命令 $op 缺少 id 字段", code = ActionErrorCode.INVALID_REQUEST)
        }
        return id
    }

    /** apply_ai_result 载荷 clip 段（非法即报错不静默——Dart FormatException→ActionException）。 */
    private fun clipSeg(v: Any?): ClipSegment? {
        if (v == null) return null
        if (v !is Map<*, *>) throw ActionException("clip 字段非法（需对象）", code = ActionErrorCode.INVALID_REQUEST)
        return try {
            ClipSegment.fromJson(v.entries.associate { it.key.toString() to it.value })
        } catch (e: IllegalArgumentException) {
            throw ActionException("clip 字段非法：${e.message}", code = ActionErrorCode.INVALID_REQUEST)
        }
    }

    /** bool 宽容读取："true"/"false" 字串也认（AI 输出形状不总规矩）。 */
    private fun boolOf(v: Any?): Boolean? = when (v) {
        is Boolean -> v
        is String -> when (v) {
            "true" -> true
            "false" -> false
            else -> null
        }
        else -> null
    }

    private fun strList(v: Any?): List<String>? =
        (v as? List<*>)?.filterIsInstance<String>()

    private fun intOf(v: Any?): Long? = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }

    /** machine_json 字段：对象→编码原文字符串；已是字符串→原样；其余 schema_invalid。 */
    private fun jsonField(v: Any?): String? = when (v) {
        null -> null
        is String -> v
        is Map<*, *> -> com.zzh.goodshare.core.model.DartJson.encode(
            v.entries.associate { it.key.toString() to it.value }
        )
        else -> throw ActionException(
            "machine_json 必须是对象或 JSON 字符串", code = ActionErrorCode.SCHEMA_INVALID,
        )
    }

    private fun facetsOf(v: Any?): Map<String, List<String>>? {
        if (v !is Map<*, *>) return null
        val out = linkedMapOf<String, List<String>>()
        for (e in v.entries) {
            if (e.value is List<*>) {
                out[e.key.toString()] = (e.value as List<*>).filterIsInstance<String>()
            }
        }
        return out
    }
}
