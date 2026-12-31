package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.update.RemoteConfigStore
import com.zzh.goodshare.update.UpdateException
import com.zzh.goodshare.update.UpdateManifest
import com.zzh.goodshare.update.UpdateService
import com.zzh.goodshare.update.installApk
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/** 页面阶段机（Dart _Phase 逐字）。 */
private enum class UpdatePhase { IDLE, CHECKING, DOWNLOADING, READY_TO_INSTALL }

/**
 * 自更新页（behavior/e4-settings.md §3；路由页①无返回箭头 + 显式 ×「关闭」）。
 * 三卡纵排：版本/检查+下载+安装、公告（RemoteConfig 随清单回填缓存）、更新源 KV。
 * UpdateService 全阻塞 → IO 线程；下载态进程杀不恢复（phase 回 idle，实然）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdatePage(onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Dart getApplicationDocumentsDirectory 对位 = filesDir/app_flutter（AppGraph ①同口径）
    val docsDir = File(context.filesDir, "app_flutter")
    val service = remember { UpdateService(context.packageName) }

    var phase by remember { mutableStateOf(UpdatePhase.IDLE) }
    var message by remember { mutableStateOf<String?>(null) }
    var manifest by remember { mutableStateOf<UpdateManifest?>(null) }
    var apkFile by remember { mutableStateOf<File?>(null) }
    var received by remember { mutableLongStateOf(0L) }
    var total by remember { mutableStateOf<Long?>(null) }
    var version by remember { mutableStateOf("读取中…") }
    var versionCode by remember { mutableLongStateOf(0L) }
    var announcement by remember { mutableStateOf<String?>(null) }
    var urlText by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val pm = context.packageManager.getPackageInfo(context.packageName, 0)
        version = pm.versionName ?: "?"
        versionCode = pm.longVersionCode
        announcement = RemoteConfigStore.current.announcement
        urlText = service.sourceUrl() ?: ""
        ready = true
    }

    fun check() {
        phase = UpdatePhase.CHECKING
        message = null
        apkFile = null
        scope.launch(Dispatchers.IO) {
            try {
                val m = service.check()
                RemoteConfigStore.save(m.config, docsDir)
                val newer = m.isNewerThan(versionCode.toInt())
                val mandatory = m.isMandatoryFor(versionCode.toInt())
                manifest = m
                m.config.announcement?.let { announcement = it }
                phase = UpdatePhase.IDLE
                message = when {
                    mandatory -> "当前版本低于最低要求 build ${m.minVersionCode}，必须升级"
                    newer -> "发现新版本 v${m.versionName}（${m.changelog ?: "无更新说明"}）"
                    else -> "已是最新版本（远程 v${m.versionName}）"
                }
            } catch (e: UpdateException) {
                phase = UpdatePhase.IDLE
                message = e.message
            }
        }
    }

    fun download() {
        val m = manifest ?: return
        phase = UpdatePhase.DOWNLOADING
        received = 0
        total = null
        message = null
        scope.launch(Dispatchers.IO) {
            try {
                val apk = service.downloadApk(
                    m.apkUrl,
                    docsDir.absolutePath,
                    expectedSha256 = m.sha256,
                    expectedApplicationId = m.applicationId,
                ) { r, t ->
                    received = r
                    total = t
                }
                apkFile = apk
                phase = UpdatePhase.READY_TO_INSTALL
                message = "下载完成并已通过完整性校验，点击安装"
            } catch (e: UpdateException) {
                phase = UpdatePhase.IDLE
                message = e.message
            }
        }
    }

    fun install() {
        val apk = apkFile ?: return
        try {
            installApk(context, apk)
        } catch (e: Exception) {
            ToastManager.show(
                "$e（首次安装需在系统弹窗中允许「安装未知应用」）",
                ToastKind.ERROR,
            )
        }
    }

    val mandatoryManifest = manifest?.takeIf { it.isMandatoryFor(versionCode.toInt()) }
    Scaffold(
        topBar = {
            TopAppBar(
                // 出口=显式 ×（去箭头拍板的完整形态；系统返回亦可）；强制升级态不提供关闭入口
                title = { Text(if (mandatoryManifest != null) "必须升级" else "更新") },
                navigationIcon = {
                    if (mandatoryManifest == null) {
                        IconButton(onClick = onExit) {
                            Icon(Icons.Filled.Close, contentDescription = "关闭")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        if (mandatoryManifest != null) {
            Box(
                Modifier.padding(padding).fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.SystemUpdateAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("必须升级", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "当前版本 v$version（build $versionCode）低于最低要求 build ${mandatoryManifest.minVersionCode}，请升级后继续使用。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    mandatoryManifest.changelog?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(8.dp))
                        Text("更新说明：$it", style = MaterialTheme.typography.bodySmall)
                    }
                    message?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    if (phase == UpdatePhase.DOWNLOADING) {
                        LinearProgressIndicator(
                            progress = {
                                val t = total
                                if (t != null && t > 0) (received.toFloat() / t) else 0f
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    if (mandatoryManifest.isNewerThan(versionCode.toInt())) {
                        Button(
                            enabled = phase == UpdatePhase.IDLE || phase == UpdatePhase.CHECKING,
                            onClick = ::download,
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (phase == UpdatePhase.DOWNLOADING) "下载中…" else "下载安装包")
                        }
                    } else {
                        Text(
                            "清单版本号未高于当前版本，请联系发布方",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (phase == UpdatePhase.READY_TO_INSTALL) {
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = ::install) {
                            Icon(Icons.Filled.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("安装")
                        }
                    }
                }
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("当前版本", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text("v$version（build $versionCode）")
                        Spacer(Modifier.height(12.dp))
                        Text("远程更新", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        manifest?.let { m ->
                            Text("远程版本 v${m.versionName}（build ${m.versionCode}）")
                        }
                        message?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        if (phase == UpdatePhase.DOWNLOADING) {
                            LinearProgressIndicator(
                                progress = {
                                    val t = total
                                    if (t != null && t > 0) (received.toFloat() / t) else 0f

                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row {
                            Button(
                                enabled = ready && phase == UpdatePhase.IDLE,
                                onClick = ::check,
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("检查更新")
                            }
                            val m = manifest
                            if (m != null && m.isNewerThan(versionCode.toInt())) {
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(
                                    enabled = phase == UpdatePhase.IDLE || phase == UpdatePhase.CHECKING,
                                    onClick = ::download,
                                ) {
                                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (phase == UpdatePhase.DOWNLOADING) "下载中…" else "下载安装包")
                                }
                            }
                            if (phase == UpdatePhase.READY_TO_INSTALL) {
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = ::install) {
                                    Icon(Icons.Filled.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("安装")
                                }
                            }
                        }
                    }
                }
            }
            if (announcement != null) {
                item {
                    Spacer(Modifier.height(12.dp))
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text("公告", style = MaterialTheme.typography.bodyLarge)
                                Text(announcement ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("更新源", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "默认更新源已内置（构建时注入），装上即可「检查更新」；如需更换为其他静态托管，可在此修改后点「保存更新源」。托管格式见 docs/guide/self-update.md。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = urlText,
                            onValueChange = { urlText = it },
                            placeholder = { Text("https://<host>/updates") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(enabled = ready, onClick = {
                            scope.launch(Dispatchers.IO) {
                                try {
                                    service.setSourceUrl(urlText)
                                    ToastManager.show("更新源已保存", ToastKind.SUCCESS)
                                } catch (e: UpdateException) {
                                    ToastManager.show(e.message, ToastKind.ERROR)
                                }
                            }
                        }) {
                            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("保存更新源")
                        }
                    }
                }
            }
        }
    }
}
}
