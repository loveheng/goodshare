package com.zzh.goodshare.ui.capture

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBackIos
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.composer.RecordSheet
import com.zzh.goodshare.ui.composer.cameraImageUri
import com.zzh.goodshare.ui.composer.insertFromUri
import com.zzh.goodshare.wiring.AppLifecycleHub
import com.zzh.goodshare.wiring.MediaPaths
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 通用「添加」面板（lib/pages/add_sheet.dart + quick_note_sheet.dart 逐字对位；
 * behavior/e4-capture.md §6）。类型网格 7 项 2 列；选中后切该类型专用录入 UI，
 * 左上角返回类型选择。写入路径与系统分享同源（CollectCommand / TextCollector）。
 *
 * sourceApp 口径（实然照录）：无预选（导入资源全网格）=「笔记」；预选类型
 * （拍照一步直达）=「手动添加」。草稿面：文本类 draftId=quick_note（800ms 防抖 +
 * 退后台 flush；提交成功清草稿；失败不清可重试——R1）。
 */
private const val ADD_SHEET_DRAFT_ID = "quick_note"

/** 类型网格条目（Flutter _items 逐字）。 */
private val TYPE_GRID_ITEMS = listOf(
    InboxItem.TYPE_NOTE to "便签",
    InboxItem.TYPE_URL to "链接",
    InboxItem.TYPE_IMAGE to "图片",
    InboxItem.TYPE_CHATLOG to "聊天",
    InboxItem.TYPE_AUDIO to "录音/音频",
    InboxItem.TYPE_VIDEO to "视频",
    InboxItem.TYPE_DOCUMENT to "文档",
)

private fun gridIconOf(type: String): ImageVector = when (type) {
    InboxItem.TYPE_URL -> Icons.Outlined.Link
    InboxItem.TYPE_IMAGE -> Icons.Outlined.Image
    InboxItem.TYPE_VIDEO -> Icons.Outlined.Movie
    InboxItem.TYPE_AUDIO -> Icons.Outlined.Audiotrack
    InboxItem.TYPE_CHATLOG -> Icons.Outlined.Forum
    InboxItem.TYPE_DOCUMENT -> Icons.Outlined.InsertDriveFile
    else -> Icons.Outlined.Notes
}

/** 分类型标题（Flutter _modeLabel 逐字：聊天=「聊天（截图）」）。 */
private fun modeLabel(type: String): String = when (type) {
    InboxItem.TYPE_NOTE -> "便签"
    InboxItem.TYPE_URL -> "链接"
    InboxItem.TYPE_IMAGE -> "图片"
    InboxItem.TYPE_VIDEO -> "视频"
    InboxItem.TYPE_AUDIO -> "音频"
    InboxItem.TYPE_CHATLOG -> "聊天（截图）"
    InboxItem.TYPE_DOCUMENT -> "文档"
    else -> type
}

/** 「拍照 HH:MM」式标题（Flutter _titleFor 逐字）。 */
private fun titleFor(prefix: String): String {
    val now = Calendar.getInstance()
    return "$prefix ${now.get(Calendar.HOUR_OF_DAY)}:${
        now.get(Calendar.MINUTE).toString().padStart(2, '0')
    }"
}

private fun flushDraft(text: String) {
    try {
        AppGraph.drafts.save(ADD_SHEET_DRAFT_ID, ADD_SHEET_DRAFT_ID, text)
    } catch (e: Exception) {
        android.util.Log.w("AddSheet", "[DEGRADE] add_sheet_draft_save_failed", e)
    }
}

/** OpenDocument 显示名查询（音频文件原始文件名标题口径）。 */
private fun queryDisplayName(context: android.content.Context, uri: android.net.Uri): String? = try {
    context.contentResolver.query(
        uri,
        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
        null, null, null,
    )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
} catch (e: Exception) {
    null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheetHost(onDismiss: () -> Unit, initialType: String?) {
    var selected by remember { mutableStateOf(initialType) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sourceApp = if (initialType == null) "笔记" else "手动添加"

    // ── 草稿（文本类 url/note；800ms 防抖 + 退后台 flush + 成功清）──
    var draftText by remember { mutableStateOf("") }
    var draftRev by remember { mutableIntStateOf(0) }
    var debounceJob by remember { mutableStateOf<Job?>(null) }
    val latestDraft = rememberUpdatedState(draftText)
    LaunchedEffect(Unit) {
        draftText = withContext(Dispatchers.IO) {
            AppGraph.drafts.load(ADD_SHEET_DRAFT_ID).orEmpty()
        }
    }
    LaunchedEffect(draftRev) {
        if (draftRev > 0) {
            debounceJob?.cancel()
            debounceJob = launch(Dispatchers.IO) {
                delay(800)
                flushDraft(latestDraft.value)
            }
        }
    }
    DisposableEffect(Unit) {
        val job = CoroutineScope(Dispatchers.IO).launch {
            AppLifecycleHub.onBackgrounded.collect { flushDraft(latestDraft.value) }
        }
        onDispose {
            job.cancel()
            flushDraft(latestDraft.value)
        }
    }

    // ── 采集动作（launchers 稳定注册；IO 落盘 + 主线程 Toast；失败感知 R1）──
    var cameraPendingUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showRecord by remember { mutableStateOf(false) }

    /** 图片类（拍照/相册/聊天截图）：copyToAppDir + maxWidth 2400 降采样 → CollectCommand。 */
    fun collectImage(uri: android.net.Uri, asChatlog: Boolean) {
        scope.launch(Dispatchers.IO) {
            val savedAbs = try {
                insertFromUri(context, uri, 2400)?.let { MediaPaths.resolveLocalMediaSrc(it) }
            } catch (e: Exception) {
                null
            }
            if (savedAbs == null) {
                launch(Dispatchers.Main) { ToastManager.show("图片保存失败", ToastKind.ERROR) }
                return@launch
            }
            val title = if (asChatlog) titleFor("聊天截图") else titleFor("拍照")
            try {
                AppGraph.handler.execute(
                    CollectCommand(
                        itemType = InboxItem.TYPE_IMAGE,
                        sourceApp = sourceApp,
                        rawFilePath = savedAbs,
                        humanTitle = title,
                    ),
                )
                launch(Dispatchers.Main) {
                    ToastManager.show(
                        if (asChatlog) "截图已收集，待 AI 识别为聊天" else "图片已收集",
                        ToastKind.INFO,
                    )
                    onDismiss()
                }
            } catch (e: Exception) {
                launch(Dispatchers.Main) { ToastManager.show("收集失败：$e", ToastKind.ERROR) }
            }
        }
    }

    /** 附件类（视频/音频文件/文档）：copyToAppDir → CollectCommand；
     *  标题=落盘文件名（音频文件=原始显示名——Flutter _pickAudioFile 口径）。 */
    fun collectFile(uri: android.net.Uri, itemType: String, toast: String, namedTitle: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            val savedAbs = try {
                insertFromUri(context, uri)?.let { MediaPaths.resolveLocalMediaSrc(it) }
            } catch (e: Exception) {
                null
            }
            if (savedAbs == null) {
                launch(Dispatchers.Main) { ToastManager.show("文件保存失败", ToastKind.ERROR) }
                return@launch
            }
            val title = if (namedTitle) {
                queryDisplayName(context, uri) ?: savedAbs.substringAfterLast('/')
            } else {
                savedAbs.substringAfterLast('/')
            }
            try {
                AppGraph.handler.execute(
                    CollectCommand(
                        itemType = itemType,
                        sourceApp = sourceApp,
                        rawFilePath = savedAbs,
                        humanTitle = title,
                    ),
                )
                launch(Dispatchers.Main) {
                    ToastManager.show(toast, ToastKind.INFO)
                    onDismiss()
                }
            } catch (e: Exception) {
                launch(Dispatchers.Main) { ToastManager.show("收集失败：$e", ToastKind.ERROR) }
            }
        }
    }

    /** 文本保存（url/note 共用）：collectText 既有逻辑 → 成功清草稿+关面板+Toast。 */
    fun saveText(isUrl: Boolean) {
        scope.launch(Dispatchers.IO) {
            val text = latestDraft.value.trim()
            if (text.isEmpty()) {
                launch(Dispatchers.Main) { ToastManager.show("先写点什么吧", ToastKind.ERROR) }
                return@launch
            }
            try {
                val saved = AppGraph.collector.collectText(text, sourceApp = sourceApp)
                if (saved == null) {
                    launch(Dispatchers.Main) { ToastManager.show("保存失败", ToastKind.ERROR) }
                    return@launch
                }
                AppGraph.drafts.delete(ADD_SHEET_DRAFT_ID)
                launch(Dispatchers.Main) {
                    draftText = ""
                    draftRev = 0
                    ToastManager.show(
                        if (isUrl) "链接已收集，后台抓取正文中" else "已收集",
                        ToastKind.INFO,
                    )
                    onDismiss()
                }
            } catch (e: Exception) {
                // 失败不清草稿，面板留在原处可重试（R1）
                launch(Dispatchers.Main) { ToastManager.show("保存失败：$e", ToastKind.ERROR) }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraPendingUri
        if (ok && uri != null) collectImage(uri, asChatlog = false)
    }
    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { collectImage(it, asChatlog = false) }
    }
    val chatlogLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { collectImage(it, asChatlog = true) }
    }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { collectFile(it, InboxItem.TYPE_VIDEO, "视频已收集") }
    }
    val audioFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { collectFile(it, InboxItem.TYPE_AUDIO, "音频已收集", namedTitle = true) }
    }
    val documentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { collectFile(it, InboxItem.TYPE_DOCUMENT, "文档已收集") }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected != null) {
                    IconButton(
                        onClick = { selected = null },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBackIos,
                            contentDescription = "返回类型选择",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                val headerSel = selected
                Text(
                    if (headerSel == null) "添加" else "添加${modeLabel(headerSel)}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(end = 16.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            val sel = selected
            when (sel) {
                null -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(360.dp),
                    ) {
                        items(TYPE_GRID_ITEMS) { (type, label) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable { selected = type }
                                    .padding(horizontal = 14.dp),
                            ) {
                                Icon(
                                    gridIconOf(type),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                InboxItem.TYPE_URL -> {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = {
                            draftText = it
                            draftRev++
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        singleLine = true,
                        placeholder = { Text("粘贴链接地址，保存后自动离线抓取网页正文") },
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { saveText(isUrl = true) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    ) { Text("保存") }
                    Spacer(Modifier.height(16.dp))
                }

                InboxItem.TYPE_IMAGE -> {
                    MediaButtonRow("拍照收集", Icons.Outlined.PhotoCamera) {
                        val uri = cameraImageUri(context)
                        cameraPendingUri = uri
                        cameraLauncher.launch(uri)
                    }
                    MediaButtonRow("相册选图", Icons.Outlined.Image) {
                        imageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    Spacer(Modifier.height(16.dp))
                }

                InboxItem.TYPE_CHATLOG -> {
                    MediaButtonRow("选择聊天截图", Icons.Outlined.Image) {
                        chatlogLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    Spacer(Modifier.height(16.dp))
                }

                InboxItem.TYPE_VIDEO -> {
                    MediaButtonRow("选择视频", Icons.Outlined.Movie) {
                        videoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                    Spacer(Modifier.height(16.dp))
                }

                InboxItem.TYPE_AUDIO -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    ) {
                        FilledTonalIconButton(onClick = { showRecord = true }) {
                            Icon(Icons.Outlined.Audiotrack, contentDescription = "录音")
                        }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = { audioFileLauncher.launch(arrayOf("audio/*")) }) {
                            Text("选音频文件")
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                InboxItem.TYPE_DOCUMENT -> {
                    MediaButtonRow("选择文档", Icons.Outlined.InsertDriveFile) {
                        documentLauncher.launch(
                            arrayOf(
                                "application/pdf",
                                "application/msword",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/vnd.ms-excel",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/vnd.ms-powerpoint",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "text/plain",
                                "text/markdown",
                                "text/csv",
                                "application/epub+zip",
                            ),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }

                else -> {
                    // note/default：多行文本 + 拍照收集 + 保存（Flutter _noteBody 对位）
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = {
                            draftText = it
                            draftRev++
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        minLines = 4,
                        maxLines = 8,
                        placeholder = { Text("笔记一段话…（合并模式下同源连续笔记会追加为一条）") },
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        FilledTonalIconButton(
                            onClick = {
                                val uri = cameraImageUri(context)
                                cameraPendingUri = uri
                                cameraLauncher.launch(uri)
                            },
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Icon(Icons.Outlined.PhotoCamera, contentDescription = "拍照收集")
                        }
                        OutlinedButton(onClick = { saveText(isUrl = false) }) { Text("保存") }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (showRecord) {
        RecordSheet(
            onDismiss = { showRecord = false },
            onSaved = { path ->
                showRecord = false
                scope.launch(Dispatchers.IO) {
                    try {
                        // RecordSheet 回传 local:// 相对标记（作曲器插入约定）；Collect 通道
                        // 存绝对路径（Flutter _toggleRecord 实然：rawFilePath=绝对路径 parity）
                        val absPath = MediaPaths.resolveLocalMediaSrc(path)
                        AppGraph.handler.execute(
                            CollectCommand(
                                itemType = InboxItem.TYPE_AUDIO,
                                sourceApp = sourceApp,
                                rawFilePath = absPath,
                                humanTitle = titleFor("录音"),
                            ),
                        )
                        launch(Dispatchers.Main) {
                            ToastManager.show("录音已收集", ToastKind.INFO)
                            onDismiss()
                        }
                    } catch (e: Exception) {
                        launch(Dispatchers.Main) { ToastManager.show("收集失败：$e", ToastKind.ERROR) }
                    }
                }
            },
        )
    }
}

/** 满宽按钮行（Flutter _mediaButtons 对位：OutlinedButton.icon 纵排）。 */
@Composable
private fun MediaButtonRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
    Spacer(Modifier.height(8.dp))
}
