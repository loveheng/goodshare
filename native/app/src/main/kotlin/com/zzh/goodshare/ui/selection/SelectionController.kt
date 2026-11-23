package com.zzh.goodshare.ui.selection

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 列表批量选择模式状态机（e4-selection §2：selection_scope.dart 逐字移植，2026-10-02 拍板）。
 *  长按进模式 → 模式中点按加/减选（减到空仍保持模式——零选中置灰拍板）→ 批量操作栏执行。 */
class SelectionController {
    var active by mutableStateOf(false)
        private set
    var ids by mutableStateOf(emptySet<String>())
        private set

    val count: Int get() = ids.size

    fun isSelected(id: String): Boolean = active && id in ids

    /** 长按进入模式并选中该卡片（清空再选——跨次进入无残留）。 */
    fun enter(id: String) {
        active = true
        ids = setOf(id)
    }

    /** 模式中点按：加选 / 减选（非 active 时等价 enter）。 */
    fun toggle(id: String) {
        if (!active) {
            enter(id)
            return
        }
        ids = if (id in ids) ids - id else ids + id
    }

    /** 退出模式（✕ / 返回手势 / 动作成功后）。 */
    fun exit() {
        if (!active) return
        active = false
        ids = emptySet()
    }
}
