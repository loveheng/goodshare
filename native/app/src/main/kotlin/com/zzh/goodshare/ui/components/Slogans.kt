package com.zzh.goodshare.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** 文青风口号落点键：对应四个界面，远端配置 `config.slogans` 的 map key。 */
object SloganKeys {
    const val SPLASH = "splash"
    const val EMPTY = "empty"
    const val ABOUT = "about"
    const val DETAIL_FOOTER = "detailFooter"
}

/** 本地默认口号（产品文案基线）：离线 / 远端未下发该 key 时回退使用；远端可部分覆盖。 */
val kDefaultSlogans: Map<String, String> = mapOf(
    SloganKeys.SPLASH to "收下微小的喜欢，等待被需要的瞬间。",
    SloganKeys.EMPTY to "把零碎的喜欢收进口袋，在需要的时候开成花。",
    SloganKeys.ABOUT to "时间会模糊记忆，但你的喜好，一直在这里安放。",
    SloganKeys.DETAIL_FOOTER to "未必次次有用，但每次想起，它都在这里等回应。",
)

/** 取某落点的口号文本：远端 `config.slogans[key]` 优先，缺省回退本地默认值。 */
fun sloganFor(key: String, remote: Map<String, String>? = null): String {
    val fromRemote = remote?.get(key)
    if (!fromRemote.isNullOrEmpty()) return fromRemote
    return kDefaultSlogans[key] ?: ""
}

/**
 * 文青风排版：系统衬线兜底（FontFamily.Serif，零体积不捆绑）+ Light 字重 + 1.5 字间距 +
 * 1.7 行高 + onSurfaceVariant 文字色。字号映射 textTheme 双档（large=titleMedium /
 * small=bodyMedium），随系统文字缩放自动缩放，**不写裸 fontSize 字面量**（架构 R7）。
 */
@Composable
fun poeticTextStyle(large: Boolean = true, letterSpacing: TextUnit = 1.5.sp): TextStyle {
    val base = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    return base.copy(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.W300,
        letterSpacing = letterSpacing,
        lineHeight = (base.fontSize.value * 1.7f).sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 文青风口号文本组件（统一排版，避免各页面写散样式）。 */
@Composable
fun PoeticText(
    text: String,
    modifier: Modifier = Modifier,
    large: Boolean = true,
    letterSpacing: TextUnit = 1.5.sp,
    align: TextAlign? = null,
) {
    Text(
        text,
        modifier = modifier,
        textAlign = align,
        style = poeticTextStyle(large, letterSpacing),
    )
}
