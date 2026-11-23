package com.zzh.goodshare.core.model

/** 标注对象化几何与序号纯函数（lib/models/annotation_geometry.dart 逐字移植，
 *  image-markup.md §3/§4/§5）。全部纯函数、坐标归一化，UI/渲染层共用。
 *
 *  序号与身份解耦（防雪崩纪律）：schema 只存对象 ID，序号=渲染时按列表顺序动态计算。 */

/** 序号视图属性：按列表顺序给 number（pin）标注分配 1,2,3…（与 ID 解耦）；非 pin 不参与。 */
fun assignPinNumbers(annotations: List<Annotation>): Map<String, Int> {
    val out = linkedMapOf<String, Int>()
    var n = 0
    for (a in annotations) {
        if (a.type == AnnotationType.number) out[a.id] = ++n
    }
    return out
}

/** 锚点最小集：箭头/矩形=[头尾或对角两点]、pin/文字=[单锚]、笔迹=全轨迹。 */
fun anchorsOf(a: Annotation): List<NormPoint> = when (a.type) {
    AnnotationType.arrow, AnnotationType.rect ->
        if (a.points.size >= 2) a.points.subList(0, 2) else a.points
    AnnotationType.number, AnnotationType.text ->
        if (a.points.isNotEmpty()) listOf(a.points.first()) else emptyList()
    AnnotationType.free -> a.points
}

/** 命中结果（Dart record (annId, anchorIndex) 对位）。 */
data class AnchorHit(val annId: String, val anchorIndex: Int)

/** 就近吸附容错（§4）：容差内最近锚点，倒序=Z 上层优先；超阈 null。 */
fun hitAnchor(annotations: List<Annotation>, at: NormPoint, tolerance: Double = 0.03): AnchorHit? {
    var bestId: String? = null
    var bestIdx = -1
    var bestDist = tolerance
    for (a in annotations.reversed()) {
        val anchors = anchorsOf(a)
        for ((i, anchor) in anchors.withIndex()) {
            val d = dist(anchor, at)
            if (d <= bestDist) {
                bestDist = d
                bestId = a.id
                bestIdx = i
            }
        }
    }
    return if (bestId == null) null else AnchorHit(bestId, bestIdx)
}

/** 对象本体命中：最上层命中标注 ID，否则 null。 */
fun hitObject(annotations: List<Annotation>, at: NormPoint, tolerance: Double = 0.02): String? {
    for (a in annotations.reversed()) {
        if (hitsBody(a, at, tolerance)) return a.id
    }
    return null
}

private fun hitsBody(a: Annotation, at: NormPoint, tol: Double): Boolean {
    return when (a.type) {
        AnnotationType.rect, AnnotationType.text -> {
            if (a.points.size < 2) return false
            val l = minX(a); val r = maxX(a); val t = minY(a); val b = maxY(a)
            at.x >= l - tol && at.x <= r + tol && at.y >= t - tol && at.y <= b + tol
        }
        AnnotationType.arrow ->
            a.points.size >= 2 && segDist(a.points[0], a.points[1], at) <= tol
        AnnotationType.number ->
            a.points.isNotEmpty() && dist(a.points.first(), at) <= tol * 2
        AnnotationType.free -> {
            for (i in 0 until a.points.size - 1) {
                if (segDist(a.points[i], a.points[i + 1], at) <= tol) return true
            }
            false
        }
    }
}

/** 拖动锚点后重算几何（锚点位替换；越界索引原样返回）。 */
fun withAnchor(a: Annotation, anchorIndex: Int, newPos: NormPoint): Annotation {
    val pts = a.points.toMutableList()
    if (anchorIndex < 0 || anchorIndex >= pts.size) return a
    pts[anchorIndex] = newPos
    return a.copyWith(points = pts)
}

/** 整体移动（归一化增量平移）。 */
fun translated(a: Annotation, dx: Double, dy: Double): Annotation =
    a.copyWith(points = a.points.map { NormPoint(it.x + dx, it.y + dy) })

private fun dist(a: NormPoint, b: NormPoint): Double {
    val dx = a.x - b.x; val dy = a.y - b.y
    // 归一化坐标按各自维度缩放差异大——各维平方和直接比，无需严格欧氏（阈值同口径）。
    val v = dx * dx + dy * dy
    return if (v <= 0) 0.0 else newtonSqrt(v)
}

/** Dart `_sqrt` 逐字：24 轮牛顿迭代近似（行为怪点，禁换 kotlin.math.sqrt——低阶位钉样会漂）。 */
private fun newtonSqrt(v: Double): Double {
    val x = v
    var r = v / 2
    repeat(24) { r = (r + x / r) / 2 }
    return r
}

/** 点到线段最短距离（归一化）。 */
private fun segDist(a: NormPoint, b: NormPoint, p: NormPoint): Double {
    val abx = b.x - a.x; val aby = b.y - a.y
    val apx = p.x - a.x; val apy = p.y - a.y
    val lenSq = abx * abx + aby * aby
    val t = if (lenSq == 0.0) 0.0 else ((apx * abx + apy * aby) / lenSq).coerceIn(0.0, 1.0)
    val cx = a.x + abx * t; val cy = a.y + aby * t
    return dist(NormPoint(cx, cy), p)
}

private fun minX(a: Annotation) = a.points.map { it.x }.reduce { x, y -> if (x < y) x else y }
private fun maxX(a: Annotation) = a.points.map { it.x }.reduce { x, y -> if (x > y) x else y }
private fun minY(a: Annotation) = a.points.map { it.y }.reduce { x, y -> if (x < y) x else y }
private fun maxY(a: Annotation) = a.points.map { it.y }.reduce { x, y -> if (x > y) x else y }

// ── 吸附线（image-markup.md §5：拖锚点经过图片边缘/中心线/其他标注对齐线） ──

/** 吸附触觉两档（orthogonal=HapticFeedback.selectionClick 档 / align=lightImpact 档）。 */
enum class SnapHaptic { orthogonal, align }

/** 一条吸附线：归一化坐标下的竖/横直线位置 + 触觉语义。 */
data class SnapLine(val isVertical: Boolean, val x: Double, val y: Double, val haptic: SnapHaptic) {
    companion object {
        fun vertical(x: Double, y: Double, haptic: SnapHaptic) = SnapLine(true, x, y, haptic)
        fun horizontal(y: Double, x: Double, haptic: SnapHaptic) = SnapLine(false, x, y, haptic)
    }
}

/** 吸附解算结果（Dart record (point, lines) 对位）。 */
data class SnapResult(val point: NormPoint, val lines: List<SnapLine>)

/** 拖动锚点吸附解算：参照系=图片 0/0.5/1 三线 + 其他标注锚点 x/y；阈值归一化。 */
fun snapAnchorPoint(dragging: NormPoint, others: List<Annotation>, snapTolerance: Double = 0.015): SnapResult {
    val xs = mutableListOf<Pair<Double, SnapHaptic>>(
        0.0 to SnapHaptic.align, 0.5 to SnapHaptic.align, 1.0 to SnapHaptic.align,
    )
    val ys = mutableListOf<Pair<Double, SnapHaptic>>(
        0.0 to SnapHaptic.align, 0.5 to SnapHaptic.align, 1.0 to SnapHaptic.align,
    )
    for (a in others) for (pt in anchorsOf(a)) {
        xs.add(pt.x to SnapHaptic.align)
        ys.add(pt.y to SnapHaptic.align)
    }

    var x = dragging.x
    var y = dragging.y
    val lines = mutableListOf<SnapLine>()

    fun best(refs: List<Pair<Double, SnapHaptic>>, v: Double): Pair<Double, SnapHaptic>? {
        var bestRef: Pair<Double, SnapHaptic>? = null
        var bestD = snapTolerance
        for ((r, h) in refs) {
            val d = Math.abs(r - v)
            if (d <= bestD) {
                bestD = d
                bestRef = r to h
            }
        }
        return bestRef
    }

    best(xs, dragging.x)?.let { bx ->
        x = bx.first
        lines.add(SnapLine.vertical(bx.first, dragging.y, bx.second))
    }
    best(ys, dragging.y)?.let { by ->
        y = by.first
        lines.add(SnapLine.horizontal(by.first, dragging.x, by.second))
    }
    return SnapResult(NormPoint(x, y), lines)
}

/** Dart roundToDouble=远离零取整（禁换 rint 银行家舍入——负半值行为不同）。 */
private fun dartRound(v: Double): Double =
    (if (v >= 0) Math.floor(v + 0.5) else Math.ceil(v - 0.5))

/** 正交角度吸附结果（Dart record (point, angleRadians) 对位）。 */
data class OrthogonalSnap(val point: NormPoint, val angleRadians: Double)/** 正交角度吸附：方向角命中 0/45/90/135°（八向镜像）时修正到射线；tolerance 为弧度容差。 */
fun snapOrthogonal(start: NormPoint, current: NormPoint, tolerance: Double = 0.12): OrthogonalSnap? {
    val dx = current.x - start.x
    val dy = current.y - start.y
    if (dx == 0.0 && dy == 0.0) return null
    val angle = kotlin.math.atan2(dy, dx)
    val step = Math.PI / 4 // 45°
    val snapped = dartRound(angle / step) * step
    if (Math.abs(angle - snapped) > tolerance) return null
    val r = kotlin.math.sqrt(dx * dx + dy * dy)
    return OrthogonalSnap(
        NormPoint(
            (start.x + kotlin.math.cos(snapped) * r).coerceIn(0.0, 1.0),
            (start.y + kotlin.math.sin(snapped) * r).coerceIn(0.0, 1.0),
        ),
        snapped,
    )
}

/** 画布回写合并（image_annotator.mergeById 逐字）：画布持可见子集，拖拽结束按 id
 *  并回全表——隐藏项（不在 updates 里）数据原样保留（§6 显隐②，源测试钉住）。 */
fun mergeById(base: List<Annotation>, updates: List<Annotation>): List<Annotation> {
    val byId = updates.associateBy { it.id }
    return base.map { byId[it.id] ?: it }
}
