package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MicExternalOn
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.Routes
import com.zzh.goodshare.core.ai.ASR_MODELS
import com.zzh.goodshare.core.ai.K_TARGET_LANGUAGES
import com.zzh.goodshare.core.ai.SubtitleMode
import com.zzh.goodshare.core.ai.asrModelById
import com.zzh.goodshare.core.ai.languageLabel
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.mcp.McpController
import com.zzh.goodshare.ui.components.PoeticText
import com.zzh.goodshare.ui.components.SloganKeys
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.components.sloganFor
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.PrefsPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// ───────── 快照（listeners → Compose 状态；禁轮询） ─────────

/** 设置页整页快照：caps/models/gate 三源合一体，listener 触发整体重建（ChangeNotifier 对位）。 */
private data class SettingsSnapshot(
    val detected: Boolean,
    val ocrEnabled: Boolean,
    val ocrAvailable: Boolean?,
    val urlFetchEnabled: Boolean,
    val asrEnabled: Boolean,
    val onDeviceAsyncEnabled: Boolean,
    val translationEnabled: Boolean,
    val translationAvailable: Boolean?,
    val translationReason: String,
    val targetLang: String,
    val subtitleMode: SubtitleMode,
    val bgEnabled: Boolean,
    val memoryPressure: Boolean,
    val asrCards: List<AsrCardState>,
)

/** 三档模型卡快照（单选选中态 + 下载状态机）。 */
private data class AsrCardState(
    val id: String,
    val name: String,
    val desc: String,
    val sizeBytes: Long,
    val selected: Boolean,
    val downloading: Boolean,
    val ready: Boolean,
    val progress: Double,
    val error: String?,
    val phaseError: Boolean,
)

private fun buildSnapshot(): SettingsSnapshot {
    val caps = AppGraph.caps
    val models = AppGraph.models
    val gate = AppGraph.gate
    return SettingsSnapshot(
        detected = caps.detected,
        ocrEnabled = caps.ocrEnabled,
        ocrAvailable = caps.ocrAvailable,
        urlFetchEnabled = caps.urlFetchEnabled,
        asrEnabled = caps.asrEnabled,
        onDeviceAsyncEnabled = caps.onDeviceAsyncEnabled,
        translationEnabled = caps.translationEnabled,
        translationAvailable = caps.translationAvailable,
        translationReason = caps.translationUnavailableReason() ?: "",
        targetLang = caps.targetLang,
        subtitleMode = caps.subtitleMode,
        bgEnabled = gate.backgroundProcessingEnabled,
        memoryPressure = gate.isMemoryPressure,
        asrCards = ASR_MODELS.map { m ->
            val st = models.stateOf(m)
            AsrCardState(
                id = m.id,
                name = m.name,
                desc = m.desc,
                sizeBytes = m.totalBytes,
                selected = models.selected == m.id,
                downloading = st.isDownloading,
                ready = st.isReady,
                progress = st.progress,
                error = st.error,
                phaseError = st.error != null,
            )
        },
    )
}

/**
 * 设置页（behavior/e4-settings.md 逐字对位；HomeShell 第 3 tab，非路由页）。
 * 9 节 LazyColumn 全纵滚；caps/models/gate 三 listener 整页快照刷新；翻译每次进入实时查。
 * AI 模式 5 开关——OCR 置灰分支 = 死分支保留（:core bundled 恒可用）；ASR 开关与切档
 * 重入队存量未转写音频（requeueUnprocessedAudio 幂等）；MCP 调试服务 = 长按「关于」
 * 节头唤 sheet（2026-10-15 拍板；McpPage T4.7 锚）；S3 备份 = 装配锚（(候) T4.6b 补挂）；
 * 附件迁移/最近删除/模板库 = T4.13/T4.15/T4.10 域锚 Toast。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun SettingsPage(onNavigate: (String) -> Unit) {
    var snap by remember { mutableStateOf(buildSnapshot()) }
    var machineMode by remember { mutableStateOf(false) }
    var collectMode by remember { mutableStateOf("scatter") }
    var debugSheet by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 进页实时查（翻译可用性动态）+ KV 异步读（Dart initState 对位）
    LaunchedEffect(Unit) {
        AppGraph.caps.checkTranslationAvailable()
        machineMode = PrefsPort.getBoolean("machine_mode_enabled") ?: false
        collectMode = PrefsPort.getString("collect_mode") ?: "scatter"
    }

    // 三 listener → 快照重建（ChangeNotifier 对位；unload 退订托管）
    DisposableEffect(Unit) {
        val l: () -> Unit = { snap = buildSnapshot() }
        AppGraph.caps.listeners.add(l)
        AppGraph.models.listeners.add(l)
        AppGraph.gate.listeners.add(l)
        AppGraph.caps.ensureDetected() // 首次检测后持久化；幂等
        onDispose {
            AppGraph.caps.listeners.remove(l)
            AppGraph.models.listeners.remove(l)
            AppGraph.gate.listeners.remove(l)

        }
    }

    fun toggleAsr(v: Boolean) {
        AppGraph.caps.setAsrEnabled(v)
        if (!v) return
        scope.launch(Dispatchers.IO) {
            if (AppGraph.models.isDownloaded(AppGraph.models.selectedModel)) {
                AppGraph.handler.requeueUnprocessedAudio()
            }
        }
    }

    fun selectModel(id: String) {
        scope.launch(Dispatchers.IO) {
            AppGraph.models.selectModel(id)
            if (AppGraph.models.isDownloaded(AppGraph.models.selectedModel)) {
                AppGraph.handler.requeueUnprocessedAudio()
            }
        }
    }

    Scaffold { padding ->
        // 基线物理锚（settings_S1 精测 2026-11-23，帧顶=0 口径）：大标题主体 y≈120、AI 模式节头 212
        // ——基线=大标题直排页（非 AppBar），titleLarge 字号与清单 §21 一致、形态按基线落
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                "设置",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 32.dp, start = 16.dp, end = 16.dp),
            )
            LazyColumn(Modifier.fillMaxSize()) {
            // ── AI 模式（5 开关）──
            item { SectionHeader("AI 模式", topDp = 0.dp) }
            item {
                SwitchTile(
                    icon = Icons.Outlined.DocumentScanner,
                    title = "图片 OCR",
                    subtitle = ocrSubtitle(snap),
                    value = snap.ocrEnabled && (snap.ocrAvailable ?: true),
                    enabled = snap.ocrAvailable != false,
                    onChecked = { AppGraph.caps.setOcrEnabled(it) },
                )
            }
            item {
                SwitchTile(
                    icon = Icons.Outlined.Download,
                    title = "链接离线抓取正文",
                    subtitle = "添加链接后自动抓取网页内容存为文本",
                    value = snap.urlFetchEnabled,
                    onChecked = { AppGraph.caps.setUrlFetchEnabled(it) },
                )
            }
            item {
                SwitchTile(
                    icon = Icons.Filled.MicExternalOn,
                    title = "录音/音频 端侧转写",
                    subtitle = asrSubtitle(snap),
                    value = snap.asrEnabled,
                    onChecked = ::toggleAsr,
                )
            }
            item {
                SwitchTile(
                    icon = Icons.Outlined.CloudDone,
                    title = "退后台继续 AI 处理",
                    subtitle = bgProcessSubtitle(snap),
                    value = snap.bgEnabled,
                    onChecked = { AppGraph.gate.setBackgroundProcessingEnabled(it) },
                )
            }
            item {
                SwitchTile(
                    icon = Icons.Filled.Memory,
                    title = "端侧异步模式（GoodHub）",
                    subtitle = "需 AI 宿主 App 在线。开启后即时摘要优先走宿主端侧算力：宿主忙碌时任务入池显示「后台分析中」，回 App 或 30 秒内自动取回结果；关闭则维持原云端链路",
                    value = snap.onDeviceAsyncEnabled,
                    onChecked = { AppGraph.caps.setOnDeviceAsyncEnabled(it) },
                )
            }
            // ── 高级 ──
            item { SectionHeader("高级") }
            item {
                SwitchTile(
                    icon = Icons.Outlined.Code,
                    title = "机器码（JSON 调试入口）",
                    subtitle = "默认关闭；开启后详情页 ⋯ 菜单出现「机器码」项，切换人类态 / 机器态",
                    value = machineMode,
                    onChecked = { v ->
                        PrefsPort.putBoolean("machine_mode_enabled", v)
                        machineMode = v
                    },
                )
            }
            // ── 翻译 ──
            item { SectionHeader("翻译") }
            item {
                SwitchTile(
                    icon = Icons.Filled.Translate,
                    title = "端侧翻译",
                    subtitle = translationSubtitle(snap),
                    value = snap.translationEnabled && (snap.translationAvailable ?: false),
                    enabled = snap.translationAvailable != false,
                    onChecked = { AppGraph.caps.setTranslationEnabled(it) },
                )
            }
            item {
                TargetLangTile(
                    target = snap.targetLang,
                    onPick = { lang ->
                        AppGraph.caps.setTargetLang(lang)
                        AppGraph.caps.checkTranslationAvailable()
                    },
                )
            }
            item {
                InfoTile(
                    icon = Icons.Outlined.Subtitles,
                    title = "字幕译文",
                    subtitle = "转写出的字幕是否带译文（翻译不可用时自动只出原文）",
                )
            }
            item {
                SegmentedRow(
                    options = listOf(
                        SubtitleMode.sourceOnly to "仅原文",
                        SubtitleMode.bilingual to "双语",
                        SubtitleMode.separate to "分文件",
                    ),
                    selected = snap.subtitleMode,
                    onSelected = { AppGraph.caps.setSubtitleMode(it) },
                )
            }
            if (snap.translationAvailable == false && AppGraph.caps.engine != null) {
                item {
                    NavTile(
                        icon = Icons.Outlined.Download,
                        title = "下载${languageLabel(snap.targetLang)}语言包",
                        subtitle = "ML Kit 语言包经 Google Play 下发，国内网络通常不可用；失败时字幕与译文保留原文，不影响其它功能",
                        trailing = {
                            TextButton(onClick = {
                                scope.launch(Dispatchers.IO) {
                                    val ok = AppGraph.caps.downloadLanguagePack()
                                    ToastManager.show(
                                        if (ok) "语言包已下载" else "下载失败（国内网络通常不可用）",
                                        if (ok) ToastKind.SUCCESS else ToastKind.ERROR,
                                    )
                                }
                            }) { Text("下载") }
                        },
                    )
                }
            }

            // ── 语音转写模型（三档卡片）──
            item { SectionHeader("语音转写模型") }
            items(snap.asrCards.size, key = { snap.asrCards[it].id }) { i ->
                AsrModelCard(snap.asrCards[i], onSelect = ::selectModel, scope = scope)
            }
            item {
                InfoTile(
                    icon = Icons.Filled.GraphicEq,
                    title = "VAD 已内置",
                    subtitle = "语音分段随 App 打包，字幕开箱即用（无需下载）",
                )
            }
            item {
                NavTile(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "离线 AI 双态重构（自动 / 强制 V1 / 尝试 V2）",
                    subtitle = "V2 生效，当前为基础模式",
                    enabled = false,
                    trailing = { Text("V2", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold)) },
                )
            }
            // ── 隐私与保险箱 ──
            item { SectionHeader("隐私与保险箱") }
            item {
                NavTile(
                    icon = Icons.Filled.CreditCard,
                    title = "身份证 / 银行卡默认打码",
                    subtitle = "V2 生效（AI 管线产出时打码）",
                    enabled = false,
                    trailing = { Text("V2", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold)) },
                )
            }
            // ── 数据 ──
            item { SectionHeader("数据") }
            item {
                NavTile(
                    icon = Icons.Outlined.MergeType,
                    title = "文本收集模式",
                    subtitle = if (collectMode == "merge") "合并（同源 5 分钟内追加为一条）" else "分散（默认，每次一条）",
                )
            }
            item {
                SegmentedRow(
                    options = listOf("scatter" to "分散", "merge" to "合并"),
                    selected = collectMode,
                    onSelected = { v ->
                        collectMode = v
                        PrefsPort.putString("collect_mode", v)
                    },
                )
            }
            item {
                NavTile(
                    icon = Icons.Outlined.FolderCopy,
                    title = "附件迁移",
                    subtitle = "把引用的分享原件转为本地持有，防源失效",
                    trailing = { Icon(Icons.Filled.ChevronRight, contentDescription = null) },
                    onClick = { onNavigate(com.zzh.goodshare.Routes.ATTACH_MIGRATION) },
                )
            }
            item {
                NavTile(
                    icon = Icons.Outlined.DeleteSweep,
                    title = "最近删除",
                    subtitle = "已删条目保留 30 天，可恢复或彻底删除",
                    trailing = { Icon(Icons.Filled.ChevronRight, contentDescription = null) },
                    onClick = { onNavigate(Routes.RECENT_DELETED) },
                )
            }
            item {
                NavTile(
                    icon = Icons.Outlined.Description,
                    title = "模板库",
                    subtitle = "内容生产模板预览（由 AI 管理，只读）",
                    trailing = { Icon(Icons.Filled.ChevronRight, contentDescription = null) },
                    onClick = { onNavigate(com.zzh.goodshare.Routes.TEMPLATE_PREVIEW) },
                )
            }
            // ── S3 备份（T5.3 落装：BackupService/s3_client/backup_manifest sync 域全量直译）──
            backupSection()
            // ── 关于（节头长按 = 调试手势 2026-10-15 拍板）──
            item {
                Box(
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onLongClick = { debugSheet = true },
                        onClick = {},
                    ),
                ) { SectionHeader("关于") }
            }
            item {
                PoeticText(
                    sloganFor(SloganKeys.ABOUT),
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
                    large = false,
                )
            }
            item {
                NavTile(
                    icon = Icons.Filled.SystemUpdateAlt,
                    title = "检查更新",
                    subtitle = "",
                    trailing = { Icon(Icons.Filled.ChevronRight, contentDescription = null) },
                    onClick = { onNavigate(Routes.UPDATE) },
                )
            }
        }
        }
    }
    if (debugSheet) {
        DebugSheet(onDismiss = { debugSheet = false }, onNavigate = onNavigate)
    }
}


// ───────── 副标题动态计算（Dart 私有函数逐字对位） ─────────

private fun ocrSubtitle(s: SettingsSnapshot): String = when {
    !s.detected -> "能力检测中…"
    s.ocrAvailable == false -> "本机 OCR 不可用"
    !s.ocrEnabled -> "已关闭"
    else -> "本机支持（内置离线识别库）"
}

private fun asrSubtitle(s: SettingsSnapshot): String {
    val card = s.asrCards.firstOrNull { it.selected } ?: return "需先下载模型"
    return when {
        card.downloading -> "下载中 ${(card.progress * 100).roundToInt()}%"
        card.ready -> "使用 ${card.name}（离线识别，无隐私上传）"
        card.phaseError -> "上次下载失败：${card.error}"
        else -> "需先下载模型（${humanSize(card.sizeBytes)}）"
    }
}

private fun translationSubtitle(s: SettingsSnapshot): String = when {
    s.translationAvailable == null -> "检测中…"
    s.translationAvailable == false ->
        if (s.translationReason.isNotEmpty()) s.translationReason else "无可用引擎，产物保留原文"
    !s.translationEnabled -> "已关闭"
    else -> "已就绪 · 目标 ${languageLabel(s.targetLang)}"
}

private fun bgProcessSubtitle(s: SettingsSnapshot): String = when {
    s.memoryPressure -> "内存紧张中，已暂停新任务（恢复后续跑）"
    !s.bgEnabled -> "关闭（退后台后队列暂停，回前台继续）"
    else -> "退后台由前台服务保活，OCR / 转写 / 抓取继续处理"
}

/** 字节体积人类可读（≥100MB 取整否则 1 位小数——Dart _humanSize 逐字）。 */
private fun humanSize(bytes: Long): String {
    val mb = bytes / 1024.0 / 1024.0
    return if (mb >= 100) "${mb.roundToInt()}MB" else "${String.format("%.1f", mb)}MB"
}

// ───────── 通用 tile 组件族（SwitchListTile/ListTile 对位） ─────────

/** 节头：labelLarge + primary 橘红，padding(16,16,16,4)。 */
@Composable
internal fun SectionHeader(title: String, topDp: Dp = 16.dp) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary),
        modifier = Modifier.padding(start = 16.dp, top = topDp, end = 16.dp, bottom = 4.dp),
    )
}

/** 开关行（SwitchListTile 对位）：icon 左 + 标题/副标题中 + Switch 右；disabled 整行置灰。 */
@Composable
private fun SwitchTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    value: Boolean,
    onChecked: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val alpha = if (enabled) 1f else 0.38f
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                )
            }
        }
        Switch(
            checked = value,
            onCheckedChange = if (enabled) onChecked else null,
            modifier = Modifier.testTag("settings_switch_$title"),
        )
    }
}

/** 信息行（无动作 ListTile）：icon + 标题/副标题 + 可选 trailing；enabled=false 置灰。 */
@Composable
private fun InfoTile(icon: ImageVector, title: String, subtitle: String) {
    TileRow(icon, title, subtitle, trailing = null, enabled = true, onClick = null)
}

/** 导航行/占位行：trailing 自定义（chevron/按钮/V2 标签）；onClick null = 纯信息。 */
@Composable
private fun NavTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    TileRow(icon, title, subtitle, trailing, enabled, onClick)
}

@Composable
private fun TileRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)?,
    enabled: Boolean,
    onClick: (() -> Unit)?,
) {
    val alpha = if (enabled) 1f else 0.38f
    val clickableModifier = if (onClick != null && enabled) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle.length > 24) 72.dp else 56.dp)
            .then(clickableModifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                )
            }
        }
        trailing?.invoke()
    }
}

/** 目标语言下拉（Dart DropdownButton 对位：文本 + 箭头 + 菜单）。 */
@Composable
private fun TargetLangTile(target: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    TileRow(
        Icons.Outlined.Language,
        "目标语言",
        "文本条目翻译与字幕译文的目标语种",
        trailing = {
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { expanded = true },
                ) {
                    Text(languageLabel(target), style = MaterialTheme.typography.bodyMedium)
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = "选择语言")
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    K_TARGET_LANGUAGES.forEach { code ->
                        DropdownMenuItem(
                            text = { Text(languageLabel(code)) },
                            onClick = {
                                expanded = false
                                onPick(code)
                            },
                        )
                    }
                }
            }
        },
        enabled = true,
        onClick = null,
    )
}

/** M3 SegmentedButton 三段/两段选择（收口 lg16 去胶囊 = theme 全局）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedRow(options: List<Pair<T, String>>, selected: T, onSelected: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .fillMaxWidth(),
    ) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onSelected(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) {
                Text(label)
            }
        }
    }
}

// ───────── 三档模型卡（_AsrModelTile 对位） ─────────

@Composable
private fun AsrModelCard(card: AsrCardState, onSelect: (String) -> Unit, scope: CoroutineScope) {
    val bg = if (card.selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .clickable { onSelect(card.id) }
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (card.selected) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (card.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(card.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(humanSize(card.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text(card.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            when {
                card.downloading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { card.progress.toFloat() },
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("${(card.progress * 100).roundToInt()}%")
                    IconButton(onClick = {
                        scope.launch(Dispatchers.IO) { AppGraph.models.cancelDownload(card.id) }
                    }) {
                        Icon(Icons.Filled.Cancel, contentDescription = "取消下载", modifier = Modifier.size(18.dp))
                    }
                }
                card.ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                    Text("已下载", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            asrModelById(card.id)?.let { AppGraph.models.clearCache(it) }
                        }
                    }) { Text("清除缓存") }
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    if (card.phaseError) {
                        Text(
                            "下载失败：${card.error}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            asrModelById(card.id)?.let { AppGraph.models.download(it) }
                        }
                    }) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (card.phaseError) "重试" else "下载")
                    }
                }
            }
        }
    }
}

// ───────── 调试 BottomSheet（长按「关于」唤出；McpPage = T4.7 锚） ─────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebugSheet(onDismiss: () -> Unit, onNavigate: (String) -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                "调试菜单",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismiss()
                        onNavigate(com.zzh.goodshare.Routes.MCP)
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Filled.DeveloperMode, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("MCP 调试服务", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (AppGraph.mcp.running) "运行中 · 端口 ${McpController.DEFAULT_PORT}" else "未运行（仅 loopback，内部调试用）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
