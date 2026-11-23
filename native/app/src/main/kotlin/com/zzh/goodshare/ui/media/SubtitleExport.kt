package com.zzh.goodshare.ui.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.ai.SubtitleFile
import com.zzh.goodshare.ui.pages.shareFile
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets

/** 字幕导出（exportSubtitles 对位；由三级能力页「字幕导出」独立能力调用，
 *  detail-two-zone §5.2——状态驱动 sheet，入口挂 T4.12 能力页装配锚）：
 *  列文件 → 选一个分享；空产物 toast '暂无字幕产物'。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubtitleExportSheet(itemId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var files by remember { mutableStateOf<List<SubtitleFile>?>(null) }
    LaunchedEffect(itemId) {
        files = SubtitleStore.listFiles(itemId)
        if (files.isNullOrEmpty()) {
            ToastManager.show("暂无字幕产物")
            onDismiss()
        }
    }
    val current = files ?: return
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = Insets.xl.dp)) {
            Text(
                "选择字幕文件分享",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.sm.dp),
            )
            for (f in current) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onDismiss()
                            shareFile(context, java.io.File(f.path), if (f.ext == "vtt") "text/vtt" else "application/x-subrip")
                        }
                        .padding(horizontal = Insets.lg.dp, vertical = Insets.md.dp),
                ) {
                    Icon(
                        if (f.lang == null) Icons.Outlined.Subtitles else Icons.Outlined.Translate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "导出 ${f.label}",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = Insets.lg.dp),
                    )
                }
            }
        }
    }
}
