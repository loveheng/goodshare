package com.zzh.goodshare.ui.composer

import android.content.pm.PackageManager
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.wiring.MediaPaths
import kotlinx.coroutines.delay
import java.io.File

/** 「导入 Markdown」弹框（2026-10-06 拍板）：受控输入框刻意不钩系统粘贴——md 片段走
 *  seedTextTruth 显式解析（线级标记留文本），桌面/移动两条粘贴链路语义统一零歧义。 */
@Composable
internal fun MdImportDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入 Markdown") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                minLines = 4,
                maxLines = 10,
                placeholder = {
                    Text("粘贴或输入 Markdown 片段…\n支持 # 标题、**粗体**、- 列表、- [ ] 待办")
                },
                modifier = Modifier.fillMaxWidth().height(180.dp),
            )
        },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onImport(text.trim()) }) { Text("导入") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 统一录音框（audio_record_sheet **全量形态**对位，T4.13 扩容；behavior/e4-capture.md §8）：
 *  统一录音入口拍板（2026-10-03：速记条与详情页编辑统一；语言选择不在本框——转写语言走
 *  ASR 模型档位 SSOT，「随条目带语言」管线未建不做假 UI）。
 *  交互：打开即录（权限拒绝 Toast 关面板）/暂停继续/橙停止=完成回传/×=丢弃删半成品/
 *  最长 5min 自动停止。波形点阵 100ms 振幅（dBFS −45 映射）56 点滚动（点距 6dp、
 *  距播放头越近样本越新）。坑对位：Dart「订阅先于 start」= record 插件事件流驱动——原生
 *  MediaRecorder 直接轮询 maxAmplitude 不存在该坑（平台移位留痕）；乐观置态起表同构。
 *  MediaRecorder AAC/MPEG_4 → shares 目录 m4a；调用方拿路径 toLocalMediaUrl 插入。 */
internal const val RECORD_MAX_MS: Long = 5L * 60 * 1000

@Composable
internal fun RecordSheet(onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<String?>(null) } // null=未起录；"recording"/"paused"
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var amps by remember { mutableStateOf<List<Float>>(emptyList()) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var outFile by remember { mutableStateOf<File?>(null) }
    var settling by remember { mutableStateOf(false) } // 停止/丢弃流程中防重触发与 dispose 二次停录
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    fun startRecording() {
        try {
            val f = File(MediaPaths.appShareDir(), "${System.currentTimeMillis()}.m4a")
            val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.path)
            r.prepare()
            r.start()
            recorder = r
            outFile = f
            state = "recording" // 乐观置态起表（平台事件作同步备份——实然口径）
        } catch (e: Exception) {
            ToastManager.show("录音启动失败：${e.message}", ToastKind.ERROR)
            android.util.Log.w("RecordSheet", "[DEGRADE] record_start_failed", e)
            onDismiss()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            // 首帧后起录对位（ScaffoldMessenger/inherited 依赖坑——原生无此坑，直接起录）
            startRecording()
        } else {
            ToastManager.show("缺少麦克风权限", ToastKind.ERROR)
            onDismiss()
        }
    }


    fun finish() {
        if (settling) return
        settling = true
        try {
            recorder?.stop()
            val f = outFile
            if (f != null && f.exists() && f.length() > 0) {
                onSaved(MediaPaths.toLocalMediaUrl(f.path))
            } else {
                onDismiss()
            }
        } catch (e: Exception) {
            onDismiss()
        } finally {
            recorder?.release()
            recorder = null
        }
    }

    fun discard() {
        if (settling) return
        settling = true
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        try {
            outFile?.delete() // 半成品即删，不留孤儿音频文件（尽力而为——临时文件泄漏无害）
        } catch (e: Exception) {
            android.util.Log.w("RecordSheet", "[DEGRADE] audio_record_cleanup: 半成品删除失败 ${e.message}")
        }
        recorder?.release()
        recorder = null
        onDismiss()
    }

    fun togglePause() {
        val r = recorder ?: return
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        try {
            if (state == "paused") {
                r.resume()
                state = "recording"
            } else {
                r.pause()
                state = "paused" // 暂停停表（Stopwatch 同源——仅录制中走表，start 幂等）
            }
        } catch (e: Exception) {
            android.util.Log.w("RecordSheet", "[DEGRADE] record_toggle_pause_failed ${e.message}")
        }
    }

    // 权限（打开即录：无 RECORD_AUDIO → 运行时请求；拒绝关面板）
    LaunchedEffect(Unit) {
        val ok = ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (ok) {
            startRecording()
        } else {
            permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    // 计时 + 振幅（100ms 周期；record 中走表走波——暂停停表停波）
    LaunchedEffect(state) {
        if (state != "recording") return@LaunchedEffect
        while (state == "recording") {
            delay(100)
            elapsedMs += 100
            if (elapsedMs >= RECORD_MAX_MS) {
                finish()
                return@LaunchedEffect
            }
            val raw = try { recorder?.maxAmplitude ?: 0 } catch (_: Exception) { 0 }
            val dbfs = if (raw > 0) 20.0 * kotlin.math.log10(raw / 32767.0) else -160.0
            val norm = ((1 + dbfs / 45).toFloat()).coerceIn(0f, 1f)
            amps = (amps + norm).takeLast(56) // 历史点数上限：超出左移丢弃（滚动波形）
        }
    }

    // 异常路径兜底（弹层被系统回收）：仍在录则停录并清半成品，不留僵尸文件
    DisposableEffect(Unit) {
        onDispose {
            if (!settling && recorder != null && state != null) {
                try {
                    recorder?.stop()
                    outFile?.delete()
                } catch (_: Exception) {
                }
                recorder?.release()
                recorder = null
            }
        }
    }

    val paused = state == "paused"
    androidx.compose.ui.window.Dialog(onDismissRequest = { discard() }) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            ) {
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { discard() }) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "丢弃录音",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    anstyleAnnotatedElapsed(elapsedMs),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(Modifier.height(24.dp))
                RecordWaveCanvas(
                    amps = amps,
                    lineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    playheadColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().height(96.dp),
                )
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RecordRoundAction(
                        diameter = 72,
                        enabled = state != null,
                        onClick = { togglePause() },
                        background = MaterialTheme.colorScheme.surfaceContainerHighest,
                        foreground = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Icon(
                            if (paused) Icons.Filled.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = if (paused) "继续" else "暂停",
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.width(32.dp))
                    RecordRoundAction(
                        diameter = 72,
                        enabled = state != null,
                        onClick = { finish() },
                        background = MaterialTheme.colorScheme.primary,
                        foreground = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = "停止并完成", modifier = Modifier.size(34.dp))
                    }
                }
            }
        }
    }
}

/** 「MM:SS / 05:00」双色时长（已录 onSurface/上限 outline——AnnotatedString 对位）。 */
@Composable
private fun anstyleAnnotatedElapsed(elapsedMs: Long): androidx.compose.ui.text.AnnotatedString {
    val s = (elapsedMs / 1000).toInt()
    val elapsed = "%02d:%02d".format(s / 60, s % 60)
    val maxS = (RECORD_MAX_MS / 1000).toInt()
    val max = "%02d:%02d".format(maxS / 60, maxS % 60)
    return buildAnnotatedString {
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) { append(elapsed) }
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.outline)) { append(" / $max") }
    }
}

/** 波形点阵（中线基线点距 6dp 全宽铺满，左段按振幅历史长高，中央播放头——形态对齐参考稿）。 */
@Composable
private fun RecordWaveCanvas(
    amps: List<Float>,
    lineColor: Color,
    playheadColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val mid = size.height / 2
        val spacing = 6.dp.toPx()
        val count = (size.width / spacing).toInt()
        val center = count / 2
        val dot = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
        for (i in 0 until count) {
            val x = i * spacing + spacing / 2
            var h = 2.5.dp.toPx()
            if (i < center && amps.isNotEmpty()) {
                // 已录区间：距播放头越近样本越新（尾部）
                val idx = amps.size - (center - i)
                if (idx >= 0) h = 3.dp.toPx() + amps[idx] * 60.dp.toPx()
            }
            drawLine(lineColor, Offset(x, mid - h / 2), Offset(x, mid + h / 2), strokeWidth = dot.width, cap = StrokeCap.Round)
        }
        drawLine(
            playheadColor,
            Offset(center * spacing + spacing / 2, mid - 34.dp.toPx()),
            Offset(center * spacing + spacing / 2, mid + 34.dp.toPx()),
            strokeWidth = 3.5.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/** 圆形动作钮（72dp；禁用 40% alpha——禁 M3 半透明罩口径同 T4.3 CTA）。 */
@Composable
private fun RecordRoundAction(
    diameter: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    background: Color,
    foreground: Color,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(diameter.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(if (enabled) background else background.copy(alpha = 0.4f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) { content() }
}

/** 视频入口二选一面板（note-video.md §1：相册首位——主路径收集心智）。 */
@Composable
internal fun VideoSourceSheet(onDismiss: () -> Unit, onAlbum: () -> Unit, onCamera: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加视频") },
        text = {
            Column {
                TextButton(onClick = onAlbum) { Text("从相册选择（MP4 / MOV，建议 5 分钟内）") }
                TextButton(onClick = onCamera) { Text("拍摄视频（最长 60 秒）") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 草稿态视频预览（编辑态无所属条目，无字幕轨 itemId='' 语义对位）。 */
@Composable
internal fun VideoPreviewDialog(file: java.io.File, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxWidth()
                .height(300.dp)
                .background(androidx.compose.ui.graphics.Color.Black),
        ) {
            val player = remember(file.path) {
                androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
                    setMediaItem(androidx.media3.common.MediaItem.fromUri(android.net.Uri.fromFile(file)))
                    prepare()
                    playWhenReady = true
                }
            }
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    androidx.media3.ui.PlayerView(ctx).apply { this.player = player }
                },
                modifier = Modifier.fillMaxWidth().height(300.dp),
            )
            androidx.compose.material3.TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd),
            ) { Text("关闭", color = androidx.compose.ui.graphics.Color.White) }
            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { player.release() } }
        }
    }
}
