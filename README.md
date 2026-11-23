# 拾贝 · goodshare

**日常分享收集器 + 个人 MCP 服务**（原生 Android：Kotlin + Compose，单版本；Android 首发，预留 iOS / 鸿蒙）。

> 2026-11-23 起 Flutter 实现面已退役（归档 tag `flutter-pre-retire`），`native/` 为仓根唯一工程。迁移对账证据链见 [docs/design/native-rewrite-eval.md](docs/design/native-rewrite-eval.md) 与 [docs/design/native-rewrite/parity-checklist.md](docs/design/native-rewrite/parity-checklist.md)。

在任意 app 里看到好东西，点「分享 → 拾贝」即可收集；app 内嵌 **Streamable HTTP MCP 服务**，桌面 AI 客户端（Claude Desktop / ZCode 等）可以直接检索、读取、写入你的收集。

## 功能

- **一键收集**：接收系统分享（文本 / 链接 / 图片 / 视频 / 文件），自动识别纯链接与「标题+链接」；附件复制进 app 私有目录，不怕源 app 撤销
- **浏览检索**：列表按时间倒序，关键词搜索命中标题/正文/标签；详情页可复制、再分享、删除；工作区 / 保险箱 / 标注 / 块工作流等完整能力面
- **MCP 服务**：内嵌 HTTP 服务（仅 `127.0.0.1:8765`，端点 `/mcp`，前台服务保活，24 hex 令牌 X-Api-Key 防护）；工具 44 个（读写族 / 队列族 / 块能力 / 工作区 / 模板 / 远程任务）
- **桌面接入**：USB `adb forward`（推荐）或 goodhub 网关（`:8766`）；stdio 型客户端用仓库自带桥 `mcp-bridge/stdio-bridge.mjs`（legacy 直连 + gateway 双目标）
- **更新体系**：应用内自更新（清单→下载→SHA-256 校验→FileProvider 安装器）+ 配置热更（公告 / MCP instructions 远程下发），见 [docs/guide/self-update.md](docs/guide/self-update.md)
- **端侧 AI**：MLKit（OCR / 分类 / 条码 / 翻译）+ sherpa 离线转写；端侧 LLM 走宿主远程任务面（goodhub）

## 构建与自检

```bash
cd native
./gradlew :core:test                       # JVM 单测（:core + :app）
./gradlew assembleDebug assembleRelease    # 双包构建（release 含 R8，arm64-v8a）
./gradlew :app:testDebugUnitTest           # :app 单测
node ../mcp-bridge/e2e-check.mjs           # 桥接端到端自检（可选）
```

环境要求：JDK 21（jvmToolchain）、Android SDK（compileSdk 37 / minSdk 34 / targetSdk 34，基线见 `.agents/skills/goodshare-native-workflow/SKILL.md`）；rich_text JNA 原生库查找序见该 skill。

## 桌面连手机（legacy 直连示例）

1. 手机安装 APK（`native/app/build/outputs/apk/debug/app-debug.apk`），打开 app →「MCP 服务」→ 打开开关，记下 **访问令牌**
2. 电脑执行 USB 转发（注意是 **forward**，不是 reverse）：

   ```bash
   adb forward tcp:8765 tcp:8765
   ```

3. MCP 客户端配置（Claude Desktop / ZCode 等）：

   ```json
   {
     "mcpServers": {
       "goodshare": {
         "command": "node",
         "args": ["<仓库路径>/mcp-bridge/stdio-bridge.mjs"],
         "env": {
           "GOODSHARE_URL": "http://127.0.0.1:8765/mcp",
           "GOODSHARE_TOKEN": "<app 内显示的访问令牌>"
         }
       }
     }
   }
   ```

   之后就可以问 AI：「我最近收集了什么」「找一下我存过的 xx」「把这段也存进去」。

> 经 goodhub 网关接入（主途径）见 [docs/guide/mcp-integration.md](docs/guide/mcp-integration.md)（Binder 同签名自动挂载 + 网关 `:8766` + PC 桥 `--target gateway`）。

## 目录

| 路径 | 内容 |
|---|---|
| `native/core/` | 纯 JVM 模块（数据 / 动作层 / AI 管线 / MCP 引擎 / 同步，163+ 镜像测试） |
| `native/app/` | Android 壳（Compose UI / 采集 / 前台服务 / 网络安全配置；JVM 单测含 HTTP 字节级回归） |
| `mcp-bridge/` | 桌面 stdio↔HTTP 桥接器（legacy + gateway 双目标，含 e2e 自检）——非迁移对象，保留 |
| `context/` | AI 协作记忆体系（dev-loop）；`.agents/skills/` 为项目规约事实源 |
| `docs/` | 设计 / 行为 / 接入 / 对账文档（含 native-rewrite 全套证据链） |

更多设计说明见 [docs/architecture/overview.md](docs/architecture/overview.md)、接入细节见 [docs/guide/mcp-integration.md](docs/guide/mcp-integration.md)。
