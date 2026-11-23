package com.zzh.goodshare.ui.components

import coil.request.ImageRequest
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/**
 * 品牌符号资产（behavior §3.8 逐字对位）。
 *
 * - 鹦鹉螺 = 唯一品牌符号兼 app 启动图标（用户供 SVG，色板已在资产层重映射进主题槽位、
 *   白底已删——源图彩色不落一色进代码；装饰不走橘红）；
 * - 三环绳结 = **插画**非品牌 glyph（序号已剔除、方向箭头保留——用户拍板），挂工作区创建页；
 * - 中国结形态禁用于 logo/品牌（盘长结撞联通商标——硬约束非审美）。
 */

/**
 * 图片装载器 = GoodshareApplication.newImageLoader 全局单例（SVG 解码 + 100MB 水位，
 * T4.2 落装；AsyncImage 无显式 loader 时经 coil 单例取用——imageCache 100MB/500 张
 * 对位，Coil 字节上限承载，条目数上限无平台对应，字节 LRU 等效防泄漏）。
 */

/** 鹦鹉螺品牌 glyph：「贝」押「拾贝」题眼，螺旋分室暗合「散落碎片长出秩序」。 */
@Composable
fun NautilusGlyph(size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(context)
            .data("file:///android_asset/glyphs/nautilus.svg")
            .build(),
        contentDescription = null, // 装饰性品牌符号
        modifier = modifier.size(size),
    )
}

/** 三环绳结插画（挂工作区创建页顶，与品牌 glyph 同档 96dp）。 */
@Composable
fun KnotIllustration(height: Dp = 96.dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(context)
            .data("file:///android_asset/glyphs/knot_diagram.png")
            .build(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
        modifier = modifier.height(height),
    )
}
