package com.zzh.goodshare.ui.dial

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/** 径向格式转盘几何（format_dial.dart 纯函数段逐字镜像；零业务语义可复用件，
 *  [T4.11] 裁决 A：组件库镜像不挂载为格式入口）。
 *  几何契约（真机 10-05 定标，数值 SSOT=常量）：向手心扇出（锚点象限四值，扇形朝屏内
 *  对角展开，总扇角默认 90°）；双环（L2=二级分类 26→76、L3=叶子 76→128）；hub r20。
 *  **几何边界断言一律旁值双探针**（恰 r/恰 -150° 经双精度 atan2/sqrt 往返必抖动）。
 *  本文件零 Compose 依赖（Vec 纯值），独立可单测。 */

/** 内环外半径（L2 环带外缘；环带 50dp 盖过 hub 直径——环为盘面主体）。 */
const val DIAL_OUTER_RADIUS = 76f

/** 扇环内半径 = 二级环内缘（L2，缝隙外缘）。 */
const val DIAL_INNER_RADIUS = 26f

/** 内整圆 hub 半径（L1=格式按钮本体；与 L2 内缘 6dp 缝隙作视觉截断+防误触留白）。 */
const val DIAL_HUB_RADIUS = 20f

/** 外环（三级叶子）外半径（L3）：环带 52dp 着陆区，与 L2 带等宽协调。 */
const val DIAL_LEAF_OUTER_RADIUS = 128f

/** 三级回退半径：三级态滑回锚点深处（hub 内）回根态。 */
const val DIAL_BACK_RADIUS = 14f

/** 根态向外续滑越过 L2 外缘此距离即扇出三级（无需抬手）。 */
const val DIAL_FANOUT_OVERSHOOT = 10f

/** 手心象限总扇角（弧度，90° 四分之一圆）。 */
const val DIAL_SWEEP_ANGLE = (PI / 2).toFloat()

/** 角度磁吸迟滞：扇区交界 ±此角度内保持已高亮扇区（防边缘高频闪烁）。 */
const val DIAL_SECT_HYSTERESIS = 6f

/** 锚点象限：扇形自锚点朝屏内展开的对角方向（值名=扇形展开方向，锚点恒在其对角）。 */
enum class DialSide { UP_LEFT, UP_RIGHT, DOWN_LEFT, DOWN_RIGHT }

/** 四象限镜像归一（命中/绘制/文字三处共用，防象限间漂移）。 */
val DialSide.mirrorX: Boolean get() = this == DialSide.UP_RIGHT || this == DialSide.DOWN_RIGHT
val DialSide.mirrorY: Boolean get() = this == DialSide.DOWN_LEFT || this == DialSide.DOWN_RIGHT

/** 面板局部坐标点（零 Compose 依赖纯值）。 */
data class Vec(val x: Float, val y: Float) {
    operator fun minus(o: Vec): Vec = Vec(x - o.x, y - o.y)
    operator fun plus(o: Vec): Vec = Vec(x + o.x, y + o.y)
    fun distance(): Float = sqrt(x * x + y * y)
}

/** 权重 → 归一化累计起点分数（starts[0]=0，末项 + frac = 1）。命中/绘制/文字三处
 *  共用同一角度映射，防漂移。 */
fun dialSectorStarts(weights: List<Float>): List<Float> {
    val total = weights.fold(0f) { a, b -> a + b }
    val n = weights.size
    val starts = ArrayList<Float>(n)
    var acc = 0f
    for (w in weights) {
        starts.add(acc)
        acc += if (total <= 0) 1f / n else w / total
    }
    return starts
}

/** 第 i 扇区角宽分数。 */
fun dialSectorFraction(weights: List<Float>, i: Int): Float {
    val starts = dialSectorStarts(weights)
    return (if (i + 1 < weights.size) starts[i + 1] else 1f) - starts[i]
}

/** 扇环命中（权重版，纯函数）：面板局部坐标 → 扇区 index，未命中返回 null。
 *  锚点 center 在面板**外侧角**（象限对角），扇形只占朝屏内的 [sweep] 弧。
 *  扇区 index 0 贴水平方向，递增趋向竖直，镜像象限保序；手心弧域外、环带外一律 null。 */
fun dialHitRingWeighted(
    pos: Vec,
    center: Vec,
    side: DialSide,
    weights: List<Float>,
    inner: Float = DIAL_INNER_RADIUS,
    outer: Float = DIAL_OUTER_RADIUS,
    sweep: Float = DIAL_SWEEP_ANGLE,
): Int? {
    if (weights.isEmpty()) return null
    var dx = pos.x - center.x
    var dy = pos.y - center.y
    // 镜像归一到 canonical 象限（UP_LEFT：锚点右下、扇形向左上）再算角度
    if (side.mirrorX) dx = -dx
    if (side.mirrorY) dy = -dy
    val r = sqrt(dx * dx + dy * dy)
    if (r < inner || r > outer) return null
    val angle = atan2(dy, dx) // y 向下
    // canonical 手心弧域：锚点右下角，自 -180° 起向竖直扫 sweep
    val inHand = angle > -PI && angle <= -PI + sweep
    if (!inHand) return null
    // 归一化弧位 u ∈ [0,1]：0 贴水平、1 贴竖直边界（镜像保序）
    val u = ((angle + PI) / sweep).toFloat()
    val starts = dialSectorStarts(weights)
    for (i in weights.indices) {
        val end = if (i + 1 < weights.size) starts[i + 1] else 2f
        if (u < end) return i
    }
    return weights.size - 1
}

/** 扇环命中（等分版薄壳）。 */
fun dialHitRing(
    pos: Vec,
    center: Vec,
    side: DialSide,
    count: Int,
    inner: Float = DIAL_INNER_RADIUS,
    outer: Float = DIAL_OUTER_RADIUS,
    sweep: Float = DIAL_SWEEP_ANGLE,
): Int? = dialHitRingWeighted(pos, center, side, List(count) { 1f }, inner, outer, sweep)

/** 磁吸迟滞命中（权重版）：新 index 与旧不同、但夹角差在 [hysteresis] 度内时保持旧值。 */
fun dialHitRingHysteresisWeighted(
    pos: Vec,
    center: Vec,
    side: DialSide,
    weights: List<Float>,
    previous: Int?,
    inner: Float = DIAL_INNER_RADIUS,
    outer: Float = DIAL_OUTER_RADIUS,
    sweep: Float = DIAL_SWEEP_ANGLE,
    hysteresis: Float = DIAL_SECT_HYSTERESIS,
): Int? {
    val hit = dialHitRingWeighted(pos, center, side, weights, inner, outer, sweep)
    if (hit == null || previous == null || hit == previous) return hit
    val starts = dialSectorStarts(weights)
    fun frac(i: Int) = dialSectorFraction(weights, i)
    var dx = pos.x - center.x
    var dy = pos.y - center.y
    if (side.mirrorX) dx = -dx
    if (side.mirrorY) dy = -dy
    val prevMidU = starts[previous] + frac(previous) / 2
    val prevMidDeg = -180.0 + prevMidU * sweep * 180 / PI
    val deg = atan2(dy, dx) * 180 / PI
    // 与相邻扇区共享的边界角（朝 hit 方向越过 prev 扇区半宽）
    val boundary = prevMidDeg + (if (hit > previous) 1.0 else -1.0) * frac(previous) * sweep * 180 / PI / 2
    return if (kotlin.math.abs(deg - boundary) <= hysteresis) previous else hit
}

/** 面板尺寸（象限无关，宿主定位共用）：扇弧包围盒 + hub 完整圆外扩余量。 */
fun dialPanelSize(geoLeafOuter: Float = DIAL_LEAF_OUTER_RADIUS, geoHub: Float = DIAL_HUB_RADIUS, sweep: Float = DIAL_SWEEP_ANGLE): Vec {
    val relOverhang = if (sweep > PI / 2) geoLeafOuter * cos((-PI + sweep).toDouble()).toFloat() else 0f
    return Vec(geoLeafOuter + maxOf(relOverhang, geoHub), geoLeafOuter + 4 + geoHub)
}

/** 锚点（hub 圆心）在面板内的位置（宿主定位共用）：canonical UP_LEFT = 扇叶侧贴边、
 *  锚点距对边 hub 半径内收——漏内收会让扇环/整圆整体外漂（真机实证）。 */
fun dialAnchorInPanel(panelSize: Vec, side: DialSide, geoLeafOuter: Float = DIAL_LEAF_OUTER_RADIUS, geoHub: Float = DIAL_HUB_RADIUS): Vec = Vec(
    if (side.mirrorX) panelSize.x - geoLeafOuter else geoLeafOuter,
    if (side.mirrorY) geoHub else panelSize.y - geoHub,
)
