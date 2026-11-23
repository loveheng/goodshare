package com.zzh.goodshare.ui.components

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView

/** 触感三档收口（ui-design §6.0 触感映射；e4-selection §7）：Compose 1.7 HapticFeedbackType
 *  只有 LongPress/TextHandleMove 两档，粒度不够 —— 走 View 常量三档全（light=KEYBOARD_TAP /
 *  medium=VIRTUAL_KEY / heavy=LONG_PRESS），调用方拿 [Haptics] 实例调对应档。 */
class Haptics(private val view: View) {
    /** 直发常量（SelectionActions haptic:(Int)->Unit 消费口）。 */
    fun perform(constant: Int) = view.performHapticFeedback(constant)

    /** 轻档：模式信号/轻交互（card-batch-selection：长按进模式=light 由调用方给）。 */
    fun light() = view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    /** 中档：成功落库（批量动作成功=medium 拍板）。 */
    fun medium() = view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

    /** 重档：危险确认（ConfirmDialog danger 档已内附）。 */
    fun heavy() = view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

@Composable
fun rememberHaptics(): Haptics = Haptics(LocalView.current)
