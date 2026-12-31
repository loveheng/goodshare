---
status: active
updated: 2026-12-31
---

# 自更新与热更指南

> 原生单版本口径（2026-11-23 切换点 A，Flutter 面退役）；Dart 热更（Shorebird）层已随退役移除。

拾贝的更新体系分两层，按需启用：

| 层 | 机制 | 改什么 |
|---|---|---|
| 应用内自更新 | app 检查远程清单 → 下载 APK（带进度 + SHA-256 校验）→ 拉起系统安装器 | 一切（整包） |
| 配置热更 | 清单里的 `config` 段随检查更新下发并缓存 | 公告、MCP instructions、功能开关 |

## 1. 更新源托管（应用内自更新 + 配置热更）

任选一个静态托管（推荐 **gitee**，国内可达；github raw / 自建均可）：

1. 建一个仓库（可私有转公开 raw，或用 gitee Pages），建目录 `updates/`
2. 放两样东西：
   - `goodshare-update.json`（清单，格式见下）
   - APK 文件（如 `app-release.apk`）
3. 在 app「更新」页填入目录 URL，如 `https://gitee.com/<user>/<repo>/raw/master/updates`

### Cloudflare R2（推荐：国内外均稳、免流量费、可控）

适合作为常驻更新源。前置：Cloudflare 后台对该 bucket 开启「公开访问」并绑定自定义域（如 `update.example.com`），确保 `https://<域>/updates/...` 可公开 GET。

1. 准备仓库根 `.env`（参考 `.env.example`）：填 `R2_ACCOUNT_ID` / `R2_ACCESS_KEY_ID` / `R2_SECRET_ACCESS_KEY` / `R2_BUCKET` / `R2_PUBLIC_DOMAIN` / `REMOTE_PREFIX`（多 app 共用同一 bucket 时必须按 app 隔离，如 `updates/goodshare`，见文末注意事项）。无需额外 CLI（上传由 `scripts/upload-r2.mjs` 用 Node 内置模块完成；脚本读取优先级：根 `.env` > `scripts/.env`）。
2. 构建原生 release 包：`cd native && ./gradlew assembleRelease`（产物 `native/app/build/outputs/apk/release/app-release.apk`，arm64-v8a，版本号取 `native/app/build.gradle.kts` 的 `versionCode/versionName`）。
   然后算 sha256 → 生成 `updates/goodshare-update.json`（格式见下节）→ 用 `node scripts/upload-r2.mjs`（读根 `.env`）上传 apk + json 到 R2。
3. 得到「更新源 URL」，形如 `https://update.example.com/updates`，填进 App「设置 → 关于 → 检查更新 → 更新源」（KV `flutter.update_source_url`）。
   - 原生版默认更新源为空串（无 Flutter 时代的 `--dart-define` 编译期注入），**首次需手动填源一次**，其后持久化保留；这是迁移的实然注记（parity-checklist 更新体系行）。
   - 历史 Flutter 发布链（`scripts/release-r2.sh` 的 `flutter build` + `--dart-define`）已随 2026-11-23 切换点 A 退役（归档 tag `flutter-pre-retire`），脚本保留但标注勿用。

> `r2.dev` 默认公开域有限速，不建议作生产更新源；生产请绑定自定义域（自定义域免 egress 流量费）。`R2_PUBLIC_DOMAIN` 与 `REMOTE_PREFIX` 共同决定最终 URL 与 App 端源地址，务必一致。
>
> **多 app 共用同一 bucket 时，`REMOTE_PREFIX` 必须按 app 隔离**（如 `updates/goodshare`、`updates/shiguang`）：各 app 的 APK 与清单对象路径完全相同（`app-release.apk`），后发覆盖先发；且源地址指错即「串包」——A 拉到 B 的清单与安装包。防御两层：**发布侧** `REMOTE_PREFIX` 按 app 隔离 + **客户端**清单 `applicationId` 与当前包名比对，不一致拒装拒用。

### 清单格式 goodshare-update.json

```json
{
  "versionCode": 3,
  "versionName": "1.1.0",
  "applicationId": "com.zzh.goodshare",
  "apkUrl": "https://gitee.com/<user>/<repo>/raw/master/updates/app-release.apk",
  "sha256": "<apk 的 sha256，建议必填>",
  "changelog": "修复文本分享丢失；新增热更体系",
  "config": {
    "announcement": "公告文本，可省略",
    "announcementId": "2026-09-27-1",
    "mcpInstructions": "覆盖 MCP initialize 的 instructions，可省略",
    "flags": {},
    "slogans": {
      "splash": "收下微小的喜欢，等待被需要的瞬间。",
      "empty": "把零碎的喜欢收进口袋，在需要的时候开成花。",
      "about": "时间会模糊记忆，但你的喜好，一直在这里安放。",
      "detailFooter": "未必次次有用，但每次想起，它都在这里等回应。"
    }
  }
}
```

- `versionCode` 与原生 `native/app/build.gradle.kts` 的 `versionCode`（如 8071）比较，**大于**才提示更新
- `minVersionCode`（可选整数）：当前 build 低于该值时更新页转为全屏「必须升级」提示（仅保留下载/安装，无关闭入口）；缺省/null 不强制
- `sha256` 生成：`sha256sum app-release.apk`
- `applicationId`：清单声明归属的应用（`release-r2.sh` 发布时自动写入）。客户端拉取清单与下载前都会与当前应用包名比对，**不一致直接拒用**（连 `config` 段也不应用）——多 app 共用同一更新托管（如同一个 R2 桶）时防「串包」：装到来路不明的 app、或把别人的公告/MCP 指令/功能开关当成自己的配置。旧格式清单无此字段时放行（向后兼容），完整性仍由 `sha256` 兜底
- `config.mcpInstructions` 非空时会覆盖 MCP `initialize` 返回的服务说明（下次客户端连接生效）
- 公告随「检查更新」刷新并缓存，更新页展示

### config.slogans（文青风口号热更）

`config.slogans` 是可选 map，按落点 key（`splash` / `empty` / `about` /
`detailFooter`）覆盖 App 内四处文青风口号的文案（原生 `native/app/.../ui/components/Slogans.kt` 消费，随 `RemoteConfigStore` 缓存）。

- `splash`：首页「全部」**空态欢迎语**（原拟作启动闪屏，已改为融入主界面空态，无独立遮罩页）
- `empty`：各**类型页空态引导**
- `about`：设置「关于」区顶部
- `detailFooter`：详情页滚动底部
- **可部分覆盖**：只下发改动的 key，未覆盖的 key 仍用 App 内置的本地默认值。
- **缺失该段或某 key 为空**：回退本地默认口号，不会空白。
- 与公告同理，随「检查更新」刷新并缓存（`RemoteConfigStore` 持久化）。

### flags.llmManifestUrl（端侧大模型目录热更）——**已退役**

> [已退役 2026-10-14] 端侧 LLM 随 ai-app-split M2 整体迁出（`lib/ai/llm_model_manager.dart` 已删，`RemoteConfigStore` 不再消费该 key），模型目录热更改由 AI 宿主 App 自管。以下 manifest 格式仅存史备查；仓库样例 `updates/llm-manifest.json` 已清理移除（无代码消费）。继任文档：`docs/design/ai-app-split.md`。

```json
"flags": {
  "llmManifestUrl": "https://<host>/llm-manifest.json"
}
```

manifest 格式（样例已移除，仅存史备查）：

```json
{
  "models": [
    {
      "id": "qwen25-1.5b-q8",
      "name": "通用 · Qwen2.5-1.5B",
      "desc": "展示描述",
      "file": "xxx.litertlm",
      "size": 1597931520,
      "repo": "owner/repo",
      "url": "https://...（绝对地址，与 repo 二选一，优先于 repo）",
      "socModel": "SM8750（可选：仅该机型可见/可选更新）"
    }
  ]
}
```

- `id/name/file/size` 必填；`repo`（HF 仓库拼接 `{base}/resolve/main/{file}`，默认 hf-mirror）与 `url`（绝对地址，R2 自托管 / gated 中转用）**至少一个**
- `socModel` 填了则仅该机型可见（`ro.soc.model` 精确匹配）；不填为通用包
- 坏条目自动跳过；**空目录视为无效 manifest，绝不覆盖本地可用目录**；拉取失败静默保留 last-good（`documents/llm_manifest.json`），离线/首次安装回退内置兜底目录
- **本地可用性只由文件本身决定**（云端目录是建议不是许可）：旧文件永不禁用，同 id 换文件仅提示「云端有新版本可更新」，manifest 移除的条目以「本机保留」叠加展示照常可用

### 发布流程

```bash
cd native && ./gradlew assembleRelease   # 产物 app/build/outputs/apk/release/app-release.apk（arm64-v8a）
cp app/build/outputs/apk/release/app-release.apk <更新源目录>/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
# 编辑 updates/goodshare-update.json 的 versionCode/versionName/sha256/changelog/applicationId
git add . && git commit && git push   # gitee raw 即时生效
```

> 原「Dart 代码热更（Shorebird）」节随 2026-11-23 切换点 A 删除（Flutter 退役，Dart 补丁机制无对应面）；原生无字节码热更，迭代走整包自更新。历史说明见归档 tag `flutter-pre-retire`。

## 安全提示

- 清单与 APK 建议放同一可控源；`sha256` 校验已内置，**不要**留空发布
- 更新源可随时在 app 内修改；发现源被污染立即换源并重置
