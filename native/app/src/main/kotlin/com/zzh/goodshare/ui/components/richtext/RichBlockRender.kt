package com.zzh.goodshare.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import com.zzh.goodshare.ui.blocks.InlineMediaAudio
import com.zzh.goodshare.ui.blocks.InlineMediaImage
import com.zzh.goodshare.ui.blocks.InlineMediaVideo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.zzh.goodshare.core.markdown.InlineNode
import com.zzh.goodshare.core.markdown.ListItem
import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.markdown.inlineToPlain
import com.zzh.goodshare.core.ai.BlockKind
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.delay

/** 行内媒体块长按入口通道（详情页注入；null=独立预览/分享截图纯渲染零钩子）。
 *  参数 = (kind, blockKey, anchorLabel, block 内容预览构造)。 */
val LocalMediaBlockActions = staticCompositionLocalOf<
    ((BlockKind, String, String, @Composable () -> Unit) -> Unit)?
> { null }

/** 行内媒体块 itemId 通道（全屏播放器字幕轨/预览装载用）。 */
val LocalMediaItemId = staticCompositionLocalOf<String?> { null }

/** 行内图片全屏查看口通道（详情页注入 showImageFullScreen 对位）。 */
val LocalMediaImageFullScreen = staticCompositionLocalOf<((src: String) -> Unit)?> { null }

/** 行内视频全屏播放口通道（详情页注入 openInlineVideoPlayer）。 */
val LocalMediaVideoOpener = staticCompositionLocalOf<((url: String, label: String?, blockKey: String?) -> Unit)?> { null }

/** 媒体块统一包装（BlockCapabilityHost 对位）：长按=块能力入口；点按不受影响
 *  照常下传子级（播放/预览）；无宿主钩子=纯渲染（独立预览/分享截图）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InlineMediaBlock(
    kind: BlockKind,
    blockKey: String,
    anchorLabel: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val open = LocalMediaBlockActions.current
    if (open == null) {
        Box(modifier) { content() }
    } else {
        Box(
            modifier.combinedClickable(
                onLongClick = { open(kind, blockKey, anchorLabel, content) },
                onClick = {},
            ),
        ) { content() }
    }
}

/** 块 → Compose 渲染（rich_text_view.dart buildRichBlock 逐字对位；清单 =
 *  behavior/e4-detail.md §8 + e4-typing.md）。
 *
 *  块内用普通 Text（跨块选择由外层 SelectionContainer 统一提供——rich-text-component.md
 *  §3 阅读态选择能力约束；详情页 T4.9 在滚动体挂 SelectionContainer）。降级铁律：
 *  不识块在 Rust 解析层已降级段落（宁可样式平，不可吞内容）。 */

// ── 排版令牌（ui-design §2.2：正文 16/1.65、标题一律映射 M3 textTheme 禁裸字号）──

/** 正文样式。[serif] = 衬线阅读态（文章类 note/chatlog/url 开启，媒体附文不开启）：
 *  系统衬线 + 行高 ≥1.7（实然 1.75；非衬线保持 1.65）。 */
@Composable
internal fun richBodyStyle(serif: Boolean): TextStyle =
    MaterialTheme.typography.bodyLarge.copy(
        lineHeight = if (serif) 1.75f.em else 1.65f.em,
        fontFamily = if (serif) FontFamily.Serif else null,
    )

/** 标题层级映射 M3 textTheme（架构 R7 禁裸 fontSize 字面量）：h1 headlineSmall(24) /
 *  h2 titleLarge(22) / h3 titleMedium(16) / h4-h6 titleSmall(14)，均 w600、行高 1.35、
 *  [serif] 时标题同衬线。 */
@Composable
internal fun richHeadingStyle(level: Int, serif: Boolean): TextStyle {
    val base = when (level) {
        1 -> MaterialTheme.typography.headlineSmall
        2 -> MaterialTheme.typography.titleLarge
        3 -> MaterialTheme.typography.titleMedium
        else -> MaterialTheme.typography.titleSmall
    }
    return base.copy(
        fontWeight = FontWeight.W600,
        lineHeight = 1.35f.em,
        fontFamily = if (serif) FontFamily.Serif else null,
    )
}

/** 块后间距（Dart gapAfterBlock 逐字）：标题/分隔线/代码块 lg，其余 md。 */
internal fun gapAfter(block: RichBlock): Dp = when (block) {
    is RichBlock.HeadingBlock, is RichBlock.DividerBlock, is RichBlock.CodeBlock -> Insets.lg.dp
    else -> Insets.md.dp
}

/** 单块渲染入口（与 RichTextView 共用，详情页 LazyColumn 页面虚拟化复用）。 */
@Composable
fun RichBlockItem(
    block: RichBlock,
    serif: Boolean,
    onTodoToggle: ((text: String, done: Boolean) -> Unit)? = null,
    todoDone: ((text: String) -> Boolean)? = null,
    modifier: Modifier = Modifier,
) {
    when (block) {
        is RichBlock.HeadingBlock ->
            RichTextBlock(block.inline, richHeadingStyle(block.level, serif), modifier)

        is RichBlock.ParagraphBlock ->
            RichTextBlock(block.inline, richBodyStyle(serif), modifier)

        is RichBlock.QuoteBlock -> QuoteView(block, serif, modifier)

        is RichBlock.ListBlock ->
            RichListView(block, serif, onTodoToggle, todoDone, modifier)

        is RichBlock.CodeBlock -> CodeBlockView(block, modifier)

        is RichBlock.DividerBlock -> HorizontalDivider(
            modifier = modifier.fillMaxWidth().height(1.dp),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )

        is RichBlock.MathBlock -> MathBlockView(block.source, richBodyStyle(serif), modifier)

        is RichBlock.TableBlock -> TableView(block, modifier)

        // 行内媒体块真渲染（T4.12，e4-blocks §2）+ 长按能力入口（触发判据裁决 A：
        // 媒体块长按=工作流页/文本块长按=三级文本页统一）。长按钩子由宿主经
        // LocalBlockMediaActions 注入；缺省（独立预览/分享截图）= 纯渲染零钩子。
        is RichBlock.ImageBlock ->
            InlineMediaBlock(
                kind = com.zzh.goodshare.core.ai.BlockKind.image,
                blockKey = "local://${block.url}",
                anchorLabel = "来自：图片块",
                modifier = modifier,
            ) {
                val imageFs = LocalMediaImageFullScreen.current
                InlineMediaImage(
                    com.zzh.goodshare.core.markdown.RichBlock.ImageBlock(block.url, block.alt),
                    onFullScreen = { src -> imageFs?.invoke(src) },
                )
            }

        is RichBlock.AudioBlock ->
            InlineMediaBlock(
                kind = com.zzh.goodshare.core.ai.BlockKind.audio,
                blockKey = "local://${block.url}",
                anchorLabel = "来自：音频块",
                modifier = modifier,
            ) {
                InlineMediaAudio(com.zzh.goodshare.core.markdown.RichBlock.AudioBlock(block.url, block.label), itemId = LocalMediaItemId.current)
            }

        is RichBlock.VideoBlock ->
            InlineMediaBlock(
                kind = com.zzh.goodshare.core.ai.BlockKind.video,
                blockKey = "local://${block.url}",
                anchorLabel = "来自：视频块",
                modifier = modifier,
            ) {
                val videoOpener = LocalMediaVideoOpener.current
                InlineMediaVideo(
                    com.zzh.goodshare.core.markdown.RichBlock.VideoBlock(block.url, block.label),
                    onOpen = { url: String, label: String?, bk: String? ->
                        videoOpener?.invoke(url, label, bk)
                    },
                )
            }
    }
}

/** 文本载体块（标题/段落）：普通 Text + 行内模型（行内码/数学走 InlineTextContent）。 */
@Composable
private fun RichTextBlock(nodes: List<InlineNode>, style: TextStyle, modifier: Modifier) {
    val model = rememberRichInline(nodes, style)
    Text(
        text = model.text,
        style = style,
        inlineContent = model.content,
        modifier = modifier.fillMaxWidth(),
    )
}

/** 单行（列表项内）渲染：[strike] = 待办完成态删除线 + 置灰（裁决 2026-11-22 ③：
 *  修实现对齐 ui-design「完成态加删除线」——Flutter 侧 strike 参数死参未生效，
 *  原生补齐语义）。 */
@Composable
private fun RichLine(nodes: List<InlineNode>, style: TextStyle, strike: Boolean = false) {
    val lineStyle = if (strike) {
        style.copy(
            textDecoration = TextDecoration.LineThrough,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        style
    }
    val model = rememberRichInline(nodes, lineStyle)
    Text(text = model.text, style = lineStyle, inlineContent = model.content)
}

/** 引用块：左侧 3px 竖线 + surfaceContainerLow 底 + Radii.sm 圆角；子块经同一
 *  RichBlockItem 递归（引用内媒体块照常渲染）。
 *  实然 quirk 照录：递归**不传**待办回调——引用块内待办渲染 Checkbox 但只读不可勾
 *  （Flutter buildRichBlock Quote 分支同口径；与 scanTodoTexts 写侧递归的口径
 *  不对称属实然契约，禁统一）。 */
@Composable
private fun QuoteView(block: RichBlock.QuoteBlock, serif: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radii.sm.dp))
            .background(scheme.surfaceContainerLow)
            .drawBehind {
                val w = 3.dp.toPx()
                drawLine(
                    scheme.outlineVariant,
                    Offset(w / 2, 0f),
                    Offset(w / 2, size.height),
                    strokeWidth = w,
                )
            }
            .padding(start = Insets.md.dp, top = Insets.xs.dp, bottom = Insets.xs.dp),
    ) {
        for (c in block.children) {
            RichBlockItem(c, serif, onTodoToggle = null, todoDone = null)
        }
    }
}

/** 代码块：语言徽标 + 一键复制（复制后 1s 对勾反馈）+ monospace 1.5 行高 +
 *  surfaceContainerHighest + Radii.md。 */
@Composable
private fun CodeBlockView(block: RichBlock.CodeBlock, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1000)
            copied = false
        }
    }
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radii.md.dp))
            .background(scheme.surfaceContainerHighest),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawLine(
                        scheme.outlineVariant,
                        Offset(0f, size.height),
                        Offset(size.width, size.height),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                .padding(horizontal = Insets.md.dp, vertical = Insets.xs.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (block.language != null) {
                Text(
                    block.language!!,
                    style = MaterialTheme.typography.labelSmall
                        .copy(color = scheme.onSurfaceVariant),
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = {
                    com.zzh.goodshare.wiring.VaultSecureGate.copyText(context, block.code)
                    copied = true
                },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = "复制代码",
                    modifier = Modifier.size(18.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
        Text(
            block.code,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                lineHeight = 1.5f.em,
            ),
            modifier = Modifier.fillMaxWidth().padding(Insets.md.dp),
        )
    }
}

/** 列表块：marker 列宽 20（有序 "1." / 无序 "•" 次级色）+ 项内底距 xs；待办项走
 *  勾选行（todo_state_json 按行内容 hash 平行挂账，回调 null = 只读）。 */
@Composable
private fun RichListView(
    block: RichBlock.ListBlock,
    serif: Boolean,
    onTodoToggle: ((text: String, done: Boolean) -> Unit)?,
    todoDone: ((text: String) -> Boolean)?,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        block.items.forEachIndexed { i, item ->
            Box(Modifier.padding(bottom = Insets.xs.dp)) {
                if (item.done != null) {
                    RichTodoRow(item, serif, onTodoToggle, todoDone)
                } else {
                    MarkerRow(if (block.ordered) "${i + 1}." else "•", item, serif)
                }
            }
        }
    }
}

@Composable
private fun MarkerRow(marker: String, item: ListItem, serif: Boolean) {
    val style = richBodyStyle(serif)
    Row(Modifier.fillMaxWidth()) {
        Box(Modifier.width(20.dp)) {
            Text(
                marker,
                style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            )
        }
        Column(Modifier.weight(1f)) {
            RichLine(item.lines.first(), style)
            for (line in item.lines.drop(1)) {
                Box(Modifier.padding(start = 8.dp)) { RichLine(line, style) }
            }
        }
    }
}

/** 待办勾选行：Checkbox（compact 20dp）+ 整行点按（回调 null 仍为只读——无宿主
 *  上下文的直用场景，如摘要卡）；勾选态 = 删除线 + 置灰（裁决 ③）。关联文本 =
 *  `lines.map(inlineToPlain).join("\n")`（不 trim——TodoMark.hashOf 内部 trim，
 *  与 Dart 渲染侧同口径）。 */
@Composable
private fun RichTodoRow(
    item: ListItem,
    serif: Boolean,
    onTodoToggle: ((text: String, done: Boolean) -> Unit)?,
    todoDone: ((text: String) -> Boolean)?,
) {
    val style = richBodyStyle(serif)
    val text = item.lines.joinToString("\n") { inlineToPlain(it) }
    val done = todoDone?.invoke(text) ?: (item.done ?: false)
    val canToggle = onTodoToggle != null
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radii.sm.dp))
            .clickable(enabled = canToggle) { onTodoToggle?.invoke(text, !done) }
            .padding(vertical = Insets.xs.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(
            checked = done,
            onCheckedChange = if (canToggle) ({ _ -> onTodoToggle?.invoke(text, !done) }) else null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(Insets.sm.dp))
        Column(Modifier.weight(1f)) {
            RichLine(item.lines.first(), style, strike = done)
            for (line in item.lines.drop(1)) {
                Box(Modifier.padding(start = 8.dp)) { RichLine(line, style, strike = done) }
            }
        }
    }
}

/** 表格（GFM 一等公民）：横向滚动 + 列宽按列内最大文本实测（IntrinsicColumnWidth
 *  对位）+ 表头 w600 + 奇数行斑马纹 + 全边框。单元格存储层为纯文本字面，渲染层
 *  行内解析经 Rust 同核（parseInline 同语义；块形态字符串如围栏 → 退回纯文本）。 */
@Composable
private fun TableView(t: RichBlock.TableBlock, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val base = MaterialTheme.typography.bodySmall
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val padPx = with(density) { Insets.sm.dp.roundToPx() } * 2
    val cols = t.header.size
    val colWidthsPx = remember(t, base) {
        List(cols) { c ->
            // 表头渲染 w600，列宽须按同 weight 实测（按 base 量会窄于实渲染，长表头被压换行）
            var maxW = measurer.measure(
                AnnotatedString(t.header.getOrElse(c) { "" }),
                base.copy(fontWeight = FontWeight.W600),
            ).size.width
            for (r in t.rows) {
                maxW = maxOf(maxW, measurer.measure(AnnotatedString(r.getOrElse(c) { "" }), base).size.width)
            }
            maxW + padPx
        }
    }
    Column(modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Row {
            t.header.forEachIndexed { c, h ->
                TableCell(h, colWidthsPx[c], bold = true, zebra = false, align = t.align?.getOrNull(c), scheme, base, density)
            }
        }
        t.rows.forEachIndexed { ri, r ->
            Row {
                r.forEachIndexed { c, cell ->
                    TableCell(
                        cell,
                        colWidthsPx.getOrElse(c) { colWidthsPx.last() },
                        bold = false,
                        zebra = ri % 2 == 1,
                        align = t.align?.getOrNull(c),
                        scheme,
                        base,
                        density,
                    )
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    text: String,
    widthPx: Int,
    bold: Boolean,
    zebra: Boolean,
    align: com.zzh.goodshare.core.markdown.TableAlign?,
    scheme: ColorScheme,
    base: TextStyle,
    density: androidx.compose.ui.unit.Density,
) {
    val cellStyle = if (bold) base.copy(fontWeight = FontWeight.W600) else base
    // 渲染层行内解析（存储层纯文本字面；块形态退回纯文本——防误吞）
    val nodes = remember(text) {
        (RichTextNative.parseRichBlocks(text).firstOrNull() as? RichBlock.ParagraphBlock)
            ?.inline
            ?: listOf(InlineNode.InlineText(text))
    }
    val model = rememberRichInline(nodes, cellStyle)
    val textAlign = when (align) {
        com.zzh.goodshare.core.markdown.TableAlign.CENTER -> TextAlign.Center
        com.zzh.goodshare.core.markdown.TableAlign.RIGHT -> TextAlign.Right
        else -> TextAlign.Left
    }
    Box(
        Modifier
            .width(with(density) { widthPx.toDp() })
            .background(if (zebra) scheme.surfaceContainerLow else androidx.compose.ui.graphics.Color.Transparent)
            .padding(Insets.sm.dp),
    ) {
        Text(
            model.text,
            style = cellStyle,
            inlineContent = model.content,
            textAlign = textAlign,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 行内媒体块占位卡（T4.12 锚）：如实占位（图标 + alt/label + url），媒体真实渲染/
 *  长按能力宿主/预览通道随 T4.12 media_blocks.dart 面落装。 */
private enum class MediaKind { IMAGE, AUDIO, VIDEO }

@Composable
private fun MediaPlaceholderView(url: String, label: String, kind: MediaKind, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radii.md.dp))
            .background(scheme.surfaceContainerLow)
            .padding(Insets.md.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = when (kind) {
            MediaKind.IMAGE -> Icons.Outlined.Image
            MediaKind.AUDIO -> Icons.AutoMirrored.Outlined.VolumeUp
            MediaKind.VIDEO -> Icons.Outlined.PlayCircle
        }
        Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Insets.sm.dp))
        Column {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurfaceVariant),
            )
            Text(
                url,
                style = MaterialTheme.typography.bodySmall.copy(color = scheme.outline),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
