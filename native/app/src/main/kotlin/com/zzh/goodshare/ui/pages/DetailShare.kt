@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.zzh.goodshare.ui.pages

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.theme.Insets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 分享分流（T4.9，SSOT：behavior/e4-detail.md §6 逐条照录）：
 *
 *  - 唯一分享路径：底栏「分享」→ 范围勾选 → 「正在准备分享内容…」→ 分流。
 *  - 分流判据（实然）：audio/video 条目直接 PDF；否则截图；截图 >8000px 回退 PDF。
 *    按条目类型而非正文行内媒体块（note 正文含行内音视频块仍走截图——quirk 照录）。
 *  - 附录拼装：勾选「识别与转写文本」才装载（顶级块通道 OCR/转写 join 双换行），
 *    只进 PDF 路径；截图无此项。
 *  - 出口：系统分享面板（SharePlus.share(XFile) 对位）；产物写 cacheDir/share/
 *    经 FileProvider 授权（file_paths.xml cache-path 段）。
 *
 *  Compose 对位差异（照录）：Flutter 截图前隐藏浮动 AppBar 防烙进每屏顶部——
 *  原生采集层 = 页面内容区 graphicsLayer（不含顶栏/底栏，结构上即无烙印），
 *  语义等价；底栏仍隐（AnimatedVisibility 收起）避免内容区高度跳变。 */

/** 分享范围（showShareScopeSheet 勾选面）：灵感区默认关；附录（识别与转写文本）默认关。 */
data class DetailShareScope(
    val appendix: Boolean = false,
    val inspiration: Boolean = false,
)

/** 截图超高（>8000px 回退 PDF；TooTallException 对位）。 */
class TooTallException(val px: Int) : Exception("内容超过 ${BodyScreenshotRenderer.MAX_PX}px，回退 PDF")

/** 逐屏滚动拼接截图渲染器（BodyScreenshotRenderer.renderScrollableToFile 对位）：
 *  复用页面内容区 graphicsLayer（RepaintBoundary 对位）+ 驱动 LazyListState 步进
 *  视口高，每步等两帧后取层位图，纵向拼接成整幅位图（调用方编码 PNG）。 */
class BodyScreenshotRenderer(
    private val listState: LazyListState,
    private val captureLayer: GraphicsLayer,
    private val viewportHeightPx: Int,
) {
    companion object {
        const val MAX_PX = 8000
    }

    /** 渲染整幅位图。须在主协程（帧驱动）执行；拼接在 Default 调度器。
     *  [DEGRADE] 坑：GraphicsLayer.toImageBitmap 产 **hardware bitmap**（GPU 侧），
     *  软件 Canvas 拼接不可读（"Software rendering doesn't support hardware
     *  bitmaps"）——每屏取回即 copy 成 ARGB_8888 软位图再拼接（真机实录 2026-11-22）。 */
    suspend fun render(): Bitmap {
        if (viewportHeightPx <= 0) throw IllegalStateException("视口高度无效")
        val chunks = mutableListOf<Bitmap>()
        var total = 0
        listState.scrollToItem(0)
        withFrameNanos { }
        withFrameNanos { }
        while (true) {
            val shot = captureLayer.toImageBitmap().asAndroidBitmap()
            val soft = if (shot.config == Bitmap.Config.HARDWARE) {
                shot.copy(Bitmap.Config.ARGB_8888, false).also { shot.recycle() }
            } else shot
            chunks.add(soft)
            total += soft.height
            if (total > MAX_PX) throw TooTallException(total)
            if (!listState.canScrollForward) break
            val consumed = listState.dispatchRawDelta(viewportHeightPx.toFloat())
            withFrameNanos { }
            withFrameNanos { }
            if (consumed <= 0 && listState.canScrollForward) break // 防御：步进失效防死循环
        }
        return withContext(Dispatchers.Default) {
            val out = Bitmap.createBitmap(chunks[0].width, total, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            var y = 0
            for ((i, c) in chunks.withIndex()) {
                val h = if (i == chunks.lastIndex) total - y else c.height
                canvas.drawBitmap(c, Rect(0, 0, c.width, h), Rect(0, y, c.width, y + h), null)
                y += h
            }
            chunks.forEach { it.recycle() }
            out
        }
    }
}

/** PDF 导出（ItemPdfExporter 对位：PdfDocument + StaticLayout 按行分页）。
 *  正文呈现 = markdownToPlain 纯文本化（markdown 字面在静态排版下不可读——
 *  实现口径注记，T4.17 对账复核）。页面 A4 595×842pt @72dpi，边距 40。 */
object ItemPdfExporter {

    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val CONTENT_W = PAGE_W - MARGIN * 2

    private const val KIND_TITLE = 0
    private const val KIND_META = 1
    private const val KIND_LABEL = 2
    private const val KIND_BODY = 3

    private data class Section(val kind: Int, val text: String, val paint: TextPaint, val gapAfter: Float)

    fun export(item: InboxItem, scope: DetailShareScope, blockAppendixText: String, outFile: File): File {
        val doc = PdfDocument()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 18f; isFakeBoldText = true; color = android.graphics.Color.rgb(0x15, 0x17, 0x1E)
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f; color = android.graphics.Color.rgb(0x9B, 0xA0, 0xAC)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12f; color = android.graphics.Color.rgb(0x1C, 0x1F, 0x27)
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        val body = RichTextNative.markdownToPlain(item.bodyText).ifBlank { "（无文本内容）" }
        val sections = listOf(
            Section(KIND_TITLE, item.humanTitle?.takeIf { it.isNotBlank() } ?: "（无标题）", titlePaint, 10f),
            Section(KIND_META, "来自 ${item.sourceApp ?: "未知来源"} · ${fmt.format(Date(item.createdAt))}", metaPaint, 16f),
            Section(KIND_BODY, body, bodyPaint, 0f),
            if (scope.appendix && blockAppendixText.isNotBlank())
                Section(KIND_LABEL, "识别与转写文本", metaPaint, 8f) else null,
            if (scope.appendix && blockAppendixText.isNotBlank())
                Section(KIND_BODY, blockAppendixText, bodyPaint, 0f) else null,
        ).filterNotNull()

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var cursorY = MARGIN

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo += 1
            val p = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            page = p
            canvas = p.canvas
            cursorY = MARGIN
        }
        newPage()

        for (sec in sections) {
            if (sec.text.isBlank()) continue
            val layout = StaticLayout.Builder
                .obtain(sec.text, 0, sec.text.length, sec.paint, CONTENT_W.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.3f)
                .build()
            var from = 0
            while (from < layout.lineCount) {
                val remaining = PAGE_H - MARGIN - cursorY
                var until = from
                var h = 0f
                while (until < layout.lineCount) {
                    val lh = (layout.getLineBottom(until) - layout.getLineTop(until)).toFloat()
                    if (h + lh > remaining && until > from) break
                    h += lh
                    until += 1
                }
                // 整段布局平移至区间首行顶端绘制；页底溢出由 PDF 画布页界裁剪
                canvas!!.save()
                canvas!!.translate(MARGIN, cursorY - layout.getLineTop(from))
                layout.draw(canvas!!)
                canvas!!.restore()
                cursorY += h
                from = until
                if (from < layout.lineCount) newPage()
            }
            cursorY += sec.gapAfter
        }
        page?.let { doc.finishPage(it) }
        doc.writeTo(outFile.outputStream())
        doc.close()
        return outFile
    }
}

/** 顶级块通道附录文本（OCR/转写 join 双换行；BlockArtifactKind.TOP_LEVEL_KEY）。 */
fun topLevelAppendixText(itemId: String): String =
    try {
        AppGraph.repo.blockArtifacts
            .listForItem(itemId, blockKey = BlockArtifactKind.TOP_LEVEL_KEY)
            .mapNotNull { a ->
                if (a.kind == BlockArtifactKind.OCR_TEXT || a.kind == BlockArtifactKind.TRANSCRIPT) a.text else null
            }
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
    } catch (e: Exception) {
        // DEGRADE: 块附录查询失败静默降级为无附录段（截图主路径不受影响）——留痕防静默
        Log.w("DetailShare", "[DEGRADE] block_appendix_load_failed item=$itemId", e)
        ""
    }

/** 系统分享面板（SharePlus.share(XFile(path)) 对位）。 */
fun shareFile(context: Context, file: File, mime: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileProvider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, null))
}

/** 分享范围勾选面（showShareScopeSheet 对位；灵感区默认关）。 */
@Composable
fun ShareScopeSheet(
    onConfirm: (DetailShareScope) -> Unit,
    onDismiss: () -> Unit,
) {
    var appendix by remember { mutableStateOf(false) }
    var inspiration by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = Insets.lg.dp, end = Insets.lg.dp, bottom = Insets.xl.dp)) {
            Text("分享范围", style = MaterialTheme.typography.titleMedium)
            ScopeRow("识别与转写文本", "把 OCR / 语音转写文本并入 PDF 附录", appendix) { appendix = it }
            ScopeRow("灵感区", "把灵感一并截入（默认关闭）", inspiration) { inspiration = it }
            Row(
                Modifier.fillMaxWidth().padding(top = Insets.sm.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                TextButton(onClick = { onConfirm(DetailShareScope(appendix, inspiration)) }) { Text("开始分享") }
            }
        }
    }
}

@Composable
private fun ScopeRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Insets.xs.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column(Modifier.padding(start = Insets.sm.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 采集层绘制挂接（RepaintBoundary 对位）：capturing 时每帧 record 内容层并以其
 *  显示（层即所见，截图 = 层位图）；非采集期直绘。 */
fun Modifier.captureDraw(capturing: Boolean, layer: GraphicsLayer): Modifier =
    drawWithContent {
        if (capturing) {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        } else {
            drawContent()
        }
    }

/** 采集层锚（页面级生命周期持有）。 */
@Composable
fun rememberCaptureLayer(): GraphicsLayer = rememberGraphicsLayer()
