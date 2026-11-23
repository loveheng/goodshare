package com.zzh.goodshare.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/**
 * 共享反馈三态（goodshare-ui「异步加载三态」单一实现；词汇表：加载中/空态/出错重试
 * 各自唯一容器，禁散落手写）。
 */

/** 统一加载态：居中转圈，无文案。 */
@Composable
fun LoadingView(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/**
 * 统一错误降级态：「加载失败，点击重试」。未捕获异常绝不抛红屏——错误必须可感知、可重试。
 */
@Composable
fun ErrorRetryView(
    modifier: Modifier = Modifier,
    message: String = "加载失败，点击重试",
    onRetry: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(Radii.md.dp))
                .clickable(
                    interactionSource = MutableInteractionSource(),
                    indication = null,
                    onClick = { onRetry?.invoke() },
                )
                .padding(Insets.lg.dp),
        ) {
            Icon(
                Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Insets.sm.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

/** 统一空态（mymind 口号式）：衬线口号 + 可选动作。禁裸「暂无 XX」；文案非动作教学。 */
@Composable
fun EmptyStateView(
    text: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PoeticText(text)
            if (action != null) {
                Spacer(Modifier.height(Insets.lg.dp))
                action()
            }
        }
    }
}
