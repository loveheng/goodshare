package com.zzh.goodshare.mcp

import android.content.Context
import com.zzh.goodshare.core.mcp.McpEngine
import com.zzh.goodshare.core.mcp.ResourceSubscriptionHub
import com.zzh.goodshare.wiring.PrefsPort
import java.security.SecureRandom

/** MCP 服务总控（lib/service/mcp_controller.dart 语义平移）：token 与开关持久化 +
 *  内嵌 HTTP server（loopback 调试通道）+ 前台服务保活（经统一协调器，与 AI 队列解绑 #2）。
 *
 *  - token：24 hex（SecureRandom）持久化 flutter.mcp_token；flutter.mcp_enabled 开关持久化
 *    （经 PrefsPort=FlutterSharedPreferences 物理键位，C5 存量延续——T5.2 升级链实证修正：
 *    原独立 mcp_controller.xml 与 Flutter 键位断联，同包覆盖装 token/开关不延续）；
 *  - 冷启动自动恢复 restoreIfNeeded：上次为开启状态则重新 enable（失败不阻断启动，R1）；
 *  - endpoint：`http://127.0.0.1:8765/mcp`（桌面端经 USB + adb reverse 接入，内部调试用）；
 *  - Binder 插件路径由 goodhub 随调随起、不依赖本前台服务——此处仅 HTTP 回退需保活；
 *  - 配置热更：instructionsProvider 由组合根注入（RemoteConfig 对位，E4 接线）。
 */
class McpController(private val context: Context) {

    private var token: String? = null

    /** 启动失败原因（页内红字渲染；Dart 公开字段对位）。 */
    var lastError: String? = null
        private set

    private val engine: McpEngine by lazy { McpEngineHost.engine(context) }
    private val subscriptions: ResourceSubscriptionHub by lazy { engine.subscriptions }
    private var server: McpHttpServer? = null

    val running: Boolean get() = server != null
    val currentToken: String? get() = token
    val endpoint: String get() = "http://127.0.0.1:$DEFAULT_PORT/mcp"

    fun load() {
        token = PrefsPort.getString(PREF_TOKEN)
            ?: generateToken().also { PrefsPort.putString(PREF_TOKEN, it) }
    }

    fun regenerateToken() {
        generateToken().also {
            token = it
            PrefsPort.putString(PREF_TOKEN, it)
        }
    }

    private fun generateToken(): String {
        val rnd = SecureRandom()
        return buildString { repeat(24) { append("0123456789abcdef"[rnd.nextInt(16)]) } }
    }

    /** 打开 MCP 服务：前台服务保活（经统一协调器，与 AI 队列共享单实例互不误杀）+ 启动内嵌 HTTP。 */
    fun enable(): String? {
        lastError = null
        try {
            // bind 先行：失败即报错回退、前台服务未动（T4.7 实录——原序 acquire 先行时
            // bind 失败 → catch shutdown → stopService 抢在服务 startForeground 前 =
            // ForegroundServiceDidNotStartInTimeException 崩溃）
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
        } catch (e: Exception) {
            lastError = if (e is java.net.BindException) {
                // 占位实然两源：①双包并存——线上包 MCP 服务在跑；②adbd reverse 隧道占设备 8765（reverse 方向错误实录，桌面接入正解=forward）
                "端口 $DEFAULT_PORT 已被占用（另一 MCP 服务或 adb 隧道在跑）"
            } else {
                e.message ?: e.toString()
            }
            shutdown()
            return lastError
        }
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
        } catch (e: Exception) {
            // binder 冷启动场景（后台进程无 FGS start 权限）acquire 抛
            // ForegroundServiceStartNotAllowedException——不能炸穿 Application.onCreate，
            // 转既有 error 字符串路径（restoreIfNeeded 有容错分支）；真恢复留给用户下次前台打开。
            shutdown()
            return "前台服务启动失败（后台冷启动受限）: ${e.message}"
        }
        PrefsPort.putBoolean(PREF_ENABLED, true)
        return null
    }

    fun disable() {
        shutdown()
        PrefsPort.putBoolean(PREF_ENABLED, false)
    }

    /** 冷启动自动恢复：上次为开启状态则重新 enable（进程被杀/重装后无需手动开，R1）。 */
    fun restoreIfNeeded() {
        if (PrefsPort.getBoolean(PREF_ENABLED) != true) return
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
        // C5 物理键位：键名=lib/service/mcp_controller.dart _prefToken/_prefEnabled 原键名，
        // 经 PrefsPort 读写 FlutterSharedPreferences（flutter. 前缀由 PrefsPort 自动挂载，
        // 物理键=flutter.mcp_token/flutter.mcp_enabled，T5.2 升级链实证修正，禁自挂前缀）。
        private const val PREF_TOKEN = "mcp_token"
        private const val PREF_ENABLED = "mcp_enabled"
        const val DEFAULT_PORT = 8765
    }
}
