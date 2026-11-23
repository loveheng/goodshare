package com.zzh.goodshare.ui.annotation

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextMeasurer
import com.zzh.goodshare.wiring.AnnotationStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 标注常态显示层（annotation_overlay_view.dart 对位；SSOT：behavior/e4-annotation.md §8；
 * 2026-10-06 拍板：标注不再「点进编辑页才可见」）。
 *
 * 只读叠加——加载 AnnotationStore 标注列表并按归一化坐标画在与底图同尺寸的
 * 区域内。编辑画布/导出合成共用同一 paintAnnotations 纯函数（三消费方复用纪律），
 * 所见即所得。无标注（文件不存在）时零渲染（列表滚动零开销）；异步加载失败
 * 兜底空列表（与 AnnotationStore.load 同口径，非阻断 [DEGRADE] 留痕）。
 *
 * 对齐纪律：调用方容器必须与底图**同尺寸满铺**（等比容器 cover=满铺无 letterbox；
 * 或查看器按图宽高比的 AspectRatio 内容盒）——叠加层 matchParentSize 归一化零漂移。
 */
@Composable
fun AnnotationOverlayView(
    itemId: String,
    blockKey: String?,
    modifier: Modifier = Modifier,
) {
    // fontScale=1：标注文字不随系统字号缩放（Flutter TextPainter 实然，e4-annotation §4）
    val d = LocalDensity.current
    val density = androidx.compose.ui.unit.Density(d.density, fontScale = 1f)
    val resolver = LocalFontFamilyResolver.current
    // 直接构造 TextMeasurer（同 ImageAnnotator：fontScale=1 锁定口径）
    val textMeasurer = remember(resolver, density) {
        TextMeasurer(resolver, density, androidx.compose.ui.unit.LayoutDirection.Ltr, 8)
    }
    var list by remember(itemId, blockKey) { mutableStateOf<List<com.zzh.goodshare.core.model.Annotation>?>(null) }
    LaunchedEffect(itemId, blockKey) {
        list = withContext(Dispatchers.IO) {
            runCatching { AnnotationStore.load(itemId, blockKey ?: AnnotationStore.TOP_LEVEL_KEY) }
                .onFailure { android.util.Log.w("AnnotationOverlay", "[DEGRADE] load_failed item=$itemId", it) }
                .getOrDefault(emptyList())
        }
    }
    val annotations = list
    if (annotations.isNullOrEmpty()) return
    Canvas(modifier) {
        paintAnnotations(Size(size.width, size.height), annotations, textMeasurer, d)
    }
}
