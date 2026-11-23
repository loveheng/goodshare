package com.zzh.goodshare.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.zzh.goodshare.core.ai.PaletteReconstructor
import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 类型→图标（ContentCard 卡面语言）。 */
fun typeIconOf(type: String): ImageVector = when (type) {
    InboxItem.TYPE_URL -> Icons.Outlined.Link
    InboxItem.TYPE_IMAGE -> Icons.Outlined.Image
    InboxItem.TYPE_VIDEO -> Icons.Outlined.Movie
    InboxItem.TYPE_AUDIO -> Icons.Filled.Audiotrack
    InboxItem.TYPE_CHATLOG -> Icons.Outlined.Forum
    InboxItem.TYPE_DOCUMENT -> Icons.Outlined.InsertDriveFile
    else -> Icons.Outlined.Notes
}

/** 类型→中文标签。 */
fun typeLabelOf(type: String): String = when (type) {
    InboxItem.TYPE_NOTE -> "便签"
    InboxItem.TYPE_URL -> "链接"
    InboxItem.TYPE_IMAGE -> "图片"
    InboxItem.TYPE_VIDEO -> "视频"
    InboxItem.TYPE_AUDIO -> "音频"
    InboxItem.TYPE_CHATLOG -> "聊天"
    InboxItem.TYPE_DOCUMENT -> "文档"
    else -> type
}

/**
 * 卡顶媒体区三分支：①图片条目真图铺卡顶（不限高，瀑布流按比例错落；解码前铺主色零跳动；
 * 限解码宽 1080）；②note 正文首个行内媒体块真图/视频封面（4:3，视频中央 play 覆盖），
 * 失败回落图标头；③其余 72dp 矮图标头。resolver 缺席（T4.2 未接线）回落图标头。
 */
@Composable
internal fun MediaRegion(item: InboxItem, resolver: MediaPathResolver?) {
    if (item.isImage && item.hasAttachment) {
        val file = resolver?.resolve(item.rawFilePath!!)
        if (file != null) {
            val context = LocalContext.current
            AsyncImage(
                model = ImageRequest.Builder(context).data(file).size(1080).build(),
                contentDescription = null,
                placeholder = ColorPainter(paletteColorOf(item) ?: MaterialTheme.colorScheme.surfaceContainerHigh),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .clipTopCardMedia(),
            )
            return
        }
        IconHeader(item)
        return
    }
    // note 行内媒体块：首个图片块真图 / 视频块封面帧（列表路径同步解析，
    // 开销与预览剥壳同量级——Flutter 同款口径）；音频不进卡面
    val media = remember(item.bodyText) { RichTextNative.firstInlineMedia(item.bodyText) }
    if (media != null) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clipTopCardMedia(),
        ) {
            val file = resolver?.resolve(media.url)
            if (media.isVideo) {
                if (file != null) {
                    VideoCover(file, Modifier.fillMaxSize())
                    Icon(
                        Icons.Filled.PlayCircle,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.Center).size(48.dp),
                    )
                } else {
                    IconHeader(item)
                }
            } else if (file != null) {
                val context = LocalContext.current
                AsyncImage(
                    model = ImageRequest.Builder(context).data(file).size(1080).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                IconHeader(item)
            }
        }
        return
    }
    IconHeader(item)
}

/** 72dp 矮图标头（与其余媒体形态形成节奏差）。 */
@Composable
private fun IconHeader(item: InboxItem) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(72.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            typeIconOf(item.itemType),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(32.dp),
        )
    }
}

/** V3 主色调占位：解码完成前先铺主色，配合比例占位零跳动（machine_json 主色提取）。 */
private fun paletteColorOf(item: InboxItem): Color? =
    PaletteReconstructor.colorFromMachineJson(item.machineJson)?.let { Color(it) }

/** 卡顶媒体区顶角 md12 裁切。 */
private fun Modifier.clipTopCardMedia(): Modifier = this.clip(
    RoundedCornerShape(topStart = Radii.md.dp, topEnd = Radii.md.dp),
)

/** 视频封面帧（MediaMetadataRetriever 首帧；失败回落图标头——与顶级媒体三态同口径）。 */
@Composable
private fun VideoCover(file: File, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}
