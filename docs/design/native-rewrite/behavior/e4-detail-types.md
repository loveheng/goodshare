---
status: active
updated: 2026-11-22
---

# E4 详情批 · 类型模板族行为清单（T4.10 门前件，2026-11-22 抽取）

> 对应拆解行：T4.10 = ItemViewTemplate+Registry 对位（七类型文档流+工具矩阵）+ media3 播放器 + 字幕产物卡导出 + 关键区间附录 + PDF 内嵌预览 + OCR 并入 + 图片查看器/放大镜。
> 对应冻结契约：**C6**（富文本渲染 = ContentBody/ContentBodySliver 消费面，e4-typing.md 承载）+ 实现件（播放器/查看器/OG 卡无 §10 冻结项，按实现件对拍）。
> 生成通道只读本文 + ui-design §2.2/§4.3 + e4-detail.md（公共区已抽面）+ e4-theme-components.md（令牌）+ e4-typing.md；禁读文末白名单 Flutter 实现体。
> 公共区（标题/底栏/⋯面板/灵感区/分享/AI 会话条）已由 e4-detail.md 冻结，本清单只覆盖**类型专属区**（bodySlivers = Registry.resolve(itemType) 产物）与其依赖的播放/查看/字幕/切片/OG 数据面。

## 1. 拆解修正注记（实然 vs 设计文档——按实然冻结，文档滞后照录不修）

- **「工具箱 BottomSheet」未实现**（e4-detail.md §1 已冻结，此处只做归属切割）：ui-design §4.3 工具矩阵表的「正文末尾单一『工具』入口 → 工具箱 BottomSheet」**未实现**——实然工具全部走三级能力页（长按媒体块/条目 → 工作流页；预置链「提取并翻译」在工作流页内）。**T4.10 落装面 = 顶级条目的 capabilityHost 挂接**（kind/blockKey=topLevelKey/anchorLabel/trigger=longPress），工具矩阵表降级为本清单的**词汇表登记**（各类型工具集 = 工作流页菜单数据源，页面本体归 T4.12 块能力页）。
- **「PDF 内嵌预览（Android PdfRenderer）」未实现**：`_documentView` 实然 = 正文 ContentBodySliver（无衬线）+ _FileTile（文件名+路径 ListTile，attach_file 图标）——**无任何 PDF 渲染**。T4.10 拆解行「PDF 内嵌预览」按实然降级为 FileTile 落装 + (候) 登记防丢失。
- **「字幕产物卡」位置修正**：字幕导出/提取音轨 = **三级能力页调用的函数**（exportSubtitles/extractAudioTrack），不在二级详情页渲染任何卡；二级面唯一关联 = 视频全屏播放器的字幕轨叠层（block-artifact-workflow.md 拍板 2 字幕→播放跳帧联动）。
- **OCR 并入 = bodyText 消费**：image 类型无独立「OCR 文本区」——OCR 产出并入 human_md/bodyText，经 ContentBody 渲染（媒体附文同 ContentBody 通道，消除裸 SelectableText 降级）。T4.10 拆解行「OCR 文本并入显示」即此消费面，无独立组件。
- **「图片查看器/放大镜复渲染」切割**：二级面 = 图片展示（AnnotatedImage 常态标注叠加）+ 全屏查看器（InteractiveViewer，**复渲染**底图+常态标注）；**放大镜（AnnotationLoupe 复渲染法）宿主 = 标注编辑器 = 三级能力页 = T4.12 面**——技术纪律现在登记（复渲染而非截屏：镜内再渲染一遍图层，实时截屏法 60fps 拖拽掉帧弃用；镜中只画原图+当前操作标注本体线，无选中态/其他标注/吸附线），落装挂 T4.12，禁丢。
- **document 衬线口径修正（T4.9 实现回写）**：`_documentView` 的 ContentBodySliver 未传 serif → document 正文**无衬线**；T4.9 轮实现的 ARTICLE_TYPES={note,url,chatlog,document} 已按实然摘除 document（2026-11-22 修正，DevDetailPage.ARTICLE_TYPES={note,url,chatlog}）。
- **OG 卡网络图**：封面 Image.network cacheWidth 720（非 GoodshareImage 统一封装——OG 卡例外照录）；errorBuilder 整块隐藏（SizedBox.shrink）；loadingBuilder = 8px 高 surfaceContainerHighest 底条。

## 2. Registry 与文档流骨架（逐字照录）

- **Registry**：`Map<itemType, ItemViewBuilder>` 七类型注册：note/chatlog→textView；document→documentView；url→urlView；image→imageView；video→videoView；audio→audioView；`register()` 扩展点（新增类型=实现+注册零框架改动）；`resolve()` 未注册类型回退 **textView**（fallback）。
- **bodySlivers 只含类型专属区**：标题在 AppBar（T4.9 已落）、TLDR 折入摘要卡（P0-3）、标签卡在灵感区（2026-10-05 撤只读区防双标签栏）、机器态独立二级页（P1-5）——均已在 e4-detail.md。
- **虚拟化分派**：文本类（textView）走 SliverList 虚拟化（ContentBodySliver）；媒体类（image/video/audio）走 SliverToBoxAdapter 包盒；T4.9 已按 richBlockItems 统一外层虚拟化——对位差异照录：**媒体区的包盒不变，文本区并入外层 LazyColumn**。
- **空态**：textView body 空 → `_EmptyView('暂无内容')` bodySmall；audio/video 无附件 → `_EmptyView('无音频文件'/'无视频文件')`。

## 3. 逐类型文档流（照录）

- **note/chatlog（textView）**：bodyText → ContentBodySliver（serif: **true**）。
- **url**：OG 卡（有 ogFromMachineJson 才渲染，无则与 textView 完全一致）+ textView。OG 卡：surfaceContainerHigh 底 + Radii.md 圆角 + outlineVariant 描边 + clip antiAlias + margin bottom md；封面网络图 cover cacheWidth 720 → siteName（labelSmall primary letterSpacing 0.5）→ title（titleMedium w600）→ description（bodySmall onSurfaceVariant maxLines 3 ellipsis）；各字段 null 逐层缺省。
- **document**：bodyText 非空 → ContentBodySliver（**无衬线**）；恒追加 _FileTile（attach_file 图标 + 文件名单行 ellipsis + 完整路径 bodySmall 单行；path 空零渲染）。
- **image**：hasAttachment → capabilityHost(GestureDetector(onTap=全屏查看) → ClipRRect(md) → AnnotatedImage(fit cover, placeholderColor=colorFromMachineJson(主色调占位灭白闪), aspectRatio=item.aspectRatio))，kind=image、anchorLabel='图片条目'、blockKey=topLevelKey、trigger=longPress、previewFile；bodyText 非空 → ContentBody（附文，padding top sm）。「看在二级、动在三级」：标注编辑只在三级，二级常态叠加。
- **audio**：!hasAttachment → 空态；capabilityHost(MediaAudioBar(blockId='top-audio-$itemId', source=path, initialDuration=mediaDurationMs))，kind=audio、anchorLabel='音频条目'、blockKey=topLevelKey；bodyText → ContentBody。**媒体前置**（盲点 C 拍板）：播放器第一视觉，长转写不沉底。
- **video**：!hasAttachment → 空态；capabilityHost(_VideoPlayer)，kind=video、anchorLabel='视频条目'、blockKey=topLevelKey；bodyText → ContentBody；clipsJson 非空 → **关键区间列表**（附录）。

## 4. 音频播放面（页面级服务单例，SSOT rich-text-media.md §3）

- **单实例红线**：严禁 sliver 块内实例化播放器——页面级唯一 AudioPlaybackController（InheritedWidget 下发，离开页面释放）；块/条 widget 只订阅不持有。
- **AudioPlayerHandle 接口**（依赖收敛，测试注入 fake 统计实例数）：load（**local:// 统一解析为绝对路径 = 播放链路唯一收口**；http(s) setUrl 否则 setFilePath）/play/pause/seek/probeDuration（**临时 player 探测后销毁，不占播放句柄**）/positionStream/durationStream/playingStream/disposeHandle。
- **JustAudioHandle 行为**：播完自然停止**回零待重播**（completed → seek 0 + pause）。
- **AudioPlaybackController**：activeBlockId（当前/最近激活块）；error 仅 active 块显示（'音频加载失败'，[DEGRADE] 留痕）；**会话内 source→时长缓存**（durationFor 首次探测入缓存/cachedDuration 同步读）；toggle(blockId, source)=播它暂停它/播别的自动切歌（单实例互斥）；seek；**release(blockId)：块 dispose（滑出缓存区）时正在播自动暂停——sliver 回收即停，内存红线由机制保证**。
- **MediaAudioBar**（共用件，行内块与顶级区同款）：initialDuration 非空秒显跳过探测；降级档（degrade=true 兼容性存疑格式如 .amr）或**无服务作用域 → 静态文件卡**（同壳：audiotrack_outlined 18 + label（'该格式暂不支持内嵌播放'/'音频附件'），绝不自行实例化播放器）；卡壳 = surfaceContainerHighest（可覆写低一档）+ Radii.md + **outlineVariant 描边恒定**（结构分层拍板：色阶差在深浅主题都可能糊）+ _AudioWaveDecoration 底纹（横向浅晕+波形点阵 alpha 0.18/0.07，**装饰非真实振幅**——真实振幅只在录音弹框，禁混淆）+ Clip.antiAlias + Column 包 Expanded（ParentData 坑：Decoration/Padding 非 Flex）。
- 信息行：play/pause icon 20 **primary**（动作语义橘红）+ label（默认'音频'）bodySmall 单行 + active 时 'pos / dur'、非激活有时长时仅 dur（onSurfaceVariant）；**整卡波形进度轨**（2026-10-09 拍板）：已播实色 onSurfaceVariant / 未播 alpha 0.25；点卡=播放/暂停（opaque）；横拖 seek（**draggable=hasDuration——无时长只渲染浅纹不可拖**）。
- **Ticker 逐帧刷新**：播放态 createTicker 每帧 setState（进度绝对实时，不依赖 positionStream 节流）；暂停/非激活停 Ticker 零常驻。

## 5. 视频播放面（常驻播放器 + 全屏播放器）

- **常驻播放器（顶级区 _VideoPlayer）**：VideoPlayerController.file；initialize → ready（errorDescription → '视频文件加载失败：$desc' **R1 原样**；catchError → '视频文件加载失败：$e'）；**未初始化前用预存时长（mediaDurationMs）显示总时长，禁 '0:00'**。
- **点按视频区 = 播放/暂停切换**（整块可点，无实体播放钮，opaque）；暂停态居中播放箭头（**手势提示非按钮**：半透明黑圆 black45 + 白箭头 48，与 media_blocks 视频块同款）。
- **进度行**：状态 icon 24（非按钮）+ 当前 mm:ss + Slider（**max 必须显式总时长——漏 max 时 value(毫秒) 被钳到默认 1.0，一播放进度条就跳末尾**（关键坑照录））+ 总时长 + 全屏 IconButton（ready 才可点，tooltip 全屏播放）。
- **jumpTargets chips**：clipsJson 段起始 seekTo chips（'标记 mm:ss' ActionChip compact labelSmall，ready 才可点；error/_ready 前不渲染）。
- **全屏（showInlineVideoPlayer）**：行内视频唯一播放出口，**不常驻**；`startAt` 必带（顶级视频转录稿跳转依赖 seek，点了全屏从头开始=体验事故）；**先暂停常驻播放器**（双 controller 双解码出声）；**退出回传位置**（关闭钮 pop(position)）→ 调用方 seekTo 同步；**走系统返回手势拿不到 → null = 调用方保持原位不猜测**；**退出不自动续播**（位置已同步，续播交给用户）；就绪后**自动播放**（进全屏=我要看）。
- 全屏页：黑底 Scaffold + 透明 AppBar（leading=关闭 IconButton 回传位置，title=label 白 titleMedium）；**Expanded 钉视频区**（竖版 720×1280 在窄屏 AspectRatio 高 588dp + 控制行必竖向溢出——2026-10-01 真机「斜黄条」实录，Expanded+Center letterbox 消除）；点按画面切播放/暂停；进度条 max 同坑（**未初始化 duration=0 时退化取 1 防除零**）；**字幕轨叠层**：`_cueAt` 二分定位（s < start → 左；s > start+max(duration,4) → 右；命中 line(mode)），底部浮层 AnimatedSwitcher 200ms（黑底 black54 + Radii.sm + 白字 height 1.4，暂停态恒显当前 cue）；字幕模式 = sourceOnly（顶级播放器）；**装载失败 [DEGRADE] 降级为无字幕轨**（增强非必需）；blockKey 约定 = 'local://{url}'。
- **media3 对位注记**：just_audio/video_player 的原生对位 = media3 ExoPlayer（Media3）：AudioPlayerHandle 接口保留（fake 注入测试），load/probe/streams 语义 1:1，播完回零语义对齐（completed→seek 0+pause → media3 ENDED 态等价处理）。**流回调三件套教训**（lessons 正文【Flutter】实录：详情页退出后 setState after dispose——just_audio 三流 listen 未存引用+dispose 未取消+部分回调未判 mounted）→ media3 侧 Listener 一律三件套：订阅存引用 + 回调判生命周期（isAttached/composition disposed）+ dispose 里 removeListener（video_player addListener/removeListener 对称 = 正确范本）；播完回零由 ENDED 监听实现。
- **字幕数据面**：SubtitleMode{sourceOnly/bilingual/separate}（bilingual=cue 双行原文\n译文；separate=译文单独文件）；AsrCue{start 秒,duration 秒,text,translation}；SubtitleFile{path,ext('srt'/'vtt'),lang(null=主文件)}，label='SRT'/'SRT·中译'；译文文件名规则 `{itemId}.{lang}.srt|.vtt`（translationLangOf 纯函数）；SubtitleStore：documents/subtitles/ 目录，条目级 {itemId}.srt|.vtt，块级 stem = blockKey 去 local:// 前缀后 `/`→`_`；exists()（导出入口显隐）+ **listFiles 列主文件+全部译文文件（此前译文只落盘不展示=用户拿不到，翻译产出必须可见）**。
- **字幕导出（exportSubtitles，三级能力页调用）**：listFiles 空 → toast '暂无字幕产物'；BottomSheet 列文件（icon：lang null ? subtitles_outlined : translate，size 18；'导出 ${label}'）→ SharePlus 分享。
- **提取音轨（extractAudioTrack，三级能力页调用）**：无附件静默返回；格式 BottomSheet（AudioExportFormat.values，标题'导出为（默认无损复制，不重编码）'）→ toast '正在提取音轨…' → AudioExtractor.extract(path, format, itemId) → 失败 toast error '提取失败：${error}'；成功 SharePlus。原生对位 = MediaAudioExportEngine（:app 已落 E2）。

## 6. 关键区间附录（_ClipsList，视频文档流末尾）

- 标题 '关键区间（N）' labelMedium onSurfaceVariant + 间距 sm。
- 每段卡：surfaceContainerHighest 底 + 8dp 圆角 + padding sm + margin bottom sm；首行 'mm:ss → mm:ss（时长 mm:ss）' labelMedium（秒数四舍五入 `s~/60:${(s%60).toString().padLeft(2,'0')}`）。
- 状态分派（**note 优先于状态推断——失败/空产出/摘要未生成都明说**）：marked → '已标记（未处理）——标记仅记时间点，处理后才算收藏完成'（bodySmall）；text 空 → note ?? (processing ? '处理中…（AI 任务队列可查进度）' : '暂无文本')，failed 色 error 其余 onSurfaceVariant；有 text → SelectableText(text) + 摘要非空 '摘要：${summary}' SelectableText bodySmall + note bodySmall onSurfaceVariant。
- 状态常量：marked/processing/done/failed（parseClipsJson 容错，缺省 marked）。

## 7. 图片面（AnnotatedImage + 全屏查看器）

- **GoodshareImage 统一封装**（规则二 cacheWidth 陷阱）：Flutter imageCache 以「源+解码参数」为键，同一图列表 96/详情原图=两个缓存对象重复解码内存翻倍——**全 App 缩略图/大图口径集中此处**；文件/网络双出口（行内块与顶级区共用，**禁两套实现**）；gaplessPlayback；placeholderColor 主色占位灭白闪（frame==null → Container(color)）。
- **AnnotatedImage 常态标注叠加**（2026-10-06 拍板：标注不进编辑页才可见）：等比容器纪律（**容器严格按图自身宽高比 AspectRatio → cover 即满铺无 letterbox，叠加层 Positioned.fill 同尺寸归一化零漂移**）；比例优先级 = 显式传入（item.aspectRatio）> session 级缓存 > 首帧探测回填（ImageStream 监听，同 provider key 不二次加载）> 默认 4/3；无标注零渲染（AnnotationOverlayView 内部 shrink）。
- **全屏查看器（showImageFullScreen）**：rootNavigator push fullscreenDialog；**黑底 + InteractiveViewer(maxScale 5) 双指缩放拖移 + 点按任意处关闭**（全屏浮层必须有可见出口——手势即出口）；**SizedBox.expand 紧约束**（Center 松约束会让 Image 按解码原始尺寸摆放=屏幕只装中间一块，2026-10-04 真机「图片太大」实录）；itemId 非空 → AnnotatedImage 叠加常态标注（fit cover 满铺），否则纯图 contain；**cacheWidth=(dpr×屏宽).round()** 统一解码口径；错误态 '图片无法读取' white70；调用方预判文件存在（丢失卡不进查看）；file/networkUrl 二选一 assert。

## 8. 对拍锚点

- 源测试：`test/audio_playback_test.dart`（播放服务单实例/fake 注入统计）、`test/og_metadata_test.dart`（ogFromMachineJson 解析契约）、`test/subtitle_test.dart`（SubtitleStore 文件名契约/translationLangOf/AsrCue.line 模式分派）、`test/video_clips_test.dart`（parseClipsJson 容错/状态分派）——原生镜像向量按域落 :core/:app。
- 真机走查：七类型文档流逐型（含空态/无附件态）+ 播放三交互（点卡切歌互斥/横拖 seek/sliver 回收即停）+ 视频全屏带进度进出 + 图片双指缩放点按关闭。
- 无像素基线组 → 结构断言 + 走查。

## 9. 丢失点注记（shiguang 九项对号）

- **内存红线**：音频 sliver 回收即停（release 机制）；图片 cacheWidth 全局统一口径（GoodshareImage 单点）；OG 封面 cacheWidth 720。
- **进程杀恢复**：播放器无跨进程态（位置/时长会话级）；字幕/切片产物落盘即恢复。
- **权限态**：全屏查看器 file 存在性由调用方预判（丢失卡不进查看）。
- **状态观测**：音频 error 仅 active 块显示；视频 R1 失败原因原样（errorDescription 原样透出）。
- **本地路径收口**：local:// 解析唯一入口 = 播放链路 load；`local://{url}` 同时是块字幕 blockKey 约定（两消费点，禁另造）。

## 10. 动效意图（逐字，禁现推）

| 项 | 参数 |
|---|---|
| 字幕叠层切换 | AnimatedSwitcher 200ms（ValueKey=cue 文本） |
| OG 封面加载中 | 8px 高 surfaceContainerHighest 底条（loadingBuilder progress 非 null 时） |
| 视频暂停箭头 | 恒显无动画（手势提示） |
| 其余（Slider/Ticker/chips） | 组件级默认；Ticker 每帧刷新非动画 |

## 11. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/ui/item_view_template.dart`（Registry+七类型+OG/切片/字幕导出/音轨提取）、`lib/ui/audio_playback_service.dart`（页面级播放服务）、`lib/ui/media_blocks.dart` §MediaAudioBar/§showInlineVideoPlayer/§SubtitleScope（共用件——行内块本体归 T4.12）、`lib/ui/image_viewer.dart`、`lib/ui/annotated_image.dart`、`lib/ui/goodshare_image.dart`、`lib/ui/annotation_loupe.dart`（放大镜复渲染纪律登记，宿主 T4.12）、`lib/ai/subtitle.dart`、`lib/ai/video_clips.dart`、`lib/ai/url_extract.dart`（OgMeta）、`test/{audio_playback,og_metadata,subtitle,video_clips}_test.dart`。
