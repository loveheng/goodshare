# 四仓移交件：MCP_SERVER 权限定义权归属治理

> 源：mcp-permission-ownership epic（goodshare 本仓）。用户拍板 2026-12-28「采纳/开工」。
> **goodshare 本仓侧已落地**（manifest 摘定义降纯引用 + eval 文档 B2 口径修正 + 底子文档实证结论，`:app:processDebugMainManifest` 绿）。下列四外部仓按 dev-loop「跨库只读评估-移交」纪律默认出移交件，由用户执行或显式授权逐仓代写。
> **SSOT** = goodshare 仓 `docs/design/mcp-permission-ownership.md`（裁决/实证/验收全 therein）；契约三件注册 = goodhub `thirdconnect.md` §1.2.6 + `local-plugin-access-trust.md` §3 + SDK `McpContract.kt` 常量注释。

## 0. 部署顺序硬约束（先读）

**goodhub 新版（带 `<permission>` 定义）先装**，其余仓新版后装。中间窗口插件「装得上但 bind 不通」——实证（SSOT §4）：权限记录未建 = fail-closed（bind 直接拒绝，非悬空放行），宿主装回即自愈，无需重签/手动干预。

设备现状修复路径（当前 shiguang 占定义主、goodshare 更新被拒 `INSTALL_FAILED_DUPLICATE_PERMISSION`）= 五仓改完 → 按序重装（goodhub 先）→ 双向真机复验（§5）。

## 1. goodhub（宿主——升格定义单源持有）

### 1.1 manifest 新增 `<permission>` 定义声明

文件 `android/app/src/main/AndroidManifest.xml`，定位现有 `<uses-permission ...MCP_SERVER/>`（第 22 行）之前的注释区（第 20-21 行）。

现状（20-22 行）：
```xml
    <!-- TC 本地插件鉴权（thirdconnect §1.2.6）：goodshare 侧 Service 已挂 signature
         权限，宿主须声明同名权限才可 bind；两包须同签名同批出包，否则 SecurityException -->
    <uses-permission android:name="com.zzh.goodhub.permission.MCP_SERVER" />
```

目标（替换 20-22 行：注释改口径 + 前置定义声明）：
```xml
    <!-- TC 本地插件鉴权（thirdconnect §1.2.6）：定义权归属（2026-12-28 治理拍板，
         SSOT=goodshare docs/design/mcp-permission-ownership.md）——MCP_SERVER 的 <permission>
         定义唯一归本宿主单源持有；插件仓（goodshare/shiguang/goodTools/SDK sample）一律纯
         <uses-permission> 引用、服务护门 android:permission= 语义不变。同名 signature 权限
         多定义主必撞 INSTALL_FAILED_DUPLICATE_PERMISSION（2026-12-28 两次实证）。两 app 同签名
         （同机 debug keystore / 同 release keystore 族）即获 signature 授权。 -->
    <permission
        android:name="com.zzh.goodhub.permission.MCP_SERVER"
        android:protectionLevel="signature" />
    <uses-permission android:name="com.zzh.goodhub.permission.MCP_SERVER" />
```

验证：`grep -c '<permission$' android/app/src/main/AndroidManifest.xml` = 1 + `cd android && ./gradlew :app:processDebugMainManifest` 绿。

### 1.2 契约注册① thirdconnect.md §1.2.6 补「定义权归属」钉死条目

文件 `docs/design/thirdconnect.md` §1.2.6（约 117-119 行，「Binder 侧经 Binder.getCallingUid() 验真…」段）。在该段首句后追加：

> **定义权归属（钉死，2026-12-28 治理拍板）**：`com.zzh.goodhub.permission.MCP_SERVER` 的 `<permission>` 定义声明唯一归本宿主（goodhub）单源持有；所有插件仓（goodshare/shiguang/goodTools/SDK sample）一律纯 `<uses-permission>` 引用、服务护门 `android:permission=` 语义不变（护门只要求权限有定义，不要求护门方是定义主）。反例：同名 signature 权限多定义主装机/更新必撞 `INSTALL_FAILED_DUPLICATE_PERMISSION`（2026-12-28 两次实证——shiguang 成定义主后 goodshare 更新被拒、goodTools 被迫降引用方）。实证细节见 goodshare 仓 `docs/design/mcp-permission-ownership.md` §4。

验证：`grep -c '定义权归属' docs/design/thirdconnect.md` ≥ 1。

### 1.3 契约注册② local-plugin-access-trust.md §3 第 1 条改写

文件 `docs/design/local-plugin-access-trust.md` §3（约 72 行）。

现状（旧口径，对多插件生态结构性不成立）：
> 1. **声明权限（插件侧）**：插件自声明 `<permission android:name="com.zzh.goodhub.permission.MCP_SERVER" android:protectionLevel="signature" />` 并在 Service 上 `android:permission=...`（宿主**只请求不自声明**，#9 §3）。

目标（新口径）：
> 1. **声明权限（插件侧）**：插件**不声明 `<permission>` 定义**（定义权唯一归宿主 goodhub 单源，2026-12-28 治理拍板），仅声明 `<uses-permission android:name="com.zzh.goodhub.permission.MCP_SERVER" />` 引用，并在 Service 上 `android:permission=...`（护门语义不变——护门只要求权限有定义，不要求护门方是定义主）。反例：同名 signature 权限多定义主必撞 `INSTALL_FAILED_DUPLICATE_PERMISSION`（2026-12-28 两次实证）。

⚠ **CI 门禁联动**：§3 尾注 `test/mcp/local_plugin_manifest_gate_test.dart` 现锁「宿主 `<uses-permission>`+`<queries>`、**不自声明** `<permission>`」——治理后宿主升格定义主，该断言须翻转（宿主=定义+引用双声明；插件=纯引用禁定义）。此 gate 的仓归属与 Flutter 退役后存续状态需 goodhub 侧核实，若已退役则在 trust 文档注明「门禁迁至 native 侧」。

验证：`grep -c '不声明 <permission> 定义\|定义权唯一归宿主' docs/design/local-plugin-access-trust.md` ≥ 1。

## 2. shiguang（插件侧——摘定义降纯引用）

### 2.1 manifest 摘 `<permission>` 定义改纯 `<uses-permission>`

文件 `android/app/src/main/AndroidManifest.xml`（15-20 行）。

现状：
```xml
    <!-- goodhub 本地插件签名权限（契约 §1.2.6，B2）：声明方=服务提供方（本 app），
         goodhub 侧只 <uses-permission>；两 app 须同签名（同机 debug keystore），
         否则 bind 直接 SecurityException（无降级）。 -->
    <permission
        android:name="com.zzh.goodhub.permission.MCP_SERVER"
        android:protectionLevel="signature" />
```

目标：
```xml
    <!-- goodhub 本地插件签名权限（契约 §1.2.6，B2）：定义权归属（2026-12-28 治理拍板，
         SSOT=goodshare docs/design/mcp-permission-ownership.md）——MCP_SERVER 的 <permission>
         定义唯一归 goodhub 宿主单源持有；本 app 是插件方：只引用不定义（同名 signature 权限
         多定义主必撞 INSTALL_FAILED_DUPLICATE_PERMISSION，2026-12-28 两次实证）。服务护门
         android:permission= 语义不变。两 app 同签名（同机 debug keystore / 同 release keystore 族）
         即获 signature 授权。 -->
    <uses-permission android:name="com.zzh.goodhub.permission.MCP_SERVER" />
```

Service 护门 `.ShiguangMcpBinderService` 已挂 `android:permission=`（约 72 行），语义不变零改动，仅确认。

验证：`grep -c '<permission$' android/app/src/main/AndroidManifest.xml` = 0（无定义）+ `grep -c 'uses-permission.*MCP_SERVER' ...` = 1 + `cd android && ./gradlew :app:processDebugMainManifest` 绿（Flutter 工程清单处理）。

## 3. goodTools（已收敛——仅注释口径 + memory 证伪修正）

### 3.1 manifest 注释口径改（形态已纯引用 ✓）

文件 `app/src/main/AndroidManifest.xml`（28-34 行）。`uses-permission` 行（34）本身正确零改动；仅注释中「定义归服务提供方拾光（app.shiguang.shiguang）单源持有」改「定义归 **goodhub 宿主**单源持有」，并补 SSOT 指针（`goodshare docs/design/mcp-permission-ownership.md`）。其余「同 signature 权限只允许一个包定义、多声明方撞 DUPLICATE_PERMISSION」论述正确保留。

验证：`grep -c '拾光（app.shiguang.shiguang）单源' app/src/main/AndroidManifest.xml` = 0（旧口径清除）。

### 3.2 memory 证伪修正（原子码记忆，建议由 goodTools 侧会话/用户更新）

文件 `.atomcode/memory.md` 第 5 行（条目 m-080ea456…）。

现状（已被实证证伪）：
> 硬约束=自定义 signature 权限（com.zzh.goodhub.permission.MCP_SERVER）只允许同签名包族共存，混装不同签名即 INSTALL_FAILED_DUPLICATE_PERMISSION 拒装——新增插件必须用同一 keystore 签名

证伪（2026-12-28 实证，SSOT §4）：「同签名可共存、混签名才拒」错误——**同签名族内定义主易主后 redeclare `<permission>` 定义亦必拒**（goodshare 携同款定义更新，因 shiguang 占定义主被拒）。正确约束=**定义权唯一归宿主（goodhub）单源、插件侧纯 uses-permission 引用**；同签名仅是 signature 授权前提，不豁免定义主唯一性规则。

处置：该硬约束段改写为新口径。`.atomcode/memory.md` 是 AtomCode agent 自维护记忆空间，跨仓不直改——建议 goodTools 仓侧下次会话或用户更新（或显式授权本会话代写）。

## 4. goodhub-mcp-sdk（代码级契约注册 + sample 模板核对）

### 4.1 McpContract.kt 常量注释补归属规则（代码级契约注册）

文件 `contract/src/main/java/com/zzh/goodhub/mcp/McpContract.kt`（约 43-44 行，`PERMISSION_MCP_SERVER` 常量）。

现状：
```kotlin
    /** 同签名生态的 signature 级权限名（宿主 `uses-permission`，插件可作 `android:permission`）。 */
    const val PERMISSION_MCP_SERVER = "com.zzh.goodhub.permission.MCP_SERVER"
```

目标（补归属规则——新插件照注释抄即不会再炸）：
```kotlin
    /** 同签名生态的 signature 级权限名。
     *  定义权归属（2026-12-28 治理拍板，SSOT=goodshare docs/design/mcp-permission-ownership.md）：
     *  <permission> 定义声明唯一归 goodhub 宿主单源持有；插件侧（含本 SDK 接入方）一律纯
     *  <uses-permission> 引用 + 服务 android:permission= 护门——同名 signature 权限多定义主必撞
     *  INSTALL_FAILED_DUPLICATE_PERMISSION（2026-12-28 两次实证），插件侧禁声明 <permission> 定义。 */
    const val PERMISSION_MCP_SERVER = "com.zzh.goodhub.permission.MCP_SERVER"
```

验证：`grep -c '定义权归属' ...McpContract.kt` ≥ 1 + SDK 仓对应编译任务绿（注释改动零逻辑，编译即过）。

### 4.2 sample-dummy-plugin manifest 模板核对（定位二选一，SDK 侧定夺）

文件 `sample-dummy-plugin/src/main/AndroidManifest.xml`。现状**无任何权限声明**（无定义、无 uses），且 `.DummyPluginService` 无 `android:permission=` 护门。

- **若定位=私有插件模板**（同签名生态）：按新口径补 `<uses-permission ...MCP_SERVER/>` 引用 + service `android:permission=` 护门（禁 `<permission>` 定义）。
- **若定位=第三方插件模板**（trust §4）：第三方**不挂** signature 权限（任何 App 均可声明该 service，安全全靠宿主信任闸门白名单，TC4）——现状无护门正确，但应补注释说明定位，避免被误当私有插件模板抄。

验证：按选定定位机检清单形态 + SDK 编译绿。

## 5. 验收口径（五仓机检 + 设备按序重装 + bind 双向复验）

1. **五仓清单形态机检**：`grep -rn '<permission$' --include=AndroidManifest.xml` 五仓（goodhub/goodshare/shiguang/goodTools/SDK sample）——`<permission>` 定义声明全生态仅 goodhub 一处命中。
2. **设备按序重装全直通**：goodhub 先装，再 goodshare/shiguang/goodTools，各仓 `adb install -r` 零 `INSTALL_FAILED_DUPLICATE_PERMISSION`。
3. **bind 双向复验绿**：goodhub bind goodshare 插件 ✓ + 插件间（shiguang bind goodshare）✓ + 真机冷启动无 FATAL。
4. **契约三件注册落盘**：thirdconnect §1.2.6 / trust §3 / McpContract.kt 注释均含「定义权归属」口径。
5. **memory 证伪修正**：goodTools memory 硬约束段改新口径。

## 6. 执行顺序建议

1. **goodhub**（manifest 加定义 + 契约两点注册）→ 构建装机（**先装，立定义主**）
2. **goodshare**（本仓已落地）→ 构建装机
3. **shiguang**（manifest 摘定义）→ 构建装机
4. **goodTools**（注释口径 + memory）→ 构建装机
5. **SDK**（McpContract 注释 + sample 定位核对）→ 发新版（plugin-core 被各仓依赖时）
6. 五仓机检 + bind 双向复验（§5）

注：SDK McpContract 是常量注释改动（零逻辑），无需急发；sample-dummy 定位核对可缓。真机 bind 链路依赖前 5 步。

---

> **授权选项**：按 dev-loop「跨库只读评估-移交」纪律，上述四外部仓默认本会话只读评估 + 本移交件，写入由用户执行。若需本会话逐仓代写落地，请显式授权对应仓（可逐仓或批量），授权后按 §1-§4 精确到行执行并逐仓验证。
