package com.zzh.goodshare.mcp

import android.util.Log
import com.zzh.goodhub.mcp.IMcpCallback
import com.zzh.goodhub.mcp.plugin.GoodHubPluginService
import com.zzh.goodshare.core.mcp.McpJson

/** goodshare 本地 Binder 插件服务（server 端，thirdconnect.md §1.2.2；原生版 T3.5）。
 *
 *  迁移模式承 Flutter 侧同款接管形态（2026-10-20 起）：继承官方 SDK
 *  [GoodHubPluginService]（AIDL 语义 IMcpChannel/IMcpCallback + 基类 onBind 由 :contract
 *  承载），仅重写三个接管口子把请求路由到 :core [McpEngine]——**无 MethodChannel、
 *  无 Flutter 引擎**，工具派发 = :core ToolRegistry（@McpTool 反射注册表，44 工具
 *  golden 向量对账）。
 *  - [handleJsonRpc]：全部 JSON-RPC（initialize/tools/resources/prompts）转引擎
 *    [McpEngine.handleJsonRpc]，Binder 线程同步执行（不 ANR，§1.2.3）。
 *  - [onHostCallback]：宿主 registerCallback——事件通道已恒接（onCreate 起 emitter 挂
 *    SDK emitEvent），回调断连由宿主 DeathRecipient 感知。
 *  - [onHostAnswerReverse]：宿主对反向请求的应答回程 → [McpEngine.answerReverse]。
 *
 *  AIDL 契约唯一来自 SDK 的 :contract AAR（com.zzh.goodhub.mcp.IMcpChannel/IMcpCallback）；
 *  DESCRIPTOR / 方法签名 / 发现约定全部冻结（改 = 存量插件 bind 全败且运行期才暴露）。
 */
class McpBinderService : GoodHubPluginService(SERVER_ID, SERVER_TITLE) {

    @Volatile
    private var engine: com.zzh.goodshare.core.mcp.McpEngine? = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate（原生引擎装配，单连接制）")
        val e = McpEngineHost.engine(applicationContext)
        // 事件通道恒接（Dart 版 mcpBinderMain 同款）：task_queued / _async 终帧 / 反向请求
        // 帧经 SDK emitEvent 推宿主 IMcpCallback.onEvent；回调未挂时 tryEmitEvent 静默丢弃
        // （通知 best-effort，任务最终是否被处理由宿主 catch-up 兜底 §3.12.4）。
        e.onEventEmitter = { payload ->
            try {
                tryEmitEvent(payload)
            } catch (_: Exception) {
                // 回调断连由宿主 DeathRecipient 感知，此处静默。
            }
        }
        engine = e
    }

    /** 接管全部 JSON-RPC 路由。Binder 线程同步执行（不 ANR）；引擎装配在 onCreate
     *  同步完成（原生无 Dart entrypoint 就绪竞态，R2 免除）。 */
    override fun handleJsonRpc(jsonRpcRequest: String): String {
        val e = engine
        if (e == null) {
            // onCreate 前不会触发（Android 生命周期保证）；防御性错误帧（回显请求 id，B3 承袭）
            return binderError(extractId(jsonRpcRequest), -32000, "MCP Binder 引擎未就绪")
        }
        return e.handleJsonRpc(jsonRpcRequest)
    }

    /** 宿主 registerCallback / 注销：事件通道已恒接（onCreate），此处仅留观测点。
     *  goodhub 主动解绑后 pushEvent 由 SDK 基类感知断连。 */
    override fun onHostCallback(cb: IMcpCallback?) {
        Log.i(TAG, "onHostCallback attached=${cb != null}")
    }

    /** 宿主对反向请求的应答回程（server→client 反向请求闭环，§5）：
     *  SDK 基类已按 id 关联并唤醒 Kotlin 侧在途 future 的 goodhub 侧；goodshare 引擎
     *  在途 completer 经 [McpEngine.answerReverse] 按 id 唤醒。 */
    override fun onHostAnswerReverse(jsonRpcResponse: String) {
        Log.i(TAG, "onHostAnswerReverse frame=${jsonRpcResponse.take(400)}")
        engine?.answerReverse(jsonRpcResponse)
    }

    override fun onDestroy() {
        super.onDestroy()
        // 进程级单例引擎不随 service 销毁 dispose：McpEngineHost 返回 AppGraph 单例，
        // dispose 杀掉的 asyncExecutor/订阅无法重建（Android 可因内存压力随时销毁
        // service 而进程存活）。重连后 handleJsonRpc 复用旧实例即 RejectedExecution。
        // 单例生命周期随进程；引擎真正退役在 AppGraph 进程级路径。
        Log.i(TAG, "onDestroy（单例引擎保留——executor/订阅随进程存活）")
    }

    companion object {
        private const val TAG = "McpBinderService"

        /** serverId：与 AndroidManifest meta-data com.zzh.goodhub.SERVER_ID 保持一致（冻结）。 */
        const val SERVER_ID = "goodshare"
        /** serverTitle：与 AndroidManifest meta-data com.zzh.goodhub.SERVER_TITLE 保持一致（冻结）。 */
        const val SERVER_TITLE = "拾贝"

        /** JSON-RPC error 帧（Binder call 需返回字符串；回显请求 id，B3 承袭）。 */
        private fun binderError(id: Any?, code: Int, message: String): String =
            McpJson.encode(
                linkedMapOf<String, Any?>(
                    "jsonrpc" to "2.0",
                    "id" to id,
                    "error" to linkedMapOf<String, Any?>("code" to code, "message" to message),
                )
            )

        /** 从请求 JSON 解析 id（number/string/null），供错误帧回显（B3）。 */
        private fun extractId(request: String): Any? =
            (McpJson.decodeTree(request) as? Map<*, *>)?.get("id")
    }
}
