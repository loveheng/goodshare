package com.zzh.goodshare.mcp

import android.content.Context
import android.content.SharedPreferences
import com.zzh.goodshare.core.mcp.McpEngine
import com.zzh.goodshare.core.mcp.ResourceSubscriptionHub
import java.security.SecureRandom

/** MCP 服务总控（lib/service/mcp_controller.dart 语义平移）：token 与开关持久化 +
 *  内嵌 HTTP server（loopback 调试通道）+ 前台服务保活（经统一协调器，与 AI 队列解绑 #2）。
 *
 *  - token：24 hex（SecureRandom）持久化 `mcp_token`；`mcp_enabled` 开关持久化；
 *  - 冷启动自动恢复 restoreIfNeeded：上次为开启状态则重新 enable（失败不阻断启动，R1）；
 *  - endpoint：`http://127.0.0.1:8765/mcp`（桌面端经 USB + adb reverse 接入，内部调试用）；
 *  - Binder 插件路径由 goodhub 随调随起、不依赖本前台服务——此处仅 HTTP 回退需保活；
 *  - 配置热更：instructionsProvider 由组合根注入（RemoteConfig 对位，E4 接线）。
 */
class McpController(private val context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("mcp_controller", Context.MODE_PRIVATE)
    private var token: String? = null
    private var lastError: String? = null

    private val engine: McpEngine by lazy { McpEngineHost.engine(context) }
    private val subscriptions: ResourceSubscriptionHub by lazy { engine.subscriptions }
    private var server: McpHttpServer? = null

    val running: Boolean get() = server != null
    val currentToken: String? get() = token
    val endpoint: String get() = "http://127.0.0.1:8765/mcp"

    fun load() {
        token = prefs.getString(PREF_TOKEN, null)
        if (token.isNullOrEmpty()) {
            token = generateToken()
            prefs.edit().putString(PREF_TOKEN, token).apply()
        }
    }

    fun regenerateToken() {
        token = generateToken()
        prefs.edit().putString(PREF_TOKEN, token).apply()
    }

    private fun generateToken(): String {
        val rnd = SecureRandom()
        return buildString { repeat(24) { append("0123456789abcdef"[rnd.nextInt(16)]) } }
    }

    /** 打开 MCP 服务：前台服务保活（经统一协调器，与 AI 队列共享单实例互不误杀）+ 启动内嵌 HTTP。 */
    fun enable(): String? {
        lastError = null
        try {
            ForegroundCoordinator.acquire(
                context,
                ForegroundKeys.MCP_TAG,
                FgSpec(
                    ForegroundKeys.MCP_FG_CHANNEL_ID,
                    "拾贝 · MCP 服务运行中",
                    "仅绑定 loopback（桌面端经 adb reverse 接入，见 app 内 MCP 页）",
                ),
            )
            if (server == null) {
                load()
                server = McpHttpServer(
                    engineProvider = { engine },
                    tokenProvider = { token },
                    subscriptions = subscriptions,
                    port = DEFAULT_PORT,
                )
            }
            server?.start()
            prefs.edit().putBoolean(PREF_ENABLED, true).apply()
        } catch (e: Exception) {
            lastError = e.message ?: e.toString()
            shutdown()
            return lastError
        }
        return null
    }

    fun disable() {
        shutdown()
        prefs.edit().putBoolean(PREF_ENABLED, false).apply()
    }

    /** 冷启动自动恢复：上次为开启状态则重新 enable（进程被杀/重装后无需手动开，R1）。 */
    fun restoreIfNeeded() {
        if (prefs.getBoolean(PREF_ENABLED, false) != true) return
        val error = enable()
        if (error != null) {
            println("[MCP] 冷启动自动恢复失败: $error")
        }
    }

    private fun shutdown() {
        try {
            server?.stop()
        } catch (_: Exception) {
        }
        try {
            ForegroundCoordinator.release(context, ForegroundKeys.MCP_TAG)
        } catch (_: Exception) {
            // 协调器内部已容错
        }
        server = null
    }

    companion object {
        private const val PREF_TOKEN = "mcp_token"
        private const val PREF_ENABLED = "mcp_enabled"
        const val DEFAULT_PORT = 8765
    }
}
