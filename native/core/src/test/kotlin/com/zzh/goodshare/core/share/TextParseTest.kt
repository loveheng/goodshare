package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 文本/链接归一回归钉（behavior/e4-capture.md §3 四分支；Dart 侧无独立用例，
 *  经 text_collector_test 经由覆盖——本组为新增显式钉，T4.13）。 */
class TextParseTest {

    @Test
    fun `纯 URL → url 无标题`() {
        val r = parseCollectedText("https://x.y/z")
        assertEquals(InboxItem.TYPE_URL, r.type)
        assertNull(r.title)
        assertEquals("https://x.y/z", r.text)
    }

    @Test
    fun `标题加 URL → url 首行作标题，正文存原文全文`() {
        val r = parseCollectedText("某标题\nhttps://x.y/z")
        assertEquals(InboxItem.TYPE_URL, r.type)
        assertEquals("某标题", r.title)
        assertEquals("某标题\nhttps://x.y/z", r.text)
    }

    @Test
    fun `md 行首剥壳：井号标题落纯文本`() {
        val r = parseCollectedText("# 标题\nhttps://x.y/z")
        assertEquals(InboxItem.TYPE_URL, r.type)
        assertEquals("标题", r.title)
    }

    @Test
    fun `其余 → note 首行标题超 80 截断`() {
        val long = "长".repeat(81)
        val r = parseCollectedText("$long\n第二行")
        assertEquals(InboxItem.TYPE_NOTE, r.type)
        assertEquals(81, r.title!!.length, "80 字 + 省略号")
        assertTrue(r.title!!.endsWith("…"))
    }

    @Test
    fun `多 URL 文本归 url（首 URL 命中即定型，余文首行作标题——实然照录）`() {
        val r = parseCollectedText("https://a.b/c https://d.e/f")
        assertEquals(InboxItem.TYPE_URL, r.type)
        assertEquals("https://d.e/f", r.title)
    }

    @Test
    fun `md 链接行剥壳：链接文本作标题，正文存原文`() {
        val r = parseCollectedText("[示例](https://x.y/z)")
        assertEquals(InboxItem.TYPE_URL, r.type)
        assertEquals("示例", r.title)
        assertEquals("[示例](https://x.y/z)", r.text)
    }

    @Test
    fun `md 链接文本本身是 URL：单链接无标题不残留括号`() {
        val r = parseCollectedText("[https://x.y/z](https://x.y/z)")
        assertEquals(InboxItem.TYPE_URL, r.type)
        assertNull(r.title)
        assertEquals("[https://x.y/z](https://x.y/z)", r.text)
    }

    @Test
    fun `md 链接文本本身是 URL：多行链接标题取余文首行，不再是括号残渣`() {
        // 真机实录（2026-12-15）：三行 [url](url) → 旧逻辑标题成 `[`（贪婪 \S+ 吞链接体）
        val raw = "[https://raw.x/a.json](https://raw.x/a.json)\n\n" +
            "[https://pz.y?format=2](https://pz.y?format=2)"
        val r = parseCollectedText(raw)
        assertEquals(InboxItem.TYPE_URL, r.type)
        assertEquals("https://pz.y?format=2", r.title)
        assertEquals(raw, r.text)
    }
}
