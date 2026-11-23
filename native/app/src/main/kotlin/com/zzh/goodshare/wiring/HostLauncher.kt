package com.zzh.goodshare.wiring

import android.content.Context
import android.content.Intent

/** 宿主拉起（Flutter host_launch 通道对位，eval §5 自定义平台通道六处之一）：
 *  按包名拉起 goodhub 主界面。Manifest <queries><package> 已声明包可见性
 *  （缺声明时已装也误判「未安装」——Flutter 侧实测教训平移，见 AndroidManifest 注记）。
 *  未安装返回 null，调用方 toast 兜底**不误报成功**（形态 B 徽标语义）。
 *  §3.12.3 一键唤醒同走此口。 */
object HostLauncher {

    const val HOST_PACKAGE = "com.zzh.goodhub"

    /** 拉起宿主；true = 已发射 Intent，false = 未安装（getLaunchIntent null）。 */
    fun launch(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(HOST_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }
}
