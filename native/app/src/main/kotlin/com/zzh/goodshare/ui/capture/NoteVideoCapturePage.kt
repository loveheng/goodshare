package com.zzh.goodshare.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zzh.goodshare.core.share.NoteVideoPolicy
import java.io.File
import kotlinx.coroutines.delay

/**
 * 便签视频直拍页（lib/ui/note_video_capture_page.dart 逐字对位；2026-10-01 拍板
 * 「自建拍摄页＋进度环」；behavior/e4-capture.md §9）。
 *
 * 背景：系统相机 intent（CaptureVideo 契约）无法叠进度 UI、60s 自动停不可感知——
 * 自建取景器后进度环 + 到点自动停全程可控（Flutter camera 插件摘除 = CameraX 对位，
 * 后摄优先 + ResolutionPreset.high = QualitySelector HIGH）。
 * 职责边界：本页只负责「拍到一段 ≤maxDuration 的 mp4」回传路径；白名单/大小/时长
 * 门槛与入库一律照走作曲器既有链路（note-video.md §2），本页零写库。
 * 取消 = 停录并删临时文件（cache 目录未入库产物防孤儿；删除失败 DEGRADE 留痕不阻断）。
 */
private const val ERROR_DENIED = "缺少相机/麦克风权限，请在系统设置中允许后重试"

/** 自建拍摄全屏浮层（fullscreenDialog push 对位；黑底取景 + 快门进度环 84dp）。 */
@Composable
fun NoteVideoCaptureDialog(
    maxDurationMs: Long = NoteVideoPolicy.CAPTURE_MAX_MS,
    onResult: (String?) -> Unit,
) {
    Dialog(
        onDismissRequest = { onResult(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            NoteVideoCaptureBody(maxDurationMs = maxDurationMs, onResult = onResult)
        }
    }
}

@Composable
private fun NoteVideoCaptureBody(maxDurationMs: Long, onResult: (String?) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var error by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) } // 到点/手动停止去重（防 double-stop CameraException 对位）
    var cancelled by remember { mutableStateOf(false) } // 取消路径标记：Finalize 回调不再 pop
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var currentFile by remember { mutableStateOf<File?>(null) }
    var permissionsAsked by remember { mutableStateOf(false) }

    val recorder = remember {
        Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build()
    }
    val videoCapture = remember { VideoCapture.withOutput(recorder) }
    val previewView = remember { PreviewView(context) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

    // 权限双族（CAMERA + RECORD_AUDIO；拒绝给可行动文案禁裸异常码——R1 对位）
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants[Manifest.permission.CAMERA] == true && grants[Manifest.permission.RECORD_AUDIO] == true) {
            error = null
        } else {
            error = ERROR_DENIED
        }
    }

    fun bindCamera() {
        error = null
        ready = false
        try {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    val provider = future.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, videoCapture)
                    ready = true
                } catch (e: Exception) {
                    error = "相机启动失败：${e.message ?: e.javaClass.simpleName}"
                }
            }, mainExecutor)
        } catch (e: Exception) {
            error = "相机启动失败：${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun startRecord() {
        if (finishing || !ready || recording) return
        try {
            val file = File(context.cacheDir, "camera").apply { mkdirs() }
                .resolve("vid_${System.currentTimeMillis()}.mp4")
            currentFile = file
            val pending = recorder
                .prepareRecording(context, FileOutputOptions.Builder(file).build())
                .withAudioEnabled()
            activeRecording = pending.start(mainExecutor) { event ->
                if (event is VideoRecordEvent.Finalize) {
                    recording = false
                    if (cancelled) return@start  // 取消路径：文件已删，不再回传
                    if (event.hasError()) {
                        error = "录制停止失败：${event.error}"
                    } else {
                        onResult(file.path)
                    }
                    activeRecording = null
                }
            }
            elapsedMs = 0
            recording = true
        } catch (e: Exception) {
            error = "录制启动失败：${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun stopAndReturn() {
        if (finishing) return
        finishing = true
        try {
            activeRecording?.stop()
        } catch (e: Exception) {
            error = "录制停止失败：${e.message ?: e.javaClass.simpleName}"
            finishing = false
            recording = false
        }
    }

    fun cancel() {
        if (finishing) return
        finishing = true
        cancelled = true
        try {
            activeRecording?.stop()
        } catch (_: Exception) {
        }
        // 未入库产物即删（防孤儿；删除失败 DEGRADE 留痕——临时文件交系统 cache 清理）
        try {
            currentFile?.takeIf { it.exists() }?.delete()
        } catch (e: Exception) {
            android.util.Log.w("NoteVideoCapture", "[DEGRADE] note_video_capture_discard_failed error=${e.message}")
        }
        onResult(null)
    }

    LaunchedEffect(Unit) {
        if (permissionsAsked) return@LaunchedEffect
        permissionsAsked = true
        val cameraOk = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val audioOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (cameraOk && audioOk) return@LaunchedEffect
        permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    // 权限齐且无错误态才绑定（重试钮复走）
    LaunchedEffect(permissionsAsked, error) {
        if (permissionsAsked && error == null && !ready && !recording) bindCamera()
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                activeRecording?.stop()
            } catch (_: Exception) {
            }
        }
    }

    // 计时 ticker（100ms；elapsed ≥ maxDuration 自动停——拍板：进度环即时间唯一表达，倒计时文案已移除）
    LaunchedEffect(recording) {
        if (!recording) return@LaunchedEffect
        while (recording && !finishing) {
            delay(100)
            elapsedMs += 100
            if (elapsedMs >= maxDurationMs) {
                stopAndReturn()
                return@LaunchedEffect
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (ready && error == null) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        } else if (error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        if (error != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Text(
                    error!!,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                )
                Button(
                    onClick = {
                        ready = false
                        bindCamera()
                    },
                    modifier = Modifier.padding(top = 12.dp),
                ) { Text("重试") }
            }
        }
        // SafeArea 顶行：× 取消（倒计时文案已移除拍板）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(8.dp),
        ) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "取消拍摄",
                tint = Color.White,
                modifier = Modifier
                    .size(28.dp)
                    .clickable { cancel() },
            )
        }
        // 快门（84dp：未录=白圆+外圈空环；录制中=红圆 stop+外圈进度环走满）
        if (ready && error == null) {
            val progress = (elapsedMs.toFloat() / maxDurationMs).coerceIn(0f, 1f)
            val ringColor = MaterialTheme.colorScheme.primary
            val shutterColor = MaterialTheme.colorScheme.error
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 48.dp)
                    .size(84.dp)
                    .clickable { if (recording) stopAndReturn() else startRecord() },
            ) {
                Canvas(Modifier.size(84.dp)) {
                    drawCircle(color = Color.White.copy(alpha = 0.25f), style = Stroke(width = 5.dp.toPx()))
                    if (recording) {
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .background(if (recording) shutterColor else Color.White, CircleShape),
                ) {
                    if (recording) {
                        Icon(Icons.Outlined.Stop, contentDescription = "停止", tint = Color.White)
                    }
                }
            }
        }
    }
}
