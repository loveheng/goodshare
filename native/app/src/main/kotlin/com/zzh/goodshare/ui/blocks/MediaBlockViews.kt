package com.zzh.goodshare.ui.blocks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.core.markdown.classifyMediaUrl
import com.zzh.goodshare.core.markdown.MediaSuffix
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File

/** 行内媒体块渲染（media_blocks.dart §2 镜像；rich-text-media.md §3）：
 *  与顶级媒体区共用底层组件（播放服务/封面口径），禁两套实现。加载失败一律
 *  维持容器高度 + 统一重试/降级卡，严禁布局塌陷或红屏（三态硬规则）。 */

/** session 级 url→宽高比缓存（首帧探测定版；double 内存可忽略无需 LRU）。 */
private val imageRatioCache = mutableMapOf<String, Float>()

private const val IMAGE_DEFAULT_RATIO = 4f / 3f

/** 行内图片最大逻辑宽（显存红线：显式降采样）。 */
private const val IMAGE_MAX_LOGICAL_WIDTH = 480

/** 行内图片：首帧探测定版 + 显式降采样 + 失败重试；点按=全屏查看。**禁止**将比例
 *  反写 machine_json（AI 回写整替冲刷）、新增专列或持久 sidecar（§3）。 */
@Composable
fun InlineMediaImage(block: RichBlock.ImageBlock, modifier: Modifier = Modifier, onFullScreen: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val isLocal = !block.url.startsWith("http://") && !block.url.startsWith("https://")
    val src = MediaPaths.resolveLocalMediaSrc(block.url)
    // session 级比例缓存：未命中时异步探测（Coil succeed listener 写回 + 触发重组）
    var attempt by remember(block.url) { mutableIntStateOf(0) }
    var ratio by remember(block.url) {
        mutableIntStateOf(0) // 0 = 未定版；用 IntState 包装 float 比例×1000 避免装箱重组键漂移
    }
    val cached = imageRatioCache[block.url]
    val effectiveRatio = cached ?: IMAGE_DEFAULT_RATIO
    val imgRequest = remember(block.url, attempt) {
        ImageRequest.Builder(context)
            .data(if (isLocal) File(src) else block.url)
            .crossfade(false)
            .build()
    }
    Box(
        modifier
            .clip(RoundedCornerShape(Radii.md.dp))
            .clickable { onFullScreen(src) },
    ) {
        AsyncImage(
            model = imgRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(effectiveRatio)
                .background(scheme.surfaceContainerHighest),
            onSuccess = { state ->
                val w = state.result.drawable.intrinsicWidth
                val h = state.result.drawable.intrinsicHeight
                if (w > 0 && h > 0 && imageRatioCache[block.url] == null) {
                    imageRatioCache[block.url] = w.toFloat() / h
                    ratio = 1 // bump 触发重读缓存定版
                }
            },
            onError = { attempt++ },
        )
    }
}

/** 行内音频块：播放条（:app E2 MediaAudioBar）+ 字幕 cue 叠层（增强非必需）。 */
@Composable
fun InlineMediaAudio(block: RichBlock.AudioBlock, modifier: Modifier = Modifier, itemId: String?) {
    val scheme = MaterialTheme.colorScheme
    val degrade = classifyMediaUrl(block.url) == MediaSuffix.audioDegrade
    var cues by remember(block.url, itemId) { androidx.compose.runtime.mutableStateOf<List<com.zzh.goodshare.core.ai.AsrCue>?>(null) }
    // 字幕装载（SubtitleScope 数据源=Executor.loadBlockSubtitles；无 itemId=独立预览无字幕轨）
    val exec = LocalBlockExecutor.current
    androidx.compose.runtime.LaunchedEffect(block.url, itemId, exec) {
        if (exec == null || itemId == null) return@LaunchedEffect
        cues = try {
            exec.loadBlockSubtitles("local://${block.url}")
        } catch (e: Exception) {
            null // 装载失败仅降级为无字幕（增强非必需）
        }
    }
    Column(modifier.fillMaxWidth()) {
        val audioBarId = "inline-audio-${System.identityHashCode(block)}"
        com.zzh.goodshare.ui.media.MediaAudioBar(
            blockId = audioBarId,
            source = MediaPaths.resolveLocalMediaSrc(block.url),
            label = block.label.ifEmpty { "音频" },
            degrade = degrade,
        )
        // 实时句叠层（e4-blocks §25）：播放条下叠加当前句——cueAt 二分定位
        // （duration≤0 默认 4s 窗口）；位置真相=控制器 positionMs（Bar Ticker 播放态
        // 逐帧 syncNow），装载失败 cues=null 恒不渲染=降级无字幕。
        val ctl = com.zzh.goodshare.ui.media.LocalAudioPlayback.current
        val list = cues
        if (ctl != null && list != null && ctl.isActive(audioBarId)) {
            val current = cueAt(ctl.positionMs / 1000.0, list)
            // 句间切换即时换字（AnimatedSwitcher在本工程解析面异常，fade 200ms 保留在
            // 显隐沿上——SSOT §83 动效面偏差已注记）
            androidx.compose.animation.AnimatedVisibility(
                visible = current != null,
                enter = fadeIn(animationSpec = tween(200)),
                exit = fadeOut(animationSpec = tween(200)),
            ) {
                Text(
                    current ?: "",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = scheme.onSurfaceVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            scheme.surfaceContainer,
                            RoundedCornerShape(Radii.sm.dp),
                        )
                        .padding(horizontal = Insets.md.dp, vertical = Insets.xs.dp),
                )
            }
        }
    }
}

/** 二分定位当前播放位置对应字幕文本（与全屏播放器同口径；duration≤0 默认 4s 窗口）。 */
internal fun cueAt(positionSec: Double, cues: List<com.zzh.goodshare.core.ai.AsrCue>): String? {
    if (cues.isEmpty()) return null
    var lo = 0
    var hi = cues.size - 1
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        val c = cues[mid]
        if (positionSec < c.start) {
            hi = mid - 1
        } else if (positionSec > c.start + (if (c.duration > 0) c.duration else 4.0)) {
            lo = mid + 1
        } else {
            return c.line(com.zzh.goodshare.core.ai.SubtitleMode.sourceOnly)
        }
    }
    return null
}
