package com.zzh.goodshare

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier

/// E0 骨架壳（native-rewrite）：仅证明 AGP+Compose 工具链贯通，无业务。
/// edge-to-edge 自首版启用（shiguang Day-2 教训：主题/inset 双扣是 UI 对账长期返工区，
/// 首版即按全屏基线立桩，E4 页面对账不再背历史包袱）。
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Surface(modifier = Modifier.fillMaxSize()) {
                Text(text = "goodshare native skeleton (E0)")
            }
        }
    }
}
