package com.zzh.goodshare.core.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 字幕 codec 对拍（test/subtitle_test.dart 17 例镜像，T2.4）。 */
class SubtitleTest {

    private val cues = listOf(
        AsrCue(start = 0.0, duration = 2.5, text = "你好世界"),
        AsrCue(start = 3.2, duration = 4.8, text = "  "), // 空白：应被过滤
        AsrCue(start = 65.0, duration = 1.0, text = "second minute"),
        AsrCue(start = 3671.5, duration = 2.0, text = "end"),
    )

    // ── formatTimestamp ──

    @Test
    fun `SRT 用逗号毫秒分隔`() {
        assertEquals("00:00:00,000", formatTimestamp(0.0, ","))
        assertEquals("00:00:02,500", formatTimestamp(2.5, ","))
        assertEquals("00:01:05,000", formatTimestamp(65.0, ","))
        // 3671.5s = 1:01:11.5 → 舍入为 3671500ms = 01:01:11,500
        assertEquals("01:01:11,500", formatTimestamp(3671.5, ","))
    }

    @Test
    fun `VTT 用点毫秒分隔`() {
        assertEquals("00:00:02.500", formatTimestamp(2.5, "."))
        assertEquals("01:01:11.500", formatTimestamp(3671.5, "."))
    }

    @Test
    fun `负值钳到 0`() {
        assertEquals("00:00:00,000", formatTimestamp(-1.0, ","))
    }

    @Test
    fun `毫秒进位不丢 09995s 到 1000ms`() {
        assertEquals("00:00:01,000", formatTimestamp(0.9995, ","))
    }

    // ── translationLangOf（译文文件识别）──

    @Test
    fun `主文件不是译文文件`() {
        assertNull(translationLangOf("id1", "id1.srt"))
        assertNull(translationLangOf("id1", "id1.vtt"))
    }

    @Test
    fun `译文文件解析出目标语言`() {
        assertEquals("zh", translationLangOf("id1", "id1.zh.srt"))
        assertEquals("ja", translationLangOf("id1", "id1.ja.vtt"))
    }

    @Test
    fun `别的条目或别的扩展名不算`() {
        assertNull(translationLangOf("id1", "id2.zh.srt"))
        assertNull(translationLangOf("id1", "id1.zh.txt"))
    }

    // ── usableCues ──

    @Test
    fun `过滤 trim 后为空的 cue`() {
        val r = usableCues(cues)
        assertEquals(3, r.size)
        assertTrue(r.all { c -> c.text.trim().isNotEmpty() })
    }

    @Test
    fun `过滤纯标点 cue ASR 无语音段只吐标点`() {
        val dotCues = listOf(
            AsrCue(start = 0.0, duration = 1.0, text = "."),
            AsrCue(start = 1.5, duration = 1.0, text = "。。。"),
            AsrCue(start = 3.0, duration = 1.0, text = "！？…“”"),
            AsrCue(start = 4.0, duration = 1.0, text = "好"),
        )
        assertEquals("好", usableCues(dotCues).single().text)
    }

    @Test
    fun `含字母或数字的 cue 保留 含标点包裹`() {
        val mixed = listOf(
            AsrCue(start = 0.0, duration = 1.0, text = "3 个"),
            AsrCue(start = 1.0, duration = 1.0, text = "(a)"),
            AsrCue(start = 2.0, duration = 1.0, text = "👍"), // 无字母数字：纯符号
        )
        assertEquals(listOf("3 个", "(a)"), usableCues(mixed).map { c -> c.text })
    }

    // ── parseSrtVtt ──

    @Test
    fun `纯标点 cue 块被丢弃 与 usableCues 同口径 序号对齐`() {
        val srt = """
            1
            00:00:00,000 --> 00:00:01,000
            .

            2
            00:00:01,000 --> 00:00:02,000
            你好
        """.trimIndent() + "\n"
        assertEquals("你好", parseSrtVtt(srt).single().text)
    }

    @Test
    fun `与 serializeSrt 往返一致`() {
        val src = listOf(
            AsrCue(start = 0.0, duration = 1.0, text = "."),
            AsrCue(start = 1.0, duration = 1.0, text = "end"),
        )
        val r = parseSrtVtt(serializeSrt(src))
        assertEquals(listOf("end"), r.map { c -> c.text })
    }

    // ── serializeSrt ──

    @Test
    fun `序号从 1 起 条目间空行 时间戳逗号`() {
        val s = serializeSrt(cues)
        assertEquals(
            "1\n00:00:00,000 --> 00:00:02,500\n你好世界\n\n" +
                "2\n00:01:05,000 --> 00:01:06,000\nsecond minute\n\n" +
                "3\n01:01:11,500 --> 01:01:13,500\nend\n\n",
            s,
        )
    }

    @Test
    fun `空输入产出空文件内容`() {
        assertEquals("", serializeSrt(emptyList()))
    }

    // ── serializeVtt ──

    @Test
    fun `首行 WEBVTT 无序号 时间戳点 条目间空行`() {
        val s = serializeVtt(cues)
        assertEquals(
            "WEBVTT\n\n00:00:00.000 --> 00:00:02.500\n你好世界\n\n" +
                "00:01:05.000 --> 00:01:06.000\nsecond minute\n\n" +
                "01:01:11.500 --> 01:01:13.500\nend\n",
            s,
        )
    }

    @Test
    fun `空输入仅含头行`() {
        assertEquals("WEBVTT\n", serializeVtt(emptyList()))
    }

    // ── AsrCue JSON 往返 ──

    @Test
    fun `AsrCue toJson fromJson 保真`() {
        val c = AsrCue(start = 1.5, duration = 2.25, text = "x")
        val r = AsrCue.fromJson(c.toJson())
        assertEquals(c.start, r.start)
        assertEquals(c.duration, r.duration)
        assertEquals(c.text, r.text)
    }
}
