package com.zzh.goodshare.ui.components.richtext

import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import ru.noties.jlatexmath.JLatexMathDrawable
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** 数学公式渲染（math_widget.dart 逐字对位；SSOT：docs/design/rich-text-gfm.md 数学章节）。
 *
 *  解析层（Rust 核心）已把数学作为一等公民（InlineMath/MathBlock），本件只负责
 *  「渲染闭环」。**降级铁律**：非法/不支持的 LaTeX 不崩、不丢内容——降级为等宽
 *  源码文字（与 Flutter onErrorFallback 同构）。
 *
 *  PoC 状态（T4.8，2026-11-22）：JLatexMath Android 线 = 评估 §5.1③ 首选
 *  （ru.noties:jlatexmath-android 0.1.0，Maven Central 在架实证）。终判 =
 *  覆盖度抽样对拍 flutter_math_fork 形态 + 渲染时延真机 PoC → 结论回写评估 §5.1③。
 *  真机面 = MathPoCInstrumentedTest（仪器化用例，执行挂 T4.9 走查轮协调时点——
 *  connectedDebugAndroidTest 装机清零教训，lessons【迁移-装机清零】）。
 *  行内数学本轮走降级底线（InlineSpans mathPlaceholder），块级走 JLatexMath——
 *  行内占位尺寸与 drawable 联动须实测后一并升级（报位留痕）。 */
object MathEngine {
    /** PoC 终判开关：false = 恒降级源码（WebView+KaTeX 备选裁决位）。 */
    const val ENABLED = true
}

/** 块级公式：居中 + 超宽横向滚动（短式居中、长式滚动，二者不冲突）；带浅色圆角
 *  容器（阅读态与代码块/引用块同源质感）。 */
@Composable
fun MathBlockView(source: String, base: TextStyle, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radii.sm.dp))
            .background(scheme.surfaceContainerLow)
            .padding(vertical = Insets.sm.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val viewport = maxWidth
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Box(
                    Modifier.widthIn(min = viewport),
                    contentAlignment = Alignment.Center,
                ) {
                    MathContent(source, base, display = true)
                }
            }
        }
    }
}

/** 块级公式内容：JLatexMath 可用即真渲染；非法源码/引擎关 = monospace 源码降级。 */
@Composable
internal fun MathContent(source: String, base: TextStyle, display: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val degrade = @Composable {
        Text(
            source,
            style = base.copy(
                fontFamily = FontFamily.Monospace,
                color = scheme.onSurfaceVariant,
                textDecoration = TextDecoration.None,
            ),
        )
    }
    if (!MathEngine.ENABLED) {
        degrade()
        return
    }
    // fontSize 恒 sp（typography 面）；Unspecified 兜底 16sp（bodyLarge 同档）
    val fontSp = if (base.fontSize.type == androidx.compose.ui.unit.TextUnitType.Sp) base.fontSize else 16.sp
    val textSizePx = with(density) { fontSp.toPx() }
    val drawable = remember(source, textSizePx, scheme.onSurface) {
        // runCatching 保留为防御层（2026-12-16 评审留痕）：jlatexmath 0.1.0 对 frac{ 等
        // 非法源码**静默容错不抛错**（MathPoCInstrumentedTest 实证）——当前库版本下
        // getOrNull() 恒非 null，degrade() 分支实际走不到；但库属外部依赖，未来版本/
        // 极端输入若开始抛错，此分支即真渲染失败的兜底出口（不丢内容不崩，降级铁律）。
        // 非死代码删除对象，是「当前不触发、契约上必要」的防御。
        runCatching {
            JLatexMathDrawable
                .Builder(source)
                .textSize(textSizePx)
                // 恒定暗室：JLatexMath 默认黑字——显式上 onSurface
                .color(scheme.onSurface.toArgb())
                .align(JLatexMathDrawable.ALIGN_CENTER)
                .fitCanvas(true)
                .padding(0)
                .build()
        }.getOrNull()
    }
    if (drawable == null) {
        // 非法/不支持 LaTeX：等宽源码原样显示，不丢内容不抛异常（阅读态零崩溃）
        degrade()
        return
    }
    AndroidView(
        factory = { ctx ->
            ImageView(ctx).apply {
                // 恒定暗室：容器已上底色，drawable 透明背景
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        update = { it.setImageDrawable(drawable) },
    )
}
