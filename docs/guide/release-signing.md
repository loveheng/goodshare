---
status: active
updated: 2026-12-31
---

# Release 构建与签名配置

> 同签名私有生态（goodhub / goodTools / shiguang / 拾贝）：release 包必须使用同一 keystore，goodhub 才能以 signature 级权限 bind 插件（同签名零弹窗）；否则 Binder bind 报 SecurityException。跨仓同签名协调口径见 `docs/design/goodhub-local-plugin.md`。

## 1. 配置来源

`native/app/build.gradle.kts` 的 `signingConfigs.release` 读取仓库根 `.env`（模板 `.env.example`；`.env` 已 gitignore，严禁提交）：

| 键 | 含义 |
|---|---|
| `RELEASE_STORE_FILE` | keystore（.jks）路径；相对路径相对 `native/app` 模块目录解析，建议绝对路径 |
| `RELEASE_STORE_PASSWORD` | keystore 口令 |
| `RELEASE_KEY_ALIAS` | 签名别名 |
| `RELEASE_KEY_PASSWORD` | alias 口令 |

四个键须同时配齐；缺配时 release signingConfig 不完整（同签名门禁不成立）。

## 2. 生成 keystore（首次/新机）

使用 JDK 自带 `keytool`：

```sh
keytool -genkeypair -v -keystore goodtools-release.jks -alias <alias> -keyalg RSA -keysize 4096 -validity 10000
```

keystore 放仓库外受控目录，不入 git；团队共享同一份 jks（同签名生态前提）。

## 3. 写入 .env

```dotenv
RELEASE_STORE_FILE=/abs/path/to/goodtools-release.jks
RELEASE_STORE_PASSWORD=<storePassword>
RELEASE_KEY_ALIAS=<alias>
RELEASE_KEY_PASSWORD=<keyPassword>
```

## 4. 构建与指纹核对

```sh
cd native && ./gradlew assembleRelease
keytool -list -v -keystore <jks> -alias <alias> | grep SHA256
apksigner verify --print-certs native/app/build/outputs/apk/release/app-release.apk
```

同签名要求：goodshare release 与 goodhub release 的证书 SHA-256 一致（D.1 门禁口径）；安装/联调前核对。

## 5. 注意事项

- `.env` 与 `.jks` 均不入库（`.gitignore`）；凭据勿写入 `context/` 或文档。
- 发布包 `versionCode/versionName` 改 `native/app/build.gradle.kts`；上传更新源见 `docs/guide/self-update.md`。
