package com.zzh.goodshare.ui.annotation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.zzh.goodshare.core.model.Annotation
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 标注导出合成（annotation_export.dart 对位；SSOT：behavior/e4-annotation.md §9；
 * image-markup §7「导出成图时才瞬时合成」）：Picture 离屏画布——先画原图，
 * 再走 [paintAnnotations] 同一纯函数（三消费方纪律的第三消费方兑现）→ PNG。
 * 产物为**新文件**，原条目数据（原图+annotations）不动。
 *
 * 限边：长边超 [maxSide] 等比缩（导出图是分享产物，不需要原分辨率）；
 * 画布 scale(outW/w, outH/h) 后 paintAnnotations 用原图 dims——与画布显示
 * BoxFit.fill 同参照系。失败原样抛出不静默（产物缺失必须被用户感知——宿主
 * Toast 呈现）。
 *
 * 目录纪律：MediaPaths.base()/annotations/export/（documents/annotations/export 对位）。
 * [fontFamilyResolver] 经组合面捕获传入（离屏 TextMeasurer 组装：Density(1f)
 * 直用图片像素空间；fontScale=1 标注文字不随系统字号缩放，实然口径）。
 */
suspend fun exportCompositedImage(
    imagePath: String,
    annotations: List<Annotation>,
    fontFamilyResolver: androidx.compose.ui.text.font.FontFamily.Resolver,
    maxSide: Int = 2048,
): String = withContext(Dispatchers.IO) {
    // 限边解码：inSampleSize 半采样到接近 maxSide，再精确缩放到限边
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(imagePath, bounds)
    val srcW = bounds.outWidth
    val srcH = bounds.outHeight
    if (srcW <= 0 || srcH <= 0) throw IllegalStateException("导出合成图解码失败：$imagePath")
    val longest = max(srcW, srcH)
    var sample = 1
    while (longest / (sample * 2) >= maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val src = BitmapFactory.decodeFile(imagePath, opts)
        ?: throw IllegalStateException("导出合成图解码失败：$imagePath")

    val w = src.width
    val h = src.height
    val outScale = if (w > maxSide || h > maxSide) maxSide.toFloat() / max(w, h) else 1f
    val outW = (w * outScale).roundToInt().coerceAtLeast(1)
    val outH = (h * outScale).roundToInt().coerceAtLeast(1)

    val measurer = TextMeasurer(fontFamilyResolver, Density(1f, 1f), LayoutDirection.Ltr, 8)
    val image = src.asImageBitmap()
    // 离屏绘制（Picture/record 便捷 API 依赖 ui-graphics android 扩展，本工程
    // 工具链组合未含——CanvasDrawScope.draw 直连 android.graphics.Canvas 等效）：
    // fit fill 与画布显示口径一致（scale 后用原图 dims 画标注，同参照系）
    val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val composeCanvas = Canvas(android.graphics.Canvas(outBitmap))
    CanvasDrawScope().draw(Density(1f, 1f), LayoutDirection.Ltr, composeCanvas, Size(outW.toFloat(), outH.toFloat())) {
        withTransform({ scale(outScale, outScale, pivot = Offset.Zero) }) {
            drawImage(image)
            paintAnnotations(Size(w.toFloat(), h.toFloat()), annotations, measurer, Density(1f, 1f))
        }
    }
    val out = outBitmap
    src.recycle()

    val dir = File(MediaPaths.base(), "annotations/export").apply { mkdirs() }
    val name = "anno_${System.currentTimeMillis()}_${newExportId()}.png"
    val file = File(dir, name)
    java.io.FileOutputStream(file).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    out.recycle()
    file.path
}

/** 导出文件名安全 id（annotation_export.InboxItemId.newExportId 对位）。 */
private fun newExportId(): String = ((System.nanoTime() / 1000) % (1L shl 32)).toString(36)
