package com.zzh.goodshare.debugbridge

import android.app.Activity
import androidx.navigation.NavController

/** benchmark 变体空实现：调试桥仅 debug 编译面（与 release 桩同源，perf-tuning T1.3）。 */
object DebugBridgeWiring {
    fun install(activity: Activity, nav: NavController) = Unit
}
