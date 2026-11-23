package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 速记段序列化 codec（对拍锚 = Dart test/note_composer_test.dart 纯件组逐条镜像）。 */
class NoteCodecTest {

    private val appDir = "local://shares"

    @Test
    fun `纯文本段序列化为原文`() {
        assertEquals(
            "第一段想法\n\n第二段",
            serializeNoteMd(listOf(NoteTextSegment("第一段想法"), NoteTextSegment("第二段"))),
        )
    }

    @Test
    fun `图音段序列化整行媒体行`() {
        assertEquals(
            "看这个\n\n![拍照]($appDir/1727.jpg)\n\n[录音]($appDir/1728.m4a)",
            serializeNoteMd(
                listOf(
                    NoteTextSegment("看这个"),
                    NoteImageSegment("$appDir/1727.jpg", "拍照"),
                    NoteAudioSegment("$appDir/1728.m4a"),
                ),
            ),
        )
    }

    @Test
    fun `待办模式逐行转待办媒体不参与`() {
        assertEquals(
            "- [ ] 买牛奶\n- [ ] 叫快递\n\n![]($appDir/1.jpg)",
            serializeNoteMd(
                listOf(NoteTextSegment("买牛奶\n\n叫快递"), NoteImageSegment("$appDir/1.jpg")),
                todoMode = true,
            ),
        )
    }

    @Test
    fun `alt与反斜杠被转义`() {
        assertEquals(
            "[备注\\]一下\\\\x]($appDir/a.m4a)",
            serializeNoteMd(listOf(NoteAudioSegment("$appDir/a.m4a", label = "备注]一下\\x"))),
        )
    }

    @Test
    fun `空文本段与空路径媒体段不产生噪声行`() {
        assertEquals(
            "[录音]($appDir/a.m4a)",
            serializeNoteMd(
                listOf(NoteTextSegment("   "), NoteImageSegment(""), NoteAudioSegment("$appDir/a.m4a")),
            ),
        )
    }

    @Test
    fun `全空序列化为空串`() {
        assertEquals("", serializeNoteMd(listOf(NoteTextSegment(""))))
    }

    @Test
    fun `hasMedia路由判据`() {
        assertFalse(noteHasMedia(listOf(NoteTextSegment("x"))))
        assertTrue(noteHasMedia(listOf(NoteImageSegment("/tmp/a.jpg"))))
        assertTrue(noteHasMedia(listOf(NoteAudioSegment("/tmp/a.m4a"))))
        assertTrue(noteHasMedia(listOf(NoteVideoSegment("/tmp/a.mp4"))))
    }

    @Test
    fun `视频段默认label视频`() {
        assertEquals(
            "看这段\n\n[视频]($appDir/1730.mp4)",
            serializeNoteMd(listOf(NoteTextSegment("看这段"), NoteVideoSegment("$appDir/1730.mp4"))),
        )
        assertEquals("[现场记录]($appDir/a.mov)", serializeNoteMd(listOf(NoteVideoSegment("$appDir/a.mov", "现场记录"))))
    }

    @Test
    fun `标题取第一个一级标题行保留行内标记`() {
        assertEquals(
            "真标题",
            noteTitleOf(listOf(NoteTextSegment("普通段落不算"), NoteTextSegment("# 真标题\n正文"))),
        )
        assertNull(noteTitleOf(listOf(NoteTextSegment("## 二级"))), "二级不算一级")
        assertEquals("带空格的标题", noteTitleOf(listOf(NoteTextSegment("#  带空格的标题"))))
        assertNull(noteTitleOf(listOf(NoteImageSegment("/tmp/a.jpg"))))
        assertNull(noteTitleOf(emptyList()))
        assertEquals("<u>重要</u>", noteTitleOf(listOf(NoteTextSegment("# <u>重要</u>"))), "标题保留行内标记")
    }

    // ---- human_md → 草稿行（编辑器统一） ----

    private fun rowsToSegments(rows: List<List<String>>): List<NoteSegment> = rows.map { r ->
        when (r.first()) {
            "i" -> NoteImageSegment(r[1], if (r.size > 2) r[2] else "")
            "a" -> NoteAudioSegment(r[1], if (r.size > 2) r[2] else "录音")
            "v" -> NoteVideoSegment(r[1], if (r.size > 2) r[2] else "视频")
            else -> NoteTextSegment(if (r.size > 1) r[1] else "")
        }
    }

    @Test
    fun `混合往返幂等含转义`() {
        val original = listOf(
            NoteTextSegment("看这个\n第二行"),
            NoteImageSegment("$appDir/p.jpg", "含]转义"),
            NoteAudioSegment("$appDir/r.m4a", "会议录音"),
            NoteVideoSegment("$appDir/v.mp4"),
        )
        val md = serializeNoteMd(original)
        val rows = noteMdToDraftRows(md)
        assertEquals(listOf("t", "看这个\n第二行"), rows[0])
        assertEquals(listOf("i", "$appDir/p.jpg", "含]转义"), rows[1])
        assertEquals(listOf("a", "$appDir/r.m4a", "会议录音"), rows[2])
        assertEquals(listOf("v", "$appDir/v.mp4", "视频"), rows[3])
        val roundTripped = rowsToSegments(rows)
        assertTrue(noteHasMedia(roundTripped))
        assertEquals(serializeNoteMd(original), serializeNoteMd(roundTripped))
    }

    @Test
    fun `标题行内样式行保留原文`() {
        assertEquals(
            listOf(listOf("t", "# 标题"), listOf("t", "正文有 **粗体**")),
            noteMdToDraftRows("# 标题\n\n正文有 **粗体**"),
        )
    }

    @Test
    fun `段模型不认识的结构整块字面保留`() {
        val md = "- 第一项\n- 第二项\n\n> 引用一句\n\n```dart\ncode()\n```\n\n---"
        val rows = noteMdToDraftRows(md)
        assertEquals(
            listOf(
                listOf("t", "- 第一项\n- 第二项"),
                listOf("t", "> 引用一句"),
                listOf("t", "```dart\ncode()\n```"),
                listOf("t", "---"),
            ),
            rows,
        )
        assertEquals(md, serializeNoteMd(rowsToSegments(rows)))
    }

    @Test
    fun `外链图片行不误吞`() {
        assertEquals(
            listOf(
                listOf("t", "![封面](https://example.com/a.png)"),
                listOf("t", "[某站](https://b.site)"),
            ),
            noteMdToDraftRows("![封面](https://example.com/a.png)\n\n[某站](https://b.site)"),
        )
    }

    @Test
    fun `待办序列化产物按字面保留`() {
        val md = serializeNoteMd(listOf(NoteTextSegment("买牛奶\n取快递")), todoMode = true)
        assertEquals("- [ ] 买牛奶\n- [ ] 取快递", md)
        assertEquals(
            listOf(listOf("t", "- [ ] 买牛奶\n- [ ] 取快递")),
            noteMdToDraftRows(md),
        )
    }

    @Test
    fun `空md空行表`() {
        assertTrue(noteMdToDraftRows("").isEmpty())
        assertTrue(noteMdToDraftRows("  \n\n  ").isEmpty())
    }
}
