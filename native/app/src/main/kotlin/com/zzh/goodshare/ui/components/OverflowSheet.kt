package com.zzh.goodshare.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/**
 * `⋯` 功能面板（动词→容器词汇表：「低频/危险集合」唯一容器；behavior §3.4 逐字对位）：
 * mymind 风格从底部升起，圆角 + 柔阴影；条目错峰淡入 / 上移 / 微缩放。
 * 页面级次要动作不再散落 IconButton，统一收进此面板。
 */
data class OverflowItem(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val danger: Boolean = false,
    val checked: Boolean = false,
    /** 并入连接按钮组（与同组其它项连成一个整体容器，项间细分隔线）。 */
    val grouped: Boolean = false,
)

/** mymind 升起面板（页面局部组合：`var items by remember { mutableStateOf<List<OverflowItem>?>(null) }`，
 *  非空即弹出；[onDismiss] 收起）。视觉：透明承载 + 内嵌悬浮卡（md 侧边距 + xl 圆角，
 *  对位 Flutter 自绘 Surface 卡）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverflowSheet(
    items: List<OverflowItem>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        containerColor = Color.Transparent,
        scrimColor = Color(0x59000000), // black 35%
        dragHandle = null,
        shape = RectangleShape,
    ) {
        val grouped = items.filter { it.grouped }
        val standalone = items.filterNot { it.grouped }
        var idx = 0
        Column(Modifier.padding(horizontal = Insets.md.dp, vertical = 0.dp)) {
            Surface(
                shape = RoundedCornerShape(Radii.xl.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(
                        start = Insets.md.dp,
                        top = Insets.md.dp,
                        end = Insets.md.dp,
                        bottom = Insets.lg.dp,
                    ),
                ) {
                    // drag handle 36×4 outlineVariant 圆角 2，margin-bottom md
                    Box(
                        Modifier
                            .padding(bottom = Insets.md.dp)
                            .align(Alignment.CenterHorizontally)
                            .size(36.dp, 4.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)),
                    )
                    if (grouped.isNotEmpty()) {
                        ConnectedGroup(grouped, startIndex = idx, onDismiss = onDismiss)
                        idx += grouped.size
                    }
                    if (grouped.isNotEmpty() && standalone.isNotEmpty()) {
                        Spacer(Modifier.height(Insets.md.dp))
                    }
                    if (standalone.isNotEmpty()) {
                        Row {
                            for (s in standalone) {
                                Box(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                    Tile(idx++, s, connected = false, onClick = { onDismiss(); s.onClick() })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 连接按钮组：同类开关连成同一个容器，项间以细分隔线区隔（VerticalDivider 1px，indent 10）。 */
@Composable
private fun ConnectedGroup(items: List<OverflowItem>, startIndex: Int, onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radii.lg.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, item ->
                if (i > 0) {
                    VerticalDivider(
                        modifier = Modifier.height(56.dp),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                Box(Modifier.weight(1f)) {
                    Tile(startIndex + i, item, connected = true, onClick = { onDismiss(); item.onClick() })
                }
            }
        }
    }
}
