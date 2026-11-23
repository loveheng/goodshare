package com.zzh.goodshare.ui.dial

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min

/** 通用磁吸悬浮球（smart_floating_hub.dart 镜像；零业务语义可复用件，[T4.11] 裁决 A
 *  不挂载）：边界内跟手拖拽 + 松手磁吸最近缘 + tap/drag 手势分流（kTouchSlop 对位
 *  8dp 位移阈值）；位置以 position 注入——外部持有即天然跨页记忆/持久化（SSOT 在宿主）。
 *  四缘吸附：球心距左/右/上/下最近一边吸附该轴，另一轴保持松手位（钳制界内）。 */
@Composable
fun SmartFloatingHub(
    position: Offset,
    boundsPx: IntSize,
    ballPx: Float,
    onTap: () -> Unit,
    onPositionChange: (Offset) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDragEnd: () -> Unit = {},
    snapMs: Int = 160,
    content: @Composable () -> Unit = {},
) {
    var dragPos by remember { mutableStateOf<Offset?>(null) }
    var moved by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf(Offset.Zero) }
    val pos = dragPos ?: position
    val maxX = (boundsPx.width - ballPx).coerceAtLeast(0f)
    val maxY = (boundsPx.height - ballPx).coerceAtLeast(0f)
    val animX by animateFloatAsState(
        targetValue = pos.x,
        animationSpec = if (dragPos != null) snap() else tween(snapMs, easing = androidx.compose.animation.core.EaseOutCubic),
        label = "hubX",
    )
    val animY by animateFloatAsState(
        targetValue = pos.y,
        animationSpec = if (dragPos != null) snap() else tween(snapMs, easing = androidx.compose.animation.core.EaseOutCubic),
        label = "hubY",
    )
    Box(
        modifier
            .onSizeChanged { /* 宿主边界经 boundsPx 注入 */ }
            .graphicsLayer {
                translationX = animX
                translationY = animY
            }
            .size(ballPx.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { s ->
                        moved = false
                        start = s
                    },
                    onDragEnd = {
                        if (!moved) return@detectDragGestures
                        val p = dragPos ?: return@detectDragGestures
                        dragPos = null
                        // 四缘吸附（2026-10-04 拍板 AssistiveTouch 模式）：球心距四边最近者
                        // 吸附该轴，另一轴保持松手位——「缘上停留不遮内容流」底线保留
                        val cx = p.x + ballPx / 2
                        val cy = p.y + ballPx / 2
                        val dLeft = cx
                        val dRight = boundsPx.width - cx
                        val dTop = cy
                        val dBottom = boundsPx.height - cy
                        val nearestH = min(dLeft, dRight)
                        val nearestV = min(dTop, dBottom)
                        val x: Float
                        val y: Float
                        if (nearestH <= nearestV) {
                            x = if (dLeft <= dRight) 0f else maxX
                            y = p.y.coerceIn(0f, maxY)
                        } else {
                            x = p.x.coerceIn(0f, maxX)
                            y = if (dTop <= dBottom) 0f else maxY
                        }
                        onPositionChange(Offset(x, y))
                        onDragEnd()
                    },
                    onDragCancel = { dragPos = null },
                ) { change, amount ->
                    if (!moved && (change.position - start).getDistance() < 8f) return@detectDragGestures
                    moved = true
                    change.consume()
                    val base = dragPos ?: position
                    dragPos = Offset(
                        (base.x + amount.x).coerceIn(0f, maxX),
                        (base.y + amount.y).coerceIn(0f, maxY),
                    )
                    onPositionChange(dragPos!!)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures {
                    if (!moved) onTap() // 未超 slop 的松手=tap（宿主据此展开菜单/转盘）
                }
            },
    ) {
        content()
    }
}
