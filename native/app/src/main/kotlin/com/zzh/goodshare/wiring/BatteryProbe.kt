package com.zzh.goodshare.wiring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log

/**
 * 电量探针（AiQueueGate 协作件）：sticky 广播读初始电量 + 动态监听
 * （battery_plus 对位 = ACTION_BATTERY_CHANGED，零权限）。
 * 取不到（桌面/模拟器）→ 维持默认 100% & unknown，视为可推理（实然照录）。
 */
class BatteryProbe(context: Context, private val onChanged: () -> Unit) {

    private val appContext = context.applicationContext

    var status: Int = BatteryManager.BATTERY_STATUS_UNKNOWN
        private set

    /** 百分比 0-100（level/scale 换算）。 */
    var level: Int = 100
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, status) ?: status
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) this@BatteryProbe.level = level * 100 / scale
            onChanged()
        }
    }

    private var registered = false

    /** 设备状态是否允许推理（charging/full/≥40%——逐字对位 _deviceOk）。 */
    val deviceOk: Boolean
        get() = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            level >= 40

    fun start() {
        try {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { sticky ->
                status = sticky.getIntExtra(BatteryManager.EXTRA_STATUS, status)
                val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) this.level = level * 100 / scale
            }
            appContext.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            registered = true
        } catch (e: Exception) {
            Log.w("BatteryProbe", "[DEGRADE] battery_probe_failed", e)
        }
    }

    fun stop() {
        if (!registered) return
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: Exception) {
            // 已注销忽略
        }
        registered = false
    }
}
