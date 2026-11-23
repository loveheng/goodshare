package com.zzh.goodshare.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets
import kotlinx.coroutines.delay

/**
 * 全局 Toast（2026-10-06 拍板，替代 SnackBar；behavior/e4-theme-components.md §3.3 逐字对位）：
 * **顶部微倒角浮动卡片**——拇指热区在下半屏，成功/信息类提示不压速记条与底部操作条；
 * 时长与信息性质解耦（轻确认 1.5s / 状态 3s / 失败驻留），全部可上滑划走
 * （fling 响应，不要求拖过阈值）。
 *
 * - 去胶囊硬约束：圆角矩形 Radii.lg，禁胶囊；
 * - 装饰不走橘红：success/info 图标 onSurfaceVariant，仅 error 用 colorScheme.error
 *   （语义色非装饰色）；底 surfaceContainerHighest；
 * - 单例替换（禁叠罗汉）：轻提示交叉替换文案重置计时；error 升级即时顶替；
 *   现存 error + 新来轻档 = 忽略轻档（error 驻留不被顶掉）；
 * - 触感：error 必配 mediumImpact；success/info 默认静音（操作本身已有轻反馈），
 *   调用点可显式开（[ToastRequest.haptic]）。
 */
enum class ToastKind { SUCCESS, INFO, ERROR }

/** toast 行动点（error 驻留档的 tonal 小按钮；其余档无操作位）。 */
data class ToastAction(val label: String, val onClick: () -> Unit)

data class ToastRequest(
    val message: String,
    val kind: ToastKind,
    val action: ToastAction?,
    val haptic: Boolean,
    val seq: Int,
)

/** 全局唯一入口：任意层（页面/Sheet/动作回执）均可 [ToastManager.show]。 */
object ToastManager {

    private val state = mutableStateOf<ToastRequest?>(null)

    /** 当前 toast（ToastHost 组合面消费；null = 无）。 */
    internal val current: ToastRequest? get() = state.value

    /**
     * 展示/替换。单例替换：现存轻档被任意新 toast 顶替（换文案重置计时）；
     * error 可顶替一切；现存 error 只被新 error 顶替（轻档忽略）。
     */
    fun show(
        message: String,
        kind: ToastKind = ToastKind.INFO,
        action: ToastAction? = null,
        haptic: Boolean = false,
    ) {
        val cur = state.value
        if (cur != null) {
            if (cur.kind != ToastKind.ERROR || kind == ToastKind.ERROR) {
                state.value = ToastRequest(message, kind, action, haptic, cur.seq + 1)
            }
            // 现存 error + 新来轻档：error 驻留不被轻提示顶掉，忽略
            return
        }
        state.value = ToastRequest(message, kind, action, haptic, 1)
    }

    /** 收起（seq 校验防旧请求误清新请求）。 */
    fun dismiss(seq: Int) {
        if (state.value?.seq == seq) state.value = null
    }
}

/** 根部宿主（MainActivity 挂一次）：顶部浮动卡 + 计时 + 触感。 */
@Composable
fun ToastHost(modifier: Modifier = Modifier) {
    val toast = ToastManager.current
    val view = LocalView.current

    // 触感：error 必配 mediumImpact；其余显式 haptic=true 才 lightImpact。
    LaunchedEffect(toast?.seq) {
        val t = toast ?: return@LaunchedEffect
        when {
            t.kind == ToastKind.ERROR -> performHaptic(view, HapticTier.MEDIUM)
            t.haptic -> performHaptic(view, HapticTier.LIGHT)
        }
    }

    // 计时与性质解耦：success 1.5s / info 3s / error 驻留（手动滑走或点操作）。
    LaunchedEffect(toast) {
        val t = toast ?: return@LaunchedEffect
        val ms = when (t.kind) {
            ToastKind.SUCCESS -> 1500L
            ToastKind.INFO -> 3000L
            ToastKind.ERROR -> 0L
        }
        if (ms > 0) {
            delay(ms)
            ToastManager.dismiss(t.seq)
        }
    }

    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(200, easing = EaseOutCubic)) +
                slideInVertically(
                    initialOffsetY = { -it / 5 }, // 顶部轻微下落 -0.2（≈10px，忌大幅入屏）
                    animationSpec = tween(200, easing = EaseOutCubic),
                ),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = Insets.lg.dp),
        ) {
            val t = toast ?: return@AnimatedVisibility
            ToastCard(t)
        }
    }
}
