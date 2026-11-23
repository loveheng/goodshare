package com.zzh.goodshare.wiring

import android.content.Context
import com.zzh.goodshare.core.ai.OnDeviceAsyncService
import com.zzh.goodshare.core.ai.OnDeviceBridgePort
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.mcp.ERR_HOST_REJECTED
import com.zzh.goodshare.core.mcp.McpRpcError
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.core.model.InboxItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * W6-a 端侧异步消费装配（T4.15；behavior/e4-nav-vault.md §5/§6；main.dart 序
 * `OnDeviceAsyncService.init` 对位——AppGraph 组合根装配单例）。
 *
 * - 桥端口 = `McpEngine.reverseRequest` 适配（引擎侧快速失败：onEventEmitter null →
 *   `ERR_HOST_REJECTED` 抛错 → 映射环境态 null=宿主未连入；其余宿主错误帧上抛，
 *   服务侧 `[DEGRADE] on_device_poll_failed` 留痕下轮重试）；
 * - 登记表存储 = SharedPreferencesPreferencesPort（`flutter.on_device.deferred.v1`
 *   同文件同前缀——双包 KV 无缝继承，PrefsPort C5 兼容面）；
 * - 生命周期 = AppLifecycleHub 订阅（回前台拉一次 + 前台 30s 周期；退后台即停
 *   No Active Polling——AiQueueGate 同款 collect 装配）；
 * - 正文指纹只读端口注入（repo.byId → bodyMd5），服务不读 Repository（分层边界）。
 */
class OnDeviceConsumer(
    app: Context,
    private val repo: Repository,
    private val hub: AppLifecycleHub,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 桥端口适配（引擎延迟就绪：调用时经 AppGraph.mcpEngine 现取）。 */
    private inner class EngineBridge : OnDeviceBridgePort {
        override fun call(method: String, params: Map<String, Any?>): Map<String, Any?>? = try {
            @Suppress("UNCHECKED_CAST")
            AppGraph.mcpEngine.reverseRequest(method, params) as? Map<String, Any?>
        } catch (e: McpRpcError) {
            // 引擎快速失败语义：宿主未连入（Binder 未接入）= 环境态 → null；
            // 其余（配额/超时/身份）= 宿主错误帧 → 上抛由服务 DEGRADE 留痕。
            if (e.code == ERR_HOST_REJECTED) null else throw e
        }
    }

    /** 消费服务单点（UI 经 AppGraph.onDevice.service 消费 events/登记面）。 */
    val service = OnDeviceAsyncService(
        EngineBridge(),
        SharedPreferencesPreferencesPort(app),
    )

    /** 组合根装配（AppGraph.init 一次；幂等由服务 _inited 门卫兜底）。 */
    fun start() {
        scope.launch {
            service.init { itemId ->
                repo.byId(itemId)?.let { InboxItem.bodyMd5(it.humanMd) }
            }
        }
        scope.launch { hub.onResumed.collect { service.onForeground() } }
        scope.launch { hub.onBackgrounded.collect { service.onBackgrounded() } }
    }
}
