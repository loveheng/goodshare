---
dev-loop: memory
format: v1
epic: native-rewrite
---

# native-rewrite · goodshare 全量原生 Android 迁移

- [挂载] docs/design/native-rewrite-eval.md

## 目标
goodshare 由 Flutter 全量迁移原生 Android（Kotlin + Compose），不走 hybrid 中间态，单版本切换。AI 执行，主约束=验证对账与生态选型缺口，不是编码工时。

## 断点
- [断点] 下一步：E4 UI 全量 Compose 重写（=T4，大节点未拆解——开工前先出拆解清单立 todos；输入=e2-ai-domain/e3-mcp-face 双 behavior active 清单 + W6-a Pull 消费端 + TC9/m-blob 构造挂账 + 像素基线 6 组 + compose-宿主 insets 教训）｜E3 面已收官（T3.1~T3.12 全 [x]），挂账 (候)×2 随 E4 释放
- [2026-11-20] 评估完成并拍板：用户明确「不使用中间态、使用 AI 能力一步到位」，渐进/hybrid 路线否决；评估 SSOT 落盘 docs/design/native-rewrite-eval.md（§4 模块映射 / §5 生态缺口 / §6 E0~E5 阶段 / §7 在途工作改判 / §8 验收标准）。

## 显式决策
- [2026-11-20] 路线拍板：全量原生一步到位，无双轨并存期；Flutter 代码全量退役。评估稿结论（渐进路线）被用户推翻，以本决策为准。
- [2026-11-20] 主约束重排：AI 执行下编码工时退为次要项，风险第一公民=迁移后行为逐项等价的证据链（MCP 工具对照复用 goodhub #10 对照法；parity 以 docs/project/index.md 功能归属表为清单）。
- [2026-11-20] 在途工作改判：goodhub-local-plugin #9/#10 改在原生版上执行；#7/#8 随原生 MCP 面重写收口；ai-app-split 遗留四项 `候` 级延后件（freezer FGS/离线补发/云端无终态/pendingDelivery 清账；M1–M4 已收官）等以 Flutter 为前提的延后项随迁移改判到原生版落点，Flutter 侧冻结。
- [2026-11-21] 分支形态拍板：同仓分支 native-rewrite（自 main@bd62c47 切出）承载迁移，评估稿默认「另开新仓库」作废；工程形态承 goodTools/shiguang 先例 = 仓内独立 native/ 零 Flutter Gradle 工程先行（:core 禁进 Flutter android/ 根），E5 切换点提升仓根退役 Flutter 面。
- [2026-11-21] [SSOT 修正] schema v16 ➔ v23（lib/data/db.dart 实测 version: 23）＋ 数据选型 Room ➔ SQLDelight/OpenHelper 优先、不引入 Room（shiguang D4 先例：room_master_table 纠缠/Cursor 懒执行/WAL 池化回调三坑）；迁移硬约束改述=与 sqflite v23 现网库逐列对齐 + 新装≡升级全结构同构对拍。评估稿 §3/§4/§6/§8 与 todos E1 已同步改写。
- [2026-11-21] 三仓教训前置吸收：goodhub/goodTools/shiguang 的 native-migration 教训按 goodshare 架构过滤 15 条，落 lessons.md §native-rewrite 前置（E0 开工前必读）；AI 施工规程并入评估稿 §9（生成通道禁读 Flutter 实现体/黄金向量只读契约/边界向量人工确认语义）；像素基线采集前移 + R8 keep 预审计并入 E0。
- [2026-11-21] [SSOT 补记] markdown 媒体行通道拍板（T1.7 confirm 台账裁决，用户选 B）：:core 经 JNA 5.17.0 直连 rich_text Rust 核心（librich_text_uniffi 扁平 C-ABI rt_parse_to_json，与 Dart ffi.dart 同库同函数，解析语义单一事实源零漂移）；自持窄扫描器（方案 A）否决。查找序 RICH_TEXT_LIB→库名→兄弟仓 cargo 产物（gradle test 探测兜底）；E2/E3/E4 原生消费走同通道，勿另起解析实现。护城河/块校验两消费点的递归口径不对称（lostMediaUrls 顶层 only、findMediaRow 递归 Quote）属实然契约，禁统一。
- [2026-11-21] [SSOT 修正] T2.9 LiteRT-LM/GenieX 原生栈 ➔ 不接入（用户拍板 2026-11-21）：E2 范围摘除，评估 §6-3 同步改判；端侧 LLM 语义走宿主远程任务面（llm_summarize/llm_tags/template_apply 本就是远程集合），原生端侧无消费面。T2.8 sherpa ASR 走同源下载链（hf-mirror→运行期下载进 app 私有目录不入仓，真机冒烟为验收）。
- [2026-11-21] 双包并存对比策略（用户拍板）：线上包（v1.3.3 线上分发）继续承载既有接入链路（MCP 接入/接入指南/PC 桥口径不动）；原生版以 `.native` 后缀 +「拾贝 Native」标识并存真机，parity 双包直测对比。Flutter 构建断链（app_debug_bridge path 断链）**不修**——基线/参照用现成产物（已采 6 组基线帧来自 11-09 debug 变体：主干 UI 与线上包同源，且 debug 有桥可采帧；线上 release 无桥、本机 screencap 对 Flutter 恒黑，物理不可采）；构建链修复随 P5 切换点 Dart 桥退役统一收口（暂缓）。
- [2026-11-21] E2 收官：T2.1~T2.10 全 [x]（T2.9 拍板摘除）；:core 267/267 + 真机 8/8；behavior/e2-ai-domain.md 对账清单 draft 待人工转正；归属改判四项——ai_diff/ai_session→E4、ai_proxy/on_device_service→E3（E3 拆解输入）。
- [2026-11-21] E2 工程事实：R8 release 175MB 主因 = MLKit bundled 模型（E5 发布体积决策输入）；connectedDebugAndroidTest 会卸载双 APK 且 external files 随卸载清空——真机供料流程 = 装后 push + am instrument（非 install -r）；MLKit/sherpa 接入 API 实情坑（TranslatorOptions 内部 code/OfflineRecognizer AssetManager null/Vad 类名）细节入 devlog 历史，按需 `git log -p -- context/` 回溯。
- [2026-11-21] E3 面收口：T3.1~T3.7/T3.9 全 [x]（T3.8 PC 桥收口跨仓挂账，待 goodhub 网关窗口）；:core 346/346（mcp_golden/ 76 向量 + Schema 钉子 3）+ 真机冒烟 2/2（Binder + HTTP）；对照法 #10 双端 dump diff 意外漂移 0（唯一留存=batch description 裁决项），mcp_schema_diff.py 留仓作 T3.9/T3.12 回归钉。
- [2026-11-21] E3 工程事实：transport 走 goodhub-mcp-plugin-core 0.6.0 基类三接管口（handleJsonRpc/onHostCallback/onHostAnswerReverse，SDK 已交付，#6 兜底前提更新），工具派发保持 :core ToolRegistry 自有 @McpTool（SDK 反射派发器不启用）；实然 44 工具（guide 42 滞后，指南已对数）；HTTP loopback 仅 127.0.0.1 调试通道、token 24hex 仅调试面（接入门槛走 Binder 同签名零弹窗）；mcp-integration.md 重写为双通道结构（Binder 主机制 + HTTP 调试附录 + PC 网关挂账节 + 双包过渡口径）；测试客户端坑：HttpURLConnection 对无长度 SSE 缓冲不吐帧，裸 Socket 客户端即正常（服务端无缺陷）；on_device_service W6-a Pull 消费端归 E4 UI 面（T3.12 清点）；preview 回退 UNCERTAIN 留痕（rich_text E4 缓办面）。
- [2026-11-21] [SSOT 修正] MCP batch delete_forever 实然无永删权限（动作层门禁仅 ui，单条拒 forbidden、多条混入拒 invalid_request）➔ T3.2 裁决 A 前提修正，向量 .mirror 改 .gate 钉拒绝语义 (Ref: docs/design/native-rewrite-eval.md ## 决策日志)
- [2026-11-21] T3.10~T3.12 E3 面收官：门禁实跑通过（三包指纹同源 c2939822…cfc87 + 原生包 bind 探针，#9 关）；:core tools/list 增发 _meta.goodhub.visibility=shared（F1.9 海关对齐原生增量）→PC 投影 44 现身；goodhub 侧三任务交付实测（节点卡 tools 源注入/写链读体字节字符混淆修复【挂死真因=中文 body 恒差读→30s soTimeout 杀连接，前轮 5 轮挂死全系陈旧 p5 包实然】/L2 会话豁免外置）+ TC1~TC14 对账落 goodhub thirdconnect §12；T3.8 桥升 1.1.0 双目标（gateway 桥内适配窄面，验收 5/5）；behavior 双清单 active（e2-ai-domain 用户过目放行）；goodhub epic #7~#10 全闭；挂账 (候)×2=TC9 大附件真机构造/m-blob 网关 resources/read（需 E4 导入 UI，契约面已由引擎向量+透传覆盖）。§8 MCP 面验收（契约/门禁）全过，功能 parity 与数据面归 E4/E5。
- [2026-11-21] SERVER_ID 对撞拍板 A 停用轮换（B 拆分否决留档：经网关双挂需求随双包并存期延长出现再立项）；[SSOT 修正] 网关 loadCatalog「安全项」误判撤销（62d395e 已按请求填充注解目录，误判成因=读码窗口截断+未核已装 APK 版本线） (Ref: docs/design/native-rewrite-eval.md ## 决策日志)
