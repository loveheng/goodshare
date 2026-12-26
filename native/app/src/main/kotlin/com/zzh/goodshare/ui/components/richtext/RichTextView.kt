package com.zzh.goodshare.ui.components.richtext

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.core.markdown.RichTextNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 富文本渲染入口（RichTextView + ContentBody 双面逐字对位；SSOT：
 *  ui-design §2.2 排版令牌 + behavior/e4-typing.md 三层护栏口径）。
 *
 *  双面：
 *  - [RichTextView]（shrinkWrap=false）：独立 LazyColumn 虚拟化（ListView.builder
 *    对位，长文性能硬约束——严禁降级为整体 Column）；
 *  - [RichTextView]（shrinkWrap=true）：嵌入外层滚动容器（摘要卡/附录/即时预览），
 *    自身禁滚动（NeverScrollableScrollPhysics 对位）；
 *  - [richBlockItems]：供页面级 LazyColumn 直接组合（contentSlivers/SliverList
 *    虚拟化对位，T4.9 详情页正文消费——块级并入外层滚动实现真虚拟化）。
 *
 *  解析：Rust 核心 rt_parse_to_json 同库同函数（T1.7 方案 B，禁另起解析实现）。
 *  解析阈值 = [K_RICH_PARSE_ISOLATE_THRESHOLD] 8k 字符（2026-09-30 基准实测照录：
 *  30k/60k parse 18/19ms 桌面 JIT，真机 AOT 推算 2-4 倍远超帧预算）——低于同步
 *  （主线程 JNA 毫秒级，Dart 同步 parse 同口径），达到转 Default 调度器
 *  （Isolate 对位；LaunchedEffect 键控取消 = Dart _parseSeq 守卫同语义）。
 *
 *  待办勾选：[onTodoToggle]/[todoDone] 双回调（TodoInteractionScope 对位）——null
 *  即只读（摘要卡等 AI 产出里 `- [ ]` 样式行不是真待办，不可勾）。详情页 T4.9
 *  在正文滚动面回落挂接（UpdateItemCommand(todoState:) 写路径，不回写 human_md）。 */

/** 解析调度阈值（Dart kRichParseIsolateThreshold 对位，8k 字符）。 */
const val K_RICH_PARSE_ISOLATE_THRESHOLD = 8000

/** 块解析状态（RichBlockParseState 对位）：短文同步、长文异步、同源缓存键。 */
@Composable
fun rememberRichBlocks(markdown: String): List<RichBlock> {
    val isLong = markdown.length >= K_RICH_PARSE_ISOLATE_THRESHOLD
    val sync = remember(markdown) {
        if (!isLong) RichTextNative.parseRichBlocks(markdown) else emptyList()
    }
    var async by remember(markdown) { mutableStateOf<List<RichBlock>?>(null) }
    LaunchedEffect(markdown) {
        if (isLong) {
            async = withContext(Dispatchers.Default) { RichTextNative.parseRichBlocks(markdown) }
        }
    }
    return async ?: sync
}

/** 富文本视图（shrinkWrap=false = 独立虚拟化滚动；true = 嵌入外层容器禁自滚）。 */
@Composable
fun RichTextView(
    markdown: String,
    modifier: Modifier = Modifier,
    serif: Boolean = false,
    shrinkWrap: Boolean = false,
    onTodoToggle: ((text: String, done: Boolean) -> Unit)? = null,
    todoDone: ((text: String) -> Boolean)? = null,
) {
    val blocks = rememberRichBlocks(markdown)
    if (shrinkWrap) {
        Column(modifier) {
            blocks.forEachIndexed { i, b ->
                Box(Modifier.padding(bottom = if (i == blocks.lastIndex) 0.dp else gapAfter(b))) {
                    RichBlockItem(b, serif, onTodoToggle, todoDone)
                }
            }
        }
    } else {
        LazyColumn(modifier) {
            richBlockItems(blocks, serif, onTodoToggle, todoDone)
        }
    }
}

/** 页面级嵌入（contentSlivers/SliverList 虚拟化对位）：块级 item 并入外层
 *  LazyColumn——详情页 T4.9 正文消费面，严禁包盒组件降级 shrinkWrap。
 *
 *  块级稳定 key（内容哈希+重数后缀）：bodyText 变化（编辑提交/AI 写回/段插入）时
 *  未变块保持身份、不按位置重绑全量重组（2026-12-20 滑动卡顿优化）；RichBlock 全族
 *  data class 结构化 equals，相同内容块必同哈希——重数后缀防同内容块撞 key 崩溃。 */
fun LazyListScope.richBlockItems(
    blocks: List<RichBlock>,
    serif: Boolean = false,
    onTodoToggle: ((text: String, done: Boolean) -> Unit)? = null,
    todoDone: ((text: String) -> Boolean)? = null,
) {
    val keyOccurrences = HashMap<Int, Int>()
    itemsIndexed(blocks, key = { _, b ->
        val h = b.hashCode()
        val n = keyOccurrences.merge(h, 1, Int::plus) ?: 1
        "$h#$n"
    }) { i, b ->
        Box(Modifier.padding(bottom = if (i == blocks.lastIndex) 0.dp else gapAfter(b))) {
            RichBlockItem(b, serif, onTodoToggle, todoDone)
        }
    }
}
