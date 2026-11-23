---
status: active
updated: 2026-11-22
---

# E4 主干批 · 设置页 + 自更新行为清单（T4.6 抽取，2026-11-22）

> 对应冻结契约：**C5 设置键位**（AiCapabilities 9 键 + ai_bg_process + collect_mode + machine_mode_enabled + update_source_url——`:core` AiCapabilities 键名逐字 + PrefsPort flutter. 前缀同文件兼容面已落）；视觉对账 = 像素基线 `settings_S1`（数值面归 T4.3b3）。
> 生成通道（T4.6 Kotlin）只读本文 + ui-design §5 + e4-theme-components.md。源参照 = `lib/pages/settings_page.dart`（1017 行）/`lib/pages/update_page.dart`（265 行）/`lib/update/*`（329 行）——抽取通道已读，生成通道禁读。

## 1. 拆解修正注记（实然 vs ui-design/todos）

- **MCP 网关组不在设置页**：ui-design §5 树首项「MCP 网关」= 文档滞后——实然（2026-10-15 调试手势拍板）MCP 调试服务**长按「关于」节头唤出调试 BottomSheet** 进入（McpPage），不进常规设置树（mcp-integration.md 口径已对数）。McpPage 本体 = **T4.7 锚**。
- **OCR「GMS 检测置灰」= 死分支保留**：:core `detectOcr()` 实然恒 `true`（T2.7 bundled 中文识别库不依赖 GMS，load() 亦忽略旧持久化 false 防锁死）——置灰分支结构保留（`ocrAvailable==false` 时不渲染置灰实然不可达）。todos「OCR GMS 检测置灰」注记为历史语义。
- **AI 模式节实然 = 5 开关**（todos「四开关」粗粒度）：图片 OCR / 链接离线抓取 / 端侧转写 / 退后台继续 AI 处理 / 端侧异步模式（GoodHub）；「隐私打码硬编码恒开」**不是开关**——「隐私与保险箱」节的 V2 灰置占位 tile（enabled:false 信息态）。
- **S3 备份 = 装配锚**：BackupService/s3_client/backup_manifest 三件 1377 行 sync 域未移植（AppGraph 装配锚注记归属 T4.6 域）→ 本节点 S3 节头 + 占位 tile + 锚 Toast，**(候) T4.6b 补挂**登记；RemoteConfigStore（口号/MCP instructions 热更缓存）随 update 域本节点一并移植。
- **子页挂账**：附件迁移 → T4.13 锚；最近删除 → T4.15 锚（路由已留）；模板库 → T4.10 域锚；MCP 调试页 → T4.7 锚。本节点四入口均可点 + 锚 Toast 非静默。

## 2. 设置页结构与状态源

- **形态**：HomeShell 第 3 tab（非路由页），自带 Scaffold + AppBar（title「设置」M3 titleLarge 左对齐、containerColor=surface、无 action 无返回）；☐ 只在「全部」页（2026-09-30 拍板），设置页顶栏纯标题；速记条矩阵由 HomeShell 承担（index!=0 不显示）。
- **ListView 全纵向滚动**（Sliver 化禁——Flutter ListView 对位 LazyColumn 即可，无隐显联动）。
- **节头 `_SectionHeader`**：labelLarge + primary 橘红，padding fromLTRB(16,16,16,4)。
- **四 listener 对位**：caps/models/aiQueue(gate)/backup 变更即整页刷新（ChangeNotifier → :core `listeners` + gate 状态读取重组）；`caps.ensureDetected()` 进页幂等触发；翻译可用性**每次进入实时查**（`checkTranslationAvailable` + `translationUnavailableReason`）；machine_mode 进页异步读。
- **节序与明细**（照录）：
  1. **AI 模式**：5 SwitchListTile（secondary icon + title + 动态 subtitle）——
     - 图片 OCR（document_scanner）：subtitle `_ocrSubtitle()` = 未检测「能力检测中…」/不可用「本机 OCR 不可用」/关「已关闭」/开「本机支持（内置离线识别库）」；value = `ocrEnabled && (ocrAvailable ?? true)`；不可用置灰（死分支保留结构）。
     - 链接离线抓取正文（download）：subtitle 恒「添加链接后自动抓取网页内容存为文本」。
     - 录音/音频 端侧转写（mic_external_on）：subtitle `_asrSubtitle()` = 下载中「下载中 N%」/就绪「使用 {名}（离线识别，无隐私上传）」/error「上次下载失败：{err}」/否则「需先下载模型（{size}）」；**开且当前档已下载 → `requeueUnprocessedAudio()` 重入队存量未转写音频**（幂等）。
     - 退后台继续 AI 处理（cloud_done）：subtitle = 内存压力「内存紧张中，已暂停新任务（恢复后续跑）」/关「关闭（退后台后队列暂停，回前台继续）」/开「退后台由前台服务保活，OCR / 转写 / 抓取继续处理」；value/onChanged = gate.backgroundProcessingEnabled。
     - 端侧异步模式（GoodHub）（memory）：subtitle 恒长文案（需 AI 宿主 App 在线…30 秒内自动取回结果…关闭则维持原云端链路——逐字）；默认关。
  2. **高级**：机器码（JSON 调试入口）（code icon）——KV `machine_mode_enabled`（settings_store 键位逐字）；subtitle「默认关闭；开启后详情页 ⋯ 菜单出现「机器码」项，切换人类态 / 机器态」。
  3. **翻译**：端侧翻译 switch（translate icon）——subtitle `_translationSubtitle()` = 检测中…/不可用（reason 优先，缺省「无可用引擎，产物保留原文」）/关「已关闭」/开「已就绪 · 目标 {label}」；value = `translationEnabled && translationAvailable`；不可用**置灰 + 小字原因，不静默降级**。目标语言 ListTile（language icon）——Dropdown 8 语（K_TARGET_LANGUAGES：zh/en/ja/ko/fr/de/es/ru + languageLabel）；切换即 `setTargetLang` + 重查可用性。字幕译文 ListTile（subtitles icon，无 trailing 动作）+ SegmentedButton 三段（仅原文 sourceOnly/双语 bilingual/分文件 separate）。语言包下载 tile（条件渲染：`translationAvailable==false && engine!=null`）——「下载 {label}语言包」+ TextButton 下载 → Toast「语言包已下载」/「下载失败（国内网络通常不可用）」。
  4. **语音转写模型**：三档卡片（`_AsrModelTile`，horizontal 12 vertical 4 padding、md12 圆角 Material）——选中 primaryContainer 底否则 surfaceContainerLow；radio checked/unchecked 20dp + 名 titleSmall + 体积 bodySmall（≥100MB 取整否则 1 位小数）+ desc 两行 + 状态行三态：下载中 LinearProgress(4dp, value=progress) + N% + 取消钮（cancel 18）／就绪 check_circle 16 primary + 「已下载」+ TextButton「清除缓存」／其余（error 显红字「下载失败：{err}」+ 重试/下载 TextButton.icon download 18）。**切档语义**：已下载直接切换 + 重入队；未下载仅切换选择（再点下载）。VAD 已内置 tile（enabled:false，graphic_eq）「语音分段随 App 打包，字幕开箱即用（无需下载）」；离线 AI 双态重构 tile（enabled:false，auto_awesome）trailing 粗体「V2」。
  5. **隐私与保险箱**：身份证/银行卡默认打码 tile（enabled:false，credit_card）trailing「V2」。
  6. **数据**：文本收集模式 ListTile（merge_type）subtitle 随模式（合并「合并（同源 5 分钟内追加为一条）」/分散「分散（默认，每次一条）」）+ SegmentedButton 两段（scatter/merge）→ KV `collect_mode`；附件迁移 tile（folder_copy，chevron）→ T4.13 锚；最近删除 tile（delete_sweep，chevron）→ T4.15 锚；模板库 tile（description，chevron）→ T4.10 域锚。
  7. **S3 备份**：**装配锚**——节头 + 占位 tile「S3 备份服务未移植（(候) T4.6b 补挂）」+ 点按锚 Toast。
  8. **关于**：节头**长按手势唤调试 BottomSheet**（「MCP 调试服务」ListTile：subtitle running/port → McpPage **T4.7 锚** Toast）；口号 PoeticText(about key, large:false) padding(16,4,16,8)；检查更新 tile（system_update_alt，chevron）→ push Routes.UPDATE。

## 3. 自更新域（本节点移植：update/ 四件）

- **UpdateService**：KV `update_source_url`（用户保存值优先，回退编译期注入默认源——原生对位 BuildConfig 字段/空串）；`setSourceUrl` 校验 http(s)；manifest = `{source}/goodshare-update.json` GET 200 取体 Gson 解析；**串包防线**：清单 applicationId 与本包双侧非空且不等 → 拒（UpdateException「更新源指向其它应用…」语义逐字）；APK 下载（进度回调 received/total）→ 临时文件 → **sha256 校验**（清单带 sha256 时，不符拒装）→ 安装（FileProvider + ACTION_INSTALL_PACKAGE，FileProvider 未声明 = 本节点补 AndroidManifest + res/xml/file_paths；authority 照 open_filex 语义自定 `{applicationId}.fileProvider`，失败 Toast「（首次安装需在系统弹窗中允许「安装未知应用」）」）。
- **UpdateManifest**：versionCode(int 必填)/versionName/apkUrl(String 必填)/sha256/changelog/applicationId/config 段；`isNewerThan(current)`；`matchesApplication`（任一侧缺失放行=向后兼容）。
- **RemoteConfig**：announcement/announcementId/mcpInstructions/flags/slogans；**RemoteConfigStore**：documents/remote_config.json 缓存（启动 load 损坏回空、检查成功 save）——装配点：GoodshareApplication.onCreate load + UpdateService.check 成功后 save（mcpInstructions 消费面 = T3.6 引擎 instructions 注入点，本节点只落存储+回填，接线挂 (候) 注记）。
- **UpdatePage UI**（路由页①无返回箭头 + 显式 × leading「关闭」）：三卡纵排 ListView padding 16——当前版本卡（v{version}（build {code}）+ 远程版本行 + message 行 + 下载进度 LinearProgressIndicator）+ Wrap 按钮族（检查更新 Filled cloud_download/下载安装包 tonal download[仅 newer]/安装 Filled system_update_alt[readyToInstall]）+ 公告卡（campaign icon，announcement 非空）+ 更新源卡（说明文案 + TextField hint `https://<host>/updates` + 保存更新源 OutlinedButton save）。
- **Phase 状态机**：idle/checking/downloading/readyToInstall；下载中禁其它钮；readyToInstall 消息「下载完成并已通过完整性校验，点击安装」。

## 4. 对拍锚点

- 像素基线 `settings_S1`（节头橘红/开关列/大标题形态——图形区 ≤0.5%）；数值对拍归 T4.3b3。
- 行为断言：开关翻转持久化（C5 键位逐字——RepositoryTest/prefs 文件直查）/ ASR 三态 subtitle / 机器码 KV / 收集模式 KV / 更新源 KV + 串包防线（假清单拒检）/ sha256 不符拒装。
- 源测试：`test/update_*` 若有（check 编排）+ settings 无 widget 测试（实然照录）。
- KV 兼容面：PrefsPort 同读 `FlutterSharedPreferences`（flutter. 前缀）——存量设置零迁移继承（C5 硬约束）。

## 5. 丢失点注记（shiguang 九项对号）

- IME：S3/更新源输入框常规（本节点 S3 占位无输入框）；更新源 TextField 单行。
- 预测性返回：路由页 UPDATE ①口径；设置页 = tab 无返回语义。
- 进程杀恢复：全 KV 持久化即恢复；UpdatePage 下载态不恢复（phase 回 idle，实然）。
- Dropdown/SegmentedButton = M3 原生对位（SegmentedButton 收口 lg16、去胶囊）；Dropdown 菜单 M3 默认（实然）。
- 无障碍：开关 Semantics 随 SwitchListTile 自带；节头为标题语义。
- 状态观测：caps/models/gate listeners 订阅刷新（禁轮询）；翻译每次进入实时查。

## 6. 动效意图（逐字）

| 项 | 参数 |
|---|---|
| 转场 | 设置 = tab（无转场）；UPDATE = MaterialPageRoute 默认 → navigation-compose 默认同源 |
| 下载进度 | LinearProgressIndicator 确定值（无自定义动画） |
| 其它 | 无自定义曲线（实然照录） |

## 7. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/pages/settings_page.dart`、`lib/pages/update_page.dart`、`lib/update/update_service.dart`、`lib/update/update_manifest.dart`、`lib/update/remote_config_store.dart`、`lib/update/installer.dart`、`native/baseline/frames/settings_S1.png`。
