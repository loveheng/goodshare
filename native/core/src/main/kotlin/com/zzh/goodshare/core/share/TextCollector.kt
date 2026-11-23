package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.action.AppendSegmentCommand
import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.ai.PreferencesPort
import com.zzh.goodshare.core.model.InboxItem

/**
 * 文本收集服务（lib/share/text_collector.dart 逐字移植；behavior/e4-capture.md §2）：
 * 分散/合并模式（设计 §4.9）+ 入库即入队（PRD 模块二）。
 *
 * 合并判定（F6 决策）：同一来源 App + 窗口期（窗口 SSOT=[ItemActionHandler.mergeWindowMs]）
 * 内的连续文本收集追加进同一条目——raw_content 拼接、appendix_json 记段、edit_locked=1；
 * 窗口过期或换源则开启新链。MCP add_item 不走本服务，永远独立成条。
 *
 * **本服务只做「策略」（并哪条链），不做「约束」**：落库与追加一律经
 * [ItemActionHandler]（CollectCommand / AppendSegmentCommand），模式与窗口的校验在
 * 动作层再拦一次（防呆下沉），AI 经 MCP append_segment 受同一约束。
 */
class TextCollector(
    private val handler: ItemActionHandler,
    private val prefs: PreferencesPort,
) {
    companion object {
        const val PREF_MODE = "collect_mode"
        private const val DEFAULT_SOURCE_APP = "unknown"
    }

    var mode: String = InboxItem.MODE_SCATTER
        private set

    /** 启动时装载（main/wiring 对位 Dart load()）。 */
    fun load() {
        mode = if (prefs.getString(PREF_MODE) == InboxItem.MODE_MERGE) {
            InboxItem.MODE_MERGE
        } else {
            InboxItem.MODE_SCATTER
        }
    }

    /** 切换收集模式（设置页调用）；合并模式下新收集默认锁定，须「解除编辑」后方可改。 */
    fun setMode(m: String) {
        mode = if (m == InboxItem.MODE_MERGE) InboxItem.MODE_MERGE else InboxItem.MODE_SCATTER
        prefs.setString(PREF_MODE, mode)
    }

    /** 合并链追加窗口（单一事实源取自动作层，避免两处窗口漂移）。 */
    val mergeWindowMs: Long get() = handler.mergeWindowMs

    /**
     * 收集一段文本（分享 / 粘贴 / 速记便签共用入口）。返回落库条目；空文本返回 null。
     * 边界：纯 URL 段不参与合并、始终独立成条（否则无法被 summarize_url 单独处理）；
     * 仅 note 段进合并链（2026-09-27 实现期收窄，F6 精神内）。
     * [tags]：速记便签「标签」按钮挂的标签，随条目落库（分享路径不传）。
     */
    fun collectText(text: String, sourceApp: String? = null, tags: List<String>? = null): InboxItem? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        val src = sourceApp ?: DEFAULT_SOURCE_APP
        val parsed = parseCollectedText(trimmed)
        val merging = mode == InboxItem.MODE_MERGE && parsed.type == InboxItem.TYPE_NOTE

        if (merging) {
            mergeIntoRecent(trimmed, src)?.let { return it }
        }

        return handler.execute(
            CollectCommand(
                itemType = parsed.type,
                sourceApp = src,
                rawContent = parsed.text,
                humanTitle = parsed.title,
                tags = if (tags.isNullOrEmpty()) null else tags,
                collectMode = if (merging) InboxItem.MODE_MERGE else InboxItem.MODE_SCATTER,
            ),
        ).item
    }

    /** 尝试把新段追加进最近的合并链；无可并候选返回 null（由调用方开新链）。 */
    private fun mergeIntoRecent(segment: String, sourceApp: String): InboxItem? {
        val candidates = handler.recentMergeItems(sourceApp = sourceApp, limit = 5)
        if (candidates.isEmpty()) return null
        val windowStart = System.currentTimeMillis() - mergeWindowMs
        for (item in candidates) {
            val lastTs = maxOf(item.createdAt, item.appendix.lastOrNull()?.ts ?: Long.MIN_VALUE)
            if (lastTs < windowStart) continue // 超窗口：不是候选，交给调用方开新链
            return handler.execute(AppendSegmentCommand(item.id!!, segment, sourceApp = sourceApp)).item
        }
        return null
    }
}
