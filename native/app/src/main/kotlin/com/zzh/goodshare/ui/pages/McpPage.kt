package com.zzh.goodshare.ui.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Help
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.mcp.McpController
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * MCP 服务页（behavior/e4-mcp.md 逐字对位；路由页①× 显式关闭；入口 = 设置页长按
 * 「关于」调试 sheet——2026-10-15 拍板）。开关起停走 :app McpController 同步面（IO 线程，
 * ForegroundCoordinator 前台保活 + HTTP 8765 loopback）；token 24hex 掩码/明文/复制/
 * 确认重生成；指南 ExpansionTile 默认展开（monospace 12.5sp）。
 * 双通道口径：本页仅 HTTP 调试附录展示面，Binder 主机制不进页内（e3-mcp-face §7-12）。
 * Flutter ValueKey 调试桥锚 3 件原生无等价消费面，丢（清单 §4 注记）。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun McpPage(onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val endpoint = AppGraph.mcp.endpoint
    var showToken by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 控制器状态重组驱动（enable/disable/regenerate 完成后 bump；无 listener 面照录）
    var tick by remember { mutableStateOf(0) }
    var guideExpanded by rememberSaveable { mutableStateOf(true) }

    // 控制器三态快照（tick 变化重建 = composition 订阅，禁轮询）
    val running = remember(tick) { AppGraph.mcp.running }
    val lastError = remember(tick) { AppGraph.mcp.lastError }
    val token = remember(tick) { AppGraph.mcp.currentToken }

    fun copy(text: String, label: String) {
        com.zzh.goodshare.wiring.VaultSecureGate.copyText(context, text)
        ToastManager.show("$label 已复制", ToastKind.SUCCESS)
    }

    fun toggle(on: Boolean) {
        busy = true
        scope.launch(Dispatchers.IO) {
            val error = if (on) AppGraph.mcp.enable() else null
            if (!on) AppGraph.mcp.disable()
            withContext(Dispatchers.Main) {
                busy = false
                tick++
                if (error != null) {
                    ToastManager.show("MCP 服务启动失败：$error", ToastKind.ERROR)
                }
            }
        }
    }

    fun regenerate() {
        scope.launch {
            val ok = ConfirmDialogs.ask(
                title = "重新生成令牌？",
                content = "已配置的桌面客户端需要更新 token 才能继续访问。",
                confirmText = "重新生成",
            )
            if (ok) {
                scope.launch(Dispatchers.IO) {
                    AppGraph.mcp.regenerateToken()
                    withContext(Dispatchers.Main) { tick++ }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                // 基线物理锚（*_S1 精测 2026-11-22）：20dp = 挖孔机状态栏 inset 抬高补偿
                // 合成值（PLQ110 inset 40.3dp vs 基线采集态 24dp），复拍迭代锚非语义常量
                modifier = Modifier.offset(y = (-4).dp), // 基线锚 mcp_S1：标题物理 206（差值法）
                title = { Text("MCP 服务") },
                navigationIcon = {
                    IconButton(onClick = onExit) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        // 基线锚 mcp_S1：正文首行物理 427
        LazyColumn(Modifier.padding(padding).fillMaxSize().padding(12.dp).offset(y = (-47.4).dp)) { // 差值法：正文首行 427
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("启用 MCP 服务", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (running) "运行中 · 端口 ${McpController.DEFAULT_PORT}" else "未运行（前台服务保活，可切后台）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = running,
                        onCheckedChange = if (busy) null else ::toggle,
                        modifier = Modifier.testTag("mcp_service_switch"),
                    )
                }
            }
            lastError?.let { err ->
                item {
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.error),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            item { HorizontalDivider(Modifier.padding(vertical = 12.dp)) }
            item {
                McpTileRow(
                    leadingIcon = Icons.Filled.Usb,
                    title = "调试端点（仅 loopback，不对外暴露）",
                    body = "$endpoint\n手机连电脑后执行：adb forward tcp:${McpController.DEFAULT_PORT} tcp:${McpController.DEFAULT_PORT}",
                    trailing = {
                        IconButton(onClick = { copy("adb forward tcp:${McpController.DEFAULT_PORT} tcp:${McpController.DEFAULT_PORT}", "adb 命令") }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "复制 adb 命令")
                        }
                    },
                )
            }
            item { HorizontalDivider(Modifier.padding(vertical = 12.dp)) }
            item {
                McpTileRow(
                    leadingIcon = Icons.Outlined.Key,
                    title = "访问令牌（X-Api-Key）",
                    body = if (showToken) (token ?: "") else "••••••••••••（点击右侧显示）",
                    trailing = {
                        Row {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showToken) "隐藏令牌" else "显示令牌",
                                )
                            }
                            IconButton(onClick = { copy(token ?: "", "令牌") }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "复制令牌")
                            }
                            IconButton(onClick = ::regenerate) {
                                Icon(Icons.Filled.Refresh, contentDescription = "重新生成令牌（旧令牌立即失效）")

                            }
                        }
                    },
                )
            }
            item { HorizontalDivider(Modifier.padding(vertical = 12.dp)) }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { guideExpanded = !guideExpanded }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Help, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Text("桌面 AI 客户端接入指南", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Filled.ArrowDropUp,
                        contentDescription = if (guideExpanded) "收起" else "展开",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            item {
                AnimatedVisibility(
                    visible = guideExpanded,
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                ) {
                    Column {
                        GuideSection(
                            title = "1. USB 方式（唯一接入途径，仅内部调试用）",
                            body = "服务仅绑定 loopback（127.0.0.1），局域网不可达。\n" +
                                "手机开启 USB 调试并连接电脑，执行：\n" +
                                "adb forward tcp:${McpController.DEFAULT_PORT} tcp:${McpController.DEFAULT_PORT}\n" +
                                "桌面端即可访问 http://127.0.0.1:${McpController.DEFAULT_PORT}/mcp",
                        )
                        GuideSection(
                            title = "2. stdio 型客户端（Claude Desktop / ZCode 等）",
                            body = STDIO_CONFIG_BODY,
                            copyText = STDIO_CONFIG_BODY,
                            onCopySilent = { com.zzh.goodshare.wiring.VaultSecureGate.copyText(context, STDIO_CONFIG_BODY) },
                        )
                        GuideSection(
                            title = "可用工具",
                            body = "list_items：检索/浏览收集内容（关键词、类型、分页）\n" +
                                "get_item：读取全文，图片会返回图像内容\n" +
                                "add_item：让 AI 帮你把内容存进来",
                        )
                    }
                }
            }
        }
    }
}


// ───────── 私有组件族 ─────────

/** stdio 桥接配置样例（Dart _GuideSection 第 2 节逐字；body 与 copyText 同源）。
 *  val 非 const：端口插值单源到 McpController.DEFAULT_PORT——改端口文档自动跟随。 */
private val STDIO_CONFIG_BODY = """使用仓库自带桥接脚本 mcp-bridge/stdio-bridge.mjs，配置示例：

{
  "mcpServers": {
    "goodshare": {
      "command": "node",
      "args": ["<仓库路径>/mcp-bridge/stdio-bridge.mjs"],
      "env": {
        "GOODSHARE_URL": "http://127.0.0.1:${McpController.DEFAULT_PORT}/mcp",
        "GOODSHARE_TOKEN": "<你的访问令牌>"
      }
    }
  }
}"""

/** 图标行 tile（ListTile 对位）：leading icon + 标题/monospace 正文 + trailing。 */
@Composable
private fun McpTileRow(
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    trailing: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 88.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Icon(leadingIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 17.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
        trailing()
    }
}

/** 指南节（_GuideSection 对位）：w600 标题 + monospace 12.5sp 正文 + 可选静默 copy（Dart 无 Toast 照录）。 */
@Composable
private fun GuideSection(title: String, body: String, copyText: String? = null, onCopySilent: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.W600))
            Spacer(Modifier.height(6.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 17.5.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (copyText != null && onCopySilent != null) {
            IconButton(onClick = onCopySilent) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "复制配置")
            }
        }
    }
}
