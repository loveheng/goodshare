package com.zzh.goodshare.ui.dial

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/** 转盘手势状态（三态机可变面：根态/三级态/反悔停留互斥挂起）。 */
class DialGestureState {
    var stageCat by mutableStateOf<Int?>(null) // null=根态；非 null=当前三级态分类 index
    var innerHighlight by mutableStateOf<Int?>(null)
    var leafHighlight by mutableStateOf<Int?>(null)
    var pendingLeaf by mutableStateOf<Int?>(null)
    var pendingCat by mutableStateOf<Int?>(null)
    var dragging by mutableStateOf(false)
    var exiting by mutableStateOf(false)
    var doubleTapCommit by mutableStateOf(false)

    val inLeaves: Boolean get() = stageCat != null
}

/** 转盘手势状态机（pointer down/move/up；_onDown/_onMove/_onUp 逐段镜像）：
 *  down（退场期不吃手势；双击加速判定=反悔窗内再按同项；否则清挂起=反悔+高亮设置）→
 *  move（三级态 r<14 回根；根态=高亮+越外缘+fanout 无需抬手扇出三级〔仅 hasLeaves 且
 *  非禁用〕；三级态=外环优先、无叶子命中内环跟随——滑到直选类收外环回根、滑到别的类
 *  联动即时换装）→ up（死区松手：根态收合 onDismiss(TIMEOUT)、三级回根；扇外空选收合；
 *  直选类=leafDwellEnabled?挂起:立即提交；叶子=armDwell；双击同项立即提交；点按 L2
 *  分类切类联动/原类重按保持展开；置灰类不响应保持展开）。 */
internal fun Modifier.dialGestures(
    st: DialGestureState,
    spec: DialSpec,
    side: DialSide,
    panelSize: Vec,
    commitPending: () -> Unit,
    onDismiss: (DialDismiss) -> Unit,
    onCategorySelect: (Int) -> Unit,
    onLeafSelect: (Int, Int) -> Unit,
    switchCategory: (Int) -> Unit,
): Modifier = pointerInput(spec, side) {
    val innerWeights = spec.categories.map { it.angleWeight }
    fun leafWeights() = st.stageCat?.let { spec.categories[it].leaves.map { l -> l.angleWeight } } ?: emptyList()
    fun catDisabled(i: Int) = spec.categories[i].disabled
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent()
            val anchor = dialAnchorInPanel(panelSize, side)
            val p = Vec(ev.changes.first().position.x, ev.changes.first().position.y)
            when (ev.type) {
                PointerEventType.Press -> {
                    if (st.exiting) continue
                    val inner = dialHitRingWeighted(p, anchor, side, innerWeights)
                    val leaf = if (st.inLeaves) dialHitRingWeighted(p, anchor, side, leafWeights(), DIAL_OUTER_RADIUS, DIAL_LEAF_OUTER_RADIUS) else null
                    val sameLeaf = st.pendingLeaf != null && st.inLeaves && leaf == st.pendingLeaf
                    val sameCat = st.pendingCat != null && !st.inLeaves && inner == st.pendingCat
                    if (sameLeaf || sameCat) {
                        st.doubleTapCommit = true // 双击加速：反悔窗内再按同项跳过等待
                    } else {
                        st.doubleTapCommit = false
                        st.pendingLeaf = null // 反悔窗口内再按压=反悔（改选/放弃）
                        st.pendingCat = null
                        if (!st.inLeaves) st.innerHighlight = inner
                        else if (leaf != null) st.leafHighlight = leaf else st.innerHighlight = inner
                    }
                    st.dragging = true
                }
                PointerEventType.Move -> {
                    if (!st.dragging || st.exiting) continue
                    val r = (p - anchor).distance()
                    if (st.inLeaves && r < DIAL_BACK_RADIUS) {
                        st.stageCat = null; st.innerHighlight = null; st.leafHighlight = null
                        st.pendingLeaf = null; st.pendingCat = null
                        continue // 死区深处（<14）：三级态滑回根态
                    }
                    if (!st.inLeaves) {
                        val inner = dialHitRingHysteresisWeighted(p, anchor, side, innerWeights, st.innerHighlight)
                        st.innerHighlight = inner
                        if (inner != null && r > DIAL_OUTER_RADIUS + DIAL_FANOUT_OVERSHOOT &&
                            spec.categories[inner].hasLeaves && !catDisabled(inner)
                        ) switchCategory(inner) // 越外缘+fanout 扇出三级（无需抬手）
                    } else {
                        val leaf = dialHitRingHysteresisWeighted(p, anchor, side, leafWeights(), st.leafHighlight, DIAL_OUTER_RADIUS, DIAL_LEAF_OUTER_RADIUS)
                        st.leafHighlight = leaf
                        if (leaf == null) {
                            val inner = dialHitRingHysteresisWeighted(p, anchor, side, innerWeights, st.innerHighlight)
                            val cur = st.stageCat!!
                            if (inner != null && !spec.categories[inner].hasLeaves) {
                                st.stageCat = null; st.innerHighlight = null; st.leafHighlight = null // 滑到直选类：收外环回根
                            } else if (inner != null && inner != cur && spec.categories[inner].hasLeaves && !catDisabled(inner)) {
                                switchCategory(inner) // 三级随二级联动即时换装（无需收合重开）
                            } else st.innerHighlight = inner
                        } else st.innerHighlight = null
                    }
                }
                PointerEventType.Release -> {
                    st.dragging = false
                    if (st.exiting) continue
                    val r = (p - anchor).distance()
                    if (r < DIAL_INNER_RADIUS) {
                        if (!st.inLeaves) {
                            onDismiss(DialDismiss.TIMEOUT) // 死区松手：根态收合（回撤=放弃）
                        } else {
                            st.stageCat = null; st.innerHighlight = null; st.leafHighlight = null
                        }
                        continue
                    }
                    val inner = st.innerHighlight
                    val leaf = st.leafHighlight
                    if (!st.inLeaves) {
                        if (inner == null) {
                            onDismiss(DialDismiss.TIMEOUT) // 扇外空选松手=收合
                        } else {
                            val cat = spec.categories[inner]
                            if (!cat.hasLeaves) {
                                if (st.doubleTapCommit && st.pendingCat == inner) {
                                    commitPending() // 双击同项：立即提交
                                } else if (spec.feel.leafDwellEnabled) {
                                    st.pendingCat = inner // 直选类反悔停留（10-05 扩至二级直选）
                                } else {
                                    onCategorySelect(inner) // leafDwell 停用：松手即选
                                    onDismiss(DialDismiss.SELECTED)
                                }
                            } else if (catDisabled(inner)) {
                                st.innerHighlight = null // 置灰不响应，保持展开
                            } else switchCategory(inner) // 快速 tap 分类：扇出三级等第二次手势
                        }
                    } else if (leaf != null) {
                        if (st.doubleTapCommit && st.pendingLeaf == leaf) {
                            commitPending() // 双击同叶：跳过等待立即提交
                        } else if (spec.feel.leafDwellEnabled) {
                            st.pendingLeaf = leaf // 叶子松手 → 反悔停留（倒计时走完才提交）
                        } else {
                            st.pendingLeaf = null
                            onLeafSelect(st.stageCat!!, leaf) // leafDwell 停用：松手即选
                            onDismiss(DialDismiss.SELECTED)
                        }
                    } else if (inner != null && spec.categories[inner].hasLeaves) {
                        if (inner != st.stageCat && !catDisabled(inner)) switchCategory(inner)
                        // 原类重按：保持展开等下一次手势
                    } else if (inner != null && !spec.categories[inner].hasLeaves) {
                        st.stageCat = null // 双环态点直选类：收起外环回根态
                    }
                }
            }
        }
    }
}
