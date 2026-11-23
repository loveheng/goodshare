package com.zzh.goodshare.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 标注/几何/草稿 codec 对拍（T1.4）。 */
class AnnotationModelsTest {

    private fun arrowAnn() = Annotation(
        id = "ann-1",
        type = AnnotationType.arrow,
        points = listOf(NormPoint(0.1, 0.2), NormPoint(0.7, 0.8)),
        color = "#00FF00",
        strokeW = 0.01,
        z = 3,
        createdAt = 1_760_000_000_000L,
    )

    @Test
    fun `annotation json 往返保真 与 stroke 别名归一`() {
        val a = arrowAnn()
        val round = Annotation.fromJson(a.toJson())
        assertEquals(a.id, round.id)
        assertEquals(a.type, round.type)
        assertEquals(a.points, round.points)
        assertEquals(a.color, round.color)
        assertEquals(a.strokeW, round.strokeW)
        assertEquals(a.z, round.z)
        assertEquals(a.createdAt, round.createdAt)
        // 条件键：text 非 null 才落键、filled 仅 true 落键
        val j = a.toJson()
        assertFalse(j.containsKey("text"))
        assertFalse(j.containsKey("filled"))
        val textAnn = Annotation(id = "t", type = AnnotationType.text, points = listOf(NormPoint(0.5, 0.5)), text = "标注", filled = true)
        val tj = textAnn.toJson()
        assertEquals("标注", tj["text"])
        assertEquals(true, tj["filled"])
        // 'stroke' 读侧归一 free（image-markup §3 笔迹留位）
        assertEquals(AnnotationType.free, AnnotationType.fromName("stroke"))
        assertEquals(AnnotationType.free, Annotation.fromJson(mapOf("type" to "stroke")).type)
        assertEquals(AnnotationType.rect, AnnotationType.fromName("未知值"))
        // 缺省兜底
        val def = Annotation.fromJson(mapOf<String, Any?>())
        assertEquals("#FF3B30", def.color)
        assertEquals(0.004, def.strokeW)
        assertEquals(0.03, def.fontSize)
        assertEquals(0, def.z)
    }

    @Test
    fun `copyWith 锚点替换与恒定字段`() {
        val a = arrowAnn()
        val moved = withAnchor(a, 1, NormPoint(0.9, 0.1))
        assertEquals(listOf(NormPoint(0.1, 0.2), NormPoint(0.9, 0.1)), moved.points)
        assertEquals(a.id, moved.id)
        assertEquals(a.createdAt, moved.createdAt)
        assertEquals(a, withAnchor(a, 99, NormPoint(0.0, 0.0)), "越界索引原样返回")
        val shifted = translated(a, 0.1, -0.1)
        assertEquals(NormPoint(0.2, 0.1), shifted.points[0])
    }

    @Test
    fun `pin 序号视图属性与身份解耦`() {
        val pins = listOf(
            arrowAnn(),
            Annotation(id = "p2", type = AnnotationType.number, points = listOf(NormPoint(0.1, 0.1))),
            Annotation(id = "p1", type = AnnotationType.number, points = listOf(NormPoint(0.2, 0.2))),
        )
        assertEquals(linkedMapOf("p2" to 1, "p1" to 2), assignPinNumbers(pins))
    }

    @Test
    fun `hitAnchor 倒序上层优先与容差边界`() {
        val near = Annotation(id = "near", type = AnnotationType.number, points = listOf(NormPoint(0.5, 0.5)))
        val far = Annotation(id = "far", type = AnnotationType.number, points = listOf(NormPoint(0.9, 0.9)))
        val hit = hitAnchor(listOf(far, near), NormPoint(0.51, 0.51))
        assertNotNull(hit)
        assertEquals("near", hit!!.annId)
        assertEquals(0, hit.anchorIndex)
        assertNull(hitAnchor(listOf(far), NormPoint(0.1, 0.1)), "超容差 null")
    }

    @Test
    fun `hitObject 各类型几何命中`() {
        val rect = Annotation(id = "r", type = AnnotationType.rect, points = listOf(NormPoint(0.2, 0.2), NormPoint(0.8, 0.8)))
        val arrow = arrowAnn()
        assertTrue(hitObject(listOf(rect), NormPoint(0.5, 0.5)) == "r")
        assertTrue(hitObject(listOf(rect), NormPoint(0.95, 0.95)) == null)
        assertEquals("ann-1", hitObject(listOf(arrow), NormPoint(0.4, 0.5)), "箭头线上命中")
    }

    @Test
    fun `snapAnchorPoint 中心线与标注锚点参照`() {
        val other = Annotation(id = "o", type = AnnotationType.number, points = listOf(NormPoint(0.3, 0.3)))
        val snap = snapAnchorPoint(NormPoint(0.49, 0.3), listOf(other))
        assertEquals(0.5, snap.point.x, 1e-9)
        assertEquals(0.3, snap.point.y, 1e-9)
        // y=0.3 恰中参照锚 y=0.3 → 横竖各一线（Dart 同语义）
        assertEquals(2, snap.lines.size)
        assertTrue(snap.lines.any { it.isVertical })
        assertTrue(snap.lines.any { !it.isVertical })
        // 双向命中=两线（另一锚 y=0.7 提供横向参照）
        val other2 = Annotation(id = "o2", type = AnnotationType.number, points = listOf(NormPoint(0.3, 0.7)))
        val both = snapAnchorPoint(NormPoint(0.49, 0.71), listOf(other, other2))
        assertEquals(2, both.lines.size)
    }

    @Test
    fun `snapOrthogonal 八向吸附 45度修正`() {
        // 45° 方向（dx=dy>0）→ snapped = PI/4，点修正到 x=y 射线
        val snap = snapOrthogonal(NormPoint(0.1, 0.1), NormPoint(0.3, 0.25), tolerance = 0.2)
        assertNotNull(snap)
        assertEquals(Math.PI / 4, snap!!.angleRadians, 1e-9)
        assertEquals(snap.point.x, snap.point.y, 1e-9, "45° 射线上 x=y")
        assertNull(snapOrthogonal(NormPoint(0.1, 0.1), NormPoint(0.1, 0.1)))
        // 远离零取整口径注记：半值角（x.5*step）恒距两侧 0.3927 > 0.12 容差被拒，
        // dartRound 的取整方向经不可公开观测路径——实现处注释留痕为准
    }

    @Test
    fun `quickNoteDraft 编解码往返与损坏降级`() {
        val d = QuickNoteDraft(
            segs = listOf(listOf("t", "文本段"), listOf("a", "/tmp/v.m4a", "语音说明"), listOf("i", "http://x")),
            tags = listOf("速记"),
            todo = true,
            expanded = true,
        )
        val round = QuickNoteDraft.tryDecode(d.encode())
        assertEquals(d, round)
        // 字节级：键序固定 + 中文不转义
        assertEquals("{\"segs\":[[\"t\",\"文本段\"],[\"a\",\"/tmp/v.m4a\",\"语音说明\"],[\"i\",\"http://x\"]],\"tags\":[\"速记\"],\"todo\":true,\"expanded\":true}", d.encode())
        // 损坏降级
        assertNull(QuickNoteDraft.tryDecode("{bad"))
        assertNull(QuickNoteDraft.tryDecode("[1,2]"), "非 Map null")
        assertNull(QuickNoteDraft.tryDecode("{\"segs\":[[3,\"x\"]]}"), "行首非 String=Dart cast 抛走 catch")
        // 第 3 位可选=旧格式兼容；4+ 元素截断（Dart 只取前 3）
        val compat = QuickNoteDraft.tryDecode("{\"segs\":[[\"t\",\"only\"]],\"tags\":[],\"todo\":false,\"expanded\":false}")
        assertEquals(listOf(listOf("t", "only")), compat!!.segs)
        val extra = QuickNoteDraft.tryDecode("{\"segs\":[[\"t\",\"a\",\"b\",\"c\"]],\"tags\":[],\"todo\":false,\"expanded\":false}")
        assertEquals(listOf(listOf("t", "a", "b")), extra!!.segs, "Dart 行构造只取前 3 元素")
    }

    @Test
    fun `mergeById 画布回写可见子集 隐藏项数据不丢`() {
        val hidden = Annotation(id = "h", type = AnnotationType.rect, points = listOf(NormPoint(0.0, 0.0), NormPoint(0.5, 0.5)))
        val visible = Annotation(id = "v", type = AnnotationType.arrow, points = listOf(NormPoint(0.1, 0.1), NormPoint(0.9, 0.9)))
        val base = listOf(hidden, visible)
        // 画布只持可见子集：visible 拖拽平移后回写，hidden 不在 updates
        val moved = visible.copyWith(points = listOf(NormPoint(0.2, 0.2), NormPoint(1.0, 1.0)))
        val merged = mergeById(base, listOf(moved))
        assertEquals(2, merged.size)
        assertEquals(hidden, merged[0], "隐藏项原样保留（§6 显隐②）")
        assertEquals(moved, merged[1])
        // updates 空表 = 全表原样
        assertEquals(base, mergeById(base, emptyList()))
    }
}
