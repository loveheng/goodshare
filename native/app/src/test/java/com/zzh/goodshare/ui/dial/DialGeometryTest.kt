package com.zzh.goodshare.ui.dial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/** 转盘几何命中单测（对拍锚 = Dart test/format_dial_test.dart 命中组 + rotary_dial_test
 *  弧映射组，逐字段机械核对）。
 *  **几何边界断言一律旁值双探针**（恰 r=32/恰 -150° 经双精度 atan2/sqrt 往返必抖动，
 *  lessons ui/转盘②）——探针 A=边界内 0.5、探针 B=边界外 0.5。 */
class DialGeometryTest {

    /** 右缘锚（UP_LEFT canonical）：锚点=面板右下角，扇形向左上。 */
    private val rightAnchor = Vec(128f, 24f)
    private val side = DialSide.UP_LEFT

    /** 扇区中径点（L2 中径 r=51）三扇区命中（index 0 贴水平方向）。 */
    @Test
    fun `三扇区中径点各命中正确index`() {
        // canonical：自 -180°（贴水平）向竖直扫 90°；u=扇区归一位
        // canonical 手心弧域 = (-180°, -90°]：index 0 贴水平（近 -180°）、2 贴竖直（近 -90°）
        val pts = listOf(
            -171.0 * PI / 180,
            -135.0 * PI / 180,
            -99.0 * PI / 180,
        )
        val expected = listOf(0, 1, 2)
        pts.forEachIndexed { k, angle ->
            val d = 51.0
            val x = rightAnchor.x + d * kotlin.math.cos(angle)
            val y = rightAnchor.y + d * kotlin.math.sin(angle)
            assertEquals("扇区 $k", expected[k], dialHitRing(Vec(x.toFloat(), y.toFloat()), rightAnchor, side, 3)!!)
        }
    }

    /** 死区+缝隙（<26）不命中，26 外即命中（旁值双探针：25.5/26.5）。 */
    @Test
    fun `死区缝隙边界双探针`() {
        val inside = Vec(rightAnchor.x + 25.5f, rightAnchor.y) // 探针 A：边界内 0.5
        val outside = Vec(rightAnchor.x + 26.5f, rightAnchor.y) // 探针 B：边界外 0.5
        // 水平向右在 canonical 是弧域外（angle=0 > -π+sweep）——两探针都应 null（弧域优先）
        assertNull(dialHitRing(inside, rightAnchor, side, 3))
        assertNull(dialHitRing(outside, rightAnchor, side, 3))
        // 真边界探针走手心弧域内：45° 方向（弧域内）r=25.5/26.5
        val dir = Vec(-1f, -1f).normalized()
        val inProbe = rightAnchor + Vec(dir.x * 25.5f, dir.y * 25.5f)
        val outProbe = rightAnchor + Vec(dir.x * 26.5f, dir.y * 26.5f)
        assertNull("r<26 缝隙内不命中", dialHitRing(inProbe, rightAnchor, side, 3))
        assertTrue("r>26 即命中", dialHitRing(outProbe, rightAnchor, side, 3) != null)
    }

    /** 外环带（76~128）按叶子数命中（旁值：75.5 不命中 / 76.5 命中）。 */
    @Test
    fun `外环带叶子命中边界双探针`() {
        val dir = Vec(-1f, -1f).normalized()
        val innerProbe = rightAnchor + Vec(dir.x * 75.5f, dir.y * 75.5f)
        val outerProbe = rightAnchor + Vec(dir.x * 76.5f, dir.y * 76.5f)
        val leaves = listOf(1f, 1f, 1f)
        assertNull("L2 内（<76）叶子环不命中", dialHitRingWeighted(innerProbe, rightAnchor, side, leaves, DIAL_OUTER_RADIUS, DIAL_LEAF_OUTER_RADIUS))
        assertTrue("L3 外缘内（>76）叶子环命中", dialHitRingWeighted(outerProbe, rightAnchor, side, leaves, DIAL_OUTER_RADIUS, DIAL_LEAF_OUTER_RADIUS) != null)
    }

    /** 手心象限外不命中（下半圆/锚外侧）。 */
    @Test
    fun `手心象限外不命中`() {
        val below = Vec(rightAnchor.x - 40f, rightAnchor.y + 40f) // 锚点下方（弧域外）
        assertNull(dialHitRing(below, rightAnchor, side, 3))
        val beyond = Vec(rightAnchor.x + 40f, rightAnchor.y - 40f) // 锚点右上（环带外+弧域外）
        assertNull(dialHitRing(beyond, rightAnchor, side, 3))
    }

    /** 四象限泛化：down 象限镜像保序（DOWN_LEFT：扇形向左下，锚点=面板右上角）。 */
    @Test
    fun `四象限镜像保序`() {
        val anchor = Vec(128f, 24f)
        val downSide = DialSide.DOWN_LEFT
        // DOWN_LEFT 镜像 Y：index 0 仍贴水平（向左下展开）
        val angle = -171.0 * PI / 180
        val d = 51.0
        val x = anchor.x + d * kotlin.math.cos(angle)
        val y = anchor.y - d * kotlin.math.sin(angle) // Y 镜像
        assertEquals("镜像保序 index 0 贴水平", 0, dialHitRing(Vec(x.toFloat(), y.toFloat()), anchor, downSide, 3)!!)
    }

    /** 磁吸迟滞：扇区交界 ±6° 内保持已高亮扇区（三等分边界 = -150°；探针 ±5°）。 */
    @Test
    fun `磁吸迟滞交界保持旧值`() {
        // 迟滞域 = -150°±6°（-156..-144 恒保持）；-143° 出域切新值
        assertEquals("迟滞内保持旧值", 0, dialHitRingHysteresisWeighted(probe(-155.0), rightAnchor, side, List(3) { 1f }, 0)!!)
        assertEquals("迟滞外切新值", 1, dialHitRingHysteresisWeighted(probe(-143.0), rightAnchor, side, List(3) { 1f }, 0)!!)
    }

    /** 权重 3:1 下扇区边界按占比划分（index 0 占 -180 → -112.5）。 */
    @Test
    fun `角度权重占比边界`() {
        val weights = listOf(3f, 1f)
        assertEquals(0, dialHitRingWeighted(probe(-120.0), rightAnchor, side, weights)!!)
        assertEquals(1, dialHitRingWeighted(probe(-105.0), rightAnchor, side, weights)!!)
    }

    /** rotaryProgressFromAngle：弧内线性 + 缺口区回就近端（旁值双探针）。 */
    @Test
    fun `rotary弧内线性与缺口就近端`() {
        assertEquals(0.0, rotaryProgressFromAngle((3 * PI / 4).toFloat()).toDouble(), 1e-6) // start=135°
        assertEquals(0.5, rotaryProgressFromAngle((3 * PI / 4 + 3 * PI / 4).toFloat()).toDouble(), 1e-6) // 135°+135°=270°
        assertEquals(1.0, rotaryProgressFromAngle((3 * PI / 4 + 3 * PI / 2).toFloat()).toDouble(), 1e-6) // end
        // 缺口区（90° 朝正下 = 45°..135°）：end 侧半缺口 → 1 / start 侧半缺口 → 0（旁值探针）
        assertEquals(1.0, rotaryProgressFromAngle((PI / 4 + 0.02).toFloat()).toDouble(), 1e-3)
        assertEquals(0.0, rotaryProgressFromAngle((3 * PI / 4 - 0.02).toFloat()).toDouble(), 1e-3)
    }

    /** 面板尺寸/锚点助手：canonical 与镜像象限锚点内收一致。 */
    @Test
    fun `面板锚点助手内收一致`() {
        val size = dialPanelSize()
        // canonical UP_LEFT：x=叶外缘（贴左叶侧）、y=panel 高 − hub（锚点在面板右下角）
        assertEquals(DIAL_LEAF_OUTER_RADIUS.toDouble(), dialAnchorInPanel(size, DialSide.UP_LEFT).x.toDouble(), 0.01)
        assertEquals((size.y - DIAL_HUB_RADIUS).toDouble(), dialAnchorInPanel(size, DialSide.UP_LEFT).y.toDouble(), 0.01)
        // UP_RIGHT（mirrorX）：x=panel 宽 − 叶外缘、y=panel 高 − hub
        assertEquals((size.x - DIAL_LEAF_OUTER_RADIUS).toDouble(), dialAnchorInPanel(size, DialSide.UP_RIGHT).x.toDouble(), 0.01)
        assertEquals((size.y - DIAL_HUB_RADIUS).toDouble(), dialAnchorInPanel(size, DialSide.UP_RIGHT).y.toDouble(), 0.01)
        // DOWN_RIGHT（双镜像）：x=panel 宽 − 叶外缘、y=hub
        assertEquals((size.x - DIAL_LEAF_OUTER_RADIUS).toDouble(), dialAnchorInPanel(size, DialSide.DOWN_RIGHT).x.toDouble(), 0.01)
        assertEquals(DIAL_HUB_RADIUS.toDouble(), dialAnchorInPanel(size, DialSide.DOWN_RIGHT).y.toDouble(), 0.01)
    }
}

/** 单位向量（探针构造 helper）。 */
private fun Vec.normalized(): Vec {
    val d = distance()
    return Vec(x / d, y / d)
}

private operator fun Vec.times(f: Float) = Vec(x * f, y * f)

private operator fun Vec.plus(o: Vec) = Vec(x + o.x, y + o.y)

private fun probe(deg: Double): Vec {
    val rad = deg * PI / 180
    val midR = 51.0
    return Vec(rightAnchorGlobal.x + (midR * kotlin.math.cos(rad)).toFloat(), rightAnchorGlobal.y + (midR * kotlin.math.sin(rad)).toFloat())
}

private val rightAnchorGlobal = Vec(128f, 24f)
