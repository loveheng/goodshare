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
import com.zzh.goodshare.Routes
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    private var started: DebugBridge? = null
    private var navRef: NavController? = null

    /** 幂等装配：Activity 重建仅刷新 nav 引用；桥进程级单例（库 running guard 兜底）。 */
    fun install(activity: Activity, nav: NavController) {
        navRef = nav
        if (started != null) return
        val bridge = DebugBridge(
            screenshotProvider = { NativeContentFrame.capture(activity) ?: throw IllegalStateException("capture failed（logcat [DEGRADE] 有因）") },
            actionHandler = DebugActions(
                rootProvider = { activity.window?.decorView?.rootView },
                routeRegistry = DebugRouteRegistry(
                    mapOf(
                        Routes.HOME to { navRef?.navigate(Routes.HOME) { launchSingleTop = true } },
                        Routes.SETTINGS to { navRef?.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                        Routes.MCP to { navRef?.navigate(Routes.MCP) { launchSingleTop = true } },
                        Routes.SEARCH to { navRef?.navigate(Routes.SEARCH) { launchSingleTop = true } },
                    ),
                ),
            )::execute,
            currentNodeProvider = { navRef?.currentBackStackEntry?.destination?.route },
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
