# vendored：goodhub-mcp-sdk 离线 Maven 仓（构建产物快照）

> 本目录是 **goodhub-mcp-sdk**（github.com/loveheng/goodhub-mcp-sdk）`dist/maven-repo`
> 发布产物的入库快照，供 CI 与无 SDK 本地仓的机器免克隆解析依赖。
> 源仓 `dist/` 是 gitignore 的构建产物目录，不随仓提交——故本仓 vendored 一份。

## 为什么入库（而不是克隆源仓构建）

源仓 `main` 落后于已发布版本：`goodhub-mcp-plugin-core:0.6.1` 的「回调注册单槽改
广播式多客户端表」修复（源仓提交 a809fcd）**尚未推送到 origin/main**。克隆远端
main 会编出语义不同的旧 0.6.1（单槽注册），与本地已验证产物不一致。因此短期以
本快照为唯一可复现事实源；待源仓推送后，CI 可切换为「克隆源仓 + 构建发布」模式
（见 `native/settings.gradle.kts` 的 `GOODHUB_MCP_SDK_REPO` 覆盖机制）。

## 内容

- `maven-repo/`：标准 Maven 目录布局（`com/zzh/goodhub/mcp/<artifact>/<version>/`）。
  - 当前被 goodshare 消费的坐标：`goodhub-mcp-plugin-core:0.6.1`（pom 传递依赖
    `goodhub-mcp-contract:0.6.1`，kotlin-stdlib 走 mavenCentral）。
  - 其余版本/工件（0.1.0~0.6.0、ai-client/ai-runtime）为源仓 dist 全量快照，
    非 goodshare 直接依赖，保留以维持目录完整性与未来版本可用。
- 校验和文件（`.sha256/.sha512/.md5/.sha1`）已剥离——gradle 按仓库自行校验，
  file 仓不需要；完整性由本 README 记录的源快照 SHA-256 背书。

## 快照指纹（2026-12-26 从源仓 dist/maven-repo 复制）

| 工件 | SHA-256 |
|---|---|
| `goodhub-mcp-plugin-core-0.6.1.aar` | `d25582138c533ee2d12e874c04c802dc18aa1da528d9b3d76180f5ab51e79b30` |

源仓对应提交：本地 HEAD `fc5755a`（VERSION=0.6.1），发布命令
`./gradlew :contract:publishReleasePublicationToDistRepository :plugin-core:publishReleasePublicationToDistRepository`。

## 维护纪律

- **升级 SDK 版本时同轮更新本目录**：从源仓 `dist/maven-repo` 重拷对应版本工件，
  更新上表 SHA-256，并同轮验证 `native` 构建与 MCP Binder 链路。
- 本目录是只读产物快照，**勿手改任何 .aar/.pom/.module**。
- 源仓推送 0.6.1（或更新版本）后，评估切换 CI 为克隆构建模式并删除本目录。