package com.zzh.goodshare.ui.annotation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zzh.goodshare.core.model.Annotation
import com.zzh.goodshare.core.model.AnnotationType
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.mergeById
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.pages.shareFile
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.AnnotationStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 固定色板（§3：颜色固定色板五色循环，无取色器）。 */
val kAnnotationPalette = listOf("#FF3B30", "#34C759", "#007AFF", "#FFCC00", "#000000")

/**
 * 全屏图片标注编辑页（image_annotator.dart + annotation_editor_page.dart 对位；
 * SSOT：behavior/e4-annotation.md §1/§2）。detail-two-zone §5.2 拍板：标注从
 * 二级页内联迁移至三级能力页「独立能力」入口——全聚焦编辑任务全屏形态。
 * 全屏淡入转场（§10-3）：ui-design §5「全屏淡入 快速 fade 无位移」=进入工具
 * 语境（Flutter 实然 FadeUpwards 含 ¼ 高上移——按设计语义落，任务书指明）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnotationEditorDialog(
    item: InboxItem,
    blockKey: String?,
    imagePath: String?,
    onDismiss: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        androidx.compose.animation.AnimatedVisibility(
            visible = shown,
            enter = androidx.compose.animation.fadeIn(tween(200)),
            exit = androidx.compose.animation.fadeOut(tween(150)),
        ) {
            Surface(Modifier.fillMaxSize()) {
                ImageAnnotator(item = item, blockKey = blockKey, imagePath = imagePath)
            }
        }
    }
}

/**
 * 标注编辑宿主（image_annotator._ImageAnnotatorState 对位）：装配画布/工具栏/
 * 列表/导出，持久化走 AnnotationStore——UI 只持交互态零 json。
 *
 * 职能边界（goodshare-arch「UI 只持交互态」）：本组件只做**装配与持久化**——
 * 加载 AnnotationStore、把画布/列表回调落 store；几何判定/渲染/选择状态机全部
 * 下沉 :core AnnotationGeometry / AnnotationRender / AnnotationCanvas。
 *
 * 状态恢复纪律（§10-2）：增删改**每变立即落盘**——进程杀恢复=数据零丢失的根基；
 * 页内交互态（选中/显隐/列表展开/生成模式/生成色）不恢复=实然照录。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageAnnotator(
    item: InboxItem,
    blockKey: String?,
    imagePath: String?,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // fontScale=1：标注渲染不随系统字号缩放（Flutter TextPainter 实然，§4）
    val d = LocalDensity.current
    val density = Density(d.density, fontScale = 1f)
    val fontFamilyResolver = LocalFontFamilyResolver.current
    // 直接构造 TextMeasurer（1.7.6 rememberTextMeasurer 只暴露 cacheSize 签名，
    // 无法锁 fontScale=1；标注文字不随系统字号缩放=Flutter TextPainter 实然口径）
    val textMeasurer = remember(fontFamilyResolver, density) {
        TextMeasurer(fontFamilyResolver, density, androidx.compose.ui.unit.LayoutDirection.Ltr, 8)
    }

    /** 块 key 解析（顶级 'item' / 行内 local://）：标注按 (item, bk) 落盘。 */
    val bk = blockKey ?: AnnotationStore.TOP_LEVEL_KEY
    val srcPath = imagePath ?: item.rawFilePath

    // ── 状态面（宿主持）──
    var list by remember(item.id, bk) { mutableStateOf<List<Annotation>>(emptyList()) }
    var loading by remember(item.id, bk) { mutableStateOf(true) }
    var image by remember(srcPath) { mutableStateOf<ImageBitmap?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) } // 受控选中（列表↔画布双向联动）
    var creatingType by remember { mutableStateOf<AnnotationType?>(null) } // 生成模式（工具栏发起）
    var color by remember { mutableStateOf("#FF3B30") }
    var createFilled by remember { mutableStateOf(false) } // 生成态实心（§3 隐私遮挡）
    var hiddenIds by remember { mutableStateOf(setOf<String>()) } // 显隐视图态，不落盘
    var listOpen by remember { mutableStateOf(false) } // 列表浮层展开态
    var interacting by remember { mutableStateOf(false) } // 手指在画布上 → 悬浮件瞬隐
    var exporting by remember { mutableStateOf(false) } // 导出合成进行中（重 IO，防重入）
    var pendingText by remember { mutableStateOf<Annotation?>(null) } // 文字标注待输入（§7）
    var pendingTextValue by remember { mutableStateOf(TextFieldValue("")) } // 输入框（每次新开=新草稿）

    LaunchedEffect(item.id, bk, srcPath) {
        val loaded = withContext(Dispatchers.IO) { AnnotationStore.load(item.id!!, bk) }
        val bmp = if (srcPath != null) {
            withContext(Dispatchers.IO) {
                runCatching { android.graphics.BitmapFactory.decodeFile(srcPath)?.asImageBitmap() }.getOrNull()
            }
        } else null
        list = loaded
        image = bmp
        loading = false
    }

    // ── 画布可见子集：隐藏 = 不绘制不命中（渲染/命中/吸附零特判，宿主滤数）──
    val visibleList = remember(list, hiddenIds) { list.filter { it.id !in hiddenIds } }

    /** 持久化（每变立即落盘=状态恢复纪律）。 */
    suspend fun persist(next: List<Annotation>) {
        withContext(Dispatchers.IO) { AnnotationStore.saveAll(item.id!!, next, bk) }
    }

    /** 确认入列：分配颜色/序号（z=列表长度），选中新对象，一次生成一个回操作态。 */
    fun addNow(a: Annotation, text: String? = null) {
        scope.launch {
            val toAdd = (if (text != null) a.copyWith(text = text) else a).copyWith(color = color, z = list.size)
            persist(list + toAdd)
            list = list + toAdd
            selectedId = toAdd.id
            creatingType = null
        }
    }

    /** 拖拽生成完成 → 自动入列。文字标注（§7）：tap 落点 → 弹输入 → 确认才入列
     *  （取消/空文本不产出且**仍在生成模式**——复位归工具栏，实然照录）。 */
    fun onAdded(a: Annotation) {
        if (a.type == AnnotationType.text) {
            pendingTextValue = TextFieldValue("")
            pendingText = a
            return
        }
        addNow(a)
    }

    /** 拖拽调整结束 → 整表回写（画布持可见子集，按 id 并回全表再落盘，隐藏项数据不丢）。 */
    fun onChanged(canvasList: List<Annotation>) {
        val merged = mergeById(list, canvasList)
        scope.launch {
            persist(merged)
            list = merged
        }
    }

    /** 删除（§6 列表）：直接删（无确认弹窗，实然照录）；删当前选中一并清选中。 */
    fun remove(id: String) {
        scope.launch {
            withContext(Dispatchers.IO) { AnnotationStore.remove(item.id!!, id, bk) }
            list = list.filter { it.id != id }
            if (selectedId == id) selectedId = null
            hiddenIds = hiddenIds - id
        }
    }

    /** 列表点行选中（§6 双向联动 + 显隐防死锁出口）：隐藏行被点 = 自动复显。 */
    fun onSelect(id: String?) {
        selectedId = id
        if (id != null && id in hiddenIds) hiddenIds = hiddenIds - id
    }

    /** 显隐切换（视图态豁免）：只改渲染不改数据；藏的是当前选中则清选中
     *  （画布上已不可见不可命中，选中态悬空无意义）。 */
    fun toggleHidden(id: String) {
        hiddenIds = if (id in hiddenIds) hiddenIds - id else hiddenIds + id
        if (selectedId != null && selectedId in hiddenIds) selectedId = null
    }

    /** 改色 = 固定色板循环（§3，无取色器）。 */
    fun cycleColor(id: String) {
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val curIdx = kAnnotationPalette.indexOf(list[idx].color).let { if (it < 0) 0 else it }
        val next = kAnnotationPalette[(curIdx + 1) % kAnnotationPalette.size]
        val updated = list[idx].copyWith(color = next)
        scope.launch {
            persist(list.mapIndexed { i, it -> if (i == idx) updated else it })
            list = list.mapIndexed { i, it -> if (i == idx) updated else it }
        }
    }

    /** 「调整」→ 锚点级编辑（§6 确定性通道）：预选该对象（若隐藏先复显——防死锁），
     *  画布直接拖锚点。与直接操纵同构，只是替用户完成选中两步。 */
    fun enterAdjust(id: String) = onSelect(id)

    /** 实心 Toggle（§3 隐私遮挡）：仅 rect 可切换（非 rect 选中=空操作）；无选中时切生成态。 */
    fun toggleFill() {
        val sel = selectedId
        if (sel != null) {
            val idx = list.indexOfFirst { it.id == sel }
            if (idx < 0 || list[idx].type != AnnotationType.rect) return
            val updated = list[idx].copyWith(filled = !list[idx].filled)
            scope.launch {
                persist(list.mapIndexed { i, it -> if (i == idx) updated else it })
                list = list.mapIndexed { i, it -> if (i == idx) updated else it }
            }
        } else {
            createFilled = !createFilled
        }
    }

    /** 导出合成（§7）：瞬时合成标注进图 → **新文件**（原条目数据不动）→
     *  系统分享。**所见即所得**（§6 显隐纪律④）：按画布当前可见集合成。 */
    fun exportAndShare() {
        if (visibleList.isEmpty()) {
            ToastManager.show("还没有标注，先在图上添加", kind = ToastKind.ERROR)
            return
        }
        if (srcPath == null) return
        exporting = true
        scope.launch {
            try {
                val path = exportCompositedImage(
                    imagePath = srcPath,
                    annotations = visibleList,
                    fontFamilyResolver = fontFamilyResolver,
                )
                shareFile(context, File(path), "image/png")
            } catch (e: Exception) {
                ToastManager.show("导出失败：$e", kind = ToastKind.ERROR)
            } finally {
                exporting = false
            }
        }
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (image == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("图片加载失败") }
        return
    }
    val bitmap = image!!

    Column(Modifier.fillMaxSize()) {
        // AppBar：无返回箭头（ui-design §3 出口=系统手势/返回键）+ 导出收右上
        TopAppBar(
            title = { Text("图片标注") },
            actions = {
                IconButton(
                    onClick = { exportAndShare() },
                    enabled = !exporting,
                    modifier = Modifier.semantics { contentDescription = "导出分享" },
                ) {
                    if (exporting) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.IosShare, contentDescription = null)
                    }
                }
            },
        )
        Box(Modifier.fillMaxSize().padding(top = Insets.sm.dp)) {
            // 画布全屏（2026-10-04 二次拍板：空间任务的图就是界面）
            AnnotationCanvas(
                annotations = visibleList,
                selectedId = selectedId,
                createType = creatingType,
                createFilled = createFilled,
                textMeasurer = textMeasurer,
                density = density,
                renderBackground = {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds, // BoxFit.fill 拉伸铺满（归一化同参照系）
                        modifier = Modifier.fillMaxSize(),
                    )
                },
                onAdded = ::onAdded,
                onChanged = ::onChanged,
                onSelectedChanged = ::onSelect,
                onInteractionChanged = { interacting = it },
                onCreateSettled = {}, // 复位在 onAdded / 工具栏取消（实然照录）
                modifier = Modifier.fillMaxSize(),
            )
            // 列表浮层展开时的「点外部收起」屏障：translucent——画布手势照常，
            // 只多一个 tap 收起出口（面板自身 opaque 不透传）
            if (listOpen) {
                Box(
                    Modifier
                        .matchParentSize()
                        .pointerInput(Unit) {
                            detectTapGestures { listOpen = false }
                        },
                )
            }
            // 右上列表小签（渐进披露入口；瞬隐纪律）
            Transient(Modifier.align(Alignment.TopEnd).padding(top = Insets.sm.dp, end = Insets.md.dp), interacting) {
                Surface(
                    color = scheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(Radii.lg.dp),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .semantics { contentDescription = "标注列表（${list.size}）" }
                        .clickable { listOpen = !listOpen },
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Outlined.FormatListBulleted,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            "标注列表（${list.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }
            // 列表浮层（五件事面板，宽 280 上限 45% 高；瞬隐纪律）
            Transient(Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = Insets.md.dp), interacting) {
                if (listOpen) {
                    Surface(
                        color = scheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(Radii.lg.dp),
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.45f).dp),
                    ) {
                        AnnotationListPanel(
                            annotations = list,
                            selectedId = selectedId,
                            hiddenIds = hiddenIds,
                            onSelected = ::onSelect,
                            onDelete = ::remove,
                            onCycleColor = ::cycleColor,
                            onEnterAdjust = ::enterAdjust,
                            onToggleHidden = ::toggleHidden,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            // 底部悬浮工具条（工具 + 色板同卡；瞬隐纪律）
            Transient(Modifier.align(Alignment.BottomCenter).padding(bottom = Insets.md.dp), interacting) {
                AnnotationToolbar(
                    activeType = creatingType,
                    currentFilled = selectedId?.let { s -> list.firstOrNull { it.id == s } }?.filled ?: createFilled,
                    fillAvailable = selectedId?.let { s -> list.firstOrNull { it.id == s } }?.let { it.type == AnnotationType.rect } ?: true,
                    palette = kAnnotationPalette,
                    currentColor = color,
                    onCreate = { t ->
                        creatingType = t
                        // 「遮挡」快捷入口保持当前实心态（实然照录，e4-annotation §2）
                        if (t != AnnotationType.rect) createFilled = false
                    },
                    onCancelCreate = { creatingType = null },
                    onToggleFill = ::toggleFill,
                    onColor = { color = it },
                )
            }
        }
    }

    // ── 文字输入两形态（§7 方向感知自动选择，不做规则碎片化）──
    pendingText?.let { ann ->
        val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (landscape) {
            // 横屏沉浸式全屏输入（软键盘遮 70%+ 画布的降级形态）：
            // [DEGRADE] BackdropFilter 毛玻璃缺位——半透明罩替代（成熟心智保结构）
            Dialog(onDismissRequest = { pendingText = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(color = scheme.surface.copy(alpha = 0.9f), modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(24.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { pendingText = null }, modifier = Modifier.semantics { contentDescription = "取消" }) {
                                Icon(Icons.Outlined.Close, contentDescription = null)
                            }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = {
                                val t = pendingText
                                val text = pendingTextValue.text.trim()
                                pendingText = null
                                // 取消/空文本不产出（§7）：不弹确认、不退出生成模式（实然）
                                if (t != null && text.isNotEmpty()) addNow(t, text = text)
                            }) { Text("完成") }
                        }
                        OutlinedTextField(
                            value = pendingTextValue,
                            onValueChange = { pendingTextValue = it },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            placeholder = { Text("输入标注文字…") },
                        )
                    }
                }
            }
        } else {
            // 竖屏键盘不遮画布 → BottomSheet 输入（键盘避让自动；实时排版心智）
            ModalBottomSheet(onDismissRequest = { pendingText = null }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Insets.lg.dp).padding(bottom = 24.dp)) {
                    Text("标注文字", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = pendingTextValue,
                        onValueChange = { pendingTextValue = it },
                        modifier = Modifier.fillMaxWidth().padding(top = Insets.md.dp),
                        placeholder = { Text("输入文字") },
                        maxLines = 3,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                        TextButton(onClick = { pendingText = null }) { Text("取消") }
                        Button(onClick = {
                            val t = pendingText
                            val text = pendingTextValue.text.trim()
                            pendingText = null
                            if (t != null && text.isNotEmpty()) addNow(t, text = text)
                        }) { Text("确定") }
                    }
                }
            }
        }
    }
}

/** 文字输入框共享值（两形态同一 state——重进不丢草稿，会话内）。 */
private val pendingTextValue = mutableStateOf(TextFieldValue(""))

/** 悬浮件瞬隐包装（§2）：隐藏且不吃事件（拦截器吞指针），抬手 120ms 渐显。 */
@Composable
private fun Transient(modifier: Modifier = Modifier, hidden: Boolean, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(if (hidden) 0f else 1f, tween(120), label = "transient")
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha }
            .pointerInput(hidden) {
                if (hidden) {
                    // IgnorePointer 对位：瞬隐期间不吃事件（防遮挡落点与手势互撞）
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                }
            },
    ) { content() }
}
