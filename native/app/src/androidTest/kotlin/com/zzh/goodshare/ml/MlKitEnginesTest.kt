package com.zzh.goodshare.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** ML Kit 引擎族真机实证（T2.7；connectedDebugAndroidTest 于真机实跑）。
 *  OCR / 条码走确定性夹具（绘制文本 / 生成 QR）硬断言；分类 / 翻译钉「不崩 + 降级口径」——
 *  分类产出随图而定、翻译语言包在国内网络大概率不可达（Noop 门禁恰是常态路径）。 */
@RunWith(AndroidJUnit4::class)
class MlKitEnginesTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun writePng(bitmap: Bitmap): String {
        val f = File(context.cacheDir, "fixture_${System.nanoTime()}.png")
        f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return f.absolutePath
    }

    private fun textBitmap(lines: List<String>, size: Int = 720): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = size / 10f
        }
        lines.forEachIndexed { i, line ->
            canvas.drawText(line, size / 20f, size * (i + 1) / (lines.size + 1f), paint)
        }
        return bmp
    }

    @Test
    fun ocrChineseRecognizerReadsFixtureText() {
        val path = writePng(textBitmap(listOf("拾贝测试 AB123", "第二行文字")))
        val text = MlKitOcrEngine(context).recognize(path)
        assertNotNull(text, "OCR 无产出（识别失败）")
        assertTrue("数字串应被识别：$text", text!!.contains("123"))
    }

    @Test
    fun barcodeEngineReadsQrFixture() {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode("goodshare-native-t27", BarcodeFormat.QR_CODE, 400, 400, hints)
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        for (x in 0 until 400) for (y in 0 until 400) {
            bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
        }
        val path = writePng(bmp)
        val hits = MlKitBarcodeEngine(context).scan(path)
        assertNotNull("扫描失败", hits)
        val qr = hits!!.firstOrNull { it.format == "qrCode" }
        assertNotNull("应识别出 qrCode 格式：$hits", qr)
        assertEquals("goodshare-native-t27", qr!!.value)
    }

    @Test
    fun labelEngineDoesNotCrashOnSyntheticImage() {
        // 分类产出随图而定（合成图可能低于 0.5 置信）——钉「不崩 + 可空列表」，语义在 :core 单测面
        val path = writePng(textBitmap(listOf("classify fixture")))
        val labels = MlKitLabelEngine(context).label(path)
        assertNotNull("分类推理失败（空产出合法，崩溃不合法）", labels)
    }

    @Test
    fun translateEngineGateMatchesDownloadState() {
        val engine = MlKitOnDeviceTranslateEngine(context, targetLang = { "zh" })
        val downloaded = engine.isLanguageDownloaded("zh")
        // 真机状态不预设（国内网络大概率 false = Noop 常态路径；若已下载则 translate 可产出）
        if (!downloaded) {
            assertFalse("语言包未下载时 isAvailable 必须为 false（不静默假装可用）", engine.isAvailable)
            assertNull("未就绪通道失败 → 无译文（保留原文口径）", engine.translate("hello", "en", "zh"))
        } else {
            assertTrue(engine.isAvailable)
            val r = engine.translate("hello", "en", "zh")
            assertTrue("语言包就绪则应产出译文", r != null && r!!.isNotEmpty())
        }
    }

    @Test
    fun paletteEngineExtractsDominantColor() {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(200, 60, 40)) // 恒定暖红底 → dominant 应在红域
        val path = writePng(bmp)
        val argb = MlKitPaletteEngine(context).dominantColor(path)
        assertNotNull("主色提取失败", argb)
        val r = (argb!! shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        assertTrue("恒定暖红图的主色 R 应大于 G（实测 argb=${Integer.toHexString(argb!!)}）", r > g)
    }
}
