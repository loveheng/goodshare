package com.zzh.goodshare.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.wiring.MediaPaths
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import java.io.File
import java.util.Calendar

/**
 * 媒体路径解析端口（resolveLocalMediaSrc / rawFilePath→私有副本 对位；T4.2 平台面落装）。
 * path = `local://` 相对标记或库内相对路径 → 私有副本文件；null = 解析失败。
 * 装配缺席时卡面媒体分支回落图标头（见 CardMedia）——T4.2 接线后消除。
 */
fun interface MediaPathResolver {
    fun resolve(path: String): File?
}

/**
 * 瀑布流通用卡片（2026-09-30 改版拍板「瀑布式卡片布局」；behavior §3.6 逐字对位）：
 * 图片条目以真图铺卡顶（高度自适应原图比例，瀑布流错落），文本条目以预览文字为主体；
 * 底部统一元信息行。非图片条目高度由内容自然决定，瀑布流负责按实际高度排布。
 *
 * 按压保留默认 highlight（ripple 显式传入——主题层全局 indication=null 的豁免点）。
 * 常态标注叠加（AnnotatedImage）归 T4.14 画布族接线，本节点先渲染基础图。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContentCard(
    item: InboxItem,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    selected: Boolean = false,
    mediaResolver: MediaPathResolver? = MediaPaths,
) {
    Surface(
        shape = RoundedCornerShape(Radii.xl.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (selected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        modifier = modifier
            .clip(RoundedCornerShape(Radii.xl.dp))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                onClick = { onTap?.invoke() },
                onLongClick = { onLongPress?.invoke() },
            ),
    ) {
        Column {
            MediaRegion(item, mediaResolver)
            Column(
                Modifier.padding(
                    start = Insets.md.dp,
                    top = Insets.sm.dp,
                    end = Insets.md.dp,
                    bottom = Insets.sm.dp,
                ),
            ) {
                val preview = item.preview.ifEmpty { "（无文本内容）" }
                Text(
                    preview,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Insets.xs.dp))
                Text(
                    metaLine(item),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 元信息行：sourceApp · 相对时间 · #tags · 📎(非图片附件) · 🔒(锁定) join ' · '。 */
private fun metaLine(item: InboxItem): String {
    val parts = buildList {
        item.sourceApp?.takeIf { it.isNotEmpty() }?.let { add(it) }
        add(timeLabel(item.createdAt))
        if (item.tags.isNotEmpty()) add("#" + item.tags.joinToString(" #"))
        if (item.hasAttachment && !item.isImage) add("📎")
        if (item.editLocked) add("🔒")
    }
    return parts.joinToString(" · ")
}

/** 相对时间刻度：<1min 刚刚 / <60min N 分钟前 / <24h N 小时前 / <30天 N 天前 / 其余 yyyy-MM-dd。 */
private fun timeLabel(ms: Long): String {
    val created = Calendar.getInstance().apply { timeInMillis = ms }
    val diffMs = System.currentTimeMillis() - ms
    val minutes = diffMs / 60000
    val hours = diffMs / 3600000
    val days = diffMs / 86400000
    return when {
        minutes < 1 -> "刚刚"
        hours < 1 -> "$minutes 分钟前"
        days < 1 -> "$hours 小时前"
        days < 30 -> "$days 天前"
        else -> "%04d-%02d-%02d".format(
            created.get(Calendar.YEAR),
            created.get(Calendar.MONTH) + 1,
            created.get(Calendar.DAY_OF_MONTH),
        )
    }
}
