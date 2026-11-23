package com.zzh.goodshare.wiring

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * 应用生命周期广播枢纽（lib/app/lifecycle_manager.dart 对位；behavior/e4-wiring.md §2）。
 * 订阅者各自订阅关心的便捷流（任务队列/安全中心/草稿管理器解耦）。
 *
 * **口径不对称照录（禁统一）**：本 hub 的 BACKGROUNDED = ON_PAUSE（loose——草稿防抖
 * 写盘/FLAG_SECURE 宁可多写盘不丢字，Flutter onBackgrounded = paused||inactive 同 loose）；
 * PrivacyBlurOverlay（T4.1）自持严格观察器只认 paused/hidden（忽略启动动画/通知栏的
 * inactive 类误触发，防永久黑屏）。两个消费点语义实然不同。
 *
 * 内存压力广播（didHaveMemoryPressure 对位）：Activity.onTrimMemory ≥ RUNNING_LOW →
 * [onMemoryPressure]，AI 队列据此优雅中断。
 */
object AppLifecycleHub {

    private val resumedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private val backgroundedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private val memoryFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** 仅「回到前台」便捷流（队列排空/草稿恢复订阅）。 */
    val onResumed: SharedFlow<Unit> = resumedFlow

    /** 仅「离开前台」便捷流（loose 口径 = ON_PAUSE/ON_STOP）。 */
    val onBackgrounded: SharedFlow<Unit> = backgroundedFlow

    /** 系统内存压力广播。 */
    val onMemoryPressure: SharedFlow<Unit> = memoryFlow

    /** Activity 挂接（onCreate 调用一次；观察器随 lifecycle 注销）。 */
    fun attach(activity: ComponentActivity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumedFlow.tryEmit(Unit)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> backgroundedFlow.tryEmit(Unit)
                else -> {}
            }
        }
        activity.lifecycle.addObserver(observer)
    }

    /** 内存压力上行口（Activity.onTrimMemory 调用）。 */
    fun emitMemoryPressure() {
        memoryFlow.tryEmit(Unit)
    }
}
