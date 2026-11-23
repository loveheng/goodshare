package com.zzh.goodshare.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay

/**
 * 隐私遮罩（behavior §3.7 逐字对位）：App 进入真正退后台状态时全屏高斯模糊 + 加锁图标，
 * 防多任务卡片对当前屏幕的自动快照偷窥；回到前台瞬间移除。
 *
 * 状态机（怪点级）：ON_PAUSE/ON_STOP 置模糊（paused/hidden 对位）；ON_RESUME 无条件解除；
 * ON_CREATE/ON_START 完全忽略——Android 启动动画/通知栏下拉/多窗切换频繁发出且不补
 * resumed，据此置黑=启动即永久黑屏，据此解黑=真后台泄隐私（Flutter inactive 忽略两全其美）。
 * 启动安全网：首帧后与 ~600ms 后各用权威 currentState 校正一次（极少数机型首帧 paused
 * 不再补 resumed → 防永久黑屏；仅确认 RESUMED 才解除）。
 *
 * 挂载点：Activity content 最外层，覆盖所有内容（含 Sheet/Dialog 独立窗口的视觉防护
 * 由 FLAG_SECURE 承担——T4.15 接线；本遮罩只护主窗口）。Compose 对位陷阱：
 * ModalBottomSheet 在独立窗口，语义树/走查须反射扫全窗口（lessons【compose-宿主】）。
 */
@Composable
fun PrivacyBlurOverlay(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var blurred by remember { mutableStateOf(false) }
    // 安全域态（VaultSecureGate §4 裁决 2026-11-22 品牌罩层兜底）：vault 语境退后台
    // → 全屏鹦鹉螺品牌替换（非模糊——模糊仍有轮廓泄露，「保险箱关上了」仪式感）；
    // 其余语境维持模糊+锁（现状零变化）。ROM pause 瞬间快照竞态 = T4.1 已注记共同边界。
    val secured by com.zzh.goodshare.wiring.VaultSecureGate.secured.collectAsState()

    // 启动安全网：首帧 + 600ms 各校正一次（仅确认回到前台才解除模糊）
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) blurred = false
        delay(600)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) blurred = false
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> blurred = false
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY,
                -> blurred = true
                else -> {} // ON_CREATE/ON_START：完全忽略（inactive 对位）
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 背景模糊语义（Flutter BackdropFilter 对位）：Modifier.blur 是自绘模糊、不糊背后内容，
    // 必须经 graphicsLayer.renderEffect 作用在内容层自身；遮罩层只画 surface 50% 罩 + 锁图标。
    Box(
        modifier.graphicsLayer {
            // 品牌全遮语境禁自绘模糊（内容被全屏替换，模糊无意义且费帧）
            if (blurred && !secured) renderEffect = BlurEffect(20.dp.toPx(), 20.dp.toPx(), TileMode.Decal)
        },
    ) {
        content()
        if (blurred && secured) {
            // 品牌全遮（鹦鹉螺 = 唯一品牌符号，Brand.kt 色板已重映射资产）
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                NautilusGlyph(size = 96.dp)
            }
        } else if (blurred) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            }
        }
    }
}
