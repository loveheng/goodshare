package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.EmptyStateView
import com.zzh.goodshare.ui.theme.Insets

/** 机器态二级页（MachineViewPage 对位；P1-5 拍板：独立页，不再切换读态正文）。
 *  入口 = ⋯面板「机器态」，受设置「机器码」开关门控（默认关——普通人无入口；
 *  关闭时双态呈现能力保留 = 硬规则）。路由页口径①：无返回箭头，系统返回天然 pop。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MachineViewPage(itemId: String) {
    val machineJson = remember(itemId) {
        try {
            AppGraph.repo.byId(itemId, includeVault = true)?.machineJson
        } catch (e: Exception) {
            null
        }
    }
    val pretty = remember(machineJson) {
        machineJson?.trim()?.takeIf { it.isNotEmpty() }?.let {
            try {
                com.google.gson.JsonParser.parseString(it).let { e ->
                    com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(e)
                }
            } catch (e: Exception) {
                it // 历史脏数据原样呈现（禁静默吞内容）
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("机器态") },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
        )
        if (pretty == null) {
            EmptyStateView("该条目没有机器数据")
        } else {
            SelectionContainer {
                Text(
                    pretty,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(Insets.lg.dp),
                )
            }
        }
    }
}
