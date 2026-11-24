package com.zzh.goodshare.ui.quicknote

import com.zzh.goodshare.core.model.QuickNoteDraft
import com.zzh.goodshare.mcp.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object QuickNoteCache {
    // 静态热缓存：系统相机/权限弹窗 Activity 重建幸存（与草稿同口径 2026-09-30）
    var expanded: Boolean = false
    var rows: List<List<String>> = emptyList()
    var tags: List<String> = emptyList()

    /** 格式面板开合（运行时态跨进程幸存：进程被系统管家杀掉重开后，编辑器随
     *  expanded 恢复展开，面板若不持久化会「回来就没」——2026-11-24 实证）。 */
    var panelOpen: Boolean = false
}

internal const val DRAFT_ID = "quick_note_bar"

/** 收合态露出高度（便签顶边拉手）。 */
internal const val PEEK_DP = 52

/** 草稿落盘（drafts 表持久事实源）：payload=QuickNoteDraft（codec :core 已落）。
 *  三口 flush（收合/dispose/退后台）= flush=true 直写；防抖 800ms 走本调度器。 */
internal fun persistDraft(expandedNow: Boolean, flush: Boolean) {
    QuickNoteCache.expanded = expandedNow
    if (!flush) return
    try {
        val payload = QuickNoteDraft(
            segs = QuickNoteCache.rows,
            tags = QuickNoteCache.tags,
            todo = false,
            expanded = expandedNow,
            panelOpen = QuickNoteCache.panelOpen,
        ).encode()
        AppGraph.drafts.save(DRAFT_ID, DRAFT_ID, payload)
    } catch (e: Exception) {
        android.util.Log.e("QuickNoteBar", "[DEGRADE] quick_note_draft_save_failed", e)
    }
}

/** 800ms 防抖写（quick-note-draft.md 口径；单实例速记条——全局 Job 即可）。 */
private var debounceJob: Job? = null

internal fun scheduleDraftSave() {
    debounceJob?.cancel()
    debounceJob = CoroutineScope(Dispatchers.IO).launch {
        delay(800)
        persistDraft(QuickNoteCache.expanded, flush = true)
    }
}

/** 磁盘草稿恢复（防覆盖前置：编辑区已有内容/挂签则跳过——异步窗口内用户已起笔则新
 *  内容下个变更点覆盖旧草稿；损坏 [DEGRADE] 不阻断书写）。返回 null=无可恢复。 */
internal fun restoreDraftFromDisk(): QuickNoteDraft? {
    val raw = try {
        AppGraph.drafts.load(DRAFT_ID)
    } catch (e: Exception) {
        android.util.Log.w("QuickNoteBar", "[DEGRADE] quick_note_draft_load_failed", e)
        return null
    }
    if (raw == null) return null
    return QuickNoteDraft.tryDecode(raw)
}

internal fun deletePersistedDraft() {
    try {
        AppGraph.drafts.delete(DRAFT_ID)
    } catch (e: Exception) {
        android.util.Log.w("QuickNoteBar", "[DEGRADE] quick_note_draft_delete_failed", e)
    }
}
