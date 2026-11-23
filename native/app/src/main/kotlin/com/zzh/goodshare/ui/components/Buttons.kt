package com.zzh.goodshare.ui.components

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.PressedPrimary
import com.zzh.goodshare.ui.theme.Radii

/**
 * 按压反馈分级收口（ui-design §6 / behavior/e4-theme-components.md §2）：反馈发生在
 * **内容本身**上，禁面积型反馈（M3 半透明状态层叠暗色底即「灰泥」）。
 * ①图标钮=图标提亮（onSurfaceVariant→onSurface，按下=「激活」暗示，橘红语义不被稀释）；
 * ②CTA=底色实色加深一档（primary→#E04F1A，禁罩）；③文字钮=文字实色加深。
 * 水波纹全局关闭（GoodshareTheme NoIndication），按钮 overlay 恒透明；
 * 非按下态回落 M3 默认（selected 橘红不丢）。
 * **形态收口（去胶囊硬约束）**：全部按钮 lg16 大圆角矩形——M3 默认 shape=胶囊，禁漏出。
 */

/** 按压态收集（三钮共用；interactionSource 外部可注入以联动语义/触感）。 */
@Composable
private fun rememberPressed(): Pair<MutableInteractionSource, Boolean> {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    return source to pressed
}

/** 主 CTA（FilledButton 对位）：按下底色加深一档实色，无 overlay。 */
@Composable
fun GoodshareFilledButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val (source, pressed) = rememberPressed()
    val src = interactionSource ?: source
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        interactionSource = src,
        shape = RoundedCornerShape(Radii.lg.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (pressed) PressedPrimary else MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        content = content,
    )
}

/** 危险确认钮（confirmDialog danger 档对位）：error/onError 配色。 */
@Composable
fun GoodshareDangerButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(Radii.lg.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
        content = content,
    )
}

/** 描边钮（OutlinedButton 对位）：按下文字加深一档，无 overlay。 */
@Composable
fun GoodshareOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val (source, pressed) = rememberPressed()
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        interactionSource = source,
        shape = RoundedCornerShape(Radii.lg.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (pressed) PressedPrimary else MaterialTheme.colorScheme.primary,
        ),
        content = content,
    )
}

/** 文字钮（TextButton 对位）：按下文字加深一档，无 overlay。 */
@Composable
fun GoodshareTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val (source, pressed) = rememberPressed()
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        interactionSource = source,
        shape = RoundedCornerShape(Radii.lg.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (pressed) PressedPrimary else MaterialTheme.colorScheme.primary,
        ),
        content = content,
    )
}

/** tonal 小按钮（toast error 档行动点对位：暗底上文字按钮易被当正文）。 */
@Composable
fun GoodshareTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(Radii.lg.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        content = content,
    )
}

/** 图标钮（IconButton 对位）：默认 onSurfaceVariant，按下提亮 onSurface，无 overlay。 */
@Composable
fun GoodshareIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable () -> Unit,
) {
    val (source, pressed) = rememberPressed()
    IconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        interactionSource = source,
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = if (pressed) MaterialTheme.colorScheme.onSurface else tint,
        ),
        content = content,
    )
}

/**
 * 触感档承载（ui-design §6.0 触感映射表：轻确认=LIGHT / 成功落库=MEDIUM / 危险通过=HEAVY；
 * 误触不走震动=取消/关闭/返回一律不调）。Android 平台算子映射：
 * LIGHT→KEYBOARD_TAP、MEDIUM→LONG_PRESS、HEAVY→CONFIRM（API 30+，minSdk 34 恒可用）。
 */
enum class HapticTier { LIGHT, MEDIUM, HEAVY }

fun performHaptic(view: View, tier: HapticTier) {
    val constant = when (tier) {
        HapticTier.LIGHT -> HapticFeedbackConstants.KEYBOARD_TAP
        HapticTier.MEDIUM -> HapticFeedbackConstants.LONG_PRESS
        HapticTier.HEAVY -> HapticFeedbackConstants.CONFIRM
    }
    view.performHapticFeedback(constant)
}
