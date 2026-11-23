package com.zzh.goodshare.ui.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.ml.MediaAudioExportEngine
import com.zzh.goodshare.ui.pages.shareFile
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.wiring.MediaPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 提取音轨（extractAudioTrack 对位；由三级能力页「提取音轨」独立能力调用，
 *  detail-two-zone §5.2——本组件=状态驱动 sheet，入口挂 T4.12 能力页装配锚）。
 *
 *  **如实降级注记**：Dart AudioExportFormat.values 全列（copy/m4a/flac/wav），
 *  native 引擎只支持 copy（默认无损复制，不重编码）/m4a 两档——flac/wav 重编码
 *  随 E5 parity 批（设备编码器表约束），sheet 只列实然两档。 */
internal enum class AudioExportFormat(val label: String, val code: String) {
    COPY("无损复制（不重编码）", "copy"),
    M4A("m4a（AAC 重编码）", "m4a"),
}

private val exportScope = MainScope()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioTrackExportSheet(item: InboxItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = Insets.xl.dp)) {
            Text(
                "导出为（默认无损复制，不重编码）",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.sm.dp),
            )
            for (f in AudioExportFormat.entries) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onDismiss()
                            runAudioExtract(item, f, context)
                        }
                        .padding(horizontal = Insets.lg.dp, vertical = Insets.md.dp),
                ) {
                    Icon(
                        Icons.Outlined.AudioFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        f.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = Insets.lg.dp),
                    )
                }
            }
        }
    }
}

private fun runAudioExtract(item: InboxItem, fmt: AudioExportFormat, context: android.content.Context) {
    val path = item.rawFilePath ?: return
    if (path.isEmpty()) return
    ToastManager.show("正在提取音轨…")
    exportScope.launch {
        val out = File(MediaPaths.base(), "exports/audio_${item.id}.${fmt.code}")
        val dur = withContext(Dispatchers.IO) {
            try {
                MediaAudioExportEngine(context).export(path, out.path, fmt.code)
            } catch (e: Exception) {
                null
            }
        }
        if (dur == null) {
            // R1：失败原因给到人，不吞成统一文案
            ToastManager.show("提取失败：未知原因", ToastKind.ERROR)
            return@launch
        }
        shareFile(context, out, "audio/mp4")
    }
}
