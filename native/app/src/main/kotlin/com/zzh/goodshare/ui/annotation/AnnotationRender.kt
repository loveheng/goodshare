package com.zzh.goodshare.ui.annotation

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.zzh.goodshare.core.model.Annotation
import com.zzh.goodshare.core.model.AnnotationType
import com.zzh.goodshare.core.model.NormPoint
import com.zzh.goodshare.core.model.assignPinNumbers
import com.zzh.goodshare.core.model.anchorsOf
import kotlin.math.roundToInt

/**
 * 标注渲染纯函数（annotation_painter.dart 对位；SSOT：behavior/e4-annotation.md §4）。
 *
 * **同一入口 [paintAnnotations] 服务三个消费方**，保证所见即所得：
 * 1. 画布叠加层（编辑态 Canvas）
 * 2. loupe 镜中复渲染（onlyIds 过滤只画当前操作标注本体线）
 * 3. 导出合成（Picture 离屏 record → PNG）
 *
 * 入参只有 DrawScope + 标注列表 + 画布尺寸（归一化坐标 → 像素的唯一换算口），
 * 不持状态、不触 IO。序号由 assignPinNumbers（:core，渲染时按列表顺序动态算）。
 *
 * **图上叠加色声明（勿主题化）**：下列白/半透黑系是画布「墨水」——底是任意用户
 * 图片而非 App 表面，白+黑投影对任意底图成立；主题 onSurface 暖白/onSurfaceVariant
 * 灰为暗室底设计，放白底截图会隐身。不接主题、不做调色板入参（e4-annotation §4）。
 */

/** 锚点描边深墨蓝黑（与主题 surfaceContainer 同值但各自声明——纯函数无 Theme）。 */
val kAnchorStroke = Color(0xFF1C1F27)

/** 文字标注半透明底框（对比度纪律：斑斓底图上可读）。 */
private val kTextBackdrop = Color(0x99000000)

/** 标注颜色解析（hex→Color；6 位补 FF 前缀；长度非 6/8 回落默认红——painter _colorOf 对位）。 */
fun annotationColorOf(hex: String): Color {
    val h = hex.removePrefix("#")
    if (h.length != 6 && h.length != 8) return Color(0xFFFF3B30)
    return runCatching { Color(h.toLong(16).toInt()) }.getOrDefault(Color(0xFFFF3B30))
}

/**
 * 把全部标注画上画布（像素坐标 = 归一化 × size）。
 *
 * [onlyIds]：非空时只画这些 ID（loupe「只渲染当前操作标注」用）；
 * [selectedId]：画选中框 + 锚点小圆点（导出合成不传——导出无选中态）；
 * [anchorIndex]：锚点级选中时放大高亮该锚点（§4 视觉区分必须明显）；
 * [textMeasurer]/[density]：文字/pin 徽章排版口——density 须与坐标空间一致
 * （屏上=显示密度 fontScale=1〔Flutter TextPainter 不随系统字号缩放〕；
 * 导出=Density(1f) 直用图片像素空间）；文字尺寸按目标像素换算 sp。
 */
fun DrawScope.paintAnnotations(
    size: Size,
    annotations: List<Annotation>,
    textMeasurer: TextMeasurer,
    density: Density,
    onlyIds: Set<String>? = null,
    selectedId: String? = null,
    anchorIndex: Int? = null,
) {
    val numbers = assignPinNumbers(annotations)
    for (a in annotations) {
        if (onlyIds != null && a.id !in onlyIds) continue
        paintOne(a, size, selected = a.id == selectedId, anchorIndex = if (a.id == selectedId) anchorIndex else null, textMeasurer, density)
        if (a.type == AnnotationType.number) {
            paintPinBadge(a, size, numbers[a.id] ?: 0, textMeasurer, density)
        }
    }
    if (selectedId != null) {
        annotations.firstOrNull { it.id == selectedId }?.let {
            paintSelectionOverlay(it, size, anchorIndex)
        }
    }
}

private fun DrawScope.paintOne(
    a: Annotation,
    size: Size,
    selected: Boolean,
    anchorIndex: Int?,
    textMeasurer: TextMeasurer,
    density: Density,
) {
    val color = annotationColorOf(a.color)
    val filled = a.filled && a.type == AnnotationType.rect
    // 线宽：相对原图短边比例 clamp 2~12px（§5.1 对比度纪律；minDimension=shortestSide 对位）
    val strokeW = (a.strokeW * size.minDimension).coerceIn(2.0, 12.0).toFloat()
    // 对比度增强对位：Flutter 垫 MaskFilter.blur(solid,1.5) 极淡黑投影防固定色板
    // 融进底图；Compose DrawScope 无 maskFilter 直通——以略宽低透明黑描边垫底
    // 等效呈现（halo 技法，宽 = 主线 + 3px；三消费方共用本函数零漂移）。
    if (!filled) {
        val halo = PaintPath(color = Color(0x40000000), width = strokeW + 3f)
        drawShapePath(a, size, halo)
    }
    drawShapePath(a, size, PaintPath(color = color, width = strokeW, filled = filled))
    if (a.type == AnnotationType.text) paintText(a, size, textMeasurer, density)
}

/** 单条形状绘制参数（主线/垫底 halo 复用同一几何分支）。 */
private data class PaintPath(val color: Color, val width: Float, val filled: Boolean = false)

private fun DrawScope.drawShapePath(a: Annotation, size: Size, p: PaintPath) {
    fun px(pt: NormPoint) = Offset((pt.x * size.width).toFloat(), (pt.y * size.height).toFloat())
    when (a.type) {
        AnnotationType.arrow -> {
            if (a.points.size < 2) return
            val head = px(a.points[0])
            val tail = px(a.points[1])
            if (p.filled) return
            drawLine(p.color, tail, head, strokeWidth = p.width, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawArrowHead(head, tail, p.width * 3, p.color)
        }
        AnnotationType.rect -> {
            if (a.points.size < 2) return
            val p0 = px(a.points[0])
            val p1 = px(a.points[1])
            val rect = Rect(minOf(p0.x, p1.x), minOf(p0.y, p1.y), maxOf(p0.x, p1.x), maxOf(p0.y, p1.y))
            if (p.filled) {
                drawRoundRect(p.color, topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(8f, 8f))
            } else {
                drawRoundRect(p.color, topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(8f, 8f), style = Stroke(p.width))
            }
        }
        AnnotationType.free -> {
            if (a.points.size < 2 || p.filled) return
            val path = Path().apply {
                moveTo(px(a.points[0]).x, px(a.points[0]).y)
                for (i in 1 until a.points.size) lineTo(px(a.points[i]).x, px(a.points[i]).y)
            }
            drawPath(path, p.color, style = Stroke(p.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        AnnotationType.number -> return // 序号角标走 paintPinBadge
        AnnotationType.text -> return // 文字走 paintText（底框+字一体）
    }
}

/** 箭头三角头（len=strokeWidth×3；painter _drawArrowHead 对位）。 */
private fun DrawScope.drawArrowHead(head: Offset, tail: Offset, len: Float, color: Color) {
    val dir = head - tail
    val dist = kotlin.math.sqrt(dir.x * dir.x + dir.y * dir.y)
    if (dist == 0f) return
    val ux = dir.x / dist
    val uy = dir.y / dist
    val pxPerp = -uy
    val pyPerp = ux
    val p1 = Offset(head.x - ux * len + pxPerp * len * 0.5f, head.y - uy * len + pyPerp * len * 0.5f)
    val p2 = Offset(head.x - ux * len - pxPerp * len * 0.5f, head.y - uy * len - pyPerp * len * 0.5f)
    val path = Path().apply {
        moveTo(head.x, head.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        close()
    }
    drawPath(path, color)
}

/** 文字标注：动态宽高 maxWidth 0.8 图宽自动换行 + 半透明底框（内边 4/3px）。 */
private fun DrawScope.paintText(a: Annotation, size: Size, textMeasurer: TextMeasurer, density: Density) {
    val text = a.text ?: return
    if (text.isEmpty() || a.points.isEmpty()) return
    val origin = Offset((a.points.first().x * size.width).toFloat(), (a.points.first().y * size.height).toFloat())
    // 目标像素字号 → 按传入 density 换算 sp（fontScale=1 保证 px=sp×density 精确还原）
    val fontSizePx = (a.fontSize * size.minDimension).coerceIn(10.0, 64.0).toFloat()
    val fontSizeSp = (fontSizePx / density.density).sp
    val layout = textMeasurer.measure(
        androidx.compose.ui.text.AnnotatedString(text),
        TextStyle(color = annotationColorOf(a.color), fontSize = fontSizeSp, textAlign = TextAlign.Left),
        constraints = Constraints(maxWidth = (size.width * 0.8).roundToInt()),
    )
    drawRoundRect(
        kTextBackdrop,
        topLeft = origin,
        size = Size(layout.size.width + 8f, layout.size.height + 6f),
        cornerRadius = CornerRadius(4f, 4f),
    )
    drawText(layout, topLeft = Offset(origin.x + 4f, origin.y + 3f))
}

/** 序号 pin 圆徽章：r=0.03×短边 clamp 12~32，白字 bold r×1.2。 */
private fun DrawScope.paintPinBadge(a: Annotation, size: Size, number: Int, textMeasurer: TextMeasurer, density: Density) {
    if (a.points.isEmpty()) return
    val center = Offset((a.points.first().x * size.width).toFloat(), (a.points.first().y * size.height).toFloat())
    val r = (0.03 * size.minDimension).coerceIn(12.0, 32.0).toFloat()
    drawCircle(annotationColorOf(a.color), radius = r, center = center)
    val fontSizeSp = ((r * 1.2f) / density.density).sp
    val layout = textMeasurer.measure(
        androidx.compose.ui.text.AnnotatedString("$number"),
        TextStyle(color = Color(0xFFFFFFFF), fontSize = fontSizeSp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
    )
    drawText(
        layout,
        topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f + 1f),
    )
}

/** 选中态叠加：全部锚点小圆点 + 锚点级当前锚点放大纯白（只画不参与命中）。 */
private fun DrawScope.paintSelectionOverlay(a: Annotation, size: Size, anchorIndex: Int?) {
    val anchors = anchorsOf(a)
    for ((i, pt) in anchors.withIndex()) {
        val c = Offset((pt.x * size.width).toFloat(), (pt.y * size.height).toFloat())
        val isHot = anchorIndex == i
        val r = if (isHot) 10f else 5f
        drawCircle(if (isHot) Color(0xFFFFFFFF) else Color(0xCCFFFFFF), radius = r, center = c)
        drawCircle(kAnchorStroke, radius = r, center = c, style = Stroke(1.5f))
    }
}
