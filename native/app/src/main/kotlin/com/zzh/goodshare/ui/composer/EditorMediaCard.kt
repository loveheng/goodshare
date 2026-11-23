package com.zzh.goodshare.ui.composer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import com.zzh.goodshare.core.composer.NoteMediaKind
import com.zzh.goodshare.core.composer.NoteMediaSeg
import com.zzh.goodshare.core.markdown.MediaSuffix
import com.zzh.goodshare.core.markdown.classifyMediaUrl
import com.zzh.goodshare.ui.media.MediaAudioBar
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.MediaPaths

/** 媒体段卡片：本体预览 + 滑动删除确认式（2026-10-03 二次拍板防误删：跟手平移露红底，
 *  滑过卡宽 60% 对侧阈值或同向快甩>1200 且位移>48 松手确认，否则回弹归位）+ 长按换文件
 *  钩子（详情注入；**音频点按归播放不享重录特权** 2026-10-04 拍板）。 */
@Composable
internal fun MediaCard(
    seg: NoteMediaSeg,
    onRemove: () -> Unit,
    onLongPress: (() -> Unit)?,
    onImageView: () -> Unit,
    onPlayVideo: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val exists = seg.file.exists()
    var fullWidth by remember { mutableIntStateOf(0) }
    var dx by remember { mutableStateOf(0f) }
    val confirmRatio = 0.6f
    val cardModifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(Radii.md.dp))
        .background(scheme.surfaceContainerHighest)
        .onSizeChanged { fullWidth = it.width }
    val body: @Composable () -> Unit = when (seg.kind) {
        NoteMediaKind.AUDIO -> {
            {
                Box(cardModifier.height(64.dp)) {
                    MediaAudioBar(
                        blockId = "note-audio-${System.identityHashCode(seg)}",
                        source = MediaPaths.resolveLocalMediaSrc(seg.url),
                        label = seg.label.ifEmpty { "录音" },
                        backgroundColor = scheme.surfaceContainerHigh,
                        expandBody = true,
                        degrade = classifyMediaUrl(seg.url) == MediaSuffix.audioDegrade,
                    )
                }
            }
        }
        NoteMediaKind.IMAGE -> {
            {
                Box(cardModifier.height(220.dp).clickable(enabled = exists) { onImageView() }) {
                    if (exists) {
                        val bmp = remember(seg.url) { loadBitmapDownsampled(seg.file.path, 480) }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = seg.label.ifEmpty { "图片" },
                                modifier = Modifier.fillMaxWidth().height(220.dp),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            MissingCard("图片无法读取")
                        }
                    } else {
                        MissingCard("图片文件丢失")
                    }
                }
            }
        }
        NoteMediaKind.VIDEO -> {
            {
                Box(cardModifier.height(220.dp).clickable(enabled = exists) { onPlayVideo() }) {
                    if (exists) {
                        val frame = remember(seg.url) { loadVideoFrame(seg.file.path) }
                        if (frame != null) {
                            Image(
                                bitmap = frame.asImageBitmap(),
                                contentDescription = seg.label.ifEmpty { "视频预览" },
                                modifier = Modifier.fillMaxWidth().height(220.dp),
                                contentScale = ContentScale.Crop,
                            )
                        }
                        Icon(
                            Icons.Filled.PlayCircleOutline,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .size(44.dp)
                                .align(Alignment.Center)
                                .background(Color.Black.copy(alpha = 0.3f), CircleShape),
                        )
                    } else {
                        MissingCard("视频文件丢失")
                    }
                }
            }
        }
    }
    val gesture: Modifier = if (onLongPress != null) {
        Modifier.pointerInput(System.identityHashCode(seg)) { detectTapGestures(onLongPress = { onLongPress() }) }
    } else {
        Modifier
    }
    // 滑动删除确认式（音频条内 Slider 横拖竞技场优先不误删——组件自身横滑不冲突）
    Box(Modifier.fillMaxWidth().padding(vertical = Insets.xs.dp).onSizeChanged { if (fullWidth == 0) fullWidth = it.width }) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radii.md.dp))
                .background(Color(0xFFFF5252).copy(alpha = 0.85f * (kotlin.math.abs(dx) / (fullWidth * confirmRatio).coerceAtLeast(1f)).coerceIn(0f, 1f))),
            contentAlignment = if (dx >= 0) Alignment.CenterStart else Alignment.CenterEnd,
        ) {
            Row(Modifier.padding(horizontal = Insets.lg.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.DeleteOutline, null, tint = Color.White)
                Text("删除", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = Insets.xs.dp))
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offsetX(dx)
                .pointerInput(System.identityHashCode(seg)) {
                    // 快甩判定（Compose onDragEnd 无速度回调——逐事件时间戳估速度，
                    // 与 Flutter primaryVelocity 同语义；真机走查轮校准阈值）
                    var lastTs = 0L
                    var velocity = 0f
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val crossed = kotlin.math.abs(dx) >= fullWidth * confirmRatio
                            val fling = kotlin.math.abs(velocity) > 1200f && kotlin.math.abs(dx) > 48f && (velocity > 0f) == (dx > 0f)
                            if (crossed || fling) onRemove() else dx = 0f
                            velocity = 0f
                        },
                        onDragCancel = { dx = 0f },
                    ) { change, amount ->
                        change.consume()
                        val now = System.nanoTime()
                        if (lastTs > 0) {
                            val dt = (now - lastTs) / 1e9f
                            if (dt > 0) velocity = velocity * 0.6f + (amount / dt) * 0.4f
                        }
                        lastTs = now
                        dx = (dx + amount).coerceIn(-fullWidth.toFloat(), fullWidth.toFloat())
                    }
                }
                .then(gesture),
        ) { body() }
    }
}

private fun Modifier.offsetX(x: Float): Modifier =
    this.offset { IntOffset(x.toInt(), 0) }

@Composable
private fun MissingCard(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(Insets.lg.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.BrokenImage, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = Insets.xs.dp))
    }
}
