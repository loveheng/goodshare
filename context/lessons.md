---
dev-loop: lessons
format: v1
epic: global
total-merged: 11
last-merge: 2026-12-31
---

# lessons

按模块归类的避坑规则正文（正文行禁用 `- [` 开头——该前缀专属底部追加区）

## share_intake

真机文本分享静默丢失（无报错、无入库） ➔ receive_sharing_intent 1.9.0 Android 端把 EXTRA_TEXT 写进 SharedMediaFile.path 而非 message，按字段名想当然读取落空 ➔ 第三方插件的数据形状必须读 pub 缓存里的平台实现源码取证，不能凭模型字段名/旧版本记忆假设；跨端行为差异用回归测试钉住真实 payload 形状 (Ref: goodshare)

## 构建

release 构建 R8 报 missing class（ML Kit 脚本识别器） ➔ google_mlkit_text_recognition 仅自带 latin 脚本依赖 ➔ 所需脚本（中文）在 app 级 build.gradle.kts 引入 GMS 依赖，未用脚本在 proguard-rules.pro dontwarn (Ref: goodshare)

本机 flutter build 报 NDK LicenceNotAcceptedException（指向 /usr/lib/android-sdk） ➔ android/local.properties 的 sdk.dir 残留系统 SDK 路径而非 ~/android-sdk ➔ 构建类故障先查 local.properties 的 sdk.dir 与 ANDROID_HOME 指向，别先怀疑项目配置 (Ref: goodshare)

safe-patcher 语法预检对 .mjs ESM 文件恒误报（内容经 stdin 喂 node 无模块上下文，import 直接 SyntaxError） ➔ 预检管道把文件内容当 CJS stdin 脚本，模块上下文丢失是工具缺陷非内容缺陷 ➔ 先 `node --check` 验文件本体，通过即降级直写（不算绕过预检——失败零写入契约仍守住：预检失败时 safe-patcher 未落盘旧文件完好）；同类工具坑先验文件级编译器再定责 (源: native-rewrite T3.8)

Flutter 构建注入类避坑规则（abiFilters 与 AGP splits 并存冲突、FlutterPlugin 强注入全 ABI 须 disable-abi-filtering、报错 Where 行号只是配置链第一现场）已固化为事实源 skill ➔ Ref: .agents/skills/goodshare-workflow/SKILL.md「ABI 约束」 (Ref: media-native)

## Flutter

父级 setState 不触发缓存子页重建（设置页 SegmentedButton 选中态不更新） ➔ HomeShell _pages 为 late final 缓存的同一批 widget 实例，Element update 恒等短路 ➔ 需要实时响应的状态由子页自身持有（本地状态/监听），勿依赖父级重建下传 (Ref: goodshare)

body 内浮层严禁手算避让与高度（三连坑归并）：①Scaffold 会把安全区 padding 消费进 body 布局，body 内子孙读到的 MediaQuery.padding.top 通常是 0——需要原始状态栏高度用 `MediaQueryData.fromView(View.of(context)).padding.top` 或交给 Scaffold/SafeArea；②resizeToAvoidBottomInset 已从 body 扣除键盘、NavigationBar 已独立于 body，浮层再手动扣一遍属双重扣减——靠约束满幅撑开让框架定位；③`MediaQuery.of().size.height` 是整屏高（body 内还叠 NavigationBar）——手算「最大高度」必须用 LayoutBuilder 的 constraints.maxHeight，用屏高会把头部顶出可视区（现象=头部消失，极易误判为元素隐藏）。连带：overlay 经 Positioned 拉满时，静止分支 Container 必须显式给 height，省略会吃满整屏约束让手算失效 (Ref: goodshare)

`testWidgets` 内 `await repo.add(...)` 永不返回，连 `Future.timeout` 都不触发（表象=测试挂死，常被误判成「页面有无限动画/pumpAndSettle 转圈」） ➔ testWidgets 运行在 **FakeAsync** 下：Timer 被假化，而 sqlite（sqflite ffi）的事务锁/查询依赖真实时钟与 isolate 消息 ➔ 排查手法：把每一步**同步写文件日志**（print 会被 reporter 缓冲，看不出断点），断点会精确落在第一个未完成的 await 上而不是落在 pumpAndSettle ➔ 修法分两级：用例侧真实异步一律 `tester.runAsync(() async { … })` 包裹；但「UI + 真实 DB」的页面级测试还会踩第二个坑——sqflite `txnSynchronized` 内部建 10s Timer，测试框架收尾报 *Pending timers* 且每次 rebuild（如 FutureBuilder 再查 `Repository.listTasks`）又造新 timer，`pump(Duration)` 推进也收敛不了 ➔ 硬结论：详情页这类 UI+真实库组合**不适用 widget test**，数据侧落普通 `test()`、UI 侧落纯组件 widget test（标签场景即有 `tag_editor_sheet_test.dart` 守组件、写路径有 `action_handler_test` 守数据） (Ref: goodshare)

点开便利贴整个功能消失（release 整树不渲染、无报错提示）：home_shell 的 Positioned 仅给 bottom 锚点，Stack 只在上下边同时给出时才收紧高度约束 → 子树 max height 无界，展开态 Column+Expanded 触发 unbounded flex layout 异常整树渲染失败；analyze/数据层单测全绿拦不住 ➔ Stack 底部覆盖层要么 Positioned 四边拉满（内部用 Align 给收合态兜松约束——紧约束下 Container 固定高会被 clamp 成整屏），要么显式给高；含 Expanded 的覆盖层必须有 pump 展开态的 widget 回归测试 (Ref: goodshare)

外层手势容器的「终态回调」必须按当前稳定态门控：外层 GestureDetector 的 onVerticalDragCancel 无门控时，点按面板内部按钮触发竞技场落败 cancel，把已展开面板拽回收合态（手势竞技场误伤展开态）——展开态下 cancel 直接 return，只有收合拖动期才执行回弹；定位用最小复现（单测试「展开→点按钮」两步）+ 状态变更点打 DBG 日志锁触发链 (Ref: goodshare)

需要「只挡自己绘制区域、透传其余命中」的全屏覆盖层，必须用 `MaterialType.transparency`：`Material(color: Colors.transparent)` 只是画不出颜色，RenderMaterial 依旧在整个边界内参与命中并拦截手势（下方列表点击/滑动全部失效）；凡 Stack+Positioned 拉满的覆盖层（便签/悬浮球/sheet 容器）套 Material 前先过此条 (Ref: goodshare)

详情页正文贴屏幕边缘无左右留白：sliver 虚拟化重构时 SliverPadding 写成无 sliver 子项的死代码（静默零渲染），留白从未生效 ➔ 包裹型 SliverPadding 改动后必须真机视觉确认；审查 sliver 组合先查子项存在 (Ref: goodshare)

## 测试

CI 上清理类测试随机挂（本地恒绿，45过2挂） ➔ purgeDeleted 用 deleted_at < cutoff，retention=0 时 cutoff 与同毫秒删除值相等漏删残留污染下个测试 ➔ 时间戳范围清理用 <= 而非 <（或保证 cutoff 严格晚于删除时刻） (Ref: goodshare)

路径白名单测试想断言 NUL 字节拒绝写成 'a/b\0.txt'，analyzer 报 unnecessary_string_escapes 且断言意图落空（\0 被当字面 '0'，是合法 rel） ➔ Dart 字符串无 \0 转义 ➔ 特殊字节用 \xHH 显式转义；「非法输入应拒绝」的断言要先确认真的构造出了非法输入 (Ref: goodshare)

并发全量跑随机炸「listWorkspaces 按创建时间倒序」：createdAt 是毫秒时间戳，同毫秒连续创建打平，ORDER BY 并列时次序不稳定，严格 lessThan 断言随机失败（单跑靠时序运气全绿） ➔ 测试断言时间戳严格序时造数必须跨毫秒（delay 2ms）；并列打平在产品里属合法态，不为测试 flake 改数据层契约 (Ref: goodshare)

自造二进制夹具必须先机器自校验到解码器级：「加载失败」疑云排错一小时，HTTP 200 且格式校验通过仍解码失败——手写 PNG 生成器把 filter 字节按像素写（规范要求每行一个），解压流长度不符、任何解码器都拒 ➔ 夹具用 zlib 解压对拍期望长度先自证；且 HTTP 200 只证明传输成功、不证明渲染成功 (Ref: goodshare)

widget 测试接入持久化后三坑：①跨用例泄漏（FFI 内存库全进程共享，上一用例 dispose flush 的草稿被下一用例恢复）；②fake async 区裸 await 真实 IO（sqflite FFI）永久死锁；③pkill 测试进程误伤 pub 解析+pdfium 下载重试，制造「挂起」假象 ➔ 持久化依赖注入（InMemoryDraftStore）让测试与 sqflite 彻底解耦，测试端清场 hack 能免则免；真实 IO 在 widget 测试必经 runAsync；超时杀进程前先查后台残留进程与网络重试循环 (Ref: goodshare)

跑 `flutter test integration_test/*.dart -d <device>` 后真机 App 数据全清（模型资产/池 WAL/SharedPreferences 全没——host 侧 asset_probe 取证 modelsDirExists=false，on_device_analyze 从宿主未连入漂移到 no_target_model） ➔ flutter tool 对 integration_test 的 Android 装机走 uninstall+install（非 install -r），数据目录随卸载清零；表象与宿主未连入/未信任混同误导定位 ➔ 跑 integration e2e 后必须重建正式入口并预期数据清零（涉及模型资产的真机验证在 e2e 后重导入）；真机状态取证用桥只读 action（pool_dump/asset_probe）替代日志反推 (Ref: goodhub-local-plugin)

引擎装载 GPU backend 稳定失败 Input tensor not found（同文件昨天能跑今天不能——文件完整性对账 complete:true 排除截断，一度误判源文件损坏） ➔ integration test 装机清零同时删了两族运行库；litertlm 模型的 NPU 档运行库缺位 → Runner 静默 fallback GPU → 该模型 GPU delegate 输入签名不兼容即报 tensor not found——运行库缺位的 fallback 失败伪装成模型损坏 ➔ 设置页装回 LiteRT-LM NPU 运行库（litertlm-npu-install，65MB 级下载件）即愈（NPU 档 112ms TTFT）；排查顺序 = 先 asset_probe 对账文件 → 再查运行库安装态（两族运行库是数据目录内的下载件，随数据清零消失） (Ref: goodhub-local-plugin)

「回归钉」引用必须先核实体存在再写进保障记录：lessons/记忆声称的钉子测试可能从未落盘、或修复代码已随重构退役（实录：「续行缩进三例」在 ComposerDocKindTest 零例、setLineKindAction 已退役——该 bug 实际无测试保护） ➔ 写「回归=X 测试」前 grep 测试文件数 @Test 与修复代码现存性；发现假钉立即登记待补，不得继续当保障引用 (源: editor-issue-audit 2026-12-16 设计评审)

## parser

往多分支解析正则中间插入新分支后，其后所有捕获分组号整体位移，handler 按旧号取组静默错位（链接被判成下划线） ➔ 分支与分组号必须同轮成对改；既有 serialize 往返测试兜住——解析类改动必须带往返幂等测试 (Ref: goodshare)

贪婪 URL 正则把 markdown 链接体连体吞进 match（标题落成单个左方括号残渣） ➔ parseCollectedText 先用链接令牌正则剥壳为纯文再取 URL 与标题素材，链接文本为 URL/空时丢弃 text 位 ➔ 多形态输入的解析先剥壳归一再取素材，禁在原始串上直接贪婪匹配；回归钉 TextParseTest (源: md-link-title-residue / editor-issue-audit)

## 富文本

编辑态与详情阅读态行内格式显示不一致（编辑器有下划线、详情页没有），排查发现并非字体/样式问题 ➔ 编辑态走 span runs、阅读态走 rawContent 解析器，两条渲染路径上解析器不识 `<u>` 即静默丢格式 ➔ 凡「所见」要跨状态/跨页面一致的场景，格式必须走同一套「序列化↔解析↔渲染」同源链，任何旁路（AI 改写、纯文本透传、另写渲染器）都是格式丢失温床；视觉 bug 先查数据流（格式在哪一站丢了）再查渲染样式 (Ref: goodshare)

新行内标记（下划线）落地只测了「能解析出」单点，未防端到端丢格式 ➔ 格式系统的验收标准是 roundtrip 三层护栏：①codec 往返（parse 后 serialize 复原同串且幂等）②编辑组件播种（runs→toNoteSegments 落库串复原）③阅读态双渲染组件断言（TextDecoration 等真实样式在树） ➔ 以后加高亮/删除线等标记照 test/underline_roundtrip_test.dart 模式补三层用例 (Ref: goodshare)

下划线不一致三层测试全绿但用户真机仍复现，根因未定位即有「已修复」错觉 ➔ 测试全绿 ≠ 用户问题关闭——修不了根因时护栏测试仍值得写（防回归），但必须显式登记「未复现/待补复现路径」挂起，不能静默当已解决 (Ref: goodshare)

AI 回写无条件写 human_md=产出，而占位实现/超时兜底把产出填成 input.rawContent——落库即覆盖用户编辑过的正文，丢内容也丢行内样式（「编辑态有下划线、详情没有」的最强嫌疑） ➔ 产出与 raw_content 逐字符相同=「本次无新正文」→ 保留现值；被动降级回写保护 ≠ 主动重做覆盖，两者由「谁发起」分开（用户显式重新处理须先重置 human_md 再入队） (Ref: goodshare)

## ui/播放器

详情页退出后报 setState() called after dispose(): _AudioPlayerState ➔ just_audio 流订阅（position/duration/playerState）listen 后未存引用、dispose 未取消，Widget 移除后流仍回调 setState（部分回调连 mounted 都没判）➔ 流式回调一律三件套：订阅存引用 + 回调判 mounted + dispose 里 cancel；video_player 的 addListener 需对称 removeListener（现有 _VideoPlayerState 是正确范本） (Ref: goodshare)

## sync/db

PRAGMA sqlite_version 在 sqflite_common_ffi 返回空结果集，快照代码 .first 崩 Bad state ➔ ffi 实现对部分 PRAGMA 的返回形态与 Android sqflite 不一致（实证：sqlite_version 空、schema_version/user_version 正常） ➔ 跨实现的 DB 元信息读取优先用标准 SQL（SELECT sqlite_version()）；应用级 schema 版本读 user_version（openDatabase version: 维护），schema_version 是 SQLite 内部 DDL cookie 语义不同 (Ref: goodshare)

带赋值 PRAGMA（busy_timeout/journal_mode）走 FrameworkStatement.execute→db.execSQL 被拒（SQLiteException code 0 SQLITE_OK「Queries can be performed using query or rawQuery only」） ➔ 带赋值 PRAGMA 返回结果行，Android framework execSQL 拒结果集语句——JDBC 抽象无此限制，sqflite/Dart 侧语义不可直译（GoodshareSchema.onOpen 的 Dart 注释早有告诫未被适配层承接） ➔ FrameworkStatement.execute/executeUpdate 对 PRAGMA 前缀路由 rawQuery+moveToFirst（懒执行触发，shiguang AndroidSqlStore 同款）；回归 = McpBinderSmokeTest.binderSmoke（撤 PRAGMA 路由即红） (Ref: native-rewrite)

## ui/转盘

格式转盘行内置灰不生效：手势路径读 kDialCategories 常量表 disabled 位（恒 false）而非组件入参 inlineDisabled ➔ 静态数据表只放结构常量，随运行态变化的开关真值必须取自组件入参/状态；几何命中测试精确边界断言（恰 r=44/恰 -150°）经双精度 atan2/sqrt 往返必抖动 ➔ 边界语义用旁值双探针 (Ref: misc)

转盘反悔停留交互改造丢提交：三级选中后停留期内一打字即触发 keyPressed 收合，原实现把挂起中的选择作废——快节奏「选完立刻打字」流静默丢格式（真机实证「选了没效果」） ➔ 把「立即生效」改为「延迟生效」时，所有既有打断路径（打字即收/失焦收/宿主闭合）必须重新处置：打断应视为强确认（post-frame 先落地挂起选择再退场），而非作废；交互语义变更的影响面=全生命周期而非新增路径 (Ref: goodshare)

## compose/ui

**状态订阅禁藏短路表达式尾（&&/|| 右侧）**：Compose 快照观察器只订阅组合期**实际读取过**的状态——Kotlin `&&`/`||` 短路求值会跳过短路右侧的状态读。把订阅锚写进 `(hasContent || tags.isNotEmpty()) && revision >= 0` 的 `&&` 尾：空内容时左侧 false 短路、revision 永不被读取 → 该作用域不订阅 revision → 此后 `revision++` 写无失效对象 → CTA 恒灰且点击无效（唯面板重建全新组合才重评点亮，制造「时灵时不灵」假象）。修法=状态无条件读取作局部锚（`val tick = revision`）再进表达式，订阅红线注释留痕禁移回短路内。回归=真机 uiautomator 双向钉：清空按钮实时熄灭 + 输入实时点亮（修复前输入方向恒灰） (源: quicknote-cta / editor-issue-audit 2026-12-28)

**固定高度节点挂 windowInsetsPadding 必须 padding 在前**：modifier 链 `height(48dp)` 先钳总高、`windowInsetsPadding(ime)` 在内扣除，inset>48 时内容区被钳到 0——节点仍占位但图标零空间不绘制（「占空间不显示」，真机像素条带均一实证）。修法=inset padding 提到 height 之前（padding 在外撑总高，内容落键盘上沿）。回归=真机像素采样键盘上沿条带亮度 (源: 编辑器工具行不显示 / editor-issue-audit)

**列表行属性 run 是普通可变列表原位变更（非快照态）**：Compose 观察不到——行属性应用后分支判定（复选框/凹槽显隐）滞留旧态。修法=订阅 renderTick（挂分支判定之前）强制每次 reflect 重判分支 + ListGutter 以 `key(renderTick)` 强制重绘。回归=真机待办勾选/摘属性复验 (源: 编辑器S1显隐、composer-backspace / editor-issue-audit)

**ListGutter 行几何禁用 TextMeasurer 估算**：估算行高与 BasicTextField 实际行距逐行累积偏差，子弹标自第 4 行起飘进行间空隙（引擎 listRuns 全程正确——纯渲染层几何错）。修法=onTextLayout 真实排版 getLineTop/Bottom 逐行，估算仅作未就绪回退。回归=ComposerDocSegTest 列表续行 2 例 + 真机 7 行列表截图逐行对齐 (源: list-gutter-drift / editor-issue-audit)

**列表出列统一走 backspaceOutdentAt 同口径**（摘零宽 run + 拆独立空段 + 焦点落新段行首）：enterOnListLine 退出分支就地插 `\n` 不拆段，出列行仍留带 28dp 凹槽的列表段内（光标悬缩进位回不到行首）。同口径先例=退格出列（2026-11-29）。回归=ComposerDocSegTest.列表行回车建空项后再按退出 (源: composer列表 / editor-issue-audit)

**零宽 run 命中判定用闭区间**：backspaceOutdentAt 行属性命中 `ls < it.end` 左闭右开，空项零宽 run（start==end==ls）恒不命中 → 退格落 IME 删 `\n` 整行并吞。谓词统一闭区间（listRuns/levelRuns 同改）。回归=ComposerDocSegTest 空项退格摘属性例 (源: composer-backspace / editor-issue-audit)

## native-rewrite

### 迁移-基线介质-物理口径（native-rewrite 2026-11-23）

像素基线对拍必须先铁证「基线帧的物理窗口范围」再开工：基线帧（Flutter RepaintBoundary 采集）帧顶=物理 0、帧底=2716（window 底=nav bar 区上沿）——用线上包 uiautomator 三锚（搜索 239/tab 2576/口号 379）与基线帧内坐标全重合实证。反面教训：假设「帧顶=84」（非边到边 window 惯性推断）导致 20dp 补偿体系整体建在错位坐标系上，五页 offset 全部错向，十余轮迭代反复横跳——**先锚定坐标系，再谈修正值**；活体锚（线上包 uiautomator）>单帧推断。

### 迁移-像素对拍-错口径迭代（native-rewrite 2026-11-23）

错口径下的「PASS」是假象：帧内对齐（offset 57）下 home ＋ 块「像素级重合」，物理上 native UI 整体偏低 84px（=挖孔机 status_bar_height 141 vs 基线态 84 的差）。判据：对拍交集=两帧物理范围交集（基线[141,2716) vs native[141,2800) 交集 [141,2716)），且底栏/拉手让位、Tab 驱动坐标等下游布局全部随之重校（T4.3「底栏 insets 零」裁决系错口径产物，已反转=NavigationBar 恢复 M3 默认让位+QuickNoteBar 不加 navigationBarsPadding 防双让位）。offset 视觉修正不改变布局占位（Scaffold contentPadding 按占位算）——级联面（空态/正文首间距）必须实测差值法逐一定锚，禁推算。

### 前置教训（源：goodhub / goodTools / shiguang 迁移教训前置吸取，2026-11-21）

> 来源：goodhub 仓 lessons §native-migration（已按 MCP 宿主架构过滤 shiguang 14 条）+ goodTools lessons §kotlin 移植纪律 + shiguang 原生教训族与 devlog 施工纪律。按 goodshare 架构对号过滤后前置登记——**E0 开工前必读，到对应阶段不得重新踩**。

【数据-选型】不引入 Room（shiguang D4 先例三坑）：存量库无 room_master_table、identity_hash 校验面与 sqflite 存量库纠缠；Android Cursor 懒执行（rawQuery().close() 不触发语句，sqflite await 即执行口径不可直译）；WAL flag 连接池化后读连接不过 SQLiteOpenHelper 回调、busy_timeout 静默回落——goodshare WAL 双连接/binder isolate 重验直接命中。定版 SQLDelight/OpenHelper 优先 + 单连接制对齐 sqflite 受测形状；64 位毫秒列强制 Long (源: shiguang AndroidSqlite/§10 决定 7)

【schema-全结构】迁移链验证契约=「新装 ≡ 升级」全结构同构（列/索引/外键三方 PRAGMA，列按名字典序规范化对比）——只比列集是半盲验证，shiguang D6 靠它抓出迁移链漏建 7 索引（索引只在 onCreate 建、存量升级静默全表扫）；goodshare v23 链平移前先自审同款缺陷 (源: shiguang schema-full-structure)

【stream-协程化】Dart→Kotlin 流式语义三重差：①Dart broadcast listen 同步订阅，Kotlin SharedFlow 无 replay 且 launch 订阅异步——订阅前发射即丢（订阅侧 onSubscription 屏障 + 关键启动 CoroutineStart.UNDISPATCHED）②Dart await delay 让出事件循环，Kotlin runBlocking 下 Thread.sleep 阻塞主线程饿死全部收集协程（测试轮询一律挂起式 delay）③OkHttp WS 收对端关帧须客户端 onClosing 回应 close 才完成握手——goodshare AiQueueService/MCP 流式面 E2/E3 适用 (源: shiguang native-migration，经 goodhub 过滤)

【golden-镜像】黄金向量镜像既有测试时，生成器 expect 落盘前必须与源测试断言逐字段机械核对，仅看终态不放行——凭直觉复用骨架会让转移语义整体走样且对拍自证不出 (源: shiguang fsm-vector-mirror)

【平移-写列核对】命令面平移对拍必须逐字段核对 handler values 组装与源语言字典，不只 fromJson 面——「fromJson 对拍全绿 + handler 漏写一列」可同存（shiguang updatePlan open_items 漏行实录）；布尔位混形（JSON true/false vs DB 行 0/1）禁直传，落库一律模型构造+统一转换——goodshare ItemActionHandler 直译 E1 适用 (源: shiguang native-migration，经 goodhub 过滤)

【json-宽松解析】kotlinx parseToJsonElement 默认宽松解析裸词成功（Dart jsonDecode 严格抛错）——坏输入分支语义静默漂移，契约面向量用真语法错体触发；kotlinx 严格口径按需显式配置 (源: shiguang KotlinJson，经 goodhub 过滤)

【android-http】内嵌 MCP 传输层 E3 直接适用：①android.jar 不含 JDK com.sun.net.httpserver（JVM-only 包，编译运行双缺）②第三方内嵌 server 三连败（NanoHTTPD 绑全接口违反仅回环拍板 / smart-http accept 静默挂起）→ 自研 mini HTTP（ServerSocket BIO 仅绑回环）先例 ③真机环回 getLoopbackAddress() 部分设备解析 ::1 仅绑 IPv6——显式绑 127.0.0.1 字面量（与 adb reverse 同口径）(源: shiguang AndroidHttp/AndroidLoopback + goodTools 纯 JVM HTTP)

【jca-分叉】桌面 JDK 与 Android Conscrypt 的 JCA 行为分叉（EdEC/XEC spec 类不可用），纯 JVM 全绿掩盖真机路径——goodshare Vault 加密落盘密钥算子选 BouncyCastle 低阶承载，真机仪器测试消标 (源: shiguang ConscryptEdCurve，经 goodhub 过滤)

【r8-keep】Flutter 插件链从不设 minifyEnabled，release 从未真正缩减——R8 前提全失真（shiguang 纠偏）；LiteRT R8 混淆致 JNI SIGABRT（goodhub 实录）——goodshare MLKit×7/sherpa_onnx/rich_text uniffi AAR 全查 consumer rules，E0 配 keep + release 冒烟，不等 E5 (源: shiguang 第 8 批 + goodhub)

【基线-采集】像素/走查基线采集纪律：Flutter 内容在独立 Surface 合成，window 级 PixelCopy 恒全黑——截图走 RepaintBoundary 经 channel 同步 latch；channel error 必须回读校验（fire-and-forget 吞错+停留页极具迷惑性）；「A+叠加 B」合成态=先唤起浮层后截图；navigate ok:true ≠ 页面已跳（白名单缺项静默，按页名核对帧内容）；采集窗口前移抢在 Gradle/AGP 重构破坏 Flutter 编译环境之前 (源: shiguang flutter-bridge-pitfalls/拍板③)

【compose-宿主】insets 双扣是三项目共同翻车区（shiguang 导航栏八轮返工/goodhub 主页+抽屉双份留白）：Scaffold contentWindowInsets 与组件自带 inset 叠加重复扣减——Compose 全量重写 E4 动工前先读此条；ModalBottomSheet 在独立 dialog 窗口，语义树/走查须反射扫全窗口；uiautomator bounds 本就是物理像素，去 ×dpr 直用 (源: shiguang Day-2 族 + goodhub 11-20/21 对账批)

【jvm-测试定钟】JVM 测试凡有「时刻+相对窗」注入口，播种一律定钟禁依赖真实时钟（跨日界后语义分支变形=白绿夜红）(源: shiguang JvmTestWallClock，经 goodhub 过滤)

【vm-测试竞态】Compose VM 事件流测试：显式 setMain(UnconfinedTestDispatcher)+finally resetMain；先订阅（onSubscription 挂门）后发射 (源: shiguang ComposeVmTest，经 goodhub 过滤)

【迁移-基线介质-screencap】adb screencap 对 Flutter SurfaceView 合成 App 恒全黑（ui-tree 有树、桥 ping 通）——本机 surfaceflinger 截图不含 Flutter 独立 Surface 层（PixelCopy 教训的 screencap 变体）；帧介质定版=debug 桥 RepaintBoundary 帧，原生侧用同口径截图端点，双端禁混介质对拍 (源: native-rewrite T0.6)

【迁移-跨仓path依赖】兄弟仓被依赖方重构（删 Flutter 包转纯 Android 库）后，本仓 path 依赖静默断链——被依赖方重构必须当轮全仓 grep 消费方并同步修复；11-09 后 Flutter 冻结无构建触发，断链无人发现即此成因 (源: native-rewrite T0.6)

【迁移-JSONL追加】追加行一律 printf '%s\n'（'%s' 吃掉尾换行，多条 JSONL 连成一物理行）；对追加型文件按关键词 sed 行级删改前先确认逐行规范（无尾换行文件整行连坐） (源: native-rewrite T0.7)

【移植-语言纪律】Dart→Kotlin 语言/API 形状族 goodTools lessons §kotlin 已成表（kotlin.math 顶层函数/异常消息独立字段承载/gson 整数归一 Long/中文标识符 ${} 包裹/嵌套块注释/to 与 Elvis 优先级/JUnit 命名参禁忌/独立 Gradle 工程三坑），移植时照表执行，不逐条复述 (源: goodTools §kotlin)

【agp-构建】Flutter 插件链在场过渡期，AGP「Dependency androidx.* requires compileSdk≥N」=缓存内陈旧插件硬编码低版本——根构建脚本对 library 子项目钳 compileSdk 下限 (源: shiguang android构建)

【联调-挂载归属核对】双包同 SERVER_ID（goodshare/拾贝逐字同源冻结常量）时 goodhub queryIntentServices 发现序不稳定——重启/包变更可翻转先位包，挂载日志只显示同 TITLE 无法归属；经宿主/网关联调取证前必须以 dumpsys ServiceRecord{c:宿主} 核对实际绑定包，仅凭 ✓挂载日志作归属断言会把证据张冠李戴（T3.11 实录：误打 Flutter 双胞胎包 ~1h） (源: native-rewrite T3.11)

【迁移-组合根-lazy重入】组合根末尾副作用（restoreIfNeeded）先于 initialized 门卫置位执行，其内 McpController engine/subscriptions 双 lazy 经 McpEngineHost.engine 委派回 AppGraph.init——SynchronizedLazyImpl 同线程重入不阻塞，门卫未置即无限递归 StackOverflow；潜伏机理=此前冷启 restore 必被双包占端口 bind 失败短路，bind 通了才暴露——initialized=true 前置至末尾副作用之前（重入幂等短路）；组合根委派链上的 lazy 一律不得早于门卫求值，末尾副作用恒置门卫之后 | 回归: 冷启自动恢复真机走查（mcp_S1 验收硬项，8765 自动监听实证） (源: native-rewrite T4.7)

【迁移-MCP-FGS-竞态】任何 startForegroundService 后快速 stopService 皆触发 ForegroundServiceDidNotStartInTimeException（enable() 内 acquire(FGS) 先行→bind 8765 失败→catch shutdown()→stopService 抢在服务 startForeground 前）+ adbd reverse 隧道占设备侧端口与应用服务互斥且方向本就反（桌面→设备应 forward）——enable 重序 bind 先行失败即退（不动 FGS）+ 服务 onCreate 立即 startForeground（canonical 竞态消除）+ 通道方向 reverse→forward 三处文案与 docs 同步 | 回归: McpController.enable 占位路径真机（双包/隧道两源）+ forward 双探针 200/401（mcp_S1 验收面） (源: native-rewrite T4.7)

【构建-jna-android变体】纯 JVM 模块依赖 JNA（jar 变体）在 Android 真机 UnsatisfiedLinkError（libjnidispatch.so 资源式 .so 在 Android classloader 不可读），且崩溃首现「UI 面首次消费」轮而非依赖接入轮（潜伏期跨三阶段）——Android 运行时一律 @aar 变体（so 入 jniLibs 全 ABI），:app 对 :core 传递依赖 exclude(group,module) 防重复类，:core 保留 jar 变体供 JVM 测试；引入带原生层的纯 JVM 库必须在首个真机可达路径前验证 Android 变体 | 回归: :app assembleDebug/Release 双绿 + 真机组件走查（依赖变更后首装必跑） (源: native-rewrite T4.1d)

【迁移-jdbc行数】仿 JDBC 面（Android SQLiteDatabase）executeUpdate 行数语义必须回真值——executeUpdateDelete() 返回值丢弃恒 0 = 写真实落库但动作层全量误报版本冲突（repo.update 以 n>0 判成功）且乐观锁防误勾/防互踩全失效；桌面 :core 用真 JDBC 全绿不可见，仿 JDBC 面真机首写路径必验行数语义 | 回归: 真机命令写冒烟（写后查库版本 +1 无冲突 toast）+ `grep executeUpdateDelete native/app/src/main/kotlin/com/zzh/goodshare/mcp/JdbcBridge.kt` 确认未丢返回值 (源: native-rewrite T4.9)

【迁移-compose硬件位图】GraphicsLayer.toImageBitmap() 产 HARDWARE config 位图（GPU 侧），软件 Canvas（Bitmap.createBitmap 拼接/编码面）不可读报「Software rendering doesn't support hardware bitmaps」——离屏采集后进软件图形管线的位图一律 `config==HARDWARE → copy(ARGB_8888,false)` 软化 | 回归: 分享截图路真机产物 PNG 可读 (源: native-rewrite T4.9)

【迁移-compose失焦语义】Compose 与 Flutter 失焦模型两差：①Modifier.onFocusChanged 首挂载即发一次 isFocused=false（失焦即存逻辑须 focusedOnce 守卫，否则编辑框即现即被「失焦提交」回滚）②点非焦点区不自动清焦（需内容区 pointerInput onTap=focusManager.clearFocus() 显式口）——标题长按内联编辑/就地编辑类交互通用 | 回归: 长按标题→输入→点空白→库落新题注无回滚 (源: native-rewrite T4.9)

【迁移-manifest对账】Flutter manifest MainActivity 声明 launchMode="singleTask" + taskAffinity="" 漏移植——intent-filter 逐字对齐了但 activity 属性面没对齐，SEND 类 intent 在 standard 模式下恒新实例（dumpsys 4 个 Hist 堆叠、onNewIntent 永不触发、分享冷启语义错乱）；manifest 对账面扩为「intent-filter + activity 属性 + 权限声明」三段全对 | 回归: 真机 grep "dumpsys activity activities" Hist 计数=1 + 连续两发分享 intent 不新实例（manifest 面只能真机实证，JVM/仪器无此面） (源: native-rewrite T4.13)

【迁移-同版本开口盲区】框架 SQLiteOpenHelper 对 user_version==目标版本的既有库不回调 onCreate/onUpgrade——schema 单源入口（GoodshareSchema.open）唯二调用点全在这两回调内时，同版本开口无任何 ensure 通道，收敛机制（T1.2 裁决双索引「三态统一都有」）在真机既有库落空（新装≡升级 diff 恰 2 索引实测）；三态收敛验证全在 JVM 升级链面时同版本路径是盲区——schema 收敛类兜底必须另设 onOpen 委派入口（版本守卫+幂等，DDL 仍单源 :core） | 回归: GoodshareSchemaTest「同版本开口 ensure 兜底」用例 + native/scripts/pragma_dump_diff.py 三腿对拍 IDENTICAL (源: native-rewrite T5.2)

【迁移-KV物理键位对账】Flutter shared_preferences 物理键 = 文件名（FlutterSharedPreferences）+ `flutter.` 前缀两段拼合，C5 对账必须以物理键为准——包装层若自带前缀挂载（如 PrefsPort.key()），调用方再传带前缀键名即产 flutter.flutter.* 双前缀脏键（miss 后静默生成新值）；KV 对账=预升级快照 XML 与升级后 reveal 逐值对（T5.2 token 不一致两次实证：先裸键独立文件、后双前缀） (源: native-rewrite T5.2)

【迁移-gson整数收口】Dart `json is! int` 对 JSON 数字 3.5（double）与非数字字符串 "x" 一律拒，但 Gson JsonPrimitive.asInt 对 3.5 静默截断为 3、对 "x" 抛未包装 NumberFormatException（穿透自定义异常契约）——移植 Dart 严格整数判据时必须先 `asString.matches(-?\d+)` 再 asInt 并 try/catch 收敛为领域异常，否则类型错清单会以未预期异常形态逃逸 | 回归: UpdateServiceTest「非法清单一律拒」含浮点 3.5/字符串 x 两向量 (源: native-rewrite T5.1b)

【compose-state重载样式缺口】编辑器「引擎镜像+BasicTextField value 重载」在 IME 提交帧 paint 滞后（引擎/语义树有字、屏上无字、滚动恢复）时，迁 BasicTextField(state=TextFieldState) 重载不是自由出路：foundation 1.7.6 state 重载无 visualTransformation 参数（OutputTransformation 只能改文本不能加 SpanStyle）——行内富文本样式（B/I/高亮/标题字号）在编辑态无法渲染，结构重写前先 javap 核对重载签名（caches/9.3.1/transforms/*/foundation-release-api.jar） | 回归: pending-confirm.md 编辑器 paint 滞后专项交接单（复现序列+排除清单） (源: debug-bridge-e2e 编辑器列表行 paint 滞后)

【composer-span边界透明】buildSpanAnnotatedString 的边界分段只按 runs/levelRuns/codeRuns 切，隐藏标记区间（hiddenMarkerRanges）端点未入边界集——无任何 inline/level/code run 的行只有 [0,len) 一个分段，hidden[行首]=true 时透明占位覆盖整段（症状=引擎/排版层文本正确但画出来全透明，滚动重绘恢复，极似宿主回写缓冲打架）；修复=hidden 端点一并 cuts.add | 回归: paint-probe 探针法（输出串 spanStyles 逐段对拍，透明覆盖范围一眼定位）；复验序列=列表行编辑→勾选→打字即时渲染 (源: debug-bridge-e2e paint 滞后专项)

【composer-软回车按键门】BasicTextField(value+onValueChange) 下软键盘回车=IME 提交 '\n' 文本，不走 onPreviewKeyEvent 按键门——靠 KeyEvent 路由的语义（segEnter/enterWithMarker 续标记）对软键盘全失效（症状=列表行换行不续标记，纯文本插入）；修法=onSegValueChange 识别「纯换行插入」（len+1 + 前后缀对拍）路由 doc.enterOnListLine，非列表行 gate 不接落回原路径；硬件回车被按键门消费不重复触发 | 回归: 真机复验序列=待办行 IME 回车续 `- [ ] `、纯文本行回车仅换行；:core:test enterWithMarker 用例 (源: debug-bridge-e2e)

【android-ime空白顶板】键盘展开后内容区与键盘之间出现大片均匀空带（用户感知为「遮罩盖内容」）——先核 IME 窗口而非改布局：Gboard 窗口 frame 可为全屏且自带空白顶板（dumpsys window: InputMethod frame + mGivenContentInsets），系统上报的 ime inset 含该空白区，App 按上报让位是正确行为（OneNote 口径下视口底边=IME 上沿即正常）；判据=亮度剖面（uniform 带起点==视口底边==IME 上沿三者重合）+ 跨输入法复现性（Gboard/KP2A 均现=系统/输入法侧；仅单输入法现=该输入法面板态）；处置=用户收起输入法工具面板/切输入法，App 零改动 | 回归: pending-confirm 键盘遮罩核实条目（复现序列+剖面法） (源: debug-bridge-e2e)

【compose-ime容器基准】Modifier.imePadding 的 inset 以**窗口底**为基准，与容器自身在窗口内的位置无关——当容器底边高于窗口底（如面板悬在底栏带上沿时），imePadding 会过度上提（差值=底栏带高度），容器内下半区成死带被感知为「遮罩盖内容」；容器不满窗口高时禁用 imePadding，改用 windowInsetsPadding(WindowInsets(bottom = imeInset − hostBottomOffset)) 手动校准，hostBottomOffset=窗口高−容器 boundsInWindow().bottom | 回归: quick-note 面板键盘展开态工具行 bounds 非零 (源: debug-bridge-e2e)

【Compose State 快照构造即播种】UI 可观测列表快照（`segsView` 之类 `mutableStateOf<List>`）初值设 `emptyList()`、只靠 `reflect()`/`loadRows()` 副作用填充 ➔ 宿主首次组合（`ComponentActivity` 测试空壳、详情页初次进编辑态）只构造 State 不调装载口 → LazyColumn items 为 `[0,0)`，测试报 `Can't scroll to index N, out of bounds`，真机表现为首次进入空白直到用户操作触发 reflect ➔ 修法=构造时以引擎数据播种初值 (`doc.segs.toList()`)，装载口仍保留供后续重载；测试构造 State 后若未走宿主装载路径即复现此坑，修实现后原测试即为回归守卫 (源: AVD instrumentation / editor-issue-audit)

【R8-JNI签名锁死】JNI `GetStaticMethodID` 按**完整签名描述符串**反查（含参数与返回类型的类名），Java 侧 `-keep class X { *; }` 只保类名/方法名/参数类型——返回类型或参数类型的类被 R8 改名即描述符失配 → `UnsatisfiedLinkError: Can't obtain static method ...`；唯一调用方在 JNI（Java 面零调用者、纯死代码面）的方法连依赖类型一起被裁/改名，六类白名单式局部 keep 防不住，须包级 keep（`-keep class com.sun.jna.** { *; }`）。实证链：`Native.fromNative(Class,Object)` 返回类型 `NativeMapped` 被改名 lu2 → JNA initIDs 反查失败 → rich_text 首次使用（条目标题 rtTitleToPlain）即崩 | 回归: apkanalyzer dex packages 验 release 中 `fromNative(java.lang.Class,java.lang.Object)` 返回类型原名 (源: editor-issue-audit release 保存闪退)

【R8-services变体作用域】`src/main/resources` 进**全部变体**——debug-only 依赖（debugImplementation coroutines-test）的 ServiceLoader 注册文件必须随依赖落 `src/debug/resources`；放 main 则 release 带悬空 provider 条目（services 文件列了 APK 里不存在的类），任何未捕获协程异常走到 `CoroutineExceptionHandlerImplKt.<clinit>` 装配 handler 时 ServiceLoader 迭代到该条目即 `ServiceConfigurationError` 崩（R8 资源收缩器只改写 kept 类的 provider 行，悬空行原样保留） | 回归: CoroutineServicesResourceTest（main 无 test provider + debug 双条目）+ unzip release 验 services 无 coroutines.test 字样 (源: editor-issue-audit release 保存闪退)

## 真机自动化（e2e）

通用宿主只提供推理与任务管线，不为单个服务做适配；领域形态校验归数据 owner 的 AI 结果回写动作层，不合规产出必须拒绝并给出可行动原因（last_note），禁止静默净化或记成成功。验收侧用形态护栏断言 + --repeat N 重复采样量化 AI 产出不确定性。回归：--self-test 含「抓整段文本切碎/抓超长标签」坏样本，--case tags --repeat 3 如实暴露 0/3 PASS。

造条目会顺带入队本地管线任务，其回写与远程 apply_ai_result 抢 expected_version 乐观锁，表现为「回写被拒：version_conflict」且任务 failed、产出为空；用例入队前须按 list_jobs 等本条目本地任务全部终态，生产侧竞态另记跨仓移交件，不放宽断言。回归：ai-e2e --case all 摘要稳定 PASS，报告 evidence.localJobsAtEnqueue 可核对。

状态类观测一律走注入端口的结构化 JSON（stateProvider），不用控件树显隐：setState 后控件树要下一帧重建，页面栈叠加时锚点命中的可能是非栈顶实例，UI 显隐状态不是可靠观测源；UI 动作只用于触发开关类操作。回归：ai-e2e precheck 不依赖 mcp-token-value/reveal 锚点，--self-test 10/10。

logcat 是环形缓冲，[debug-bridge] 启动行会被冲刷；App 已在前台时 am start 不重跑入口、令牌行不会重新产出（令牌每次启动轮换且只经 logcat）。发现失败须 am force-stop + am start 真冷启动自愈，并轮询 /debug/action ping 的 contextReady；MCP 令牌改从 /debug/state.app.mcpToken 结构化读取。回归：ai-e2e --precheck 在日志被冲刷后仍通过，报告无令牌泄露。

造条目入队命令本身写 is_processed=0 并递增 version——护栏若拿造条目后的旧 version 当「回写是否发生」基准，会误报「version 变了，回写未被整批拒绝」。入队后再取一次 get_item 快照作为 version 基准，护栏路径要求 version 与入队后相同。回归：ai-e2e --case tags --repeat 3 3/3 护栏生效 PASS，报告 evidence.versionAtEnqueue 可核对。

**uiautomator bounds 本就是物理像素，坐标换算脚本禁再乘 dpr**：Flutter 期语义树给逻辑坐标、原生契约给物理像素——debug-bridge CLI 对语义 bounds 再乘 dpr 3.5 后坐标打飞，歪打在输入框上造成「指针开面板/语义开详情」假象（曾误导出「语义 click 与指针不等价」的作废结论：语义句柄与指针点击在卡片上行为一致=开详情）。跨端迁移期凡带坐标换算的脚本必对齐新契约 §5；语义等价须逐节点实证，不可框架级默认替换。回归=editor-smoke/selection-smoke 连续执行 (源: cli-dpr-coordinate、tap-equivalence / debug-bridge-e2e)

**文本锚点须兼容 label 字段 + stdin 管道护栏**：Compose 选择面 ActionBar 等控件语义只挂 label(contentDescription) 不挂 text，text 单字段匹配恒 0 命中（肉眼可见节点）；另 Node execFile stdin 管道不关闭会使 CLI 内 $(cat) 永久阻塞。修法=treeFind text 锚点兼容 label；debug-bridge.sh stdin 读加 timeout 护栏；长按入口用 long_press semantics consumed 验证。回归=scripts/e2e/ui-e2e.mjs treeFind + selection-smoke (源: debug-bridge-anchor-label / debug-bridge-e2e)

**freeze 期强校验 + Activity 解析委派**：CapabilityRegistry.freeze 装配期抛 IllegalArgumentException（重复 edgeId / 未注册 actionId）App 启动即崩；back 动作库内 findActivity(rootView.context) 真机取不到 Activity 回 navigator_unavailable。修法=edgeId 加节点前缀去重；actionRegistry.register(ActionDescriptor(navigate)) 委派 DebugActions 后再 freeze；back 宿主 actionHandler 前拦截委派 NavController.popBackStack。回归=DebugBridgeWiring.kt 装配序列 (源: debug-bridge-capability-freeze / debug-bridge-e2e)

**LazyColumn/StaggeredGrid items 禁 count×lambda 双源**：`items(count){ items[i] }` 模式 count 用旧快照、item lambda 读新 State 列表——条目跨分区迁移（置顶 pinned/items）时索引越界启动即崩（单用例跑不复现、连跑复现）。修法=List 重载 `items(list, key={it.id!!}){ }` 让 lambda 闭包条目本身、按 id 稳定追踪。回归=editor-smoke+selection-smoke 连续执行；全仓列表稳定 key 同口径 6 处已对齐（InboxPage 2026-11-24 修复口径） (源: inbox-staggered-index / debug-bridge-e2e)

**HTTP body 读取必须字节级**：serve() 以 Content-Length（字节单位）作 CharArray 长度按「字符」读 body——UTF-8 多字节时字节>字符永远读不满，服务端阻塞至 soTimeout 且外层 catch 静默吞掉，响应永不写出（含中文请求体 POST /mcp 0 字节响应挂死、delete_item 真机未落库且无报错）。修法=字节级 readLine(InputStream)（不预读）+ 字节级读 body 再 UTF-8 解码。回归=McpHttpServerBodyTest (源: android-http / native-rewrite)

**后台 binder 冷启动无 FGS start 权限**：AndroidRuntime FATAL ForegroundServiceStartNotAllowedException 从 Application.onCreate 炸穿进程（宿主侧表象=plugin cold-start timeout 5000ms）——后台进程被 binder bind 冷启动时无 FGS start 权限，enable 链路 ForegroundCoordinator.acquire 未捕获。修法=enable() 内 try/catch acquire 转 error 字符串路径（shutdown+return），restoreIfNeeded 既有 error 分支容错。回归=模拟器 force-stop 后冷启动，logcat 无 FATAL 且 [plugin-mount] ✓ 自动挂载 (源: goodhub-联调-binder冷启动FGS / misc)

**个人主装机禁跑 gradle connected/instrumented 测试面（UTP pm clear 事故）**：AGP9 connectedBenchmarkAndroidTest 在日常主装机跑 Macrobenchmark 后 app 数据被清空且 app 被卸载（logcat「Force stopping/clear data/clearApplicationUserData」+ 测后「deletePackageX」双包卸载） ➔ AGP9 UTP 对 instrumentation target 包测前 pm clear、测后卸载双包——「干净测试环境」语义与个人装机数据面直接冲突，且本仓 app 为 arm64 纯净包（x86_64 模拟器不可 run），专用设备缺位时 connected 面无安全落点 ➔ 个人主装机严禁任何 gradle connected/instrumented 面（macrobenchmark/BaselineProfile 生成/instrumentedAndroidTest）；个人装机性能采集一律走 app-debug-bridge（不装包、不 pm clear、不卸载）；connected 面仅限专用测试设备。回归=本规则 + context/todos.md 防回潮待办（真机验收窗口作业前清单核对） (源: device-connected-utp / perf-tuning T1.3 事故)

## 待归并（inbox）

- [native-jna] 现象=:app 单测 list_items 经 HTTP 返回空帧（serve() 外层 catch 静默吞异常），直调 engine.handleJsonRpc 捕获 UnsatisfiedLinkError: com/sun/jna/linux-x86-64/libjnidispatch.so not found ➔ 根因=:app 主依赖对 :core 传递的 jna jar 显式 exclude（运行时独用 AAR 口径），单测 classpath 无 jnidispatch；list_items→previewOf 走 rich_text JNA 首次触发加载，既往 :app 单测无一触碰该面故长期未暴露；另 :app 缺 :core 同款 RICH_TEXT_LIB/uniffi.libraryOverride 注入 ➔ 处置=:app testImplementation jna:5.17.0（jar 变体仅测试面，AAR 运行时口径不变）+ tasks.withType<Test>().configureEach 注入 RICH_TEXT_LIB/uniffi.libraryOverride（兄弟仓 cargo 产物探测，release 优先 debug 兜底）；回归钉=McpHttpPerfTest（PERF_RUN=1 跑 list_items 往返即钉） (Ref: perf-tuning)
