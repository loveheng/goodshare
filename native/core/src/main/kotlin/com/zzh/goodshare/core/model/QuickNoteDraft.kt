package com.zzh.goodshare.core.model

/** 速记条草稿 payload（quick-note-draft.md §2.1，lib/models/draft_store.dart 逐字移植）：
 *  段序列 + 标签 + 待办模式 + 面板展开态。编解码收口在本类——UI 层禁内联编解码（R2 硬规则）。
 *  段行编码：['t',文本] / ['i',图url] / ['a',音url] / ['v',视频url]，第 3 位可选=媒体 alt/label。 */
data class QuickNoteDraft(
    val segs: List<List<String>>,
    val tags: List<String> = emptyList(),
    val todo: Boolean = false,
    val expanded: Boolean = false,
    /** 格式面板开合（2026-11-24 增补：进程被杀重开面板状态幸存；缺省 false 向后兼容旧 payload）。 */
    val panelOpen: Boolean = false,
) {
    /** panelOpen 仅真值出键：字节级金样对旧 payload 稳定（false 缺省=旧格式同构）。 */
    fun encode(): String = DartJson.encode(
        linkedMapOf<String, Any?>(
            "segs" to segs,
            "tags" to tags,
            "todo" to todo,
            "expanded" to expanded,
        ).also { if (panelOpen) it["panelOpen"] = true }
    )

    companion object {
        /** 严格字符串取值（Dart `as String` 对位——数值 primitive 的 gson asString 会静默给字串，
         *  与 Dart cast 抛错行为不一致，此处显式抛走 catch 兜底）。 */
        private fun strictString(e: com.google.gson.JsonElement): String {
            if (e.isJsonPrimitive && e.asJsonPrimitive.isString) return e.asString
            throw IllegalArgumentException("non-string json element")
        }

        /** 损坏（非 Map / 类型漂移）返回 null，调用方按降级处理（不阻断书写）。 */
        fun tryDecode(raw: String): QuickNoteDraft? = try {
            val json = DartJson.decodeStrict(raw)
            if (!json.isJsonObject) null
            else {
                val o = json.asJsonObject
                val segs = (o.get("segs")?.takeIf { it.isJsonArray }?.asJsonArray ?: com.google.gson.JsonArray())
                    .filter { it.isJsonArray }
                    .map { row ->
                        val r = row.asJsonArray
                        val out = mutableListOf(strictString(r[0]))
                        if (r.size() > 1) out.add(strictString(r[1]))
                        if (r.size() > 2) out.add(strictString(r[2]))
                        out
                    }
                val tags = (o.get("tags")?.takeIf { it.isJsonArray }?.asJsonArray ?: com.google.gson.JsonArray())
                    .mapNotNull { e -> if (e.isJsonPrimitive && e.asJsonPrimitive.isString) e.asString else null }
                QuickNoteDraft(
                    segs = segs,
                    tags = tags,
                    todo = o.get("todo")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                    expanded = o.get("expanded")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                    panelOpen = o.get("panelOpen")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
