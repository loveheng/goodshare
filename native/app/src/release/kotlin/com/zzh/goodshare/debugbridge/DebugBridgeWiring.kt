package com.zzh.goodshare.debugbridge

import android.app.Activity
import androidx.navigation.NavController

/** release 变体空实现：调试桥仅 debug 编译面（对位 Flutter !kReleaseMode 装配）。 */
object DebugBridgeWiring {
    fun install(activity: Activity, nav: NavController) = Unit
}
