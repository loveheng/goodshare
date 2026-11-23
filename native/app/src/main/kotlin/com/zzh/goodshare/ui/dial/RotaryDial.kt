package com.zzh.goodshare.ui.dial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** 外半径/环带厚/中心圆/总弧角/起始角/命中余量/段间分隔（rotary_dial.dart kRotary*）。 */
const val ROTARY_RADIUS = 96f
const val ROTARY_RING_WIDTH = 26f
const val ROTARY_HUB_RADIUS = 58f
const val ROTARY_SWEEP_ANGLE = (3 * PI / 2).toFloat()
const val ROTARY_START_ANGLE = (3 * PI / 4).toFloat()
const val ROTARY_HIT_SLOP = 12f

/** 旋转模式：有级（档位吸附）/ 无级（连续值）。 */
enum class RotaryMode { STEPPED, CONTINUOUS }

/** 角度 → 归一化进度（0..1）：弧内线性；缺口区回就近端（end 侧半缺口=1，start 侧=0）。 */
fun rotaryProgressFromAngle(angle: Float, startAngle: Float = ROTARY_START_ANGLE, sweepAngle: Float = ROTARY_SWEEP_ANGLE): Float {
    val twoPi = (2 * PI).toFloat()
    var d = (angle - startAngle) % twoPi
    if (d < 0) d += twoPi
    if (d <= sweepAngle) return (d / sweepAngle).coerceIn(0f, 1f)
    val gap = twoPi - sweepAngle
    val overshoot = d - sweepAngle
    return if (overshoot < gap / 2) 1f else 0f
}

/** 可旋转圆盘（rotary_dial.dart 镜像；零业务语义可复用件，[T4.11] 裁决 A 不挂载）：
 *  有级=拖动换档触觉 tick+松手吸附段中心；无级=连续值回调。中心=名称+当前值盘面。 */
@Composable
fun RotaryDial(
    title: String,
    modifier: Modifier = Modifier,
    mode: RotaryMode = RotaryMode.STEPPED,
    items: List<RotaryItem> = emptyList(),
    index: Int = 0,
    value: Float = 0f,
    min: Float = 0f,
    max: Float = 1f,
    onIndexChanged: (Int) -> Unit = {},
    onValueChanged: (Float) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    var progress by remember { mutableFloatStateOf(0f) }
    var idx by remember { mutableIntStateOf(index) }
    var dragging by remember { mutableStateOf(false) }
    val snap = remember { Animatable(0f) }
    var snapFrom by remember { mutableFloatStateOf(0f) }
    var snapTo by remember { mutableFloatStateOf(0f) }
    val n = items.size

    // 初始播种
    androidx.compose.runtime.LaunchedEffect(mode, index) {
        if (mode == RotaryMode.STEPPED && n > 0) {
            idx = index.coerceIn(0, n - 1)
            progress = (idx + 0.5f) / n
        }
    }
    fun applyFromPointer(localX: Float, localY: Float) {
        val angle = atan2(localY - ROTARY_RADIUS, localX - ROTARY_RADIUS)
        val p = rotaryProgressFromAngle(angle)
        progress = p
        if (mode == RotaryMode.STEPPED && n > 0) {
            val newIdx = (p * n).toInt().coerceIn(0, n - 1)
            if (newIdx != idx) {
                idx = newIdx
                onIndexChanged(idx) // 拖动期实时回调
            }
        } else if (mode == RotaryMode.CONTINUOUS) {
            onValueChanged(min + p * (max - min))
        }
    }
    Canvas(
        modifier
            .size(ROTARY_RADIUS.dp * 2)
            .pointerInput(mode, items) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pd = ev.changes.first()
                        val p = Offset(pd.position.x, pd.position.y)
                        val dv = p - Offset(ROTARY_RADIUS, ROTARY_RADIUS)
                        val r = kotlin.math.sqrt(dv.x * dv.x + dv.y * dv.y)
                        when (ev.type) {
                            androidx.compose.ui.input.pointer.PointerEventType.Press -> {
                                // hub 内不响应（防中心误触跳值）；环带外扩命中区
                                if (r >= ROTARY_HUB_RADIUS && r <= ROTARY_RADIUS + ROTARY_HIT_SLOP) {
                                    dragging = true
                                    applyFromPointer(p.x, p.y)
                                }
                            }
                            androidx.compose.ui.input.pointer.PointerEventType.Move -> if (dragging) applyFromPointer(p.x, p.y)
                            androidx.compose.ui.input.pointer.PointerEventType.Release -> {
                                if (dragging && mode == RotaryMode.STEPPED && n > 0) {
                                    snapFrom = progress
                                    snapTo = (idx + 0.5f) / n // 松手吸附段中心
                                }
                                dragging = false
                            }
                        }
                    }
                }
            },
    ) {
        val center = Offset(ROTARY_RADIUS, ROTARY_RADIUS)
        val bandR = ROTARY_RADIUS - ROTARY_RING_WIDTH / 2
        val stroke = Stroke(width = ROTARY_RING_WIDTH)
        if (mode == RotaryMode.CONTINUOUS) {
            drawArc(scheme.surfaceContainerHighest, ROTARY_START_ANGLE, ROTARY_SWEEP_ANGLE, false, topLeft = Offset(bandR * -1 + ROTARY_RADIUS, bandR * -1 + ROTARY_RADIUS).let { Offset(ROTARY_RADIUS - bandR, ROTARY_RADIUS - bandR) }, size = Size(bandR * 2, bandR * 2), style = stroke)
            if (progress > 0) drawArc(scheme.primary, ROTARY_START_ANGLE, ROTARY_SWEEP_ANGLE * progress, false, topLeft = Offset(ROTARY_RADIUS - bandR, ROTARY_RADIUS - bandR), size = Size(bandR * 2, bandR * 2), style = stroke)
        } else if (n > 0) {
            val segSweep = ROTARY_SWEEP_ANGLE / n
            for (i in 0 until n) {
                val color = if (i == idx) scheme.primary else scheme.surfaceContainerHighest
                drawArc(color, ROTARY_START_ANGLE + i * segSweep + 0.026f, kotlin.math.max(segSweep - 0.052f, 0.001f), false, topLeft = Offset(ROTARY_RADIUS - bandR, ROTARY_RADIUS - bandR), size = Size(bandR * 2, bandR * 2), style = stroke)
            }
        }
        // 指示点：当前进度角、环带中径（旋转的「把手」）
        val ind = ROTARY_START_ANGLE + ROTARY_SWEEP_ANGLE * progress
        val indPos = Offset(ROTARY_RADIUS + cos(ind) * bandR, ROTARY_RADIUS + sin(ind) * bandR)
        drawCircle(scheme.onPrimary, ROTARY_RING_WIDTH * 0.28f, indPos)
        drawCircle(scheme.primary, ROTARY_RING_WIDTH * 0.28f, indPos, style = Stroke(2f))
        drawCircle(scheme.surfaceContainerHigh, ROTARY_HUB_RADIUS, center)
        drawCircle(scheme.outlineVariant, ROTARY_HUB_RADIUS, center, style = Stroke(1f))
    }
    // 吸附动画 + 中心盘面（名称+当前档位/值；真实 Text 可测可读）
    androidx.compose.runtime.LaunchedEffect(snapTo) {
        if (snapTo > 0 && mode == RotaryMode.STEPPED) {
            snap.snapTo(snapFrom)
            snap.animateTo(snapTo, tween(180, easing = CubicBezierEasing(0.2f, 0.8f, 0.4f, 1f)))
            progress = snap.value
        }
    }
    Box(modifier.size(ROTARY_RADIUS.dp * 2), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            val centerValue = when {
                mode == RotaryMode.STEPPED && n > 0 -> items[idx].label
                mode == RotaryMode.CONTINUOUS -> (min + progress * (max - min)).toString()
                else -> null
            }
            if (centerValue != null) {
                Text(
                    centerValue,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, color = scheme.primary),
                )
            }
        }
    }
}

data class RotaryItem(val label: String, val color: Color? = null)
