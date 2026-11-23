---
status: active
updated: 2026-11-22
---

# E4 详情批 · 标注画布族行为清单（T4.14 门前件，2026-11-22 抽取）

> 对应冻结契约：annotations JSON schema（`documents/annotations/{itemId}[_.{base64url(blockKey)}].json`）与 sqflite→文件面同构对齐 = 数据契约（历史标注数据零迁移，E1 已落 `:core Annotation` + `:app AnnotationStore`）；无 C1~C6 新增冻结面，本清单主体 = **UI 面**。
> **数据/引擎面 E1/E4 前半已落，生成通道直接消费不重复抽取**：`:core/model/Annotation.kt`（NormPoint/AnnotationType['stroke' 读侧归一→free]/Annotation serde 条件键）+ `:core/model/AnnotationGeometry.kt`（assignPinNumbers/anchorsOf/hitAnchor/hitObject/withAnchor/translated/_sqrt 牛顿迭代怪点/snapAnchorPoint/snapOrthogonal）+ `:app/wiring/Stores.kt AnnotationStore`（load/hasAnnotations/saveAll z 排序/add/remove；base64url 去等号文件名）+ `:core/ai/Capability.kt StandaloneCapability("annotate")` + `:app BlockExecutorEntry.runStandalone("annotate")` 分发 case。
> 生成通道只读本文 + e4-detail-types.md §7（图片面/等比容器纪律）+ e4-theme-components.md（令牌）+ e4-blocks.md §3（三级页独立能力区调用面）。
> 抽取通道白名单：`lib/models/annotation.dart`、`lib/models/annotation_geometry.dart`、`lib/render/annotation_painter.dart`、`lib/render/annotation_export.dart`、`lib/ui/image_annotator.dart`、`lib/ui/annotation_canvas.dart`、`lib/ui/annotation_loupe.dart`、`lib/ui/annotation_list.dart`、`lib/ui/annotation_editor_page.dart`、`lib/ui/annotation_overlay_view.dart`、`lib/ui/annotated_image.dart`、设计稿 `image-markup.md` 全文 + `image-annotation.md`（元数据层沿用）+ `ui-design.md` §3 返回口径/§5 全屏淡入、源测试 `test/annotation_{object,snap,stroke,export,store,loupe}_test.dart`（34 例）。

## 1. 触发与落点（看在二级、动在三级）

- **唯一编辑入口** = 三级能力页「独立能力」chips 的「图片标注」（standaloneFor(image) 含 annotate，capability.dart:182 `Icons.edit_outlined`；native chips 面已落）→ `_runStandaloneCapability('annotate')` → **rootNavigator push 全屏标注编辑页**（fullscreenDialog）。二级页与列表卡**零编辑入口**（只读常态叠加）。顶级 'item' 与行内 `local://` 块同走此路径（blockKey 决定落盘文件）。
- **宿主回调接线现状（native 死分支）**：`runStandalone("annotate")` → `uiCallbacks?.invokeAnnotate(item, blockKey) ?: return false`——`uiCallbacks` 全仓零赋值，T4.12 挂账归 T4.14 接通。native 对位（默认建议，BlockTextPage/videoFull 先例）：DetailPage 本地态 + 全屏 Dialog 形态（`DialogProperties(usePlatformDefaultWidth=false)`），不用 nav 路由——Flutter 实然进程杀不恢复编辑页导航态（Navigator.push 非 restorable），本地态与实然精确同构且 uiCallbacks 接线最短；路由态反而引入「栈恢复编辑页」的行为偏差（search 查询词先例 = 偏差须注记）。
- **关闭后刷新**：编辑页 pop 后详情页 `await _reload()`（标注计数/独立能力区「N 处」刷新）。native：Dialog dismiss 回调后重读 `loadAnnotationCount`（StandaloneResults 已有 LaunchedEffect(blockKey) 计数面，接「关闭事件重计数」即可）。
- 块图片路径：blockKey 非空且 ≠ topLevelKey → `resolveBlockMediaPath(blockKey)`（Flutter 开页前异步解析）；null/顶级 → item.rawFilePath。native 可在开页回调内解析后传入。

## 2. 编辑宿主（image_annotator.dart；装配与持久化，UI 只持交互态零 IO/json）

- **全屏悬浮形态（2026-10-04 二次拍板）**：画布全屏铺满（底图 `BoxFit.fill` 拉伸铺满，与归一化坐标同参照系——非 contain 等比，照录）；**底部悬浮工具条**（工具+色板同卡）；**列表 = 右上「标注列表 (N)」小签**点按悬浮展开（宽 280 上限 45% 高，展开态点面板外即收——translucent 屏障不挡画布手势，只多 tap 收起出口）；**导出收 AppBar 右上**。AppBar 标题「图片标注」+ `automaticallyImplyLeading: false`（无返回箭头，出口=系统手势/返回键）。
- **悬浮件瞬隐纪律**：手指落在画布期间（onInteractionChanged=true）工具条/列表签/列表浮层 opacity→0 且 `IgnorePointer` 不吃事件；抬手 120ms 渐显（AnimatedOpacity 120ms，逐字）。
- **加载态三态**：loading=Center 转圈；图片解码失败=Center「图片加载失败」（不阻断进页，标注层照常可用——照录）；正常=画布。
- **状态面（宿主持）**：`_list` 全量 / `_selectedId`（列表↔画布受控双向）/ `_creatingType`（生成模式）/ `_color`（生成色，默认 '#FF3B30'）/ `_createFilled`（生成态实心）/ `_hiddenIds`（显隐视图态**不落盘**）/ `_listOpen` / `_interacting` / `_exporting`（防重入）。
- **画布回写合并 `mergeById`**：画布持可见子集，拖拽结束按 id 并回全表再 saveAll——隐藏项数据原样保留（§6 显隐②，源测试钉住）。native 落 `:core AnnotationGeometry.kt`（纯函数域）+ 单测。
- **增删改持久化时机（状态恢复纪律的实然）**：add（拖拽完成/文字确认）、拖拽 onChanged、改色 cycleColor、实心 toggle、删除 remove——**每变立即落盘**（进程杀恢复=数据零丢失的根基；页内交互态选中/显隐/列表展开/生成模式不恢复=实然照录）。
- `_onAdded`：文字类型先弹输入（取消/空文本**不产出**）→ copyWith(color=当前色, z=_list.length) → store.add → 追加列表 + 选中新对象 + **_creatingType=null（一次生成一个，回操作态）**。
- **删除**：列表行直接删（无确认弹窗——照录）；删当前选中一并清选中；隐藏态同步清理。
- **改色 = 固定色板循环**（无取色器）：五色 `#FF3B30/#34C759/#007AFF/#FFCC00/#000000`，hex→Color 解析（6 位补 FF 前缀）。
- **实心 Toggle**：仅 rect 可切（非 rect 选中=按钮隐藏 fillAvailable=false；选中非 rect 时按=空操作）；无选中时切生成态 `_createFilled`。⚠ 怪点照录：工具栏「遮挡」快捷入口与「矩形」**同通道 onCreate(rect)**，宿主注释「遮挡默认实心」与实然不符——实然=保持当前 _createFilled，实心态须经 Toggle 获得；遮挡图标 selected 态 = rect 生成中 && currentFilled。
- **导出分享**：可见集为空 → Toast error「还没有标注，先在图上添加」；`_exporting` 防重入（按钮禁用+转圈）；成功 → share_plus 系统分享；失败 → Toast「导出失败：$e」原样不静默。
- **文字输入两形态（§7 横屏降级，方向自动选择不做规则碎片化）**：竖屏 = BottomSheet（标题「标注文字」+ maxLines 3「输入文字」hint + 取消/确定，viewInsets 键盘避让，trim 后回传）；横屏 = 沉浸式全屏（BackdropFilter blur 16 + surface 0.6 罩 + 左上取消/右下「完成」+ expands 全屏输入「输入标注文字…」hint，trim 回传）。

## 3. 画布（annotation_canvas.dart；交互态三样，几何/渲染全下沉纯函数）

- **手势状态机五态** `idle/panCandidate/objectDrag/anchorDrag/creating`；仅持交互态（选中/锚点索引/模式），业务数据零内联。
- **命中优先级（down 时）**：锚点热区（tolerance 0.03，仅命中**当前选中对象**的锚点才进 anchorDrag）> 对象本体（tolerance 0.02；非选中对象=切换选中）> 画布（panCandidate）。未选中态按在对象上**不立即选中**——拖动=画布平移，tap（<8dp 位移）才选中（**8dp 逃生口**）。
- **排他锁**：选中对象或生成中 → 画布平移锁定（单指拖拽仅作用于标注）；点空白 tap 取消选中解锁；**双指缩放恒可用**（InteractiveViewer scaleEnabled 恒 true，maxScale 4）。层级回退单向：锚点级→对象级→无，唯一出口=点空白/点对象本体（不做双击切换）。
- **列表↔画布受控同步**：build 时 `_syncExternalSelection`——外部 selectedId 非空且与本地不同 → 覆盖本地 + 清锚点索引（列表点行→画布同步）。
- **生成模式（createType 非 null）**：down 定第一锚点、拖拽定第二；**笔迹 free=轨迹追加**（与上一采样点位移 >0.002 归一化才采点，非两点替换）；**up 判定**：位移 >8dp 或类型∈{number,text}（单点放置 tap 即生成）才产出——两点重合误触不产出（arrow/rect/free）。
- **anchorDrag 精度栈**：对齐吸附（参照系=图片 0/0.5/1 三线 + **其他标注**锚点 x/y，排除自身，snapTolerance 0.015）+ 正交角度吸附（八向 45° 射线，弧度容差 0.12，命中优先于对齐）→ 触觉两档边沿触发（正交=selectionClick / 对齐线=lightImpact，翻转才发不随帧连发）→ 吸附线即时显（色 `0x66FFFFFF` 白系 1px，垫底画）松手即隐。
- **objectDrag**：全部点平移（归一化增量）；up=onChanged 整表回写（mergeById 后落盘）。
- **手势返回兜底（ui-design §3③，第一挂点）**：`PopScope canPop = mode∈{idle,panCandidate}`——生成/拖拽中返回不退页；`onPopInvokedWithResult`：creating→清 `_creating` 回 idle + onCreateSettled（**退出生成笔画但仍在生成模式**——宿主 onCreateSettled 传 `(){}` 复位归 _onAdded/工具栏取消，照录）；anchorDrag/objectDrag→静默吞掉。语义：笔画起于屏幕边缘手势带被系统掐断（ACTION_CANCEL→onPointerCancel 同路径），随后的返回事件解释为「取消这一笔」而非退页；边缘工具栏布局=第一层缓冲（落指点被挤离边缘），PopScope=第二层兜底。Compose 对位 BackHandler(enabled=mode∉{idle,panCandidate})。
- **loupe 挂载条件**：`mode==anchorDrag && fingerLocal!=null && selected!=null`——仅锚点级拖动浮现，对象级不浮现；fingerLocal=手指画布坐标逐帧更新，拖动结束置 null 消失。

## 4. 渲染纯函数三消费方（annotation_painter.dart；墨水不接主题例外——T4.14 挂点名）

- **同一入口 `paintAnnotations(canvas, size, annotations, onlyIds?, selectedId?, anchorIndex?)` 服务三消费方**：①画布叠加层 ②loupe 镜内（onlyIds 过滤=只画当前操作标注）③导出合成（无选中态 chrome）——所见即所得。
- **图上叠加色声明（勿主题化——口径 SSOT 在 painter 顶部）**：本域纯白/半透黑系（0xFFFFFFFF/0xCCFFFFFF/0x99000000/0x66FFFFFF）是画布「墨水」——底是任意用户图片非 App 表面，白+黑投影对任意底图成立；主题暖白/灰为暗室底设计放白底截图会隐身。**不接主题、不做调色板入参**（mymind 令牌管 App 表面管不到墨水）。锚点描边深墨蓝黑 `0xFF1C1F27`（与 surfaceContainer 同值但**各自声明**——纯函数无 Theme）。
- 绘制分支（归一化×size=唯一换算口）：arrow=线+三角头（头点/尾点，len=strokeWidth×3）；rect=圆角矩形 Radius 8（filled&&rect=PaintingStyle.fill，空心=stroke）；free=Path 逐点 lineTo；number=pin 圆徽章（r=0.03×shortestSide clamp 12~32，白字 bold r×1.2，序号=assignPinNumbers 列表顺序动态算）；text=TextPainter 动态宽高 maxWidth 0.8 图宽 + **半透明底框**（0x99000000 Radius 4，内边 4/3px）。
- **对比度纪律**：线要素 strokeW=相对短边比例 0.004 clamp 像素 2~12、strokeCap/Join round、垫 MaskFilter.blur(solid, 1.5) 极淡投影（防固定色板融进底图）。
- 选中态 chrome：全部锚点小圆点（5px 白 0xCC + 深墨蓝描边 1.5）+ 锚点级=当前锚点放大 10px 纯白高亮（只画不参与命中——命中在 geometry 纯函数）。
- native 对位：Android Canvas 版纯函数落 `:app`（android.graphics 禁入 :core）；纯计算件（色板解析/线宽 clamp/箭头头几何/mergeById）可拆 :core 侧。出图冒烟=真机走查（Robolectric 不引入——:app 测试面现无先例）。

## 5. 放大镜（annotation_loupe.dart；复渲染法——签名时刻纪律）

- **复渲染而非截屏**（§5.1 技术纪律）：镜内**再渲染一遍图层**（实时截屏法 60fps 拖拽掉帧弃用）；镜中只画**原图 + 当前操作标注本体线**（onlyIds）——不做选中态/其他标注/吸附线（200% 视野多余图层全是噪音）。
- **取景模型（2026-10-06 修指向偏差）**：整张画布（原图+当前标注，同一归一化参照系）1:1 复刻 → `loupeTransform` 平移+放大——**笔点恒钉镜心**，十字准星所指=手指下方真实画布点；标注层与原图走同一矩阵永不错位。`loupeTransform(finger, radius, m) = translate(radius−m·finger) × scale(m)`（纯函数，Dart 3 例单测：笔点恒镜心/放大恒定不镜像/线性位移）——native 对位落 :app（Compose Matrix4 纯 JVM 可测）+ 3 例镜像。
- **边缘翻转**：默认手指斜上方（dx=dy=−diameter×0.7）；贴顶翻下方、贴左翻右侧（判断阈值=diameter+margin 12）；位置 clamp 画布内。镜框：白边 `0xCCFFFFFF` 2px + 黑投影 `0x66000000` blur 8，直径 112（radius 56）。十字准星 28px 白 0xCC 1px 四段短线。
- 镜内取景层 OverflowBox 给画布全尺寸约束（Stack 直径紧约束会压扁——Compose 对位注意同等约束纪律）。

## 6. 工具栏（annotation_canvas.dart AnnotationToolbar；新建在画布，管理在列表）

- 六入口：箭头 arrow_outward / 矩形 crop_square / 序号 looks_one / 笔迹 gesture / 文字 text_fields / **遮挡（实心矩形快捷）square_rounded**；尾槽 = 竖分隔线 + 五色圆点色板（20px，选中=primary 2px 描边）。
- 点工具=进入生成模式（下一次画布拖拽生成该类型）；**再点已激活工具=取消**（onCancelCreate）；tooltip 动态「点击取消X」。遮挡 selected 态=rect 生成中&&currentFilled；普通工具 active=activeType==t && !currentFilled（fill 态下矩形工具不亮、遮挡亮——同一模式的两个视图）。
- **实心 Toggle**（fillAvailable 时显）：format_color_fill（当前实心）/format_shapes（空心），tooltip 动态「切换为空心线框/切换为实心遮挡」。
- **Wrap 禁 Row**（工程纪律）：工具满排+遮挡/Toggle 在 ~331dp 逻辑宽真机溢出出调试斜纹（2026-10-04 真机取证，与详情底栏同教训）。容器=surfaceContainerHigh，Radii.lg 矩形（全系统去胶囊）。

## 7. 标注列表（annotation_list.dart；五件事防膨胀）

- **五件事**：选中 / 删除 / 改色 / 进入调整 / 显隐。**不做**搜索/折叠/分组/重排（不长成图层面板）；对象数预期个位数。
- 行结构：leading=pin 序号 CircleAvatar（r11 色底白字）/ 类型图标（遮挡=square_rounded 实心变体）；title=类型词（箭头/遮挡|矩形/笔迹/文字/序号）；subtitle=文字标注内容 1 行省略；trailing=显隐 eye 18px + 换色 palette + 调整 open_with + 删除 close（compact 密度）。选中行=primaryContainer 0.35；隐藏行整行 Opacity 0.45（数据不动）。
- **显隐四纪律（视图态唯一豁免）**：①不落盘（重进全复显）②隐藏=不绘制不命中（宿主滤数，画布零特判；回写 mergeById 保数据）③防死锁出口——点隐藏行选中/调整自动复显 ④导出所见即所得（可见集合成）。序号不因隐藏重排。
- **双向联动**：点行→画布选中同步（受控 selectedId）；图上选中→列表行高亮**滚动到位**（ensureVisible 220ms，GlobalKey 行锚）。
- 「调整」=锚点级编辑确定性通道：`_enterAdjust(id)`→`_onSelect(id)`（若隐藏先复显）→画布直接拖锚点——替用户完成选中两步，与直接操纵同构。
- 空态文案：「还没有标注——用『标注工具』在图上添加」。

## 8. 常态叠加消费面（annotation_overlay_view.dart + annotated_image.dart；2026-10-06 拍板标注不进编辑页才可见）

- **AnnotationOverlayView**：只读叠加——FutureBuilder 加载 AnnotationStore（blockKey ?? 'item'）→ LayoutBuilder + CustomPaint 复用 paintAnnotations（无选中 chrome）；**无标注零渲染**（SizedBox.shrink，列表滚动零开销）；加载失败兜底空不阻断。
- **AnnotatedImage**：等比容器纪律（**容器严格按图自身宽高比 AspectRatio → cover 即满铺无 letterbox，叠加层同尺寸归一化零漂移**）；比例优先级 = 显式传入(item.aspectRatio) > session 级 url/path→ratio 缓存 > 首帧探测回填（ImageStream 同 provider key 不二次加载）> 默认 4/3；file/networkUrl 二选一 assert；错误态 broken_image 图标。
- **消费点全集（Flutter）**：①首页列表卡 content_card（isImage 条目，cacheWidth 1080）②七类型模板 item_view_template（二级详情）③全屏查看器 image_viewer（itemId 非空→叠加 fit cover 满铺，否则纯图 contain）。
- **native 接通面（T4.14 范围）**：DetailTypes.kt TypedImageCard（二级，(候) 锚已留）+ DetailImageViewer（全屏查看器，(候) 锚已留——注释「标注域原生未落」已过时，AnnotationStore E1 已落，补叠加 UI 即可）。⚠ 首页列表卡 native 现无图片卡面（GridCard 无图——与 Flutter content_card 媒体卡存在 parity 差，T4.3 域问题**不扩本域**，随首页图片卡面落装时接 overlay）。
- 三级能力页预览**不叠标注**（block_capability_page 无 AnnotatedImage——照录）。

## 9. 导出合成（annotation_export.dart；瞬时合成，新文件原数据不动）

- 流程：读原图 → 离屏 Canvas（先画 Image 再走 paintAnnotations 同一纯函数=第三消费方兑现，无选中态）→ PNG → **新文件**落 `documents/annotations/export/`（名 `anno_{ms}_{epoch36}.png`）→ 返回路径 → 宿主系统分享。**原条目数据（原图+annotations）不动**。
- 限边：长边 >2048 等比缩（导出是分享产物不需原分辨率）；canvas.scale(outW/w, outH/h) 后 paintAnnotations 用原图 dims——与画布 BoxFit.fill 同参照系。
- **失败原样抛出不静默**（产物缺失必须被用户感知——宿主 Toast 呈现）。
- native 对位：Bitmap + android.graphics.Canvas（PictureRecorder 对位）→ compress PNG；目录纪律同 MediaPaths.base()/annotations/export/。

## 10. 三挂点专项（T4.14 任务书点名）

1. **手势冲突兜底**：§3 PopScope 口径逐字（生成中返回=取消这一笔仍在生成模式/拖拽中=吞掉/idle=正常退页）+ 边缘工具栏第一层缓冲（底部悬浮布局天然离边缘）+ onPointerCancel 同路径清理。可选第三层（左缘 200dp gesture exclusion）设计稿标「真机验收再定」——**不预实现**（实然 Flutter 未做，照录）。
2. **状态恢复（画布编辑进程杀恢复）**：实然语义 = **数据每变必落盘**（§2 增删改时机表）+ 页内交互态（选中/锚点级/显隐/列表展开/生成模式/生成色）不持久=照录；杀进程重开（详情→标注）标注全量复显。验证=真机走查（编辑中杀进程→重开→已确认标注全在，最后一笔未完成手势丢弃）。
3. **全屏淡入转场**：ui-design §5「全屏淡入（快速 fade，无位移）=进入工具语境，脱离空间隐喻」；Flutter 实然=MaterialPageRoute fullscreenDialog（FadeUpwards=淡入+四分之一高上移）——**按设计语义落快速 fade**（任务书指明）。native 对位（Dialog 形态先例）：Dialog 窗口默认 fade 已满足，如需显式包 AnimatedVisibility fadeIn ~200ms；不做位移。

## 11. 对拍锚点

- **:core 已有**（E1 落，8 例 AnnotationModelsTest）：json 往返+stroke 归一/copyWith/pin 序号回补/hitAnchor 上层优先/hitObject 各类型/snapAnchorPoint/snapOrthogonal/QuickNote 同文件。
- **源测试 34 例分布**：object 10 / snap 7 / stroke 4 / export 8 / store 2 / loupe 3。T4.14 补测面：`:core` mergeById（隐藏项不丢）+ pin 序号防雪崩补强（若缺）；`:app` loupeTransform 3 例镜像（笔点恒镜心/放大恒定不镜像/镜内位移=m×画布位移）。渲染出图/export 合成走真机走查（:app 无 Robolectric 先例，不引入）。
- **真机走查**（T4.17 挂账）：手势全链（生成四类+拖本体+拖锚点+loupe 跟随+吸附触觉+8dp 逃生口）、返回兜底（生成中返回不退页）、杀进程恢复、显隐防死锁、导出合成分享、TalkBack 中文 label（列表行/工具钮 tooltip 真实语义=**非手势替代路径**——列表本身就是画布歧义的确定性无障碍通道）、横竖屏旋转不丢状态。

## 12. 丢失点注记（shiguang 九项对号）

- **IME**：文字输入两形态（§2 竖 BottomSheet/横沉浸式）；列表 subtitle 只读无 IME。
- **进程杀**：§10-2 口径；导出中杀进程=export 产物半文件（无事务——照录，非契约面）。
- **返回手势三态**：§10-1 三态逐字；文字 BottomSheet/沉浸输入返回=取消输入（Dialog 默认）。
- **方向**：标注推荐横屏不强制；**编辑中旋转不中断不丢状态**（方向是视图属性非会话状态——Compose 旋转重建 activity 时 remember 态丢失属实然差异，数据面已落盘故重进全复显，偏差注记）。
- **无障碍**：列表五件事全 IconButton 语义 contentDescription 中文（TalkBack 替代路径）；画布手势无键盘替代（列表「调整」入口即非手势替代路径）；pin 序号行「序号 N」语义。
- **权限**：无新增权限（文件读写走 app 私有目录）。

## 13. 动效意图（逐字，禁现推）

| 项 | 参数 |
|---|---|
| 悬浮件瞬隐/渐显 | AnimatedOpacity **120ms**（0↔1，无曲线自定义=默认） |
| 列表行滚动到位 | Scrollable.ensureVisible **220ms** |
| loupe | 无动画——跟随手指逐帧重渲染（挂载/消失即时） |
| 吸附线 | 即时显/松手即隐，无动画 |
| 全屏转场 | 快速 fade 无位移（ui-design §5 语义；Flutter 实然 FadeUpwards 含四分之一高上移——按设计语义落） |
| 文字 BottomSheet | showModalBottomSheet 默认（showDragHandle） |
| 导出按钮 | 转圈指示非动画面（防重入态） |

## 14. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/models/annotation.dart`、`lib/models/annotation_geometry.dart`、`lib/render/annotation_painter.dart`、`lib/render/annotation_export.dart`、`lib/ui/image_annotator.dart`、`lib/ui/annotation_canvas.dart`、`lib/ui/annotation_loupe.dart`、`lib/ui/annotation_list.dart`、`lib/ui/annotation_editor_page.dart`、`lib/ui/annotation_overlay_view.dart`、`lib/ui/annotated_image.dart`、设计稿 `image-markup.md`、`image-annotation.md`、`test/annotation_*_test.dart`（6 文件 34 例）。
