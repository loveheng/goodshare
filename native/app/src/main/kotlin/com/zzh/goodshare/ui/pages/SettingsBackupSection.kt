package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.sync.BackupService
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 设置页 S3 备份区块（T5.3c 落装，settings_page.dart _S3BackupSection 直译）：
 * 服务器配置（endpoint/bucket/region/AK/SK 掩码）+ 测试连接 + 手动备份/恢复（进度条/取消）
 * + 体积估算行 + 最近备份状态行。隐私边界明示：保险箱条目不备份（未加密）。
 *
 * 实然怪点照录：AK/SK 输入框首帧**留空不回填**（Flutter initState 只回填 endpoint/bucket/region），
 * 「保存配置」以屏幕当前值覆写存储——SK 不重填即保存会清空已存 SK（跨端同形，不修复）。
 */
fun LazyListScope.backupSection() {
    item { SectionHeader("S3 备份") }
    item { BackupSectionContent(AppGraph.backup) }
}

@Composable
private fun BackupSectionContent(service: BackupService) {
    val ui by service.ui.collectAsState()
    val busy = ui.busy
    val scope = rememberCoroutineScope()

    // 表单字段（实然怪点：AK/SK 首帧留空不回填，见区块注记）
    var endpoint by rememberSaveable { mutableStateOf(service.endpoint ?: "") }
    var bucket by rememberSaveable { mutableStateOf(service.bucket ?: "") }
    var region by rememberSaveable { mutableStateOf(service.region ?: "") }
    var accessKey by rememberSaveable { mutableStateOf("") }
    var secretKey by rememberSaveable { mutableStateOf("") }
    var obscure by rememberSaveable { mutableStateOf(true) }

    var estimate by remember { mutableStateOf<BackupService.BackupSizeEstimate?>(null) }
    var estimating by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<String?>(null) }
    var showRestoreConfirm by remember { mutableStateOf(false) }

    // 体积估算要 stat 全部待传附件，首帧后异步跑（addPostFrameCallback 对位），不拖慢进入设置页
    LaunchedEffect(Unit) { loadEstimate(service, { estimating = it }, { estimate = it }) }

    fun saveConfig() {
        val ep = endpoint.trim()
        val bk = bucket.trim()
        if (ep.isEmpty() || bk.isEmpty()) {
            ToastManager.show("请填写 endpoint 与 bucket", ToastKind.ERROR)
            return
        }
        try {
            service.saveConfig(
                endpoint = ep,
                bucket = bk,
                region = region.trim(),
                accessKey = accessKey.trim(),
                secretKey = secretKey,
            )
            ToastManager.show("已保存，可点「测试连接」验证", ToastKind.SUCCESS)
        } catch (e: Exception) {
            ToastManager.show("保存失败：$e", ToastKind.ERROR)
        }
    }

    // 测试连接测的是「屏幕上的当前值」而非旧存档：先保存再测，
    // 避免用户改了输入框没点保存 → 测的还是旧配置 → 「我明明填了 https」的困惑
    fun test() {
        val ep = endpoint.trim()
        val bk = bucket.trim()
        if (ep.isEmpty() || bk.isEmpty()) {
            ToastManager.show("请填写 endpoint 与 bucket", ToastKind.ERROR)
            return
        }
        try {
            service.saveConfig(
                endpoint = ep,
                bucket = bk,
                region = region.trim(),
                accessKey = accessKey.trim(),
                secretKey = secretKey,
            )
        } catch (e: Exception) {
            ToastManager.show("保存失败：$e", ToastKind.ERROR)
            return
        }
        ToastManager.show("正在测试连接…", ToastKind.INFO)
        scope.launch {
            try {
                ToastManager.show(service.testConnection(), ToastKind.SUCCESS)
            } catch (e: Exception) {
                ToastManager.show(e.toString(), ToastKind.ERROR)
            }
        }
    }

    fun backupNow() {
        scope.launch {
            try {
                val r = service.runBackup()
                ToastManager.show(r.message, if (r.ok) ToastKind.SUCCESS else ToastKind.ERROR)
                lastResult = r.message
            } catch (e: Exception) {
                ToastManager.show("备份启动失败：$e", ToastKind.ERROR)
            } finally {
                // 备份后附件集合可能变化（如新收进的视频），估算随之刷新
                loadEstimate(service, { estimating = it }, { estimate = it })
            }
        }
    }

    fun restore() {
        scope.launch {
            try {
                val r = service.runRestore()
                ToastManager.show(r.message, if (r.ok) ToastKind.SUCCESS else ToastKind.ERROR)
                lastResult = r.message
            } catch (e: Exception) {
                ToastManager.show("恢复启动失败：$e", ToastKind.ERROR)
            }
        }
    }

    Column(Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it },
            enabled = !busy,
            singleLine = true,
            label = { Text("S3 Endpoint") },
            placeholder = { Text("https://s3.example.com:9000") },
            supportingText = {
                Text(
                    "MinIO / NAS / R2 / B2 / OSS 等 S3 兼容服务（path-style）；" +
                        "R2 填 https://<账户ID>.r2.cloudflarestorage.com",
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = bucket,
                onValueChange = { bucket = it },
                enabled = !busy,
                singleLine = true,
                label = { Text("Bucket") },
                modifier = Modifier.weight(3f),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = region,
                onValueChange = { region = it },
                enabled = !busy,
                singleLine = true,
                label = { Text("Region") },
                placeholder = { Text("us-east-1") },
                supportingText = { Text("Cloudflare R2 填 auto") },
                modifier = Modifier.weight(2f),
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = accessKey,
            onValueChange = { accessKey = it },
            enabled = !busy,
            singleLine = true,
            label = { Text("Access Key") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = secretKey,
            onValueChange = { secretKey = it },
            enabled = !busy,
            singleLine = true,
            visualTransformation = if (obscure) PasswordVisualTransformation() else VisualTransformation.None,
            label = { Text("Secret Key") },
            trailingIcon = {
                IconButton(onClick = { obscure = !obscure }) {
                    Icon(
                        if (obscure) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (obscure) "显示" else "隐藏",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            FilledTonalButton(
                onClick = ::saveConfig,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            ) { Text("保存配置") }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = ::test,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.NetworkCheck, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("测试连接")
            }
        }

        if (service.hasConfig && !busy) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text("立即备份", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "数据库 + 附件增量上传；已收进的视频随备份上传（体积较大，首次备份较慢）；保险箱条目不备份（未加密）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = ::backupNow) { Text("备份") }
            }
            // 体积可见性（备份前）：把「本次要传多少、视频占多少」在点备份之前显性化——
            // 视频过准入门槛即进备份（video-subject.md §4），代价必须让用户先看见再决定。
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    estimateLabel(estimating, estimate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { scope.launch { loadEstimate(service, { estimating = it }, { estimate = it }) } }, enabled = !estimating) {
                    Icon(Icons.Filled.Refresh, contentDescription = "重新计算")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text("从备份恢复", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "用最近一次备份覆盖本机数据（保险箱不受影响）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(onClick = { showRestoreConfirm = true }) { Text("恢复") }
            }
        }

        if (busy) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth()) {
                if (ui.progress.total > 0) {
                    LinearProgressIndicator(
                        progress = { ui.progress.done.toFloat() / ui.progress.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    // total=0（未知总量）= 不定态动画（Dart value:null 对位）
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    progressLabel(ui.progress),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { service.cancel() }) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("取消（远端旧备份不受影响）")
                }
            }
        }

        if (!busy && lastResult != null) {
            Text(
                lastResult!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        val last = ui.last
        if (!busy && last != null) {
            Text(
                "最近备份：${fmtBackupTs(last.ts)}（${last.itemCount} 条）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
        }
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = { Text("从 S3 恢复？") },
            text = {
                Text(
                    "将用备份覆盖本机全部数据（条目 / 附件 / 草稿 / 任务队列）。\n" +
                        "已收进的视频作为原始附件随备份恢复（引用型/未收进的仍需重新分享收集）；\n" +
                        "保险箱条目从未进备份，不受影响。建议先做一次备份。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRestoreConfirm = false
                    restore()
                }) { Text("确认恢复") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }) { Text("取消") }
            },
        )
    }
}

private suspend fun loadEstimate(
    service: BackupService,
    setEstimating: (Boolean) -> Unit,
    setEstimate: (BackupService.BackupSizeEstimate?) -> Unit,
) {
    if (!service.hasConfig) return
    setEstimating(true)
    val est = service.estimateBackup()
    setEstimate(est)
    setEstimating(false)
}

/// 字节体积人类可读（体积可见性：让用户看懂「多大」，而不是一串字节数）。
private fun fmtBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024)
}

private fun estimateLabel(
    estimating: Boolean,
    estimate: BackupService.BackupSizeEstimate?,
): String {
    if (estimating && estimate == null) return "正在计算待上传体积…"
    val e = estimate ?: return "暂无法估算待上传体积"
    val video = if (e.videoCount > 0) "（视频 ${e.videoCount} 个 · ${fmtBytes(e.videoBytes)}）" else ""
    return "待上传 ${e.fileCount} 个文件 · ${fmtBytes(e.totalBytes)}$video；远端已有的会增量跳过"
}

private fun progressLabel(p: BackupService.BackupProgress): String {
    val phase = when (p.phase) {
        "snapshot" -> "生成数据库快照"
        "attachments" -> "上传附件"
        "db" -> "上传数据库"
        "manifest" -> "写入备份清单（提交）"
        "restore_manifest" -> "校验备份清单"
        "restore_db" -> "恢复数据库"
        "restore_attachments" -> "恢复附件"
        else -> ""
    }
    val total = if (p.total > 0) " ${p.done}/${p.total}" else ""
    // 体积可见性的「备份中」一半：已传/总量，让用户看懂剩下多少
    val bytes = if (p.totalBytes > 0) " · ${fmtBytes(p.transferredBytes)}/${fmtBytes(p.totalBytes)}" else ""
    val cur = if (p.currentLabel.isNotEmpty()) "（${p.currentLabel}）" else ""
    return "$phase$total$bytes$cur"
}

private fun fmtBackupTs(ms: Long): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(ms))
