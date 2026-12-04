package com.zzh.goodshare.ui.composer

import com.zzh.goodshare.core.composer.parseLine
import com.zzh.goodshare.core.composer.QuickNoteSpans
import com.zzh.goodshare.core.composer.SpanListKind
import com.zzh.goodshare.core.composer.quickNoteLevelAt

/** 段类型枚举（引导层·统一排版规约；lib/ui/theme/block_presentation.dart 镜像）：
 *  正文 / 一级标题 / 二级标题 / 无序列表 / 引用 / 待办——侧轨角标、打样浮层、正文渲染
 *  共用的同一份「类型词汇」。 */
enum class BlockKind { PLAIN, H1, H2, BULLET, QUOTE, TODO }

/** 段类型排版规约（SSOT）：badge + 行首标记字面 + 语义样式解析（从主题 token 派生，
 *  不写裸字号，arch-guard R7）——三消费方同源=正文渲染/侧轨角标/浮层瓦片（所见即所选）。 */
data class BlockPresentation(
    val kind: BlockKind,
    val badge: String,
    val markerPrefix: String,
)

/** 不可变规约表（引导层全部显式类型）。样式解析在 EditorSpanStyle 内按 kind switch
 *  （Compose SpanStyle 无函数字段，规约表只承载词汇/标记面）。 */
val kBlockPresentations: Map<BlockKind, BlockPresentation> = mapOf(
    BlockKind.PLAIN to BlockPresentation(BlockKind.PLAIN, "T", ""),
    BlockKind.H1 to BlockPresentation(BlockKind.H1, "H1", "# "),
    BlockKind.H2 to BlockPresentation(BlockKind.H2, "H2", "## "),
    BlockKind.BULLET to BlockPresentation(BlockKind.BULLET, "•", "- "),
    BlockKind.QUOTE to BlockPresentation(BlockKind.QUOTE, "▎", "> "),
    BlockKind.TODO to BlockPresentation(BlockKind.TODO, "☑", "- [ ] "),
)

fun blockPresentationOf(kind: BlockKind): BlockPresentation =
    kBlockPresentations[kind] ?: kBlockPresentations.getValue(BlockKind.PLAIN)

/** 浮层瓦片样例文字（WYSIWYG 预览用，与真实正文同字号/行高）。 */
fun blockSample(kind: BlockKind): String = when (kind) {
    BlockKind.H1 -> "标题一"
    BlockKind.H2 -> "标题二"
    BlockKind.BULLET -> "列表"
    BlockKind.QUOTE -> "引用"
    BlockKind.PLAIN -> "正文"
    BlockKind.TODO -> "待办"
}

/** 行类型推断（文本真相）：给定整段文本与光标偏移，取光标所在行的结构身份。
 *  直接复用 parseLine（L1/L2 共用原语，禁旁路正则）。编辑器仅落 H1/H2（档位 >2 归并
 *  到 H2）；有序项在角标里并入圆点（编辑器列表视觉只有 bullet）。 */
fun lineKindOf(spans: QuickNoteSpans, caret: Int): BlockKind {
    val c = caret.coerceIn(0, spans.plain.length)
    quickNoteLevelAt(spans, c).let { level ->
        if (level == 1) return BlockKind.H1
        if (level == 2) return BlockKind.H2
    }
    val run = spans.listRuns.firstOrNull { it.start <= c && c <= it.end } ?: return BlockKind.PLAIN
    return when (run.kind) {
        SpanListKind.BULLET -> BlockKind.BULLET
        SpanListKind.TODO -> BlockKind.TODO
        SpanListKind.ORDERED -> BlockKind.BULLET
        SpanListKind.QUOTE -> BlockKind.QUOTE
    }
}
