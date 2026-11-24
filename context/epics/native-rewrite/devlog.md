---
dev-loop: devlog
format: v1
epic: native-rewrite
total-merged: 10
last-merge: 2026-11-23
---

## 进度（追加 1）

- [2026-11-23] 桌面启动图标漏迁修复：Flutter 归档 tag `flutter-pre-retire` 五套 `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`（48/72/96/144/192）恢复进 `native/app/src/main/res/`，`AndroidManifest.xml` `<application>` 补回 `android:icon="@mipmap/ic_launcher"`（Flutter 侧原有配置，E0~E5 迁移遗漏致桌面图标为空回退系统默认）。补 JVM `LauncherIconConfigTest` 2 例锁 manifest 声明 + 五套 PNG 头/尺寸防再漏；`:app:testDebugUnitTest` 48/48 绿 + `:app:assembleDebug/:app:assembleRelease` 绿；aapt badging 双包 application-icon 六档齐全（release R8 资源改名后仍有效）。未做真机装机验收（adb 只保留最终验收位）。
