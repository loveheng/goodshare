package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.TaskActionCodec
import java.io.File

/** ML 能力统一抽象（2026-09-29 决策；lib/ai/ml_capability.dart 同步化移植）。
 *
 *  端侧 ML 能力统一收口：前置（ensureReady/handles）环境与路由、执行（run，平台差异面——
 *  经引擎端口注入，MLKit 实现落 :app T2.7）、后置（normalize）统一 ReconstructResult、
 *  后置（dispose）释放常驻模型。
 *
 *  与 [AiReconstructor] 的关系：[MlCapability] 直接实现之——reconstruct 默认组合
 *  前置+执行+后置，ML 能力统一接入 ReconstructorRegistry，QueueConsumer 零改动。 */

/** 能力执行形态。 */
enum class ExecutionMode {
    /** 后台异步队列（条码 / 语言识别 / 实体提取 / 图片分类）。 */
    backgroundQueue,

    /** 前台调起系统 UI（文档扫描相机流程）；不经队列，UI 直接 ensureReady + run。 */
    foregroundUi,

    /** 预留占位（人脸 / 物体 / 姿势）：不引依赖、不实现，仅留接口不抢相册职责。 */
    placeholder,
}

/** 前置初始化结果：环境是否允许 + 不可用时原因（R1 可观测）。 */
class CapabilityReadiness(val available: Boolean, val reason: String? = null) {
    companion object {
        val ready = CapabilityReadiness(true)
        fun unavailable(reason: String) = CapabilityReadiness(false, reason)
    }
}

/** 所有 ML 能力统一抽象，直接实现 [AiReconstructor]：reconstruct 默认组合前置+执行+后置。 */
abstract class MlCapability : AiReconstructor {
    /** 能力标识，约定等于后台队列类的 task_action 常量值，用于路由与 UI / MCP 入口对齐。 */
    abstract val id: String

    abstract val mode: ExecutionMode

    /** 前置初始化器：环境允许？模型就绪？不可用时 reason 进 UI / MCP 提示。 */
    abstract fun ensureReady(): CapabilityReadiness

    /** 前置路由：是否处理该输入（按 task_action / itemType）。 */
    abstract override fun handles(input: ReconstructInput): Boolean

    /** 执行：平台差异只活在这里（引擎端口调用，MLKit 实现在 :app）。 */
    abstract fun run(input: ReconstructInput): Any?

    /** 后置归一化器：原始输出 → 统一 ReconstructResult。 */
    abstract fun normalize(raw: Any?, input: ReconstructInput): ReconstructResult

    /** 后置释放：释放常驻模型（可选 override）。 */
    open fun dispose() {}

    override val isAvailable: Boolean get() = ensureReady().available

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        val ready = ensureReady()
        if (!ready.available) {
            // 能力不可用（如环境不允许）：降级为占位完成并明说原因（R1 / R3）。
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = ready.reason ?: "能力当前不可用（已降级，未执行）",
            )
        }
        return try {
            normalize(run(input), input)
        } catch (e: Exception) {
            // 执行异常也归占位完成，原因进 note（绝不静默）。
            ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = "处理失败：$e",
            )
        }
    }
}

/** 图片标签引擎端口（MLKit ImageLabeler 实现落 :app）：null = 推理失败。 */
fun interface LabelEngine {
    fun label(path: String): List<RawLabel>?
}

/** 单条原始标签（置信度过滤与中文映射归能力编排）。 */
data class RawLabel(val label: String, val confidence: Float)

/** [ImageLabelCapability.run] 的原始输出：已映射+已过滤标签（或标记文件缺失）。 */
class ImageLabelRaw(val tags: List<String>, val fileMissing: Boolean = false)

/** 条码引擎端口（MLKit BarcodeScanning 实现落 :app）：null = 扫描失败。 */
fun interface BarcodeEngine {
    fun scan(path: String): List<BarcodeHit>?
}

/** 单条条码命中（format 名 = Dart 插件 enum 名逐字，C4 facets 契约面）。 */
data class BarcodeHit(val format: String, val value: String)

/** [BarcodeCapability.run] 的原始输出：[类型:值] 列表（或标记文件缺失）。 */
class BarcodeRaw(val entries: List<String>, val fileMissing: Boolean = false)

/** 文档扫描端口（MLKit DocumentScanner 实现落 :app；前台相机流）。 */
fun interface DocumentScannerPort {
    fun scan(): DocumentScanRaw
}

/** [DocumentScanCapability.run] 的原始输出：扫描到的图片路径 + 可选 PDF uri + GMS 不可用标记。 */
data class DocumentScanRaw(
    val images: List<String> = emptyList(),
    val pdfUri: String? = null,
    val gmsUnavailable: Boolean = false,
)

/** 图片分类（ML Kit Image Labeling，2026-09-29）：base 模型 bundled 离线可用，不依赖 Play 动态下发。
 *  仅手动触发（task_action=classify_image），产出写入 facets['分类']；英文标签经 [imageLabelZh]
 *  离线转中文。错误/空产出按 R1/R3 必须可观测。lib/ai/image_label_reconstructor.dart 逐字移植。 */
class ImageLabelCapability(private val engine: LabelEngine) : MlCapability() {
    override val id = TaskActionCodec.TASK_CLASSIFY_IMAGE
    override val mode = ExecutionMode.backgroundQueue
    override fun ensureReady(): CapabilityReadiness = CapabilityReadiness.ready

    override fun handles(input: ReconstructInput): Boolean {
        val block = TaskActionCodec.parseBlockAction(input.taskAction)
        if (block != null) return block.head == "block_classify"
        return input.itemType == "image" && input.taskAction == TaskActionCodec.TASK_CLASSIFY_IMAGE
    }

    /** 执行：创建 base 模型 labeler，对图片推理，返回已映射+已过滤标签（文件缺失时标记）。 */
    override fun run(input: ReconstructInput): ImageLabelRaw {
        // 块模式源为块图片文件（queue_consumer 解析的 blockFilePath），条目级源为 rawFilePath
        val path = if (input.blockKey != null) input.blockFilePath else input.rawFilePath
        if (path.isNullOrEmpty() || !File(path).exists()) {
            return ImageLabelRaw(emptyList(), fileMissing = true)
        }
        val labels = engine.label(path) ?: return ImageLabelRaw(emptyList())
        val tags = mutableListOf<String>()
        for (l in labels) {
            if (l.confidence < 0.5f) continue // 低置信过滤（与 ImageLabelerOptions 默认阈值一致）
            val zh = imageLabelZh(l.label)
            tags.add(zh ?: l.label)
        }
        return ImageLabelRaw(tags.distinct())
    }

    /** 后置归一化：原始标签 → 统一 ReconstructResult（facets / note 同口径）。 */
    override fun normalize(raw: Any?, input: ReconstructInput): ReconstructResult {
        val r = raw as ImageLabelRaw
        val humanMd = input.rawContent ?: ""
        if (r.fileMissing) {
            // 块模式：空产物 + 原因进 note
            return if (input.blockKey != null) {
                ReconstructResult(humanMd = humanMd, blockKey = input.blockKey, blockArtifacts = emptyList(), note = "图片文件缺失，无法分类")
            } else {
                ReconstructResult(humanMd = humanMd, note = "图片文件缺失，无法分类")
            }
        }
        if (r.tags.isEmpty()) {
            return if (input.blockKey != null) {
                ReconstructResult(
                    humanMd = humanMd, blockKey = input.blockKey, blockArtifacts = emptyList(),
                    note = "未识别出已知分类（图片可能过于抽象，或模型置信度均不足 0.5）",
                )
            } else {
                ReconstructResult(humanMd = humanMd, note = "未识别出已知分类（图片可能过于抽象，或模型置信度均不足 0.5）")
            }
        }
        if (input.blockKey != null) {
            // 块模式：标签落 block_artifacts[classification]（换行分隔，便于展示与 MCP 读取）
            return ReconstructResult(
                humanMd = humanMd,
                blockKey = input.blockKey,
                blockArtifacts = listOf(BlockArtifactInput(BlockArtifactKind.CLASSIFICATION, text = r.tags.joinToString("\n"))),
                note = "已识别 ${r.tags.size} 个分类标签",
            )
        }
        return ReconstructResult(humanMd = humanMd, facets = mapOf("分类" to r.tags), note = "已识别 ${r.tags.size} 个分类标签")
    }
}

/** 手动扫描条码：显式入队 scan_barcode（与 OCR / 分类对称）。lib/ai/barcode_reconstructor.dart 逐字移植。 */
class BarcodeCapability(private val engine: BarcodeEngine) : MlCapability() {
    override val id = TaskActionCodec.TASK_SCAN_BARCODE
    override val mode = ExecutionMode.backgroundQueue
    override fun ensureReady(): CapabilityReadiness = CapabilityReadiness.ready

    override fun handles(input: ReconstructInput): Boolean {
        val block = TaskActionCodec.parseBlockAction(input.taskAction)
        if (block != null) return block.head == "block_scan_barcode"
        return input.itemType == "image" && input.taskAction == TaskActionCodec.TASK_SCAN_BARCODE
    }

    /** 执行：扫描图片中所有条码 / 二维码，返回 [类型:值] 列表（文件缺失时标记）。 */
    override fun run(input: ReconstructInput): BarcodeRaw {
        val path = if (input.blockKey != null) input.blockFilePath else input.rawFilePath
        if (path.isNullOrEmpty() || !File(path).exists()) {
            return BarcodeRaw(emptyList(), fileMissing = true)
        }
        val barcodes = engine.scan(path) ?: return BarcodeRaw(emptyList())
        val entries = mutableListOf<String>()
        for (b in barcodes) {
            if (b.value.isEmpty()) continue
            entries.add("${b.format}:${b.value}")
        }
        return BarcodeRaw(entries)
    }

    /** 后置归一化：原始条码 → 统一 ReconstructResult（facets / note 同口径）。 */
    override fun normalize(raw: Any?, input: ReconstructInput): ReconstructResult {
        val r = raw as BarcodeRaw
        val humanMd = input.rawContent ?: ""
        if (r.fileMissing) {
            return if (input.blockKey != null) {
                ReconstructResult(humanMd = humanMd, blockKey = input.blockKey, blockArtifacts = emptyList(), note = "图片文件缺失，无法扫描条码")
            } else {
                ReconstructResult(humanMd = humanMd, note = "图片文件缺失，无法扫描条码")
            }
        }
        if (r.entries.isEmpty()) {
            return if (input.blockKey != null) {
                ReconstructResult(humanMd = humanMd, blockKey = input.blockKey, blockArtifacts = emptyList(), note = "未识别到条码 / 二维码")
            } else {
                ReconstructResult(humanMd = humanMd, note = "未识别到条码 / 二维码")
            }
        }
        if (input.blockKey != null) {
            // 块模式：条码落 block_artifacts[barcode]（换行分隔 [类型:值]）
            return ReconstructResult(
                humanMd = humanMd,
                blockKey = input.blockKey,
                blockArtifacts = listOf(BlockArtifactInput(BlockArtifactKind.BARCODE, text = r.entries.joinToString("\n"))),
                note = "已识别 ${r.entries.size} 个条码 / 二维码",
            )
        }
        return ReconstructResult(humanMd = humanMd, facets = mapOf("条码" to r.entries), note = "已识别 ${r.entries.size} 个条码 / 二维码")
    }
}

/** 文档扫描（ML Kit Document Scanner，2026-09-29）：**前台调起系统相机 UI**，不经队列、不写已有条目——
 *  扫描产出直接新建条目。无 MCP 工具、不进队列路由（handles 仅作契约占位）。
 *  环境门控：**不做脆性 GMS 预检**（OCR 教训——会重演早期误关 bug），运行时优雅降级
 *  （无 GMS 抛异常 → 端口捕获归 gmsUnavailable → note 明说）。lib/ai/document_scan_capability.dart 逐字移植。 */
class DocumentScanCapability(private val scanner: DocumentScannerPort) : MlCapability() {
    override val id = TaskActionCodec.TASK_SCAN_DOCUMENT
    override val mode = ExecutionMode.foregroundUi
    override fun ensureReady(): CapabilityReadiness = CapabilityReadiness.ready

    override fun handles(input: ReconstructInput): Boolean = input.taskAction == TaskActionCodec.TASK_SCAN_DOCUMENT

    /** 执行：调起系统文档扫描相机流（前台 UI，用户点完成/取消才返回）。 */
    override fun run(input: ReconstructInput): DocumentScanRaw = scanner.scan()

    /** 后置归一化：扫描结果 → 统一 ReconstructResult，扫描产出经 machine_json 透传 UI 建条目。 */
    override fun normalize(raw: Any?, input: ReconstructInput): ReconstructResult {
        val r = raw as DocumentScanRaw
        val humanMd = input.rawContent ?: ""
        if (r.gmsUnavailable) {
            return ReconstructResult(
                humanMd = humanMd,
                note = "文档扫描不可用：设备无 Google Play 服务（GMS），无法调起系统扫描",
            )
        }
        if (r.images.isEmpty() && r.pdfUri == null) {
            return ReconstructResult(humanMd = humanMd, note = "未扫描到内容（已取消）")
        }
        return ReconstructResult(
            humanMd = humanMd,
            machineJson = mapOf("document_scan" to mapOf("images" to r.images, "pdf" to r.pdfUri)),
            note = "已扫描 ${r.images.size} 页图片" + (if (r.pdfUri != null) "（含 PDF）" else ""),
        )
    }

    companion object {
        /** 无 GMS 降级出口（:app MLKit 实现捕获平台异常后走此构造）。 */
        fun gmsUnavailable(): DocumentScanRaw = DocumentScanRaw(gmsUnavailable = true)
    }
}
