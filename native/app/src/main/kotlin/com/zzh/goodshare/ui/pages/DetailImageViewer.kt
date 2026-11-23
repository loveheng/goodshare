package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.request.ImageRequest
import coil.compose.AsyncImage
import com.zzh.goodshare.ui.annotation.AnnotationOverlayView
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 全屏图片查看（showImageFullScreen 对位；SSOT：behavior/e4-detail-types.md §7）：
 *  黑底 + 双指缩放拖移（maxScale 5）+ 点按任意处关闭（全屏浮层必须有可见出口）。
 *  **SizedBox.expand 紧约束对位**：满铺容器（Center 松约束会让图按解码原始尺寸
 *  摆放=屏幕只装中间一块，2026-10-04 真机「图片太大」实录）；解码宽度按屏宽
 *  （cacheWidth=(dpr×屏宽) 统一口径防全分辨率解码内存翻倍）；错误态明说。
 *  InteractiveViewer 对位 = detectTransformGestures + graphicsLayer。
 *
 *  常态标注叠加（e4-annotation §8）：仅 itemId 非空入口叠加（实然=二级图片条目
 *  入口带 itemId/blockKey；media_blocks 行内图/预览不传=纯图照录）——等比容器
 *  （按图宽高比）内叠加层同尺寸归一化零漂移，缩放拖移随内容盒整体变换。 */
@Composable
internal fun ImageFullScreenDialog(
    file: File,
    itemId: String? = null,
    blockKey: String? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screenW = context.resources.displayMetrics.widthPixels
    // 解码宽度 = 屏宽 × dpr（GoodshareImage cacheWidth 口径对位）
    val decodeWidth = (screenW * density.density).toInt()
    var scale by remember { mutableStateOf(1f) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }
    // 图宽高比（叠加等比容器用；仅 itemId 路径需要）
    var ratio by remember(file.path) { mutableStateOf<Float?>(null) }
    LaunchedEffect(file.path) {
        if (itemId == null) return@LaunchedEffect
        ratio = withContext(Dispatchers.IO) {
            runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.path, o)
                if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else null
            }.getOrNull()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    // InteractiveViewer 对位：双指缩放/拖移（maxScale 5）
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                        if (newScale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                        scale = newScale
                    }
                }
                // 点按任意处关闭（单指点按透传；双指缩放被 transform 消费）
                .pointerInput(Unit) {
                    detectTapGestures { onDismiss() }
                },
            contentAlignment = Alignment.Center,
        ) {
            val r = ratio
            if (itemId != null && r != null) {
                // 等比容器（图宽高比）→ cover 即满铺无 letterbox；叠加层同尺寸
                // 归一化零漂移（e4-detail-types §72 纪律）；缩放拖移随内容盒整体变换
                Box(
                    Modifier
                        .aspectRatio(r)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY,
                        ),
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(file).size(decodeWidth).build(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                    AnnotationOverlayView(
                        itemId = itemId,
                        blockKey = blockKey,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(file)
                        .size(decodeWidth)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY,
                        ),
                )
            }
            // 缩放状态提示（scale=1 无；>1 右上角小签——可选层，走查复核）
            if (scale > 1.01f) {
                Text(
                    "×${"%.1f".format(scale)}",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .background(Color.Black.copy(alpha = 0.4f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        // 错误态：图片无法读取 white70（errorBuilder 对位——Coil error 由 Image fallback 处理）
        if (!file.exists()) {
            Text(
                "图片无法读取",
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}
