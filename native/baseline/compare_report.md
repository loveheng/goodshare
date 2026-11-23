# E4 像素对拍终判报告（T4.3b3 + T4.17，2026-11-23）

## 介质通道（T4.3b3 验收 ✓）

- **端点**：native debug 桥（app-debug-bridge 0.5.2 mavenLocal）`/debug/screenshot`——`DebugBridgeWiring`（src/debug 变体专用，release 空实现）+ `NativeContentFrame`。
- **介质**：PixelCopy(app window) = app 自身 surface（不含系统栏 UI 叠层，与 adb screencap 系统合成不同介质）→ 裁顶部 `status_bar_height`（PLQ110 实然 141px=挖孔机被 cutout 抬高；**statusBars() inset/legacy/frame 资源四口径全 141 实证**）。
- **基线对位**：基线帧（11-21 Flutter RepaintBoundary）窗口顶=84px 历史态（24dp）——现态不可复现（SBHeightOverlay static RRO，/product/overlay/SBHeightOverlay.apk，厂商预置不可禁）→ **底对齐交集对拍**：offset=H_base−H_native（57px）自适应，顶部 57px=纯背景延伸区弃拍零信息损失。
- **坑实录**：View.draw 软件位图对 Compose 管线 hardware bitmap 报 IllegalArgumentException（改 PixelCopy）；status_bar_height_frame 资源不存在；add_sheet 组 ModalBottomSheet=独立窗口 PixelCopy 不可达（改 screencap 特例介质）。
- **脚本**：`native/scripts/pixel_compare.py`（底对齐交集+边缘掩膜+文字带剔除三判据，评估 §9 判据落地）。

## 六组对拍终判（v7 物理口径 [141,2716) 交集，th=30）

| 组 | graphic diff | 判定 | 残差构成 |
|---|---|---|---|
| home_S1 | **0.315%** | **PASS** | —（底栏/拉手让位+空态 offset 全对齐）|
| settings_S1 | **0.000%** | **PASS** | 差异全在文字渲染带（15.58% raw 全豁免）|
| add_sheet_S1 | **0.498%** | **PASS** | —（screencap 特例介质+形态修正+insets 清零）|
| workspace_S1 | 1.770% | 注记挂账 | FAB/大标题细节+弥散（多轮恒定=噪声底）|
| search_S1 | 1.377% | 注记挂账 | 框位微差+内容细节（恒定） |
| mcp_S1 | 1.470% | 注记挂账 | 正文长文换行差异累积（文字区豁免域溢出）+分隔线连带 |

**迭代史**：20dp 错口径体系（帧内对齐假象）→ 线上包三锚铁证基线帧顶=0 → 物理口径重建（交集 [141,2716)）→ 大标题结构改造（settings/workspace）→ 底栏/拉手让位（T4.3「insets 零」反转）→ v7 终判三 PASS。

## 本轮修正清单（对拍逮偏差→修对齐）

1. **顶栏块顶**：~~TopAppBar +20dp~~（错口径产物）→ 物理口径重建：InboxPage offset(-4dp)/SearchPage offset(-5.7dp)/McpPage offset(-4dp)+正文 -47.4dp——home ＋块修后物理 162~315 与基线全中实证。
2. **home 空态**：Box+Center → 流式（节奏 16/12/3+offset -4dp 终值）；**settings/workspace 大标题直排改造**（删 TopAppBar→titleLarge Text+SectionHeader topDp 参数化，settings 0.000% PASS 实证）。
3. **AddMenuSheet**：去拖动手柄（dragHandle=null）+ 项高 52→56dp + contentWindowInsets 清零（lambda 形态）。
4. **McpPage 正文**：offset -11dp（修后正文首行/标题顶 0px 重合实证）。
5. **SettingsPage 内容**：offset -7dp（修后 graphic 0.000%）。
6. **回滚件**（compare 数值裁决）：SearchPage 33dp→20dp（1.329 vs 3.804）、WorkspaceCards 240gap→Center（1.325 vs 1.744）、WorkspacePage FAB offset（1.701 恒定）。

## 偏差发现（对账产出，勿失）

- e4-workspace §3「FAB bottom=96」与基线实然 **15.71dp** 不符（清单抽取失真）；「空态 240 空隙」vs 基线 Center 实然——两处清单偏差挂 (候) 注记修正。
- 「T4.4 EmptyView 居中修」方向存疑：home 空态基线=顶栏下流式非居中（本轮已按基线改流式）。
- add_sheet 初采误帧=mcp 页：MCP 页无底栏，返回链 mcp→search→home 需两次返回键（采集序列坑）。

## 底栏/拉手让位反转（T4.3「insets 零」裁决反转）

- 基线帧底=2716（Flutter window 底=nav bar 区上沿）→ 基线底栏/拉手**让位 84px**。
- native T4.3 落装「NavigationBar windowInsets 清零+速记条无让位」=帧内错口径产物 → 修：NavigationBar 恢复 M3 默认底部让位+QuickNoteBar **不加** navigationBarsPadding（Scaffold content 已让位，再加=双让位拉手多抬 84px 实证）。
- tab 坐标随让位上移：采集驱动坐标 2716→2632（uiautomator bounds 实证）。

## 复现

```bash
# 采帧（冷启后）：toolbox run debug-bridge --device <serial> --package com.zzh.goodshare.native screenshot <out>
# 对拍：python3 native/scripts/pixel_compare.py --baseline-dir native/baseline --native-dir <frames_dir>
```
