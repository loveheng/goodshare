# native-rewrite E0：R8 keep 预审计登记的三缺口——依赖接入（E1/E2/E3）时启用对应规则，
# 勿删。实际规则在依赖落地轮逐条实证（shiguang R8 lesson：AAR 无 consumer rules，
# keep 须 app 侧显式配死；Flutter 时代 release 从未真正缩减，无历史规则可继承）。
#
# ① sherpa_onnx JNI（E2 ASR/VAD）：JNI 按类名反射注册，SDK keep 面待依赖落地时取证
# ② rich_text uniffi JNI bindings（E1/E4 富文本）：uniffi 生成 Kotlin 绑定禁混淆
#    （jniLibs/librich_text_uniffi.so 已在 Flutter 侧 android/ 预置，bd62c47）
# ③ goodhub SDK @McpTool 反射派发器（E3）：注解类 + 工具实现类 keep，
#    契约面 = 契约冻结清单 C1/C2（工具清单与 TC1~TC14 逐位不变）
#
# 现状：骨架零第三方依赖，本文件仅注释登记，R8 在无依赖面可全量收缩。
