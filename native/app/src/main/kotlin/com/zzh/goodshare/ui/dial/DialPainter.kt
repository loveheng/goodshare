package com.zzh.goodshare.ui.dial

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun disabledCats(spec: DialSpec, dynamic: Set<Int>): Set<Int> =
    spec.categories.indices.filter { spec.categories[it].disabled || dynamic.contains(it) }.toSet()

/** 扇环绘制（_DialPainter._paintRing 镜像）：扇区角域与 dialHitRingWeighted 同一映射
 *  （index 0 贴水平递增趋向竖直，paint 在 canonical 象限进行，镜像象限由外层 scale
 *  负系数翻转）；高亮 primaryContainer / 活动分类 secondaryContainer 持久着色。 */
internal fun DrawScope.drawRing(
    anchor: Vec,
    weights: List<Float>,
    inner: Float,
    outer: Float,
    highlight: Int?,
    disabled: Set<Int>,
    filled: Boolean,
    scheme: ColorScheme,
    alpha: Float,
) {
    val starts = dialSectorStarts(weights)
    for (i in weights.indices) {
        val frac = dialSectorFraction(weights, i)
        val isDisabled = disabled.contains(i)
        val highlighted = highlight == i && !isDisabled
        val isActive = filled && highlight == i && !isDisabled
        val sectorStart = (-PI + starts[i] * DIAL_SWEEP_ANGLE).toFloat()
        val sweepI = frac * DIAL_SWEEP_ANGLE
        val fill = when {
            isDisabled -> scheme.surfaceContainerHighest.copy(alpha = 0.5f)
            highlighted -> scheme.primaryContainer
            isActive && filled && highlight != null -> scheme.secondaryContainer
            else -> scheme.surfaceContainerHigh
        }
        val stroke = when {
            isDisabled -> scheme.outlineVariant.copy(alpha = 0.4f)
            highlighted -> scheme.primary
            else -> scheme.outlineVariant
        }
        val rectOuter = Rect(center = Offset(anchor.x, anchor.y), radius = outer)
        val rectInner = Rect(center = Offset(anchor.x, anchor.y), radius = inner)
        val path = Path().apply {
            arcTo(rectOuter, sectorStart, sweepI, false)
            arcTo(rectInner, sectorStart + sweepI, -sweepI, false)
            close()
        }
        drawPath(path, fill.copy(alpha = fill.alpha * alpha))
        drawPath(path, stroke.copy(alpha = stroke.alpha * alpha), style = Stroke(width = 1f))
    }
}

/** hub 盘面字 + 扇区文字定位（_sectorItem 镜像）：扇区中角（权重累计分数推得）、环带
 *  中径；盘面字恒定地标（2026-10-04 去路径字拍板：不再升级完整路径）；真实 Text
 *  无障碍可读。 */
@Composable
internal fun DialSectorLabels(
    spec: DialSpec,
    st: DialGestureState,
    side: DialSide,
    panelSize: Vec,
    currentLabel: String,
    hubLit: Boolean,
    appliedInner: Set<Int>,
    disabledCategories: Set<Int>,
    scheme: ColorScheme,
    leafT: Float,
    exiting: Boolean,
    exitAlpha: Float,
) {
    val anchor = dialAnchorInPanel(panelSize, side)
    val typography = MaterialTheme.typography
    val alpha = if (exiting) exitAlpha else 1f
    // hub 盘面字：当前所选格式（默认正文）
    Text(
        currentLabel,
        style = typography.labelLarge.copy(
            fontWeight = FontWeight.Bold,
            color = if (hubLit) scheme.onPrimaryContainer else scheme.onSurface,
        ),
        modifier = Modifier
            .offsetHub(anchor, panelSize)
            .graphicsAlpha(alpha),
    )
    val innerWeights = spec.categories.map { it.angleWeight }
    spec.categories.forEachIndexed { i, cat ->
        val uMid = dialSectorStarts(innerWeights)[i] + dialSectorFraction(innerWeights, i) / 2
        val mid = (-PI + uMid * DIAL_SWEEP_ANGLE).toFloat()
        val dir = Vec(
            if (side.mirrorX) -cos(mid) else cos(mid),
            if (side.mirrorY) -sin(mid) else sin(mid),
        )
        val radius = (DIAL_INNER_RADIUS + DIAL_OUTER_RADIUS) / 2
        val pos = anchor + Vec(dir.x * radius, dir.y * radius)
        val dimmed = cat.disabled || disabledCategories.contains(i)
        val highlighted = st.innerHighlight == i && !dimmed
        val applied = appliedInner.contains(i)
        Text(
            cat.label,
            style = typography.labelLarge.copy(
                fontWeight = if (highlighted || applied) FontWeight.Bold else FontWeight.SemiBold,
                color = when {
                    dimmed -> scheme.onSurfaceVariant.copy(alpha = 0.5f)
                    highlighted -> scheme.onPrimaryContainer
                    applied -> scheme.primary
                    else -> scheme.onSurface
                },
            ),
            modifier = Modifier
                .offsetHub(pos, panelSize)
                .graphicsAlpha(alpha),
        )
    }
    // 叶子文字（三级态；随错峰环带同径生长淡入）
    val leaves = st.stageCat?.let { spec.categories[it].leaves } ?: return
    val leafWeights = leaves.map { it.angleWeight }
    val starts = dialSectorStarts(leafWeights)
    leaves.forEachIndexed { i, leaf ->
        val uMid = starts[i] + dialSectorFraction(leafWeights, i) / 2
        val mid = (-PI + uMid * DIAL_SWEEP_ANGLE).toFloat()
        val dir = Vec(
            if (side.mirrorX) -cos(mid) else cos(mid),
            if (side.mirrorY) -sin(mid) else sin(mid),
        )
        val radius = ((DIAL_OUTER_RADIUS + DIAL_LEAF_OUTER_RADIUS) / 2) * (0.85f + 0.15f * leafT)
        val pos = anchor + Vec(dir.x * radius, dir.y * radius)
        val highlighted = st.leafHighlight == i
        Text(
            leaf.label,
            style = typography.labelLarge.copy(
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
                color = if (highlighted) scheme.onPrimaryContainer else scheme.onSurface,
            ),
            modifier = Modifier
                .offsetHub(pos, panelSize)
                .graphicsAlpha(leafT * alpha),
        )
    }
}

/** 扇区文字定位：offsetHub = graphicsLayer 平移到锚点（_sectorItem Positioned 对位；
 *  文字半宽居中偏差为走查校准项——未挂载组件）。 */
private fun Modifier.offsetHub(anchor: Vec, panelSize: Vec): Modifier =
    this.graphicsLayer {
        translationX = anchor.x
        translationY = anchor.y
    }

private fun Modifier.graphicsAlpha(a: Float): Modifier =
    this.alpha(a)
