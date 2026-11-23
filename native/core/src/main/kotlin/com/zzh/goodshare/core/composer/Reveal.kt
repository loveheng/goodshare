package com.zzh.goodshare.core.composer

/** S1 显隐机制（note-editor-source-of-truth.md §3/§4.4 契约5；quick_note_reveal.dart
 *  逐字镜像）：**纯谓词 + 有界 latch，两者分离**——谓词 paint 时求值禁缓存；冻结 latch
 *  有状态且唯一归 L1（编辑器），L2/渲染层对 latch 无感知。
 *  原生消费面：:app 编辑器 VisualTransformation 对光标行当帧求值（控制器侧恒
 *  frozen=false 无 latch——实然照录，见 e4-typing §13）。 */

/** 冻结 latch（§3.2 稳定态结算）：连续手势期间显隐沿用**进入前状态**，抬手/静止后才按
 *  谓词重新结算。有界：只有两个可变字段，手势结束即复位，不派生任何文本态。 */
class RevealLatch {
    private var frozenState = false
    private var heldState = false

    /** 手势开始（拖选/长按退格/IME 组合）：冻结，显隐沿用 [heldValue]。 */
    fun freeze() {
        frozenState = true
    }

    /** 稳定态结算（抬手/静止）：按谓词最新值落定并解冻。**只在稳定态调用**。 */
    fun settle(predicateValue: Boolean): Boolean {
        frozenState = false
        heldState = predicateValue
        return heldState
    }

    val frozen: Boolean get() = frozenState

    /** 冻结期间沿用的显隐值（= 进入手势前的结算结果）。 */
    val heldValue: Boolean get() = heldState
}

/** §3.1 判据（纯谓词，单行口径）：
 *  ```
 *  reveal = 光标在该行内 ∧ (标记区之后无正文 ∨ 光标 ≤ 标记区末端) ∧ 非冻结
 *  ```
 *  纯文本行无标记可显，恒 false（无变化即无闪烁）。空列表项（`- ` 后无正文）恒显
 *  ——防「看不见、点不到、删不掉」陷阱。 */
fun revealLine(shape: LineShape, lineLength: Int, lineLocalCaret: Int, frozen: Boolean): Boolean {
    if (frozen) return false // 冻结分支实际取值走 latch.heldValue（见 revealAt）
    if (shape.isPlain) return false
    if (lineLocalCaret < 0 || lineLocalCaret > lineLength) return false
    val bodyEmpty = shape.bodyStart >= lineLength
    return bodyEmpty || lineLocalCaret <= shape.markerEnd
}

/** 全文本口径判据：定位 [caret] 所在行 → parseLine → [revealLine]。冻结时返回
 *  [heldValue]（§3.2「沿用进入前状态」），谓词不求值。纯函数（latch 值由调用方传入）：
 *  同一 (文本, 光标, 冻结态) 两次求值一致。 */
fun revealAt(text: String, caret: Int, frozen: Boolean, heldValue: Boolean): Boolean {
    if (frozen) return heldValue
    if (caret < 0 || caret > text.length) return false
    var start = 0
    for (i in 0..text.length) {
        if (i == text.length || text[i] == '\n') {
            // 行区间 [start, i)
            if (caret in start..i) {
                val line = text.substring(start, i)
                val shape = parseLine(line)
                return revealLine(shape, line.length, caret - start, frozen = false)
            }
            start = i + 1
        }
    }
    return false
}
