package com.zzh.goodshare.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * mymind 视觉基准主题（ui-design §2.1，2026-09-30 拍板；behavior/e4-theme-components.md §2 逐字照录）。
 *
 * 恒定暗色 + 三阶色阶分层（底/卡/浮）+ 单一橘红强调色。dynamic_color / 明暗跟随已废弃，
 * 亮色模式不做。色槽全量 override，M3 seed 派生色不再露出。
 *
 * 主题唯一出口：全页面只准走 `MaterialTheme.colorScheme` 语义槽位，禁止私藏色值——
 * 将来加新主题 = 复制 [MymindColors] 改名换值，一处生效全 App。
 */

/** CTA 按压加深一档实色（primary 深一档；Filled/Outlined/Text 三态同值，禁半透明罩）。 */
val PressedPrimary = Color(0xFFE04F1A)

/** 色值逐字照录（main.dart _mymindTheme 对位）。四个 M3 默认漏色陷阱均显式覆写：
 *  outlineVariant（薰衣草白边）、secondaryContainer（紫灰撞色）、errorContainer（粉底粉字）。 */
private val MymindColors: ColorScheme = darkColorScheme(
    primary = Color(0xFFFF5A1E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF3D1D0E),
    onPrimaryContainer = Color(0xFFFFB59A),
    secondary = Color(0xFFFF5A1E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF3D1D0E),
    onSecondaryContainer = Color(0xFFFFB59A),
    background = Color(0xFF15171E),
    onBackground = Color(0xFFE8E4DC),
    surface = Color(0xFF15171E),
    onSurface = Color(0xFFE8E4DC),
    surfaceVariant = Color(0xFF242833),
    onSurfaceVariant = Color(0xFF9BA0AC),
    surfaceContainerLowest = Color(0xFF101218),
    surfaceContainerLow = Color(0xFF1C1F27),
    surfaceContainer = Color(0xFF1C1F27),
    surfaceContainerHigh = Color(0xFF242833),
    surfaceContainerHighest = Color(0xFF2A2F3B),
    outline = Color(0xFF3A3F4C),
    outlineVariant = Color(0xFF474D5C),
    error = Color(0xFFFF5370),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF43111E),
    onErrorContainer = Color(0xFFFFB3C0),
    // 色阶分层代替海拔（ui-design §2.1）：tonal elevation 不做色相偏移。
    surfaceTint = Color(0xFF15171E),
    // 补全档（Flutter 侧未覆写、组件未消费；给中性值防 M3 紫漏出）。
    tertiary = Color(0xFFFF5A1E),
    onTertiary = Color(0xFFFFFFFF),
)

/** 圆角刻度映射 M3 Shapes（Radii.sm→extraSmall … Radii.xl→large/extraLarge）。 */
private val MymindShapes = Shapes(
    extraSmall = RoundedCornerShape(Radii.sm.dp),
    small = RoundedCornerShape(Radii.md.dp),
    medium = RoundedCornerShape(Radii.lg.dp),
    large = RoundedCornerShape(Radii.xl.dp),
    extraLarge = RoundedCornerShape(Radii.xl.dp),
)

/** 无视觉反馈 Indication（水波纹全局关闭对位 splashFactory=NoSplash；零绘制承载）。 */
private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = NoIndicationNode()
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = -1234
}

private class NoIndicationNode : androidx.compose.ui.Modifier.Node()

/**
 * 全局主题入口：恒定暗色 + 去水波纹 + 文字缩放钳制。
 *
 * - LocalIndication 提供 NoIndication：按压反馈分级由内容自身承载（Buttons.kt）；
 *   需要 highlight 的卡片/列表显式传 `ripple()`（对位「卡片/列表按压保留默认 highlight」）。
 * - 文字缩放钳制 1.0~1.5（MaterialApp.builder 层对位）：漏实现 = 系统特大字号布局炸裂。
 */
@Composable
fun GoodshareTheme(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val clamped = Density(density.density, fontScale = density.fontScale.coerceIn(1f, 1.5f))
    CompositionLocalProvider(LocalDensity provides clamped) {
        CompositionLocalProvider(LocalIndication provides NoIndication) {
            MaterialTheme(
                colorScheme = MymindColors,
                shapes = MymindShapes,
                content = content,
            )
        }
    }
}

/** Chip 家族共享取色（去胶囊收口：深色无边框、选中即橘红；单次调用含选中/未选双态，
 *  shape 由调用点传 md12）。 */
@Composable
fun goodshareFilterChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** NavigationBarItem 共享取色（选中指示器透明化：选中=图标+文字橘红，无底板）。 */
@Composable
fun goodshareNavigationBarItemColors() = NavigationBarItemDefaults.colors(
    indicatorColor = Color.Transparent,
    selectedIconColor = MaterialTheme.colorScheme.primary,
    selectedTextColor = MaterialTheme.colorScheme.primary,
    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
)
