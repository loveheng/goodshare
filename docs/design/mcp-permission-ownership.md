---
status: draft
updated: 2026-12-28
---

# MCP_SERVER 权限定义权归属治理

> 跨仓契约治理 epic。裁决（用户 2026-12-28 拍板「采纳/开工」）：**`com.zzh.goodhub.permission.MCP_SERVER` 的 `<permission>` 定义声明唯一归 goodhub 宿主单源持有；所有插件仓（goodshare/shiguang/goodTools/SDK sample 模板）一律纯 `<uses-permission>` 引用方**。权限名、action 名、SERVER_ID 四常量零变更（纯归属规则收敛，线格式与发现机制不动）。
>
> 契约 SSOT 联动：goodhub 仓 `docs/design/thirdconnect.md` §1.2.6 + `docs/design/local-plugin-access-trust.md` §3（「插件自声明 `<permission>`」旧口径须改写——该口径对多插件生态结构性不成立，2026-12-28 两次实证踩雷）。代码级契约注册 = goodhub-mcp-sdk `McpContract.PERMISSION_MCP_SERVER` 常量注释。

## 1. 问题与实证（2026-12-28）

**现象**：goodshare 真机更新被拒 `INSTALL_FAILED_DUPLICATE_PERMISSION: Package com.zzh.goodshare attempting to redeclare permission com.zzh.goodhub.permission.MCP_SERVER already owned by app.shiguang.shiguang`。

**根因链**（三层）：

| 层 | 事实 |
|---|---|
| 契约层 | `local-plugin-access-trust.md` §3 规定「插件**自声明** `<permission>` 定义」——生态有 4 个插件面（goodshare/shiguang/goodTools/SDK sample），同名 signature 权限多定义主必撞 DUPLICATE_PERMISSION。**契约对多插件生态结构性不成立** |
| 执行层 | 同日两处独立踩雷后各自局部收敛：goodTools 降为纯引用（commit 357f35b，注释自述「定义权归拾光单源」）；goodshare 真机更新被拒。但 goodshare/shiguang 两仓清单仍带定义声明，与已收敛事实互相矛盾 |
| 架构层 | 临时口径「单源=拾光」把全家信任根押在最年轻、最易卸载重装的日程 app 上——定义主卸载即权限记录消失，所有插件服务护门与宿主授权全断；且各仓注释/文档三套口径并存 |

**附带证伪**：goodTools memory 12-26「同签名可共存、混签名才拒装」认知被当日实证推翻——同签名族内 goodshare 更新照样被拒（定义主易主后 redeclare 即拒），该条须一并修正。

**本轮装机绕过**（已还原，非正解）：goodshare manifest 临时摘除定义声明完成覆盖装（权限记录随 shiguang 存留、bind 鉴权 signature 级不受影响）；**下次装包仍会被拒**，直至本治理落地。

## 2. 方案裁决（方案 A，已拍板）

**定义权归宿主（goodhub）单源**：

- goodhub（宿主，信任根=生态核心、最稳定、本来就必须常驻才能消费插件）：manifest **新增** `<permission android:name="com.zzh.goodhub.permission.MCP_SERVER" android:protectionLevel="signature" />` 定义。
- 插件仓（goodshare/shiguang/goodTools/SDK sample）：manifest **摘除**定义声明，降为纯 `<uses-permission>` 引用（goodTools 已是引用方形态，仅注释口径「归拾光」改「归宿主」）。服务护门 `android:permission=` 语义不变——护门只要求权限有定义，不要求护门方自己是定义主。
- 鉴权链不变：signature 级权限，同签名（同机 debug keystore / 同 release keystore 族）客户端声明 uses 即获授权，bind 零弹窗；第三方仍走信任卡片白名单（trust §4 不受本裁决影响）。

**否决备选**：

- **B=维持拾光单源**（当日既成事实的最小延续）：否决——信任根押在最易变 app 上（卸载即全家 bind 面崩）+ 与契约 SSOT 冲突依旧 + goodTools 注释口径继续撒谎。
- **C=每插件独立权限名**（`<pkg>.permission.MCP_SERVER`）：否决——宿主须预知所有插件权限名才能声明 uses，零配置热插拔发现（thirdconnect §1.2.4）破产。

**部署顺序硬约束**：goodhub 新版（带定义）**先装**，其余仓新版后装——中间窗口插件「装得上但 bind 不通」（实证 §4：权限记录未建 = fail-closed，非悬空放行；宿主装回即自愈），窗口期极短。设备现状修复路径 = 五仓改完 → 按序重装 → 双向真机复验（宿主 bind 插件通 + 插件间 bind 通 + 各仓 `adb install -r` 更新直通）。

## 3. 改动面清单（五仓）

| 仓 | 改动 | 性质 |
|---|---|---|
| goodshare（本仓） | manifest 摘 `<permission>` 定义 + 注释改口径；`docs/design/goodhub-local-plugin.md` 若有旧口径同步 | 本仓直接做 |
| goodhub | manifest 加 `<permission>` 定义（升格单源持有）+ thirdconnect §1.2.6 / trust §3 契约文本改写 + memory「同签名可共存」证伪修正 | 跨仓移交件 |
| shiguang | manifest 摘定义（注释「声明方=服务提供方（本 app）」改「定义权归宿主」） | 跨仓移交件 |
| goodTools | 已收敛 ✓，仅注释「归拾光」改「归宿主」+ memory 证伪修正 | 跨仓移交件 |
| goodhub-mcp-sdk | `McpContract.PERMISSION_MCP_SERVER` 注释补归属规则（代码级契约注册）；sample-dummy-plugin 清单核对（现状无定义声明，预计零改动） | 跨仓移交件 |

**三件注册（用户要求「注册到 goodhub」的落点）**：① thirdconnect.md §1.2.6 补「定义权归属」钉死条目（含多定义主反例 + 当日实证）；② local-plugin-access-trust.md §3 第 1 条改写 + CI 门禁口径同步；③ McpContract.kt 常量注释（新插件照注释抄即不会再炸）。

## 4. 实证结论（2026-12-28 模拟器 definer/client 最小实验实测钉死）

实验法：纯 SDK 工具链（aapt2/javac/d8/apksigner，无 Gradle）构建 definer（定义 signature 权限 + `android:permission=` 护门服务）+ client（`uses-permission` 引用 + bind 探针 Activity），同 debug keystore 签名装模拟器；采集 `GRANTED`（授权态）/`BIND_RETURN`+`RESULT`（bind 结果）双判据，卸载/重装定义主对拍（PERM_OWNER 定义主归属判据经 hidden API 限制读不到具体包名，双判据已足定结论）。

- [x] **定义主卸载 = fail-closed**：卸载 definer → client `GRANTED=false(-1)`（权限记录消失，dumpsys 查询空）+ `BIND_RETURN=false`（bind 直接拒绝，服务不进 onBind）——「卸载宿主 = 全家 bind 面断链」精确成立，非悬空放行。
- [x] **定义主回归自愈**：重装 definer → `GRANTED=true` / `RESULT=connected`——客户端授权自动恢复，无需重签/手动干预。守卫语义 =「宿主须已装，回归后自愈」，非常驻进程要求（装着即可）。
- [x] **中间窗口（宿主未先装）= 同机制 fail-closed**：权限记录不存在 → 插件护门悬空 = bind 拒绝；但**安装不依赖权限记录**（插件装得上、只是 bind 不通）——「宿主先装」是 bind 可用性硬约束，非安装硬约束。
- [x] **goodTools「同签名可共存」证伪 = 「定义主易主后 redeclare 必拒」**：实证——shiguang 成定义主后，goodshare 携带同款 `<permission>` 定义更新即 `INSTALL_FAILED_DUPLICATE_PERMISSION`（同签名族内亦拒，非混签名才拒）。

## 5. 验收口径

1. 五仓清单形态机检：`grep -rn '<permission' --include=AndroidManifest.xml <五仓>` 定义声明全生态仅 goodhub 一处命中。
2. 设备按序重装全直通（各仓 `adb install -r` 零 DUPLICATE_PERMISSION）。
3. bind 双向复验绿：goodhub bind goodshare 插件 ✓ + 插件间（如 shiguang bind goodshare）✓ + 真机冷启动无 FATAL。
4. 契约文本三件注册落盘（thirdconnect/trust/McpContract 注释）+ goodTools memory 证伪修正。
