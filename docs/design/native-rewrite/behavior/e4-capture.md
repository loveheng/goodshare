---
status: active
updated: 2026-11-22
---

# E4 采集链路行为清单（T4.13 抽取，2026-11-22）

> 对应冻结契约：**无新增**（实现件；写路径契约 = E1 已落 `CollectCommand`/`AppendSegmentCommand`/`MigrateAttachCommand` C4 面，本域只组装消费）。
> 生成通道（T4.13 Kotlin）只读本文 + ui-design §3/§4.6/§4.9 + e4-home.md §3（＋ 菜单壳）/e4-typing.md（作曲器已落面）+ lessons share_intake。
> 已落位面勿重造：`:core` CollectCommand/AppendSegment/MigrateAttach 全族（E1）、`Repository.recentMergeItems`（:187）、`mergeWindowMs`（ItemActionHandler:55）、`InboxItem.attachState/collectMode`、`core.composer.LocalMedia`（local:// warm/resolve/toLocalUrl + MediaTrashSession，T4.2/T4.11）、`wiring.MediaPaths`（T4.2，documents 基目录=filesDir/app_flutter 同源 Flutter path_provider）、`:core` DocumentScanCapability+DocumentScannerPort（E2 T2.7，MLKit 实现待 :app 装配）、QuickNoteBar/EditorInsert 的 T4.13 锚 Toast 三处（QuickNoteBar:60/QuickNotePanels:155/SettingsPage:418）。

## 1. 系统分享接收（ShareIntake，receive_sharing_intent 摘除）

- **AndroidManifest 声明（原生缺=本节点施工件）**：MainActivity 增 SEND + SEND_MULTIPLE 两 filter，均 `category DEFAULT` + `mimeType */*`（Flutter android/app/src/main/AndroidManifest.xml:47-57 逐字同源；原生 Manifest 现仅 MAIN/LAUNCHER + MCP service filter）。
- **事件归一**：冷启（Activity 已被分享拉起，onCreate/onNewIntent 双口）+ 存活期新分享（onNewIntent）；SEND 取单件、SEND_MULTIPLE 取 ArrayList 并平铺。**payload 形状坑（lessons share_intake）**：字段以平台实现源码取证为准，禁凭字段名假设——Flutter 版实证 receive_sharing_intent 1.9.0 把 EXTRA_TEXT 写进 `path` 而 `message` 恒 null；原生自接 intent 后对应坑位=EXTRA_TEXT 是 CharSequence、EXTRA_STREAM 是 Uri（可多个），文本与附件分类语义按下条 classify 保持。
- **classify 语义（照录实然）**：text 型 → `(message 非空白 ? message : path).trim()` 进 texts（原生对位：EXTRA_TEXT 直接进 texts）；url 型 → path.trim() 进 texts（原生无独立 url 型，EXTRA_TEXT 一体）；image/video/file → files。空白文本丢弃。
- **入库一律经 ItemActionHandler（CollectCommand）**——与手动添加、MCP add_item 同源（Human-AI 对称性写必走动作层）；sourceApp 恒 = **「系统分享」**（插件 1.9.0 不提供来源 App 信息，统一记名便于溯源——原生也拿不到，照录）。
- **分型直存（2026-10-06 拍板）**：图片/音频/PDF 恒走复制路径（copyToAppDir → owned，不依赖 persist 授权、不进迁移清单、备份白名单天然覆盖）；**仅视频（非 PDF）走引用 ref**（大视频复制双份代价压倒收益，2026-09-29 D3 拍板）；引用模式关闭时全部复制。
- **ref 路径**：rawFilePath=源 URI 原样、attachState=ref；摄入时即刻 `takePersistableUriPermission`（要求源 app 授 FLAG_GRANT_PERSISTABLE_URI_PERMISSION——系统相册/文件管理器多授；未授/SecurityException/IllegalArgumentException 吞为失败留痕不阻断，条目仍 ref，由迁移清单页兜底）；**file:// 非 content:// 无需持久化**。
- **owned 路径**：copyToAppDir 失败（源临时 URI 已回收等）→ **丢弃该附件**（continue 非报错）；humanTitle=baseName，**>60 字符截断加 …**。
- **尺寸/时长前置探测（渲染零抖动）**：图片摄入解码头取宽高比（probeImageAspect，失败 null 不挡）；音视频探测时长 ms（probeMediaDuration，失败 null 不挡）；随 CollectCommand aspectRatio/mediaDurationMs 落库。
- **PDF 判定**：mimeType 优先（application/pdf 小写比较），缺失时扩展名 `.pdf` 兜底（部分分享方不填 mimeType）。
- **防重入**：_busy 门（事件流可能重放，处理中再入直接丢）；处理完 reset 清意图（原生对位=消费完 extras 置空/忽略后续同 extras 重复投递）。
- **文本走 TextCollector.collectText（见 §2）**，分享路径不传 tags；异常整批 catch 留痕不崩（debugPrint），**无用户可见 Toast**（后台静默落库，实然照录）。

## 2. TextCollector 文本收集（分散/合并模式）

- **职责**：策略层（选哪条链），不做约束——落库/追加经 CollectCommand/AppendSegmentCommand，窗口与模式校验动作层再拦一次（防呆下沉）；MCP add_item 不走本服务永远独立成条。
- **模式存储**：SharedPreferences 键 **`collect_mode`**（原生 PrefsPort 同文件 flutter. 前缀口径——**注意：此键 Flutter 侧直接存 'collect_mode' 无前缀还是带前缀以实然 PrefsPort 映射为准**，值 ∈ {scatter, merge}，非法值归 scatter；load 启动读，setMode 设置页调用）。
- **合并判定**：merge 模式 且 parseCollectedText 归类 == note 才并链（**纯 URL 段不参与合并始终独立成条**——否则 summarize_url 无法单独处理；2026-09-27 实现期收窄仅 note 段进链）。
- **选链**：recentMergeItems(sourceApp, limit=5) 同源候选，取 createdAt 与末段 appendix.ts 较大者，≥ 窗口起点（now − mergeWindow，滚动计算）即追加（AppendSegmentCommand）；无候选/超窗 → 开新链（CollectCommand collectMode=merge）；**append 动作层窗口校验二次拦截语义已落 E1**。
- **返回**：落库条目；空文本（trim 后）返回 null。
- **速记便签共用**：QuickNoteSheet/QuickNoteBar 保存路由（tags 参数=速记「标签」按钮挂的标签随条目落库）。

## 3. 文本/链接归一（parseCollectedText）

- 纯 URL（`https?://\S+` 首个匹配，剔除后余空且原文==URL）→ type=url，title=null。
- 「标题\nURL」→ type=url，title=**URL 外剩余文本的首行**（经 titleToPlain 剥 md 行内标记与行首 `#`，剥空按无标题）；text 恒存原文全文。
- 其余 → type=note，title=首行剥壳纯文本（**>80 字符截断加 …**，剥空 null）。
- 正则 caseSensitive:false；URL 匹配取 **firstMatch**——**首 URL 命中即归 url**：剔除首 URL 后余文非空 → 余文首行经剥壳作标题（多 URL 文本同样归 url，镜像测试逮住抽取稿失真后按实然冻结，2026-11-22）。

## 4. 附件落盘（copyToAppDir / appShareDir）

- appShareDir = `<documents>/shares/`（不存在递归创建）；copyToAppDir：源不存在返回 null；目标名 = `<毫秒时间戳>` +（ext 存在且 ≤8 字符 ? `.ext` : 空——**ext >8 字符整段丢弃不带扩展名**）；copy 失败 catch 返回 null（留痕）。
- 产物绝对路径直接落 raw_file_path（shares 目录内相对 documents）；渲染/播放层经 local:// 口径动态解析（`toLocalMediaUrl`/`resolveLocalMediaSrc` 已落 :core LocalMedia——**禁止写绝对路径进内容** SSOT）。
- 落位注记：原生 documents 基目录 = filesDir/app_flutter（MediaPaths T4.2 已对齐）；shares 目录与复制函数 = 本节点施工件（作曲器媒体插入链路已有等价复制面则复用，不双实现——生成通道先读 EditorInsert 现状）。

## 5. 顶部 ＋ 菜单（壳已落 T4.3，动作面=本节点）

- 壳实然（e4-home §3 已抽）：BottomSheet 三项（拍照 photo_camera / 扫描文档 document_scanner / 导入资源 file_open），现挂锚 Toast「采集面 T4.13」。
- **拍照 → AddSheet(initialType=image)**（不是直接拉相机——一步直达指跳过类型网格，落图片分支仍见两钮，实然照录）；**扫描文档 → §7 docscan 流**（无面板直达相机流）；**导入资源 → AddSheet() 全类型网格**。
- ui-design §3 写「下拉菜单」——实然 BottomSheet（e4-home 已按实然冻结），维持。

## 6. AddSheet 添加面板 + QuickNoteSheet 分类型表单

- **AddSheet 容器**：宿主 showModalBottomSheet `isScrollControlled+useSafeArea` + DraggableScrollableSheet（initial 0.6 / min 0.4 / max 1.0）内 SingleChildScrollView（= 可拖拽全屏面板，非 ui-design 所写「下拉菜单」）；键盘避让 viewInsets.bottom 顶起。
- **类型网格**（未选型态）：标题「添加」+ 2 列网格 7 项（便签/链接/图片/聊天/录音·音频/视频/文档），tile = surfaceContainerHighest 底 16 圆角 + 图标 22 primary + 文案 bodyLarge，aspect 3.2；选型 unfocus + 切换。
- **选中态**：标题「添加{类型label}」+ 左上返回箭头（arrow_back_ios_new 18，回类型网格）；body 切 QuickNoteSheet(initialType)。
- **QuickNoteSheet 逐类型 body**（sourceApp：无模式=「速记」，有模式=「手动添加」）：
  - url：单行 TextField autofocus keyboardType.url hint「粘贴链接地址，保存后自动离线抓取网页正文」+ 保存钮 → collectText（parseCollectedText 归 url）→ 成功清草稿+关面板+Toast「链接已收集，后台抓取正文中」。
  - note/无模式：4 行 TextField hint「速记一段话…（合并模式下同源连续速记会追加为一条）」+ 拍照收集 IconButton + 保存 → 成功 Toast「已收集」。
  - image：两钮「拍照收集」/「相册选图」→ ImagePicker maxWidth **2400** → copyToAppDir → CollectCommand(typeImage, humanTitle=「拍照 HH:MM」) → Toast「图片已收集」。
  - chatlog：单钮「选择聊天截图」（相册图，asChatlog）→ 入库 provisional **typeImage**（AI 管线重分类 chatlog）→ humanTitle「聊天截图 HH:MM」→ Toast「截图已收集，待 AI 识别为聊天」。
  - video：单钮「选择视频」→ 相册 → _saveAttachment（humanTitle=文件名）→ Toast「视频已收集」。
  - audio：行内「录音 IconButton」（录音中变 stop + 红字「录音中…」；停止即存 CollectCommand humanTitle「录音 HH:MM」）+「选音频文件」OutlinedButton（FileType.audio）；copyToAppDir 失败兜底用原路径（`?? path`，实然照录）→ Toast「音频已收集」。
  - document：单钮「选择文档」→ FilePicker custom 白名单 **pdf/doc/docx/xls/xlsx/ppt/pptx/txt/md/csv/epub**（单文件）→ Toast「文档已收集」。
- **草稿**：文本类（无模式/url/note）draftStore 键 **`quick_note`** DraftController（800ms 防抖 + **退后台强制 flush** 监听 onBackgrounded；提交成功 clear；失败**不清草稿**面板留原处可重试）。
- **失败感知（R1）**：媒体保存失败 Toast「文件保存失败」/「图片保存失败」；CollectCommand 异常 Toast「收集失败：{e}」——禁 catch 吞掉按钮「点了像没点」。
- **录音退出防护**：录音中 PopScope canPop=false（系统返回/drag-dismiss/barrier 点按同走 pop disposition）→ 确认弹窗「丢弃正在进行的录音？/关闭面板后这段录音不会被保存。」（继续录音=留在面板 / 丢弃 danger 钮=停录即弃不收集）。
- **空文本**：保存空文本 Toast「先写点什么吧」。
- **原生对位注记**：QuickNoteSheet 是 AddSheet 的表单面，与 QuickNoteBar（T4.11 已落全量作曲器）**并存两面**——生成通道评估复用作曲器组件族（EditorInsert/媒体卡/标签）挂进 AddSheet 分支，行为语义按本节逐条对齐；**拍照 2400 降采样与 image_picker 逐像素对拍**挂 (候)（T4.11 已登记）。

## 7. 扫描文档（DocumentScanCapability 消费流）

- **入口语义**：前台调起系统相机 UI，不经队列、不写已有条目——**产出直接新建条目**；**没有 MCP 工具、不进 ReconstructorRegistry 队列路由**（handles 仅契约占位；AI 无法调起相机）。
- **环境门控（GMS）**：ensureReady 恒 ready（**禁 GoogleApiAvailability 脆性预检**——OCR 教训：国内无 GMS 设备误关入口）；运行时优雅降级：点击才调 scanner，无 GMS 抛 PlatformException → gmsUnavailable → Toast reason「文档扫描不可用：设备无 Google Play 服务（GMS），无法调起系统扫描」。
- **扫描参数**：DocumentScannerOptions formats {jpeg, pdf}；timeout **120s**（相机流耗时不可预估，仅防极端挂起）；用毕 close。
- **入库**：machineJson `document_scan: {images: [...], pdf: uri}`；images 逐页 copyToAppDir → CollectCommand(typeImage, sourceApp=**goodshare.docscan**, humanTitle=「扫描文档」)；**images 空且 pdf 非空 → typeDocument 导整本 PDF**；保存失败计数 failed；copyToAppDir 先落私有目录（扫描器返回路径可能被系统清理）。
- **Toast 语义**：成功「已添加 N 个扫描页」/ 有失败「已添加 N 个扫描页，M 个保存失败」（success）/ 未扫描到「未扫描到内容（已取消）」note / 异常「文档入库中断：{e}」（error）；成功后 reload 主列表。
- 落位注记：`:core` DocumentScanCapability 已落（E2），DocumentScannerPort MLKit 实现待 :app 装配（E2 T2.7 验收面）；UI 流（inbox_page._scanDocument 对位）= 本节点。

## 8. 录音弹框（audio_record_sheet 全量形态）

- **统一录音入口**（2026-10-03 拍板：速记条与详情页编辑统一；语言选择不在本框——转写语言走 ASR 模型档位 SSOT，「随条目带语言」管线未建不做假 UI）。**落位注记：T4.11 已落最小录音框（RecordSheet，MediaRecorder AAC/MPEG_4 → shares m4a）——本清单为全量形态对位，生成通道按现 RecordSheet 扩展（波形/暂停/上限），禁双实现。**
- 交互：**打开即录**（先 hasPermission——缺麦克风权限 Toast「缺少麦克风权限」并关面板）；暂停/继续（灰圆 72dp，未起录禁用）；橙色停止 = 完成回传路径（onSaved 由调用方 toLocalMediaUrl 插入）；右上 × = **丢弃并删半成品文件**；**最长 5 分钟自动停止**（kAudioRecordMaxDuration）。
- 计时：Stopwatch 与状态流同源（record 起表/暂停停表，start 幂等）；显示 `MM:SS / 05:00` headlineMedium（已录 onSurface/上限 outline）；**乐观置态**起表（平台事件作同步备份）。
- **波形点阵**（CustomPaint→Canvas 对位）：中线基线点距 **6dp**，点数=屏宽/6 下取整，播放头=中央；左段（已录区间）按振幅历史长高（3+amp×60，h≥2.5 基线），**距播放头越近样本越新（尾部）**；振幅订阅 100ms 周期，dBFS（−160~0，常驻 −45 以下≈静音）→ 0~1 映射 `(1 + a/45).clamp(0,1)`；历史点数上限 **56**（超出左移丢弃=滚动波形）；线色 onSurfaceVariant 45%，播放头 primary 3.5 宽。
- **坑（真机实证照录）**：**订阅必须先于 start**（record 插件振幅监测由状态流驱动，start 后订阅错过初始 record 事件 → 波形全平/计时哑火）；首帧后 addPostFrameCallback 再起录（initState 内直接用 inherited 抛异常弹框永不出现）；dispose 兜底（弹层被系统回收仍在录 → 停录并删半成品，防僵尸文件，stop 失败 DEGRADE 留痕）；半成品删除尽力而为（临时文件泄漏无害）。
- 产物路径：appShareDir/`<毫秒 ts>.m4a`；路径写回应用分享目录，调用方拿路径自行插入/替换。
- 视觉：surfaceContainer 底 xl20 圆角，水平 lg/垂直 md 内距，外层左右 sm 边距 + SafeArea bottom；停止钮=primary 实心圆 72dp stop 图标 34；禁用态 40% alpha（**禁 M3 半透明罩口径同 T4.3 CTA**）。

## 9. 自建拍摄页（note_video_capture_page）

- **拍板背景**：原路径拉系统相机（image_picker ACTION_VIDEO_CAPTURE + EXTRA_DURATION_LIMIT）无法叠进度 UI、60s 自动停不可感知 → 自建取景器（2026-10-01 拍板「自建拍摄页＋进度环」）。原生对位 = **CameraX**（todos 指定；camera 插件摘除）。
- **职责边界**：本页只负责「拍到一段 ≤maxDuration 的 mp4」pop 回文件路径；白名单/大小/时长门槛与入库一律照走作曲器既有链路（§10），**本页零写库**。
- 相机初始化：可用摄像头取**后摄优先**（无后摄退第一个）；ResolutionPreset.high；初始化失败/权限拒绝给可行动文案（CameraAccessDenied[WithoutPrompt] → 「缺少相机/麦克风权限，请在系统设置中允许后重试」，其余「相机启动失败：{code}」）+ **重试钮**；无摄像头「设备没有可用摄像头」；非错误未就绪态转圈。
- 快门（84dp）：未录 = 白圆 64dp 内无图标 + 外圈进度环 strokeWidth 5 primary/底 white24；录制中 = 红圆（error）内 stop 白 32 + **进度环同步走满**；点按切换 start/stopVideoRecording。
- **60s 自动停**：100ms ticker，elapsed ≥ maxDuration 即 _stopAndReturn（去重 _finishing 防 double-stop CameraException）；**倒计时文案已移除**（进度环即时间唯一表达，2026-10-01 拍板）。
- ×= 取消：录制中先停录并**删临时文件**（cache 目录未入库产物防孤儿；删除失败 DEGRADE 留痕不阻断）→ pop(null)；黑底 Scaffold；左上 close 白色。
- 停止成功 pop(file.path)；停止失败「录制停止失败：{code}」红字留页可重试。
- 落位注记：T4.11 EditorInsert 已挂视频门槛兜底（CaptureVideo 无时长门控挂 (候)——本页落装即释放该锚）；页面作用域 fullscreenDialog push。

## 10. 便签视频门槛策略（note_video_policy）

- SSOT=note-video.md §2（2026-10-01 拍板）：**用户只感知时长不感知字节；同一条规则两条路径不同时机——拍摄前置限制（60s 自动停）、选择后置校验**。
- 拍摄上限 noteVideoCaptureMaxDuration = **60s**；相册时长提示阈值 = **5min（非阻断**提示，长视频归档合法诉求）；相册大小拦截 = **100MB（阻断**「视频过大」建议剪短）；格式白名单 **mp4/mov**（双端原生可播不转码；**.webm/.avi/.mkv 硬拦截**「暂不支持该格式」；不含 m3u8——附件态无流媒体概念）；彻底不用 FFmpeg 转码。
- 后置校验序：ext 白名单 → 文件大小（读失败=unreadable 阻断）→ 时长探测（MediaMetadataRetriever 只读元数据不解码，失败 null 不阻断）→ >5min tooLong 非阻断提示；blocking = unsupportedFormat/tooLarge/unreadable。
- **落位注记**：作曲器消费面（选择视频入口调用校验）T4.11 已挂兜底；常量集中不散 UI（「几乎必然随真机数据调整」）。

## 11. 附件迁移清单页（attach_migration_page + service）

- **入口**：设置页数据组「附件迁移」tile（T4.6 装配锚现挂 Toast）→ push 路由页；AppBar 标题「附件迁移」。
- **数据**：repo.listRefs()（attach_state=ref 全量）；RepoAutoReload 联动。
- **三态分组**：可迁移（原件当前可达）/ 失效（原件已不可访问，isRef 且有失败原因）/ 已迁移成功（本次会话即时反馈组）。
- **一键迁移全部**：FilledButton.icon download_done「一键迁移全部（N）」→ LinearProgressIndicator + 「迁移中 done/total…」；逐条迁移**单条失败不中断批量**，结果逐条回调回填（**批量失败与单条失败同口径进 failed map**——2026-10-05 修：此前批量路径只清不填失败条目悄悄回「可迁移」组）；完成统一重查刷新（成功转 owned 退出 ref 列表）+ Toast 全成「迁移完成：N 条全部成功」(success) / 有败「迁移完成：成功 X / 失败 Y」(info)。
- **单条迁移**：条目卡 trailing copy_all IconButton「迁移为本地持有」（迁移中隐藏）；副题 = 失败原因（error 红字 bodySmall）/ 否则 Attach.statusText(attachState)；标题 = humanTitle ?? 文件名 ?? id（单行省略）。
- **服务编排（两段式）**：锁外大文件复制（copyToAppDir 进私有目录，耗时 IO 不进写锁）→ 成功后 MigrateAttachCommand（防呆校验 ref 态/副本存在/乐观锁 + DB 交换，动作层已落 E1）；失败文案：非 ref「条目非引用态，无需迁移」/ 缺路径「条目缺少附件引用」/ **原件不可达如实拒「原件已不可访问（可能已删除或授权过期）」不假成功**（失效态由渲染层 reachable() 实时呈现）/ 复制失败「复制失败：源文件不可读」/ ActionException 透传 message / 其余「迁移失败：{e}」+ DEGRADE 留痕。
- 空态：task_alt 48dp primary + 「没有需要迁移的引用附件」+ 副文案「分享收集的附件已全部本地持有，或均已完成迁移。」。
- **可达性检测（AttachUriChannel 对位）**：checkReachable——content://|file:// 才探测，其他恒 true；平台异常/桥缺失**保守返回 true**（缺失检测 ≠ 已失效，不误报 lost）；原生对位 = 直接 Kotlin API（ContentResolver 查询/AcessFileImpl 判断），无 MethodChannel 需求。

## 12. 状态空间与边界汇总（quirk 清单）

1. 分享文本字段坑：EXTRA_TEXT 形状以平台实现取证（Flutter 版 path≠message 实录），禁字段名想当然。
2. 分享摄入异常**静默**（debugPrint 无 Toast）vs 手动添加失败必 Toast（R1）——两口径并存实然。
3. 视频 ref 特例 + PDF 恒 owned 的分型直存矩阵（图片/音频 owned、视频 ref、PDF owned）。
4. ext >8 字符落盘丢扩展名；humanTitle baseName >60 截断；note 标题首行 >80 截断。
5. 纯 URL 不并链 / 仅 note 段合并 / MCP add_item 永独立。
6. persistable 授权缺失 = ref 保持（非失败不阻断），失效兜底归迁移页。
7. docscan 恒 ready 不做 GMS 预检（OCR 教训）；120s 超时仅防极端挂起。
8. 录音「订阅先于 start」坑 + dispose 僵尸文件兜底 + 5min 自动停。
9. 拍摄页去重 _finishing 防 double-stop；取消路径删临时文件；错误文案可行动（禁裸异常码）。
10. 迁移批量失败回填同口径（2026-10-05 修）+ 不可达如实拒。
11. AddSheet 与 QuickNoteBar 双面并存（作曲器组件复用评估）；拍照 2400 降采样逐像素对拍挂 (候)。
12. ui-design「下拉菜单」→ 实然 BottomSheet（e4-home 已冻结）。

## 13. 对拍锚点

- 源测试：`test/share_intake_pdf_test.dart`、`test/attach_test.dart`、`test/text_collector_test.dart`（镜像口径=E1 通道：expect 逐字段机械核对）。
- 验收（todos T4.13 行）：真机系统分享面板全类型落库走查（文本/链接/图/视频/文件 + SEND_MULTIPLE）+ **TC9 大附件真机构造**（(候) 释放件：经导入 UI 造大图→网关 m-blob 闭环）。
- 契约面回归：CollectCommand/AppendSegment/MigrateAttach :core 向量（E1 已钉）禁触碰。

## 14. 丢失点注记（shiguang 九项对号）

- IME：AddSheet 键盘避让 viewInsets（Compose imePadding/bringIntoView 对位）。
- 预测性返回：QuickNoteSheet 录音中 PopScope 拦截（Compose BackHandler 对位）；拍摄页 fullscreenDialog 返回=取消语义。
- 进程杀恢复：QuickNoteSheet 草稿 draft_store `quick_note` 键 + 退后台 flush；分享摄入无恢复语义（事件消费即落库）。
- 权限态：麦克风（录音）/相机（拍摄）/存储（SAF persistable）三族——缺失文案全走可行动中文，禁裸异常码。
- 冷启分享拉起：onCreate initial intent 双口与 onNewIntent 同归一。
- 状态观测：迁移进度走服务回调状态，禁 UI 树推断。

## 15. 动效意图（逐字，禁现推）

| 项 | 参数 |
|---|---|
| ＋ 菜单/添加面板 | showModalBottomSheet 默认弹起（无自定义曲线）；DraggableScrollableSheet 0.6/0.4/1.0 |
| 录音波形 | 点距 6dp / 振幅采样 100ms / 历史 56 点滚动 / 基线 2.5 / 已录高 3+amp×60 |
| 录音计时 | Stopwatch 同源 100ms tick 刷新 |
| 拍摄进度环 | CircularProgressIndicator strokeWidth 5 / 84dp / recording 才有 value（0~1 线性）|
| 拍摄 ticker | 100ms |
| 迁移进度 | LinearProgressIndicator value=done/total（默认 indeterminate→determinate）|
| 触感 | 丢弃录音/暂停继续/录音停止 lightImpact；迁移无触感（实然）|

## 16. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/share/share_intake.dart`、`lib/share/text_collector.dart`、`lib/share/text_parse.dart`、`lib/share/attachments.dart`、`lib/share/attach_uri_channel.dart`、`lib/share/note_video_policy.dart`、`lib/pages/add_sheet.dart`、`lib/pages/quick_note_sheet.dart`、`lib/pages/inbox_page.dart`（＋ 菜单/docscan 流段）、`lib/pages/attach_migration_page.dart`、`lib/service/attach_migration_service.dart`、`lib/ui/audio_record_sheet.dart`、`lib/ui/note_video_capture_page.dart`、`lib/ai/document_scan_capability.dart`、`android/app/src/main/AndroidManifest.xml`（intent-filter 段）、`test/share_intake_pdf_test.dart`、`test/attach_test.dart`、`test/text_collector_test.dart`。
