package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Movie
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import com.zzh.goodshare.core.ai.OgMeta
import com.zzh.goodshare.core.ai.PaletteReconstructor
import com.zzh.goodshare.core.ai.ogFromMachineJson
import com.zzh.goodshare.core.markdown.MediaSuffix
import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.core.markdown.classifyMediaUrl
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.K_CLIP_STATUS_FAILED
import com.zzh.goodshare.core.model.K_CLIP_STATUS_MARKED
import com.zzh.goodshare.core.model.K_CLIP_STATUS_PROCESSING
import com.zzh.goodshare.core.model.parseClipsJson
import com.zzh.goodshare.ui.components.richtext.RichBlockItem
import com.zzh.goodshare.ui.media.MediaAudioBar
import com.zzh.goodshare.ui.media.TypedVideoPlayer
import com.zzh.goodshare.ui.components.richtext.richBlockItems
import com.zzh.goodshare.ui.components.richtext.gapAfter
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File

/** 类型专属区分派（ItemViewTemplate+ItemViewRegistry 对位；SSOT：behavior/e4-detail-types.md 逐字照录）。
 *
 *  文档形态：类型专属区 = 正文本体，标题在 AppBar / TLDR 折摘要卡 / 标签卡在灵感区 /
 *  机器态二级页（均在 e4-detail.md）。虚拟化分派：文本类并入外层 LazyColumn 真虚拟化
 *  （richBlockItems），媒体类走包盒 item（SliverToBoxAdapter 对位）。
 *  新增类型 = [ItemViewRegistry.register] 实现 + 注册，框架零改动（AiReconstructor 同构）。 */

/** 类型分派上下文：预解析块树（外层 remember 一次）+ 交互出口（能力宿主 T4.12 挂接位）。 */
internal class TypedArgs(
    val item: InboxItem,
    val blocks: List<RichBlock>,
    val onOpenImageFullScreen: (InboxItem) -> Unit = {},
    /** 待办写路径（正文 sliver 面回落；媒体区附文不接——与 Dart ContentBody 附文口径一致）。 */
    val onTodoToggle: ((text: String, done: Boolean) -> Unit)? = null,
    /** 待办 lookup（宿主记录优先，字面 [x] 兜底，未命中 false）。 */
    val todoDone: ((text: String) -> Boolean)? = null,
)

internal object ItemViewRegistry {

    private val views = mutableMapOf<String, LazyListScope.(TypedArgs) -> Unit>()

    init {
        views["note"] = { typedTextView(it, serif = true) }
        views["chatlog"] = { typedTextView(it, serif = true) }
        views["url"] = { typedUrlView(it) }
        views["document"] = { typedDocumentView(it) }
        views["image"] = { typedImageView(it) }
        views["video"] = { typedVideoView(it) }
        views["audio"] = { typedAudioView(it) }
    }

    /** 注册/覆盖某类型的专属区（扩展点）。 */
    fun register(itemType: String, builder: LazyListScope.(TypedArgs) -> Unit) {
        views[itemType] = builder
    }

    fun resolve(itemType: String): LazyListScope.(TypedArgs) -> Unit =
        views[itemType] ?: { typedTextView(it, serif = true) }
}

/** 分派入口（详情页 bodySlivers 主体 = Registry.resolve(itemType) 产物）。 */
internal fun LazyListScope.detailTypedBody(args: TypedArgs) {
    ItemViewRegistry.resolve(args.item.itemType)(this, args)
}

// ── 文本族（note / chatlog / url / document 摘要）────────────────────────────

/** 通用文本专属区：body 空 → 空态；正文经 richBlockItems 虚拟化（衬线按类型）。 */
private fun LazyListScope.typedTextView(args: TypedArgs, serif: Boolean) {
    val item = args.item
    if (item.bodyText.isEmpty()) {
        item { TypedEmptyView("暂无内容") }
        return
    }
    richBlockItems(
        args.blocks,
        serif = serif,
        onTodoToggle = args.onTodoToggle,
        todoDone = args.todoDone ?: { false },
    )
}

/** url：OG 卡（ogFromMachineJson 有则渲染，无则与通用文本区完全一致）+ 文本（衬线）。 */
private fun LazyListScope.typedUrlView(args: TypedArgs) {
    val og = ogFromMachineJson(args.item.machineJson)
    if (og != null) item { OgCard(og) }
    typedTextView(args, serif = true)
}

/** document：正文（**无衬线**——文件信息+预览面非文章流，实然口径）+ 恒追加文件 tile。 */
private fun LazyListScope.typedDocumentView(args: TypedArgs) {
    if (args.item.bodyText.isNotEmpty()) {
        richBlockItems(args.blocks, serif = false)
    }
    item { FileTile(args.item.rawFilePath) }
}

/** image：图片卡（主色调占位 + 等比容器 + 点按全屏）+ 媒体附文（bodyText 同 ContentBody）。 */
private fun LazyListScope.typedImageView(args: TypedArgs) {
    val item = args.item
    if (item.hasAttachment) {
        item { TypedImageCard(item) { args.onOpenImageFullScreen(item) } }
    }
    typedMediaAppendix(args)
}

/** video：常驻播放器（媒体前置盲点 C）+ 附文 + 关键区间附录（clips 非空时）。 */
private fun LazyListScope.typedVideoView(args: TypedArgs) {
    val item = args.item
    if (!item.hasAttachment) {
        item { TypedEmptyView("无视频文件") }
        return
    }
    item {
        TypedVideoPlayer(
            item = item,
            jumpTargets = parseClipsJson(item.clipsJson).map { it.startMs },
        )
    }
    typedMediaAppendix(args)
    if (parseClipsJson(item.clipsJson).isNotEmpty()) {
        item { ClipsList(item) }
    }
}

/** audio：MediaAudioBar（页面级播放服务单例消费）+ 附文。媒体前置（盲点 C：播放器
 *  第一视觉，长转写不沉底）。capabilityHost（长按→工作流页）= T4.12 挂接位。 */
private fun LazyListScope.typedAudioView(args: TypedArgs) {
    val item = args.item
    if (!item.hasAttachment) {
        item { TypedEmptyView("无音频文件") }
        return
    }
    item {
        // 降级档（.amr 等兼容性存疑格式）→ 条内静态文件卡（MediaAudioBar 内部处理）
        MediaAudioBar(
            blockId = "top-audio-${item.id ?: item.rawFilePath}",
            source = item.rawFilePath!!,
            initialDurationMs = item.mediaDurationMs,
            degrade = classifyMediaUrl(item.rawFilePath!!) == MediaSuffix.audioDegrade,
        )
    }
    typedMediaAppendix(args)
}

/** 媒体附文（bodyText 非空 → ContentBody 对位，包盒渲染 padding top sm）。 */
private fun LazyListScope.typedMediaAppendix(args: TypedArgs) {
    if (args.item.bodyText.isEmpty()) return
    item {
        Column(Modifier.fillMaxWidth().padding(top = Insets.sm.dp)) {
            MediaBodyBlocks(args.blocks, serif = false)
        }
    }
}

/** 包盒块树渲染（ContentBody 非虚拟化对位：媒体区附文用，块数有限）。 */
@Composable
internal fun MediaBodyBlocks(blocks: List<RichBlock>, serif: Boolean) {
    Column {
        blocks.forEachIndexed { i, b ->
            Box(Modifier.padding(bottom = if (i == blocks.lastIndex) 0.dp else gapAfter(b))) {
                RichBlockItem(b, serif)
            }
        }
    }
}

// ── 小件 ────────────────────────────────────────────────────────────────────

@Composable
internal fun TypedEmptyView(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall)
}

/** OG 元数据卡片（rich-text-component §6.1 V2）：封面网络图（cacheWidth 720，
 *  失败整块隐藏 / 加载中 8px 底条）+ 站点名/标题/描述。surfaceContainerHigh +
 *  Radii.md 圆角 + outlineVariant 描边 + margin bottom md。 */
@Composable
private fun OgCard(meta: OgMeta) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = Insets.md.dp)
            .clip(RoundedCornerShape(Radii.md.dp))
            .background(scheme.surfaceContainerHigh)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(Radii.md.dp)),
    ) {
        if (!meta.image.isNullOrEmpty()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(meta.image)
                    .size(720)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth(),
                loading = {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(scheme.surfaceContainerHighest),
                    )
                },
                error = { Box(Modifier.height(0.dp)) }, // 失败整块隐藏（SizedBox.shrink 对位）
            )
        }
        Column(Modifier.fillMaxWidth().padding(Insets.md.dp)) {
            if (!meta.siteName.isNullOrEmpty()) {
                Text(
                    meta.siteName!!,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = scheme.primary,
                        letterSpacing = 0.5.sp,
                    ),
                )
            }
            if (!meta.title.isNullOrEmpty()) {
                Text(
                    meta.title!!,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(top = if (meta.siteName != null) Insets.xs.dp else 0.dp),
                )
            }
            if (!meta.description.isNullOrEmpty()) {
                Text(
                    meta.description!!,
                    style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = Insets.xs.dp),
                )
            }
        }
    }
}

/** 文件 tile（document 专属区恒追加；path 空零渲染）。 */
@Composable
private fun FileTile(path: String?) {
    if (path.isNullOrEmpty()) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.AttachFile,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.padding(start = Insets.md.dp)) {
            Text(
                path.substringAfterLast('/'),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                path,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** session 级 path→宽高比缓存（double 内存可忽略，无需 LRU——AnnotatedImage 同口径）。 */
internal val imageRatioCache = mutableMapOf<String?, Float>()

/** 图片卡（看在二级）：主色调占位灭白闪 + 等比容器（显式比例 > session 缓存 >
 *  onSuccess 首帧探测 > 默认 4/3）+ md 圆角 + 点按全屏 + **长按=三级能力页**
 * （e4-detail-types §35 trigger=longPress：kind=image/anchorLabel='图片条目'/
 * blockKey=topLevelKey——T4.14 借道接通，标注编辑入口依赖此链）。
 *  常态标注叠加（e4-annotation §8，2026-10-06 拍板标注不进编辑页才可见）：
 *  等比容器 cover=满铺无 letterbox，叠加层同尺寸归一化零漂移；无标注零渲染。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TypedImageCard(item: InboxItem, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val path = item.rawFilePath ?: return
    val file = remember(path) { MediaPaths.resolve(path)?.takeIf { it.exists() } ?: File(path) }
    val sessionRatio = imageRatioCache[item.rawFilePath]
    var ratio by remember(path) {
        mutableStateOf(item.aspectRatio?.toFloat() ?: sessionRatio ?: (4f / 3f))
    }
    val placeholder = PaletteReconstructor.colorFromMachineJson(item.machineJson)
        ?.let { Color(it) } ?: scheme.surfaceContainerHighest
    val open = com.zzh.goodshare.ui.components.richtext.LocalMediaBlockActions.current
    val preview: @Composable () -> Unit = {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(file).build(),
            contentDescription = "图片条目",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            loading = {
                Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(placeholder))
            },
            error = {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(ratio).background(placeholder),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.BrokenImage,
                        contentDescription = null,
                        tint = scheme.outline,
                        modifier = Modifier.size(40.dp),
                    )
                }
            },
            success = { SubcomposeAsyncImageContent() },
            onSuccess = { state: AsyncImagePainter.State.Success ->
                // 首帧探测真实宽高比回填（session 级缓存；显式比例优先免探测）
                val d = state.result.drawable
                if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0 && item.aspectRatio == null) {
                    val probed = d.intrinsicWidth.toFloat() / d.intrinsicHeight
                    imageRatioCache[item.rawFilePath] = probed
                    if (ratio != probed) ratio = probed
                }
            },
        )
        // 常态标注叠加（顶级 'item'；无标注自动零渲染）
        com.zzh.goodshare.ui.annotation.AnnotationOverlayView(
            itemId = item.id!!,
            blockKey = null,
            modifier = Modifier.fillMaxSize(),
        )
    }
    val base = Modifier
        .fillMaxWidth()
        .aspectRatio(ratio)
        .clip(RoundedCornerShape(Radii.md.dp))
    if (open == null) {
        // 无宿主钩子（独立预览/分享截图）：纯渲染，点按全屏保留
        Box(base.clickable { onOpen() }) { preview() }
    } else {
        Box(
            base.combinedClickable(
                onClick = { onOpen() },
                onLongClick = {
                    open(
                        com.zzh.goodshare.core.ai.BlockKind.image,
                        com.zzh.goodshare.wiring.AnnotationStore.TOP_LEVEL_KEY,
                        "图片条目",
                        preview,
                    )
                },
            ),
        ) { preview() }
    }
}

/** 媒体文件卡（音频/视频播放器第二批落装前的如实占位：R1 禁静默缺失）。 */
@Composable
private fun TypedMediaFileCard(item: InboxItem, label: String, icon: ImageVector) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radii.md.dp))
            .background(scheme.surfaceContainerHighest)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(Radii.md.dp))
            .padding(horizontal = Insets.md.dp, vertical = Insets.sm.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Column(Modifier.padding(start = Insets.sm.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            item.rawFilePath?.let {
                Text(
                    it.substringAfterLast('/'),
                    style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 关键区间附录（_ClipsList 对位）：每段起止+转写文本+摘要；**note 优先于状态推断
 *  ——失败/空产出/摘要未生成都明说**（SSOT：behavior/e4-detail-types.md §6）。 */
@Composable
private fun ClipsList(item: InboxItem) {
    val clips = parseClipsJson(item.clipsJson)
    if (clips.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = Insets.sm.dp)) {
        Text(
            "关键区间（${clips.size}）",
            style = MaterialTheme.typography.labelMedium.copy(color = scheme.onSurfaceVariant),
        )
        for (c in clips) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = Insets.sm.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.surfaceContainerHighest)
                    .padding(Insets.sm.dp),
            ) {
                Text(
                    "${fmtMs(c.startMs)} → ${fmtMs(c.endMs)}（时长 ${fmtMs(c.durationMs)}）",
                    style = MaterialTheme.typography.labelMedium,
                )
                when {
                    c.status == K_CLIP_STATUS_MARKED -> {
                        Text(
                            "已标记（未处理）——标记仅记时间点，处理后才算收藏完成",
                            style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    (c.text ?: "").isEmpty() -> {
                        Text(
                            c.note ?: when (c.status) {
                                K_CLIP_STATUS_PROCESSING -> "处理中…（AI 任务队列可查进度）"
                                else -> "暂无文本"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = if (c.status == K_CLIP_STATUS_FAILED) scheme.error else scheme.onSurfaceVariant,
                            ),
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    else -> {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Column(Modifier.padding(top = 4.dp)) {
                                Text(c.text!!, style = MaterialTheme.typography.bodyMedium)
                                if (!c.summary.isNullOrEmpty()) {
                                    Text(
                                        "摘要：${c.summary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                                if (c.note != null) {
                                    Text(
                                        c.note!!,
                                        style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun fmtMs(ms: Long): String {
    val s = kotlin.math.round(ms / 1000.0).toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}
