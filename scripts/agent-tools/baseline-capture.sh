#!/bin/bash
# baseline-capture — native-rewrite 基线采集器（T0.6/T0.7）：对在装 Flutter 包经调试桥采像素基线帧。
#
# toolbox-script
# format: v1
# name: baseline-capture
# summary: 基线采集原语——ensure（冷启动+桥发现）、shot（marker 核验+截图+manifest 记账）；编排（tap 序列）在驱动侧
# trigger: manual
# platform: unix
# cat: test
# alias: blcap
# self-test: --self-test

set -u

ROOT="$(git rev-parse --show-toplevel 2>/dev/null || pwd)"
BRIDGE="$ROOT/scripts/agent-tools/debug-bridge.sh"
OUT_DIR="$ROOT/native/baseline"
FRAMES="$OUT_DIR/frames"
MANIFEST="$OUT_DIR/manifest.jsonl"
DEVICE=""
SELF_TEST=0

usage() {
  cat <<'EOF'
baseline-capture — 基线采集原语（编排在上层驱动，本工具只做机械原语）

用法: baseline-capture.sh --device <SERIAL> <command> [args]
  ensure [timeout_s]     冷启动宿主 App + 轮询桥发现 + contextReady ping（默认 90s）
  shot <id> <page> <state> [marker_substr]
                         当前屏截图入帧库；给了 marker 则先 ui-tree 核验（缺即 FAIL 不截）
                         产物: frames/<id>.png + manifest.jsonl 追加一行
  self-test              参数校验金丝雀
全局:
  --device <SERIAL>      必填（透传 debug-bridge）
  --out <dir>            基线落点（默认 <root>/native/baseline）

manifest 行格式（JSONL）:
  {"id":"..","page":"..","state":"..","frame":"frames/<id>.png","marker":"..","device":"..","ts":".."}
EOF
  exit 0
}

json_line() { # $1=id $2=page $3=state $4=frame_rel $5=marker
  printf '{"id":"%s","page":"%s","state":"%s","frame":"%s","marker":"%s","device":"%s","ts":"%s"}\n' \
    "$1" "$2" "$3" "$4" "$5" "$DEVICE" "$(date +%Y-%m-%dT%H:%M:%S)"
}

cmd_ensure() { # $1=timeout（秒，默认 90）
  local timeout="${1:-90}" i info
  echo "==> 冷启动 $APP_LABEL ..."
  adb -s "$DEVICE" shell am force-stop "$APP_PKG" 2>/dev/null || true
  adb -s "$DEVICE" shell am start -n "$APP_PKG/$APP_ACTIVITY" >/dev/null 2>&1 || true
  for i in $(seq 1 "$timeout"); do
    info=$(bash "$BRIDGE" --device "$DEVICE" discover 2>/dev/null | tail -n 1)
    if printf '%s' "$info" | grep -q '"token"'; then
      echo "==> 桥已发现: $info"
      if bash "$BRIDGE" --device "$DEVICE" ping >/dev/null 2>&1; then
        echo "OK: contextReady"
        return 0
      fi
    fi
    sleep 2
  done
  echo "FAIL: ${timeout}s 内桥未就绪（logcat 启动行被冲刷/包未装 debug 变体——核对 APK 变体与前台包）"
  return 1
}

cmd_shot() { # $1=id $2=page $3=state $4=marker(可选)
  local id="$1" page="$2" state="$3" marker="${4:-}" frame png
  [ -d "$FRAMES" ] || mkdir -p "$FRAMES"
  png="$FRAMES/$id.png"
  if [ -n "$marker" ]; then
    if ! bash "$BRIDGE" --device "$DEVICE" ui-tree 2>/dev/null | grep -q "$marker"; then
      echo "FAIL: marker「$marker」未命中当前 ui-tree——页面身份不符（navigate/tap ok 不等于已跳），拒绝截帧"
      return 1
    fi
  fi
  sleep 1.5 # 动效沉降（nav 过渡/首帧）
  # 帧介质 = 桥 /debug/screenshot（RepaintBoundary 重渲染，内容区无系统栏）——本机实证：
  # adb screencap 对 Flutter SurfaceView 合成恒全黑（shiguang PixelCopy 教训同族），不可用。
  # 双端介质约定：原生侧 E4 对拍帧用 app-debug-bridge native 版截图端点（同库同口径）。
  if ! bash "$BRIDGE" --device "$DEVICE" screenshot "$png" >/dev/null 2>&1; then
    echo "FAIL: screenshot 端点失败"
    return 1
  fi
  if [ ! -s "$png" ]; then
    echo "FAIL: 帧文件为空: $png"
    return 1
  fi
  printf '%s\n' "$(json_line "$id" "$page" "$state" "frames/$id.png" "$marker")" >> "$MANIFEST"
  echo "OK: $png ($(wc -c < "$png") bytes) → manifest 已记"
}

APP_PKG="${DEBUG_BRIDGE_APP_PACKAGE:-com.zzh.goodshare}"
APP_ACTIVITY="${DEBUG_BRIDGE_APP_ACTIVITY:-.MainActivity}"
APP_LABEL="$APP_PKG"

while [ $# -gt 0 ]; do
  case "$1" in
    --device) DEVICE="${2:-}"; shift 2 ;;
    --out) OUT_DIR="${2:-}"; FRAMES="$OUT_DIR/frames"; MANIFEST="$OUT_DIR/manifest.jsonl"; shift 2 ;;
    --self-test) SELF_TEST=1; break ;;
    -h|--help) usage ;;
    *) break ;;
  esac
done

if [ "$SELF_TEST" -eq 1 ]; then
  # 金丝雀：坏参数被拒（无 --device 的 shot 必须失败）
  ( bash "$0" shot x y z >/dev/null 2>&1 ) && { echo "FAIL self-test: 缺 --device 未被拒"; exit 1; }
  echo "self-test PASS: 缺 --device 被拒"
  exit 0
fi

[ -n "$DEVICE" ] || { echo "FAIL: 缺 --device"; exit 1; }
[ -f "$BRIDGE" ] || { echo "FAIL: debug-bridge.sh 不存在: $BRIDGE"; exit 2; }
[ -d "$OUT_DIR" ] || mkdir -p "$OUT_DIR"
[ -f "$MANIFEST" ] || : > "$MANIFEST"

CMD="${1:-}"; shift || true
case "$CMD" in
  ensure) cmd_ensure "$@" ;;
  shot) cmd_shot "$@" ;;
  *) usage ;;
esac
