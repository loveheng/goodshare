package com.zzh.goodshare.ui.annotation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowOutward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.LooksOne
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Square
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.model.Annotation
import com.zzh.goodshare.core.model.AnnotationType
import com.zzh.goodshare.core.model.assignPinNumbers

/** 类型展示词（annotation_list._typeLabel 对位：遮挡=rect 实心变体）。 */
private fun typeLabel(a: Annotation): String = when (a.type) {
    AnnotationType.arrow -> "箭头"
    AnnotationType.rect -> if (a.filled) "遮挡" else "矩形"
    AnnotationType.free -> "笔迹"
    AnnotationType.text -> "文字"
    AnnotationType.number -> "序号"
}

/** 行首类型图标（pin=序号角标 CircleAvatar 对位）。 */
private fun typeIcon(a: Annotation) = when (a.type) {
    AnnotationType.arrow -> Icons.Outlined.ArrowOutward
    AnnotationType.rect -> if (a.filled) Icons.Outlined.Square else Icons.Outlined.CropSquare
    AnnotationType.free -> Icons.Outlined.Gesture
    AnnotationType.text -> Icons.Outlined.TextFields
    AnnotationType.number -> Icons.Outlined.LooksOne
}

/**
 * 标注列表（annotation_list.dart 对位；SSOT：behavior/e4-annotation.md §7）：
 * 承载「找与管」，画布只承担「调」。
 *
 * 防膨胀纪律：五件事——**选中 / 删除 / 改色 / 进入调整 / 显隐**——不做搜索/
 * 折叠/分组/重排（不长成图层面板）；显隐是唯一的**视图态豁免**（不落盘、
 * 隐藏=不绘制不命中、选中自动复显〔宿主侧〕、导出所见即所得）。对象数预期
 * 个位数。序号 = 列表顺序动态计算（assignPinNumbers，:core），序号不因隐藏重排。
 *
 * 双向联动（§6）：点行 → 画布选中同步高亮（受控 selectedId）；图上选中 →
 * 本列表对应行高亮滚动到位（滚动动画 220ms 对位）。列表是绕开画布歧义的
 * **确定性通道** = 非手势替代路径（TalkBack 经行 contentDescription 可达）。
 */
@Composable
fun AnnotationListPanel(
    annotations: List<Annotation>,
    selectedId: String?,
    hiddenIds: Set<String>,
    onSelected: (String?) -> Unit,
    onDelete: (String) -> Unit,
    onCycleColor: (String) -> Unit,
    onEnterAdjust: (String) -> Unit,
    onToggleHidden: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    // 图上点中对象 → 对应行滚动到位（§6 双向联动的列表侧）
    LaunchedEffect(selectedId) {
        val idx = annotations.indexOfFirst { it.id == selectedId }
        if (idx >= 0) listState.animateScrollToItem(idx)
    }
    val numbers = remember(annotations) { assignPinNumbers(annotations) }

    if (annotations.isEmpty()) {
        Text(
            "还没有标注——用「标注工具」在图上添加",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        )
        return
    }
    LazyColumn(state = listState, modifier = modifier) {
        for ((i, a) in annotations.withIndex()) {
            item(key = a.id) {
                val selected = a.id == selectedId
                val hidden = a.id in hiddenIds
                val pinNo = numbers[a.id]
                // 隐藏行整行降透明（视图态的视觉表达），数据不动
                ListItem(
                    modifier = Modifier
                        .alpha(if (hidden) 0.45f else 1f)
                        .semantics {
                            contentDescription = typeLabel(a) +
                                (pinNo?.let { " $it" } ?: "") +
                                (a.text?.takeIf { t -> t.isNotEmpty() }?.let { "，$it" } ?: "")
                        }
                        .clickable { onSelected(if (selected) null else a.id) },
                    colors = ListItemDefaults.colors(
                        containerColor = if (selected) scheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
                    ),
                    leadingContent = {
                        if (pinNo != null) {
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .background(annotationColorOf(a.color), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$pinNo",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        } else {
                            Icon(typeIcon(a), contentDescription = null, tint = annotationColorOf(a.color))
                        }
                    },
                    headlineContent = { Text(typeLabel(a), style = MaterialTheme.typography.bodyMedium) },
                    supportingContent = a.text?.takeIf { t -> t.isNotEmpty() }?.let {
                        { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
                    },
                    trailingContent = {
                        Row {
                            // 显隐（视图态豁免，§6）：只改渲染不改数据
                            RowIconButton(description = if (hidden) "在图上显示" else "在图上隐藏", onClick = { onToggleHidden(a.id) }) {
                                Icon(
                                    if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = null,
                                )
                            }
                            // 改色：固定色板循环（§3）
                            RowIconButton(description = "换色", onClick = { onCycleColor(a.id) }) {
                                Icon(Icons.Outlined.Palette, contentDescription = null)
                            }
                            // 进入调整：锚点级编辑入口（列表是绕开画布歧义的确定性通道）
                            RowIconButton(description = "调整位置", onClick = { onEnterAdjust(a.id) }) {
                                Icon(Icons.Outlined.OpenWith, contentDescription = null)
                            }
                            RowIconButton(description = "删除", onClick = { onDelete(a.id) }) {
                                Icon(Icons.Outlined.Close, contentDescription = null)
                            }
                        }
                    },
                )
            }
        }
    }
}

/** 行内小图标钮（compact 密度 + TalkBack 中文 label——非手势替代路径）。 */
@Composable
private fun RowIconButton(description: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) {
        icon()
    }
}
