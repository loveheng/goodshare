package com.zzh.goodshare.ui.composer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.WrapText
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets

/** 动作行（2026-10-08 拍板：钉住高频 + 其余横滚）：钉住区=撤销/重做（误操作救命键
 *  藏进滚动区等于找不到后悔药）；横滚区=拍照/相册/录音/视频/md导入/软换行/标签
 *  （插入类聚合，md 紧跟视频语义同类相邻）；`_sending` 期间媒体/标签按钮禁用。
 *  视频按钮拉起二选一面板（相册首位——主路径收集心智）。 */
@Composable
internal fun EditorActionRow(
    state: NoteComposerEditorState,
    showTags: Boolean,
    modifier: Modifier = Modifier,
    onPhoto: () -> Unit,
    onAlbum: () -> Unit,
    onRecord: () -> Unit,
    onVideoSource: () -> Unit,
    onMdImport: () -> Unit,
    onTags: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val busy = state.sending
    Row(modifier) {
        IconButton(onClick = { state.undo() }, enabled = state.canUndo) {
            Icon(Icons.Outlined.Undo, contentDescription = "撤销")
        }
        IconButton(onClick = { state.redo() }, enabled = state.canRedo) {
            Icon(Icons.Outlined.Redo, contentDescription = "重做")
        }
        // 格式开关（方案 A 2026-11-27 拍板）：面板入口唯一化到工具行，FocusBadge 双入口退役；
        // selected=primary 橘红仅动作/选中口径
        IconButton(onClick = { state.panelOpen = !state.panelOpen }) {
            Text(
                "Aa",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.panelOpen) scheme.primary else scheme.onSurface,
                ),
                modifier = Modifier.semantics { contentDescription = "格式" },
            )
        }
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(end = Insets.sm.dp),
        ) {
            IconButton(onClick = onPhoto, enabled = !busy) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = "拍照插入")
            }
            IconButton(onClick = onAlbum, enabled = !busy) {
                Icon(Icons.Outlined.Photo, contentDescription = "相册插图")
            }
            IconButton(onClick = onRecord, enabled = !busy) {
                Icon(Icons.Outlined.MicNone, contentDescription = "录音插入")
            }
            IconButton(onClick = onVideoSource, enabled = !busy) {
                Icon(Icons.Outlined.MovieCreation, contentDescription = "视频插入")
            }
            IconButton(onClick = onMdImport, enabled = !busy) {
                Icon(Icons.Outlined.NoteAdd, contentDescription = "导入 Markdown 片段")
            }
            IconButton(onClick = { state.softBreak() }, enabled = !busy) {
                Icon(Icons.Outlined.WrapText, contentDescription = "换行（列表内续行）")
            }
            if (showTags && onTags != null) {
                IconButton(onClick = { state.closeFormatPanel(); onTags() }, enabled = !busy) {
                    BadgedBox(badge = {
                        if (state.pendingTags.isNotEmpty()) {
                            Badge { Text(state.pendingTags.size.toString()) }
                        }
                    }) {
                        Icon(Icons.Outlined.Tag, contentDescription = "标签")
                    }
                }
            }
        }
    }
}
