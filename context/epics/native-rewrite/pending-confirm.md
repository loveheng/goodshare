# pending-confirm · native-rewrite 决策点台账

> 锚点 = todos.md 条目号；一次产出 ≥2 个待裁决点须同轮登记+抛问；未决期间大动作冻结、回复列「未确认 N 项」；清零后条目移入底部归档段。

## 待裁决

（空——台账已清零）

## 归档

- [T3.11] SERVER_ID 对撞长效处置 → **已裁决 A 停用轮换**（2026-11-21 用户拍板）：零代码改动、SERVER_ID 冻结不动；探针/联调窗口 `pm disable-user com.zzh.goodshare` 切包、用毕 `pm enable` 恢复；经网关双包同时挂载需求若随双包并存期延长出现，再立项 SERVER_ID 拆分（B 否决，留档防重蹈）。背景与语义 = T3.10 devlog 实测注记 + same_sign_coord.md §8.4。
