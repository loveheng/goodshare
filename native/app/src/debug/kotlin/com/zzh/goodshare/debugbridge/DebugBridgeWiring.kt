package com.zzh.goodshare.debugbridge

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.WindowInsets
import androidx.navigation.NavController
import com.appdebugbridge.DebugBridge
import com.appdebugbridge.DebugRouteRegistry
import com.appdebugbridge.action.DebugActions
import com.appdebugbridge.actions.ActionDescriptor
import com.appdebugbridge.actions.ActionResult
import com.appdebugbridge.capabilities.CapabilityRegistry
import com.appdebugbridge.capabilities.configure
import com.appdebugbridge.compose.ComposeSemanticsCollector
import com.appdebugbridge.orchestration.RunLifecycleListener
import com.appdebugbridge.orchestration.RunRecord
import com.appdebugbridge.orchestration.RunStatus
import com.zzh.goodshare.Routes
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * T4.3b3 同介质采集端点（debug 变体专用；release 变体同名空实现编译期剔除）。
 *
 * 接入 app-debug-bridge 原生库（协议契约与 Flutter 版一致：端点/JSON/Bearer/501），
 * debug-bridge.sh discover 经 logcat 按包名发现端口与凭据，复用既有桥脚本全链
 * （screenshot/navigate/tap_bounds…）。
 *
 * 截图介质对位基线（lessons【迁移-基线介质-screencap】）：基线帧 = Flutter
 * RepaintBoundary 内容面（Flutter 非边到边 window，状态栏以下全窗，PLQ110 实然
 * 1272x2716）。原生版 edge-to-edge 全窗含状态栏下延伸区 → [PixelCopy] 拷 app
 * 自身 surface（不含系统栏/手势条 UI 叠层——它们是独立系统层，与 adb screencap
 * 系统合成不同介质）后裁除顶部状态栏 inset 即与基线同介质。
 * 不走 View.draw 软件位图：Compose 管线 hardware bitmap 无法回放软件 Canvas
 * （真机实证 IllegalArgumentException，2026-11-22）。
 */
object DebugBridgeWiring {

    private const val TAG = "debug-bridge"
    private var started: DebugBridge? = null
    private var navRef: NavController? = null

    /** 运行态版本号：路由跳转即递增（stateRevisionProvider 落定校验与 AI 缓存失效判据）。 */
    private val stateRevision = AtomicLong(0)

    /** 幂等装配：Activity 重建仅刷新 nav 引用；桥进程级单例（库 running guard 兜底）。 */
    fun install(activity: Activity, nav: NavController) {
        navRef = nav
        if (started != null) return
        // back 拦截：库的 back 走 findActivity(rootView.context)（真机实证取不到 Activity），
        // 宿主侧直接委派 NavController 弹栈（须主线程，latch 同步等待）。
        val backHandler: (Map<String, Any?>) -> Map<String, Any?> = {
            val nav = navRef
            val latch = CountDownLatch(1)
            var popped = false
            val t0 = System.currentTimeMillis()
            Handler(Looper.getMainLooper()).post {
                try {
                    popped = nav?.popBackStack() ?: false
                } finally {
                    latch.countDown()
                    Log.i(TAG, "backExec popped=$popped wait=${System.currentTimeMillis() - t0}ms")
                }
            }
            latch.await(3, TimeUnit.SECONDS)
            stateRevision.incrementAndGet()
            Log.i(TAG, "backReq done popped=$popped wall=${System.currentTimeMillis() - t0}ms")
            mapOf("ok" to true, "action" to "back", "popped" to popped)
        }
        val actions = DebugActions(
            rootProvider = { activity.window?.decorView?.rootView },
            // 动作面与观测面喂同一棵 Compose 投影树（漏传 = tap_node/long_press 等锚点动作 node_not_found）
            nodeProvider = { ComposeSemanticsCollector.collect(activity.window?.decorView?.rootView) },
            actionDriver = com.appdebugbridge.ui.ActionDriver.COMPOSE_SEMANTICS,
            routeRegistry = DebugRouteRegistry(
                mapOf(
                    Routes.HOME to { navRef?.navigate(Routes.HOME) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.SETTINGS to { navRef?.navigate(Routes.SETTINGS) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.MCP to { navRef?.navigate(Routes.MCP) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.SEARCH to { navRef?.navigate(Routes.SEARCH) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                ),
            ),
        )
        // 能力图动作描述符：freeze 期校验 step 引用的 actionId 必须已注册（缺注册启动即崩）。
        val capabilityRegistry = CapabilityRegistry().apply {
            actionRegistry.register(
                ActionDescriptor("navigate", "路由白名单跳转") { args, _ ->
                    val result = actions.execute("navigate", args)
                    ActionResult(ok = result != null)
                },
            )
        }.configure {
            domain("goodshare", "拾贝", Routes.HOME) {
                node(Routes.HOME, "收件箱") {
                    edge("to_settings", Routes.SETTINGS) { step("navigate", mapOf("page" to Routes.SETTINGS), requireConsumed = true) }
                    edge("to_search", Routes.SEARCH) { step("navigate", mapOf("page" to Routes.SEARCH), requireConsumed = true) }
                    edge("to_mcp", Routes.MCP) { step("navigate", mapOf("page" to Routes.MCP), requireConsumed = true) }
                }
                node(Routes.SETTINGS, "设置") {
                    edge("settings_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                }
                node(Routes.SEARCH, "搜索") {
                    edge("search_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                }
                node(Routes.MCP, "MCP") {
                    edge("mcp_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                }
            }
        }.freeze()
        val bridge = DebugBridge(
            screenshotProvider = { NativeContentFrame.capture(activity) ?: throw IllegalStateException("capture failed（logcat [DEGRADE] 有因）") },
            debugNodeProvider = { ComposeSemanticsCollector.collect(activity.window?.decorView?.rootView) },
            nodeSource = "compose",
            actionHandler = { name, args -> if (name == "back") backHandler(args) else actions.execute(name, args) },
            currentNodeProvider = { navRef?.currentBackStackEntry?.destination?.route },
            stateRevisionProvider = { stateRevision.get() },
            idlingProvider = { true },
            runLifecycleListener = object : RunLifecycleListener {
                override fun onRunStart(record: RunRecord) {
                    Log.i("debug-bridge", "run start ${record.runId}")
                }

                override fun onRunEnd(record: RunRecord, status: RunStatus) {
                    Log.i("debug-bridge", "run end ${record.runId} status=$status")
                }
            },
            capabilityRegistry = capabilityRegistry,
        )
        try {
            bridge.start()
            started = bridge
        } catch (e: Exception) {
            Log.w("debug-bridge", "[DEGRADE] native debug bridge start failed: $e")
        }
    }
}

/**
 * 内容面帧采集：PixelCopy 拷 app window surface（桥线程发起，回调主线程，桥线程
 * latch 等待——无死锁）+ 顶部状态栏裁除。失败返回 null，provider 层转异常由端点
 * 500 语义暴露，禁静默。
 */
object NativeContentFrame {

    private const val TAG = "debug-bridge"

    fun capture(activity: Activity): ByteArray? {
        val window = activity.window ?: return null.also { Log.w(TAG, "[DEGRADE] capture failed: window null") }
        val decor = window.decorView
        if (decor.width <= 0 || decor.height <= 0) {
            Log.w(TAG, "[DEGRADE] capture failed: decor size ${decor.width}x${decor.height}")
            return null
        }
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val latch = CountDownLatch(1)
        var copied = false
        try {
            PixelCopy.request(window, bitmap, { result ->
                copied = result == PixelCopy.SUCCESS
                if (!copied) Log.w(TAG, "[DEGRADE] pixelCopy result=$result")
                latch.countDown()
            }, Handler(Looper.getMainLooper()))
        } catch (t: Throwable) {
            Log.w(TAG, "[DEGRADE] pixelCopy launch failed: ${t.javaClass.simpleName}: ${t.message}")
            return null
        }
        if (!latch.await(3, TimeUnit.SECONDS)) {
            Log.w(TAG, "[DEGRADE] capture timeout (3s)")
            return null
        }
        if (!copied) return null
        val statusBar = statusBarTop(decor)
        val frame = if (statusBar in 1 until bitmap.height) {
            Bitmap.createBitmap(bitmap, 0, statusBar, bitmap.width, bitmap.height - statusBar)
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        frame.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    /**
     * 裁剪量 = 基线 Flutter window frame top（非边到边 window 顶，PLQ110 实然 84px）。
     * 查找序：①status_bar_height_frame 资源（WMS 布局同源）→ ②bars−cutout 差值
     * （挖孔机 status_bar_height 资源被 overlay 抬高 141px，含挖孔延伸区）→ ③bars。
     * PLQ110 三个系统来源实然值经 [insetProbe] 日志实证（2026-11-22）。
     */
    private fun statusBarTop(decor: android.view.View): Int {
        val res = decor.resources
        val insets = decor.rootWindowInsets
        val bars = insets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        val cut = insets?.getInsets(WindowInsets.Type.displayCutout())?.top ?: 0
        val legacy = @Suppress("DEPRECATION") insets?.systemWindowInsetTop ?: 0
        val frameRid = res.getIdentifier("status_bar_height_frame", "dimen", "android")
        val frame = if (frameRid > 0) res.getDimensionPixelSize(frameRid) else -1
        Log.i(TAG, "insetProbe bars=$bars cut=$cut legacy=$legacy frame=$frame")
        if (frame > 0) return frame
        val diff = bars - cut
        if (diff > 0 && cut > 0) return diff
        return bars
    }
}
