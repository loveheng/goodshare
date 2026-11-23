package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.model.ClipSegment
import com.zzh.goodshare.ui.theme.Insets

/** 切片区间展示面 + 独立能力结果卡（BlockWorkflowPage 扩展拆件）。 */

/** 毫秒 → m:ss（切片区间展示；与切片编辑器 _fmt 同口径）。 */
internal fun fmtClipMs(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** 切片区间展示列（区间/状态/note 与切片编辑器同口径，R1 同一份状态）。 */
@Composable
internal fun WorkflowClipsSection(clips: List<ClipSegment>, scheme: androidx.compose.material3.ColorScheme) {
    if (clips.isEmpty()) return
    Text(
        "切片区间",
        style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant, letterSpacing = 2.sp),
        modifier = Modifier.padding(horizontal = Insets.lg.dp).padding(top = Insets.md.dp),
    )
    Spacer(Modifier.height(Insets.sm.dp))
    for (seg in clips) {
        ClipSegmentCard(seg, scheme)
    }
    Text(
        "处理进度与产出在 AI 任务队列查看；区间编辑在正文中长按视频块 → 视频切片。",
        style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
        modifier = Modifier.padding(horizontal = Insets.lg.dp).padding(top = Insets.sm.dp),
    )
    Spacer(Modifier.height(Insets.md.dp))
}

/** 切片区间展示卡。 */
@Composable
internal fun ClipSegmentCard(seg: ClipSegment, scheme: androidx.compose.material3.ColorScheme) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Insets.lg.dp, vertical = Insets.xs.dp)
            .background(scheme.surfaceContainerHighest, RoundedCornerShape(8.dp))
            .padding(Insets.sm.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Bookmark, null, tint = scheme.onSurface, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            val status = when (seg.status) {
                "marked" -> "已标记"
                "processing" -> "处理中…"
                "done" -> "已完成"
                "failed" -> "失败"
                else -> seg.status
            }
            Text(
                "${fmtClipMs(seg.startMs)} → ${fmtClipMs(seg.endMs)} · $status",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
        }
        if (seg.note != null) {
            Text(
                seg.note!!,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = if (seg.status == "failed") scheme.error else scheme.onSurfaceVariant,
                ),
            )
        }
        if (!seg.summary.isNullOrEmpty()) {
            Text(
                seg.summary!!,
                maxLines = 3,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** 独立能力「已识别结果」展示面（块级化 2026-10-05）：分类/条码来自 block_artifacts；
 *  标注数来自 AnnotationStore（按 blockKey）；顶级 'item' 与行内 local:// 一致。
 *  三卡各自独立守卫（Flutter 实然——native 早退 cls/bc 双空连标注数一起吞掉=偏差，
 *  T4.14 修正：无分类/条码时标注数卡照常可见）。 */
@Composable
internal fun StandaloneResults(artifacts: BlockArtifactsView, executor: BlockExecutor, blockKey: String) {
    val scheme = MaterialTheme.colorScheme
    val cls = artifacts.text[BlockArtifactKind.CLASSIFICATION]
    val bc = artifacts.text[BlockArtifactKind.BARCODE]
    Column(Modifier.padding(top = Insets.md.dp)) {
        if (!cls.isNullOrBlank()) {
            ResultCard(scheme, Icons.Outlined.Sell, "分类", cls.split("\n").filter { it.isNotBlank() })
        }
        if (!bc.isNullOrBlank()) {
            ResultCard(scheme, Icons.Outlined.QrCode2, "条码 / 二维码", bc.split("\n").filter { it.isNotBlank() })
        }
        // 标注数（AnnotationStore 按 blockKey；编辑页关闭经 annotationCountRev 重读）
        val annotateRev = executor.annotationCountRev
        var count by remember(blockKey) { mutableIntStateOf(-1) }
        LaunchedEffect(blockKey, annotateRev) { count = try { executor.loadAnnotationCount(blockKey) } catch (e: Exception) { 0 } }
        if (count >= 0) {
            ResultCard(scheme, Icons.Outlined.EditNote, "标注", listOf("$count 处"))
        }
    }
}

@Composable
private fun ResultCard(scheme: androidx.compose.material3.ColorScheme, icon: ImageVector, title: String, lines: List<String>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Insets.lg.dp, vertical = Insets.xs.dp),
    ) {
        Column(Modifier.padding(Insets.md.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium.copy(color = scheme.onSurfaceVariant),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Spacer(Modifier.height(Insets.sm.dp))
            for (l in lines) {
                Text(l, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}
