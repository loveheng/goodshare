package com.zzh.goodshare.ui.annotation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** 放大镜取景参数（loupeTransform 纯函数结果；:app LoupeTransformTest 单测锁定）。 */
data class LoupeTransform(val scale: Float, val translationX: Float, val translationY: Float)

/**
 * 放大镜取景矩阵（annotation_loupe.loupeTransform 逐字，px 空间）：画布点 p →
 * 镜内坐标 = 镜心 + m·(p − 笔点)。笔点恒映到镜心 (radius, radius)——十字准星
 * 所指即手指下方的真实画布点；放大锚点=笔点，拖动时镜中内容随手指平滑跟随。
 */
fun loupeTransform(fingerX: Float, fingerY: Float, radius: Float, magnification: Float): LoupeTransform =
    LoupeTransform(
        scale = magnification,
        translationX = radius - magnification * fingerX,
        translationY = radius - magnification * fingerY,
    )

/**
 * 放大镜（annotation_loupe.dart 对位；SSOT：behavior/e4-annotation.md §5）：
 * 锚点级拖动时就近浮现被对准区域的放大视图（含十字准星）——「放大镜中世界，
 * 画布纹丝不动」。
 *
 * 技术纪律（§5.1）：**复渲染而非截屏**——镜内再渲染一遍图层（实时截屏法 60fps
 * 拖拽掉帧弃用）；镜中只渲染**原图 + 当前操作标注的本体线**（[onlyIds] 过滤），
 * 不做选中态/其他标注/吸附线。取景模型（2026-10-06 修指向偏差）：整张画布
 * （原图+当前标注，同一归一化参照系）1:1 复刻经 [loupeTransform] 平移+放大——
 * 笔点恒钉镜心，标注层与原图同一矩阵永不错位（graphicsLayer scale 环绕左上
 * 原点 + 平移 = translate∘scale 同一矩阵）。
 *
 * 边缘翻转（§5.1）由调用方（画布）计算挂载位：默认手指斜上方，贴顶翻下方、
 * 贴左翻右侧。图上叠加色（勿主题化）同 AnnotationRender 声明。
 *
 * [renderBackground] = 原图层 composable（与画布底图同一复渲染件）；
 * [renderOverlay] = 镜内标注层绘制（画布侧闭包 onlyIds 过滤的 paintAnnotations，
 * 与主画布同一渲染函数零漂移）。
 */
@Composable
fun AnnotationLoupe(
    canvasSize: IntSize,
    fingerX: Float,
    fingerY: Float,
    onlyIds: Set<String>,
    magnification: Float = 2f,
    radiusDp: Float = 56f,
    renderBackground: @Composable () -> Unit,
    renderOverlay: DrawScope.(Size) -> Unit,
) {
    val density = LocalDensity.current
    val radiusPx = with(density) { radiusDp.dp.toPx() }
    Box(
        Modifier
            .size((radiusDp * 2).dp)
            .shadow(elevation = 8.dp, shape = CircleShape, clip = false, ambientColor = Color(0x66000000), spotColor = Color(0x66000000))
            .clip(CircleShape)
            .background(Color.Black)
            .border(2.dp, Color(0xCCFFFFFF), CircleShape),
    ) {
        // 镜内取景层：画布全尺寸复刻（镜体是直径紧约束，直接放会被压扁——
        // requiredSize 强制画布全尺寸，超界由 clip(CircleShape) 裁掉；OverflowBox 对位）
        Box(
            Modifier
                .requiredSize(with(density) { canvasSize.width.toDp() }, with(density) { canvasSize.height.toDp() })
                .graphicsLayer {
                    val t = loupeTransform(fingerX, fingerY, radiusPx, magnification)
                    scaleX = t.scale
                    scaleY = t.scale
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = t.translationX
                    translationY = t.translationY
                },
        ) {
            renderBackground()
            Canvas(Modifier.matchParentSize()) {
                renderOverlay(Size(canvasSize.width.toFloat(), canvasSize.height.toFloat()))
            }
        }
        // 十字准星（28px 白 0xCC 1px 四段短线；非交互层）
        Crosshair(Modifier.align(Alignment.Center))
    }
}

/** 十字准星（annotation_loupe._CrosshairPainter 对位）。 */
@Composable
private fun Crosshair(modifier: Modifier = Modifier) {
    Canvas(modifier.size(28.dp)) {
        val paint = Color(0xCCFFFFFF)
        val c = Offset(size.width / 2, size.height / 2)
        drawLine(paint, c - Offset(10f, 0f), c - Offset(3f, 0f), strokeWidth = 1f)
        drawLine(paint, c + Offset(3f, 0f), c + Offset(10f, 0f), strokeWidth = 1f)
        drawLine(paint, c - Offset(0f, 10f), c - Offset(0f, 3f), strokeWidth = 1f)
        drawLine(paint, c + Offset(0f, 3f), c + Offset(0f, 10f), strokeWidth = 1f)
    }
}
