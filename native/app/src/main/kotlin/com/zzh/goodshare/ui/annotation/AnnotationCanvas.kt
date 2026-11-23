package com.zzh.goodshare.ui.annotation

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Square
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.FormatShapes
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.LooksOne
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.model.Annotation
import com.zzh.goodshare.core.model.AnnotationType
import com.zzh.goodshare.core.model.NormPoint
import com.zzh.goodshare.core.model.SnapHaptic
import com.zzh.goodshare.core.model.SnapLine
import com.zzh.goodshare.core.model.hitAnchor
import com.zzh.goodshare.core.model.hitObject
import com.zzh.goodshare.core.model.snapAnchorPoint
import com.zzh.goodshare.core.model.snapOrthogonal
import com.zzh.goodshare.core.model.translated
import com.zzh.goodshare.core.model.withAnchor
import com.zzh.goodshare.ui.theme.Radii
import kotlin.math.roundToInt

/** 画布手势状态机五态（annotation_canvas._GestureMode 对位；e4-annotation §3）。 */
enum class AnnotationCanvasMode { Idle, PanCandidate, ObjectDrag, AnchorDrag, Creating }

/** 归一化坐标（clamp [0,1]，annotation_canvas._norm 对位）。 */
private fun normOf(x: Float, y: Float, w: Float, h: Float) =
    NormPoint((x.toDouble() / w).coerceIn(0.0, 1.0), (y.toDouble() / h).coerceIn(0.0, 1.0))

/** 平移边界钳制（bounded InteractiveViewer 对位：内容不离开视口；缩小态锁定居中）。 */
private fun clampViewOffset(off: Offset, scale: Float, w: Float, h: Float): Offset {
    val xEdge = w - scale * w
    val yEdge = h - scale * h
    val xMin = if (scale >= 1f) xEdge else xEdge / 2f
    val yMin = if (scale >= 1f) yEdge else yEdge / 2f
    return Offset(off.x.coerceIn(minOf(xMin, 0f), maxOf(xMin, 0f)), off.y.coerceIn(minOf(yMin, 0f), maxOf(yMin, 0f)))
}

/**
 * 标注画布（annotation_canvas.dart 对位；SSOT：behavior/e4-annotation.md §3）。
 *
 * 职能边界（goodshare-arch「UI 只持交互态」）：本组件只持交互态（选中锚点索引 /
 * 模式 / 拖拽工作快照），几何判定与渲染全下沉 :core 纯函数 / AnnotationRender；
 * 持久化由调用方经 [onChanged]/[onAdded] 落 AnnotationStore——本组件零 IO/json。
 *
 * 手势排他锁（§5.1 落地第一优先级）：
 * - 命中优先级：锚点热区（仅当前选中对象）> 对象本体 > 画布；
 * - **选中对象后画布平移锁定**（视图变换随选中态翻转），双指缩放恒可用
 *   （0.25~4 倍绕质心，InteractiveViewer 对位）；
 * - 8dp 逃生口：选中判定只发生在 tap（位移 <8dp 的 down-up）——未选中态下画布
 *   平移仍可用；层级回退单向：锚点级→对象级→无，唯一出口=点空白/点对象本体。
 * - **手势返回兜底（ui-design §3③）**：生成/拖拽中 BackHandler 吞返回——生成中
 *   解释为「取消这一笔」（仍在生成模式，复位归工具栏/onAdded——宿主
 *   onCreateSettled 为空实现，实然照录）；拖拽中静默吞掉。
 * - 系统掐断（边缘手势带 ACTION_CANCEL 对位，PointerEvent.Cancel）：丢弃在途
 *   拖拽/笔画，随后的返回事件由 BackHandler 层接住=取消生成模式而非退页。
 */
@Composable
fun AnnotationCanvas(
    annotations: List<Annotation>,
    selectedId: String?,
    createType: AnnotationType?,
    createFilled: Boolean,
    textMeasurer: TextMeasurer,
    density: Density,
    renderBackground: @Composable () -> Unit,
    onAdded: (Annotation) -> Unit,
    onChanged: (List<Annotation>) -> Unit,
    onSelectedChanged: (String?) -> Unit,
    onInteractionChanged: (Boolean) -> Unit,
    onCreateSettled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val annotationsState = rememberUpdatedState(annotations)
    val selectedState = rememberUpdatedState(selectedId)
    val createTypeState = rememberUpdatedState(createType)
    val createFilledState = rememberUpdatedState(createFilled)
    val onAddedState = rememberUpdatedState(onAdded)
    val onChangedState = rememberUpdatedState(onChanged)
    val onSelectedState = rememberUpdatedState(onSelectedChanged)
    val onInteractionState = rememberUpdatedState(onInteractionChanged)
    val onCreateSettledState = rememberUpdatedState(onCreateSettled)
    val view = LocalView.current

    // ── 交互态（仅此几样，无业务数据）──
    var mode by remember { mutableStateOf(AnnotationCanvasMode.Idle) }
    var anchorIndex by remember { mutableIntStateOf(-1) } // -1 = 无锚点级选中
    var working by remember { mutableStateOf<List<Annotation>?>(null) } // 拖拽工作快照（取消=丢弃）
    var creating by remember { mutableStateOf<Annotation?>(null) }
    var snapLines by remember { mutableStateOf(listOf<SnapLine>()) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var interacting by remember { mutableStateOf(false) }
    var lastHaptic by remember { mutableStateOf<SnapHaptic?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // 视图变换（InteractiveViewer 对位：0.25~4 倍，选中/生成中锁平移）
    var viewScale by remember { mutableFloatStateOf(1f) }
    var viewOffset by remember { mutableStateOf(Offset.Zero) }

    fun setInteracting(v: Boolean) {
        if (interacting == v) return
        interacting = v
        onInteractionState.value(v)
    }

    fun haptic(h: SnapHaptic) {
        // 触觉两档（§5）：正交=selectionClick（Compose 对位 CLOCK_TICK）；
        // 对齐线=lightImpact（对位 VIRTUAL_KEY，略重档）
        val c = if (h == SnapHaptic.orthogonal) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.VIRTUAL_KEY
        view.performHapticFeedback(c)
    }

    // 手势返回兜底：生成中=取消这一笔（仍在生成模式）；拖拽中=静默吞掉（ui-design §3③）
    BackHandler(enabled = mode != AnnotationCanvasMode.Idle && mode != AnnotationCanvasMode.PanCandidate) {
        if (mode == AnnotationCanvasMode.Creating) {
            creating = null
            mode = AnnotationCanvasMode.Idle
            onCreateSettledState.value()
        }
    }

    Box(
        modifier
            .onSizeChanged { canvasSize = it }
            .clip(RoundedCornerShape(12.dp)) // ClipRRect 12 对位
            .pointerInput(Unit) {
                val tapSlopPx = 8.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val downNorm = normOf(down.position.x, down.position.y, w, h)
                    setInteracting(true)
                    var lastNorm = downNorm

                    val createT = createTypeState.value
                    mode = when {
                        createT != null -> AnnotationCanvasMode.Creating
                        selectedState.value != null -> {
                            val sel = selectedState.value
                            val hit = hitAnchor(annotationsState.value, downNorm)
                            when {
                                hit != null && hit.annId == sel -> {
                                    anchorIndex = hit.anchorIndex
                                    AnnotationCanvasMode.AnchorDrag
                                }
                                hitObject(annotationsState.value, downNorm) != null -> {
                                    val obj = hitObject(annotationsState.value, downNorm)
                                    if (obj != sel) onSelectedState.value(obj) else anchorIndex = -1
                                    AnnotationCanvasMode.ObjectDrag
                                }
                                else -> AnnotationCanvasMode.PanCandidate
                            }
                        }
                        // 未选中态按在对象上：不立即选中也不锁画布——拖动=平移
                        //（8dp 逃生口），tap（<8dp up）才选中
                        else -> AnnotationCanvasMode.PanCandidate
                    }
                    if (createT != null) {
                        // 生成模式：down 定第一锚点，拖拽定第二（§6 在画布拖拽生成）
                        creating = Annotation(
                            type = createT,
                            points = listOf(downNorm, downNorm),
                            filled = createFilledState.value,
                        )
                    }
                    if (mode == AnnotationCanvasMode.ObjectDrag || mode == AnnotationCanvasMode.AnchorDrag) {
                        working = annotationsState.value
                    }

                    // ⚠ 平台缺口注记：compose-ui 1.7.6 PointerEventType 无 Cancel
                    // 成员——系统掐断（边缘手势带 ACTION_CANCEL）无法逐事件判别，
                    // 统一按 up 处理；箭头/矩形/笔迹由 movedPx>8dp 产出门兜住退化
                    // 笔画，序号/文字取消 tap 仍落 pin（偏差留 devlog，真机走查复核）。
                    loop@ do {
                        val event = awaitPointerEvent()
                        // 双指缩放恒可用（InteractiveViewer scaleEnabled 对位；绕质心）
                        if (event.changes.size >= 2) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val newScale = (viewScale * zoom).coerceIn(0.25f, 4f)
                                viewOffset = clampViewOffset(
                                    Offset(
                                        centroid.x - (newScale / viewScale) * (centroid.x - viewOffset.x),
                                        centroid.y - (newScale / viewScale) * (centroid.y - viewOffset.y),
                                    ),
                                    newScale,
                                    w,
                                    h,
                                )
                                viewScale = newScale
                            }
                            event.changes.forEach { it.consume() }
                            continue@loop
                        }
                        val pressedChange = event.changes.firstOrNull { it.pressed }
                        val change = pressedChange ?: event.changes.first()
                        val px = change.position
                        val nowNorm = normOf(px.x, px.y, w, h)
                        val dxNorm = nowNorm.x - lastNorm.x
                        val dyNorm = nowNorm.y - lastNorm.y
                        lastNorm = nowNorm
                        finger = px
                        when (mode) {
                            AnnotationCanvasMode.Creating -> {
                                val c = creating
                                if (c != null) {
                                    creating = if (c.type == AnnotationType.free) {
                                        // 笔迹：矢量一笔采点——轨迹追加（与上一采样点
                                        // 位移 >0.002 归一化才采，非两点替换）
                                        val last = c.points.last()
                                        if (kotlin.math.abs(nowNorm.x - last.x) > 0.002 || kotlin.math.abs(nowNorm.y - last.y) > 0.002) {
                                            c.copyWith(points = c.points + nowNorm)
                                        } else c
                                    } else {
                                        withAnchor(c, 1, nowNorm)
                                    }
                                }
                            }
                            AnnotationCanvasMode.AnchorDrag -> {
                                val sel = selectedState.value
                                val idx = anchorIndex
                                val base = working
                                if (sel != null && idx >= 0 && base != null) {
                                    val i = base.indexOfFirst { it.id == sel }
                                    if (i >= 0) {
                                        // 精度栈（§5）：对齐吸附（边缘/中心/其他标注锚点，
                                        // 排除自身）+ 正交角度吸附；命中优先正交
                                        val others = base.filter { it.id != sel }
                                        val snapped = snapAnchorPoint(nowNorm, others)
                                        val orthogonal = snapOrthogonal(downNorm, nowNorm)
                                        val target = orthogonal?.point ?: snapped.point
                                        val hp = if (orthogonal != null) SnapHaptic.orthogonal
                                        else if (snapped.lines.isNotEmpty()) SnapHaptic.align else null
                                        if (hp != null && hp != lastHaptic) haptic(hp)
                                        lastHaptic = hp
                                        snapLines = snapped.lines
                                        working = base.toMutableList().also { it[i] = withAnchor(base[i], idx, target) }
                                    }
                                }
                            }
                            AnnotationCanvasMode.ObjectDrag -> {
                                val sel = selectedState.value
                                val base = working
                                if (sel != null && base != null) {
                                    val i = base.indexOfFirst { it.id == sel }
                                    if (i >= 0) {
                                        working = base.toMutableList().also { it[i] = translated(base[i], dxNorm, dyNorm) }
                                    }
                                }
                            }
                            AnnotationCanvasMode.PanCandidate -> {
                                // 平移仅未锁定时可用（选中/生成中锁定——单指拖拽仅作用于标注）
                                val locked = selectedState.value != null || createTypeState.value != null
                                if (!locked) {
                                    viewOffset = clampViewOffset(
                                        Offset(viewOffset.x + (px.x - change.previousPosition.x), viewOffset.y + (px.y - change.previousPosition.y)),
                                        viewScale,
                                        w,
                                        h,
                                    )
                                }
                            }
                            AnnotationCanvasMode.Idle -> {}
                        }
                    } while (event.changes.any { it.pressed })

                    // up（非 Cancel 路径；lastNorm=最终抬指位）
                    val movedPx = (lastNorm.x - downNorm.x) * w > tapSlopPx || (lastNorm.y - downNorm.y) * h > tapSlopPx
                    setInteracting(false)
                    finger = null
                    when (mode) {
                        AnnotationCanvasMode.Creating -> {
                            val created = creating
                            creating = null
                            mode = AnnotationCanvasMode.Idle
                            if (created != null && (movedPx || created.type == AnnotationType.number || created.type == AnnotationType.text)) {
                                // 两点重合误触不产出；序号/文字为单点放置（tap 即生成）
                                onAddedState.value(created)
                                onSelectedState.value(created.id)
                            }
                            onCreateSettledState.value()
                        }
                        AnnotationCanvasMode.AnchorDrag, AnnotationCanvasMode.ObjectDrag -> {
                            mode = AnnotationCanvasMode.Idle
                            working?.let { onChangedState.value(it) }
                            working = null
                            snapLines = emptyList() // §5 松手即隐
                            lastHaptic = null
                        }
                        AnnotationCanvasMode.PanCandidate -> {
                            mode = AnnotationCanvasMode.Idle
                            if (!movedPx) {
                                // tap：对象→选中/切换，选中态锚点→锚点级，空白→取消（层级唯一出口）
                                val anns = annotationsState.value
                                val hit = hitAnchor(anns, lastNorm)
                                val sel = selectedState.value
                                if (hit != null && hit.annId == sel) {
                                    anchorIndex = hit.anchorIndex
                                } else {
                                    onSelectedState.value(hitObject(anns, lastNorm))
                                }
                            }
                        }
                        AnnotationCanvasMode.Idle -> {}
                    }
                }
            },
    ) {
        // 视图变换层（InteractiveViewer 对位；loupe 在变换层内=随画布变换移动，实然）
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = viewScale
                    scaleY = viewScale
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = viewOffset.x
                    translationY = viewOffset.y
                },
        ) {
            renderBackground()
            Canvas(
                Modifier
                    .matchParentSize()
                    .semantics { contentDescription = "标注画布" },
            ) {
                val cw = size.width
                val ch = size.height
                // 吸附线即时显（垫底画；0x66FFFFFF 白系 1px——墨水不接主题）
                for (l in snapLines) {
                    if (l.isVertical) {
                        drawLine(Color(0x66FFFFFF), Offset((l.x * cw).toFloat(), 0f), Offset((l.x * cw).toFloat(), ch), strokeWidth = 1f)
                    } else {
                        drawLine(Color(0x66FFFFFF), Offset(0f, (l.y * ch).toFloat()), Offset(cw, (l.y * ch).toFloat()), strokeWidth = 1f)
                    }
                }
                val list = working ?: annotations
                val creatingAnn = creating
                paintAnnotations(
                    Size(cw, ch),
                    if (creatingAnn != null) list + creatingAnn else list,
                    textMeasurer,
                    density,
                    selectedId = selectedId,
                    anchorIndex = if (anchorIndex >= 0) anchorIndex else null,
                )
            }
            // loupe（§5）：仅锚点级拖动浮现（对象级不浮现）；边缘翻转：默认手指
            // 斜上方，贴顶翻下方、贴左翻右侧（diameter+margin 12 阈值）
            val sel = selectedId
            val f = finger
            if (mode == AnnotationCanvasMode.AnchorDrag && f != null && sel != null && canvasSize != IntSize.Zero) {
                val w = canvasSize.width.toFloat()
                val h = canvasSize.height.toFloat()
                val loupeDensity = LocalDensity.current
                val diameter = with(loupeDensity) { 112.dp.toPx() }
                val margin = with(loupeDensity) { 12.dp.toPx() }
                val above = f.y > diameter + margin
                val right = f.x > diameter + margin
                val center = f + Offset(
                    if (right) -diameter * 0.7f else diameter * 0.7f,
                    if (above) -diameter * 0.7f else diameter * 0.7f,
                )
                val left = (center.x - diameter / 2f).coerceIn(0f, (w - diameter).coerceAtLeast(0f))
                val top = (center.y - diameter / 2f).coerceIn(0f, (h - diameter).coerceAtLeast(0f))
                Box(Modifier.offsetPx(IntOffset(left.roundToInt(), top.roundToInt()))) {
                    AnnotationLoupe(
                        canvasSize = canvasSize,
                        fingerX = f.x,
                        fingerY = f.y,
                        onlyIds = setOf(sel),
                        renderBackground = renderBackground,
                        renderOverlay = { sz ->
                            paintAnnotations(sz, working ?: annotations, textMeasurer, density, onlyIds = setOf(sel))
                        },
                    )
                }
            }
        }
    }
}

/** 变换层内按 px 偏移挂载（loupe 边缘翻转定位；Positioned 对位）。 */
private fun Modifier.offsetPx(offset: IntOffset): Modifier =
    layout { measurable, constraints ->
        val p = measurable.measure(constraints)
        layout(p.width, p.height) { p.place(offset.x, offset.y) }
    }

/**
 * 画布边缘轻量工具栏（§6）：新建在画布，管理在列表；遵守 §2 瞬隐纪律由宿主
 * 控制显隐。**FlowRow 禁 Row**——工具满排 + 遮挡/Toggle 在 ~331dp 逻辑宽真机
 * 溢出出调试斜纹（2026-10-04 真机取证，与详情底栏同教训）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnnotationToolbar(
    activeType: AnnotationType?,
    currentFilled: Boolean,
    fillAvailable: Boolean,
    palette: List<String>,
    currentColor: String,
    onCreate: (AnnotationType) -> Unit,
    onCancelCreate: () -> Unit,
    onToggleFill: () -> Unit,
    onColor: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // Box+background/clip（M3 Surface 无尺寸修饰时在本工程工具链组合下实测
    // 被父约束拉满——wrap 语义改由 Box 显式承载；Radii.lg 矩形去胶囊不变）
    Box(
        Modifier
            .clip(RoundedCornerShape(Radii.lg.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        FlowRow(
            Modifier,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            ToolButton(Icons.Outlined.NorthEast, "箭头", AnnotationType.arrow, activeType, currentFilled, onCreate, onCancelCreate)
            ToolButton(Icons.Outlined.CropSquare, "矩形", AnnotationType.rect, activeType, currentFilled, onCreate, onCancelCreate)
            ToolButton(Icons.Outlined.LooksOne, "序号", AnnotationType.number, activeType, currentFilled, onCreate, onCancelCreate)
            ToolButton(Icons.Outlined.Gesture, "笔迹", AnnotationType.free, activeType, currentFilled, onCreate, onCancelCreate)
            ToolButton(Icons.Outlined.TextFields, "文字", AnnotationType.text, activeType, currentFilled, onCreate, onCancelCreate)
            // 遮挡 = rect 实心态快捷入口（§3）：一键变纯色色块盖头像/名字/金额。
            // ⚠ 实然照录：与「矩形」同通道 onCreate(rect)，保持当前实心态——
            // Flutter 注释「遮挡默认实心」与实然不符（e4-annotation §2）
            IconButton(
                onClick = { onCreate(AnnotationType.rect) },
                modifier = Modifier.semantics { contentDescription = "遮挡（实心矩形）" },
            ) {
                Icon(
                    Icons.Filled.Square,
                    contentDescription = null,
                    tint = if (activeType == AnnotationType.rect && currentFilled) scheme.primary else scheme.onSurfaceVariant,
                )
            }
            if (fillAvailable) {
                IconButton(
                    onClick = onToggleFill,
                    modifier = Modifier.semantics {
                        contentDescription = if (currentFilled) "切换为空心线框" else "切换为实心遮挡"
                    },
                ) {
                    Icon(
                        if (currentFilled) Icons.Outlined.FormatColorFill else Icons.Outlined.FormatShapes,
                        contentDescription = null,
                    )
                }
            }
            // 色板（§3 固定五色循环）：生成色 = 当前选中色
            VerticalDivider(
                modifier = Modifier.height(28.dp).padding(vertical = 10.dp),
                thickness = 1.dp,
                color = scheme.outlineVariant,
            )
            for (c in palette) {
                IconButton(onClick = { onColor(c) }, modifier = Modifier.semantics { contentDescription = "标注颜色" }) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(annotationColorOf(c))
                            .border(2.dp, if (currentColor == c) scheme.primary else Color.Transparent, CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tip: String,
    t: AnnotationType,
    activeType: AnnotationType?,
    currentFilled: Boolean,
    onCreate: (AnnotationType) -> Unit,
    onCancelCreate: () -> Unit,
) {
    val active = activeType == t && !currentFilled
    val onClick: () -> Unit = if (active) onCancelCreate else { { onCreate(t) } }
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = if (active) "点击取消$tip" else tip },
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
