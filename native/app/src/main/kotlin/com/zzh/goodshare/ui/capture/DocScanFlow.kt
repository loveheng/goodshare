package com.zzh.goodshare.ui.capture

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.share.AndroidSharePorts
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 扫描文档流（inbox_page._scanDocument 逐字对位；behavior/e4-capture.md §7）：
 * GMS 前台相机流 → 每页图片 / 整本 PDF **直接新建条目**——不经队列、不写已有条目、
 * 无 MCP 工具（AI 无法调起相机；:core DocumentScanCapability handles 仅契约占位）。
 *
 * 环境门控（GMS）：**禁 GoogleApiAvailability 脆性预检**（OCR 教训——国内无 GMS 设备
 * 误关入口）——运行时 ApiException 优雅降级 Toast reason。
 * 入库前先落 app 私有目录（扫描器返回的路径可能被系统清理）；images 空 + pdf 非空
 * → 整本 PDF typeDocument 导入；保存失败计数不中断。
 * Dart 120s 超时守卫 = await scanner.scanDocument() 的挂起面防极端挂起——launcher
 * 流无挂起面（用户驱动 + 系统超时），守卫不适用（平台移位留痕）。
 */
class DocScanFlow(internal val launch: () -> Unit)

@Composable
internal fun rememberDocScanFlow(onFinished: () -> Unit): DocScanFlow {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val scanner = remember {
        GmsDocumentScanning.getClient(
            GmsDocumentScannerOptions.Builder()
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .setResultFormats(
                    GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                    GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                )
                .build(),
        )
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        scope.launch(Dispatchers.IO) {
            val intent = result.data
            if (result.resultCode != Activity.RESULT_OK || intent == null) {
                launch(Dispatchers.Main) {
                    ToastManager.show("未扫描到内容（已取消）", ToastKind.INFO)
                    onFinished()
                }
                return@launch
            }
            val scan = GmsDocumentScanningResult.fromActivityResultIntent(intent)
            val images = scan?.pages?.map { it.imageUri.toString() }.orEmpty()
            val pdfUri = scan?.pdf?.uri?.toString()
            if (images.isEmpty() && pdfUri == null) {
                launch(Dispatchers.Main) {
                    ToastManager.show("未扫描到内容（已取消）", ToastKind.INFO)
                    onFinished()
                }
                return@launch
            }
            // 入库前先落私有目录（扫描器返回的 URI 可能被系统清理）；单页失败计数不中断
            val ports = AndroidSharePorts(context.applicationContext)
            var n = 0
            var failed = 0
            fun import(itemType: String, uri: String) {
                try {
                    val saved = ports.copyToAppDir(uri)
                    if (saved == null) {
                        failed++
                        return
                    }
                    AppGraph.handler.execute(
                        CollectCommand(
                            itemType = itemType,
                            sourceApp = "goodshare.docscan",
                            rawFilePath = saved,
                            humanTitle = "扫描文档",
                        ),
                    )
                    n++
                } catch (e: Exception) {
                    failed++
                }
            }
            for (p in images) import(InboxItem.TYPE_IMAGE, p)
            if (images.isEmpty() && pdfUri != null) import(InboxItem.TYPE_DOCUMENT, pdfUri)
            launch(Dispatchers.Main) {
                ToastManager.show(
                    if (failed > 0) "已添加 $n 个扫描页，$failed 个保存失败" else "已添加 $n 个扫描页",
                    if (failed > 0) ToastKind.INFO else ToastKind.SUCCESS,
                )
                onFinished()
            }
        }
    }

    return remember {
        DocScanFlow {
            val activity = context as? Activity
            if (activity == null) {
                ToastManager.show("文档扫描不可用", ToastKind.ERROR)
                return@DocScanFlow
            }
            // GMS 缺失/不支持 → Task 失败 = 运行时优雅降级（不静默不崩，R3 可观测）
            scanner.getStartScanIntent(activity)
                .addOnSuccessListener { sender ->
                    launcher.launch(IntentSenderRequest.Builder(sender).build())
                }
                .addOnFailureListener { e ->
                    ToastManager.show(
                        "文档扫描不可用：${e.message ?: "设备无 Google Play 服务（GMS），无法调起系统扫描"}",
                        ToastKind.ERROR,
                    )
                }
        }
    }
}
