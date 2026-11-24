package com.zzh.goodshare.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import com.zzh.goodshare.ui.theme.Insets
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.delay

/**
 * 单条目 tile（OverflowSheet 消费）：icon 26 + gap8 + labelMedium（danger→error，否则
 * onSurfaceVariant icon / onSurface 文字）+ checked 时顶部 3 间距 check 14 primary；
 * connected 无独立底、圆角改 sm。
 * 动效 440ms：Interval((idx*0.08).clamp(0,0.6)→+0.5) easeOutCubic；slide y 0.4→0；
 * fade 0→1；scale 0.92→1（动效意图逐字，禁现推）。
 */
@Composable
internal fun Tile(index: Int, item: OverflowItem, connected: Boolean, onClick: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val start = (index * 0.08f).coerceIn(0f, 0.6f)
        val end = (start + 0.5f).coerceIn(0f, 1f)
        delay((start * 440).toLong())
        progress.animateTo(
            1f,
            tween(((end - start) * 440).toInt().coerceAtLeast(1), easing = EaseOutCubic),
        )
    }
    val scheme = MaterialTheme.colorScheme
    val iconColor = if (item.danger) scheme.error else scheme.onSurfaceVariant
    Box(
        Modifier
            .graphicsLayer {
                val p = progress.value
                alpha = p
                scaleX = 0.92f + 0.08f * p
                scaleY = 0.92f + 0.08f * p
                translationY = (1f - p) * 0.4f * size.height
            }
            .clickable(
                interactionSource = MutableInteractionSource(),
                indication = null,
                onClick = onClick,
            ),
    ) {
        // mymind 行卡（2026-11-24 重设计）：40dp 圆角图标底 + label 左对齐 + 尾部勾；
        // 横排窄列折行观感（临时页感）由纵排行布局消解
        val content: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .background(scheme.surfaceContainerHighest, RoundedCornerShape(Radii.md.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(item.icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    item.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (item.danger) scheme.error else scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (item.checked) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (connected) {
            Column(Modifier.padding(vertical = Insets.md.dp, horizontal = Insets.md.dp)) { content() }
        } else {
            Surface(
                shape = RoundedCornerShape(Radii.md.dp),
                color = scheme.surfaceContainerHigh,
                content = { Column(Modifier.padding(vertical = 6.dp, horizontal = Insets.md.dp)) { content() } },
            )
        }
    }
}
