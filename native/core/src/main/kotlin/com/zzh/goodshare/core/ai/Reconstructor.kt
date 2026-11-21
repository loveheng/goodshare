package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult

/** AI 双态重构输入：待处理的脏数据（V2 需求 §3.8 接口契约；lib/ai/reconstructor.dart 逐字移植）。 */
class ReconstructInput(
    val itemId: String,
    val itemType: String,
    val sourceType: String? = null,
    val rawContent: String? = null,
    /** 已有人类态（翻译层需要：译文基于人类态产出，且不得回写覆盖它）。 */
    val humanMd: String? = null,
    /** 附件路径（图片 OCR / 音频处理用）。 */
    val rawFilePath: String? = null,
    /** 队列任务动作（ai_task_queue.task_action）。区分「摄入后的通用重构」与「用户手动触发的专项处理」
     *  ——音频转写仅手动（2026-09-28 用户拍板），只有本值为 transcribe_audio 时才走转写实现。 */
    val taskAction: String? = null,
    /** 条目既有标签（LLM 关键词提取需并入既有标签，不覆盖用户手动打的）。 */
    val humanTags: List<String> = emptyList(),
    /** 块附件通道（2026-10-05 v21）：非空 = 块任务（动作串 block_*），输入源为块媒体文件与块产物。 */
    val blockKey: String? = null,
    /** 块媒体文件的沙箱绝对路径（queue_consumer 按 blockKey 解析后传入；重建器不感知 local:// 标记）。
     *  null = 解析失败（文件缺失）。 */
    val blockFilePath: String? = null,
    /** 块翻译/摘要的源产物文本（queue_consumer 从 block_artifacts 读出后传入；无源产物时为 null）。 */
    val blockSourceText: String? = null,
)

/** AI 双态重构能力接口（V2 §3.8）：以接口定义能力，实现可插拔替换；队列 / UI / MCP 层不耦合任何单一后端。
 *  新增一种 AI 后端 = 实现接口 + 注册。 */
interface AiReconstructor {
    /** 设备是否具备运行该实现的能力（供运行期门控路由）。 */
    val isAvailable: Boolean

    /** 是否处理该输入类型（按条目类型路由，防止先注册的实现截胡其他类型的任务）。 */
    fun handles(input: ReconstructInput): Boolean

    /** 执行双态重构：输入脏数据，产出人类态 / 机器态 / 标签。 */
    fun reconstruct(input: ReconstructInput): ReconstructResult
}

/** V1 占位实现：raw_content 原样入 human_md、machine_json 留空、is_processed=1，
 *  保证端到端不卡死（PRD 模块二 v1 行为）；V2 由 SystemModelReconstructor 等替换。 */
class PlaceholderReconstructor : AiReconstructor {
    override val isAvailable: Boolean get() = true
    override fun handles(input: ReconstructInput): Boolean = true
    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        // 兜底占位：无具体实现处理该类型时落此。按 R3「降级须可观测」明说原因，
        // 否则用户/AI 看到内容原样、分不清「没跑 AI」还是「跑完零产出」。
        return ReconstructResult(
            humanMd = input.rawContent ?: "",
            note = "未执行 AI 重构（占位实现兜底：当前无对应处理模块），内容保留原始态",
        )
    }
}

/** 运行期路由（V2 §3.7/§3.8）：按输入类型取首个 handles 且 isAvailable 的实现；占位实现恒真兜底不卡死。 */
class ReconstructorRegistry(impls: List<AiReconstructor>) {
    init {
        require(impls.isNotEmpty()) { "Registry 至少包含一个实现" }
    }

    private val impls: List<AiReconstructor> = impls.toList()

    companion object {
        /** MVP 默认注册表：仅占位实现。 */
        fun defaultRegistry(): ReconstructorRegistry = ReconstructorRegistry(listOf(PlaceholderReconstructor()))
    }

    fun resolve(input: ReconstructInput): AiReconstructor {
        for (impl in impls) {
            if (impl.handles(input) && impl.isAvailable) return impl
        }
        // 正常不可达：占位实现 handles/isAvailable 恒真
        throw IllegalStateException("Registry 中没有可用实现（应始终包含 PlaceholderReconstructor 兜底）")
    }
}
