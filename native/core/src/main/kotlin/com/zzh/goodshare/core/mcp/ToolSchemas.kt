package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.ai.K_TARGET_LANGUAGES
import com.zzh.goodshare.core.model.InboxItem

/** MCP 工具 Schema 声明表（C1 冻结契约面：tools/list 输出逐字段镜像）。
 *
 *  源 = lib/mcp/tools.dart `_toolSchemasRaw()` 逐字移植；描述文本即客户端所见契约。
 *  唯一刻意偏离（T3.1 人工裁决 2026-11-21）：`batch_items` description 的 op 清单
 *  修对齐实然 `ItemCommand.fromJson` 全量 32 op（含 delete_forever）——Dart 侧描述
 *  文本滞后（写 8 op + 「不支持 delete_forever」，实然 32 op 可构造），裁决「修
 *  description 对齐实然，C1 镜像以行为为准」。T3.7 对照法 diff 时该处为登记过
 *  的有意差异。
 *
 *  readOnlyHint 表同源移植（ai-app-split.md §3.5）：只列**纯查询**工具；未收录
 *  工具默认显式 false——新增只读工具须在此登记。 */

/** 纯查询工具 readOnlyHint=true 清单（Dart `_kReadOnlyHints` 十项逐字）。 */
private val K_READ_ONLY_HINTS = setOf(
    "list_items", "get_item", "query_machine_data", "list_workspaces", "list_template",
    "list_jobs", "get_job_status", "get_timeline_context", "ai_suggest_tags", "ai_summarize_now",
)

/** item_type 枚举（Dart InboxItem.allTypes 顺序逐字）。 */
private val ITEM_TYPE_ENUM = listOf(
    InboxItem.TYPE_NOTE, InboxItem.TYPE_URL, InboxItem.TYPE_IMAGE,
    InboxItem.TYPE_VIDEO, InboxItem.TYPE_AUDIO, InboxItem.TYPE_CHATLOG, InboxItem.TYPE_DOCUMENT,
)

private val SUBTITLE_MODE_ENUM = listOf("sourceOnly", "bilingual", "separate")

private val BLOCK_SOURCE_KIND_ENUM = listOf("transcript", "ocr_text", "subtitle")

/** 工具声明条目（name/description/inputSchema）。 */
private data class ToolDef(val name: String, val description: String, val inputSchema: Map<String, Any?>)

private fun obj(vararg pairs: Pair<String, Any?>) = linkedMapOf<String, Any?>(*pairs)
private fun prop(type: String? = null, description: String? = null, enum: List<String>? = null, maximum: Int? = null, default: Any? = null, items: Map<String, Any?>? = null, minItems: Int? = null, maxItems: Int? = null): Map<String, Any?> = buildMap {
    if (type != null) put("type", type)
    if (description != null) put("description", description)
    if (enum != null) put("enum", enum)
    if (maximum != null) put("maximum", maximum)
    if (default != null) put("default", default)
    if (items != null) put("items", items)
    if (minItems != null) put("minItems", minItems)
    if (maxItems != null) put("maxItems", maxItems)
}
private fun schema(properties: Map<String, Any?>, required: List<String>? = null): Map<String, Any?> = buildMap {
    put("type", "object")
    put("properties", properties)
    if (required != null) put("required", required)
}

private val TOOL_DEFS: List<ToolDef> = listOf(
    ToolDef(
        "list_items",
        "列出或搜索「拾贝」收集器里的条目（用户日常分享收集的文本、链接、图片等）。" +
            "支持关键词搜索（命中标题/正文/标签）与按类型过滤，按时间倒序分页。" +
            "Vault 私密条目与已删条目永远不可见。",
        schema(
            obj(
                "query" to prop("string", "关键词，留空列出最近条目"),
                "type" to prop("string", "按 item_type 过滤，可省略", enum = ITEM_TYPE_ENUM),
                "limit" to prop("integer", null, maximum = 100, default = 20),
                "offset" to prop("integer", null, default = 0),
            )
        ),
    ),
    ToolDef(
        "get_item",
        "读取单个收集条目的完整内容（原文 + 人类态/机器态）；图片条目小图返回 base64 图像块，" +
            "大图/大附件（超 512KB）返回 mcp-blob:// URI 由宿主经 resources/read 取字节；" +
            "已转写的音/视频条目会带 subtitles 字段（SRT/VTT 及译文文件内容内联，超 256KB 只报大小）；" +
            "行内媒体块的派生产物清单在 block_artifacts 字段（block_key/kind/file_path），" +
            "块任务进度在 block_tasks 字段（action/block_key/status/note）。",
        schema(obj("id" to prop("string", "条目 uuid（list_items 返回）")), listOf("id")),
    ),
    ToolDef(
        "add_item",
        "把一段文本或链接存入「拾贝」收集器（例如用户说\"帮我存一下\"时使用）。",
        schema(
            obj(
                "content" to prop("string", "正文或链接"),
                "title" to prop("string", "可选标题"),
                "tags" to prop("array", "可选标签", items = obj("type" to "string")),
            ),
            listOf("content"),
        ),
    ),
    ToolDef(
        "query_machine_data",
        "按需检索条目的机器态（machine_json 结构化数组，强类型无噪音，消除幻觉与 token 浪费）。" +
            "仅返回已有机器态的条目；Vault 与已删条目不可见。",
        schema(
            obj(
                "query" to prop("string", "关键词，可省略"),
                "type" to prop("string", "按 item_type 过滤，可省略", enum = ITEM_TYPE_ENUM),
                "limit" to prop("integer", null, maximum = 100, default = 20),
                "offset" to prop("integer", null, default = 0),
            )
        ),
    ),
    ToolDef(
        "get_timeline_context",
        "获取某天的多维上下文（健康/事件/当日收集条目）。健康与日历事件随 V3 健康接入填充，当前为空。",
        schema(obj("date" to prop("string", "日期，YYYY-MM-DD（本机时区）")), listOf("date")),
    ),
    ToolDef(
        "get_job_status",
        "查询某条目最近的 AI 后台任务状态（pending/processing/completed/failed/paused/cancelled）。" +
            "summarize_item、translate_item、reprocess_item 等耗时工具会立即返回并携带 job_id（任务已入队，产出稍后回写条目），" +
            "可凭 job_id 或条目 id 调用本工具确认进度；产出完成后用 get_item 读取最新快照。" +
            "Vault 与已删条目的任务不可见。",
        schema(
            obj(
                "job_id" to prop("string", "任务 id（工具返回的 job_id），与 id 二选一"),
                "id" to prop("string", "条目 uuid，返回该条目最近一次任务"),
            )
        ),
    ),
    ToolDef(
        "list_jobs",
        "列出最近的 AI 后台任务（按最新在前），含状态与失败原因。用于总览队列积压或排查哪条任务失败。",
        schema(obj("limit" to prop("integer", null, maximum = 50, default = 20))),
    ),
    ToolDef(
        "update_item",
        "编辑条目（与手机 UI 编辑同一实现）。合并锁定的条目会拒绝写入，须先 unlock_edit；" +
            "machine_json 必须通过领域 Schema 校验；item_type 不接受改判（重分类已退役，类型由摄入源与端侧管线决定）。" +
            "返回修改后的完整条目快照——后续推理请以该快照为准，不要用你记忆里的旧值。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid"),
                "patch" to obj(
                    "type" to "object",
                    "properties" to obj(
                        "title" to prop("string", null),
                        "tldr" to prop("string", null),
                        "tags" to prop("array", null, items = obj("type" to "string")),
                        "human_md" to prop("string", null),
                        "machine_json" to prop(
                            null,
                            "机器态对象，须带 schema 字段并通过领域 Schema 校验（如 invoice.v1）",
                        ),
                    ),
                ),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version。带上后，若期间条目已被用户或他人改动，" +
                        "本次写入会被拒绝并报 version_conflict（而非静默覆盖）",
                ),
            ),
            listOf("id", "patch"),
        ),
    ),
    ToolDef(
        "delete_item",
        "删除条目（软删除，30 天内用户可恢复；关联 AI 任务一并取消）。" +
            "返回条目删除后的快照；彻底删除（不可恢复）不支持，MCP 无此权限。",
        schema(obj("id" to prop("string", "条目 uuid")), listOf("id")),
    ),
    ToolDef(
        "set_vault",
        "把条目移入保险箱（用户私密区，之后对 MCP 物理不可见，返回值不再含条目内容）。" +
            "注意：MCP 只能移入；移出须用户在手机端 UI 操作（非 AI 入口，无生物识别门禁）。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid"),
                "on" to prop("boolean", "true 移入保险箱；false 仅限 UI 操作"),
            ),
            listOf("id", "on"),
        ),
    ),
    ToolDef(
        "set_pin",
        "置顶 / 取消置顶条目（显示层能力，对应手机端全部页顶部置顶区）。" +
            "返回条目最新快照（is_pinned 字段反映结果）。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid"),
                "on" to prop("boolean", "true 置顶；false 取消置顶"),
            ),
            listOf("id", "on"),
        ),
    ),
    ToolDef(
        "reprocess_item",
        "重新触发某条目的双态重构（重置处理态并重新入队）。返回条目最新快照。",
        schema(obj("id" to prop("string", "条目 uuid")), listOf("id")),
    ),
    ToolDef(
        "unlock_edit",
        "解除合并收集条目的编辑锁（edit_locked→0），随后 update_item 方可写入。" +
            "返回条目最新快照（edit_locked=false）。",
        schema(obj("id" to prop("string", "条目 uuid")), listOf("id")),
    ),
    ToolDef(
        "batch_items",
        // T3.1 裁决①：description 修对齐实然 ItemCommand.fromJson 全量 32 op（含 delete_forever）。
        "原子批量执行多条条目操作（复合操作专用）：全部成功才一次性提交，任一条失败则整体回滚，" +
            "不会出现「字改了但标签没打上」的半成品。适合一次完成解锁编辑 + 改标题 + 打标签这类组合改动。" +
            "每条命令形如 {\"op\":\"update\",\"id\":\"<uuid>\",\"title\":\"...\"}，" +
            "可用 op = ItemCommand.fromJson 全量 32 个：update / delete / set_vault / set_pin / reprocess / transcribe / summarize / clip / clip_process / extract_tags / ocr / translate / unlock_edit / restore / delete_forever / collect / append_segment / apply_ai_result / classify / scan_barcode / analyze_text / extract_audio / create_workspace / rename_workspace / delete_workspace / add_to_workspace / remove_from_workspace / migrate_attach / create_template / update_template / delete_template / apply_template。返回每条命令的结果与最终条目快照。",
        schema(
            obj(
                "commands" to prop(
                    "array",
                    "命令数组，按数组顺序执行；每条可带可选的 expected_version 做乐观锁校验",
                    items = obj("type" to "object"),
                    minItems = 1,
                    maxItems = 20,
                ),
            ),
            listOf("commands"),
        ),
    ),
    ToolDef(
        "append_segment",
        "往一条合并链（手机端连续速记自动并链产生的条目）末尾追加一段文本，" +
            "等价于人在手机上连续速记时内容自动并进同一条。" +
            "仅合并模式条目可追加，且末段须在合并窗口（5 分钟）内——超窗请改用 add_item 新建。" +
            "合并条目即使 edit_locked=1 也允许追加（追加是链的生长，不是改写已有内容）。" +
            "返回追加后的最新条目快照。",
        schema(
            obj(
                "id" to prop("string", "合并链条目 uuid（list_items 返回）"),
                "text" to prop("string", "要追加的正文段，不能为空"),
                "source_app" to prop("string", "可选来源标识，记入该段的 appendix 记录"),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝追加",
                ),
            ),
            listOf("id", "text"),
        ),
    ),
    ToolDef(
        "translate_item",
        "把条目的正文译成指定语言（端侧离线翻译，与手机端「翻译」按钮同一入口）。" +
            "异步入队执行：本调用只返回入队结果，译文稍后落库，随后用 get_item 读取 translation 字段。" +
            "目标语言受白名单约束；条目无正文（如未 OCR 的图片、未转写的音频）会被拒绝。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "target_lang" to prop(
                    "string",
                    "目标语言（BCP-47）；省略则用 App 设置项里的目标语言",
                    enum = K_TARGET_LANGUAGES,
                ),
                "expected_version" to prop("integer", "可选乐观锁：你读取该条目时看到的 version"),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "classify_item",
        "用端侧 ML Kit 给图片打分类标签（与手机端「识别分类」按钮同一入口）。" +
            "异步入队执行：本调用只返回入队结果，标签稍后落库到 facets，" +
            "随后用 get_item 读取 facets 字段。仅图片条目可用，非图片会被拒绝。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝",
                ),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "transcribe_item",
        "对音频 / 视频条目执行端侧离线转写（Sherpa，与手机端「转写」按钮同一入口）。" +
            "异步入队执行：本调用只返回入队结果（job_id），转写完成后文本并入 human_md，" +
            "同时产出 SRT/VTT 字幕文件（随后 get_item 读取 human_md 与 subtitles 字段，" +
            "或用 get_job_status 轮询进度）。仅音频 / 视频条目可用，非媒体条目会被拒绝；" +
            "转写模型须已在手机上下载（设置 → 语音转写模型），未下载时任务会以 note 说明。" +
            "subtitle_mode / target_lang 为单次任务覆盖（如 subtitle_mode=bilingual 直接产出双语字幕），" +
            "省略则沿用 App 设置项。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "subtitle_mode" to prop(
                    "string",
                    "字幕译文模式覆盖：bilingual=每条 cue 两行（原文+译文）出双语字幕；" +
                        "separate=译文另出一份 {itemId}.{lang}.srt 文件；sourceOnly=仅原文。省略=用 App 设置",
                    enum = SUBTITLE_MODE_ENUM,
                ),
                "target_lang" to prop(
                    "string",
                    "字幕译文目标语言（BCP-47，如 en/ja）。省略=用 App 设置",
                ),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝",
                ),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "block_transcribe_item",
        "对**条目正文中的行内音 / 视频媒体块**执行端侧离线转写（§7 MCP 契约：" +
            "与三级能力页该块的「转写」按钮同一入口，Human-AI 对称）。" +
            "block_key 取自正文媒体行的 `local://` 路径（逐字相等，可用 get_item 的 text 字段确认），" +
            "一步双产物（transcript 文本 + SRT/VTT 字幕文件）落块级产物表，**不改动条目正文 human_md**。" +
            "异步入队执行：本调用立即返回 queued + task_id，稍后用 get_item 读 block_artifacts 字段取产出" +
            "（task_id 可查 get_job_status）。" +
            "同一块同一任务已在队列中时会拒绝重复入队（不必重试）；换参数请先取消原任务。" +
            "其余块能力（识别文字 / 翻译 / 摘要 / 提取音轨）经 batch_items 发送同名字段（带 block_key）同样可达。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "block_key" to prop(
                    "string",
                    "正文媒体行的 local:// 路径（如 local://media/a.mp4），须逐字相等",
                ),
                "subtitle_mode" to prop(
                    "string",
                    "字幕译文模式覆盖；省略=用 App 设置",
                    enum = SUBTITLE_MODE_ENUM,
                ),
                "target_lang" to prop(
                    "string",
                    "字幕译文目标语言（BCP-47，如 en/ja）。省略=用 App 设置",
                ),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝",
                ),
            ),
            listOf("id", "block_key"),
        ),
    ),
    ToolDef(
        "block_ocr_item",
        "对**条目正文中的行内图片块**执行端侧 OCR 文字识别（与三级能力页该块「识别文字」同一入口）。" +
            "block_key 取自正文媒体行的 `local://` 路径（逐字相等），产 ocr_text 落块级产物表，" +
            "**不改动条目正文 human_md**。异步入队：返回 queued + task_id，" +
            "稍后用 get_item 读 block_artifacts 字段取产出（task_id 可查 get_job_status）。" +
            "同块同任务已在队列时拒绝重复入队，不必重试。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "block_key" to prop("string", "正文媒体行的 local:// 路径，须逐字相等"),
                "expected_version" to prop("integer", "可选乐观锁：读到的 version，不一致则拒绝"),
            ),
            listOf("id", "block_key"),
        ),
    ),
    ToolDef(
        "block_translate_item",
        "翻译**块已有的文本产物**（转写文本 transcript / OCR 文本 ocr_text / 字幕 subtitle 三选一为源），" +
            "与三级能力页该块「翻译」同一入口。block_key 取自正文媒体行的 `local://` 路径；" +
            "`source_kind` 必填（源产物不存在或为空会被拒绝，提示先转写/识别文字）；" +
            "产 translation 落块级产物表，不改动条目正文。异步入队：返回 queued + task_id，" +
            "产出稍后由 get_item 的 block_artifacts 字段读取。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "block_key" to prop("string", "正文媒体行的 local:// 路径，须逐字相等"),
                "source_kind" to prop("string", "源产物类型，必填", enum = BLOCK_SOURCE_KIND_ENUM),
                "target_lang" to prop(
                    "string",
                    "目标语言（BCP-47，如 en/ja）。省略=用 App 设置",
                ),
                "expected_version" to prop("integer", "可选乐观锁：读到的 version，不一致则拒绝"),
            ),
            listOf("id", "block_key", "source_kind"),
        ),
    ),
    ToolDef(
        "block_summarize_item",
        "用端侧大模型为**块的文本产物**（transcript / ocr_text）生成摘要，" +
            "与三级能力页该块「摘要」同一入口。block_key 取自正文媒体行的 `local://` 路径；" +
            "块上没有可摘要的文本产物会被拒绝（提示先转写/识别文字）。" +
            "产 summary 落块级产物表，不改动条目正文。异步入队：返回 queued + task_id，" +
            "产出稍后由 get_item 的 block_artifacts 字段读取。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "block_key" to prop("string", "正文媒体行的 local:// 路径，须逐字相等"),
                "expected_version" to prop("integer", "可选乐观锁：读到的 version，不一致则拒绝"),
            ),
            listOf("id", "block_key"),
        ),
    ),
    ToolDef(
        "block_extract_audio_item",
        "从**条目正文中的行内视频块**提取音轨（产 audio_file 产物，播放/导出/「以此继续处理」皆可为），" +
            "与三级能力页该块「提取音轨」同一入口。block_key 取自正文媒体行的 `local://` 路径；" +
            "非视频块（音频/图片）会被拒绝。异步入队：返回 queued + task_id，" +
            "产出稍后由 get_item 的 block_artifacts 字段读取。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "block_key" to prop("string", "正文视频媒体行的 local:// 路径，须逐字相等"),
                "expected_version" to prop("integer", "可选乐观锁：读到的 version，不一致则拒绝"),
            ),
            listOf("id", "block_key"),
        ),
    ),
    ToolDef(
        "ocr_item",
        "对图片条目执行端侧 OCR 文字识别（ML Kit，与手机端「识别文字」按钮同一入口）。" +
            "异步入队执行：本调用只返回入队结果（job_id），识别完成后文本并入 human_md，" +
            "随后 get_item 读取 human_md 字段（或 get_job_status 轮询进度）。" +
            "仅图片条目可用，非图片会被拒绝。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝",
                ),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "scan_barcode_item",
        "用端侧 ML Kit 扫描图片中的条码 / 二维码（与手机端「识别条码」按钮同一入口）。" +
            "异步入队执行：本调用只返回入队结果，[类型:值] 稍后落库到 facets，" +
            "随后用 get_item 读取 facets 字段。仅图片条目可用，非图片会被拒绝。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝",
                ),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "analyze_text_item",
        "用端侧离线 ML Kit 分析笔记正文（与手机端「分析文本」按钮同一入口）：" +
            "同时做语言识别（写 facets['语言']）与实体提取（日期 / 邮箱 / 电话 / 地址 / URL / 金额等，" +
            "写 facets['实体']，格式 [类型:值]）。异步入队执行：本调用只返回入队结果，" +
            "随后用 get_item 读取 facets 字段。仅笔记条目可用，非笔记会被拒绝。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝",
                ),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "summarize_item",
        "用端侧大模型为条目正文生成摘要（与手机端「摘要」按钮同一入口）。" +
            "异步入队执行：本调用只返回入队结果，摘要稍后落库，随后用 get_item 读取 summary 字段。" +
            "条目无正文（如未 OCR 的图片、未转写的音频）会被拒绝。摘要与原文并列存储，不覆盖原文。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "expected_version" to prop("integer", "可选乐观锁：你读取该条目时看到的 version"),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "extract_tags",
        "用端侧大模型从条目正文提取关键词，并入条目既有标签（不覆盖已有标签）。" +
            "与手机端「提取关键词」按钮同一入口。异步入队执行：本调用只返回入队结果，" +
            "标签稍后落库，随后用 get_item 读取 tags 字段。条目无正文会被拒绝。",
        schema(
            obj(
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "expected_version" to prop("integer", "可选乐观锁：你读取该条目时看到的 version"),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "ai_suggest_tags",
        "为条目即时建议标签：经 MCP sampling 反向请求宿主大模型返回，" +
            "纯只读——不落库、不入任务队列、不改条目。适合对话中即时拿建议；需要把标签" +
            "写入条目请用 extract_tags（异步入队落库）。Binder 路径走 `_async` + onEvent 终帧" +
            "（不阻塞 Binder 调用预算），HTTP 走 SSE 流；宿主不支持 sampling / 配额超限 /" +
            "超时会返回结构化 status（sampling_unavailable / sampling_quota_exceeded /" +
            " sampling_failed / no_content）而非报错。",
        schema(obj("id" to prop("string", "条目 uuid（list_items 返回）")), listOf("id")),
    ),
    ToolDef(
        "ai_summarize_now",
        "为条目即时生成中文摘要：经 MCP sampling 反向请求宿主大模型返回，" +
            "纯只读——不落库、不入任务队列、不改条目。结果供对话/UI 即时预览，「采用」落库由客户端" +
            "走 apply_ai_result（或详情页采用按钮）。与 ai_suggest_tags 同属即时消费族（instant 配额池）。" +
            "Binder 路径走 `_async` + onEvent 终帧（不阻塞 Binder 调用预算），HTTP 走 SSE 流；" +
            "宿主不支持 sampling / 配额超限 / 超时返回结构化 status（sampling_unavailable /" +
            " sampling_quota_exceeded / sampling_failed / no_content）而非报错。长文详摘要请走" +
            " summarize_item 异管线。",
        schema(obj("id" to prop("string", "条目 uuid（list_items 返回）")), listOf("id")),
    ),
    ToolDef(
        "claim_ai_task",
        "认领一条待远程处理的 AI 任务（AI 宿主 App 专用，ai-app-split.md §3.2）。" +
            "只认领大模型类任务（llm_summarize 摘要 / llm_tags 关键词 / block_summarize 块摘要 / " +
            "template_apply 模板处理）——" +
            "OCR、转写等轻量任务由本机处理，不出现在此。原子认领：成功则任务转 processing，" +
            "返回纯文本载荷（text 供推理；llm_tags 附 human_tags 既有标签；块任务附 block_key，" +
            "text 为块源产物文本）与 version 乐观锁；无任务返回 {\"status\":\"idle\"}。" +
            "认领后请每 5 秒调 touch_ai_task 心跳，完成后调 apply_ai_result 回写。",
        schema(obj()),
    ),
    ToolDef(
        "touch_ai_task",
        "认领任务的存活心跳（AI 宿主 App 专用）：刷新任务 updated_at，防止 30 秒" +
            "无心跳被僵尸回收重置为 pending。推理期间（含模型加载等待）应每 5 秒调用一次。" +
            "返回 exists=false 表示任务不存在（已被删除或回收）。",
        schema(obj("task_id" to prop("string", "claim_ai_task 返回的 task_id")), listOf("task_id")),
    ),
    ToolDef(
        "release_ai_task",
        "放弃认领（ai-app-split.md §3.12 Release 原语，2026-11-04 W4-A 增，AI 宿主 App 专用）：" +
            "宿主算力暂时不可用（如单执行槽冲突）时主动释放任务——任务立即回 pending 可被再次认领，" +
            "不等 30 秒僵尸回收。与 apply_ai_result(failed) 语义正交：Release = 任务可完成、宿主暂时没算力；" +
            "failed = 任务不可完成（毒丸防护）。返回 released=false 表示任务不在 processing 态（已被删除/回收/已终态）。",
        schema(obj("task_id" to prop("string", "claim_ai_task 返回的 task_id")), listOf("task_id")),
    ),
    ToolDef(
        "apply_ai_result",
        "回写认领任务的推理产出（AI 宿主 App 专用，ai-app-split.md §3.4），经 " +
            "ItemActionHandler 统一落库（与本机 AI 管线同一出口，乐观锁/打码/标签并集自动生效）。" +
            "产出二选一：summary_md（摘要，llm_summarize 与 block_summarize 用，块任务落块产物）" +
            "或 tags（llm_tags 用，传合并后的完整标签列表：既有 human_tags 并入新提取）。" +
            "note 填原因说明（无产出/降级时必填，会落任务队列对人与 AI 同读）。" +
            "返回最新条目快照；version 冲突返回 version_conflict，请重读条目后重试。",
        schema(
            obj(
                "task_id" to prop("string", "claim_ai_task 返回的 task_id"),
                "id" to prop("string", "条目 uuid"),
                "expected_version" to prop("integer", "可选乐观锁：claim 返回的 version"),
                "summary_md" to prop("string", "摘要产出（摘要/块摘要任务）"),
                "tags" to prop("array", "关键词任务：合并后的完整标签列表", items = obj("type" to "string")),
                "block_key" to prop("string", "块摘要任务：claim 返回的 block_key（条目级任务不传）"),
                "template_output" to prop(
                    "string",
                    "模板产出 Markdown（template_apply 任务回写，落 inbox_items.template_output）",
                ),
                "template_id" to prop("string", "产出所属模板 id（落 inbox_items.template_id）"),
                "note" to prop("string", "原因说明（无产出/降级时必填）"),
            ),
            listOf("task_id", "id"),
        ),
    ),
    ToolDef(
        "list_workspaces",
        "列出用户所有工作区（条目集合容器，对应手机端「工作区」tab）。" +
            "返回每个工作区的 id / name / createdAt。Vault 过滤对列表无影响（仅条目进工作区受 Vault 约束）。",
        schema(obj()),
    ),
    ToolDef(
        "create_workspace",
        "新建一个工作区（与手机端「新建工作区」同一入口）。返回新建工作区的 id 与 name。",
        schema(obj("name" to prop("string", "工作区名称，不能为空")), listOf("name")),
    ),
    ToolDef(
        "rename_workspace",
        "重命名工作区（与手机端同一入口）。",
        schema(
            obj(
                "workspace_id" to prop("string", "工作区 id（list_workspaces 返回）"),
                "name" to prop("string", "新名称，不能为空"),
            ),
            listOf("workspace_id", "name"),
        ),
    ),
    ToolDef(
        "delete_workspace",
        "删除工作区（关系记录随外键级联清理，条目本身不受影响）。" +
            "非空工作区会被拒绝：删除须人类在手机端长按工作区卡确认（明示条数），" +
            "AI 不可代删；空工作区可直接删。",
        schema(obj("workspace_id" to prop("string", "工作区 id（list_workspaces 返回）")), listOf("workspace_id")),
    ),
    ToolDef(
        "add_to_workspace",
        "把一条条目加入工作区（与手机端「加入工作区」同一入口）。" +
            "Vault 条目对 AI 不可见，加入时会被拒绝。重复加入幂等。返回条目最新快照。",
        schema(
            obj(
                "workspace_id" to prop("string", "工作区 id（list_workspaces 返回）"),
                "id" to prop("string", "条目 uuid（list_items 返回）"),
                "expected_version" to prop(
                    "integer",
                    "可选乐观锁：你读取该条目时看到的 version，不一致则拒绝",
                ),
            ),
            listOf("workspace_id", "id"),
        ),
    ),
    ToolDef(
        "remove_from_workspace",
        "把一条条目移出工作区（与手机端同一入口）。",
        schema(
            obj(
                "workspace_id" to prop("string", "工作区 id（list_workspaces 返回）"),
                "id" to prop("string", "条目 uuid（list_items 返回）"),
            ),
            listOf("workspace_id", "id"),
        ),
    ),
    ToolDef(
        "list_template",
        "列出内容生产模板（AI 托管，ai-template）。按 workspace_id 过滤（可选）。" +
            "返回 id/name/description/origin/version/updatedAt；body_md 经 goodshare://templates/{id} 资源单独读取。",
        schema(obj("workspace_id" to prop("string", "工作区 id（可选；缺省列全部）"))),
    ),
    ToolDef(
        "create_template",
        "新建内容生产模板（AI 托管）。body_md 为单一源：人类预览页渲染它、skill 文件从它派生；{{占位符}} 标记待填充位置。",
        schema(
            obj(
                "workspace_id" to prop("string", "所属工作区 id（list_workspaces 返回）"),
                "name" to prop("string", "模板名，不能为空"),
                "description" to prop("string", "模板用途说明（可选）"),
                "body_md" to prop("string", "模板骨架 markdown，{{占位符}} 标记待填充位置，不能为空"),
                "origin" to prop("string", "来源：'ai' / 'official' / 'user'（'user' 预留暂不开放），默认 'ai'"),
            ),
            listOf("workspace_id", "name", "body_md"),
        ),
    ),
    ToolDef(
        "update_template",
        "更新模板（白名单补丁 name/description/body_md + 乐观锁）。传 expected_version 做 CAS，冲突返回 version_conflict。",
        schema(
            obj(
                "id" to prop("string", "模板 id（list_template 返回）"),
                "name" to prop("string", "新名称（可选）"),
                "description" to prop("string", "新说明（可选）"),
                "body_md" to prop("string", "新骨架 markdown（可选）"),
                "expected_version" to prop("integer", "可选乐观锁：当前模板 version"),
            ),
            listOf("id"),
        ),
    ),
    ToolDef(
        "delete_template",
        "删除模板。不影响已产出的 template_output（松散关联，产出作归档保留）。",
        schema(obj("id" to prop("string", "模板 id（list_template 返回）")), listOf("id")),
    ),
)

/** tools/list 输出（每 schema 附加 annotations.readOnlyHint，ai-app-split.md §3.5）。 */
fun toolSchemas(): List<Map<String, Any?>> = TOOL_DEFS.map { t ->
    val m = linkedMapOf<String, Any?>(
        "name" to t.name,
        "description" to t.description,
        "inputSchema" to t.inputSchema,
    )
    m["annotations"] = linkedMapOf<String, Any?>(
        "readOnlyHint" to K_READ_ONLY_HINTS.contains(t.name),
    )
    // goodhub 海关 F1.9（thirdconnect.md §9）：PC 网关投影只收 `_meta.goodhub.visibility=="shared"`
    // 的工具，字段缺失/形状异常一律按私有 fail-closed——字段缺发即 44 工具零投影（T3.11 真机
    // 实测）。工具面即桌面 AI 消费本体，44 项统一 shared。**原生增量**（Dart face 无此字段），
    // 对照法 diff 以预期漂移豁免（mcp_schema_diff.py `_meta` 规则）。
    m["_meta"] = linkedMapOf<String, Any?>(
        "goodhub" to linkedMapOf<String, Any?>(
            "visibility" to "shared",
        ),
    )
    m
}

/** 工具名清单（44；对数钉子 = mcp_tools_test「工具清单共 44 个且不含 execute_action」）。 */
fun toolNames(): List<String> = TOOL_DEFS.map { it.name }
