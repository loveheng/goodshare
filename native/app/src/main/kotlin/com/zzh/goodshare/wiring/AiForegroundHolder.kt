package com.zzh.goodshare.wiring

import com.zzh.goodshare.mcp.ForegroundCoordinator
import com.zzh.goodshare.mcp.ForegroundKeys
import com.zzh.goodshare.mcp.FgSpec

/**
 * AI 前台服务持有器（AiQueueGate 协作件）：经 ForegroundCoordinator 独立声明 AI 保活
 * （与 MCP 共享单实例、生命周期解绑——最后 release 停服务），持有 3s 进度刷新由门控
 * timer 驱动（通知「剩余 N 条待处理」，逐字对位 Flutter 版文案）。
 */
class AiForegroundHolder(private val context: android.content.Context) {

    /** 当前是否经由协调器持有前台服务。 */
    var held: Boolean = false
        private set

    /** 独立声明 AI 保活（不依赖/不检查 MCP 是否持有——解绑先例平移）。 */
    fun hold(pending: Long) {
        ForegroundCoordinator.acquire(
            context,
            ForegroundKeys.AI_TAG,
            FgSpec(
                ForegroundKeys.FG_CHANNEL_ID,
                "拾贝 · AI 离线处理中",
                "剩余 $pending 条待处理",
            ),
        )
        held = true
    }

    /** 刷新通知剩余数（通知更新失败不阻塞队列）。 */
    fun updateProgress(pending: Long) {
        try {
            ForegroundCoordinator.update(
                context,
                ForegroundKeys.AI_TAG,
                "拾贝 · AI 离线处理中",
                "剩余 $pending 条待处理",
            )
        } catch (_: Exception) {
            // 通知更新失败不阻塞队列
        }
    }

    /** 释放 AI 保活声明（前台照常跑；服务去留由协调器按剩余持有者决定）。 */
    fun release() {
        if (!held) return
        ForegroundCoordinator.release(context, ForegroundKeys.AI_TAG)
        held = false
    }
}
