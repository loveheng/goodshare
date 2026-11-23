package com.zzh.goodshare.core.composer

/** 速记便签组装 codec（note_composer.dart 镜像；SSOT：docs/design/rich-text-media.md §2
 *  + ui-design §4.6）：把「文本段 + 行内媒体段」混合的输入转成可入库的 human_md。
 *  - 媒体段序列化为标准 Markdown 媒体行（三出口护栏全部继承：parse 进得来、serialize
 *    出得去、blockToPlain 降级可读；MCP get_item 契约零改动）；
 *  - alt/label 保持原话（规则层禁类型前缀注入），默认 label 也走构造方，往返幂等；
 *  - 含媒体便签豁免合并窗口（2026-09-30 用户拍板）：合并链只对纯文本成立。 */

/** 是否含媒体段（决定保存路由：豁免合并窗口）。 */
fun noteHasMedia(segments: List<NoteSegment>): Boolean =
    segments.any { it !is NoteTextSegment }

/** 条目标题（2026-10-03 拍板「标题独立，与 md 无关」）：取用户写的**第一个一级标题行**
 *  （`# 标题`，跨段按序扫描；`## ` 二级不算）；**保留行内标记**原文——标题文本是
 *  一级标题行原文，不在此处剥壳。剥壳/样式由渲染层按消费面各自决定（口径不同源是
 *  有意设计非漂移）。没有一级标题返回 null（速记保存不写 human_title，详情页落
 *  「笔记时间」时间标题口径）。 */
fun noteTitleOf(segments: List<NoteSegment>): String? {
    for (s in segments) {
        if (s !is NoteTextSegment) continue
        for (line in s.text.split("\n")) {
            val m = Regex("^#\\s+(.+)$").find(line.trim())
            if (m != null) {
                val title = m.groupValues[1].trim()
                if (title.isNotEmpty()) return title
            }
        }
    }
    return null
}

/** 序列化为 human_md：段与段以空行分隔（媒体行必须整行独立，rich-text-media.md §2）。
 *  [todoMode]：开 = 文本段逐行转 `- [ ]` 待办（便利贴待办模式既有语义，空行跳过）；
 *  媒体段不参与转换。全空返回空串，调用方按「内容为空」处理。 */
fun serializeNoteMd(segments: List<NoteSegment>, todoMode: Boolean = false): String {
    val parts = mutableListOf<String>()
    for (s in segments) {
        when (s) {
            is NoteTextSegment -> {
                if (todoMode) {
                    val todos = s.text.split("\n")
                        .filter { it.trim().isNotEmpty() }
                        .map { "- [ ] ${it.trim()}" }
                    if (todos.isNotEmpty()) parts.add(todos.joinToString("\n"))
                } else if (s.text.trim().isNotEmpty()) {
                    parts.add(s.text.trim())
                }
            }
            is NoteImageSegment -> if (s.path.isNotEmpty()) parts.add("![${escapeAlt(s.alt)}](${s.path})")
            is NoteAudioSegment -> if (s.path.isNotEmpty()) parts.add("[${escapeAlt(s.label)}](${s.path})")
            is NoteVideoSegment -> if (s.path.isNotEmpty()) parts.add("[${escapeAlt(s.label)}](${s.path})")
        }
    }
    return parts.joinToString("\n\n")
}

/** alt/label 走行内字面转义（与规则层 serializeInline 的 `\X` 口径一致），防 `]`/`\`
 *  破坏媒体行结构；url 为 local:// 相对标记不含括号，原样透传。 */
private fun escapeAlt(raw: String): String =
    Regex("[\\[\\]\\\\]").replace(raw) { "\\" + it.value }

/** [escapeAlt] 的逆：`\X` → `X`（X ∈ [ ] \）。 */
private fun unescapeAlt(raw: String): String =
    Regex("\\\\([\\[\\]\\\\])").replace(raw) { it.groupValues[1] }

/** `![alt](local://…)` 或 `[label](local://…)` 整行匹配（alt/label 允许 `\X` 转义的 `]`；
 *  url 无空白——本地相对标记不含空格）。 */
private val localMediaLine = Regex("^(!?)\\[((?:[^\\\\\\]]|\\\\.)*)\\]\\((local://\\S+)\\)\$")

/** human_md → 作曲器草稿行（编辑器统一 2026-10-03：详情已有条目 → 段序列）。
 *  已知结构处置（用户拍板「字面文本保留」）：
 *  - `local://` 媒体行 → 媒体段行（`['i'/'a'/'v', url, label?]`，alt/label 反转义随行）；
 *  - 文本块（含 `# ` 标题、行内样式）→ `['t', 原文]`——编辑器 seedTextTruth 恢复
 *    所见即所得，序列化时逆变换回写；
 *  - 其余结构（列表/引用/代码块/外链图片行等，段模型不认识）→ 整块**字面保留**为
 *    文本段，保存原样回写，查看态渲染不受影响。 */
fun noteMdToDraftRows(md: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    for (chunk0 in md.split(Regex("\\n[ \\t]*\\n"))) {
        val chunk = chunk0.trim()
        if (chunk.isEmpty()) continue
        rows.add(mediaLineRow(chunk) ?: listOf("t", chunk))
    }
    return rows
}

/** 单行且整体是 `local://` 媒体行 → 媒体段行；否则 null（文本段）。
 *  非本地 url（http 图片/链接行等）不认——字面保留，防误吞用户文本；
 *  音/视频按后缀分类（不可读后缀归视频占位卡）。 */
private fun mediaLineRow(chunk: String): List<String>? {
    if (chunk.contains("\n")) return null // 媒体行必须整行独立（单行块）
    val m = localMediaLine.find(chunk) ?: return null
    val isImage = m.groupValues[1] == "!"
    val url = m.groupValues[3]
    val text = unescapeAlt(m.groupValues[2])
    if (isImage) {
        return if (text.isNotEmpty()) listOf("i", url, text) else listOf("i", url)
    }
    val suffix = com.zzh.goodshare.core.markdown.classifyMediaUrl(url)
    val kind = if (suffix == com.zzh.goodshare.core.markdown.MediaSuffix.audioPlayable ||
        suffix == com.zzh.goodshare.core.markdown.MediaSuffix.audioDegrade
    ) {
        "a"
    } else {
        "v"
    }
    return if (text.isNotEmpty()) listOf(kind, url, text) else listOf(kind, url)
}
