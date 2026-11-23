package com.zzh.goodshare

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.share.ShareIntentAdapter
import com.zzh.goodshare.wiring.AppLifecycleHub
import com.zzh.goodshare.ui.components.ConfirmDialogHost
import com.zzh.goodshare.ui.components.PrivacyBlurOverlay
import com.zzh.goodshare.ui.components.ToastHost
import com.zzh.goodshare.ui.theme.GoodshareTheme

/// E0 骨架壳（native-rewrite）：仅证明 AGP+Compose 工具链贯通，无业务。
/// edge-to-edge 自首版启用（shiguang Day-2 教训：主题/inset 双扣是 UI 对账长期返工区，
/// 首版即按全屏基线立桩，E4 页面对账不再背历史包袱）。
/// T4.2：导航骨架（NavHost 三落法承载）+ 生命周期 hub 挂接 + 内存压力上行。
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppLifecycleHub.attach(this)
        com.zzh.goodshare.wiring.VaultSecureGate.attach(this) // T4.15 安全域门禁窗口挂点
        dispatchShare(intent) // 冷启分享拉起（getInitialMedia 对位）
        setContent {
            GoodshareTheme {
                PrivacyBlurOverlay(Modifier.fillMaxSize()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val nav = rememberNavController()
                        com.zzh.goodshare.debugbridge.DebugBridgeWiring.install(this, nav)
                        GoodshareNavHost(nav)
                    }
                    ToastHost()
                    ConfirmDialogHost()
                }
            }
        }
    }

    /** 存活期新分享（getMediaStream 对位；onNewIntent 单件/多件同归一）。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        dispatchShare(intent)
    }

    /** 分享意图 → 归一载荷 → 组合根串行摄入（零载荷直接丢弃）。 */
    private fun dispatchShare(intent: Intent?) {
        val medias = ShareIntentAdapter.extract(intent)
        if (medias.isNotEmpty()) AppGraph.submitShare(medias)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // didHaveMemoryPressure 对位：RUNNING_LOW 起即广播（AI 队列优雅中断；
        // 平台面阈值口径，非冻结契约）
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            AppLifecycleHub.emitMemoryPressure()
        }
    }
}
