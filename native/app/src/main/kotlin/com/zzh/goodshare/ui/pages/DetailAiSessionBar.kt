package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.action.AiSessionPhase
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** AI 写回会话悬浮条（ai-writeback-revert §7；SSOT=behavior/e4-ai-diff.md）。
 *  controller 驱动（isOpen=false 时宿主不渲染 = 会话关闭零高度）；读态也持有
 *  （打开详情即见待决提示）。pending 给「查看对比 / 还原」，restored 给
 *  「恢复 AI 改动」——**无「接管」按钮**（接管 = settle 自动判定，源注释明示
 *  原 [接受] 已按设计移除：满意的自然动作 = 继续打字触发接管或关文档 flush，
 *  悬浮条随之退场）。flush 三口（退后台/deactivate/dispose）在 DetailPage；
 *  接管 Toast 与「查看 AI 历史」入口也由宿主 onTakeover 承载。 */
@Composable
internal fun AiSessionBar(
    phase: AiSessionPhase,
    summary: String,
    onViewDiff: () -> Unit,
    onRestore: () -> Unit,
    onReapply: () -> Unit,
) {
    val restored = phase == AiSessionPhase.restored
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Insets.md.dp, vertical = Insets.xs.dp)
            .clip(RoundedCornerShape(Radii.lg.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                RoundedCornerShape(Radii.lg.dp),
            )
            .padding(start = Insets.md.dp, top = Insets.sm.dp, end = Insets.sm.dp, bottom = Insets.sm.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (restored) Icons.Outlined.History else Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(Insets.sm.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (restored) "已还原到你的版本" else "AI 已改写这篇",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            if (!restored && summary.isNotEmpty()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!restored) {
            TextButton(onClick = onViewDiff) { Text("查看对比") }
        }
        TextButton(onClick = if (restored) onReapply else onRestore) {
            Text(if (restored) "恢复 AI 改动" else "还原")
        }
    }
}
