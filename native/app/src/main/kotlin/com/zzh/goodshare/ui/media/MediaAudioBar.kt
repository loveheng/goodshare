package com.zzh.goodshare.ui.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/** 播放条共用件（行内块与顶级区同款；SSOT：behavior/e4-detail-types.md §4 逐字照录）。
 *
 *  initialDuration 非空秒显跳过探测；降级档（degrade=兼容性存疑格式如 .amr）或
 *  无服务作用域 → 静态文件卡（同壳），**绝不自行实例化播放器**；整卡波形进度轨
 *  （2026-10-09 拍板）+ 点卡=播放暂停 + 横拖 seek；Ticker 逐帧刷新（播放态），
 *  暂停/非激活停 Ticker 零常驻。 */

/** 固定 20 点装饰图案（非真实振幅——真实振幅只在录音弹框，禁混淆）；一处改两处
 *  同步的注释锚点（装饰底纹与进度轨保持双份，拆公共常量会让两者耦合同文件段）。 */
internal val WAVE_PATTERN = listOf(
    0.30f, 0.55f, 0.85f, 0.45f, 0.70f, 0.35f, 0.95f, 0.50f, 0.65f, 0.28f,
    0.80f, 0.40f, 0.60f, 0.90f, 0.32f, 0.72f, 0.48f, 0.85f, 0.38f, 0.58f,
)

/** 播放条（音频顶级区/行内块共用）。 */
@Composable
fun MediaAudioBar(
    blockId: String,
    source: String,
    label: String? = null,
    degrade: Boolean = false,
    initialDurationMs: Long? = null,
    backgroundColor: Color? = null,
    expandBody: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val controller = LocalAudioPlayback.current
    val scope = rememberCoroutineScope()

    // 预存时长优先秒显；否则播放前探测（集中一次性探测 + 会话缓存）
    var shownDurationMs by remember { mutableStateOf(initialDurationMs ?: 0L) }
    LaunchedEffect(Unit) {
        if (initialDurationMs == null || initialDurationMs <= 0) {
            if (controller != null && !degrade) {
                val cached = controller.cachedDuration(source)
                if (cached > 0) shownDurationMs = cached
                else shownDurationMs = controller.durationFor(source)
            }
        }
    }
    // 滑出组合区即触发：正在播的块自动暂停（内存红线由机制保证）
    DisposableEffect(blockId) {
        onDispose { controller?.release(blockId) }
    }

    // 卡壳：圆角 + 描边 + 波形底纹，播放条与降级静态卡同壳（禁两套观感）。
    // 底纹：横向浅晕（左重右淡）+ 固定 20 点图案线——装饰，非真实振幅。
    fun Modifier.waveShell(): Modifier = this
    @Composable
    fun ShellContent(child: @Composable () -> Unit) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radii.md.dp))
                .background(backgroundColor ?: scheme.surfaceContainerHighest)
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(Radii.md.dp)),
        ) {
            Canvas(Modifier.matchParentSize()) {
                val wash = scheme.onSurfaceVariant.copy(alpha = 0.07f)
                val line = scheme.onSurfaceVariant.copy(alpha = 0.18f)
                drawRect(
                    Brush.horizontalGradient(listOf(wash, wash.copy(alpha = 0f))),
                )
                val spacing = size.width / WAVE_PATTERN.size
                for ((i, p) in WAVE_PATTERN.withIndex()) {
                    val h = size.height * p * 0.72f
                    val x = spacing * (i + 0.5f)
                    val mid = size.height / 2f
                    drawLine(
                        line,
                        Offset(x, mid - h / 2),
                        Offset(x, mid + h / 2),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            Column(Modifier.padding(horizontal = Insets.md.dp, vertical = Insets.sm.dp)) { child() }
        }
    }

    // 降级档或无服务作用域：静态文件卡，不进播放器
    if (degrade || controller == null) {
        val note = if (degrade) "该格式暂不支持内嵌播放" else "音频附件"
        ShellContent {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Audiotrack,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    if (label?.isNotEmpty() == true) "$label（$note）" else note,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = Insets.sm.dp),
                )
            }
        }
        return
    }

    val active = controller.isActive(blockId)
    val playing = active && controller.playing
    val error = if (active) controller.error else null

    // 播放态逐帧刷新（进度绝对实时，兜底流节流）；暂停/非激活停 Ticker 零常驻
    LaunchedEffect(active, playing) {
        if (playing) {
            while (isActive) {
                controller.syncNow()
                withFrameNanos { }
            }
        } else {
            controller.syncNow()
        }
    }

    val hasDuration = (if (active) controller.durationMs else shownDurationMs) > 0
    val progress = if (active && controller.durationMs > 0) {
        (controller.positionMs.toFloat() / controller.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val positionNow = controller.positionMs
    val durationNow = if (active) controller.durationMs else shownDurationMs

    ShellContent {
        if (error != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = scheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = Insets.sm.dp),
                )
            }
        } else {
            val audioBody = @Composable {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        tint = scheme.primary, // 动作语义走橘红
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        if (label?.isNotEmpty() == true) label else "音频",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = Insets.sm.dp),
                    )
                    if (active) {
                        Text(
                            "${fmtMs(positionNow)} / ${fmtMs(durationNow)}",
                            style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
                            modifier = Modifier.padding(start = Insets.sm.dp),
                        )
                    } else if (hasDuration) {
                        Text(
                            fmtMs(durationNow),
                            style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
                            modifier = Modifier.padding(start = Insets.sm.dp),
                        )
                    }
                }
                // 波形进度轨（卡主体）：横拖 seek；未探测到时长只渲染浅纹不可拖
                WaveTrack(
                    progress = progress,
                    draggable = hasDuration,
                    playedColor = scheme.onSurfaceVariant,
                    unplayedColor = scheme.onSurfaceVariant.copy(alpha = 0.25f),
                    onSeek = { frac ->
                        scope.launch {
                            controller.seekTo((frac * durationNow).toLong().coerceAtLeast(0))
                        }
                    },
                    modifier = Modifier
                        .padding(top = Insets.xs.dp)
                        .fillMaxWidth()
                        .height(28.dp),
                )
            }
            // 点卡=播放/暂停（整卡手势区 opaque）；expandBody 须宿主 bounded（作曲器卡）
            val gesture = @Composable {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(blockId, source) {
                            detectTapGestures {
                                scope.launch { controller.toggle(blockId, source) }
                            }
                        },
                ) { Column { audioBody() } }
            }
            if (expandBody) {
                Box(Modifier.fillMaxWidth()) { gesture() }
            } else {
                gesture()
            }
        }
    }
}

/** 波形进度轨：逐点按 progress 二分着色（已播 2.5/未播 2，round cap）；横拖 = seek
 *  按比例回调；**点按不 seek**（点卡语义归播放/暂停，拍板明示）。 */
@Composable
internal fun WaveTrack(
    progress: Float,
    draggable: Boolean,
    playedColor: Color,
    unplayedColor: Color,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableStateOf(0f) }
    Canvas(
        modifier
            .onSizeChanged { widthPx = it.width.toFloat() }
            .then(
                if (draggable) {
                    Modifier.pointerInput(Unit) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            if (widthPx > 0) {
                                onSeek((change.position.x / widthPx).coerceIn(0f, 1f))
                            }
                        }
                    }
                } else Modifier,
            ),
    ) {
        val mid = size.height / 2f
        val spacing = size.width / WAVE_PATTERN.size
        for ((i, p) in WAVE_PATTERN.withIndex()) {
            val h = size.height * p * 0.72f
            val x = spacing * (i + 0.5f)
            val played = (i + 0.5f) / WAVE_PATTERN.size < progress
            drawLine(
                if (played) playedColor else unplayedColor,
                Offset(x, mid - h / 2),
                Offset(x, mid + h / 2),
                strokeWidth = if (played) 2.5.dp.toPx() else 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

internal fun fmtMs(ms: Long): String {
    val totalSec = ms / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return "%02d:%02d".format(m, s)
}
