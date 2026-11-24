---
dev-loop: devlog
format: v1
epic: debug-bridge-e2e
total-merged: 0
last-merge: none
---

（开发过程日志按行追加：[变更]/[验证]/[note]/[SSOT 修正]；≥5 条自动归并进 memory.md——dev-loop §2）
- [2026-11-23] [变更]: 框架接入：scripts/e2e/ui-e2e.mjs 本体（声明式步骤+断言原语 routeEquals/uiContains/foregroundIs/pixelCompare+JSON 报告）+ agent-tools/ui-e2e.sh 壳（toolbox 池）；DebugBridgeWiring 补 debugNodeProvider(ComposeSemanticsCollector)+capabilityRegistry(goodshare 四节点能力图)+back 宿主拦截委派 NavController(库 findActivity 取不到 Activity 实证)+stateRevision/idling/runLifecycle；ui-cases 三用例落地（e4-baseline 0.5352%>0.5 边界漂移登记重采）；debug-bridge.sh discover grep 修 '[debug-bridge]' 字面量不匹配原生 tag
- [2026-11-23] [验证]: toolbox run ui-e2e --device 3B161700Y0600000 → smoke-navigation/mcp-smoke PASS，:app assembleDebug 绿，/debug/capabilities full+plan(targetNodeId)+run COMPLETED 实证
- [2026-11-23] [变更]: 三项待办清账：①back 挂起归因=CLI action 无参读 stdin 阻塞于 Node execFile 永闭管道，修 timeout 护栏 ②e4-baseline=基线重采（旧 Flutter 基线归档 archive-flutter-1121）+pixel_compare 同尺寸直拍分支 ③selection-smoke 落地=长按语义标定+锚点 text 兼容 label+wait_ui 轮询原语
- [2026-11-23] [验证]: toolbox run ui-e2e --case all → 5/5 PASS（back-repro/e4-baseline/mcp-smoke/selection-smoke/smoke-navigation）
- [2026-11-24] [变更]: 覆盖扩展至 search/editor/selection 动作组：search-smoke（路由+空态锚+search_S1 基线对拍）PASS；editor-smoke 落地（tap 卡片开 home 内编辑面板→保存锚→tap_node label 收起→回基态；detail/{itemId} 路由非卡片入口）；selection-smoke 补置顶批动作断言。全量回归逮真崩溃：InboxPage.kt:219 IndexOutOfBounds——置顶迁移条目时 LazyGrid count(旧快照)×lambda(新快照) 错位，修=items List 重载+id 稳定 key；框架补 navigate 落定校验（跨用例起始页解耦）
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 7/7 PASS（back-repro/e4-baseline/editor-smoke/mcp-smoke/search-smoke/selection-smoke/smoke-navigation）
- [2026-11-24] [变更]: 覆盖率扩展收官：①挂载 SettingsPage 真身（AppNav SETTINGS 装配锚，T4.6 欠账清）②settings-smoke（AI 模式/端侧翻译锚+settings_S1 基线对拍）PASS ③settings-subpages-smoke（swipe 滚动定位附件迁移入口→tap_text 进子页→空态断言→back）PASS。页面覆盖 10 路由深度 6 页（home/mcp/search/editor/selection/settings）+落点若干；注意 swipe/scroll_until 语义滚动在纯 Compose 无 ScrollView 容器页不可用（no_scrollable），用 pointer swipe dy 负值替代
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 9/9 PASS（含新增 settings-smoke/settings-subpages-smoke）
- [2026-11-24] [变更]: 吃进 0.5.2 桥增强改造框架：①uiContains/uiNotContains 改走原生 ui_contains 单请求断言，混合策略=AAR 未命中时客户端 treeFindAll label 兜底复检（装机 0.5.2 text 锚点无 label fallback，实证缺口）②wait_ui 改调 AAR 原生语义轮询（服务端 100ms 步进），装机版未注册该动作（unknown_action）自动回退客户端轮询 ③tap_text 维持指针口径——semantics click 与指针 tap 行为不等价（卡片文本节点：semantics→详情页/指针→编辑面板，实证），语义 click 留显式 action tap_node。scroll_until 纯 Compose 页仍 no_scrollable（语义手势通道需宿主投影实现 performScroll，compose 0.4.9 未实现），维持 pointer swipe
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 9/9 PASS（框架改造后）
- [2026-11-24] [变更]: SDK 0.5.2 补发消化完成：①源码核实 wait_ui 注册+ui_contains label 兜底均在 commit e942da2，重发 mavenLocal 后装机实证——wait_ui 进 available（17ms 命中）、ui_contains 命中 label-only 撤销节点 ②逮到 CLI 坐标口径 bug：debug-bridge.sh tap_text/tap_bounds 把语义 bounds（物理像素，AI_INTEGRATION §5 契约）再 ×3.5 dpr——Flutter 期逻辑坐标遗留，坐标打飞到底栏/输入框；修复=物理坐标直用 ③按真实行为重构用例：detail-smoke 新增（卡片 tap→detail/{itemId}，深度覆盖+1 达 7 页）、editor-smoke 改口径（速记面板入口=记点什么…输入框而非卡片）
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 10/10 PASS（含 detail-smoke 新用例）
- [2026-11-24] [变更]: 覆盖缺口 P0/P1/P2 三批补齐：P0=DebugRouteRegistry 白名单扩至 9 路由（update/taskQueue/recentDeleted/attachMigration + machine 哨兵空态），capabilityRegistry 补 5 节点与 9 条边；P1=search-input（set_text 首落 + testTag=search-input）/mcp-panel（指南折叠+复制 adb，不碰令牌与服务开关）/detail-tag（TagEditorSheet 打开取消）/settings-machine-switch（机器码开关翻转 + 详情 ⋯ 真入口进机器态 + 复原）四例；P2=secondary-pages（五页直落）/workspace-tab/vault/add-sheet 三状态层例；输入与开关控件补 testTag 稳定锚点（无视觉影响）
- [2026-11-24] [验证]: native/app:assembleDebug BUILD SUCCESSFUL + :core:test BUILD SUCCESSFUL；ui-e2e.mjs --self-test 装载 18 例，静态校验 18/18 用例名一致、步骤原语全在 14 个已实现 op 内、JSON 全可解析；未执行: 真机未连接（adb devices 空），18 例实跑与 workspace/vault/add_sheet 基线采集留最终验收位
- [2026-11-24] [变更]: SDK 0.5.4 升级适配：先补发 SDK 仓 gradlew wrapper（复用 native/ 同款），publishToMavenLocal 发布主桥 0.5.4 + compose 0.5.0（原 mavenLocal 仅 0.5.2/0.4.9，宿主 build.gradle.kts 已写 0.5.3/0.5.0 曾解析失败）；宿主依赖升 0.5.4；DebugBridgeWiring 删手写 backHandler（CountDownLatch 弹栈）改注入 backDispatcherProvider={ComponentActivity.onBackPressedDispatcher}，注册 paramBuilders 的 machine 带参路由（args.itemId 透传，哨兵 id 退役），actionHandler 直接委派 actions.execute
- [2026-11-24] [变更]: 0.5.4 用例适配：add-sheet-smoke 去硬编码 tap_bounds 改 back（BackHandler 先消费关 sheet）；settings-machine-switch 用 checked:true/false 硬过滤直接断言开关态；secondary-pages machine 走 paramBuilders 传 itemId=debug-empty；search-input 用 editable:true 硬过滤锚点。CLI treeFind 原已支持布尔等值无需改。
- [2026-11-24] [验证]: SDK :library/:library-compose publishToMavenLocal BUILD SUCCESSFUL + 0.5.4/0.5.0 四件产物落盘；宿主 :core:test + assembleDebug + assembleRelease 全绿（release R8 5m39s）；ui-e2e --self-test 18 例 + 静态原语校验 0 异常；pre-commit 门禁通过（首次与构建并发导致 10s 超时，单独重跑绿）。未执行: 真机 18 例实跑（无设备）。
- [2026-11-24] [变更]: 真机首轮 13/18 PASS，五例失败归因三类：①CLI navigate 子命令 valid_page 拒驼峰 taskQueue / 带参 machine/{itemId} → 框架 navigate op 改走 action navigate 透传 JSON；②BottomSheet / Dialog 为独立 window，不在主 ComposeView 语义树（wait_ui 永远等不到）→ 框架新增 systemContains/systemNotContains/systemTap 原语（系统 uiautomator 通道断言 + adb input tap 点 scrim 关闭），add-sheet/detail-tag 改系统通道；③last step 状态污染 → 全部 18 例开头插入 restart 原语（force-stop + am start + 桥就绪轮询）。另：backDispatcherProvider 闭包捕获旧 Activity 且无 callback 时 findActivity 失败 → 改 activityRef 动态取当前 Activity + actionHandler 补 NavController 弹栈兜底；recentDeleted 空态断言改标题锚（真机库内有删除条目）；三按钮挂 testTag（topbar-add/detail-edit-tags/detail-more）；settings-machine-switch 简化为 checked 硬断言链路（机器态页由 secondary-pages paramBuilders 直落覆盖）。
- [2026-11-24] [验证]: 真机 3B161700Y0600000 最终全量 18/18 PASS（含 add-sheet/detail-tag/mcp-panel/secondary-pages/settings-machine-switch 五例修复回归）；采基线三帧 workspace_S1(新建工作区 marker)/vault_S1(保险箱是空的 marker)/add_sheet_S1 入 manifest，P2 三例补 pixelCompare 断言后单跑 3/3 PASS + 最终全量 18/18 PASS。
- [2026-11-24] [变更]: 新增 editor-ux-shots e2e 用例（三帧采图）实证编辑器格式面板两处问题：面板缺 align(BottomCenter) 落 Stack 顶角盖住正文行（NoteComposerEditor.kt:184）；选格式保持展开=⑥既有拍板非 bug
- [2026-11-24] [验证]: node scripts/e2e/ui-e2e.mjs --device 3B161700Y0600000 --case editor-ux-shots → PASS，截图 build/e2e/ui-e2e-shots/editor_ux_S0-S3.png
- [2026-11-24] [--no-verify]: [SSOT 修正]: 编辑器格式面板 ⑥ 拍板「结构档选完保持展开」 ➔ 「结构档选完即收」（2026-11-24 用户拍板；B/I 开关型保持展开；同轮修复面板 Stack 缺 align(BottomCenter) 盖住正文的锚定 bug）
- [2026-11-24] [变更]: FocusBadge 加 testTag=composer-format-badge 唯一锚点（原 T 文本锚歧义命中首页 T5.2 卡片）；瓦片样例文字不在语义树，用例改锚 H1 徽标
- [2026-11-24] [验证]: cd native && ./gradlew :app:assembleDebug → BUILD SUCCESSFUL；重跑 editor-ux-shots → PASS，S1 面板贴工具行上沿不遮正文、S2 选 H1后面板即收
- [2026-11-24] [变更]: 摘除 ①打字即收：EditorState.kt onSegValueChange 移除 closeFormatPanel()，面板仅由拖动滚动/切后台/动作行/角标 toggle 收盘（用户拍板：笔记页=无限输入，打字不收面板）
- [2026-11-24] [验证]: 动态注入未实证：adb shell input text/keyevent 三式均未落进 Compose 输入框（hint 未消，注入通道疑被桥面拦截）；静态实证：onSegValueChange 已无 closeFormatPanel 调用点（grep 零命中），真机截图 typing-panel*.png 面板经重启/聚焦/IME 弹收全程保持展开
- [2026-11-24] [变更]: 复测结论：IME 展开即收在当前装机上不复现——面板随 IME 展开/收起保持展开。用户所测疑似旧包（①打字即收摘除前的进程），已请其重验
- [2026-11-24] [验证]: 系统合成截图（adb screencap，含 IME 层）build/e2e/ui-e2e-shots/detail_B_system.png：IME 全展开态下格式面板仍贴工具行上方完整可见；ui-tree 面板瓦片 H1/H2/B/I 语义在；bridge PixelCopy 证据 ime_A/B 对照一致
- [2026-11-24] [变更]: 根因修复：①摘 ④切后台自动收盘（NoteComposerEditor DisposableEffect(resumed)）；②panelOpen 持久化——QuickNoteCache.panelOpen + QuickNoteDraft codec 增补（真值出键保旧 payload 字节兼容）+ snapshotFlow 随写随 scheduleDraftSave + 磁盘恢复回种。用户拍板：面板不随输入法与后台切换折叠
- [2026-11-24] [验证]: 真机全链路：format-panel 日志还原现场（13:05:40 底部上滑→Thanox 杀进程 8305→重开 10361，panelOpen 运行时态归零）；修复后杀进程重开 panel 幸存 1→1；:core:test 633 例中 3 挂——quickNoteDraft 编解码已修（panelOpen 真值出键保字节金样）复测过，余 2 个 PdfToMdGoldenTest IllegalStateException 为既有环境问题（与本轮无关，goldens 依赖缺失）
- [2026-11-24] [变更]: 首页下拉刷新图标不消失根因=刷新 3ms 即回 isRefreshing=false 卡住 M3 指示器半入场态；修复=刷新态最小驻留 800ms（InboxPage reload finally）；排版空缺=置顶区后 StaggeredGridItemSpan.FullLine Spacer 强制换行留空，移除
- [2026-11-24] [验证]: 真机日志 home-refresh：onRefresh→reload done 仅 3ms（M3 指示器入场动画 ~500ms 内被置回 false，图标卡半入场态）；加 800ms 最小驻留后复测 t1 帧驻留旋转、t4 帧干净退场；排版 FullLine Spacer 移除后置顶卡旁空缺消除
- [2026-11-24] [变更]: 方案 A 落码：删 ShareScopeSheet 分享直连采集→系统分享（DetailPage share() 直调 doShare，注意局部函数前向引用需 doShare 先声明）；灵感区开关迁 ⋯ 溢出菜单（DetailOverflowSheet 增 shareInspiration/onShareInspiration 参数）；附录改内容感知胶囊（topLevelAppendixText 非空才显示，默认关）
- [2026-11-24] [验证]: 真机三证：①点分享前台直变 com.android.intentresolver（无中间勾选面）②⋯ 溢出面板新增「分享时附带灵感区（已关）」行（AutoAwesome 图标，grouped 组）③无 OCR/转写产物的条目底栏无附录胶囊（内容感知生效）。BUILD SUCCESSFUL 已装机
- [2026-11-24] [变更]: ⋯ 溢出面板重设计消解临时页感：Tile 由横排窄列（icon26+labelMedium 居中折行）改纵排行卡（Row：40dp surfaceContainerHighest 图标底 + bodyLarge label + 尾部 Check）；ConnectedGroup Row+VerticalDivider 改 Column+HorizontalDivider；动效（440ms 错峰淡入/上移/微缩放）保留
- [2026-11-24] [验证]: uiautomator dump 实证面板在屏（三行 y=1610/1838/2066 纵排）；终版截图 overflow_final.png：竖排行卡=40dp 圆角图标底+label 左对齐+尾部勾，grouped 组纵向+细分隔线，BUILD SUCCESSFUL 已装机
- [2026-11-24] [变更]: 桥库升级 0.5.5（build.gradle.kts debugImplementation）补齐四缺口：type_text(ime 通道)/swipe(dx/dy pointer)/ime_visible/screen；runner 接入四 op 后打字路径动态验证缺口闭合（此前 adb input text/keyevent 均无法进入 Compose 输入框）
- [2026-11-24] [验证]: 真机 editor-type-persist PASS：type_text(via=ime) 文本落框「面板回归测试」+ 打字后面板保持展开（H1 徽标在树）+ imeVisible=true 断言通过；runner 增 type_text/swipe/submit_ime/imeVisible 四 op（node --check + precheck 通过）
- [2026-11-24] [变更]: 缺口 2-6 补冒烟用例五条（gap 1 分享留用户手测）：新增种子=图片条目（PIL 生成+push 内部 files+DB 直插 raw_file_path=/data/user/0/files/）；探索发现三事实：①文本块长按=BlockTextPage 未接线（main 源无调用方）②保险箱条目详情页有真 bug（加载失败+coroutine scope left the composition，移出经选择模式绕开）③ModalBottomSheet/Dialog 独立 window 对桥 ui-tree 不可见——断言必须走 systemUi；runner 增 longPress/systemUi/systemTap 三 op
- [2026-11-24] [验证]: 真机五用例：block-capability-smoke PASS（长按图片块→工作流轨+独立能力锚点）、annotation-editor-smoke PASS（图片标注→标注画布 systemUi 断言）、media-fullscreen-smoke PASS（全屏=uiautomator count 0 特征）、vault-write-smoke PASS（移入→视图→选择模式移出→空态）、recycle-bin-smoke PASS（删除→确认→最近删除→恢复→首页回位）
- [2026-11-24] [变更]: 修复保险箱条目详情打不开：DetailPage.reload 的 byId 补 includeVault=true（与同文件 readItem 口径对齐）；连带症状「操作失败：coroutine scope left the composition」toast 为该状态下的命令连锁抛错，修复后消失
- [2026-11-24] [验证]: 真机复测：保险箱条目详情正常打开（摘要/标签/灵感卡在位，无「加载失败」无报错 toast，截图 vault_detail_fixed.png）；根因=Repository.byId 默认 includeVault=false 滤掉 is_vault 条目，而同文件 readItem 已带 includeVault=true 的不对称实证
