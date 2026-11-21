package com.zzh.goodshare.core.markdown

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** markdown 媒体行通道钉样（T1.7，方案 B：JNA 直连 rich_text Rust 核心——与 Flutter 侧同一
 *  librich_text_uniffi.so，语义零漂移；本组用例即「真解析器在环」的对拍，另钉 Dart Uri 窄口径
 *  与护城河/块校验的实然不对称）。 */
class MarkdownMediaTest {

    // ── classifyMediaUrl：Dart Uri.tryParse().path 窄口径（/tmp 实证钉样镜像）──

    @Test
    fun `classifyMediaUrl 后缀白名单与 Uri path 窄口径`() {
        assertEquals(MediaSuffix.audioPlayable, classifyMediaUrl("local://shares/a.m4a"))
        assertEquals(MediaSuffix.audioPlayable, classifyMediaUrl("https://e.x/z.mp3?token=1"))
        assertEquals(MediaSuffix.audioPlayable, classifyMediaUrl("https://e.x/a/b.WAV"))
        assertEquals(MediaSuffix.audioDegrade, classifyMediaUrl("file:///a/b.amr"))
        assertEquals(MediaSuffix.video, classifyMediaUrl("local://shares/v.mp4"))
        assertEquals(MediaSuffix.video, classifyMediaUrl("local://shares/v.m3u8"))
        // local://v.mp4：host 吸收文件名 → path 空 → unknown（Dart 实然怪点，转写/提取音轨按此拒）
        assertEquals(MediaSuffix.unknown, classifyMediaUrl("local://v.mp4"))
        assertEquals(MediaSuffix.unknown, classifyMediaUrl("local://shares/a.txt"))
        // 无后缀 / 尾点
        assertEquals(MediaSuffix.unknown, classifyMediaUrl("local://shares/noext"))
        assertEquals(MediaSuffix.unknown, classifyMediaUrl("local://shares/a."))
    }

    @Test
    fun `dartUriPath 点段归一与 query fragment 截断`() {
        assertEquals("/a.m4a", dartUriPath("local://shares/a.m4a?x=1"))
        assertEquals("/a.m4a", dartUriPath("local://shares/a.m4a#frag"))
        assertEquals("/a/b.wav", dartUriPath("file:///a/b.wav"))
        assertEquals("a.mp3", dartUriPath("a.mp3"))
        // 相对路径点段归一（Dart 实证：./x.amr → x.amr；a/./b → a/b；a.mp3/.. → ./）
        assertEquals("x.amr", dartUriPath("./x.amr"))
        assertEquals("a/b.m4a", dartUriPath("a/./b.m4a"))
        assertEquals("./", dartUriPath("a.mp3/.."))
        // 层级路径点段归一（Dart 实证）
        assertEquals("/b.mp3", dartUriPath("local://h/a/../b.mp3"))
        // 越根上攀保留（相对）
        assertEquals("../up.mp3", dartUriPath("../up.mp3"))
    }

    // ── 顶层媒体行提取（lostMediaUrls 资产集合口径：不递归引用块，实然照录）──

    @Test
    fun `topLevelMediaUrls 图片与音视链接行`() {
        val md = "前文\n\n![拍照](local://shares/a.jpg)\n\n[录音](local://shares/a.m4a)"
        assertEquals(setOf("local://shares/a.jpg", "local://shares/a.m4a"), RichTextNative.topLevelMediaUrls(md))
    }

    @Test
    fun `lostMediaUrls 丢媒体检出与无损失守`() {
        val original = "前文\n\n![拍照](local://shares/a.jpg)\n\n[录音](local://shares/a.m4a)"
        val dropped = RichTextNative.lostMediaUrls(original, "AI 润色后的纯文本")
        assertEquals(setOf("local://shares/a.jpg", "local://shares/a.m4a"), dropped)
        val kept = "重写后的前文\n\n![拍照](local://shares/a.jpg)\n\n[录音](local://shares/a.m4a)"
        assertTrue(RichTextNative.lostMediaUrls(original, kept).isEmpty(), "媒体全保留 → 放行")
        // 原文本无媒体块 → 恒空（Dart 口径：original.isEmpty 早退）
        assertTrue(RichTextNative.lostMediaUrls("纯文本", "AI 版").isEmpty())
    }

    @Test
    fun `lostMediaUrls 引用块内媒体不进资产集合 实然不对称钉`() {
        // Dart mediaUrlsOf 的 switch 无 Quote 分支——引用块内媒体不进护城河（防误杀口径的实然）
        val md = "> ![引用里的图](local://q/a.jpg)"
        assertTrue(RichTextNative.topLevelMediaUrls(md).isEmpty())
        assertTrue(RichTextNative.lostMediaUrls(md, "AI 删了它").isEmpty())
    }

    @Test
    fun `媒体行不被围栏与列表吞 围栏内不算资产`() {
        // 围栏内的媒体行是代码文本，不产 ImageBlock（Dart CodeBlock 不入 switch）
        val fenced = "```\n![假图](local://f/a.jpg)\n```"
        assertTrue(RichTextNative.topLevelMediaUrls(fenced).isEmpty())
        // 列表项内媒体行走行内解析 → 非 ImageBlock
        val listed = "- ![列表里的图](local://l/a.jpg)"
        assertTrue(RichTextNative.topLevelMediaUrls(listed).isEmpty())
        // 段落后紧随的媒体行是块起始（段落让位）
        val para = "前文\n![拍照](local://p/a.jpg)"
        assertEquals(setOf("local://p/a.jpg"), RichTextNative.topLevelMediaUrls(para))
    }

    // ── findMediaRow（_blockMediaOf 口径：QuoteBlock 递归）──

    @Test
    fun `findMediaRow 行内媒体行类型与后缀归类`() {
        val md = "前文\n\n![拍照](local://shares/a.jpg)\n\n[录音](local://shares/a.m4a)\n\n[视频](local://shares/v.mp4)"
        val img = RichTextNative.findMediaRow(md, "local://shares/a.jpg")!!
        assertTrue(img.isImage)
        assertEquals(MediaSuffix.unknown, img.suffix)
        val audio = RichTextNative.findMediaRow(md, "local://shares/a.m4a")!!
        assertFalse(audio.isImage)
        assertEquals(MediaSuffix.audioPlayable, audio.suffix)
        val video = RichTextNative.findMediaRow(md, "local://shares/v.mp4")!!
        assertFalse(video.isImage)
        assertEquals(MediaSuffix.video, video.suffix)
        // 伪造 key / 已被编辑移除的行 → null（动作层转 notFound）
        assertNull(RichTextNative.findMediaRow(md, "local://not/exists.mp3"))
    }

    @Test
    fun `findMediaRow 引用块内媒体行递归可达`() {
        val md = "> [引用录音](local://q/a.m4a)"
        val found = RichTextNative.findMediaRow(md, "local://q/a.m4a")!!
        assertFalse(found.isImage)
        assertEquals(MediaSuffix.audioPlayable, found.suffix)
    }

    @Test
    fun `findMediaRow R3 引用链接重写后的媒体行可达`() {
        // `[label][id]` + `[id]: local://r/a.mp3` → 重写为 [label](local://r/a.mp3) → AudioBlock
        val md = "[录音][rec]\n\n[rec]: local://r/a.mp3"
        val found = RichTextNative.findMediaRow(md, "local://r/a.mp3")
        assertEquals(MediaSuffix.audioPlayable, found?.suffix)
    }

    // ── normalizeAiMarkdown（AI 写入归一层逐字钉样）──

    @Test
    fun `normalizeAiMarkdown 全集内原样透传`() {
        val md = "前文\n\n![拍照](local://shares/a.jpg)\n\n| a | b |\n|---|---|\n| 1 | 2 |"
        val r = normalizeAiMarkdown(md)
        assertEquals(md, r.markdown)
        assertTrue(r.notes.isEmpty())
    }

    @Test
    fun `normalizeAiMarkdown 脚注转括号注与未定义脚注留字`() {
        // 定义行剥离后其原位保留空行（Dart 实然：outLines join 保留，注释「行尾换行保留为空行」）
        val r = normalizeAiMarkdown("正文[^1]续\n\n[^1]: 注释内容")
        assertEquals("正文（注释内容）续\n", r.markdown)
        assertEquals(listOf("脚注已转为括号注"), r.notes)
        // 多行定义 + 续行
        val r2 = normalizeAiMarkdown("甲[^a] 乙[^b]\n\n[^a]: 第一\n    续行\n[^b]: 第二")
        assertEquals("甲（第一 续行） 乙（第二）\n", r2.markdown)
        // 未定义脚注：留字面 + orphan note（禁止静默丢格式）
        val r3 = normalizeAiMarkdown("带[^ghost]标记")
        assertEquals("带[^ghost]标记", r3.markdown)
        assertEquals(listOf("存在未定义脚注标记，已保留原样"), r3.notes)
    }

    @Test
    fun `normalizeAiMarkdown 行内 HTML 标签降级告知 围栏内豁免`() {
        val r = normalizeAiMarkdown("含 <span style='x'>标签</span> 的正文")
        assertEquals(1, r.notes.size)
        assertTrue(r.notes[0].contains("未支持的 GFM 语法"))
        // 自动链接不误报
        val r2 = normalizeAiMarkdown("看 <https://example.com> 即可")
        assertTrue(r2.notes.isEmpty())
        // 敏感代码围栏内 HTML 不触发
        val r3 = normalizeAiMarkdown("```\n<div>代码</div>\n```")
        assertTrue(r3.notes.isEmpty())
    }
}
