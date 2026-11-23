package com.zzh.goodshare.ui.annotation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 放大镜取景矩阵单测（对拍锚 = Dart test/annotation_loupe_test.dart 3 例，
 *  逐字段机械核对）：笔点恒镜心 / 放大恒定不镜像 / 镜内位移=m×画布位移。 */
class LoupeTransformTest {

    private val radius = 112f
    private val m = 2f

    @Test
    fun `笔点恒映射到镜心 十字准星所指即手指下方真实画布点`() {
        val finger = 300f to 480f
        val t = loupeTransform(finger.first, finger.second, radius, m)
        // p=finger → scale*p + translation = m*f + (radius - m*f) = radius（镜心）
        assertEquals(radius, m * finger.first + t.translationX, 1e-4f)
        assertEquals(radius, m * finger.second + t.translationY, 1e-4f)
    }

    @Test
    fun `放大恒定 m 倍且不镜像 与画布同向`() {
        val t = loupeTransform(100f, 100f, radius, m)
        assertEquals(m, t.scale, 1e-4f)
        // 无负 scale 镜像（X 向右、Y 向下与画布同向——Dart 断言「放大恒定 m 倍且不镜像」）
        assertTrue(t.scale > 0f)
        // 放大锚点=笔点：translation 随 finger 线性移动，scale 恒 m
        val t2 = loupeTransform(400f, 40f, radius, m)
        assertEquals(radius - m * 400f, t2.translationX, 1e-4f)
        assertEquals(radius - m * 40f, t2.translationY, 1e-4f)
    }

    @Test
    fun `镜内位移 = m × 画布位移 线性无中心裁切偏置`() {
        val finger = 200f to 260f
        val p1 = 150f to 300f
        val p2 = 260f to 350f
        val t = loupeTransform(finger.first, finger.second, radius, m)
        val l1 = t.scale * p1.first + t.translationX to t.scale * p1.second + t.translationY
        val l2 = t.scale * p2.first + t.translationX to t.scale * p2.second + t.translationY
        assertEquals(m * (p2.first - p1.first), l2.first - l1.first, 1e-4f)
        assertEquals(m * (p2.second - p1.second), l2.second - l1.second, 1e-4f)
    }
}
