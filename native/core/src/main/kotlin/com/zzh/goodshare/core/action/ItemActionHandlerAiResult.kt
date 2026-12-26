package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.markdown.AiNormalizeResult
import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.markdown.normalizeAiMarkdown
import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.K_CLIP_STATUS_DONE
import com.zzh.goodshare.core.model.encodeClipsJson
import com.zzh.goodshare.core.model.mergeClipResult
import com.zzh.goodshare.core.model.parseClipsJson
import com.zzh.goodshare.core.privacy.maskSensitiveText

/** AI 管线回写（apply_ai_result）——自 ItemActionHandler 巨石类原样迁出（P1-1 拆解第二刀），
 *  并按回写目标分派：模板产出 / 切片产出 / 块产物三支各成 file-private 策略函数，
 *  标准路径（human_md+tags+machine_json+…）为主干。行为零变化（:core:test 564 例安全网）。
 *  共享 helper（require/result/write/repo/decodeDocMeta/isMaskEnabled）internal 可见性仅 :core 内。 */

internal fun ItemActionHandler.applyAiResult(cmd: ApplyAiResultCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
    val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
    val r = cmd.result
    // 模板任务（ai-template.md §3 只追加硬约束）：`template_apply:<id>` 的回写**只写模板三列**
    //（打码 + 版本锚），human_md / is_processed / tags / machine_json / facets / translated_md
    // 零触碰——用户文本一个字不动。无产出（宿主带 note 收尾）时连模板列也不写。
    if (cmd.taskAction != null && cmd.taskAction.startsWith("${TaskActionCodec.TASK_TEMPLATE_APPLY}:")) {
        return applyTemplateOutput(item, cmd, seeVault, inTxn)
    }
    // 视频切片产出走独立通道：只合并进 clips_json（派生附属记录），不触碰条目级字段。
    if (r.clip != null) {
        return applyClipOutput(item, cmd, seeVault, inTxn)
    }
    // 块附件通道产出（block-artifact-workflow.md §2.5 回写分叉）：单事务 upsert 进
    // block_artifacts，条目级字段**零触碰**。空载荷 = 无产出，原因已在 r.note 直接透传；
    // 「重跑即重算」（2026-10-08 拍板）：无产出且声明清空清单时删该块对应 kind 旧产物。
    if (r.blockKey != null) {
        return applyBlockOutput(cmd, seeVault, inTxn)
    }
    // 防冲刷护城河（2026-09-30 拍板叮嘱②）：AI 产出的 human_md 若丢失原文的行内媒体块，
    // 说明模型删了用户资产——human_md 保留原文（其余字段照常应用），原因进 result.note。
    val lostMedia = RichTextNative.lostMediaUrls(item.humanMd ?: "", r.humanMd)
    val guarded = lostMedia.isNotEmpty()
    // AI 写入归一层（rich-text-gfm.md §2 层2）：全集外语法语义映射 + R1 note；guarded 时归一让位护城河。
    val normalized: AiNormalizeResult = if (guarded) AiNormalizeResult("", emptyList()) else normalizeAiMarkdown(r.humanMd)
    val incoming = if (guarded) (item.humanMd ?: "") else normalized.markdown
    // AI 回写不得把正文**静默打回**最初摄入的 raw_content（2026-10-04）：产出与 raw_content
    // 逐字符相同 = 本次没有新正文 → 保留条目现 human_md。
    val rawEcho = incoming == (item.rawContent ?: "")
    val keepHuman = (!item.humanMd.isNullOrEmpty()) && rawEcho
    // R2 隐私打码（D1 拍板 2026-10-09：通用出口——human_md 落库前必经；raw_content 保留明文）。
    val maskOn = isMaskEnabled?.invoke() ?: true
    val maskedIncoming = maskSensitiveText(incoming, enabled = maskOn)
    val masked = maskOn && maskedIncoming != incoming
    if (masked) {
        println("[Mask] AI 产出含敏感号已打码 (item=${cmd.id})")
    }
    val values = linkedMapOf<String, Any?>()
    if (!keepHuman) values["human_md"] = maskedIncoming
    values["is_processed"] = 1L
    if (r.machineJson != null) {
        val raw = DartJson.encode(r.machineJson)
        val err = validateMachineJson(raw)
        if (err != null) {
            throw ActionException("AI 产出 machine_json 校验不过：$err", code = ActionErrorCode.SCHEMA_INVALID)
        }
        // machine_json 与 human_md 同口径打码（v2-requirements §4）
        values["machine_json"] = if (maskOn) maskSensitiveText(raw) else raw
    }
    if (r.tags.isNotEmpty()) {
        // 领域校验归数据 owner：不合规即拒绝整批回写（此处抛错时 _write 尚未执行，条目零变更），
        // 原因经 ActionException → 任务 failed + last_note 对人与 AI 同时可见；严禁静默净化。
        val tagProblems = invalidAiTags(item.tags, r.tags)
        if (tagProblems.isNotEmpty()) {
            throw ActionException(
                "AI 产出标签形态不合规：${tagProblems.take(3).joinToString("；")}；" +
                    "标签应为不超过 $K_MAX_AI_TAG_LENGTH 字的短关键词，一次最多 " +
                    "$K_MAX_AI_TAGS_PER_RESULT 个。请重新提取或改由人工编辑标签",
                code = ActionErrorCode.SCHEMA_INVALID,
                hint = "重跑 extract_tags，或改用 update_item 手动维护标签",
            )
        }
        // 并集合并（2026-10-01 拍板）：AI 重新提取只增不删——标签的用户权威在人。
        val merged = item.tags.toMutableList()
        for (t in r.tags) {
            if (t !in merged) merged.add(t)
        }
        values["tags"] = DartJson.encode(merged)
    }
    if (r.itemType != null && r.itemType != item.itemType) {
        // 拍板 2026-10-09：重分类用户功能退役，此分支只剩管线回写；非管线主体到此即拒（防御）。
        if (actor != CommandActor.pipeline) {
            throw ActionException("item_type 改判仅限端侧管线回写", code = ActionErrorCode.FORBIDDEN)
        }
        values["item_type"] = r.itemType
    }
    if (r.facets != null) values["facets_json"] = DartJson.encode(r.facets)
    // 译文与原文并列存储：翻译层只追加译文，绝不覆盖 human_md
    if (r.translatedMd != null) {
        values["translated_md"] = r.translatedMd
        values["translate_lang"] = r.translateLang ?: ""
    }
    // 端侧 LLM 摘要与原文并列存储（2026-09-28 v8）：只追加，不覆盖 human_md；同样过打码层。
    // 版本锚（v22）：记下**本次写入后**正文（keepHuman 时条目现有正文不变）的指纹。
    if (r.summaryMd != null) {
        values["summary_md"] = maskSensitiveText(r.summaryMd!!, enabled = maskOn)
        val effectiveBody = if (keepHuman) (item.humanMd ?: "") else maskedIncoming
        values["summary_anchor"] = InboxItem.bodyMd5(effectiveBody)
    }
    // 内容生产模板产出（ai-template P2）：落 template_output（独立字段）；同样过打码 + 版本锚。
    // 此处仅兜底「非模板任务载荷里夹带 template_output」的误路由，走通用路径照常落列。
    if (r.templateOutput != null) {
        values["template_output"] = maskSensitiveText(r.templateOutput!!, enabled = maskOn)
        if (r.templateId != null) values["template_id"] = r.templateId
        val effectiveBody = if (keepHuman) (item.humanMd ?: "") else maskedIncoming
        values["template_output_anchor"] = InboxItem.bodyMd5(effectiveBody)
    }
    // 文档归一化元信息（2026-09-30）：覆盖率 / 降级 / 确认状态。AI 会话（ai-writeback-revert）：
    // **管线写回不再触发会话**（2026-10-05 拍板）——已存在的未关闭会话态原样保留，不覆盖。
    val aiApplied = !guarded && r.humanMd.isNotEmpty() && !keepHuman
    val mergedDocMeta = linkedMapOf<String, Any?>()
    if (item.docMetaJson != null) decodeDocMeta(item.docMetaJson)?.let { mergedDocMeta.putAll(it) }
    if (r.docMetaJson != null) decodeDocMeta(r.docMetaJson)?.let { mergedDocMeta.putAll(it) }
    if (item.aiSessionState != null) mergedDocMeta["ai_session_state"] = item.aiSessionState
    values["doc_meta_json"] = DartJson.encode(mergedDocMeta)
    // 本次 AI 产出的人类态快照（用于 ai_revisions 落库）。
    val revisionSnapshot = if (aiApplied) values["human_md"] as String? else null

    val doWrite = {
        write("apply_ai_result", cmd.id, values, expectedVersion = cmd.expectedVersion, inTxn = true)
        if (revisionSnapshot != null) {
            repo.insertAiRevision(cmd.id, revisionSnapshot, source = "ai_writeback", metaJson = r.docMetaJson, inTxn = true)
        }
    }

    if (inTxn) {
        doWrite()
    } else {
        repo.transaction { doWrite() }
    }
    return result("apply_ai_result", cmd.id, seeVault = seeVault, inTxn = inTxn,
        note = if (guarded) {
            "AI 产出丢失行内媒体块（${lostMedia.size} 个），已保留原文；其余字段照常回写"
        } else if (normalized.notes.isNotEmpty()) {
            "${normalized.notes.joinToString("；")}；已回写 AI 产出"
        } else {
            "已回写 AI 产出"
        })
}

/** 模板任务回写策略：只追加模板三列（template_output/anchor + template_id），条目其余字段零触碰。 */
private fun ItemActionHandler.applyTemplateOutput(
    item: InboxItem,
    cmd: ApplyAiResultCommand,
    seeVault: Boolean,
    inTxn: Boolean,
): CommandResult {
    val r = cmd.result
    val maskOn = isMaskEnabled?.invoke() ?: true
    val values = linkedMapOf<String, Any?>()
    val output = r.templateOutput?.trim() ?: ""
    if (output.isNotEmpty()) {
        values["template_output"] = maskSensitiveText(output, enabled = maskOn)
        if (r.templateId != null) values["template_id"] = r.templateId!!
        // 版本锚取「写入时」的 human_md 指纹（镜像 summary_anchor 口径）
        values["template_output_anchor"] = InboxItem.bodyMd5(item.humanMd)
    }
    if (values.isNotEmpty()) {
        write("apply_ai_result", cmd.id, values, expectedVersion = cmd.expectedVersion, inTxn = inTxn)
    }
    return result("apply_ai_result", cmd.id, seeVault = seeVault, inTxn = inTxn,
        note = r.note ?: (if (values.isNotEmpty()) "已回写模板产出（原文未改动）" else "模板任务完成但无产出"))
}

/** 切片回写策略：只合并进 clips_json 派生附属记录，条目级字段零触碰。 */
private fun ItemActionHandler.applyClipOutput(
    item: InboxItem,
    cmd: ApplyAiResultCommand,
    seeVault: Boolean,
    inTxn: Boolean,
): CommandResult {
    val r = cmd.result
    // 调用方已门控 r.clip != null（原 if 分支智能转换语义，拆出后显式断言）
    val clip = r.clip!!
    val merged = mergeClipResult(parseClipsJson(item.clipsJson), clip)
    write("apply_ai_result", cmd.id, linkedMapOf("clips_json" to encodeClipsJson(merged)),
        expectedVersion = cmd.expectedVersion, inTxn = inTxn)
    return result("apply_ai_result", cmd.id, seeVault = seeVault, inTxn = inTxn,
        note = "已回写切片产出（${if (clip.status == K_CLIP_STATUS_DONE) "完成" else clip.status}）")
}

/** 块产物回写策略：单事务 upsert 进 block_artifacts，条目级字段零触碰；
 *  空载荷 = 无产出（note 透传），声明清空清单时删该块对应 kind 旧产物（重跑即重算）。 */
private fun ItemActionHandler.applyBlockOutput(
    cmd: ApplyAiResultCommand,
    seeVault: Boolean,
    inTxn: Boolean,
): CommandResult {
    val r = cmd.result
    val arts = r.blockArtifacts
    if (!arts.isNullOrEmpty()) {
        repo.blockArtifacts.upsertAll(cmd.id, r.blockKey!!, arts, inTxn = inTxn)
    } else if (!r.blockResetKinds.isNullOrEmpty()) {
        repo.blockArtifacts.deleteKinds(cmd.id, r.blockKey!!, r.blockResetKinds!!, inTxn = inTxn)
    }
    return result("apply_ai_result", cmd.id, seeVault = seeVault, inTxn = inTxn,
        note = r.note ?: (if (arts.isNullOrEmpty()) "块任务完成但无产出" else "已写入块产物"))
}
