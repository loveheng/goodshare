package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.ai.AsrCue
import com.zzh.goodshare.ui.theme.Insets

/** 字幕时间轴行：时间戳 56dp（m:ss.d 十分位）+ 文本 1 行 + 跳帧箭头独立热区
 *  （点行=编辑〔有保存通道时〕/点箭头=跳帧）。 */
@Composable
internal fun CueRow(c: AsrCue, onClick: (() -> Unit)?, onSeek: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clickable(enabled = onClick != null) { onClick?.invoke() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            fmtCueStamp(c.start),
            style = MaterialTheme.typography.labelSmall.copy(color = scheme.outline),
            modifier = Modifier.width(56.dp),
        )
        Text(
            c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
            modifier = Modifier.weight(1f),
        )
        if (onSeek != null) {
            // 箭头独立热区：点行=编辑，点箭头=跳帧
            Icon(
                Icons.Filled.PlayArrow, null, tint = scheme.outline,
                modifier = Modifier
                    .height(14.dp)
                    .width(14.dp)
                    .clickable { onSeek() }
                    .padding(start = Insets.xs.dp),
            )
        }
    }
}

/** 行内编辑行（拍板 18③：TextField 只改文本时间戳不可改，失焦/onSubmitted 落库）。 */
@Composable
internal fun CueEditRow(c: AsrCue, onSave: (String?) -> Unit) {
    var value by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(c.text)) }
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = { value = it },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    )
    // 提交口：失焦/onSubmitted 在外层处理——简化为文本变化即显保存钮（实然=onSubmitted）
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Text(
            "取消",
            style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary),
            modifier = Modifier.clickable { onSave(null) }.padding(4.dp),
        )
        Text(
            "保存",
            style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary),
            modifier = Modifier.clickable { onSave(value.text) }.padding(4.dp),
        )
    }
}

/** cue 起点秒 → m:ss.d（时间轴行首；与 formatElapsed 同族加十分位）。 */
internal fun fmtCueStamp(seconds: Double): String {
    val total = if (seconds < 0) 0.0 else seconds
    val s = total.toInt()
    val dec = (((total - s) * 10).toInt()).coerceIn(0, 9)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}.$dec"
}

/** 文件产物导出（§3.4 动词体系「导出」= 系统分享；文件不存在时明说）。 */
internal fun shareArtifactFile(path: String) {
    val f = java.io.File(path)
    if (!f.exists()) {
        android.util.Log.w("WorkflowTrack", "[DEGRADE] artifact file missing: $path")
        return
    }
    val ctx = com.zzh.goodshare.mcp.AppGraph.appContext ?: return
    com.zzh.goodshare.ui.pages.shareFile(ctx, f, "*/*")
}
