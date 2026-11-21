package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.ai.K_TARGET_LANGUAGES
import com.zzh.goodshare.core.ai.isSupportedTarget
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.markdown.AiNormalizeResult
import com.zzh.goodshare.core.markdown.BlockMedia
import com.zzh.goodshare.core.markdown.MediaSuffix
import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.markdown.normalizeAiMarkdown
import com.zzh.goodshare.core.model.AppendixEntry
import com.zzh.goodshare.core.model.ClipSegment
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.K_CLIP_STATUS_DONE
import com.zzh.goodshare.core.model.K_CLIP_STATUS_PROCESSING
import com.zzh.goodshare.core.model.encodeClipsJson
import com.zzh.goodshare.core.model.isValidClipInterval
import com.zzh.goodshare.core.model.mergeClipResult
import com.zzh.goodshare.core.model.normalizeClipSteps
import com.zzh.goodshare.core.model.parseClipsJson
import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.privacy.maskSensitiveText
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** UI / MCP / AI 管线共用的**唯一写入口**（Human-AI 对称架构的核心；lib/action/item_action_handler.dart 同步化直译）。
 *
 *  三条硬性质：
 *  1. **单一入参形态**：只接收 [ItemCommand]。UI 组装对象、MCP 反序列化 JSON、AI 管线构造产出
 *     命令——核心逻辑不感知来源（无头化）。
 *  2. **防呆全下沉**：可见性、编辑锁、重分类白名单、machine_json Schema、主体越权，全部在本类
 *     内部拦截。UI 把按钮置灰只是「快路径」而非安全边界——AI 是瞎子，看不到按钮灰没灰。
 *  3. **写后回状态**：每条命令都回 [CommandResult]，携带落库后的最新条目快照，让大模型的短期
 *     记忆与数据库真实状态对齐。
 *
 *  主体 × 命令 权限矩阵（越权在此拦截，绝不下放到传输层）：
 *  - update / delete / reprocess / unlock_edit / collect / append_segment / restore /
 *    set_vault(on) / set_pin：ui ✓ ai ✓
 *  - set_vault(off) 移出保险箱：仅 ui（UI 无门禁）
 *  - delete_forever 彻底删除：仅 ui（不可逆）
 *  - apply_ai_result 管线回写：仅 pipeline（独享重分类特权）
 *
 *  并发口径（T1.7 平台移位，devlog 留痕）：Dart `synchronized` FIFO 写锁压「读→校验→写」为串行
 *  （TOCTOU 防线）；Kotlin 核心为同步阻塞 API，本类以公平 [ReentrantLock] 保形 FIFO 语义——
 *  execute（非事务内）与 executeAll 共用一把锁，批内事务由 [Repository.transaction] 保证原子性。
 *
 *  约束来源：编辑锁（设计 §4.9）、重分类白名单（F7 决策）、machine_json Schema（D4 决策）、
 *  Vault 物理隔离（PRD §7 隐私硬约束）。
 */
class ItemActionHandler(
    private val repo: Repository,
    /** 合并链追加窗口（设计 §4.9 / F6：同源连续收集在窗口内并链）；TextCollector 选链窗口同源取本值。 */
    val mergeWindowMs: Long = DEFAULT_MERGE_WINDOW_MS,
    /** R2 隐私打码开关（D1 拍板 2026-10-09：AI 产出通用出口打码；null = 恒开启）。 */
    val isMaskEnabled: (() -> Boolean)? = null,
    /** 任务入队后回调（如触发 AI 队列立即处理）；UI 主动 reprocess 时用于绕过门控。 */
    val onEnqueued: (() -> Unit)? = null,
) {

    /** 写路径串行化锁：把「读 → 校验 → 写」压成 FIFO，消除并发交错导致的基于过期快照校验 +
     *  后写覆盖先写（TOCTOU）。已在批量事务中时由 executeAll 统一持锁。 */
    private val writeLock = ReentrantLock(true)

    /** 执行单条命令——UI 与 AI 唯一的落库路径。
     *  [actor] 由传输层注入（不可由命令载荷伪造）；[vaultContext] 为 UI 保险箱页口径；
     *  [inTxn] = true 表示处于 [executeAll] 的批量事务中。 */
    fun execute(
        cmd: ItemCommand,
        actor: CommandActor = CommandActor.ui,
        vaultContext: Boolean = false,
        inTxn: Boolean = false,
    ): CommandResult {
        gate(cmd, actor)
        val seeVault = canSeeVault(actor, vaultContext)
        return if (inTxn) dispatch(cmd, actor, seeVault, inTxn)
        else writeLock.withLock { dispatch(cmd, actor, seeVault, false) }
    }

    private fun dispatch(cmd: ItemCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult =
        when (cmd) {
            is UpdateItemCommand -> update(cmd, actor, seeVault, inTxn)
            is DeleteItemCommand -> delete(cmd, seeVault, inTxn)
            is SetVaultCommand -> setVault(cmd, actor, seeVault, inTxn)
            is PinCommand -> setPin(cmd, seeVault, inTxn)
            is ReprocessCommand -> reprocess(cmd, seeVault, inTxn)
            is AiSessionCommand -> aiSession(cmd, seeVault, inTxn)
            is TranscribeCommand -> transcribe(cmd, actor, seeVault, inTxn)
            is SummarizeCommand -> summarize(cmd, actor, seeVault, inTxn)
            is ExtractTagsCommand -> extractTags(cmd, actor, seeVault, inTxn)
            is OcrCommand -> ocr(cmd, actor, seeVault, inTxn)
            is ClassifyCommand -> classify(cmd, seeVault, inTxn)
            is ScanBarcodeCommand -> scanBarcode(cmd, seeVault, inTxn)
            is AnalyzeTextCommand -> analyzeText(cmd, seeVault, inTxn)
            is ClipCommand -> clip(cmd, seeVault, inTxn)
            is ClipProcessCommand -> clipProcess(cmd, actor, seeVault, inTxn)
            is TranslateCommand -> translate(cmd, actor, seeVault, inTxn)
            is ExtractAudioCommand -> extractAudio(cmd, actor, seeVault, inTxn)
            is UnlockEditCommand -> unlockEdit(cmd, seeVault, inTxn)
            is RestoreCommand -> restore(cmd, seeVault, inTxn)
            is DeleteForeverCommand -> deleteForever(cmd, inTxn)
            is SetAiVisibleCommand -> setAiVisible(cmd, actor, seeVault, inTxn)
            is SetAiEditableCommand -> setAiEditable(cmd, actor, seeVault, inTxn)
            is CollectCommand -> collect(cmd, inTxn)
            is AppendSegmentCommand -> append(cmd, actor, seeVault, inTxn)
            is ApplyAiResultCommand -> applyAiResult(cmd, actor, seeVault, inTxn)
            is CreateWorkspaceCommand -> createWorkspace(cmd)
            is RenameWorkspaceCommand -> renameWorkspace(cmd)
            is DeleteWorkspaceCommand -> deleteWorkspace(cmd, actor)
            is AddToWorkspaceCommand -> addToWorkspace(cmd, seeVault, inTxn)
            is RemoveFromWorkspaceCommand -> removeFromWorkspace(cmd)
            is MigrateAttachCommand -> migrateAttach(cmd, inTxn)
            is CreateTemplateCommand -> createTemplate(cmd)
            is UpdateTemplateCommand -> updateTemplate(cmd)
            is DeleteTemplateCommand -> deleteTemplate(cmd)
            is TemplateApplyCommand -> templateApply(cmd, actor, seeVault, inTxn)
        }

    /** 原子批量执行：一条命令失败则整批回滚，杜绝「字改了但标签没打上」的脏数据。
     *  服务于两种复合场景：AI 在一个 JSON 里同时发「解锁 + 改字 + 打标签」；UI 复杂表单一次提交
     *  多字段改动。两者走同一个接口，语义完全一致。 */
    fun executeAll(
        cmds: List<ItemCommand>,
        actor: CommandActor = CommandActor.ui,
        vaultContext: Boolean = false,
    ): List<CommandResult> {
        if (cmds.isEmpty()) {
            throw ActionException("批量命令为空", code = ActionErrorCode.INVALID_REQUEST)
        }
        if (cmds.size == 1) {
            return listOf(execute(cmds[0], actor = actor, vaultContext = vaultContext))
        }
        // 附件删除是文件系统副作用，不随事务回滚——禁止混入批量事务
        for (c in cmds) {
            if (c is DeleteForeverCommand) {
                throw ActionException(
                    "批量事务不支持 delete_forever（附件删除不可回滚）",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "彻底删除请单独执行",
                )
            }
        }
        // 事务 + 串行锁双重保障：事务保证原子性，锁保证不与其它客户端的写交错
        return writeLock.withLock {
            repo.transaction {
                cmds.map { execute(it, actor = actor, vaultContext = vaultContext, inTxn = true) }
            }
        }
    }

    // ---- 各命令实现（校验即在此，UI/AI 都绕不过） ----

    private fun update(
        cmd: UpdateItemCommand,
        actor: CommandActor,
        seeVault: Boolean,
        inTxn: Boolean,
    ): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        requireAiEditable(item, actor)
        if (item.editLocked) {
            throw ActionException(
                "合并条目已锁定，请先「解除编辑」",
                code = ActionErrorCode.EDIT_LOCKED,
                hint = "先执行 unlock_edit(id=${cmd.id}) 再重试 update",
            )
        }
        val values = linkedMapOf<String, Any?>()
        if (cmd.title != null) values["human_title"] = cmd.title
        if (cmd.tldr != null) values["human_tldr"] = cmd.tldr
        if (cmd.tags != null) values["tags"] = DartJson.encode(cmd.tags)
        if (cmd.humanMd != null) values["human_md"] = cmd.humanMd
        if (cmd.inspirationMd != null) values["inspiration_md"] = cmd.inspirationMd
        // 待办勾选（UI 专属字段，fromJson 不解析——AI 不许翻用户的勾选本）：
        // null = 不动；空表 = 清空。写侧不做 GC（孤儿丢弃由 UI 组装全量时完成，动作层只认快照）。
        if (cmd.todoState != null) {
            values["todo_state_json"] = if (cmd.todoState!!.isEmpty()) null
            else DartJson.encode(cmd.todoState.map { it.toJson() })
        }
        if (cmd.machineJson != null) {
            val err = validateMachineJson(cmd.machineJson)
            if (err != null) throw ActionException(err, code = ActionErrorCode.SCHEMA_INVALID)
            values["machine_json"] = cmd.machineJson
        }
        // 摘要回写（UI「忽略即时摘要」回滚，todos T2）：与 apply_ai_result 同口径套打码 + 重算版本锚
        if (cmd.summaryMd != null) {
            val maskOn = isMaskEnabled?.invoke() ?: true
            values["summary_md"] = maskSensitiveText(cmd.summaryMd!!, enabled = maskOn)
            values["summary_anchor"] = InboxItem.bodyMd5(item.humanMd ?: "")
        }
        if (cmd.itemType != null && cmd.itemType != item.itemType) {
            // 重分类用户入口已退役（2026-10-09 拍板），仅管线回写保留 itemType 改判；
            // UI/MCP 主体改判一律拒绝。
            if (actor != CommandActor.pipeline) {
                throw ActionException(
                    "item_type 改判仅限端侧管线回写（重分类用户入口已退役）",
                    code = ActionErrorCode.FORBIDDEN,
                    hint = "类型由摄入源事实决定 + AI 管线自动纠偏，不再提供人工/MCP 改判",
                )
            }
            values["item_type"] = cmd.itemType
        }
        if (values.isEmpty()) throw ActionException("没有可更新的字段", code = ActionErrorCode.INVALID_REQUEST)
        write("update", cmd.id, values, expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        // 编辑侧孤儿 GC（block-artifact-workflow.md §2.2 纪律 5/7）：human_md 变更时 diff 前后
        // 媒体行集合，被移除的块静默清产物（表行 + file_path 物理文件）。按路径寻址（纪律 6）。
        if (cmd.humanMd != null && cmd.humanMd != (item.humanMd ?: "")) {
            for (removed in RichTextNative.lostMediaUrls(item.humanMd ?: "", cmd.humanMd!!)) {
                repo.blockArtifacts.deleteBlock(cmd.id, removed, inTxn = inTxn)
            }
        }
        return result("update", cmd.id, seeVault = seeVault, inTxn = inTxn, note = "已更新")
    }

    /** AI 编辑门禁（v20，ai-visibility）：外部 MCP AI（actor=ai）改写「人类编写」的笔记，
     *  必须该笔记已开启「允许 AI 编辑」（ai_editable）。未授权直接拒绝（静态人类同意模型）。 */
    private fun requireAiEditable(item: InboxItem, actor: CommandActor) {
        if (actor == CommandActor.ai && item.author == InboxItem.AUTHOR_HUMAN && !item.aiEditable) {
            throw ActionException(
                "该笔记未授权 AI 编辑：人类笔记默认对 AI 只读，请在手机端开启「允许 AI 编辑」",
                code = ActionErrorCode.FORBIDDEN,
                hint = "在笔记详情开启「允许 AI 编辑」后，AI 方可修改此人类笔记",
            )
        }
    }

    /** 切换「对 AI 可见」（v20，ai-visibility）。仅 UI 可改：AI 既读不到 ai_visible=0 的条目，
     *  也不得翻转此开关。人类笔记默认不可见，开启后 AI（MCP）方可读取。 */
    private fun setAiVisible(cmd: SetAiVisibleCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        if (actor != CommandActor.ui) {
            throw ActionException(
                "「对 AI 可见」开关仅可在手机端修改",
                code = ActionErrorCode.FORBIDDEN,
                hint = "AI 不得翻转可见性开关",
            )
        }
        require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        write(
            "set_ai_visible", cmd.id,
            linkedMapOf("ai_visible" to if (cmd.on) 1L else 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn,
        )
        return result("set_ai_visible", cmd.id, seeVault = seeVault, inTxn = inTxn,
            note = if (cmd.on) "已对 AI 可见" else "已对 AI 隐藏")
    }

    /** 切换「允许 AI 编辑」（v20，ai-visibility）。仅 UI 可改：即人类对 AI 的静态同意。 */
    private fun setAiEditable(cmd: SetAiEditableCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        if (actor != CommandActor.ui) {
            throw ActionException(
                "「允许 AI 编辑」开关仅可在手机端修改",
                code = ActionErrorCode.FORBIDDEN,
                hint = "AI 不得翻转编辑授权开关",
            )
        }
        require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        write(
            "set_ai_editable", cmd.id,
            linkedMapOf("ai_editable" to if (cmd.on) 1L else 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn,
        )
        return result("set_ai_editable", cmd.id, seeVault = seeVault, inTxn = inTxn,
            note = if (cmd.on) "已允许 AI 编辑" else "已收回 AI 编辑授权")
    }

    private fun delete(cmd: DeleteItemCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        if (!repo.softDelete(cmd.id, expectedVersion = cmd.expectedVersion, inTxn = inTxn)) {
            throw conflict("delete")
        }
        return result("delete", cmd.id, seeVault = seeVault, inTxn = inTxn, note = "已删除（30 天内可恢复）")
    }

    private fun setVault(cmd: SetVaultCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        // 防呆下沉：此规则原写在 MCP 层，AI 换个入口即可绕过——现收口到动作层
        if (!cmd.on && actor != CommandActor.ui) {
            throw ActionException(
                "移出保险箱须用户在手机上操作",
                code = ActionErrorCode.FORBIDDEN,
                hint = "AI 只能移入（set_vault on=true）；移出须用户在手机端 UI 操作（actor=ui，无生物识别门禁）",
            )
        }
        if (!cmd.on && !item.isVault) {
            throw ActionException("条目不在保险箱中，无需移出", code = ActionErrorCode.INVALID_REQUEST)
        }
        write(
            "set_vault", cmd.id,
            linkedMapOf("is_vault" to if (cmd.on) 1L else 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn,
        )
        return result("set_vault", cmd.id, seeVault = seeVault, inTxn = inTxn,
            note = if (cmd.on) "已移入保险箱" else "已移出保险箱")
    }

    /** 置顶 / 取消置顶（set_pin，schema v18）：pinned_at 写当前毫秒 / 置 NULL。
     *  显示层能力，无隐私语义，UI 与 AI 同权。 */
    private fun setPin(cmd: PinCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        if (!cmd.on && !item.isPinned) {
            throw ActionException("条目未置顶，无需取消", code = ActionErrorCode.INVALID_REQUEST)
        }
        write(
            "set_pin", cmd.id,
            linkedMapOf<String, Any?>("pinned_at" to if (cmd.on) System.currentTimeMillis() else null),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn,
        )
        return result("set_pin", cmd.id, seeVault = seeVault, inTxn = inTxn,
            note = if (cmd.on) "已置顶" else "已取消置顶")
    }

    private fun reprocess(cmd: ReprocessCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        // 「重新处理」= 用户显式要求**用原文重做**：先把正文退回原文（旧 AI 产出作废），再入队等
        // 新产出。raw_content 为空时不重置，防清空。
        val reset = linkedMapOf<String, Any?>(
            "is_processed" to 0L,
        )
        if (!item.rawContent.isNullOrEmpty() && item.humanMd != item.rawContent) {
            reset["human_md"] = item.rawContent
        }
        write("reprocess", cmd.id, reset, expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        // 图片「重新处理」= 重新 OCR（2026-09-28 用户口径）；音频仍只认手动「转写」入口。
        val action = if (item.itemType == InboxItem.TYPE_IMAGE) TaskActionCodec.TASK_OCR_AND_EXTRACT
        else TaskActionCodec.taskActionFor(item.itemType)
        val jobId = repo.enqueueTask(cmd.id, action, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("reprocess", cmd.id, seeVault = seeVault, inTxn = inTxn, note = "已重新入队", jobId = jobId)
    }

    /** 手动转写音频 / 视频：显式入队 transcribe_audio（2026-09-28 用户拍板——音频不做实时转写、
     *  摄入也不自动转写，只存文件；转写必须用户手动触发）。校验下沉在动作层。 */
    private fun transcribe(cmd: TranscribeCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        val isBlock = cmd.blockKey != null
        if (isBlock) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            blockMutexGuard(cmd.id, key, "block_transcribe")
            val media = blockMediaOf(item.bodyText, key, item)
            if (media.isImage ||
                (media.suffix != MediaSuffix.video &&
                    media.suffix != MediaSuffix.audioPlayable &&
                    media.suffix != MediaSuffix.audioDegrade)
            ) {
                throw ActionException(
                    "只有音 / 视频块能转写",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "图片块请用「识别文字」；该块类型不属音视频",
                )
            }
        } else if (item.itemType != InboxItem.TYPE_AUDIO && item.itemType != InboxItem.TYPE_VIDEO) {
            throw ActionException(
                "只有音频 / 视频能转写（当前类型：${item.itemType}）",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "图片请点「重新处理」走 OCR",
            )
        }
        // 字幕模式 / 目标语言的任务级覆盖：合法性在此下沉，编码进动作串由 AsrReconstructor 解析。
        val mode = cmd.subtitleMode?.trim()
        if (!mode.isNullOrEmpty() && mode !in TaskActionCodec.TRANSCRIBE_SUBTITLE_MODES.split(",")) {
            throw ActionException(
                "不支持的字幕译文模式：$mode",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "可选：${TaskActionCodec.TRANSCRIBE_SUBTITLE_MODES.split(",").joinToString(", ")}",
            )
        }
        val lang = cmd.targetLang?.trim()
        if (!lang.isNullOrEmpty() && !isSupportedTarget(lang)) {
            throw ActionException(
                "不支持的目标语言：$lang",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "可选：${K_TARGET_LANGUAGES.joinToString(", ")}",
            )
        }
        // 块任务不触碰条目状态（is_processed 是条目级处理位；产物在块级，条目字段零写）。
        if (!isBlock) {
            write("transcribe", cmd.id, linkedMapOf("is_processed" to 0L),
                expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        }
        val action = if (isBlock) TaskActionCodec.blockTranscribeTaskAction(cmd.blockKey!!, subtitleMode = mode, targetLang = lang)
        else TaskActionCodec.transcribeTaskAction(subtitleMode = mode, targetLang = lang)
        val jobId = repo.enqueueTask(cmd.id, action, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("transcribe", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始转写"))
    }

    /** 行内视频块提取音轨（§2.4 block_extract_audio）：源为块视频文件，产 audio_file 产物。 */
    private fun extractAudio(cmd: ExtractAudioCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        blockKeyGate(cmd.blockKey)
        blockMutexGuard(cmd.id, cmd.blockKey, "block_extract_audio")
        val media = blockMediaOf(item.bodyText, cmd.blockKey, item)
        if (media.isImage || media.suffix != MediaSuffix.video) {
            throw ActionException(
                "只有视频块能提取音轨",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "音频块本身即音轨无需提取；图片块无音轨",
            )
        }
        val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.blockExtractAudioTaskAction(cmd.blockKey), inTxn = inTxn)
        onEnqueued?.invoke()
        return result("extract_audio", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始提取音轨"))
    }

    /** 手动 OCR 图片：显式入队 ocr_and_extract（与音频转写对称）。校验下沉在动作层。 */
    private fun ocr(cmd: OcrCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        val isBlock = cmd.blockKey != null
        if (isBlock) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            blockMutexGuard(cmd.id, key, "block_ocr")
            if (!blockMediaOf(item.bodyText, key, item).isImage) {
                throw ActionException(
                    "只有图片块能识别文字",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "音 / 视频块请用「转写」",
                )
            }
        } else if (item.itemType != InboxItem.TYPE_IMAGE) {
            throw ActionException(
                "只有图片能识别文字（当前类型：${item.itemType}）",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "音频 / 视频请点「转写」",
            )
        }
        if (!isBlock) {
            write("ocr", cmd.id, linkedMapOf("is_processed" to 0L),
                expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        }
        val action = if (isBlock) TaskActionCodec.blockOcrTaskAction(cmd.blockKey!!) else TaskActionCodec.TASK_OCR_AND_EXTRACT
        val jobId = repo.enqueueTask(cmd.id, action, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("ocr", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始识别文字"))
    }

    /** 手动图片分类：显式入队 classify_image（与 OCR / 转写对称）。校验下沉在动作层。 */
    private fun classify(cmd: ClassifyCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        // 图片块分类（独立能力块级化 2026-10-05）：落 block_artifacts[classification]，条目级字段零触碰
        if (cmd.blockKey != null) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            blockMutexGuard(cmd.id, key, "block_classify")
            if (!blockMediaOf(item.bodyText, key, item).isImage) {
                throw ActionException(
                    "该块不是图片，无法分类（block_key=$key）",
                    code = ActionErrorCode.INVALID_REQUEST,
                )
            }
            val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.blockClassifyTaskAction(key), inTxn = inTxn)
            onEnqueued?.invoke()
            return result("block_classify", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
                note = queuedNote("已开始识别分类"))
        }
        if (item.itemType != InboxItem.TYPE_IMAGE) {
            throw ActionException(
                "只有图片能分类（当前类型：${item.itemType}）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        write("classify", cmd.id, linkedMapOf("is_processed" to 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.TASK_CLASSIFY_IMAGE, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("classify", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始识别分类"))
    }

    /** 手动扫描条码：显式入队 scan_barcode（与 OCR / 分类对称）。校验下沉在动作层。 */
    private fun scanBarcode(cmd: ScanBarcodeCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        if (cmd.blockKey != null) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            blockMutexGuard(cmd.id, key, "block_scan_barcode")
            if (!blockMediaOf(item.bodyText, key, item).isImage) {
                throw ActionException(
                    "该块不是图片，无法扫描条码（block_key=$key）",
                    code = ActionErrorCode.INVALID_REQUEST,
                )
            }
            val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.blockScanBarcodeTaskAction(key), inTxn = inTxn)
            onEnqueued?.invoke()
            return result("block_scan_barcode", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
                note = queuedNote("已开始识别条码"))
        }
        if (item.itemType != InboxItem.TYPE_IMAGE) {
            throw ActionException(
                "只有图片能扫描条码（当前类型：${item.itemType}）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        write("scan_barcode", cmd.id, linkedMapOf("is_processed" to 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.TASK_SCAN_BARCODE, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("scan_barcode", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始识别条码"))
    }

    /** 手动文本分析：显式入队 analyze_text。校验下沉在动作层。 */
    private fun analyzeText(cmd: AnalyzeTextCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        if (item.itemType != InboxItem.TYPE_NOTE) {
            throw ActionException(
                "只有笔记能分析文本（当前类型：${item.itemType}）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        write("analyze_text", cmd.id, linkedMapOf("is_processed" to 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.TASK_ANALYZE_TEXT, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("analyze_text", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始分析文本"))
    }

    /** 视频切片：登记关键区间并入队转写+摘要任务（2026-09-29）。校验下沉在动作层。
     *  标记不触发处理，无入队故不挂互斥。 */
    private fun clip(cmd: ClipCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        val isBlockClip = cmd.blockKey != null && cmd.blockKey != BlockArtifactKind.TOP_LEVEL_KEY
        if (isBlockClip) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            val media = blockMediaOf(item.bodyText, key, item)
            if (media.isImage ||
                (media.suffix != MediaSuffix.video &&
                    media.suffix != MediaSuffix.audioPlayable &&
                    media.suffix != MediaSuffix.audioDegrade)
            ) {
                throw ActionException(
                    "只有音 / 视频块能切片",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "图片 / 链接 / 文档块无媒体时间轴",
                )
            }
        } else if (item.itemType != InboxItem.TYPE_VIDEO && item.itemType != InboxItem.TYPE_AUDIO) {
            throw ActionException(
                "只有音 / 视频能切片（当前类型：${item.itemType}）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        if (!isValidClipInterval(cmd.startMs, cmd.endMs)) {
            throw ActionException(
                "切片区间非法（需 1 秒 ~ 30 分钟，且起点小于终点）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        val clips = parseClipsJson(item.clipsJson)
        if (clips.any { c ->
                c.blockKey == (if (isBlockClip) cmd.blockKey else null) &&
                    c.startMs == cmd.startMs && c.endMs == cmd.endMs
            }
        ) {
            throw ActionException(
                "该区间已存在",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "可在切片列表里查看已有区间",
            )
        }
        val updated = clips + ClipSegment(
            startMs = cmd.startMs,
            endMs = cmd.endMs,
            blockKey = if (isBlockClip) cmd.blockKey else null,
            createdAt = System.currentTimeMillis(),
        )
        write("clip", cmd.id, linkedMapOf("clips_json" to encodeClipsJson(updated)),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        // 标记 ≠ 处理（2026-09-29 改版拍板）：标记只记时间点供快速跳转，处理由 ClipProcessCommand 显式触发
        return result("clip", cmd.id, seeVault = seeVault, inTxn = inTxn, note = "已标记（处理后才算收藏完成）")
    }

    /** 翻译条目正文：显式入队 translate。校验下沉在动作层：正文非空 + 目标语言合法。 */
    private fun translate(cmd: TranslateCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        val isBlock = cmd.blockKey != null
        if (isBlock) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            blockMutexGuard(cmd.id, key, "block_translate")
            val src = cmd.sourceKind?.trim() ?: ""
            if (src !in setOf(
                    BlockArtifactKind.TRANSCRIPT,
                    BlockArtifactKind.OCR_TEXT,
                    BlockArtifactKind.SUBTITLE,
                )
            ) {
                throw ActionException(
                    "块翻译需要 source_kind（transcript / ocr_text / subtitle 之一）",
                    code = ActionErrorCode.INVALID_REQUEST,
                )
            }
            val srcArtifact = repo.blockArtifacts.get(cmd.id, key, src, inTxn = inTxn)
            if (srcArtifact == null || (srcArtifact.text?.trim()?.isEmpty() ?: true)) {
                throw ActionException(
                    "源产物「$src」不存在或为空，无法翻译",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "先执行「转写」/「识别文字」产出源文本",
                )
            }
        } else if (item.bodyText.trim().isEmpty()) {
            throw ActionException(
                "该条目没有可翻译的正文",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "图片 / 音视频请先「识别文字」或「转写」出文本，再翻译",
            )
        }
        val lang = cmd.targetLang
        if (lang != null && !isSupportedTarget(lang)) {
            throw ActionException(
                "不支持的目标语言：$lang",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "可选：${K_TARGET_LANGUAGES.joinToString(", ")}",
            )
        }
        if (!isBlock) {
            write("translate", cmd.id, linkedMapOf("is_processed" to 0L),
                expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        }
        val action = if (isBlock) TaskActionCodec.blockTranslateTaskAction(
            cmd.blockKey!!,
            targetLang = lang,
            sourceKind = cmd.sourceKind!!,
        ) else TaskActionCodec.translateTaskAction(lang)
        val jobId = repo.enqueueTask(cmd.id, action, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("translate", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始翻译"))
    }

    /** 远程 LLM 任务入队门禁（ai-template.md §4）：宿主 claim 时要读条目全文——actor==ai 且条目
     *  对 AI 不可见即拒；actor==ui = 对该任务的一次性授权。防呆下沉在写入口。 */
    private fun requireAiReadable(item: InboxItem, actor: CommandActor) {
        if (actor == CommandActor.ai && !item.aiVisible) {
            throw ActionException(
                "该条目对 AI 不可见",
                code = ActionErrorCode.FORBIDDEN,
                hint = "人类笔记默认对 AI 只读：在手机端详情页开启「对 AI 可见」后再让 AI 处理",
            )
        }
    }

    /** 端侧 LLM 摘要：显式入队 llm_summarize（2026-09-28；LLM 已迁宿主，本地无引擎）。 */
    private fun summarize(cmd: SummarizeCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        requireAiReadable(item, actor)
        val isBlock = cmd.blockKey != null
        if (isBlock) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            blockMutexGuard(cmd.id, key, "block_summarize")
            val hasSource = blockHasArtifact(
                cmd.id, key, setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.OCR_TEXT), inTxn = inTxn,
            )
            if (!hasSource) {
                throw ActionException(
                    "该块还没有可摘要的文本产物",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "先执行「转写」或「识别文字」产出源文本",
                )
            }
        } else if (item.bodyText.trim().isEmpty()) {
            throw ActionException(
                "该条目没有可摘要的正文",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "图片 / 音视频请先「识别文字」或「转写」出文本，再摘要",
            )
        }
        if (!isBlock) {
            write("summarize", cmd.id, linkedMapOf("is_processed" to 0L),
                expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        }
        val action = if (isBlock) TaskActionCodec.blockSummarizeTaskAction(cmd.blockKey!!) else TaskActionCodec.TASK_LLM_SUMMARIZE
        val jobId = repo.enqueueTask(cmd.id, action, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("summarize", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始生成摘要"))
    }

    /** 端侧 LLM 关键词提取：显式入队 llm_tags，产出并入既有标签体系。 */
    private fun extractTags(cmd: ExtractTagsCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        requireAiReadable(item, actor)
        if (item.bodyText.trim().isEmpty()) {
            throw ActionException(
                "该条目没有可提取关键词的正文",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "图片 / 音视频请先「识别文字」或「转写」出文本，再提取关键词",
            )
        }
        write("extract_tags", cmd.id, linkedMapOf("is_processed" to 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.TASK_LLM_TAGS, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("extract_tags", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始提取关键词"))
    }

    /** 入队后的提示文案：本任务之前仍有排队任务时，明确告知「已放入任务列表」及条数。 */
    private fun queuedNote(immediate: String): String {
        val total = repo.pendingCount() // 含刚入队的本条
        val ahead = total - 1
        return if (ahead > 0) "已放入任务列表，前面还有 $ahead 条待处理" else immediate
    }

    private fun unlockEdit(cmd: UnlockEditCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        write("unlock_edit", cmd.id, linkedMapOf("edit_locked" to 0L),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        return result("unlock_edit", cmd.id, seeVault = seeVault, inTxn = inTxn, note = "已解除编辑锁定")
    }

    private fun restore(cmd: RestoreCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = repo.byId(cmd.id, includeDeleted = true, includeVault = true, inTxn = inTxn)
            ?: throw ActionException("条目不存在：id=${cmd.id}", code = ActionErrorCode.NOT_FOUND)
        if (!item.isDeleted) {
            throw ActionException("条目未处于删除状态，无需恢复", code = ActionErrorCode.INVALID_REQUEST)
        }
        if (!repo.restore(cmd.id, inTxn = inTxn)) throw conflict("restore")
        return result("restore", cmd.id, seeVault = seeVault, inTxn = inTxn, note = "已恢复")
    }

    /** 彻底删除（含附件，不可恢复）。Actor 已门控为 [CommandActor.ui]。 */
    private fun deleteForever(cmd: DeleteForeverCommand, inTxn: Boolean): CommandResult {
        repo.byId(cmd.id, includeDeleted = true, includeVault = true, inTxn = inTxn)
            ?: throw ActionException("条目不存在：id=${cmd.id}", code = ActionErrorCode.NOT_FOUND)
        repo.deleteForever(cmd.id, inTxn = inTxn)
        return CommandResult(op = "delete_forever", targetId = cmd.id, note = "已彻底删除（不可恢复）")
    }

    private fun collect(cmd: CollectCommand, inTxn: Boolean): CommandResult {
        val hasContent = (!cmd.rawContent.isNullOrEmpty() && cmd.rawContent!!.trim().isNotEmpty()) ||
            (!cmd.rawFilePath.isNullOrEmpty() && cmd.rawFilePath!!.isNotEmpty())
        if (!hasContent) {
            throw ActionException(
                "collect 必须有正文或附件",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "文本/链接传 content；媒体附件传 file（须为 app 私有目录路径）",
            )
        }
        if (cmd.itemType !in InboxItem.ALL_TYPES) {
            throw ActionException(
                "未知条目类型：${cmd.itemType}",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "可选：${InboxItem.ALL_TYPES.joinToString(", ")}",
            )
        }
        val now = System.currentTimeMillis()
        val merge = cmd.isMerge
        val item = repo.add(
            InboxItem(
                itemType = cmd.itemType,
                sourceType = cmd.itemType,
                sourceApp = cmd.sourceApp,
                author = cmd.author,
                // AI 建条默认对 AI 可见且可编辑；人类收集默认对 AI 不可见、不可编辑（静态同意模型）。
                aiVisible = cmd.author == InboxItem.AUTHOR_AI,
                aiEditable = cmd.author == InboxItem.AUTHOR_AI,
                rawContent = cmd.rawContent,
                rawFilePath = cmd.rawFilePath,
                humanTitle = cmd.humanTitle,
                tags = cmd.tags ?: emptyList(),
                collectMode = cmd.collectMode,
                attachState = cmd.attachState,
                aspectRatio = cmd.aspectRatio,
                mediaDurationMs = cmd.mediaDurationMs,
                // 合并链：新链即锁定（须先「解除编辑」），首段同样记入 appendix（设计 §4.9）
                editLocked = merge,
                appendix = if (merge && cmd.rawContent != null) listOf(
                    AppendixEntry(ts = now, text = cmd.rawContent!!, source = cmd.sourceApp)
                ) else emptyList(),
                createdAt = now,
            ),
            inTxn = inTxn,
        )
        val jobId = repo.enqueueTask(item.id!!, TaskActionCodec.taskActionFor(item.itemType), inTxn = inTxn)
        return CommandResult(op = "collect", targetId = item.id, item = item, note = "已收集", jobId = jobId)
    }

    /** 往合并链追加一段。**合并条目 `edit_locked=1` 仍允许追加**——追加是链的持续生长，
     *  不等同于改写已有内容，该豁免是显式领域语义（不是绕过校验）。
     *  模式与窗口约束全部在此判定（防呆下沉）：AI 经 `append_segment` 与手机连续速记受同一套约束。 */
    private fun append(cmd: AppendSegmentCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val text = cmd.text.trim()
        if (text.isEmpty()) {
            throw ActionException("追加文本不能为空", code = ActionErrorCode.INVALID_REQUEST)
        }
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        requireAiEditable(item, actor)
        if (item.collectMode != InboxItem.MODE_MERGE) {
            throw ActionException(
                "仅合并模式条目可追加段",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "散列条目请改用 update 改写内容，或 collect 新建一条",
            )
        }
        val lastTs = maxOf(item.createdAt, item.appendix.lastOrNull()?.ts ?: Long.MIN_VALUE)
        if (lastTs < System.currentTimeMillis() - mergeWindowMs) {
            throw ActionException(
                "超出合并窗口（${mergeWindowMs / 60000} 分钟），不得追加",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "改用 collect 新建一条",
            )
        }
        val appendix = item.appendix + AppendixEntry(
            ts = System.currentTimeMillis(), text = text, source = cmd.sourceApp,
        )
        write(
            "append_segment", cmd.id,
            linkedMapOf(
                "raw_content" to "${item.rawContent ?: ""}\n$text",
                "appendix_json" to DartJson.encode(appendix.map { it.toJson() }),
            ),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn,
        )
        val jobId = repo.enqueueTask(cmd.id, TaskActionCodec.taskActionFor(item.itemType), inTxn = inTxn)
        return result("append_segment", cmd.id, seeVault = seeVault, inTxn = inTxn, note = "已追加到合并链", jobId = jobId)
    }

    /** 视频切片处理：对已标记区间执行用户勾选的链路子集。步骤规整与区间存在性校验下沉在动作层。 */
    private fun clipProcess(cmd: ClipProcessCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        val isBlockClip = cmd.blockKey != null && cmd.blockKey != BlockArtifactKind.TOP_LEVEL_KEY
        if (isBlockClip) {
            val key = cmd.blockKey!!
            blockKeyGate(key)
            blockMutexGuard(cmd.id, key, "block_clip")
            val media = blockMediaOf(item.bodyText, key, item)
            if (media.isImage ||
                (media.suffix != MediaSuffix.video &&
                    media.suffix != MediaSuffix.audioPlayable &&
                    media.suffix != MediaSuffix.audioDegrade)
            ) {
                throw ActionException(
                    "只有音 / 视频块能切片处理",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "图片 / 链接 / 文档块无媒体时间轴",
                )
            }
        } else if (item.itemType != InboxItem.TYPE_VIDEO && item.itemType != InboxItem.TYPE_AUDIO) {
            throw ActionException(
                "只有音 / 视频能切片处理（当前类型：${item.itemType}）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        if (!isValidClipInterval(cmd.startMs, cmd.endMs)) {
            throw ActionException(
                "切片区间非法（需 1 秒 ~ 30 分钟，且起点小于终点）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        val steps = normalizeClipSteps(cmd.steps)
        if (steps.isEmpty()) {
            throw ActionException(
                "请至少勾选一个处理步骤（提取片段 / 转写 / 摘要）",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        val clips = parseClipsJson(item.clipsJson)
        val idx = clips.indexOfFirst { c ->
            c.blockKey == (if (isBlockClip) cmd.blockKey else null) &&
                c.startMs == cmd.startMs && c.endMs == cmd.endMs
        }
        if (idx == -1) {
            throw ActionException(
                "该区间尚未标记",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "先在切片编辑里标记区间，再触发处理",
            )
        }
        // Dart copyWith(note: null) 语义 = 保留旧 note（`note ?? this.note`，video_clips.dart 实然）；
        // 非「清空 note」，逐字保形。
        val cur = clips[idx]
        val updated = clips.toMutableList().also {
            it[idx] = cur.copy(steps = steps, status = K_CLIP_STATUS_PROCESSING, note = cur.note)
        }
        write("clip_process", cmd.id, linkedMapOf("clips_json" to encodeClipsJson(updated)),
            expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        val action = if (isBlockClip) TaskActionCodec.blockClipTaskAction(cmd.blockKey!!, cmd.startMs, cmd.endMs, steps)
        else TaskActionCodec.clipTaskAction(cmd.startMs, cmd.endMs, steps)
        val jobId = repo.enqueueTask(cmd.id, action, inTxn = inTxn)
        onEnqueued?.invoke()
        return result("clip_process", cmd.id, seeVault = seeVault, inTxn = inTxn, jobId = jobId,
            note = queuedNote("已开始处理切片"))
    }

    /** AI 管线回写产出。Actor 已门控为 [CommandActor.pipeline]——若对 MCP 开放，大模型即可绕过
     *  edit_locked 直接改写条目。 */
    private fun applyAiResult(cmd: ApplyAiResultCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        val r = cmd.result
        // 模板任务（ai-template.md §3 只追加硬约束）：`template_apply:<id>` 的回写**只写模板三列**
        //（打码 + 版本锚），human_md / is_processed / tags / machine_json / facets / translated_md
        // 零触碰——用户文本一个字不动。无产出（宿主带 note 收尾）时连模板列也不写。
        if (cmd.taskAction != null && cmd.taskAction.startsWith("${TaskActionCodec.TASK_TEMPLATE_APPLY}:")) {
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
        // 视频切片产出走独立通道：只合并进 clips_json（派生附属记录），不触碰条目级字段。
        if (r.clip != null) {
            val merged = mergeClipResult(parseClipsJson(item.clipsJson), r.clip)
            write("apply_ai_result", cmd.id, linkedMapOf("clips_json" to encodeClipsJson(merged)),
                expectedVersion = cmd.expectedVersion, inTxn = inTxn)
            return result("apply_ai_result", cmd.id, seeVault = seeVault, inTxn = inTxn,
                note = "已回写切片产出（${if (r.clip.status == K_CLIP_STATUS_DONE) "完成" else r.clip.status}）")
        }
        // 块附件通道产出（block-artifact-workflow.md §2.5 回写分叉）：单事务 upsert 进
        // block_artifacts，条目级字段**零触碰**。空载荷 = 无产出，原因已在 r.note 直接透传；
        // 「重跑即重算」（2026-10-08 拍板）：无产出且声明清空清单时删该块对应 kind 旧产物。
        if (r.blockKey != null) {
            val arts = r.blockArtifacts
            if (!arts.isNullOrEmpty()) {
                repo.blockArtifacts.upsertAll(cmd.id, r.blockKey!!, arts, inTxn = inTxn)
            } else if (!r.blockResetKinds.isNullOrEmpty()) {
                repo.blockArtifacts.deleteKinds(cmd.id, r.blockKey!!, r.blockResetKinds!!, inTxn = inTxn)
            }
            return result("apply_ai_result", cmd.id, seeVault = seeVault, inTxn = inTxn,
                note = r.note ?: (if (arts.isNullOrEmpty()) "块任务完成但无产出" else "已写入块产物"))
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

    // ---- 工作区（2026-09-30：条目集合容器，多对多，见 ui-design §4.11） ----
    //
    // 工作区操作对象不是条目，无乐观锁语义；add/remove 对条目走 require 可见性校验——
    // Vault 条目对 AI 不可见，工作区不得成为隐私隔离的后门。

    private fun createWorkspace(cmd: CreateWorkspaceCommand): CommandResult {
        val name = cmd.name.trim()
        if (name.isEmpty()) {
            throw ActionException("工作区名称不能为空", code = ActionErrorCode.INVALID_REQUEST)
        }
        val ws = repo.createWorkspace(name)
        return CommandResult(op = "create_workspace", targetId = ws.id, note = "已创建工作区「${ws.name}」")
    }

    private fun renameWorkspace(cmd: RenameWorkspaceCommand): CommandResult {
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
    private fun deleteWorkspace(cmd: DeleteWorkspaceCommand, actor: CommandActor): CommandResult {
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

    private fun addToWorkspace(cmd: AddToWorkspaceCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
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

    private fun removeFromWorkspace(cmd: RemoveFromWorkspaceCommand): CommandResult {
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
    private fun createTemplate(cmd: CreateTemplateCommand): CommandResult {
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
    private fun updateTemplate(cmd: UpdateTemplateCommand): CommandResult {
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
    private fun deleteTemplate(cmd: DeleteTemplateCommand): CommandResult {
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
    private fun templateApply(cmd: TemplateApplyCommand, actor: CommandActor, seeVault: Boolean, inTxn: Boolean): CommandResult {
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

    // ---- 只读 / 批量维护（非命令：查询与例行清理，无脏数据风险） ----

    /** 列出已软删除且在保留期内的条目（最近删除页读取）。 */
    fun listDeleted() = repo.listDeleted()

    /** 合并模式的追加候选（供 TextCollector 选链）。窗口与模式校验仍在 [execute] 内再拦一次。 */
    fun recentMergeItems(sourceApp: String? = null, limit: Int = 5) =
        repo.recentMergeItems(sourceApp = sourceApp, limit = limit)

    /** 清空所有已删除条目（最近删除页，UI 二次确认后调用）。 */
    fun purgeAllDeleted() = repo.purgeAllDeleted()

    /** 把尚未产出人类态的音频条目重新入队（幂等：已转写的不再处理）。 */
    fun requeueUnprocessedAudio() {
        val items = repo.list(type = InboxItem.TYPE_AUDIO, limit = 200)
        for (it in items) {
            if (it.humanMd.isNullOrEmpty()) {
                repo.enqueueTask(it.id!!, TaskActionCodec.TASK_TRANSCRIBE_AUDIO)
            }
        }
    }

    // ---- 领域规则 ----

    /** 写路径统一出口（乐观锁 CAS）：所有 `repo.update` 必须经此，漏掉即意味着该命令可以被静默
     *  覆盖。返回 false（版本不符）时抛冲突异常。 */
    private fun write(
        op: String,
        id: String,
        values: Map<String, Any?>,
        expectedVersion: Long? = null,
        inTxn: Boolean = false,
    ) {
        val ok = repo.update(id, values, expectedVersion = expectedVersion, inTxn = inTxn)
        if (!ok) throw conflict(op)
    }

    /** 版本冲突异常：人类与 AI 谁后提交谁撞上，责任边界清晰。 */
    private fun conflict(op: String) = ActionException(
        "版本冲突：条目已被其他人或 AI 修改（op=$op），请刷新后重试",
        code = ActionErrorCode.VERSION_CONFLICT,
        hint = "重新读取条目取最新 version，再带 expected_version 重试",
    )

    // ---- 块附件通道校验（block-artifact-workflow.md §6；UI/MCP 同源绕不过）----

    /** §6.1 blockKey 格式防呆：`local://` 开头且不含分段符 `|`——防伪造 key 下滑到文件路径拼接。 */
    private fun blockKeyGate(key: String) {
        // 顶级条目统一（§2.7）：item = 顶级媒体区的固定 key，与行内 local:// 媒体行同走块通道
        if (key == BlockArtifactKind.TOP_LEVEL_KEY) return
        if (!key.startsWith("local://") || key.length <= "local://".length || key.contains("|")) {
            throw ActionException(
                "block_key 非法：须为正文媒体行的 local:// 路径",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "block_key 取自 human_md 媒体行 url，逐字相等（不含行号 / 序号）",
            )
        }
    }

    /** §6.6 入队互斥：同 (item, 动作头, blockKey) 已有 pending/processing 任务即拒绝——防模型
     *  连发/双击重复入队刷长任务。参数差异（mode/lang 不同）同样拒绝：换参数语义由取消 / Reset 承载。 */
    private fun blockMutexGuard(itemId: String, blockKey: String, head: String) {
        for (action in repo.activeBlockActionsOf(itemId)) {
            val parsed = TaskActionCodec.parseBlockAction(action)
            if (parsed != null && parsed.head == head && parsed.blockKey == blockKey) {
                throw ActionException(
                    "该块的「$head」任务已在队列中，等待完成即可",
                    code = ActionErrorCode.INVALID_REQUEST,
                    hint = "同块同任务不重复入队；换参数请先在任务队列取消原任务",
                )
            }
        }
    }

    /** §6.1 块媒体行校验：human_md 中**确有**该 block_key 的媒体行（防伪造 key），同时给出块类型
     *  与后缀归类。引用块内的媒体行同样有效（QuoteBlock 递归）。 */
    private fun blockMediaOf(humanMd: String, blockKey: String, item: InboxItem?): BlockMedia {
        // 顶级条目统一（§2.7）：block_key='item' 的媒体源就是条目本身的 rawFilePath，类型由 item_type 判定
        if (blockKey == BlockArtifactKind.TOP_LEVEL_KEY) {
            val type = item?.itemType ?: ""
            if (type == InboxItem.TYPE_IMAGE) {
                return BlockMedia(url = blockKey, isImage = true, suffix = MediaSuffix.unknown)
            }
            if (type == InboxItem.TYPE_VIDEO || type == InboxItem.TYPE_AUDIO) {
                return BlockMedia(
                    url = blockKey,
                    isImage = false,
                    suffix = if (type == InboxItem.TYPE_VIDEO) MediaSuffix.video else MediaSuffix.audioPlayable,
                )
            }
            throw ActionException(
                "顶级条目不是音 / 视频类型，无块媒体可处理",
                code = ActionErrorCode.INVALID_REQUEST,
            )
        }
        return RichTextNative.findMediaRow(humanMd, blockKey) ?: throw ActionException(
            "正文中不存在该媒体行，无法执行块能力",
            code = ActionErrorCode.NOT_FOUND,
            hint = "block_key 必须逐字等于 human_md 中某个媒体行的 local:// 路径（媒体行可能已被编辑移除）",
        )
    }

    /** §6.2 源产物存在性：该 (item, block) 下 kinds 任一存在且文本非空。 */
    private fun blockHasArtifact(itemId: String, blockKey: String, kinds: Set<String>, inTxn: Boolean = false): Boolean {
        for (k in kinds) {
            val a = repo.blockArtifacts.get(itemId, blockKey, k, inTxn = inTxn)
            if (a != null && !(a.text?.trim()?.isEmpty() ?: true)) return true
        }
        return false
    }

    /** 引用附件迁移（ref → owned）：大文件复制已由调用方在锁外完成，此处只做持有态交换的防呆与
     *  DB 写——校验 ref 态、副本文件存在、乐观锁 CAS，三道防线全在动作层。 */
    private fun migrateAttach(cmd: MigrateAttachCommand, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = true, inTxn = inTxn)
        if (!item.isRef) {
            throw ActionException(
                "条目不是引用态，无需迁移：attach_state=${item.attachState}",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "仅 attach_state=ref（引用原件）的条目可迁移",
            )
        }
        if (cmd.ownedPath.isEmpty() || !java.io.File(cmd.ownedPath).exists()) {
            throw ActionException(
                "迁移副本不存在：${cmd.ownedPath}",
                code = ActionErrorCode.INVALID_REQUEST,
                hint = "先把原件复制进私有目录，再发本命令",
            )
        }
        val ok = repo.update(
            cmd.id,
            linkedMapOf<String, Any?>("raw_file_path" to cmd.ownedPath, "attach_state" to InboxItem.ATTACH_OWNED),
            expectedVersion = cmd.expectedVersion,
            inTxn = inTxn,
        )
        if (!ok) throw conflict("migrate_attach")
        return result("migrate_attach", cmd.id, seeVault = true, inTxn = inTxn, note = "已迁移为本地持有")
    }

    /** 主体门控：越权在此拦截，不由传输层判断。 */
    private fun gate(cmd: ItemCommand, actor: CommandActor) {
        val allowed = when (cmd) {
            is ApplyAiResultCommand -> actor == CommandActor.pipeline
            // AI 写回会话态（还原/恢复/接管）是**人类侧的撤销工具**：AI 不得自行声明会话已关闭。
            is AiSessionCommand -> actor == CommandActor.ui
            is DeleteForeverCommand -> actor == CommandActor.ui
            else -> true
        }
        if (!allowed) {
            throw ActionException(
                "主体 ${actor.name} 无权执行 ${cmd.op}",
                code = ActionErrorCode.FORBIDDEN,
                hint = "该命令仅内部管线/手机端可用，AI 客户端请改用受约束的公开命令",
            )
        }
    }

    /** Vault 可见性：AI（MCP）永不可见；UI 需 vaultContext（保险箱页口径）；端侧管线本机运行、
     *  不属于对外暴露面，可见（否则 Vault 条目入队后必然死信）。 */
    private fun canSeeVault(actor: CommandActor, vaultContext: Boolean): Boolean =
        actor == CommandActor.pipeline || (actor == CommandActor.ui && vaultContext)

    /** 解析 doc_meta_json（坏 JSON 返回 null），供 AI 写回时合并 ai_session_state 用。 */
    private fun decodeDocMeta(raw: String?): Map<String, Any?>? {
        if (raw == null || raw.isEmpty()) return null
        return try {
            val d = DartJson.decodeStrict(raw)
            if (d.isJsonObject) InboxItem.entryMap(d.asJsonObject) else null
        } catch (_: Exception) {
            null
        }
    }

    /** AI 写回会话态变更（ai-writeback-revert §4/§5/§8.3）：还原 / 恢复 AI 改动 / 接管闭环。
     *  三态各自的不变量在此强制——UI 换入口、AI 换传输层都绕不过。 */
    private fun aiSession(cmd: AiSessionCommand, seeVault: Boolean, inTxn: Boolean): CommandResult {
        val item = require(cmd.id, seeVault = seeVault, inTxn = inTxn)
        val baseline = item.humanMdBaseline
        val values = linkedMapOf<String, Any?>()
        val note: String
        when (cmd.phase) {
            AiSessionPhase.restored -> {
                // 还原：human_md ← 基线（AI 动笔前）。基线非空才有得还原（§3.1）。
                if (baseline == null || baseline.isEmpty()) {
                    throw ActionException(
                        "没有可还原的 AI 改动",
                        code = ActionErrorCode.INVALID_REQUEST,
                        hint = "该条目没有未关闭的 AI 会话（基线为空），无需还原",
                    )
                }
                values["human_md"] = baseline
                note = "已还原到 AI 动笔前"
            }
            AiSessionPhase.pending -> {
                // 恢复 AI 改动：human_md ← ai_revisions 最新条（§3.2 恢复源不在 Meta）。
                if (baseline == null || baseline.isEmpty()) {
                    throw ActionException(
                        "没有可恢复的 AI 改动",
                        code = ActionErrorCode.INVALID_REQUEST,
                        hint = "该条目没有未关闭的 AI 会话（基线为空）",
                    )
                }
                val ai = cmd.humanMd ?: repo.latestAiRevision(cmd.id, inTxn = inTxn)
                if (ai == null || ai.isEmpty()) {
                    throw ActionException(
                        "AI 版本已不可恢复",
                        code = ActionErrorCode.INVALID_REQUEST,
                        hint = "ai_revisions 里没有该条目的快照，无法换回 AI 版",
                    )
                }
                values["human_md"] = ai
                note = "已恢复 AI 改动"
            }
            AiSessionPhase.idle -> {
                // 接管闭环（§5）：基线置 null、会话关闭；当前文本一并落库（§8.3：flush 必须同时
                // 提交文本与状态翻转）。
                values["human_md_baseline"] = null
                if (cmd.humanMd != null) values["human_md"] = cmd.humanMd
                note = "已切换手动编辑"
            }
        }
        val docMeta = linkedMapOf<String, Any?>()
        if (item.docMetaJson != null) decodeDocMeta(item.docMetaJson)?.let { docMeta.putAll(it) }
        docMeta["ai_session_state"] = cmd.phase.name
        values["doc_meta_json"] = DartJson.encode(docMeta)
        write("ai_session", cmd.id, values, expectedVersion = cmd.expectedVersion, inTxn = inTxn)
        return result("ai_session", cmd.id, seeVault = seeVault, inTxn = inTxn, note = note)
    }

    private fun require(id: String, seeVault: Boolean, inTxn: Boolean = false): InboxItem =
        repo.byId(id, includeDeleted = false, includeVault = seeVault, inTxn = inTxn)
            ?: throw ActionException(
                "条目不存在或不可见：id=$id",
                code = ActionErrorCode.NOT_FOUND,
                hint = "先用 list_items 确认条目 id；Vault 与已删条目对 MCP 不可见",
            )

    /** 统一回传落库后的最新快照。**条目移出可见域后不再回传内容**（隐私硬约束）。 */
    private fun result(
        op: String,
        id: String,
        seeVault: Boolean,
        inTxn: Boolean = false,
        note: String? = null,
        jobId: String? = null,
    ): CommandResult {
        val fresh = repo.byId(id, includeDeleted = true, includeVault = true, inTxn = inTxn)
            ?: return CommandResult(op = op, targetId = id, note = note, jobId = jobId)
        val visible = seeVault || !fresh.isVault
        return CommandResult(
            op = op, targetId = id,
            item = if (visible) fresh else null,
            note = note, jobId = jobId,
        )
    }

    companion object {
        /** 合并窗口默认 5 分钟（设计 §4.9 / F6）。 */
        const val DEFAULT_MERGE_WINDOW_MS = 5L * 60 * 1000
    }
}
