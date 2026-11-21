package com.zzh.goodshare.core.model

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.io.StringReader

/** 工作区（2026-09-30）：条目集合容器，与条目**多对多**（lib/models/workspace.dart 逐字移植）。
 *
 *  SSOT：docs/project/ui-design.md §4.11（对应 mymind 的 Spaces）。
 *  与 facets（AI 产出属性，扁平）的区分：工作区是用户可建/可增删的**容器**；
 *  Vault 条目可进工作区，但外部列工作区内容仍受 is_vault=0 约束——不得成为隐私后门。 */
data class Workspace(val id: String, val name: String, val createdAt: Long) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "name" to name,
        "created_at" to createdAt,
    )

    companion object {
        fun fromMap(m: Map<String, Any?>): Workspace = Workspace(
            id = m["id"] as? String ?: "",
            name = m["name"] as? String ?: "",
            createdAt = (m["created_at"] as? Number)?.toLong() ?: 0L,
        )
    }
}

/** 内容生产模板（2026-10-14 v23，ai-template）：AI 托管的事实源（lib/models/template.dart 逐字移植）。
 *
 *  body_md 单一源双派生——人类视图渲染它、AI skill 文件从它派生；AI 经 MCP 建/改/删，
 *  人类端只读（管理权归 AI、有意不对称，ADR）。挂靠 workspace，外键级联清理。 */
data class Template(
    val id: String,
    val workspaceId: String,
    val name: String,
    val description: String?,
    val bodyMd: String,
    val origin: String = "ai",
    val version: Long = 0,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "workspace_id" to workspaceId,
        "name" to name,
        "description" to description,
        "body_md" to bodyMd,
        "origin" to origin,
        "version" to version,
        "created_at" to createdAt,
        "updated_at" to updatedAt,
    )

    companion object {
        fun fromMap(m: Map<String, Any?>): Template = Template(
            id = m["id"] as? String ?: "",
            workspaceId = m["workspace_id"] as? String ?: "",
            name = m["name"] as? String ?: "",
            description = m["description"] as? String?,
            bodyMd = m["body_md"] as? String ?: "",
            origin = m["origin"] as? String ?: "ai",
            version = (m["version"] as? Number)?.toLong() ?: 0L,
            createdAt = (m["created_at"] as? Number)?.toLong() ?: 0L,
            updatedAt = (m["updated_at"] as? Number)?.toLong() ?: 0L,
        )
    }
}

/** Dart jsonEncode/jsonDecode 字节级对齐 codec（T1.3 裁决：gson + disableHtmlEscaping）。 */
object DartJson {
    private val gson = GsonBuilder().disableHtmlEscaping().create()
    private val prettyGson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()

    /** jsonEncode 对齐：紧凑、键序=插入序（LinkedHashMap）、中文与 HTML 字符不转义。 */
    fun encode(src: Any?): String = gson.toJson(src)

    /** jsonDecode 对齐：严格模式（Dart FormatException 口径——宽松输入按坏 JSON 走 catch 兜底）。 */
    fun decodeStrict(s: String): JsonElement {
        val reader = JsonReader(StringReader(s))
        reader.isLenient = false
        return JsonParser.parseReader(reader)
    }

    /** JsonEncoder.withIndent('  ') 对齐（machine_json 美化展示用；纯展示面，不做字节契约）。 */
    fun pretty(src: JsonElement): String = prettyGson.toJson(src)
}
