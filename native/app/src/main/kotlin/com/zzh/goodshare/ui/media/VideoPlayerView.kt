package com.zzh.goodshare.ui.media

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.MediaPaths
import kotlinx.coroutines.isActive
import java.io.File

/** 视频播放面（SSOT：behavior/e4-detail-types.md §5 逐字照录）：
 *  常驻播放器（顶级区）+ 全屏播放器（showInlineVideoPlayer 对位，唯一全屏出口不常驻）。
 *  just_audio/video_player → media3 对位；流回调三件套教训 → listener 一次性自摘除 +
 *  DisposableEffect release 对称。 */

/** 常驻播放器（顶级视频区）：点按画面=播放/暂停（整块可点无实体钮）；暂停态居中
 *  箭头=手势提示非按钮；进度行 Slider **max 必须显式总时长**（漏 max 时 value 被钳
 *  1.0 一播放就跳末尾——关键坑照录）；未初始化前用预存时长显示总时长禁 '0:00'。 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TypedVideoPlayer(
    item: com.zzh.goodshare.core.model.InboxItem,
    jumpTargets: List<Long>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val path = item.rawFilePath ?: return
    val file = remember(path) { MediaPaths.resolve(path)?.takeIf { it.exists() } ?: File(path) }
    val player = remember(item.id) { ExoPlayer.Builder(context).build() }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(item.mediaDurationMs ?: 0L) } // 预存时长秒显
    var videoRatio by remember { mutableStateOf(16f / 9f) }
    var fullscreen by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    DisposableEffect(item.id) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        ready = true
                        playing = player.isPlaying
                        val d = player.duration
                        if (d != androidx.media3.common.C.TIME_UNSET && d > 0) durationMs = d
                        val vs = player.videoSize
                        if (vs.width > 0 && vs.height > 0) videoRatio = vs.width.toFloat() / vs.height
                    }
                    Player.STATE_ENDED -> playing = false
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            // R1：失败原因原样给用户，不吞成统一文案（硬解不支持/文件缺失可分辨）
            override fun onPlayerError(e: PlaybackException) {
                error = "视频文件加载失败：${e.message ?: e.errorCodeName}"
            }
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    // 进度逐帧跟随（播放态）；暂停态同步一次
    LaunchedEffect(playing) {
        if (playing) {
            while (isActive) {
                positionMs = player.currentPosition
                withFrameNanos { }
            }
        } else {
            positionMs = player.currentPosition
        }
    }

    fun toggle() {
        if (!ready) return
        if (player.isPlaying) player.pause() else player.play()
    }

    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radii.md.dp))
                .then(
                    if (ready && error == null) {
                        Modifier.aspectRatio(videoRatio)
                    } else {
                        Modifier.height(160.dp)
                    },
                ),
        ) {
            when {
                error != null -> Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) { Text(error!!, style = MaterialTheme.typography.bodySmall) }

                !ready -> Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                else -> {
                    // 点按视频=切换播放/暂停（整块可点；长按归三级能力页 T4.12）
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                this@apply.player = player
                            }
                        },
                        modifier = Modifier.matchParentSize().pointerInput(item.id) {
                            detectTapGestures { toggle() }
                        },
                    )
                    if (!playing) {
                        // 暂停态居中播放箭头：手势提示非按钮（半透明黑圆 + 白箭头 48）
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(88.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                                .clickable { toggle() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.PlayArrow,
                                contentDescription = "播放",
                                tint = Color.White,
                                modifier = Modifier.size(48.dp),
                            )
                        }
                    }
                }
            }
        }
        if (error == null && jumpTargets.isNotEmpty()) {
            // jumpTargets chips（'标记 mm:ss' seek；ready 才可点）
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Insets.xs.dp, vertical = Insets.xs.dp),
            ) {
                for (ms in jumpTargets) {
                    androidx.compose.material3.SuggestionChip(
                        onClick = { player.seekTo(ms); positionMs = ms },
                        label = { Text("标记 ${fmtMs(ms)}", style = MaterialTheme.typography.labelSmall) },
                        enabled = ready,
                        modifier = Modifier.padding(end = Insets.sm.dp, bottom = Insets.xs.dp),
                    )
                }
            }
        }
        if (error == null) {
            Row(
                Modifier.padding(horizontal = Insets.xs.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 状态指示（非按钮）：提示视频可点按播放
                Icon(
                    if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
                Text(fmtMs(positionMs), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = Insets.xs.dp))
                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    // valueRange 必须显式总时长（Flutter max 坑对位：漏了 value 被钳 1.0 一播放就跳末尾）
                    valueRange = 0f..(if (durationMs > 0) durationMs.toFloat() else 1f),
                    onValueChange = { player.seekTo(it.toLong()); positionMs = it.toLong() },
                    enabled = ready,
                    modifier = Modifier.weight(1f).padding(horizontal = Insets.sm.dp),
                )
                Text(fmtMs(durationMs), style = MaterialTheme.typography.bodySmall)
                IconButton(
                    onClick = { fullscreen = true },
                    enabled = ready,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Outlined.Fullscreen,
                        contentDescription = "全屏播放",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    if (fullscreen) {
        VideoFullScreenDialog(
            file = file,
            label = "视频",
            startAtMs = positionMs,
            onDismiss = { end ->
                fullscreen = false
                // 退出同步回常驻播放器（null=系统返回手势拿不到位置——保持原位不猜测）
                end?.let { player.seekTo(it); positionMs = it }
            },
        )
    }
}

/** 全屏播放器（showInlineVideoPlayer 对位）：独立不常驻；就绪自动播放（进全屏=
 *  我要看）；startAt 续播（点了全屏从头开始=体验事故）；关闭钮回传位置，系统
 *  返回手势 null；**退出不自动续播**（位置已同步，续播交给用户）；Expanded 钉
 *  视频区（竖版窄屏溢出实录——2026-10-01「斜黄条」）。字幕轨：顶级视频无块 key，
 *  无字幕轨（loadSubtitles 空挂锚——行内块 T4.12 接）。 */
@Composable
internal fun VideoFullScreenDialog(
    file: File,
    label: String,
    startAtMs: Long,
    onDismiss: (Long?) -> Unit,
) {
    val context = LocalContext.current
    val player = remember(file.path) { ExoPlayer.Builder(context).build() }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var seeked by remember { mutableStateOf(false) }

    DisposableEffect(file.path) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        ready = true
                        val d = player.duration
                        if (d != androidx.media3.common.C.TIME_UNSET && d > 0) durationMs = d
                    }
                    Player.STATE_ENDED -> playing = false
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlayerError(e: PlaybackException) {
                error = "视频加载失败：${e.message ?: e.errorCodeName}"
            }
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(ready) {
        if (ready) {
            if (startAtMs > 0 && !seeked) {
                player.seekTo(startAtMs)
                seeked = true
            }
            player.play()
        }
    }
    LaunchedEffect(playing) {
        if (playing) {
            while (isActive) {
                positionMs = player.currentPosition
                withFrameNanos { }
            }
        } else {
            positionMs = player.currentPosition
        }
    }

    Dialog(
        onDismissRequest = { onDismiss(if (ready) player.currentPosition else null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Column(Modifier.fillMaxSize()) {
                // 显式关闭出口（全屏浮层必须有可见关闭方式）；关闭回传位置续播
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Insets.sm.dp, vertical = Insets.xs.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onDismiss(if (ready) player.currentPosition else null) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = Color.White)
                    }
                    Text(
                        label,
                        style = MaterialTheme.typography.titleMedium.copy(color = Color.White),
                        modifier = Modifier.padding(start = Insets.sm.dp),
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    when {
                        error != null -> Text(
                            error!!,
                            style = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                        )

                        !ready -> CircularProgressIndicator(color = Color.White)

                        else -> Box(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectTapGestures {
                                        if (player.isPlaying) player.pause() else player.play()
                                    }
                                },
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        this@apply.player = player
                                    }
                                },
                                modifier = Modifier.matchParentSize(),
                            )
                            if (!playing) {
                                Box(
                                    Modifier
                                        .align(Alignment.Center)
                                        .size(88.dp)
                                        .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                                        .clickable { player.play() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Outlined.PlayArrow,
                                        contentDescription = "播放",
                                        tint = Color.White,
                                        modifier = Modifier.size(48.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (error == null && ready) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Insets.md.dp, vertical = Insets.sm.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(fmtMs(positionMs), style = MaterialTheme.typography.bodySmall.copy(color = Color.White))
                        Slider(
                            value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                            valueRange = 0f..(if (durationMs > 0) durationMs.toFloat() else 1f), // 除零兜底（clip_editor_sheet 同口径）
                            onValueChange = { player.seekTo(it.toLong()); positionMs = it.toLong() },
                            modifier = Modifier.weight(1f).padding(horizontal = Insets.sm.dp),
                        )
                        Text(fmtMs(durationMs), style = MaterialTheme.typography.bodySmall.copy(color = Color.White))
                    }
                }
            }
        }
    }
}
