#!/usr/bin/env bash
# toolbox-script
# format: v1
# name: ui-e2e
# summary: 通用真机 UI 自动化用例框架（debug-bridge 驱动：声明式步骤 + 断言 + JSON 报告）
# trigger: manual
# platform: unix
# cat: test
# alias: uie2e
# self-test: --self-test
# 备注: 薄管道——用例编排/断言/报告本体在 scripts/e2e/ui-e2e.mjs，
#       本壳只做环境注入与参数透传，不复制业务胶水。

set -u
export PATH="$HOME/android-sdk/platform-tools:$HOME/flutter/bin:$PATH"
export ANDROID_HOME="$HOME/android-sdk"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENTRY="$ROOT/scripts/e2e/ui-e2e.mjs"

usage() {
  cat <<'EOF'
ui-e2e — 通用真机 UI 自动化用例框架（debug-bridge 驱动）

用法:
  toolbox run ui-e2e --device <SERIAL> [--case all|<name>] [选项]
  toolbox run ui-e2e --device <SERIAL> --seed-only  # 只做种子自举（自动开 MCP + 补种）
  toolbox run ui-e2e --device <SERIAL> --precheck   # 只跑链路预检，不跑用例
  toolbox run ui-e2e --self-test                    # 断言金丝雀（不连设备）
  toolbox run ui-e2e --json                         # 环境预检结论，不跑用例

选项（原样透传本体）:
  --case <id>        all（默认）/ 用例名（scripts/e2e/ui-cases/*.json 的 name）
  --package <包名>    目标 App（默认 com.zzh.goodshare）
  --report <path>    报告路径（默认 build/e2e/ui-e2e-report.json）
  --shot-dir <path>  截图留存目录（默认 build/e2e/ui-e2e-shots）
  --no-seed          跳过自动种子自举（默认开跑前自动开 MCP 并执行 seed-ui-items）
  --seed-only        只执行种子自举后退出

用例形态（JSON）:
  { "name": "...", "steps": [ {"op":"navigate","args":{"page":"home"}},
    {"op":"routeEquals","args":{"route":"home"}},
    {"op":"uiContains","args":{"anchor":{"text":"设置"}}}, ... ] }
  步骤 op: navigate/tap_text/tap_bounds/action/back/wait_log/sleep_ms/screenshot/type_text/imeVisible/layoutAudit
  断言 op: routeEquals/uiContains/uiNotContains/foregroundIs/pixelCompare（像素基线按 manifest.device 适配，跨设备自动 skip 留证据）

前置: 真机装 debug 包并启动（toolbox run build-apk --install）。
输出: 逐用例 PASS/FAIL + 报告 JSON（失败步骤附 fail 原因与证据）；不含任何令牌。
EOF
}

json_ok() { printf '{"status":"OK","severity":"info","message":"%s"}\n' "$1"; exit 0; }
json_fail() { printf '{"status":"FAIL","severity":"error","message":"%s","remedy":"%s"}\n' "$1" "$2"; exit 1; }

MODE=run
ARGS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --help|-h) usage; exit 0 ;;
    --json) MODE=json; shift ;;
    --self-test) MODE=selftest; shift ;;
    *) ARGS+=("$1"); shift ;;
  esac
done

[ -f "$ENTRY" ] || json_fail "e2e 本体缺失: $ENTRY" "检查仓库完整性"
command -v node >/dev/null 2>&1 || json_fail "node 不在 PATH" "确认 node ≥18 可用"

case "$MODE" in
  selftest)
    node --check "$ENTRY" || json_fail "本体语法错误" "node --check $ENTRY"
    node "$ENTRY" --self-test
    ;;
  json)
    node --check "$ENTRY" || json_fail "本体语法错误" "node --check $ENTRY"
    node "$ENTRY" --self-test >/dev/null 2>&1 \
      && json_ok "ui-e2e 预检通过（本体就绪）" \
      || json_fail "本体自检失败" "node $ENTRY --self-test 看明细"
    ;;
  run)
    exec node "$ENTRY" "${ARGS[@]}"
    ;;
esac
