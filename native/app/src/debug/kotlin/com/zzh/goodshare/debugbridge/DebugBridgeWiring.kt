package com.zzh.goodshare.debugbridge

import android.app.Activity
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.WindowInsets
import android.view.WindowManager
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
import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.wiring.MediaPaths
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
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
    /** 当前 Activity 引用：install 幂等但 Activity 可重建，provider 必须动态取最新实例。 */
    private var activityRef: Activity? = null

    /** 运行态版本号：路由跳转即递增（stateRevisionProvider 落定校验与 AI 缓存失效判据）。 */
    private val stateRevision = AtomicLong(0)

    /** 幂等装配：Activity 重建仅刷新 nav 引用；桥进程级单例（库 running guard 兜底）。 */
    fun install(activity: Activity, nav: NavController) {
        navRef = nav
        activityRef = activity
        if (started != null) return
        // 0.5.4：back 走宿主 OnBackPressedDispatcher，Compose BackHandler / ModalBottomSheet
        // 优先消费，无 enabled callback 时 SDK 回退 ComponentActivity；无需宿主手写弹栈拦截。
        val actions = DebugActions(
            rootProvider = { activity.window?.decorView?.rootView },
            // 动作面与观测面喂同一棵 Compose 投影树（漏传 = tap_node/long_press 等锚点动作 node_not_found）
            nodeProvider = { ComposeSemanticsCollector.collect(activity.window?.decorView?.rootView) },
            actionDriver = com.appdebugbridge.ui.ActionDriver.COMPOSE_SEMANTICS,
            // 动态取当前 Activity：闭包捕获 install 时的 activity 会在重建后失效，
            // 导致 dispatcher.hasEnabledCallbacks()=false 且 findActivity 反查失败 → navigator_unavailable。
            backDispatcherProvider = { (activityRef as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher },
            routeRegistry = DebugRouteRegistry(
                mapOf(
                    Routes.HOME to { navRef?.navigate(Routes.HOME) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.SETTINGS to { navRef?.navigate(Routes.SETTINGS) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.MCP to { navRef?.navigate(Routes.MCP) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.SEARCH to { navRef?.navigate(Routes.SEARCH) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.UPDATE to { navRef?.navigate(Routes.UPDATE) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.TASK_QUEUE to { navRef?.navigate(Routes.TASK_QUEUE) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.RECENT_DELETED to { navRef?.navigate(Routes.RECENT_DELETED) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                    Routes.ATTACH_MIGRATION to { navRef?.navigate(Routes.ATTACH_MIGRATION) { launchSingleTop = true }; stateRevision.incrementAndGet() },
                ),
                // 0.5.4 带参路由：itemId 由 navigate args 原样透传（去掉 page），同名时带参优先。
                paramBuilders = mapOf(
                    Routes.MACHINE to { args ->
                        val itemId = args["itemId"]?.toString().orEmpty()
                        navRef?.navigate(Routes.machine(itemId)) { launchSingleTop = true }
                        stateRevision.incrementAndGet()
                    },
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
                    edge("to_task_queue", Routes.TASK_QUEUE) { step("navigate", mapOf("page" to Routes.TASK_QUEUE), requireConsumed = true) }
                }
                node(Routes.SETTINGS, "设置") {
                    edge("settings_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                    edge("settings_to_update", Routes.UPDATE) { step("navigate", mapOf("page" to Routes.UPDATE), requireConsumed = true) }
                    edge("settings_to_recent_deleted", Routes.RECENT_DELETED) { step("navigate", mapOf("page" to Routes.RECENT_DELETED), requireConsumed = true) }
                    edge("settings_to_attach_migration", Routes.ATTACH_MIGRATION) { step("navigate", mapOf("page" to Routes.ATTACH_MIGRATION), requireConsumed = true) }
                }
                node(Routes.UPDATE, "更新") {
                    edge("update_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                }
                node(Routes.TASK_QUEUE, "AI 任务队列") {
                    edge("task_queue_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                }
                node(Routes.RECENT_DELETED, "最近删除") {
                    edge("recent_deleted_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                }
                node(Routes.ATTACH_MIGRATION, "附件迁移") {
                    edge("attach_migration_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
                }
                node(Routes.MACHINE, "机器态") {
                    edge("machine_back_home", Routes.HOME) { step("navigate", mapOf("page" to Routes.HOME), requireConsumed = true) }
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
            // back 兜底：SDK dispatcher 无 enabled callback（普通路由页无 BackHandler）时
            // findActivity 反查真机常失败 → navigator_unavailable；宿主补 NavController 弹栈。
            // 有 callback 时 SDK 已消费（via=dispatcher），不重复弹栈。
            actionHandler = { name, args ->
                if (name == "e2e_seed_image") {
                    e2eSeedImage()
                } else if (name == "clipboard_inspect") {
                    clipboardInspect()
                } else if (name == "window_secure_inspect") {
                    windowSecureInspect()
                } else {
                    val result = actions.execute(name, args)
                    if (name == "back" && result["error"] == "navigator_unavailable") {
                        val latch = CountDownLatch(1)
                        var popped = false
                        Handler(Looper.getMainLooper()).post {
                            try { popped = navRef?.popBackStack() ?: false } finally { latch.countDown() }
                        }
                        latch.await(3, TimeUnit.SECONDS)
                        stateRevision.incrementAndGet()
                        Log.i(TAG, "backFallback popped=$popped")
                        mapOf("ok" to true, "action" to "back", "popped" to popped, "via" to "host_fallback")
                    } else result
                }
            },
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

    /** E2E 专用图片种子（debug 变体动作 `e2e_seed_image`；release 变体无此源集）：
     *  幂等生成 4x4 JPEG 落 documents/shares，再走生产 CollectCommand 建图片条目；
     *  绕开跨进程 file:// 权限与人类条目 AI 不可见/不可编辑门禁（后者会挡住 MCP 改题）。 */
    /** E2E 专用剪贴板探针（debug 变体动作 `clipboard_inspect`）：读当前主剪贴板
     *  description/mimeTypes/extras 标记，不返回正文（避免敏感文本落日志）；供 T4.15c 验证
     *  EXTRA_IS_SENSITIVE 与 API 33+ 打标链路。 */
    private fun clipboardInspect(): Map<String, Any?> = try {
        val ctx = activityRef
            ?: return mapOf("ok" to false, "action" to "clipboard_inspect", "error" to "no_activity")
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        val desc = clip?.description
        val extras = desc?.extras
        val mimes = if (desc != null) (0 until desc.mimeTypeCount).map { desc.getMimeType(it) } else emptyList()
        mapOf(
            "ok" to true,
            "action" to "clipboard_inspect",
            "hasClip" to (clip != null),
            "sensitive" to (extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) ?: false),
            "extraKeys" to (extras?.keySet()?.toList() ?: emptyList<String>()),
            "mimeTypes" to mimes,
            "textLength" to (clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.length ?: 0),
        )
    } catch (t: Throwable) {
        mapOf("ok" to false, "action" to "clipboard_inspect", "error" to (t.message ?: "inspect_failed"))
    }

    /** E2E 专用窗口安全探针（debug 变体动作 `window_secure_inspect`）：核对 FLAG_SECURE
     *  实际落到 Activity window 与 VaultSecureGate 态一致（T4.15b 验证辅助）。 */
    private fun windowSecureInspect(): Map<String, Any?> = try {
        val act = activityRef
        val flags = act?.window?.attributes?.flags ?: 0
        mapOf(
            "ok" to true,
            "action" to "window_secure_inspect",
            "flagsHex" to Integer.toHexString(flags),
            "flagSecure" to ((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0),
            "securedFlow" to com.zzh.goodshare.wiring.VaultSecureGate.secured.value,
            "isSecured" to com.zzh.goodshare.wiring.VaultSecureGate.isSecured,
        )
    } catch (t: Throwable) {
        mapOf("ok" to false, "action" to "window_secure_inspect", "error" to (t.message ?: "inspect_failed"))
    }

    private fun e2eSeedImage(): Map<String, Any?> {
        val title = "媒体面测试图片"
        return try {
            val existing = AppGraph.repo.list(query = title, limit = 20)
                .firstOrNull { it.humanTitle == title && !it.rawFilePath.isNullOrEmpty() }
            if (existing != null) {
                return mapOf(
                    "ok" to true, "action" to "e2e_seed_image", "created" to false,
                    "title" to title, "id" to existing.id,
                )
            }
            val file = File(MediaPaths.appShareDir(), "e2e_seed_image.jpg")
            if (!file.exists() || file.length() == 0L) {
                val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawColor(Color.rgb(120, 140, 160))
                FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 90, out) }
                bmp.recycle()
            }
            val res = AppGraph.handler.execute(
                CollectCommand(
                    itemType = InboxItem.TYPE_IMAGE,
                    sourceApp = "e2e seed",
                    author = InboxItem.AUTHOR_HUMAN,
                    humanTitle = title,
                    rawFilePath = file.absolutePath,
                    aspectRatio = 1.0,
                ),
                actor = CommandActor.ui,
            )
            mapOf(
                "ok" to true, "action" to "e2e_seed_image", "created" to true,
                "title" to title, "id" to (res.targetId ?: res.item?.id),
            )
        } catch (t: Throwable) {
            mapOf("ok" to false, "action" to "e2e_seed_image", "error" to (t.message ?: "seed_failed"))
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
