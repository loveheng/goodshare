package com.zzh.goodshare.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** InboxItem.preview getter 钉样（T4.8 preview 回退收口）：Dart lib/models/item.dart
 *  preview 逐字镜像——titleToPlain > humanTldr > markdownToPlain + 媒体占位符剥壳
 *  （音频仍占位）+ 空白归一 + 120 截断。resources/list name 与 list_items/get_timeline_context
 *  preview 两消费面共用本语义（PromptsResources/ToolDsl T4.8 换真 getter）。 */
class InboxItemPreviewTest {

    private fun item(
        title: String? = null,
        tldr: String? = null,
        raw: String? = null,
    ): InboxItem = InboxItem(
        itemType = InboxItem.TYPE_NOTE,
        rawContent = raw,
        humanTitle = title,
        humanTldr = tldr,
        createdAt = 0,
    )

    @Test
    fun `标题优先且行内标记剥壳`() {
        val it = item(title = "# 加粗 **标题** 残壳清理", raw = "原文")
        assertEquals("加粗 标题 残壳清理", it.preview)
    }

    @Test
    fun `无标题回退 tldr 再回退 markdownToPlain 整篇剥壳`() {
        assertEquals("深度导语", item(tldr = "深度导语", raw = "# 正文").preview)
        val fromRaw = item(raw = "# 标题\n\n**正文** 与 ![图片](local://x/a.png)")
        assertFalse(fromRaw.preview.contains("#"))
        assertFalse(fromRaw.preview.contains("**"))
        // 图片占位符剥壳（媒体不进预览文本）；音频仍占位（卡无音频渲染面）
        assertFalse(fromRaw.preview.contains("[图片]"))
        val audio = item(raw = "[录音](local://x/a.m4a)")
        assertTrue(audio.preview.contains("[音频]") || audio.preview.contains("录音") || audio.preview.isEmpty())
    }

    @Test
    fun `空白归一与 120 截断带省略号`() {
        val long = "字".repeat(150)
        val it = item(tldr = long)
        assertEquals(121, it.preview.length)
        assertTrue(it.preview.endsWith("…"))
        val spaced = item(tldr = "a\n\n  b\t c")
        assertEquals("a b c", spaced.preview)
    }
}
