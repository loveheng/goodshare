package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** 全屏浮层播放器（showInlineVideoPlayer 对位；行内视频唯一播放出口）：
 *  黑底全屏 dialog；startAt 续播（进全屏必须带进度）；就绪后自动播放；
 *  字幕叠层底部浮层（黑底白字，暂停态或 cue 命中即显）；暂停态居中播放箭头
 *  （手势提示非按钮）；进度条 max 显式总时长（漏 max 时 value 被钳 1.0——坑照录）；
 *  关闭回传播放位置供续播回写。 */
@Composable
fun VideoFullScreenDialog(
    url: String,
    label: String?,
    startAtMs: Long = 0,
    cues: List<com.zzh.goodshare.core.ai.AsrCue>? = null,
    onDismiss: (positionMs: Long?) -> Unit,
) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(java.io.File(url))))
            prepare()
        }
    }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    DisposableEffect(url) {
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                ready = state == androidx.media3.common.Player.STATE_READY
                if (ready) {
                    if (startAtMs > 0) player.seekTo(startAtMs)
                    player.play() // 进全屏本身就是「我要看」的意图表达
                }
            }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                error = "视频加载失败：${e.message ?: e.errorCodeName}" // R1 原样给用户
            }
        })
        onDispose { player.release() }
    }
    // 播放态逐帧驱动（进度绝对实时）；用帧循环轻量轮询（ExoPlayer position 无流）
    androidx.compose.runtime.LaunchedEffect(playing) {
        while (true) {
            positionMs = player.currentPosition
            durationMs = player.duration.coerceAtLeast(0)
            playing = player.isPlaying
            kotlinx.coroutines.delay(200)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (error != null) {
            Text(
                error!!,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center).padding(Insets.lg.dp),
            )
        } else {
            // 手势点按切换播放/暂停（无播放按钮，mymind 手势控制）；AspectRatio 居中 letterbox
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AndroidView(
                        factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
                        modifier = Modifier.fillMaxSize().clickable(enabled = ready) {
                            if (player.isPlaying) player.pause() else player.play()
                        },
                    )
                    // 字幕叠层（block-artifact-workflow.md 拍板 2：字幕→播放跳帧联动）
                    val cue = cueAt(positionMs / 1000.0, cues ?: emptyList())
                    if (ready && (!playing || cue != null) && cue != null) {
                        Text(
                            cue,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall.copy(color = Color.White, lineHeight = MaterialTheme.typography.bodySmall.lineHeight),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(Insets.md.dp)
                                .background(Color.Black.copy(alpha = 0.54f), RoundedCornerShape(Radii.sm.dp))
                                .padding(horizontal = Insets.sm.dp, vertical = 6.dp),
                        )
                    }
                    if (ready && !playing) {
                        // 暂停态居中播放箭头（手势提示，非按钮）
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                                .padding(20.dp)
                                .clickable { player.play() },
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(4.dp))
                        }
                    }
                }
                // 实时进度行（max 显式总时长——漏 max 时 value 被钳 1.0 一播就跳末尾）
                Row(Modifier.fillMaxWidth().padding(horizontal = Insets.md.dp, vertical = Insets.sm.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(fmtMs(positionMs), color = Color.White, style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = if (durationMs > 0) positionMs.coerceIn(0, durationMs).toFloat() else 0f,
                        valueRange = 0f..(if (durationMs > 0) durationMs.toFloat() else 1f),
                        onValueChange = { player.seekTo(it.toLong()) },
                        modifier = Modifier.weight(1f).padding(horizontal = Insets.sm.dp),
                    )
                    Text(fmtMs(durationMs), color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        // 显式关闭出口：全屏 dialog 无返回箭头必须有可见关闭方式；回传当前位置
        IconButton(
            onClick = { onDismiss(if (ready) player.currentPosition else null) },
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            Icon(Icons.Filled.Close, contentDescription = "关闭", tint = Color.White)
        }
        if (!label.isNullOrEmpty()) {
            Text(
                label,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            )
        }
    }
}

/** m:ss 毫秒格式（与 _fmt 同口径）。 */
internal fun fmtMs(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}
