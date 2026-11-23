package com.zzh.goodshare.ui.blocks

import androidx.compose.runtime.Composable
import com.zzh.goodshare.core.ai.BlockKind
import com.zzh.goodshare.core.data.BlockArtifactKind

/** 长按唤出请求（LocalMediaBlockActions 回调载荷；preview=块已渲染形态）。 */
data class OpenBlockRequest(
    val kind: BlockKind,
    val blockKey: String,
    val anchorLabel: String?,
    val preview: @Composable () -> Unit,
)

/** 跳帧/全屏播放源解析（§2.7 顶级统一：'item' 用条目 rawFilePath；行内块剥前缀）。 */
fun playbackSrc(blockKey: String, item: com.zzh.goodshare.core.model.InboxItem): String {
    if (blockKey == BlockArtifactKind.TOP_LEVEL_KEY) {
        return item.rawFilePath ?: blockKey
    }
    return if (blockKey.startsWith("local://")) blockKey.substring("local://".length) else blockKey
}
