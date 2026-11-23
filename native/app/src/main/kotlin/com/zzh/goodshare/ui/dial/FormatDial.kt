package com.zzh.goodshare.ui.dial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.dp

/** 闭合原因分级（V11 质感层 2026-10-04 拍板）：timeout=失焦/回撤 400ms 柔和收缩；
 *  keyPressed=打字 80ms 极速淡出（指尖触键菜单即灭不挡候选框）；selected=选中生效退场。 */
enum class DialDismiss { TIMEOUT, KEY_PRESSED, SELECTED }

/** 三级叶子项 / 内环分类项（零业务语义：菜单经 [DialSpec] 注入，缺省=默认转盘）。 */
data class DialLeaf(val label: String, val angleWeight: Float = 1f)

data class DialCategory(
    val label: String,
    val leaves: List<DialLeaf> = emptyList(),
    val disabled: Boolean = false,
    val angleWeight: Float = 1f,
) {
    val hasLeaves get() = leaves.isNotEmpty()
}

/** 默认菜单（业界通俗标识拍板：H=标题层级、Aa=正文、BIU=行内；中文二字 36dp 环宽局促）。 */
val defaultDialCategories = listOf(
    DialCategory("H", listOf(DialLeaf("H1"), DialLeaf("H2"))),
    DialCategory("Aa"),
    DialCategory("BIU", listOf(DialLeaf("B"), DialLeaf("I"), DialLeaf("U"))),
)

/** 手感配置（DialFeel 默认值逐字：反悔停留 1500ms 由 1s 放慢/退场 400ms 由 200ms 放慢/
 *  错峰 80ms/磁吸 6°；曲线升格 easeInCubic=由快变慢体面收拢）。 */
data class DialFeel(
    val leafDwellMs: Int = 1500,
    val leafDwellEnabled: Boolean = true,
    val hysteresis: Float = DIAL_SECT_HYSTERESIS,
    val enterMs: Int = 180,
    val exitSoftMs: Int = 400,
    val exitInstantMs: Int = 80,
    val staggerMs: Int = 80,
    val commitPulse: Boolean = true,
)

data class DialSpec(val categories: List<DialCategory> = defaultDialCategories, val feel: DialFeel = DialFeel())

/** 径向格式转盘面板（展开态双环扇形 + 内整圆 hub，不含一级圆钮——展开期 hub 即格式
 *  按钮本体）。三态状态机：根态 → 三级态（内外两环同显——真机拍板）→ 反悔停留。
 *  **打断=强确认（10-05 真机事故教训）**：宿主 closing 置位（打字 keyPressed/失焦
 *  timeout）→ 先落地挂起选择再退场，绝不作废——「选完立刻打字」高频流静默丢提交
 *  =真机实证事故；post-frame 落地对位源实现（宿主正处重组期，反向回调触发 during-
 *  composition 断言）。
 *  零业务语义（[T4.11] 裁决 A：组件库镜像不挂载为格式入口——格式入口=引导层）：
 *  菜单/几何/手感经 [DialSpec] 注入，选中语义归宿主 onCategorySelect/onLeafSelect。 */
@Composable
fun FormatDial(
    onCategorySelect: (Int) -> Unit,
    onLeafSelect: (Int, Int) -> Unit,
    onDismiss: (DialDismiss) -> Unit,
    modifier: Modifier = Modifier,
    spec: DialSpec = DialSpec(),
    onExitDone: () -> Unit = {},
    currentLabel: String = "Aa",
    hubLit: Boolean = false,
    disabledCategories: Set<Int> = emptySet(),
    appliedInner: Set<Int> = emptySet(),
    side: DialSide = DialSide.UP_LEFT,
    closing: DialDismiss? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val feel = spec.feel
    val st = remember { DialGestureState() }
    val enter = remember { Animatable(0.7f) } // 环带生长 0.7→1.0（hub 恒定不缩放——真机实证）
    val exit = remember { Animatable(1f) } // 1→0 淡出（easeInCubic 由快变慢体面收拢）
    val dwell = remember { Animatable(0f) } // 反悔倒计时弧（hub 外缘顺时针填充）
    val leavesIn = remember { Animatable(0f) } // 叶子环错峰入场（水波纹由内向外）

    LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(feel.enterMs, easing = CubicBezierEasing(0.2f, 0.8f, 0.4f, 1f)))
    }
    fun commitPending(notifyDismiss: Boolean) {
        val pl = st.pendingLeaf
        val pc = st.pendingCat
        st.pendingLeaf = null
        st.pendingCat = null
        if (pl != null && st.stageCat != null) {
            onLeafSelect(st.stageCat!!, pl)
            if (notifyDismiss) onDismiss(DialDismiss.SELECTED)
        } else if (pc != null) {
            onCategorySelect(pc)
            if (notifyDismiss) onDismiss(DialDismiss.SELECTED)
        }
    }
    // 宿主分级闭合：打断反悔窗口=强确认——先落地挂起选择再退场，绝不作废
    LaunchedEffect(closing) {
        if (closing != null && !st.exiting) {
            if (st.pendingLeaf != null || st.pendingCat != null) {
                commitPending(notifyDismiss = false)
            } else {
                dwell.stop()
            }
            st.exiting = true
            val dur = if (closing == DialDismiss.KEY_PRESSED) feel.exitInstantMs else feel.exitSoftMs
            exit.animateTo(0f, tween(dur, easing = CubicBezierEasing(0.6f, 0f, 0.9f, 0.4f)))
            st.stageCat = null; st.innerHighlight = null; st.leafHighlight = null
            onExitDone()
        }
    }
    // 反悔倒计时走完自动提交并按 selected 闭合
    LaunchedEffect(st.pendingLeaf, st.pendingCat) {
        if (st.pendingLeaf != null || st.pendingCat != null) {
            dwell.snapTo(0f)
            dwell.animateTo(1f, tween(feel.leafDwellMs, easing = LinearEasing))
            commitPending(notifyDismiss = true)
        }
    }
    // 叶子环错峰入场（换类/入三级时重放：延迟 stagger + 生长淡入）
    LaunchedEffect(st.stageCat) {
        if (st.stageCat != null) {
            leavesIn.snapTo(0f)
            kotlinx.coroutines.delay(feel.staggerMs.toLong())
            leavesIn.animateTo(1f, tween(feel.enterMs, easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)))
        }
    }

    val panelSize = dialPanelSize()
    Box(
        modifier
            .size(panelSize.x.dp, panelSize.y.dp)
            .dialGestures(
                st, spec, side, panelSize,
                commitPending = { commitPending(true) },
                onDismiss = onDismiss,
                onCategorySelect = onCategorySelect,
                onLeafSelect = onLeafSelect,
                switchCategory = { idx ->
                    st.stageCat = idx
                    st.innerHighlight = idx
                    st.leafHighlight = null
                    st.pendingLeaf = null
                },
            ),
    ) {
        Canvas(Modifier.size(panelSize.x.dp, panelSize.y.dp)) {
            val anchor = dialAnchorInPanel(panelSize, side)
            val alpha = if (st.exiting) exit.value else enter.value.coerceAtMost(1f)
            drawCircle(if (hubLit) scheme.primaryContainer else scheme.surfaceContainerHigh, DIAL_HUB_RADIUS, Offset(anchor.x, anchor.y))
            drawCircle(if (hubLit) scheme.primary else scheme.outlineVariant, DIAL_HUB_RADIUS, Offset(anchor.x, anchor.y), style = Stroke(1f))
            if (st.pendingLeaf != null || st.pendingCat != null) {
                drawArc(
                    scheme.primary, -90f, 360f * dwell.value, false,
                    topLeft = Offset(anchor.x - DIAL_HUB_RADIUS - 3, anchor.y - DIAL_HUB_RADIUS - 3),
                    size = Size((DIAL_HUB_RADIUS + 3) * 2, (DIAL_HUB_RADIUS + 3) * 2),
                    style = Stroke(3f, cap = StrokeCap.Round),
                )
            }
            val scaleM = if (side.mirrorX) -1f else 1f
            val scaleY = if (side.mirrorY) -1f else 1f
            scale(scaleM, scaleY, pivot = Offset(anchor.x, anchor.y)) {
                // 入场半径生长 0.7→1.0，hub 恒定不缩放（整面板缩放会膨胀挤占 L2——真机实证）
                scale(0.7f + 0.3f * enter.value, 0.7f + 0.3f * enter.value, pivot = Offset(anchor.x, anchor.y)) {
                    drawRing(anchor, spec.categories.map { it.angleWeight }, DIAL_INNER_RADIUS, DIAL_OUTER_RADIUS, st.innerHighlight, disabledCats(spec, disabledCategories), st.stageCat != null, scheme, alpha)
                    if (st.stageCat != null) {
                        val leafScale = 0.85f + 0.15f * leavesIn.value
                        drawRing(anchor, spec.categories[st.stageCat!!].leaves.map { it.angleWeight }, DIAL_OUTER_RADIUS * leafScale, DIAL_LEAF_OUTER_RADIUS * leafScale, st.leafHighlight, emptySet(), false, scheme, alpha * leavesIn.value)
                    }
                }
            }
        }
        DialSectorLabels(spec, st, side, panelSize, currentLabel, hubLit, appliedInner, disabledCategories, scheme, leavesIn.value, exiting = st.exiting, exitAlpha = exit.value)
    }
}
