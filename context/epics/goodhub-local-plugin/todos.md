---
memo: todos
format: v3
epic: goodhub-local-plugin
---

# goodhub-local-plugin · 域内待办

> 条目编号 = 设计文档改造清单 #1~#10（SSOT：docs/design/goodhub-local-plugin.md §改造清单），memory 断点所述 #n 同此编号。
> 批次：#2~#5 为「能力平移」批次（不依赖 goodhub 侧就绪）；#6 SDK / #7 网关 / #10 节点卡依赖 goodhub 侧就绪；#8 文档随 #7 动笔；#9 为发布/联调签名门。
> 改判（2026-11-21，native-rewrite 评估 §7）：#7/#8/#9/#10 以 Flutter 版为前提的部分作废——#9 门禁实跑与 #10 真机联调改在**原生版包**上执行；#7 PC 桥与 #8 接入指南随原生版 MCP 面重写一并收口，Flutter 侧冻结不再投入。

- [ ] [2026-10-13] (功能)(层:L4)(重:中) #7 PC 桥迁移：mcp-bridge/stdio-bridge.mjs 直连 127.0.0.1:8765 改连 goodhub 网关 :8766（或换 goodhub 新 PC 桥）；DP2 回退并存期内 8765 仍可用，迁移随 goodhub 网关就绪（#10 §4.4 对齐后动）｜改判 2026-11-21：随原生版 MCP 面重写收口，Flutter 侧冻结 (src: 改造清单 #7)
- [ ] [2026-10-13] (文档)(层:L4)(重:轻) #8 mcp_page.dart 接入指南重写：本地插件自动挂载、PC 经 GoodHub 网关，移除 X-Api-Key token 概念（同签名零弹窗）；随 #7 迁移动笔，避免指南与桥路径两张皮｜改判 2026-11-21：随原生版 MCP 面重写收口，Flutter 侧冻结 (src: 改造清单 #8)
- [ ] [2026-10-14] (风险)(层:L1)(重:轻) #9 同签名确认（跨仓协调门）：**协调面已对齐（2026-10-14 回执）**——§3-1 goodhub `<uses-permission>` ✅已落(Manifest:16,2026-10-13 B2)；§3-2 现状对称（双方 release 均走 debug key，同机构建即同源，goodshare build.gradle.kts:56 ↔ goodhub :41），正式 release 证书机制已给口径（受控分发同 keystore，非阻塞 #10）；§4 选方案1（同机/同CI默认keystore零侵入）；§5 双方承诺跑指纹+真机探针。**剩 §5 门禁实跑受真机窗口(第三批=真机+BYOK云配置+第二真实服务)阻塞**。SSOT=same_sign_coord.md（新增 §8 回执归档）。#10 硬前置，门禁通过即解锁｜改判 2026-11-21：§5 门禁实跑改在原生版包上执行 (src: 改造清单 #9；same_sign_coord.md)
- [ ] [2026-10-13] (风险)(层:L1)(重:中) #10 真机联调第三批：与 goodhub 侧对齐 §4.3 节点卡展示位（在线点/延迟/工具计数/鉴权态）+ §4.4 PC 网关路径（本地插件走自动发现通道，非手填端点卡）。前置=#9 同签名 + goodhub 侧带 `<uses-permission com.zzh.goodhub.permission.MCP_SERVER>` 的同签名 debug 包；先用短工具 list_items/get_item，顺带验 R1 WAL 并发与 force-stop 随调随起自愈｜改判 2026-11-21：联调对象改原生版包，Flutter 版不再投入 (src: 改造清单 #10；memory 断点)
