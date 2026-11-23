#!/bin/bash
# ⛔ 已退役（2026-11-23 T5.6 切换点 A）：本脚本走 Flutter 发布链（flutter build/pubspec/--dart-define），
# Flutter 面物理退役（tag flutter-pre-retire）。原生发布：cd native && ./gradlew assembleRelease，
# 版本号取 build.gradle.kts（8071/1.3.3），清单 updates/goodshare-update.json 格式不变（详见 docs/guide/self-update.md）。
# release-r2 — 拾贝一键发布到 Cloudflare R2（应用内自更新源）
#
# 流程: 读 pubspec 版本 → flutter build apk --release（自更新整包，arm64 纯净，versionCode=pub build，注入 UPDATE_SOURCE_URL）
#       → 删旧包（前缀下所有 *.apk，避免 CDN 缓存串包）→ 算 sha256
#       → 生成 updates/goodshare-update.json（apkUrl 指向带版本号的文件名）→ 上传 apk+json 到 R2 公开域
#
# 前置:
#   1) Cloudflare 后台对该 bucket 开启「公开访问」并绑定自定义域（如 update.example.com），
#      确保 https://<域>/updates/... 可公开 GET（r2.dev 默认域有限速，不建议作生产更新源）
#   2) 在仓库根 .env（参考 .env.example）或环境变量中配置 R2_* 与域名
#
# 用法: bash scripts/release-r2.sh [-n|--dry-run] [--commit]
#   --commit   发布成功后把 updates/goodshare-update.json 提交进仓库（便于追溯）
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO_ROOT"

# 加载本地 .env：仓库根优先，回退 scripts/.env；均不存在则仅用环境变量
if [ -f .env ]; then
  source .env
elif [ -f scripts/.env ]; then
  source scripts/.env
fi

# ---- 可配置项（环境变量优先）----
R2_ACCOUNT_ID="${R2_ACCOUNT_ID:-}"
R2_ACCESS_KEY_ID="${R2_ACCESS_KEY_ID:-}"
R2_SECRET_ACCESS_KEY="${R2_SECRET_ACCESS_KEY:-}"
R2_BUCKET="${R2_BUCKET:-goodshare-updates}"
R2_PUBLIC_DOMAIN="${R2_PUBLIC_DOMAIN:-}"   # 自定义域，如 update.example.com（不含 https://）
REMOTE_PREFIX="${REMOTE_PREFIX:-updates}"   # R2 内对象前缀（对应 App 更新源子目录）
CHANGELOG="${CHANGELOG:-}"                  # 留空则取最近一条 git commit 信息

# 导出给 upload-r2.mjs 子进程读取
export R2_ACCOUNT_ID R2_ACCESS_KEY_ID R2_SECRET_ACCESS_KEY R2_BUCKET

DRY_RUN=0
DO_COMMIT=0
while [ $# -gt 0 ]; do
  case "$1" in
    -n|--dry-run) DRY_RUN=1 ;;
    --commit) DO_COMMIT=1 ;;
    -h|--help) sed -n '2,16p' "$0"; exit 0 ;;
    *) echo "未知参数: $1"; exit 2 ;;
  esac
  shift
done

export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export PATH="$HOME/flutter/bin:$ANDROID_HOME/platform-tools:$PATH"

# ---- 校验 ----
missing=()
[ -z "$R2_ACCOUNT_ID" ] && missing+=(R2_ACCOUNT_ID)
[ -z "$R2_ACCESS_KEY_ID" ] && missing+=(R2_ACCESS_KEY_ID)
[ -z "$R2_SECRET_ACCESS_KEY" ] && missing+=(R2_SECRET_ACCESS_KEY)
[ -z "$R2_PUBLIC_DOMAIN" ] && missing+=(R2_PUBLIC_DOMAIN)
if [ ${#missing[@]} -gt 0 ]; then
  echo "FAIL: 缺少 R2 配置: ${missing[*]}"
  echo "      在仓库根 .env 或环境变量中设置（参考 .env.example）"
  exit 1
fi
command -v node >/dev/null 2>&1 || { echo "FAIL: 需要 node（本机应已具备）"; exit 1; }
command -v flutter >/dev/null 2>&1 || command -v "$HOME/flutter/bin/flutter" >/dev/null 2>&1 || { echo "FAIL: flutter 不可用"; exit 1; }

# ---- 版本 ----
VERSION_LINE="$(grep -m1 '^version:' pubspec.yaml | sed -E 's/[[:space:]]*#.*$//')"
VERSION_NAME="$(echo "$VERSION_LINE" | sed -E 's/.*:\s*([0-9.]+)\+.*/\1/')"
VERSION_CODE="$(echo "$VERSION_LINE" | sed -E 's/.*\+([0-9]+).*/\1/')"
[ -z "$CHANGELOG" ] && CHANGELOG="$(git log -1 --pretty=%s 2>/dev/null || echo '')"
# 转义 json 字符串中的反斜杠与双引号
CHANGELOG_ESC="${CHANGELOG//\\/\\\\}"
CHANGELOG_ESC="${CHANGELOG_ESC//\"/\\\"}"

# ---- 应用身份（写入清单，客户端据此防串包：源指错到别的 app 时拒装/拒用配置）----
GRADLE_FILE="android/app/build.gradle.kts"
[ -f "$GRADLE_FILE" ] || GRADLE_FILE="android/app/build.gradle"
APP_ID="$(sed -nE 's/^[[:space:]]*applicationId[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' "$GRADLE_FILE" | head -n1)"
[ -n "$APP_ID" ] || APP_ID="$(sed -nE 's/^[[:space:]]*applicationId[[:space:]]+"([^"]+)".*/\1/p' "$GRADLE_FILE" | head -n1)"
if [ -z "$APP_ID" ]; then
  echo "FAIL: 无法从 $GRADLE_FILE 解析 applicationId（客户端串包防线依赖此字段，不可省略）"
  exit 1
fi

APK="build/app/outputs/flutter-apk/app-release.apk"
APK_NAME="goodshare-v${VERSION_NAME}.apk"          # 安装包带版本号，文件名唯一 → CDN 不串旧缓存
REMOTE_APK_KEY="${REMOTE_PREFIX}/${APK_NAME}"
ENDPOINT="https://${R2_ACCOUNT_ID}.r2.cloudflarestorage.com"
PUBLIC_BASE="https://${R2_PUBLIC_DOMAIN}"
APK_URL="${PUBLIC_BASE}/${REMOTE_APK_KEY}"
SRC_URL="${PUBLIC_BASE}/${REMOTE_PREFIX}"

echo "版本: v${VERSION_NAME} (build ${VERSION_CODE})"
echo "应用身份: ${APP_ID}（写入清单，客户端校验一致后才允许更新）"
echo "更新源 URL（填 App 更新页）: ${SRC_URL}"

if [ "$DRY_RUN" = 1 ]; then
  echo "[dry-run] 将执行:"
  echo "  flutter pub get"
  echo "  flutter analyze"
  echo "  flutter build apk --release --dart-define=UPDATE_SOURCE_URL=\"$SRC_URL\""
  echo "  sha256sum $APK"
  echo "  清理旧包: 读取 $REMOTE_PREFIX/goodshare-update.json → 删除其 apkUrl 指向的旧包；并删除遗留 $REMOTE_PREFIX/app-release.apk"
  echo "  生成 updates/goodshare-update.json (apkUrl=$APK_URL, applicationId=$APP_ID)"
  echo "  node scripts/upload-r2.mjs $APK $REMOTE_APK_KEY application/vnd.android.package-archive"
  echo "  node scripts/upload-r2.mjs updates/goodshare-update.json $REMOTE_PREFIX/goodshare-update.json application/json"
  exit 0
fi

# ---- 构建 ----
flutter pub get
flutter analyze
flutter build apk --release --dart-define=UPDATE_SOURCE_URL="$SRC_URL"

[ -f "$APK" ] || { echo "FAIL: 构建产物不存在: $APK"; exit 1; }
SHA="$(sha256sum "$APK" | cut -d' ' -f1)"

# ---- 生成清单 ----
mkdir -p updates
cat > updates/goodshare-update.json <<EOF
{
  "versionCode": ${VERSION_CODE},
  "versionName": "${VERSION_NAME}",
  "applicationId": "${APP_ID}",
  "apkUrl": "${APK_URL}",
  "sha256": "${SHA}",
  "changelog": "${CHANGELOG_ESC}"
}
EOF
echo "清单已生成: updates/goodshare-update.json"

# ---- 上传前清理旧安装包（避免 CDN 缓存串包 / 残留旧包）----
# 说明: 发布用 R2 令牌常只授予 Object Read/Write（无 s3:ListBucket），故不依赖列举，
#       改为「读取当前清单 → 取其 apkUrl → 删上一版包」+ 删遗留的固定名 app-release.apk。
echo "清理旧安装包..."
OLD_MANIFEST="$(node scripts/upload-r2.mjs --get "${REMOTE_PREFIX}/goodshare-update.json" 2>/dev/null || true)"
if [ -n "$OLD_MANIFEST" ]; then
  OLD_APK_URL="$(printf '%s' "$OLD_MANIFEST" | sed -nE 's/.*"apkUrl"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/p')"
  if [ -n "$OLD_APK_URL" ]; then
    OLD_KEY="${OLD_APK_URL#"$PUBLIC_BASE"/}"   # 去掉公开域前缀 → 对象 Key
    if [ "$OLD_KEY" != "$REMOTE_APK_KEY" ]; then
      echo "  删除上一版安装包: $OLD_KEY"
      node scripts/upload-r2.mjs --delete "$OLD_KEY"
    else
      echo "  （清单指向的 apk 已是本次版本，跳过）"
    fi
  fi
fi
# 遗留的固定名安装包（旧脚本产物，已被带版本号的新包取代，删除以防缓存串包）
LEGACY_KEY="${REMOTE_PREFIX}/app-release.apk"
echo "  删除遗留包: $LEGACY_KEY"
node scripts/upload-r2.mjs --delete "$LEGACY_KEY"

# ---- 上传（零依赖 Node 脚本，AWS SigV4 直传 R2）----
echo "上传 APK → s3://$R2_BUCKET/$REMOTE_APK_KEY"
node scripts/upload-r2.mjs "$APK" "$REMOTE_APK_KEY" "application/vnd.android.package-archive"
echo "上传清单 → s3://$R2_BUCKET/$REMOTE_PREFIX/goodshare-update.json"
node scripts/upload-r2.mjs updates/goodshare-update.json "$REMOTE_PREFIX/goodshare-update.json" "application/json"

echo "OK: 发布完成"
echo "  更新源 URL（App 更新页填写）: ${SRC_URL}"
echo "  APK 公开地址: ${APK_URL}"
if [ "$DO_COMMIT" = 1 ]; then
  git add updates/goodshare-update.json
  git commit -m "chore: release v${VERSION_NAME} (${VERSION_CODE})" && echo "已提交清单"
fi
