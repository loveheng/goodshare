package com.zzh.goodshare.ml

import android.content.Context
import android.graphics.BitmapFactory
import androidx.palette.graphics.Palette
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.zzh.goodshare.core.ai.BarcodeEngine
import com.zzh.goodshare.core.ai.BarcodeHit
import com.zzh.goodshare.core.ai.LabelEngine
import com.zzh.goodshare.core.ai.MlKitTranslationEngine
import com.zzh.goodshare.core.ai.OcrEngine
import com.zzh.goodshare.core.ai.PaletteEngine
import com.zzh.goodshare.core.ai.RawLabel
import com.zzh.goodshare.core.ai.isSupportedTarget
import java.io.File
import java.util.concurrent.TimeUnit

private val INFER_TIMEOUT_SECONDS = 20L

/** 端侧引擎共享上下文（:core 端口的是无状态纯函数面，MLKit 引擎需要 Context 装配）。 */
abstract class MlKitEngines(protected val appContext: Context) {

    protected fun inputImage(path: String): InputImage =
        InputImage.fromFilePath(appContext, android.net.Uri.fromFile(File(path)))
}

/** 图片 OCR 引擎（ML Kit 文字识别·中文脚本 bundled；lib 侧 _ocr 逐字对位——每次调用建/关识别器）。 */
class MlKitOcrEngine(appContext: Context) : MlKitEngines(appContext), OcrEngine {
    override fun recognize(path: String): String? {
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val text = Tasks.await(recognizer.process(inputImage(path)), INFER_TIMEOUT_SECONDS, TimeUnit.SECONDS).text
            return text.trim().takeIf { it.isNotEmpty() }
        } finally {
            recognizer.close()
        }
    }
}

/** 图片分类引擎（ML Kit Image Labeling base 模型 bundled；置信度过滤归 :core 能力编排）。 */
class MlKitLabelEngine(appContext: Context) : MlKitEngines(appContext), LabelEngine {
    override fun label(path: String): List<RawLabel>? {
        val labeler = com.google.mlkit.vision.label.ImageLabeling.getClient(
            com.google.mlkit.vision.label.defaults.ImageLabelerOptions.DEFAULT_OPTIONS,
        )
        return try {
            val labels = Tasks.await(labeler.process(inputImage(path)), INFER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            labels.map { l -> RawLabel(l.text, l.confidence) }
        } finally {
            labeler.close()
        }
    }
}

/** 条码 / 二维码引擎（ML Kit Barcode Scanning bundled；format 名 = Dart 插件 enum 名逐字，C4 facets 契约面）。 */
class MlKitBarcodeEngine(appContext: Context) : MlKitEngines(appContext), BarcodeEngine {

    companion object {
        /** MLKit rawValue int → Dart google_mlkit_barcode_scanning enum 名（C4 facets 字符串契约）。 */
        val FORMAT_NAMES = mapOf(
            0x0000 to "unknown",
            0x0001 to "code128",
            0x0002 to "code39",
            0x0004 to "code93",
            0x0008 to "codabar",
            0x0010 to "dataMatrix",
            0x0020 to "ean13",
            0x0040 to "ean8",
            0x0080 to "itf",
            0x0100 to "qrCode",
            0x0200 to "upca",
            0x0400 to "upce",
            0x0800 to "pdf417",
            0x1000 to "aztec",
        )
    }

    override fun scan(path: String): List<BarcodeHit>? {
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).build(),
        )
        return try {
            val barcodes = Tasks.await(scanner.process(inputImage(path)), INFER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            barcodes.mapNotNull { b ->
                val value = b.displayValue ?: b.rawValue ?: return@mapNotNull null
                BarcodeHit(FORMAT_NAMES[b.format] ?: "unknown", value)
            }
        } finally {
            scanner.close()
        }
    }
}

/** 主色调引擎（androidx Palette；64px 降采样量化，palette_generator size=64 对位）。 */
class MlKitPaletteEngine(appContext: Context) : MlKitEngines(appContext), PaletteEngine {
    override fun dominantColor(path: String): Int? {
        // 64px 降采样解码（inSampleSize 按 bounds 推），控制耗时与内存
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 64 && bounds.outHeight / (sample * 2) >= 64) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(path, opts) ?: return null
        return try {
            Palette.from(bitmap).maximumColorCount(16).generate().dominantSwatch?.rgb
        } finally {
            bitmap.recycle()
        }
    }
}

/** 端侧翻译引擎（ML Kit Translate；lib/ai/translation_mlkit.dart 同步化移植）。
 *  门禁口径：**语言包就绪才算可用**——语言包经 Google Play 动态下发，国内设备大概率不可达，
 *  未就绪即退化为 Noop（产物保留原文，不静默假装可用）。 */
class MlKitOnDeviceTranslateEngine(
    appContext: Context,
    private val targetLang: () -> String,
) : MlKitEngines(appContext), com.zzh.goodshare.core.ai.TranslationEngine {

    override val name = "ML Kit 端侧翻译"

    override val isAvailable: Boolean
        get() {
            val to = targetLang()
            if (!isSupportedTarget(to)) return false
            return isLanguageDownloaded(to)
        }

    override val unavailableReason: String =
        "语言包未下载（ML Kit 语言包经 Google Play 下发，国内网络通常不可用）"

    override fun supportedTargets(): Set<String> = com.zzh.goodshare.core.ai.K_TARGET_LANGUAGES.toSet()

    override fun translate(text: String, from: String, to: String): String? {
        return try {
            val src = TranslateLanguage.fromLanguageTag(from.trim().lowercase()) ?: return null
            val dst = TranslateLanguage.fromLanguageTag(to.trim().lowercase()) ?: return null
            val translator = com.google.mlkit.nl.translate.Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(dst)
                    .build(),
            )
            try {
                val r = Tasks.await(translator.translate(text), 30, TimeUnit.SECONDS)
                r.trim().takeIf { it.isNotEmpty() }
            } finally {
                try {
                    translator.close()
                } catch (_: Exception) {
                    // 释放失败不影响结果
                }
            }
        } catch (e: Exception) {
            // DEGRADE: 通道失败（无 GMS / 语言包缺失）→ 无译文，保留原文。
            println("[DEGRADE] translate channel failed, kept original: ${e.message}")
            null
        }
    }

    /** 语言包是否已下载（通道异常按未下载处理）。 */
    fun isLanguageDownloaded(bcp: String): Boolean {
        return try {
            val code = TranslateLanguage.fromLanguageTag(bcp) ?: return false
            val model = com.google.mlkit.nl.translate.TranslateRemoteModel.Builder(code).build()
            Tasks.await(
                com.google.mlkit.common.model.RemoteModelManager.getInstance()
                    .isModelDownloaded(model),
                10, TimeUnit.SECONDS,
            )
        } catch (_: Exception) {
            false
        }
    }

    /** 下载语言包（设置页入口）。失败返回 false，不抛。 */
    fun downloadLanguage(bcp: String, isWifiRequired: Boolean = false): Boolean {
        return try {
            val code = TranslateLanguage.fromLanguageTag(bcp) ?: return false
            val model = com.google.mlkit.nl.translate.TranslateRemoteModel.Builder(code).build()
            val builder = com.google.mlkit.common.model.DownloadConditions.Builder()
            if (isWifiRequired) builder.requireWifi()
            Tasks.await(
                com.google.mlkit.common.model.RemoteModelManager.getInstance()
                    .download(model, builder.build()),
                120, TimeUnit.SECONDS,
            )
            true
        } catch (_: Exception) {
            false
        }
    }
}

/** AiCapabilities 的引擎端口适配（:core MlKitTranslationEngine 接口 → 上层实现）。 */
class MlKitEngineAdapter(private val delegate: MlKitOnDeviceTranslateEngine) : MlKitTranslationEngine {
    override fun downloadLanguage(lang: String): Boolean = delegate.downloadLanguage(lang)
}
