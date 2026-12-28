---
dev-loop: devlog
format: v1
epic: native-rewrite
total-merged: 10
last-merge: 2026-11-23
---

## 进度（追加 1）

- [2026-11-23] 桌面启动图标漏迁修复：Flutter 归档 tag `flutter-pre-retire` 五套 `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`（48/72/96/144/192）恢复进 `native/app/src/main/res/`，`AndroidManifest.xml` `<application>` 补回 `android:icon="@mipmap/ic_launcher"`（Flutter 侧原有配置，E0~E5 迁移遗漏致桌面图标为空回退系统默认）。补 JVM `LauncherIconConfigTest` 2 例锁 manifest 声明 + 五套 PNG 头/尺寸防再漏；`:app:testDebugUnitTest` 48/48 绿 + `:app:assembleDebug/:app:assembleRelease` 绿；aapt badging 双包 application-icon 六档齐全（release R8 资源改名后仍有效）。未做真机装机验收（adb 只保留最终验收位）。
- [2026-11-25] T4.10 模板库预览页落装：新建 `TemplatePreviewPage.kt`（按工作区分组大写签名式组头 + 模板卡[名称/AI 托管徽标/描述]点击展开 RichTextView 只读渲染 body_md；孤儿模板兜底「其他」组；RepoReloadEffect 三通道重读；空/加载态），`Routes.TEMPLATE_PREVIEW` + NavHost 节点 + 设置页「模板库」入口替换 T4.10 域锚 Toast。`:app:compileDebugKotlin` 绿。真机 PLQ 走查全过：设置→模板库入口→空态→经 MCP 造数（create_workspace/create_template）→分组「会议整理」渲染→卡片展开 body_md 富文本全渲染→清场（delete_template/delete_workspace）→空态恢复→MCP 服务关闭复原。注：调试桥 navigate 不认 templatePreview 页名（走真实 UI 驱动）；`:core` PdfToMdGoldenTest 2 例失败与本件无关（未触碰 :core，疑环境/存量，待单独排查）。
- [2026-11-25] [变更]: 速记编写面板键盘口径改 OneNote 式（用户拍板）——`QuickNoteBar` 根容器删 `.imePadding()`（面板恒高不被键盘压缩，maxH 稳定后 travel/panelHeight 不随 IME 缩水），`NoteComposerEditor` 新增 `imePinned` 参数（默认 false 保持详情页宿主侧 imePadding 口径不变；true 时工具行/格式浮层/作曲层视口自挂 imePadding=贴键盘上沿+滚动接住），`QuickNotePanels` 速记侧传 `imePinned=true`。复现实证：改前键盘展开面板被压 ~1061px（工具条 2282→1221），根因=adjustResize+imePadding+面板高度随实测高度伸缩三件套。
- [2026-11-25] [验证]: `:app:assembleDebug` 绿 + 真机装机回归——键盘展开后文本区 bounds 恒 [140,337][1216,505] 不动（面板不缩），截屏实证工具行贴键盘上沿（OneNote 口径），键盘收起回落贴底；抽走截图临时件无残留。
- [2026-12-26] [变更]: ML Kit 族 R8 keep 缺口修复——release 包启动即崩（NullPointerException）。根因：MlKitInitProvider（ContentProvider）经 ComponentDiscovery 反射构造各 Registrar 类（BundledLabelRegistrar/VkpRegistrar/BarcodeRegistrar/TextRegistrar 等）无参构造被 R8 裁/改名（NoSuchMethodException），各 getClient() 内部 LazyInstanceMap.get() → Objects.requireNonNull 即 NPE；首页 HomeInbox 组合 → rememberDocScanFlow → GmsDocumentScanning.getClient() 触发。proguard-rules.pro 六面 keep（sherpa/uniffi/goodhub/@McpTool/JNA/jlatexmath）恰漏 ML Kit。补 ⑦ ML Kit 族全 keep：com.google.mlkit.*/com.google.android.gms.internal.mlkit_vision_*/mlkit_common/MlKitInitProvider/LazyInstanceMap 等（AAR 自带 consumer rules 仅覆盖 proto 字段/native 方法局部面，Registrar 反射面与 LazyInstanceMap 内部链未覆盖）。:app:assembleRelease 绿 + 模拟器装机验证：release 包冷启 1.5s 存活（pid 3926），FATAL 计数 0，Registrar 实例化失败残留 0，AppGraph 装配完成。debug 包不混淆一直正常（对照基线）。
