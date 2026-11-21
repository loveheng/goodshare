package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.model.InboxItem

/** machine_json 领域 Schema 强校验（PRD §7：update_item 的 machine_json 落库前须通过
 *  对应领域 Schema 校验，失败整单拒写——2026-09-27 D4 决策；lib/action/machine_json_validator.dart 逐字）。
 *  V2 截图解析扩展新 Schema 时在此登记。 */
val machineJsonSchemas: Map<String, Set<String>> = linkedMapOf(
    "invoice.v1" to setOf("amount", "date", "merchant"), // V2 §4：amount/date/merchant/tax/items
    "contact.v1" to setOf("name", "phone"), // V2 §4：name/phone/org/title
    "event.v1" to setOf("when"), // V2 §4：when/where/attendees/action_items
    "health_record.v1" to setOf("date", "metrics"), // V3 §4 健康接入复用
    "og.v1" to emptySet(), // OG 页面元数据（rich-text-component.md §6.1 V2）：只验 schema 形态
    "color.v1" to setOf("hex"), // 图片主色（§6.1 V3）：palette_generator 摄入 Job 产出
)

/** 校验 machine_json 原文。返回 null 表示通过，否则返回可展示的拒绝原因。 */
fun validateMachineJson(raw: String?): String? {
    if (raw == null || raw.trim().isEmpty()) return "machine_json 不能为空"
    val decoded = try {
        DartJson.decodeStrict(raw)
    } catch (e: Exception) {
        return "machine_json 不是合法 JSON：${e.message ?: "解析失败"}"
    }
    if (!decoded.isJsonObject) return "machine_json 顶层必须是对象"
    val map = InboxItem.entryMap(decoded.asJsonObject)
    val schema = map["schema"]
    if (schema !is String || !machineJsonSchemas.containsKey(schema)) {
        return "未知或缺失 schema 字段（已知：${machineJsonSchemas.keys.joinToString(", ")}）"
    }
    val missing = machineJsonSchemas[schema]!!.filter { map[it] == null }
    if (missing.isNotEmpty()) {
        return "$schema 缺少必填字段：${missing.joinToString(", ")}"
    }
    return null
}
