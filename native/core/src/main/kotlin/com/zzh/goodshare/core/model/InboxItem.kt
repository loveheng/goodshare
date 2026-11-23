package com.zzh.goodshare.core.model

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.zzh.goodshare.core.markdown.RichTextNative

/** 收集条目：分享进来的「好东西」统一数据模型（lib/models/item.dart 逐字移植）。
 *  三层结构（PRD §5.3）：raw_content 原始层 → human_md 人类态 / machine_json 机器态。
 *
 *  preview getter 已随 E4/T4.1 落装（T3.3 UNCERTAIN 的 preview 通道：rich_text 同库同函数）。 */
class InboxItem(
    val id: String? = null,
    val itemType: String,
    val sourceType: String? = null,
    val sourceApp: String? = null,
    val rawContent: String? = null,
    val rawFilePath: String? = null,
    val humanTitle: String? = null,
    val humanTldr: String? = null,
    val humanMd: String? = null,
    val humanMdBaseline: String? = null,
    val machineJson: String? = null,
    val translatedMd: String? = null,
    val translateLang: String? = null,
    val summaryMd: String? = null,
    val summaryAnchor: String? = null,
    val templateOutput: String? = null,
    val templateId: String? = null,
    val templateOutputAnchor: String? = null,
    val clipsJson: String? = null,
    val inspirationMd: String? = null,
    val docMetaJson: String? = null,
    val attachState: String = ATTACH_OWNED,
    val aspectRatio: Double? = null,
    val mediaDurationMs: Long? = null,
    val pinnedAt: Long? = null,
    val tags: List<String> = emptyList(),
    val facets: Map<String, List<String>>? = null,
    val author: String = AUTHOR_HUMAN,
    val aiVisible: Boolean = false,
    val aiEditable: Boolean = false,
    val aiProcess: Boolean = false,
    val isVault: Boolean = false,
    val isProcessed: Int = 0,
    val collectMode: String = MODE_SCATTER,
    val appendix: List<AppendixEntry> = emptyList(),
    val editLocked: Boolean = false,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val todoState: List<TodoMark> = emptyList(),
    val createdAt: Long,
    val version: Long = 0,
) {
    val isPinned: Boolean get() = pinnedAt != null
    val isImage: Boolean get() = itemType == TYPE_IMAGE
    val hasAttachment: Boolean get() = !rawFilePath.isNullOrEmpty()

    /** 列表卡预览文本（lib/models/item.dart preview 逐字移植）：标题 plain > tldr 原样 >
     *  正文 plain；媒体占位符不进预览（[图片]/[视频: x] 残留成噪音），空白折叠单行，
     *  >120 字截断加省略号。 */
    val preview: String
        get() {
            val base = when {
                !humanTitle.isNullOrEmpty() -> RichTextNative.titleToPlain(humanTitle)
                !humanTldr.isNullOrEmpty() -> humanTldr
                else -> RichTextNative.markdownToPlain(rawContent ?: "")
            }
            val oneLine = base
                .replace(Regex("\\[(?:图片|视频)(?::[^\\]]*)?\\]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            return if (oneLine.length > 120) oneLine.substring(0, 120) + "…" else oneLine
        }

    /** 详情正文：人类态优先，缺省回退原文。 */
    val bodyText: String get() = if (!humanMd.isNullOrEmpty()) humanMd else (rawContent ?: "")

    /** 是否引用原件（未复制）——app 不持有，原件失效即不可访问。 */
    val isRef: Boolean get() = attachState == ATTACH_REF

    /** AI 写回会话态（ai-writeback-revert §4）：idle/pending/restored，存于 doc_meta_json。 */
    val aiSessionState: String? get() = docMeta?.get("ai_session_state") as? String

    /** 归一化元信息（坏 JSON 返回 null，不抛——防御与 facets 同口径）。 */
    val docMeta: Map<String, Any?>? get() {
        val raw = docMetaJson ?: return null
        if (raw.isEmpty()) return null
        return try {
            val decoded = DartJson.decodeStrict(raw)
            if (decoded.isJsonObject) jsonValueOf(decoded) as? Map<String, Any?> else null
        } catch (_: Exception) {
            null
        }
    }

    /** 是否已有译文（详情页「译文」区与 MCP 回传的显隐依据）。 */
    val hasTranslation: Boolean get() = !translatedMd.isNullOrEmpty() && translatedMd.trim().isNotEmpty()

    /** 摘要是否可能过期（v22 版本锚判定）：有摘要但锚缺失（存量，未知）或锚失配（正文已变）。
     *  锚一致或无摘要 = false。 */
    val isSummaryStale: Boolean get() {
        val s = summaryMd?.trim() ?: ""
        if (s.isEmpty()) return false
        val anchor = summaryAnchor ?: return true // 存量摘要无锚：按可能过期保守处理
        return anchor != bodyMd5(humanMd)
    }

    /** 模板产出是否可能过期（v23 版本锚判定，同 isSummaryStale 口径）。 */
    val isTemplateOutputStale: Boolean get() {
        val s = templateOutput?.trim() ?: ""
        if (s.isEmpty()) return false
        val anchor = templateOutputAnchor ?: return true // 存量产出无锚：保守处理
        return anchor != bodyMd5(humanMd)
    }

    /** 机器态美化 JSON：machine_json 空/缺为 null；坏 JSON 原样透出不抛（R2-ui-json-codec）。 */
    val machineJsonPretty: String? get() {
        val raw = machineJson ?: return null
        if (raw.isEmpty()) return null
        return try {
            DartJson.pretty(DartJson.decodeStrict(raw))
        } catch (_: Exception) {
            raw
        }
    }

    /** toMap（db 行写出；条件键/布尔位/JSON 列编码逐字对齐 Dart——字节契约面）。 */
    fun toMap(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>()
        if (id != null) m["id"] = id
        m["item_type"] = itemType
        m["source_type"] = sourceType
        m["source_app"] = sourceApp
        m["raw_content"] = rawContent
        m["raw_file_path"] = rawFilePath
        m["human_title"] = humanTitle
        m["human_tldr"] = humanTldr
        m["human_md"] = humanMd
        m["human_md_baseline"] = humanMdBaseline
        m["machine_json"] = machineJson
        m["translated_md"] = translatedMd
        m["translate_lang"] = translateLang
        m["summary_md"] = summaryMd
        m["summary_anchor"] = summaryAnchor
        m["template_output"] = templateOutput
        m["template_id"] = templateId
        m["template_output_anchor"] = templateOutputAnchor
        m["clips_json"] = clipsJson
        m["inspiration_md"] = inspirationMd
        if (docMetaJson != null) m["doc_meta_json"] = docMetaJson
        m["attach_state"] = attachState
        m["aspect_ratio"] = aspectRatio
        m["media_duration_ms"] = mediaDurationMs
        m["pinned_at"] = pinnedAt
        m["tags"] = DartJson.encode(tags)
        m["facets_json"] = facets?.let { DartJson.encode(it) }
        m["is_vault"] = if (isVault) 1 else 0
        m["author"] = author
        m["ai_visible"] = if (aiVisible) 1 else 0
        m["ai_editable"] = if (aiEditable) 1 else 0
        m["ai_process"] = if (aiProcess) 1 else 0
        m["is_processed"] = isProcessed
        m["collect_mode"] = collectMode
        m["appendix_json"] = if (appendix.isEmpty()) null else DartJson.encode(appendix.map { it.toJson() })
        m["edit_locked"] = if (editLocked) 1 else 0
        m["is_deleted"] = if (isDeleted) 1 else 0
        if (deletedAt != null) m["deleted_at"] = deletedAt
        m["todo_state_json"] = if (todoState.isEmpty()) null else DartJson.encode(todoState.map { it.toJson() })
        m["created_at"] = createdAt
        m["version"] = version
        return m
    }

    /** copyWith（Dart 逐参对位；null 语义=不改动）。 */
    fun copyWith(
        id: String? = null,
        itemType: String? = null,
        sourceType: String? = null,
        sourceApp: String? = null,
        rawContent: String? = null,
        rawFilePath: String? = null,
        humanTitle: String? = null,
        humanTldr: String? = null,
        humanMd: String? = null,
        humanMdBaseline: String? = null,
        machineJson: String? = null,
        translatedMd: String? = null,
        translateLang: String? = null,
        summaryMd: String? = null,
        summaryAnchor: String? = null,
        templateOutput: String? = null,
        templateId: String? = null,
        templateOutputAnchor: String? = null,
        clipsJson: String? = null,
        docMetaJson: String? = null,
        attachState: String? = null,
        aspectRatio: Double? = null,
        mediaDurationMs: Long? = null,
        tags: List<String>? = null,
        facets: Map<String, List<String>>? = null,
        author: String? = null,
        aiVisible: Boolean? = null,
        aiEditable: Boolean? = null,
        aiProcess: Boolean? = null,
        isVault: Boolean? = null,
        isProcessed: Int? = null,
        collectMode: String? = null,
        appendix: List<AppendixEntry>? = null,
        editLocked: Boolean? = null,
        isDeleted: Boolean? = null,
        deletedAt: Long? = null,
        todoState: List<TodoMark>? = null,
        createdAt: Long? = null,
        version: Long? = null,
    ) = InboxItem(
        id = id ?: this.id,
        // inspirationMd/pinnedAt 不进 copyWith 参数面（Dart 同款 omission）——恒保留原值
        inspirationMd = this.inspirationMd,
        pinnedAt = this.pinnedAt,
        itemType = itemType ?: this.itemType,
        sourceType = sourceType ?: this.sourceType,
        sourceApp = sourceApp ?: this.sourceApp,
        rawContent = rawContent ?: this.rawContent,
        rawFilePath = rawFilePath ?: this.rawFilePath,
        humanTitle = humanTitle ?: this.humanTitle,
        humanTldr = humanTldr ?: this.humanTldr,
        humanMd = humanMd ?: this.humanMd,
        humanMdBaseline = humanMdBaseline ?: this.humanMdBaseline,
        machineJson = machineJson ?: this.machineJson,
        translatedMd = translatedMd ?: this.translatedMd,
        translateLang = translateLang ?: this.translateLang,
        summaryMd = summaryMd ?: this.summaryMd,
        summaryAnchor = summaryAnchor ?: this.summaryAnchor,
        templateOutput = templateOutput ?: this.templateOutput,
        templateId = templateId ?: this.templateId,
        templateOutputAnchor = templateOutputAnchor ?: this.templateOutputAnchor,
        clipsJson = clipsJson ?: this.clipsJson,
        docMetaJson = docMetaJson ?: this.docMetaJson,
        attachState = attachState ?: this.attachState,
        aspectRatio = aspectRatio ?: this.aspectRatio,
        mediaDurationMs = mediaDurationMs ?: this.mediaDurationMs,
        tags = tags ?: this.tags,
        facets = facets ?: this.facets,
        author = author ?: this.author,
        aiVisible = aiVisible ?: this.aiVisible,
        aiEditable = aiEditable ?: this.aiEditable,
        aiProcess = aiProcess ?: this.aiProcess,
        isVault = isVault ?: this.isVault,
        isProcessed = isProcessed ?: this.isProcessed,
        collectMode = collectMode ?: this.collectMode,
        appendix = appendix ?: this.appendix,
        editLocked = editLocked ?: this.editLocked,
        isDeleted = isDeleted ?: this.isDeleted,
        deletedAt = deletedAt ?: this.deletedAt,
        todoState = todoState ?: this.todoState,
        createdAt = createdAt ?: this.createdAt,
        version = version ?: this.version,
    )

    companion object {
        // item_type canonical 枚举（PRD §5.3；AI 可重分类，'health' 随健康接入 V3 引入）
        const val TYPE_NOTE = "note"
        const val TYPE_URL = "url"
        const val TYPE_IMAGE = "image"
        const val TYPE_VIDEO = "video"
        const val TYPE_AUDIO = "audio"
        const val TYPE_CHATLOG = "chatlog"
        const val TYPE_DOCUMENT = "document"
        val ALL_TYPES = listOf(TYPE_NOTE, TYPE_URL, TYPE_IMAGE, TYPE_VIDEO, TYPE_AUDIO, TYPE_CHATLOG, TYPE_DOCUMENT)

        // collect_mode（设计 §4.9：文本收集合并 / 分散）
        const val MODE_SCATTER = "scatter"
        const val MODE_MERGE = "merge"

        // attach_state（2026-09-30 引用模式，content-pipeline §7）
        const val ATTACH_REF = "ref"
        const val ATTACH_OWNED = "owned"
        const val ATTACH_LOST = "lost"

        // author 作者身份（ai-visibility v20）：人类收集 / AI 建条 / 端侧管线回写
        const val AUTHOR_HUMAN = "human"
        const val AUTHOR_AI = "ai"
        const val AUTHOR_PIPELINE = "pipeline"

        /** 正文指纹单一出处（instant-ai-sampling.md P1-1）：供 summary/template 版本锚复用。
         *  纪律：只能从 [humanMd] 直接算，不经编辑器/文件读回/JSON 中转（换行规范化=字节级漂移=假失配）。 */
        fun bodyMd5(humanMd: String?): String {
            val md = java.security.MessageDigest.getInstance("MD5")
            val bytes = (humanMd ?: "").toByteArray(Charsets.UTF_8)
            return md.digest(bytes).joinToString("") { "%02x".format(it) }
        }

        /** RFC 4122 v4 形状的 uuid。不引第三方依赖（项目规约：新依赖须显式确认）。 */
        fun newId(): String {
            val rnd = java.security.SecureRandom()
            val b = ByteArray(16)
            rnd.nextBytes(b)
            b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
            b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
            val h = b.joinToString("") { "%02x".format(it) }
            return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-" +
                "${h.substring(16, 20)}-${h.substring(20)}"
        }

        /** JSON 树 → JVM 值（Dart jsonDecode 动态值对位：Map→LinkedHashMap、数组→List、数值→Long）。 */
        fun jsonValueOf(e: JsonElement): Any? = when {
            e.isJsonNull -> null
            e.isJsonObject -> {
                val out = linkedMapOf<String, Any?>()
                for ((k, v) in e.asJsonObject.entrySet()) out[k] = jsonValueOf(v)
                out
            }
            e.isJsonArray -> e.asJsonArray.map { jsonValueOf(it) }
            else -> {
                val p = e.asJsonPrimitive
                if (p.isBoolean) p.asBoolean
                else if (p.isNumber) p.asLong
                else p.asString
            }
        }

        fun entryMap(o: JsonObject): Map<String, Any?> {
            val out = linkedMapOf<String, Any?>()
            for ((k, v) in o.entrySet()) out[k] = jsonValueOf(v)
            return out
        }

        private fun <T> listOfModel(v: Any?, from: (Map<String, Any?>) -> T): List<T> {
            if (v !is String || v.isEmpty()) return emptyList()
            return try {
                val raw = DartJson.decodeStrict(v)
                if (raw.isJsonArray) raw.asJsonArray.mapNotNull { e ->
                    if (e.isJsonObject) from(entryMap(e.asJsonObject)) else null
                } else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun tagsOf(v: Any?): List<String> {
            if (v !is String || v.isEmpty()) return emptyList()
            return try {
                val raw = DartJson.decodeStrict(v)
                if (raw.isJsonArray) raw.asJsonArray.mapNotNull { e ->
                    if (e.isJsonPrimitive && e.asJsonPrimitive.isString) e.asString else null
                } else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun facetsOf(v: Any?): Map<String, List<String>>? {
            if (v !is String || v.isEmpty()) return null
            return try {
                val raw = DartJson.decodeStrict(v)
                if (raw.isJsonObject) {
                    val out = linkedMapOf<String, List<String>>()
                    for ((k, value) in raw.asJsonObject.entrySet()) {
                        if (value.isJsonArray) {
                            out[k] = value.asJsonArray.mapNotNull { e ->
                                if (e.isJsonPrimitive && e.asJsonPrimitive.isString) e.asString else null
                            }
                        }
                    }
                    out
                } else null
            } catch (_: Exception) {
                null
            }
        }

        /** fromMap（db 行/桥线 MCP JSON 双形态入；缺省兜底逐字对齐 Dart）。 */
        fun fromMap(map: Map<String, Any?>): InboxItem = InboxItem(
            id = map["id"] as? String,
            itemType = map["item_type"] as? String ?: TYPE_NOTE,
            sourceType = map["source_type"] as? String,
            sourceApp = map["source_app"] as? String,
            rawContent = map["raw_content"] as? String,
            rawFilePath = map["raw_file_path"] as? String,
            humanTitle = map["human_title"] as? String,
            humanTldr = map["human_tldr"] as? String,
            humanMd = map["human_md"] as? String,
            humanMdBaseline = map["human_md_baseline"] as? String,
            machineJson = map["machine_json"] as? String,
            translatedMd = map["translated_md"] as? String,
            translateLang = map["translate_lang"] as? String,
            summaryMd = map["summary_md"] as? String,
            summaryAnchor = map["summary_anchor"] as? String,
            templateOutput = map["template_output"] as? String,
            templateId = map["template_id"] as? String,
            templateOutputAnchor = map["template_output_anchor"] as? String,
            clipsJson = map["clips_json"] as? String,
            inspirationMd = map["inspiration_md"] as? String,
            docMetaJson = map["doc_meta_json"] as? String,
            attachState = map["attach_state"] as? String ?: ATTACH_OWNED,
            aspectRatio = (map["aspect_ratio"] as? Number)?.toDouble(),
            mediaDurationMs = (map["media_duration_ms"] as? Number)?.toLong(),
            pinnedAt = (map["pinned_at"] as? Number)?.toLong(),
            tags = tagsOf(map["tags"]),
            facets = facetsOf(map["facets_json"]),
            isVault = ((map["is_vault"] as? Number)?.toInt() ?: 0) == 1,
            author = map["author"] as? String ?: AUTHOR_HUMAN,
            aiVisible = ((map["ai_visible"] as? Number)?.toInt() ?: 0) == 1,
            aiEditable = ((map["ai_editable"] as? Number)?.toInt() ?: 0) == 1,
            aiProcess = ((map["ai_process"] as? Number)?.toInt() ?: 0) == 1,
            isProcessed = (map["is_processed"] as? Number)?.toInt() ?: 0,
            collectMode = map["collect_mode"] as? String ?: MODE_SCATTER,
            appendix = listOfModel(map["appendix_json"], AppendixEntry.Companion::fromMap),
            editLocked = ((map["edit_locked"] as? Number)?.toInt() ?: 0) == 1,
            isDeleted = ((map["is_deleted"] as? Number)?.toInt() ?: 0) == 1,
            deletedAt = (map["deleted_at"] as? Number)?.toLong(),
            todoState = listOfModel(map["todo_state_json"], TodoMark.Companion::fromMap),
            createdAt = (map["created_at"] as? Number)?.toLong() ?: 0L,
            version = (map["version"] as? Number)?.toLong() ?: 0L,
        )
    }
}

/** 段级附加记录（appendix_json）。两种用途同构：合并模式各段 + 速记混合录入（2026-09-29）。 */
data class AppendixEntry(
    val ts: Long,
    val text: String,
    val source: String? = null,
    val path: String? = null,
) {
    val isVoice: Boolean get() = source == K_SEGMENT_VOICE

    /** toJson：条件键（source/path 非空才落键）逐字对齐。 */
    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>()
        m["ts"] = ts
        m["text"] = text
        if (source != null) m["source"] = source
        if (path != null) m["path"] = path
        return m
    }

    companion object {
        fun fromMap(j: Map<String, Any?>): AppendixEntry = AppendixEntry(
            ts = (j["ts"] as? Number)?.toLong() ?: 0L,
            text = j["text"] as? String ?: "",
            source = j["source"] as? String,
            path = j["path"] as? String,
        )
    }
}

/** 速记段来源标记（与合并模式的「来源 App」取值区分）。 */
const val K_SEGMENT_TEXT = "text"
const val K_SEGMENT_VOICE = "voice"

/** 待办勾选状态（todo_state_json）：按 human_md 待办行内容 hash 关联，不回写 human_md；
 *  AI 重构后按 hash 重挂、失效项丢弃。 */
data class TodoMark(
    val hash: String,
    val done: Boolean,
    val ts: Long?,
) {
    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>()
        m["hash"] = hash
        m["done"] = done
        if (ts != null) m["ts"] = ts
        return m
    }

    companion object {
        /** 勾选关联键（2026-10-05 定口径）：待办行纯文本的 FNV-1a 32 位 hex。
         *  约束：按内容寻址不掺行号（重排不丢勾选）；改文即新条目；禁用平台 hashCode（Dart 按进程随机化）。 */
        fun hashOf(text: String): String {
            var h = 0x811c9dc5L
            for (code in text.trim().toCharArray()) {
                h = h xor code.code.toLong()
                h = (h * 0x01000193L) and 0xFFFFFFFFL
            }
            return h.toString(16).padStart(8, '0')
        }

        fun fromMap(j: Map<String, Any?>): TodoMark = TodoMark(
            hash = j["hash"] as? String ?: "",
            done = j["done"] as? Boolean ?: false,
            ts = (j["ts"] as? Number)?.toLong(),
        )
    }
}
