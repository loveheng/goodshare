# native-rewrite E0 预审计三缺口——2026-12-26 依赖落地轮逐条实证后启用（原注释登记保留）。
# 实证证据（release mapping.txt / usage.txt，2026-12-26 快照）：
#   - sherpa：usage.txt 123 类裁剪记录；AAR 自带 proguard.txt 为空文件（keep 须 app 侧配死）
#   - uniffi：usage.txt 78 类（FfiConverter/RustBuffer 内部类被裁）；RichTextNative 双通道
#     （JNA getFunction 直连 + uniffi 绑定 rtMarkdownToPlain/rtTitleToPlain，:146/:149）
#   - goodhub：usage.txt 44 类，IMcpCallback$Stub/IMcpChannel$Stub 被 R8$$REMOVED$$CLASS
#   - 本仓 @McpTool 面：McpTool 注解→jk2、InstantTools→f22 改名（ToolRegistry 按
#     getAnnotation 反射扫描，:37-38——改名即扫不到，tools/list 空转）
# 教训前置：shiguang R8 lesson（AAR 无 consumer rules，keep 须 app 侧显式配死）；
# goodhub JNI FindMethod mid==null → SIGABRT 前车之鉴（ai-app-split.md §6）。
# 「T5.6 双包 R8 绿」仅证明编译/启动不崩——运行时反射面全部存疑，本文件即补此缺口。

# ① sherpa-onnx JNI（E2 ASR/VAD）：AAR 无有效 consumer rules，包级 keep。
#    javap 精确扫描 1.13.8 AAR：20 个类含 native 方法（OfflineRecognizer/Vad/
#    WaveReader$Companion 等）；包级规则一并覆盖 JNI 符号按类名注册的 FindClass 面。
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclassmembers class com.k2fsa.sherpa.onnx.** { native <methods>; }

# ② rich_text uniffi JNI bindings（E1/E4 富文本）：uniffi 生成 Kotlin 绑定禁混淆。
#    双通道消费实证：JNA getFunction("rt_parse_to_json") 按符号名查找（:62）
#    + uniffi.rich_text_uniffi.rtMarkdownToPlain/rtTitleToPlain（:146/:149）——
#    两条通道都要求绑定类与方法名原样保留。
-keep class uniffi.rich_text_uniffi.** { *; }

# ③ goodhub SDK AIDL 契约面（E3）：Stub/Proxy 为 Binder 跨进程骨架，R8 曾直接移除
#    （IMcpCallback$Stub/IMcpChannel$Stub → R8$$REMOVED$$CLASS 实锤）。
#    contract AAR 全类 keep（IMcpChannel/IMcpCallback/McpContract 三面冻结契约）。
-keep class com.zzh.goodhub.mcp.** { *; }

# ④ 本仓 @McpTool 反射派发面（ToolRegistry 自研扫描，非 SDK 派发器）：
#    工具类 + McpTool 注解须保留原名（getAnnotation 按注解类匹配，注解改名即失配）。
#    新增工具类须同轮登记此行（ToolRegistry fail-fast 已守卫 Schema 登记，此行为运行时守卫）。
-keep @com.zzh.goodshare.core.mcp.McpTool class * {
    @com.zzh.goodshare.core.mcp.McpTool <methods>;
}
-keep class com.zzh.goodshare.core.mcp.McpTool { *; }
-keep class com.zzh.goodshare.core.mcp.ReadTools { *; }
-keep class com.zzh.goodshare.core.mcp.WriteTools { *; }
-keep class com.zzh.goodshare.core.mcp.QueueTools { *; }
-keep class com.zzh.goodshare.core.mcp.BlockTools { *; }
-keep class com.zzh.goodshare.core.mcp.WorkspaceTools { *; }
-keep class com.zzh.goodshare.core.mcp.SeamTools { *; }
-keep class com.zzh.goodshare.core.mcp.InstantTools { *; }

# ⑤ JNA 核心（rich_text/JNA 直连通道）：**必须包级 keep**（六类白名单不够——2026-12-27
#    模拟器实证：Native.fromNative(Class,Object) 的返回类型 NativeMapped 不在白名单被
#    R8 改名 lu2，而该方法唯一调用方是 JNI initIDs 的 GetStaticMethodID **完整签名串**
#    反查（...Lcom/sun/jna/NativeMapped;）——描述符对不上即 UnsatisfiedLinkError，
#    rich_text JNA 首次使用（rtTitleToPlain 渲染条目标题）即崩。包级 keep 一次性覆盖
#    JNA 全部 JNI/反射面（CallbackReference 反射/Structure 字段反射/NativeMapped 系）。
#    NativeLibrary.getInstance 与 getFunction 按符号名工作，类与方法名解析同需保留。
#    dontwarn：Native$AWT 等引用桌面 java.awt.*（Android 不存在）——R8 解析到该死分支
#    报缺类（missing_rules.txt 生成面），AWT 组件 Android 运行时永不可达，按官方生成
#    规则 suppress。
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window
-keep class com.sun.jna.** { *; }

# ⑥ jlatexmath（T4.8 数学公式渲染）：manifest 声明的 ContentProvider 由系统按名实例化
#    （ru.noties.jlatexmath.JLatexMathInitProvider——AAR 无 consumer rules，R8 曾裁 182 类）。
-keep class ru.noties.jlatexmath.** { *; }
-keep class org.scilab.forge.jlatexmath.** { *; }

# ⑦ ML Kit 族（T2.7 OCR/分类/条码/翻译 + T4.13 文档扫描 GMS）：
#    MlKitInitProvider（ContentProvider，系统按名实例化）经 ComponentDiscovery 反射
#    构造各 Registrar 类（BundledLabelRegistrar / VkpRegistrar / BarcodeRegistrar /
#    TextRegistrar / CommonComponentRegistrar / NaturalLanguageTranslateRegistrar）——
#    无参构造被 R8 裁/改名即 NoSuchMethodException；各 getClient() 内部走
#    LazyInstanceMap.get() → Objects.requireNonNull，Registrar 缺失即 NPE 崩溃
#    （release 实证 2026-12-26 模拟器：首页 HomeInbox 组合 → rememberDocScanFlow →
#    GmsDocumentScanning.getClient() 抛 NPE，debug 不混淆正常）。
#    AAR 自带 consumer rules 仅覆盖 proto 字段/native 方法局部面，Registrar 反射面
#    与 LazyInstanceMap 内部链未覆盖，须 app 侧显式 keep。
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode_bundled.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_document_scanner.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_internal_vkp.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_recognition_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_recognition_bundled.** { *; }
# 文档扫描 GMS API 公共面（getClient/getStartScanIntent 等对外接口类保名）
-keep class com.google.mlkit.vision.documentscanner.** { *; }
# MlKitInitProvider 自身（manifest 声明的 ContentProvider，系统按名实例化）
-keep class com.google.mlkit.common.internal.MlKitInitProvider { *; }