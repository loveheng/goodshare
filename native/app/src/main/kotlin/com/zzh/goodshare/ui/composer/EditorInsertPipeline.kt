package com.zzh.goodshare.ui.composer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.zzh.goodshare.core.composer.NoteMediaKind
import com.zzh.goodshare.wiring.MediaPaths

/** 媒体获取链封装（两宿主同源；launcher 生命周期随编辑器）：
 *  选/拍 → copyToAppDir 落盘（local:// 相对标记，绝不写绝对路径）→ 后置校验 → 插入。
 *  拍照 maxWidth 2400 对位；视频门槛 mp4/mov 白名单 + 100MB 拦截 + >5min 非阻断确认。 */
internal class EditorInsertPipeline(
    private val onInsert: (String, NoteMediaKind) -> Unit,
    private val onFail: (String) -> Unit,
    private val onLongVideo: (String) -> Unit,
) {
    internal fun launchCamera(uri: Uri) {
        pending = uri
        cameraLauncher.launch(uri)
    }

    internal fun launchAlbum() {
        imageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    internal fun launchAlbumVideo() {
        videoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    internal fun launchCameraVideo(uri: Uri) {
        pending = uri
        videoCaptureLauncher.launch(uri)
    }

    private fun insertImage(uri: Uri?, maxDim: Int?) {
        if (uri == null) return
        val local = insertFromUri(contextHolder!!, uri, maxDim)
        if (local != null) onInsert(local, NoteMediaKind.IMAGE) else onFail("图片保存失败")
    }

    internal fun insertVideo(uri: Uri?) {
        if (uri == null) return
        val local = insertFromUri(contextHolder!!, uri)
        if (local == null) {
            onFail("视频保存失败")
            return
        }
        when (val gate = checkVideoGate(resolveMediaPath(local))) {
            is VideoGate.Block -> {
                deleteOrphan(resolveMediaPath(local))
                onFail(gate.reason)
            }
            VideoGate.LongVideo -> onLongVideo(resolveMediaPath(local))
            VideoGate.Ok -> onInsert(local, NoteMediaKind.VIDEO)
        }
    }

    internal val cameraLauncherCallback: (Boolean) -> Unit = { ok ->
        val uri = pending
        pending = null
        if (ok && uri != null) insertImage(uri, 2400)
    }
    internal val videoCaptureCallback: (Boolean) -> Unit = { ok ->
        val uri = pending
        pending = null
        if (ok && uri != null) insertVideo(uri)
    }
    internal val imageCallback: (Uri?) -> Unit = { uri -> if (uri != null) insertImage(uri, 2400) }
    internal val videoCallback: (Uri?) -> Unit = { uri -> if (uri != null) insertVideo(uri) }

    lateinit var cameraLauncher: androidx.activity.result.ActivityResultLauncher<Uri>
    lateinit var videoCaptureLauncher: androidx.activity.result.ActivityResultLauncher<Uri>
    lateinit var imageLauncher: androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest>
    lateinit var videoLauncher: androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest>
    private var pending: Uri? = null
    var contextHolder: android.content.Context? = null
}

/** 组合根：四个 launcher 随编辑器生命周期（pending uri 记在管道内跨回调持有）。 */
@Composable
internal fun rememberInsertPipeline(
    context: android.content.Context,
    onInsert: (String, NoteMediaKind) -> Unit,
    onFail: (String) -> Unit,
    onLongVideo: (String) -> Unit,
): EditorInsertPipeline {
    val pipeline = remember { EditorInsertPipeline(onInsert, onFail, onLongVideo) }
    pipeline.contextHolder = context.applicationContext
    pipeline.cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), pipeline.cameraLauncherCallback)
    pipeline.videoCaptureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo(), pipeline.videoCaptureCallback)
    pipeline.imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), pipeline.imageCallback)
    pipeline.videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), pipeline.videoCallback)
    return pipeline
}
