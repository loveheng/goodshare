package com.zzh.goodshare.ui.components

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** 顶部浮动卡（ToastHost 消费）：落点/形态/手势细节见 [ToastHost] 文档。 */
@Composable
internal fun ToastCard(t: ToastRequest) {
    val density = LocalDensity.current
    val dragAccum = remember { mutableFloatStateOf(0f) }
    val config = LocalConfiguration.current
    // 宽 = 屏宽 − 2×xl 居中（浮动卡质感，非全宽 Material 条）
    val cardWidth = (config.screenWidthDp - Insets.xl * 2).dp

    Surface(
        shape = RoundedCornerShape(Radii.lg.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 6.dp,
        modifier = Modifier
            .width(cardWidth)
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    if (delta < 0) {
                        dragAccum.floatValue += -delta
                        // 跟手收卡：拖拽超过 48dp 直接收（防驻留 error 半悬卡死）
                        if (dragAccum.floatValue > 48f * density.density) {
                            ToastManager.dismiss(t.seq)
                        }
                    }
                },
                onDragStopped = { velocity ->
                    // 上滑 fling 即走（velocity px/s → 逻辑阈值 -300）
                    if (velocity < -300f * density.density) {
                        ToastManager.dismiss(t.seq)
                    }
                    dragAccum.floatValue = 0f
                },
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.md.dp),
        ) {
            val icon = when (t.kind) {
                ToastKind.SUCCESS -> Icons.Filled.Check
                ToastKind.INFO -> Icons.Outlined.Info
                ToastKind.ERROR -> Icons.Outlined.ErrorOutline
            }
            val iconColor = if (t.kind == ToastKind.ERROR) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Insets.sm.dp))
            Text(
                t.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (t.kind == ToastKind.ERROR) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // Error 驻留档的行动点：tonal 小按钮视觉可扫（暗底上文字按钮易被当正文）。
            t.action?.let { act ->
                Spacer(Modifier.width(Insets.sm.dp))
                GoodshareTonalButton(onClick = act.onClick) { Text(act.label) }
            }
        }
    }
}
