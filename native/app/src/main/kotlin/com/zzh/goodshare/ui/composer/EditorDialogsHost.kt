package com.zzh.goodshare.ui.composer

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.zzh.goodshare.core.composer.NoteMediaKind
import com.zzh.goodshare.core.composer.NoteMediaSeg
import com.zzh.goodshare.wiring.MediaPaths

/** 编辑器弹框群挂载（随编辑器生命周期；md 导入/录音/视频源/全屏图/视频预览/长视频确认）。 */
@Composable
internal fun EditorDialogsHost(
    state: NoteComposerEditorState,
    showMdImport: Boolean,
    showRecord: Boolean,
    showVideoSource: Boolean,
    fullImage: NoteMediaSeg?,
    playVideo: NoteMediaSeg?,
    longVideoConfirm: String?,
    onDismissMdImport: () -> Unit,
    onImportMd: (String) -> Unit,
    onDismissRecord: () -> Unit,
    onSavedRecord: (String) -> Unit,
    onDismissVideoSource: () -> Unit,
    onAlbumVideo: () -> Unit,
    onCameraVideo: () -> Unit,
    onDismissImage: () -> Unit,
    onDismissVideo: () -> Unit,
    onConfirmLongVideo: () -> Unit,
    onCancelLongVideo: () -> Unit,
) {
    if (showMdImport) {
        MdImportDialog(onDismiss = onDismissMdImport, onImport = onImportMd)
    }
    if (showRecord) {
        RecordSheet(onDismiss = onDismissRecord, onSaved = onSavedRecord)
    }
    if (showVideoSource) {
        VideoSourceSheet(onDismiss = onDismissVideoSource, onAlbum = onAlbumVideo, onCamera = onCameraVideo)
    }
    fullImage?.let { seg ->
        androidx.compose.ui.window.Dialog(onDismissRequest = onDismissImage) {
            com.zzh.goodshare.ui.pages.ImageFullScreenDialog(seg.file, onDismiss = onDismissImage)
        }
    }
    playVideo?.let { seg ->
        VideoPreviewDialog(file = seg.file, onDismiss = onDismissVideo)
    }
    longVideoConfirm?.let { abs ->
        AlertDialog(
            onDismissRequest = onCancelLongVideo,
            title = { Text("视频较长") },
            text = { Text("嵌入可能加载较慢，仍要添加吗？") },
            confirmButton = { TextButton(onClick = onConfirmLongVideo) { Text("仍要添加") } },
            dismissButton = { TextButton(onClick = onCancelLongVideo) { Text("取消") } },
        )
    }
}
