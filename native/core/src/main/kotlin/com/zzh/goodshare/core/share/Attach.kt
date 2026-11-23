package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.model.InboxItem
import java.io.File

/**
 * 附件引用状态与可达性（lib/doc/attach.dart 逐字移植；content-pipeline.md §7；
 * behavior/e4-capture.md §11）。
 *
 * 引用模式下（app 不复制原件）原件可能被删除或授权失效，UI 必须能判定并**明示**——
 * 不能只显示一个 broken_image 图标了事（R1：降级/失效必须被用户感知）。
 *
 * 状态机：`ref`（引用未复制）→ 用户点导入 → `owned`（已持有副本）；
 * 任何状态下原件不可达 → `lost`。
 */
object Attach {

    /** 依据「当前状态 + 是否可达」解析最终状态（纯函数，可单测）。
     *  - `lost` 且又变可达（如原件恢复）→ 回到 `owned`（曾持有副本的语义）
     *  - 其余状态不可达 → `lost` */
    fun resolveState(state: String, reachable: Boolean): String = when {
        !reachable -> InboxItem.ATTACH_LOST
        state == InboxItem.ATTACH_LOST -> InboxItem.ATTACH_OWNED
        else -> state
    }

    /** 引用中（未复制）——app 不持有，原件失效即不可访问。 */
    fun isRef(state: String): Boolean = state == InboxItem.ATTACH_REF

    /**
     * 附件是否可读。无附件（纯文本条目）视为可达——它本来就没有外部依赖。
     * content:// / file:// 是跨进程 URI，JVM File 无法 stat——交 [uriProbe]
     * 平台探针（ContentResolver / 远程判定）；探针缺失或检测异常时**保守视为可达**
     * （不误报 lost），实然语义与 Dart 平台桥兜底同构。
     * 其余路径 stat IO 失败（权限/路径非法）按不可达处理，不抛给 UI。
     */
    fun reachable(item: InboxItem, uriProbe: ((String) -> Boolean)? = null): Boolean {
        val path = item.rawFilePath
        if (path.isNullOrEmpty()) return true
        if (path.startsWith("content://") || path.startsWith("file://")) {
            return try {
                uriProbe?.invoke(path) ?: true
            } catch (_: Exception) {
                true
            }
        }
        return try {
            File(path).exists()
        } catch (_: Exception) {
            false
        }
    }

    /** 失效态文案（给 UI 直接展示；不自行编造兜底文案，只陈述事实）。 */
    fun statusText(state: String): String? = when (state) {
        InboxItem.ATTACH_REF -> "临时引用：原件删除或授权失效后将无法打开"
        InboxItem.ATTACH_LOST -> "原件已不可访问（可能已删除或授权过期）"
        else -> null
    }
}
