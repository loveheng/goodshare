package com.zzh.goodshare.wiring

import android.app.Activity
import android.util.Log
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * 保险箱安全域门禁（behavior/e4-nav-vault.md §4 逐字；lib/service/secure_window.dart
 * 设计口径落装——Flutter 侧类存在零调用方，本件 = 修实现对齐）。
 *
 * 判定口径（ui-design §3 冻结语义）：**vault 视面可见（布尔）|| vault 条目详情层数（计数）**，
 * 任一为真即开启，全部归零才关闭；重复下发去重（状态未翻转不跨层调用）；
 * **禁绑 tab 索引**（5-tab 时代遗产判据，现 vault 是「全部」tab 子态）。
 * 原生详情层数判据 = `item.isVault` 进出计数（无 vaultContext 路由参数，语义等价且
 * 覆盖「普通视图进入保险箱条目详情」面——清单 §12 裁决 5）。
 *
 * 三机制叠加（§7-7 非互替）：
 * ① FLAG_SECURE = 防截屏/录屏（含 Sheet/Dialog 独立窗口——PrivacyBlurOverlay 只护主窗口）；
 * ② setRecentsScreenshotEnabled(false) = Recents 缩略图换品牌 splash
 *   （鹦鹉螺全遮非模糊——模糊仍有轮廓泄露；品牌全遮 =「保险箱关上了」仪式感）；
 * ③ [copyText] = 保险箱语境复制打 EXTRA_IS_SENSITIVE（API 33+，防输入法/剪贴板历史嗅探；
 *   低版本 no-op 照录）。自洽说明照录：本 App 剪贴板收集链路读不到该标记文本 = 正确
 *   （保险箱内容本就不该进明文库，隐私承诺补完非缺陷）。
 */
object VaultSecureGate {

    private var activityRef: WeakReference<Activity>? = null

    /** vault 视面维度（HomeShell vaultOnly 翻转回调）。 */
    @Volatile
    private var viewVisible = false

    /** vault 条目详情叠加层数（理论上 0 或 1，计数防重入）。 */
    private var detailDepth = 0

    /** 最近一次实际下发的状态，避免重复窗口调用。 */
    private var applied = false

    private val _securedFlow = MutableStateFlow(false)

    /** 安全域态响应式面（Compose 遮罩层 collect；apply 内更新=与窗口下发同帧真值）。 */
    val secured: StateFlow<Boolean> = _securedFlow.asStateFlow()

    /** 当前是否处于安全域（剪贴板等语境判定消费）。 */
    val isSecured: Boolean
        get() = viewVisible || detailDepth > 0

    /** 组合根/Activity onCreate 一次。 */
    fun attach(activity: Activity) {
        activityRef = WeakReference(activity)
        applied = false
        if (isSecured) apply()
    }

    /** 保险箱视面可见翻转（HomeShell vaultOnly）。 */
    fun setVaultViewVisible(visible: Boolean) {
        viewVisible = visible
        apply()
    }

    /** 进入一处 vault 条目详情（isVault=true）。层数 +1。 */
    fun enterVaultDetail() {
        detailDepth++
        apply()
    }

    /** 离开一处 vault 条目详情。层数 -1，归零不影响视面维度。 */
    fun exitVaultDetail() {
        if (detailDepth > 0) detailDepth--
        apply()
    }

    private fun apply() {
        val act = activityRef?.get() ?: return
        act.runOnUiThread {
            val want = isSecured
            _securedFlow.value = want
            if (want != applied) {
                applied = want
                // setFlags/addFlags 走 mForcedWindowFlags 强制位——手动改 attributes 会被
                // WMS relayout 重算回滚（真机实证：or=81812100 → after=81810100），禁走改参路。
                val before = java.lang.Integer.toHexString(act.window.attributes.flags)
                if (want) {
                    act.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    act.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                val after = java.lang.Integer.toHexString(act.window.attributes.flags)
                // Recents 兜底屏 = 品牌 splash（鹦鹉螺全遮）；普通语境恢复真截图。
                if (Build.VERSION.SDK_INT >= 31) {
                    act.setRecentsScreenshotEnabled(!want)
                }
                Log.i(
                    "VaultSecureGate",
                    "applied secure=$want (view=$viewVisible depth=$detailDepth before=$before after=$after)",
                )
            }
        }
    }

    /**
     * 统一剪贴板出口（LocalClipboardManager 收敛点）：保险箱语境（[isSecured]）
     * 打 `EXTRA_IS_SENSITIVE`（Android 13+/API 33+，低版本 no-op 照录）。
     */
    fun copyText(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText("goodshare", text)
        if (isSecured && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
    }
}
