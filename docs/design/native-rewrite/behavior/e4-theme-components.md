---
status: active
updated: 2026-11-21
---

# E4 基座批 · 主题令牌与共享组件行为清单（T4.1/T4.2 抽取，2026-11-21）

> 对应冻结契约：**无**（eval §10 清单外一律属实现件）；视觉令牌 SSOT = `docs/project/ui-design.md` §2/§6——本文只记**实现实然值**（规范写「#15171E 级」的近似档，精确值以本文逐字照录为准）与怪点，不复制规范正文。
> 抽取源 = Flutter 实现（白名单见文末）；生成通道（T4.1/T4.2 Kotlin）**只读本文 + ui-design.md**，禁读 Flutter 实现体。

## 1. 职责与契约面

- 主题唯一出口：全页面只准走 `colorScheme.*` 语义槽位，禁止私藏色值；加新主题 = 复制主题函数改名换值一处生效。
- 行为输出对拍 = 像素基线 6 组（底色/卡色/chip 形态/导航选中态抽验）+ 组件真机走查。

## 2. 主题令牌实然值（ColorScheme.dark 全量 override，逐字照录）

| 槽位 | 值 | 注记 |
|---|---|---|
| surface（底色） | `0xFF15171E` | scaffoldBackgroundColor 同值 |
| surfaceContainerLowest | `0xFF101218` | |
| surfaceContainerLow = surfaceContainer | `0xFF1C1F27` | 卡片层 |
| surfaceContainerHigh | `0xFF242833` | 浮层一档/chip 底 |
| surfaceContainerHighest | `0xFF2A2F3B` | toast 底/代码块底 |
| primary = secondary | `0xFFFF5A1E` | 橘红仅动作与选中 |
| onPrimary = onSecondary | `0xFFFFFFFF` | |
| primaryContainer = secondaryContainer | `0xFF3D1D0E` | 暖棕 tonal（不覆写漏 M3 紫灰——「保存」tonal 撞色实录 2026-10-01） |
| onPrimaryContainer = onSecondaryContainer | `0xFFFFB59A` | |
| onSurface | `0xFFE8E4DC` | 暖白非纯白 |
| onSurfaceVariant | `0xFF9BA0AC` | 次级灰阶 |
| outline | `0xFF3A3F4C` | |
| outlineVariant | `0xFF474D5C` | 必须显式覆写——M3 默认浅薰衣草白漏出即「便签收起态白边」（真机实录） |
| error / onError | `0xFFFF5370` / `0xFFFFFFFF` | |
| errorContainer / onErrorContainer | `0xFF43111E` / `0xFFFFB3C0` | 必须显式覆写：M3 默认粉底粉字隐身（删除项实录） |

- **按压加深刻**：CTA pressed 底/文字 = `0xFFE04F1A`（primary 深一档实色；Filled/Outlined/Text 三按钮主题同值；非按下态回落默认保 selected 橘红）。
- **间距刻度 Insets**：xs4 / sm8 / md12 / lg16 / xl20 / xxl24。**圆角刻度 Radii**：sm8 / md12 / lg16 / xl20。
- **去胶囊收口**：Filled/Outlined/FAB/SegmentedButton = lg16 矩形；Chip 家族 = md12、无边框（side none）、showCheckmark=false、padding h12 v6、底 surfaceContainerHigh、选中 primary、label onSurfaceVariant；NavigationBar = indicatorColor 透明（M3 64×32 胶囊退役，选中=图标+文字 primary fontSize12 w500，未选 onSurfaceVariant）；splashFactory = NoSplash（卡片/列表按压保留默认 highlight）；IconButton = overlay transparent + pressed 前景色提亮 onSurface。
- **文字缩放钳制**：全局 textScaler clamp 1.0~1.5（MaterialApp.builder 层；Compose 对位 = LocalDensity fontScale 钳制，漏实现=系统特大字号布局炸裂）。

## 3. 组件族行为（实然照录）

### 3.1 confirmDialog（裸 AlertDialog 快速确认·唯一实现）

- API：`(title, content?, confirmText='确认', cancelText='取消', danger=false) → bool`。
- danger=true → 确认钮 error/onError 配色；**确认后 heavyImpact 触感（仅 danger 档；非危险确认无触感）**；取消/点外部 = false 无触感。
- 禁手写散落 AlertDialog（词汇表反例）。

### 3.2 反馈三态（LoadingView / ErrorRetryView / EmptyStateView）

- LoadingView：居中转圈，无文案。
- ErrorRetryView：默认文案「加载失败，点击重试」+ onRetry；icon error_outline onSurfaceVariant + sm 间距 + bodySmall；InkWell 圆角 md、padding lg。**未捕获异常绝不抛红屏——错误必须可感知、可重试**。
- EmptyStateView：PoeticText 口号 + 可选 action（间距 lg）。

### 3.3 Toast（全局顶部浮动卡；SnackBar 已退役）

- 单例入口 `show(message, kind: success/info/error, action?, haptic=false)`；挂根 overlay 不依赖调用方路由（页面切换/弹层关闭不影响生命周期）；App 未挂载（overlay null）静默放弃。
- **触感**：error 必配 mediumImpact；success/info 默认静音（调用点显式 haptic=true 才 lightImpact）。
- **时长与性质解耦**：success 1.5s / info 3.0s / error 驻留（手动滑走或点操作）。
- **单例替换**：轻档复用当前窗口换文案重置计时（150ms 交叉淡化，键控 `kind:message`）；error 升级即时顶替；**现存 error + 新来轻档 = 忽略轻档**（error 驻留不被顶掉）。
- 落点：顶部 SafeArea 下 + lg；宽 = 屏宽 − 2×xl 居中（浮动卡质感非全宽条）。
- 形态：圆角矩形 lg + elevation 6 黑影；底 surfaceContainerHighest；icon success=check / info=info_outline / error=error_outline——error 色 error、其余 onSurfaceVariant（装饰不走橘红）；文本 onSurface bodyMedium；error maxLines 2 其余 1；error 档行动点 = tonal 小按钮（暗底上文字按钮易被当正文）。
- 手势：上滑 fling（velocity.dy < −300）即走（不要求拖过阈值）；拖拽累计 >48px 直接收（防驻留 error 半悬卡死）；panStart 归零。
- dismiss 幂等（timer 触发与手势并发到达）；dispose 纪律：controller 随 entry 销毁（漏销毁=泄漏）。

### 3.4 OverflowSheet（mymind 升起面板·低频/危险集合唯一容器）

- API：`showOverflowSheet(items: List<OverflowItem(icon,label,onTap,danger,checked,grouped)>)`；modal sheet transparent 底 + barrier black 35%。
- 容器：surface 底 + xl20 圆角 + shadow black 18% blur24 offset(0,−6)；drag handle 36×4 outlineVariant 圆角 2、margin-bottom md；外 padding md、内 md…lg。
- 条目 tile：竖排 icon 26（danger→error 色，否则 onSurfaceVariant）+ gap8 + labelMedium（danger→error，否则 onSurface）+ checked 项顶部 3 间距下加 check 14 primary；tile 底 surfaceContainerHigh lg16 圆角 padding v16 h8。
- **grouped 连接组**：单容器 surfaceContainerHigh lg16 圆角内横排 Expanded，项间 VerticalDivider 1px indent10/endIndent10 outlineVariant；connected tile 无独立底、圆角改 sm。
- 点按 = 先 pop 再执行 onTap。

### 3.5 TagEditorSheet（标签编辑唯一容器）

- API：`showTagEditor(initial) → List<String>?`（保存回清单、取消 null）；`isScrollControlled` + dragHandle。
- 草稿键 `'tag_editor'`（全局唯一一份草稿）：打开时预填上次半截输入。
- 加标签（回车/＋ 同一函数）：trim 非空且不重复才加入；随后清输入框**并清草稿**（空输入也回写清空，防旧草稿残留）。
- **保存语义（怪点级）**：保存时输入框**未提交文字直接收为标签**——「打字→保存」必须产出标签（2026-10-05 用户报障「无法手动添加」根因修订）；保存清草稿。
- **取消语义**：取消时半截文字持久化为草稿不丢字（下次打开预填）。
- 形态：标题「编辑标签」titleMedium + Wrap InputChip（sm 间距，onDeleted 移除）+ 空态「暂无标签，输入添加」outline 色 + 输入行（TextField filled surfaceContainerLow md12 无边框，hint「输入标签，回车变为标签；不回车则留作草稿」+ ＋ IconButton tooltip「加入标签」）+ 底部右对齐 取消 TextButton / 保存 FilledButton。
- 键盘避让：bottom = viewInsets.bottom + xl（IME 丢失点注记：Compose = imePadding 对位）。

### 3.6 ContentCard（瀑布流通用卡）

- 卡：surfaceContainerLow 底 + xl20 圆角 + elevation 0 + clip antiAlias + margin 0（外距由瀑布流网格管）。
- 选中态：2dp primary 描边贴卡边（拍板：无对勾圆标）。
- **媒体区三分支**：① 图片条目（isImage&&hasAttachment）= 真图 cover 铺卡顶不限高（瀑布流按原图比例错落），cacheWidth 1080（4x 保竖长图不糊且限解码宽）、解码前铺主色占位（零跳动）、顶角 md12 裁切、**常态标注叠加**（列表卡即显示标注，无标注零渲染）；② note 条目正文首个行内媒体块 = 图片块真图 / 视频块封面帧，AspectRatio 4:3 + 视频块中央 play 48 白 70%，失败回落图标头；③ 其余类型 = 72px 矮图标头 icon 32 outline 色。
- 类型→图标：url=link / image=image_outlined / video=movie_outlined / audio=audiotrack / chatlog=forum_outlined / document=insert_drive_file_outlined / 其他=notes。类型→标签：便签/链接/图片/视频/音频/聊天/文档。
- 文本区：preview bodyMedium maxLines 4 ellipsis（空 =「（无文本内容）」）+ xs + 元信息行 bodySmall onSurfaceVariant 单行：`sourceApp · 相对时间 · #tag1 #tag2 · 📎(非图片附件) · 🔒(editLocked)` join ' · '。
- 相对时间：<1min 刚刚 / <60min N 分钟前 / <24h N 小时前 / <30天 N 天前 / 其余 yyyy-MM-dd（零填充月日）。
- 长按 = 进选择模式（触感由调用方给）；onTap 进详情。

### 3.7 PrivacyBlurOverlay（多任务卡防窥遮罩）

- **状态机（怪点级）**：paused/detached/hidden → 置模糊；resumed → 无条件解除；**inactive 完全忽略**——Android 启动动画/通知栏下拉/多窗切换频繁发 inactive 且不补 resumed，据此置黑=启动永久黑屏、据此解黑=真后台泄隐私（两全其美实录）。
- **启动安全网（怪点级）**：init 用当前真实 lifecycleState 初始化（防漏启动期状态）+ 首帧 postFrame resync + 600ms 后 resync（极少数机型首帧 paused 不再补 resumed → 防永久黑屏；仅确认 resumed 才解除）。
- 视觉：全屏 blur σ20 + surface 50% 罩 + 中央 lock_outline 48 onSurface 60%。
- 挂载点：app builder 最外层**覆盖所有路由（含 BottomSheet）**。
- Compose 对位陷阱：ModalBottomSheet/Dialog 在独立窗口——遮罩须挂 Activity content 层级（lessons【compose-宿主】独立窗口教训），不能只盖主 Compose 树；生命周期映射 ON_PAUSE/ON_STOP（对位 paused/hidden），ON_RESUME 对位 resumed。

### 3.8 品牌符号资产

- `nautilus.svg`：色板已重映射（#e8e4dc 线稿 = onSurface 槽位；#242833、#1c1f27 切面 = surfaceContainer 两档槽位），白底已删——**源图彩色不落一色进代码，装饰不走橘红**；Coil svg 渲染，入参 size 方形。
- `knot_diagram.png`：定位**插画**非品牌 glyph（品牌符号=鹦鹉螺兼 app 图标）；序号已剔除、方向箭头保留（用户拍板）；默认 height 96 contain FilterQuality.medium；挂工作区创建页顶。
- **中国结形态禁用于 logo/品牌**（盘长结撞联通商标——硬约束非审美）。
- 资产迁移：`assets/glyphs/` 两文件原样复制入 `native/app/src/main/assets/glyphs/`（零改动直迁，色板已在资产层）。

### 3.9 口号系统（slogans）

- 四落点键：splash / empty / about / detailFooter；远端 `config.slogans` 按 key 部分覆盖，空/缺回退本地默认。
- 本地默认（照录）：splash「收下微小的喜欢，等待被需要的瞬间。」/ empty「把零碎的喜欢收进口袋，在需要的时候开成花。」/ about「时间会模糊记忆，但你的喜好，一直在这里安放。」/ detailFooter「未必次次有用，但每次想起，它都在这里等回应。」
- 文青排版：serif + w300 + letterSpacing 1.5 + height 1.7 + onSurfaceVariant；字号映射 textTheme 双档（large=titleMedium / small=bodyMedium，**禁裸 fontSize 字面量**——架构 R7）；底色沿用主题不硬编码。

## 4. 装配面挂账（T4.2 消费，此处防丢失）

main.dart 启动装配序（原生 Application/Activity 对位时逐项对账，顺序即依赖序）：

1. lifecycle 管理器先于 UI 注册（完整捕获启动期 inactive→resumed，PrivacyBlurOverlay 正确回前台）。
2. 图片缓存水位：100MB / 500 张（长列表缩略图防爆内存；Coil memoryCache 对位）。
3. documents 路径预热（行内媒体 local:// 同步解析依赖）→ DB 预热（防首页闪空态）→ purgeDeleted（30 天物理清理）。
4. W6-a OnDeviceAsyncService.init（readBodyMd5 端口注入，服务不持有 Repository）。
5. ItemActionHandler（onEnqueued→aiQueue.kick 延迟引用；isMaskEnabled 恒 true 不做开关）→ TextCollector.load → caps.load+ensureDetected（首次检测后持久化）→ 翻译路由装配（MLKit 引擎 + caps 挂接）→ mcp.load + restoreIfNeeded（冷启自动恢复）。
6. repo.onTaskQueued 双承载 fan-out（Binder 桥 + HTTP SSE，任一缺席静默 no-op，正确性由宿主 catch-up 兜底）。
7. RemoteConfigStore.load → BackupService.load → ModelManager.load → ShareIntake.init → QueueConsumer(ReconstructorRegistry 12 项注册序见源) + AiQueueService.init（canProcess=inferenceAllowed 门控）。
8. UI 挂载（截图 RepaintBoundary 锚 = debug 桥采帧介质，native 对位 = 原生基线采集端点）；debug 桥（release 编译期剔除）启动失败 [DEGRADE] 不拖垮主 App。
9. debug 路由 `goodshare://debug/mcp`（debug-only，release 无入口）。

## 5. 对拍锚点

- 像素基线 6 组 S1（home/workspace/settings/search/mcp/add_sheet）：底色/卡色/chip 形态/导航栏选中态抽验面。
- 源测试：`test/tag_editor_sheet_test.dart`（组件契约）；toast static 泄漏坑（testWidgets 复位硬停语义——Compose 测试对位注意单例复位不播退场动画）。
- 验收走查清单：T4.1 = 组件真机渲染走查 + 基线色板抽验 + 触感两落点（danger 确认/error toast）。

## 6. 丢失点注记（shiguang 九项对号）

- IME：TagEditor viewInsets+xl 避让 → Compose imePadding。
- 进程杀恢复：tag 草稿落 DraftStore（T4.2 平台面承载）。
- 文字缩放：fontScale clamp 1.0~1.5 必须实现（丢=特大字号布局炸裂）。
- 无障碍：IconButton 中文 tooltip/label；自绘件 Semantics 中文 label 硬规则。
- 触感映射表首两落点：danger 确认=heavyImpact、error toast=mediumImpact、显式 haptic=lightImpact。
- 独立窗口：遮罩/语义树/走查对 ModalBottomSheet 独立窗口须反射扫全窗口（lessons【compose-宿主】）。

## 7. 动效意图（逐字，禁现推）

| 组件 | 参数 |
|---|---|
| OverflowSheet 条目入场 | controller 440ms；每条 Interval(start=(idx*0.08).clamp(0,0.6), end=(start+0.5).clamp(0,1)) easeOutCubic；slide Offset(0,0.4)→0；fade 0→1；scale 0.92→1 |
| Toast 入场 | 200ms 淡入 + Offset(0,−0.2)→0（≈10px 顶部下落，忌大幅入屏）easeOutCubic |
| Toast 退场 | 150ms reverse |
| Toast 档位替换 | 150ms 交叉淡化（键控重建） |
| Toast 手势 | fling 阈值 velocity.dy<−300；拖拽累计 48px |
| PrivacyBlur | blur σ20；surface 50% 罩 |
| 签名时刻动效（转盘/交叉淡化先死后生/呼吸灯/流式） | 各页面节点抽取（T4.9/T4.11），不在本清单 |

## 8. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/main.dart`（_mymindTheme + 装配序）、`lib/ui/tokens.dart`、`lib/ui/confirm_dialog.dart`、`lib/ui/feedback_views.dart`、`lib/ui/toast.dart`、`lib/ui/overflow_sheet.dart`、`lib/ui/tag_editor_sheet.dart`、`lib/ui/content_card.dart`、`lib/ui/privacy_blur_overlay.dart`、`lib/ui/nautilus_glyph.dart`、`lib/ui/knot_illustration.dart`、`lib/ui/slogans.dart`、`assets/glyphs/*`、`pubspec.yaml`（assets 登记）。
