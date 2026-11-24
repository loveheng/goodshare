package com.zzh.goodshare.ui.composer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zzh.goodshare.core.composer.NoteMediaKind
import com.zzh.goodshare.core.composer.NoteMediaSeg
import com.zzh.goodshare.core.composer.NoteTextSeg
import com.zzh.goodshare.wiring.AppLifecycleHub
import com.zzh.goodshare.ui.capture.NoteVideoCaptureDialog
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.wiring.MediaPaths

/** 工具层固定高度（动作行单行；2026-10-04 四缘吸附拍板后格式行退役——悬浮球格式入口
 *  已被引导层取代（[T4.11] 裁决 A），写作区让出一行高度；作曲层滚动视口底边按它上移
 *  ——改这里必须同步考虑光标让位）。 */
internal const val TOOL_LAYER_DP = 48

/** 统一作曲编辑器（2026-10-03 编辑器统一拍板）：速记便签与详情页编辑态**同一实现**——
 *  分段作曲层（光标处插媒体卡）+ 动作行工具层 + 格式引导层（侧轨角标+贴键浮层），
 *  全程无 md 标记（所见即所得，序列化出口后移）。纯编辑器：保存路由/草稿持久化/
 *  面板外壳归宿主；宿主必须给**有界高度**（作曲层 LazyColumn 与浮层 Stack 挂载封装
 *  在本组件内部，宿主零感知）。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NoteComposerEditor(
    state: NoteComposerEditorState,
    modifier: Modifier = Modifier,
    onMediaReplace: ((NoteMediaSeg) -> Unit)? = null,
    showTags: Boolean = false,
    onTags: (() -> Unit)? = null,
    hintText: String = "记点什么…",
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    state.listScrollTo = { idx -> listState.requestScrollToItem(idx) }
    var showMdImport by remember { mutableStateOf(false) }
    var showRecord by remember { mutableStateOf(false) }
    var showVideoSource by remember { mutableStateOf(false) }
    var showVideoCapture by remember { mutableStateOf(false) } // 自建拍摄页（note_video_capture 对位 T4.13）
    var fullImage by remember { mutableStateOf<NoteMediaSeg?>(null) }
    var playVideo by remember { mutableStateOf<NoteMediaSeg?>(null) }
    var longVideoConfirm by remember { mutableStateOf<String?>(null) }
    // 媒体替换（详情长按换文件/重录，SSOT e4-typing §144/159）：target 非空期间所有
    // 获取路径（相册/拍摄/录音/长视频确认）就地改写 target.url；选源取消=url 不变无脏扩散。
    var replaceTarget by remember { mutableStateOf<NoteMediaSeg?>(null) }
    var showReplaceSource by remember { mutableStateOf(false) }
    fun consumeInsert(url: String, kind: NoteMediaKind) {
        val target = replaceTarget
        if (target != null) {
            replaceTarget = null
            state.replaceMedia(target, url)
        } else {
            state.insertMedia(url, kind)
        }
    }

    // ④ 修订（2026-11-24）：切后台不再自动收盘——退后台/回前台面板保持（用户拍板：
    // 面板不随输入法与后台切换折叠）；进程被杀重开由 QuickNoteCache.panelOpen 恢复

    // 媒体获取链（两宿主同源）：③ 场景切换=媒体/标签动作前收浮层（动作回调内完成）
    val pipeline = rememberInsertPipeline(
        context,
        onInsert = { url, kind -> consumeInsert(url, kind) },
        onFail = { msg -> com.zzh.goodshare.ui.components.ToastManager.show(msg, com.zzh.goodshare.ui.components.ToastKind.ERROR) },
        onLongVideo = { abs -> longVideoConfirm = abs },
    )

    Box(
        modifier
            // 硬件键盘撤销/重做（Ctrl/Cmd+Z、Ctrl+Y / Ctrl+Shift+Z）——比应用级默认
            // 映射更近，优先命中本编辑器栈
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    e.isCtrlPressed && e.key == Key.Z && e.isShiftPressed -> {
                        state.redo(); true
                    }
                    e.isCtrlPressed && e.key == Key.Y -> {
                        state.redo(); true
                    }
                    e.isCtrlPressed && e.key == Key.Z -> {
                        state.undo(); true
                    }
                    else -> false
                }
            }
            // ① 点空白聚焦文末（输入阻碍审计 P3）：未命中文本/媒体的点按落到此处；
            // TextField/媒体卡的点按在手势竞用中胜出，不受影响
            .pointerInput(Unit) {
                detectTapGestures {
                    (state.doc.segs.lastOrNull() as? NoteTextSeg)?.let {
                        state.focusSeg(it.id, it.spans.plain.length)
                    }
                }
            },
    ) {
        // 作曲层：满幅铺到工具层背后，内容超出内部滚动；视口底边止于工具层上沿
        //（光标与末段永不滑进工具层底下）；② 用户拖动滚动=离开格式态：自动收盘
        //（程序性滚动不受影响——interactionSource 仅手势拖拽置位）
        val dragged = listState.interactionSource.collectIsDraggedAsState()
        LaunchedEffect(dragged.value) {
            if (dragged.value) state.closeFormatPanel()
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(bottom = TOOL_LAYER_DP.dp),
            contentPadding = PaddingValues(top = Insets.xs.dp),
        ) {
            items(state.doc.segs.toList(), key = { seg ->
                (seg as? NoteTextSeg)?.id ?: "m_${System.identityHashCode(seg)}"
            }) { seg ->
                when (seg) {
                    is NoteTextSeg -> EditorSegField(
                        seg, state,
                        showHint = state.doc.segs.size == 1 && seg.spans.plain.isEmpty(),
                        hintText,
                    )
                    is NoteMediaSeg -> MediaCard(
                        seg,
                        onRemove = { state.removeMedia(seg) },
                        // 长按=换文件/重录（详情注入、速记不传；SSOT e4-typing §144/159）：
                        // 钩子非空即启用编辑器内替换流（按 kind 出源选 sheet，就地改写 url）
                        onLongPress = onMediaReplace?.let {
                            {
                                replaceTarget = seg
                                showReplaceSource = true
                            }
                        },
                        onImageView = { fullImage = seg },
                        onPlayVideo = { playVideo = seg },
                    )
                }
            }
        }
        // 工具层：独立覆盖底部，内容怎么滚都不消失（键盘弹起贴键盘上沿=宿主 imePadding 面）
        EditorActionRow(
            state = state,
            showTags = showTags,
            modifier = Modifier.fillMaxWidth().height(TOOL_LAYER_DP.dp).align(Alignment.BottomCenter),
            onPhoto = { pipeline.launchCamera(cameraImageUri(context)) },
            onAlbum = { pipeline.launchAlbum() },
            onRecord = { showRecord = true },
            onVideoSource = { showVideoSource = true },
            onMdImport = { showMdImport = true },
            onTags = onTags,
        )
        if (state.panelOpen) BlockFormatPanel(state, Modifier.align(Alignment.BottomCenter))
        // 调试仪器（format-panel）：IME 可见性时间线，与 closeFormatPanel 调用栈对齐
        val imeVisibleDebug = WindowInsets.isImeVisible
        LaunchedEffect(imeVisibleDebug) {
            android.util.Log.d("format-panel", "imeVisible=$imeVisibleDebug panelOpen=${state.panelOpen}")
        }
    }
    EditorDialogsHost(
        state = state,
        showMdImport = showMdImport,
        showRecord = showRecord,
        showVideoSource = showVideoSource,
        fullImage = fullImage,
        playVideo = playVideo,
        longVideoConfirm = longVideoConfirm,
        onDismissMdImport = { showMdImport = false },
        onImportMd = { showMdImport = false; state.importMd(it) },
        onDismissRecord = { showRecord = false },
        onSavedRecord = { showRecord = false; consumeInsert(it, NoteMediaKind.AUDIO) },
        onDismissVideoSource = { showVideoSource = false },
        onAlbumVideo = { showVideoSource = false; pipeline.launchAlbumVideo() },
        onCameraVideo = { showVideoSource = false; showVideoCapture = true },
        onDismissImage = { fullImage = null },
        onDismissVideo = { playVideo = null },
        onConfirmLongVideo = {
            val abs = longVideoConfirm
            if (abs != null) {
                consumeInsert(MediaPaths.toLocalMediaUrl(abs), NoteMediaKind.VIDEO)
                longVideoConfirm = null
            }
        },
        onCancelLongVideo = {
            longVideoConfirm?.let { deleteOrphan(it) }
            longVideoConfirm = null
        },
    )
    // 替换选源浮层（三类同口径按 kind 出源；取消=url 不变无脏扩散——SSOT e4-typing §159）
    if (showReplaceSource) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showReplaceSource = false }) {
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().padding(bottom = Insets.xl.dp),
            ) {
                androidx.compose.material3.Text(
                    "换文件（撤销可回退）",
                    style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    modifier = Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.sm.dp),
                )
                when (replaceTarget?.kind) {
                    NoteMediaKind.IMAGE -> {
                        ReplaceSourceItem("拍照") { showReplaceSource = false; pipeline.launchCamera(cameraImageUri(context)) }
                        ReplaceSourceItem("相册图片") { showReplaceSource = false; pipeline.launchAlbum() }
                    }
                    NoteMediaKind.VIDEO -> {
                        ReplaceSourceItem("录制视频") { showReplaceSource = false; showVideoCapture = true }
                        ReplaceSourceItem("相册视频") { showReplaceSource = false; pipeline.launchAlbumVideo() }
                    }
                    NoteMediaKind.AUDIO -> ReplaceSourceItem("重录") { showReplaceSource = false; showRecord = true }
                    else -> {}
                }
            }
        }
    }
    if (showVideoCapture) {
        // 自建拍摄页（T4.13）：拍到 ≤60s mp4 pop 路径 → 照走作曲器既有链（后置校验/降采样/插入）
        NoteVideoCaptureDialog(
            onResult = { path ->
                showVideoCapture = false
                if (path != null) {
                    pipeline.insertVideo(android.net.Uri.fromFile(java.io.File(path)))
                }
            },
        )
    }
}

internal fun resolveMediaPath(localUrl: String): String = MediaPaths.resolveLocalMediaSrc(localUrl)

/** 替换选源行（换文件/重录浮层单条目；点击即出浮层走既有获取链）。 */
@Composable
private fun ReplaceSourceItem(label: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Insets.lg.dp, vertical = Insets.md.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Text(
            label,
            style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
        )
    }
}
