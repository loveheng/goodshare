---
status: active
updated: 2026-11-22
---

# E4 基座批 · 宿主装配与生命周期底座行为清单（T4.2 抽取，2026-11-22）

> 对应冻结契约：**无**（实现件）；数据 codec 面（QuickNoteDraft/Annotation/几何）已随 T1.4 落 :core，本节点只落**平台面**。
> 对拍 = 冷启/旋转/杀进程恢复真机走查 + 草稿往返真库走查。生成通道（T4.2 Kotlin）只读本文 + ui-design.md §3（返回口径）。

## 1. 职责与契约面

- 装配序（main.dart 9 步）已在 [e4-theme-components.md](e4-theme-components.md) §4 逐字照录——本文不复制，只补**原生化新增面**（Application 壳）。
- 生命周期枢纽 / 数据流 / 媒体路径 / 草稿 / 标注 / 三 Store / AI 队列门控 / 导航承载，共八面。

## 2. 生命周期枢纽（AppLifecycleManager 对位）

- 广播中心：生命周期状态变更 → 订阅者各自过滤（任务队列/安全中心/草稿管理器解耦）。
- 便捷流两根：`onResumed`（队列排空/草稿恢复）；`onBackgrounded = paused || inactive`（草稿防抖写盘/FLAG_SECURE）。
- **口径不对称照录（禁统一）**：PrivacyBlurOverlay 只认 paused/detached/hidden（忽略 inactive——启动动画/通知栏误触发防永久黑屏），而 onBackgrounded **含 inactive**（宁可多写盘不丢字）。两个消费点语义实然不同。
- 内存压力广播（didHaveMemoryPressure 对位 Activity.onTrimMemory）：AI 队列据此优雅中断推理。
- Compose 对位：LifecycleEventObserver → SharedFlow（订阅侧 onSubscription 屏障，lessons【stream-协程化】）；onTrimMemory → 同一 hub。

## 3. Repository→UI 数据流（RepoAutoReload 双通道对位）

- :core Repository 已有 `changeListeners`/`itemChangeListeners`（E1 移植 ✓，executeAll 事务边界批量回调 txnTouched）。
- 双通道语义：①仓库监听器实时刷新（MCP/AI 管线写入后前台同步刷）②**onResumed 统一重读兜底**。
- ②的实然成因照录：Flutter 时代 goodhub 经 Binder 后台 **isolate** 写库，本进程 Repository 不 notify → 回前台重读。原生化后写路径同进程单实例（McpBinderService 同进程），isolate 分叉消失——兜底**防御性保留**（降级注记：成本一次重读，防未来多进程化回归）。
- UI 承载：:app 包 StateFlow（collectAsState），页面层禁直挂 listener 散样板。

## 4. 附件与媒体路径面（attachments.dart 逐字）

- 私有附件目录 `documents/shares/`（不存在即建）；copyToAppDir = 外源复制进私有目录（防源 URI 撤销），命名 `{ts}.{ext}`，ext 缺失或 >8 字符退 `{ts}`。
- **local:// 相对标记 SSOT**（rich-text-media §2）：human_md 行内媒体一律写 `local://<documents 内相对路径>`，**绝不写绝对路径**（沙盒 UUID 升级后变）；渲染层同步解析拼接当前 documents 目录。
- 启动预热（warmDocumentsPath 先于 UI，否则 local:// 原样透传加载失败）；缓存未就绪分支 = `[DEGRADE] local_media_base_not_ready` 透传走失败三态。
- **平台承载差异（改进非漂移）**：Android getFilesDir 同步可得 → :app MediaPaths 于 Application.onCreate 同步初始化，预热竞态窗口消失；[DEGRADE] 分支保留为防御。
- toLocalMediaUrl 反向标记（路径不在 documents 内 → 原样返回，历史绝对路径兼容口径）。
- **MediaTrashSession（媒体回收站，2026-10-04 拍板）**：移除媒体不即删——rename 进同目录 `.trash_media/<会话>/`（同卷 rename 原子）；撤销=rename 回原位（原位已存在视为已还原）；编辑器销毁清自己桶；入桶顺手清扫同父 >24h（kTrashStaleAge）陈旧桶（进程杀孤儿）；全同步 IO（微秒级 syscall 消除「入桶未落完成账目先行」竞态）；失败返回 null 调用方保文件原位（宁滞留不丢数据）。**每编辑器实例独立会话**（多编辑器并存互不清桶）。
- T4.1 已留 `MediaPathResolver` 端口（ContentCard 消费）——本节点落 MediaPaths 单例实现并接线。

## 5. 草稿面（DraftStore；codec 已在 :core）

- DraftPersistencer 端口形状：`save(id, targetId, content) / load(id) / delete(id)`；UI 宿主经端口读写不直连库（测试注入内存实现——FFI 跨用例泄漏教训）。
- 生产实现 = drafts 表（Repository.upsertDraft/getDraft/deleteDraft，E1 已落）；**草稿三口 flush**（收合/dispose/退后台——quick-note-draft 规范，「零阻力吞噬」致命考点，T4.11 消费）。
- QuickNoteDraft codec（段序 ['t','i','a','v'] 第 3 位可选 alt + tags/todo/expanded；tryDecode 损坏 null 不阻断书写）已在 :core ✓。
- TagEditorSheet 的 TagDraftStore 端口（T4.1 预留）收敛到同一端口形状（`tag_editor` 键）。

## 6. 标注面（AnnotationStore；codec 已在 :core）

- `documents/annotations/{itemId}.json`；**顶级哨兵 `'item'`** 复用旧文件名保证历史数据零迁移；行内块 key（local://…含非法文件名字符）→ base64url 编码（去 `=`）作稳定文件名：`$itemId.{b64}.json`。
- load 失败兜底空列表（不阻断）；纯文件 IO 与 OCR 文本落 human_md 解耦、不进 AI 队列。

## 7. 字幕/译文 Store 真机装配（E2 缓办件）

- SubtitleStore：`documents/subtitles/{itemId}.srt|.vtt`；TranslationStore：`documents/translations/{itemId}.{lang}.md`——与 shares/annotations 同层私有目录；codec E2 已落，落 documents 基路径注入 + 目录懒建。

## 8. AI 队列门控（AiQueueService 对位；消费循环 :core E2 已落）

- `inferenceAllowed = !isBackgrounded || (deviceOk && !memoryPressure)`；`deviceOk = charging || full || batteryLevel ≥ 40`。
- kick()（handler onEnqueued → 队列踢脚）；onResumed 排空；onMemoryPressure 优雅中断；僵尸回收（30s 无心跳重置 pending——远程任务面，T3.12 已落 goodhub 侧）；进度 timer。
- 前台保活：ForegroundServiceCoordinator 双通道（mcp=DEFAULT「拾贝 MCP 服务运行中」/ ai=LOW 静默长任务），最后 release 停——**:app McpForeground 已承**（T3.6/T3.12），本节点接 AI 侧 acquire/release。
- battery_plus 对位 = ACTION_BATTERY_CHANGED sticky + BatteryManager（零权限）。

## 9. 导航承载（原生化新增面——实现选择，非 Flutter 对账面）

- Flutter 侧 = Navigator/PageRouteBuilder 原生栈（ui-design §8）；原生对位默认建议 = **androidx.navigation:navigation-compose 2.8.x**（BOM 2024.12 同代；支持共享元素转场——§2.5 卡片→详情 morph 锚点依赖）。
- 备选：自管 backstack（贴 Flutter 原型但转场/状态恢复自造，淘汰理由=重复造轮）。
- 返回口径三落法（ui-design §3，冻结语义）：①路由页（详情/MCP/更新/任务队列/最近删除/视频全屏）无返回箭头，系统返回天然 pop；②状态层级视图（保险箱视图/工作区进入态）PopScope 接管返回=退上级状态不退 app；③画布手势兜底（canPop:false——T4.14 消费）。
- Sheet/Dialog 关闭钮与速记收起箭头保留（语义非导航返回，例外口径）。

## 10. 对拍锚点

- 真机三态走查：冷启（首帧无白闪——windowBackground 已 T4.1 落）/ 旋转（Activity 重建后导航态与页面状态幸存）/ 杀进程恢复（草稿恢复入口就绪、MCP 开关冷启自动恢复 restoreIfNeeded T3 已落）。
- 草稿往返：DraftStore 生产实现接真库（:app JdbcBridge）读写走查。
- 监听器面：MCP 写一条 → 前台列表实时刷新（单进程通道）。

## 11. 丢失点注记（shiguang 九项对号）

- 进程杀恢复：草稿三口 flush 承载点在本节点装配面（口本身 T4.11 消费）。
- 状态观测：lifecycle hub 结构化流（禁 UI 树显隐推断——ai-e2e 教训）。
- 权限态：battery 监听零权限；onTrimMemory 系统回调。
- 双包并存数据目录：.native 包独立 sandbox——附件/DB 迁移互通归 E5 真机升级链（C5），本节点不处理。

## 12. 动效意图

N/A（本节点无动效面；导航转场曲线/时长归各页面节点逐字抽取）。

## 13. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/app/lifecycle_manager.dart`、`lib/share/attachments.dart`、`lib/ui/repo_auto_reload.dart`、`lib/models/draft_store.dart`、`lib/models/annotation.dart`（AnnotationStore 段）、`lib/ai/subtitle.dart`（SubtitleStore 段）、`lib/ai/translation.dart`（TranslationStore 段）、`lib/ai/ai_queue_service.dart`、`lib/main.dart`（装配序，已录 §4 于 e4-theme-components.md）。
