package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.MediaPaths

/** 行内视频：封面提帧卡 16:9 + label 左下角；行内不常驻播放器——点按进全屏浮层。 */
@Composable
fun InlineMediaVideo(block: RichBlock.VideoBlock, modifier: Modifier = Modifier, onOpen: (String, String?, String?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(Radii.lg.dp))
            .background(scheme.surfaceContainerHigh)
            .clickable { onOpen(block.url, block.label.ifEmpty { null }, "local://${block.url}") },
    ) {
        val frame = remember(block.url) { com.zzh.goodshare.ui.composer.loadVideoFrame(MediaPaths.resolveLocalMediaSrc(block.url)) }
        if (frame != null) {
            androidx.compose.foundation.Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
        }
        Icon(
            Icons.Filled.PlayCircle,
            contentDescription = null,
            tint = scheme.onSurface,
            modifier = Modifier.align(Alignment.Center).height(48.dp).width(48.dp),
        )
        if (block.label.isNotEmpty()) {
            Text(
                block.label,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = scheme.onSurface,
                    shadow = Shadow(blurRadius = 6f, color = Color.Black.copy(alpha = 0.54f)),
                ),
                modifier = Modifier.align(Alignment.BottomStart).padding(Insets.md.dp),
            )
        }
    }
}
