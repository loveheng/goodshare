package com.zzh.goodshare.core.markdown

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** preview getter（E4 T4.1 落装，lib/models/item.dart 逐字移植）与
 *  firstInlineMedia（ContentCard 卡面口径）行为测试。 */
class PreviewInlineMediaTest {

    @Test
    fun `preview 标题优先走 titleToPlain`() {
        val item = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            createdAt = 0,
            humanTitle = "# 标题 *强调*",
        )
        // titleToPlain 剥内联标记（同库同函数，Rust 核心）
        assertEquals("标题 强调", item.preview)
    }

    @Test
    fun `preview tldr 原样不转 plain`() {
        val item = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            createdAt = 0,
            humanTldr = "**加粗 tldr**",
        )
        assertEquals("**加粗 tldr**", item.preview)
    }

    @Test
    fun `preview 正文回退走 markdownToPlain 且媒体占位符剥除`() {
        val item = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            createdAt = 0,
            rawContent = "第一行\n\n![图](local://a.png)\n\n[视频: 尾声](media/v.mp4)\n\n收尾",
        )
        val p = item.preview
        assertFalse(p.contains("[图片]"))
        assertFalse(p.contains("[视频"))
        assertTrue(p.contains("第一行"))
        assertTrue(p.contains("收尾"))
    }

    @Test
    fun `preview 空白折叠单行`() {
        val item = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            createdAt = 0,
            humanTldr = "a\n\nb\tc   d",
        )
        assertEquals("a b c d", item.preview)
    }

    @Test
    fun `preview 超长截断 120 加省略号`() {
        val item = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            createdAt = 0,
            humanTldr = "字".repeat(300),
        )
        val p = item.preview
        assertEquals(121, p.length) // 120 + …
        assertTrue(p.endsWith("…"))
    }

    @Test
    fun `firstInlineMedia bang 语法 image 优先且顶层扫描`() {
        val md = "文字\n\n![封面](local://cover.png)\n\n[视频](media/v.mp4)\n\n![第二图](local://b.png)"
        val m = RichTextNative.firstInlineMedia(md)!!
        assertTrue(m.isImage)
        assertFalse(m.isVideo)
        assertEquals("local://cover.png", m.url)
    }

    @Test
    fun `firstInlineMedia 裸链接按扩展名判 video`() {
        val m = RichTextNative.firstInlineMedia("[视频](media/v.mp4)")!!
        assertFalse(m.isImage)
        assertTrue(m.isVideo)
        assertEquals("media/v.mp4", m.url)
    }

    @Test
    fun `firstInlineMedia 音频块跳过卡面`() {
        val m = RichTextNative.firstInlineMedia("[音频](media/a.mp3)\n\n![图](local://a.png)")!!
        assertTrue(m.isImage)
    }

    @Test
    fun `firstInlineMedia 无媒体返回 null`() {
        assertNull(RichTextNative.firstInlineMedia("纯文本\n\n- 列表\n\n# 标题"))
    }
}
