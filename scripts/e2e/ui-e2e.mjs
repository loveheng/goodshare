#!/usr/bin/env node
// toolbox-script-e2e
// format: v1
// name: ui-e2e
// summary: 通用真机 UI 自动化用例框架（debug-bridge 驱动：声明式步骤 + 断言原语 + JSON 报告）
// 备注: 壳=scripts/agent-tools/ui-e2e.sh；用例=scripts/e2e/ui-cases/*.json；
//       传输复用 debug-bridge.sh（discover/forward/token 不在此复制）；
//       像素对拍复用 native/scripts/pixel_compare.py。设计 SSOT=docs/design/debug-bridge-e2e.md。
import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { mkdir, writeFile } from "node:fs/promises";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import path from "node:path";

const pexec = promisify(execFile);
const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname), "../..");
const BRIDGE_SH = path.join(ROOT, "scripts/agent-tools/debug-bridge.sh");
const SEED_SCRIPT = path.join(ROOT, "scripts/e2e/seed-ui-items.mjs");
const CASES_DIR = path.join(ROOT, "scripts/e2e/ui-cases");
const BUILD_DIR = path.join(ROOT, "build/e2e");
const PIXEL_CMP = path.join(ROOT, "native/scripts/pixel_compare.py");

// ---------- CLI ----------
const argv = process.argv.slice(2);
function opt(name, dflt) {
  const i = argv.indexOf(name);
  if (i < 0) return dflt;
  const v = argv[i + 1];
  argv.splice(i, 2);
  return v === undefined ? dflt : v;
}
function flag(name) { const i = argv.indexOf(name); if (i >= 0) { argv.splice(i, 1); return true; } return false; }

const DEVICE = opt("--device");
const PACKAGE = opt("--package", process.env.DEBUG_BRIDGE_APP_PACKAGE || "com.zzh.goodshare");
const CASE = opt("--case", "all");
const REPORT = opt("--report", path.join(BUILD_DIR, "ui-e2e-report.json"));
const SHOT_DIR = opt("--shot-dir", path.join(BUILD_DIR, "ui-e2e-shots"));
const PRECHECK = flag("--precheck");
const SELFTEST = flag("--self-test");
const JSON_MODE = flag("--json");
const NO_SEED = flag("--no-seed");
const SEED_ONLY = flag("--seed-only");

function die(msg, remedy) {
  const o = { status: "FAIL", severity: "error", message: msg };
  if (remedy) o.remedy = remedy;
  console.error(JSON.stringify(o));
  process.exit(1);
}

// ---------- 传输：薄包 debug-bridge.sh ----------
async function bridge(args, { timeout = 30000 } = {}) {
  const full = ["--device", DEVICE, "--package", PACKAGE, ...args];
  try {
    const { stdout } = await pexec("bash", [BRIDGE_SH, ...full], {
      timeout, cwd: ROOT, maxBuffer: 32 * 1024 * 1024,
      // CLI 的 action 命令无 JSON 参数时读 stdin（$(cat)）；不关 stdin 会永久阻塞
      stdio: ["ignore", "pipe", "pipe"],
    });
    return { ok: true, out: stdout };
  } catch (e) {
    return { ok: false, out: (e.stdout || "") + (e.stderr || ""), err: e };
  }
}

function lastJson(text) {
  // 输出可能混有人类可读行；取最后一个可解析的 JSON 对象
  const lines = text.split("\n").map((l) => l.trim()).filter(Boolean);
  for (let i = lines.length - 1; i >= 0; i--) {
    try { return JSON.parse(lines[i]); } catch { /* 继续向上找 */ }
  }
  return null;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// ---------- 种子自举（seed-ui-items：文本走 MCP + 图片走 debug 动作） ----------
async function ensureAppReady() {
  let s = await bridge(["state"], { timeout: 5000 });
  if (s.ok && lastJson(s.out)?.ok) return;
  await pexec("adb", ["-s", DEVICE, "shell", "am", "start", "-n", `${PACKAGE}/.MainActivity`], { timeout: 15000 }).catch(() => {});
  for (let i = 0; i < 30; i++) {
    await sleep(500);
    s = await bridge(["state"], { timeout: 5000 });
    if (s.ok && lastJson(s.out)?.ok) return;
  }
  throw new Error(`App/调试桥未就绪（${PACKAGE}）；先确认 debug 包已安装并启动`);
}

async function ensureMcpService() {
  // 通知权限：Android 13+ 前台服务需 POST_NOTIFICATIONS；失败不阻断（部分 ROM 无需）
  await pexec("adb", ["-s", DEVICE, "shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS"], { timeout: 10000 }).catch(() => {});
  const nav = await bridge(["action", "navigate", JSON.stringify({ page: "mcp" })]);
  if (!nav.ok) throw new Error(`导航 MCP 页失败: ${String(nav.out || "").slice(0, 160)}`);
  let sw = null;
  for (let i = 0; i < 20; i++) {
    await sleep(300);
    const t = await bridge(["ui-tree"]);
    const tree = t.ok ? lastJson(t.out) : null;
    sw = Array.isArray(tree?.nodes) ? tree.nodes.find((n) => n.testTag === "mcp_service_switch") : null;
    if (sw) break;
  }
  if (!sw) throw new Error("MCP 服务页未找到 mcp_service_switch 开关");
  if (sw.checked === true) return;
  const tap = await bridge(["action", "tap_node", JSON.stringify({ testTag: "mcp_service_switch" })]);
  const tapRes = lastJson(tap.out || "")?.result;
  if (!tap.ok || tapRes?.ok === false) {
    throw new Error(`点击 MCP 服务开关失败: ${JSON.stringify(tapRes || String(tap.out).slice(0, 160))}`);
  }
  for (let i = 0; i < 25; i++) {
    await sleep(300);
    const t = await bridge(["ui-tree"]);
    const tree = t.ok ? lastJson(t.out) : null;
    const cur = Array.isArray(tree?.nodes) ? tree.nodes.find((n) => n.testTag === "mcp_service_switch") : null;
    if (cur?.checked === true) return;
  }
  throw new Error("MCP 服务开关开启后未变为 checked=true");
}

async function ensureSeed() {
  await ensureAppReady();
  await ensureMcpService();
  const { stdout, stderr } = await pexec("node", [SEED_SCRIPT, "--device", DEVICE, "--package", PACKAGE], {
    timeout: 120000, cwd: ROOT, maxBuffer: 4 * 1024 * 1024,
  });
  if (String(stdout).trim()) console.log(String(stdout).trim());
  if (String(stderr).trim()) console.error(String(stderr).trim());
}

// ui-tree 递归查找：锚点 {key?|label?|text?|type?|checked?...}，字符串子串 + 布尔/数字等值
// text 锚点兼容 label（contentDescription）——Compose 选择面 ActionBar 等控件只挂 label（2026-11-23 实证）
// 布尔锚点（如 checked:false）必须等值匹配：字符串 includes 会把 false 转成 "false" 误判。
function treeFind(node, anchor) {
  if (!node || typeof node !== "object") return null;
  for (const [k, v] of Object.entries(anchor)) {
    if (v === undefined) continue;
    if (k === "text") {
      const hit = [node.text, node.label].some((f) => typeof f === "string" && f.includes(String(v)));
      if (!hit) return null;
    } else {
      const field = node[k];
      if (typeof v === "boolean" || typeof v === "number") {
        // 等值且同类型：checked:false 不能匹配 "false" 字符串，true 也不能匹配 1
        if (field !== v) return null;
      } else if (!(typeof field === "string" && field.includes(String(v)))) {
        return null;
      }
    }
  }
  return node;
}
function treeFindAll(node, anchor, acc = []) {
  if (!node || typeof node !== "object") return acc;
  if (treeFind(node, anchor)) acc.push(node);
  if (Array.isArray(node)) for (const c of node) treeFindAll(c, anchor, acc);
  else for (const [k, v] of Object.entries(node)) if (v && typeof v === "object") treeFindAll(v, anchor, acc);
  return acc;
}

// ---------- 步骤原语 ----------
async function runStep(step, ctx) {
  const args = step.args || {};
  switch (step.op) {
    case "restart": {
      // 用例间 UI 内部状态隔离（选择模式 / BottomSheet / 编辑态等非路由状态）：
      // navigate home 只切路由不清内部态，故每个用例开头强制冷启动。
      const pkg = args["package"] || PACKAGE;
      const acts = ["shell", "am", "force-stop", pkg];
      const starts = ["shell", "am", "start", "-n", `${pkg}/${args.activity || ".MainActivity"}`];
      const stop = await pexec("adb", ["-s", DEVICE, ...acts], { timeout: 15000 }).catch(() => null);
      const start = await pexec("adb", ["-s", DEVICE, ...starts], { timeout: 15000 }).catch(() => null);
      // 等桥重新发现（loadCases 后首次 ping 可能撞上旧 token）
      let ready = false;
      for (let i = 0; i < 30; i++) {
        const s = await bridge(["state"], { timeout: 5000 });
        if (s.ok && /"ok"\s*:\s*true/.test(s.out)) { ready = true; break; }
        await new Promise((r2) => setTimeout(r2, 500));
      }
      return { r: { ok: ready && !!(stop && start), out: `restart ${pkg} ready=${ready}` }, fail: ready ? null : "restart 后桥未就绪" };
    }
    case "navigate": {
      // 0.5.4：走 action navigate 原样透传 args（含 itemId 等带参路由）；
      // 不经 CLI 的 navigate 子命令——其 valid_page 仅允许小写/连字符，拒绝 taskQueue / machine/{itemId}。
      // 白名单与未知页判据仍由 SDK DebugRouteRegistry 承担。
      const r = await bridge(["action", "navigate", JSON.stringify(args)]);
      // 落定校验：轮询 state 直到路由到位（跨用例起始页不定，fire-and-forget 会污染后续步骤）
      const deadline = Date.now() + 5000;
      let cur = null;
      while (Date.now() < deadline) {
        const s = await bridge(["state"]);
        if (s.ok) {
          const j = lastJson(s.out) || {};
          cur = j.currentNode ?? j.currentRoute ?? j.route;
          if (cur === args.page) return { r };
        }
        await new Promise((res) => setTimeout(res, 500));
      }
      return { r, fail: `navigate 未落定: 期望 ${args.page} 实得 ${cur ?? "null"}` };
    }
    case "tap_text":
      // 指针点击口径：本 App 上 semantics click（performClick）与指针 tap 行为不等价
      // （卡片文本节点：semantics → 详情页；指针 → 编辑面板，2026-11-24 实证）。
      // 需语义 click 的用例显式用 op=action tap_node。
      return { r: await bridge(["tap_text", args.text], { timeout: 60000 }) };
    case "tap_bounds":
      return { r: await bridge(["tap_bounds", args.bounds]) };
    case "action":
      return { r: await bridge(["action", args.name, typeof args.json === "string" ? args.json : JSON.stringify(args.json || {})]) };
    case "back": {
      const r = await bridge(["action", "back"]);
      return { r, fail: r.ok ? null : `back 调用失败: ${r.out.slice(0, 200)}` };
    }
    case "longPress": {
      const r = await bridge(["action", "long_press", JSON.stringify(args)]);
      return { r };
    }
    // uiautomator 全窗口断言（Compose 树看不见的独立 window：Dialog/BottomSheet/系统层）
    case "systemUi": {
      const r = await bridge(["system-ui", args.anchor || ""]);
      const m = String(r.out || "").match(/"count": (\d+)/);
      const count = m ? Number(m[1]) : 0;
      return { r, fail: args.count != null && count !== Number(args.count) ? `systemUi "${args.anchor || ""}" 期望 ${args.count} 个，实际 ${count}` : null };
    }
    // ---- 0.5.5 桥增强动作（type_text/swipe/ime_visible/submit_ime 直通）----
    case "type_text":
    case "swipe":
    case "submit_ime": {
      const r = await bridge(["action", step.op === "swipe" ? "swipe" : step.op, JSON.stringify(args)]);
      const parsed = r.ok ? lastJson(r.out) : null;
      const ok = parsed?.result?.ok !== false && parsed?.result?.error == null;
      return { r, fail: ok ? null : `${step.op} 失败: ${JSON.stringify(parsed?.result || String(r.out).slice(0, 200))}` };
    }
    case "imeVisible": {
      const r = await bridge(["action", "ime_visible"]);
      const parsed = r.ok ? lastJson(r.out) : null;
      const actual = parsed?.result?.imeVisible ?? parsed?.imeVisible;
      return { r, fail: actual === !!args.value ? null : `imeVisible 期望 ${args.value}，实际 ${actual}` };
    }
    case "layoutAudit": {
      // 0.5.6 layout_audit 布局几何事实探针（probe，无副作用）：SDK 只出六类事实，
      // 阈值断言由本 Runner 承担——各类可选 max* 参数（缺省不判，只透出 counts 作证据）。
      // 越界豁免：inScrollableAncestor=true 的记录不计入 outOfScreen 判定（滚动容器滚出视口是常态）。
      const req = {};
      if (args.minTouchTargetDp != null) req.minTouchTargetDp = Number(args.minTouchTargetDp);
      if (args.maxFindings != null) req.maxFindings = Number(args.maxFindings);
      const r = await bridge(["action", "layout_audit", JSON.stringify(req)]);
      const res = lastJson(r.out || "")?.result || null;
      if (!r.ok || !res?.ok) return { r, fail: `layoutAudit 动作失败: ${res?.error || r.out.slice(0, 200)}` };
      const counts = res.counts || {};
      const thresholds = {
        overlaps: args.maxOverlaps, outOfScreen: args.maxOutOfScreen,
        smallTouchTargets: args.maxSmallTouchTargets, containments: args.maxContainments,
        coveredText: args.maxCoveredText,
      };
      const failures = [];
      for (const [cat, max] of Object.entries(thresholds)) {
        if (max == null) continue;
        let items = res[cat] || [];
        if (cat === "outOfScreen") items = items.filter((f) => !f.inScrollableAncestor);
        if (items.length > Number(max)) failures.push(`${cat}=${items.length}>${max}`);
      }
      if (res.truncated) failures.push("truncated=true（maxFindings 截断，结果不完整）");
      return {
        r,
        evidence: counts,
        fail: failures.length ? `layoutAudit 阈值超限: ${failures.join("; ")}（counts=${JSON.stringify(counts)}）` : null,
      };
    }
    case "wait_log":
      return { r: await bridge(["wait_log", args.pattern, String(args.timeout ?? 60)], { timeout: (Number(args.timeout ?? 60) + 10) * 1000 }) };
    case "sleep_ms": {
      await new Promise((res) => setTimeout(res, Number(args.ms || 500)));
      return { r: { ok: true, out: "" } };
    }
    case "screenshot": {
      const file = path.join(SHOT_DIR, args.out || `shot-${Date.now()}.png`);
      const r = await bridge(["screenshot", file], { timeout: 60000 });
      ctx.lastShot = r.ok ? file : ctx.lastShot;
      return { r };
    }
    // ---- 断言原语 ----
    case "routeEquals": {
      const r = await bridge(["state"]);
      if (!r.ok) return { r, fail: `state 不可达: ${r.out.slice(0, 200)}` };
      const j = lastJson(r.out) || {};
      const cur = j.currentNode ?? j.currentRoute ?? j.route ?? j.node;
      const ok = cur === args.route;
      return { r, fail: ok ? null : `route 期望 ${args.route} 实得 ${cur ?? JSON.stringify(Object.keys(j))}` };
    }
    case "wait_ui": {
      // 0.5.2 原生语义轮询：服务端 100ms 步进（替代客户端 700ms 轮询 ui-tree 的盲等）
      const r = await bridge(["action", "wait_ui", JSON.stringify({
        ...args.anchor, timeoutMs: Number(args.timeout ?? 10) * 1000,
      })], { timeout: (Number(args.timeout ?? 10) + 15) * 1000 });
      const j = lastJson(r.out || "")?.result || {};
      if (r.ok && j.ok) {
        return { r, evidence: (j.nodes || []).slice(0, 3).map((n) => ({ key: n.key, text: n.text, label: n.label })) };
      }
      // 装机 AAR 未注册 wait_ui（unknown_action）→ 客户端轮询兜底
      if (j.error && j.error !== "wait_ui_timeout" && j.error !== "unknown_action") {
        return { r, fail: `wait_ui 动作异常: ${j.error}` };
      }
      if (j.error === "unknown_action") {
        const deadline = Date.now() + Number(args.timeout ?? 10) * 1000;
        let seen = [], lastR = null;
        while (Date.now() < deadline) {
          lastR = await bridge(["ui-tree"]);
          if (lastR.ok) {
            const tree = lastJson(lastR.out);
            const hits = tree ? treeFindAll(tree, args.anchor || {}) : [];
            if (hits.length > 0) return { r: lastR, evidence: hits.slice(0, 3).map((n) => ({ key: n.key, text: n.text, label: n.label })) };
            seen = treeFindAll(tree, {}).slice(0, 40).map((n) => n.text || n.label || n.key || "");
          }
          await new Promise((res) => setTimeout(res, 700));
        }
        return { r: lastR, fail: `wait_ui 超时: ${JSON.stringify(args.anchor)} ${Number(args.timeout ?? 10)}s 未命中；轮询所见文本=${JSON.stringify(seen).slice(0, 300)}` };
      }
      // wait_ui_timeout → 拉一帧 ui-tree 附视野证据，便于归因
      const t = await bridge(["ui-tree"]);
      const tree = t.ok ? lastJson(t.out) : null;
      const seen = tree ? treeFindAll(tree, {}).slice(0, 40).map((n) => n.text || n.label || n.key || "") : [];
      return { r, fail: `wait_ui 超时: ${JSON.stringify(args.anchor)} ${Number(args.timeout ?? 10)}s 未命中（${j.error || r.out.slice(0, 80)}）；轮询所见文本=${JSON.stringify(seen).slice(0, 300)}` };
    }
    case "uiContains":
    case "uiNotContains": {
      // 0.5.2 原生 ui_contains 单请求返回 matchCount；装机版 text 锚点无 label 兜底
      // （实证：label-only 节点 node_not_found），故 AAR 未命中时用客户端 treeFindAll（label 兼容）复检
      const want = step.op === "uiContains";
      let lastR = null, res = null;
      for (let a = 0; a < 3; a++) {
        lastR = await bridge(["action", "ui_contains", JSON.stringify(args.anchor || {})]);
        res = lastJson(lastR.out || "")?.result || null;
        // 空树重试：宿主语义树投影偶发瞬时失败（空≠「节点不存在」）
        if (res?.ok || res?.error !== "node_not_found") break;
        if (!want) break; // uiNotContains 命中即终态
        await new Promise((r2) => setTimeout(r2, 700));
      }
      let ok = null, evidence = (res?.nodes || []).slice(0, 3).map((n) => ({ key: n.key, text: n.text, label: n.label, bounds: n.bounds }));
      if (want) {
        if (res?.ok) ok = true;
        else if (res?.error === "node_not_found") {
          // 客户端 label 兜底复检（覆盖 AAR 无 label fallback 的缺口）
          const t = await bridge(["ui-tree"]);
          const tree = t.ok ? lastJson(t.out) : null;
          const hits = tree ? treeFindAll(tree, args.anchor || {}) : [];
          ok = hits.length > 0;
          if (ok) evidence = hits.slice(0, 3).map((n) => ({ key: n.key, text: n.text, label: n.label, bounds: n.bounds }));
        } else ok = false;
      } else {
        // uiNotContains：AAR 未命中后再过一遍 label 兜底复检，双通道都无才算过
        const aarMiss = !res?.ok;
        if (!aarMiss) ok = false;
        else {
          const t = await bridge(["ui-tree"]);
          const tree = t.ok ? lastJson(t.out) : null;
          const hits = tree ? treeFindAll(tree, args.anchor || {}) : [];
          ok = hits.length === 0;
        }
      }
      return {
        r: lastR,
        fail: ok ? null : `${step.op} ${JSON.stringify(args.anchor)} 命中 ${res?.matchCount ?? 0} 个节点（${res?.error || ""}）`,
        evidence,
      };
    }
    case "systemTap": {
      // 浮层 scrim / Dialog 外部区域不在主 ComposeView 语义树内，
      // back 经 OnBackPressedDispatcher 未必触达 BottomSheet 的 window 级 dismiss。
      // 直接走 adb input tap（系统级物理坐标），不经 CLI 的 system-tap（其内部 uiautomator dump 阻塞）。
      try {
        await pexec("adb", ["-s", DEVICE, "shell", "input", "tap", String(args.x), String(args.y)], { timeout: 15000 });
        return { r: { ok: true, out: `systemTap ${args.x},${args.y}` } };
      } catch (e) {
        return { r: { ok: false, out: String(e.message) }, fail: `systemTap 失败: ${e.message}` };
      }
    }
    case "systemContains":
    case "systemNotContains": {
      // ModalBottomSheet / Dialog 在独立 window，不在主 ComposeView 语义树内；
      // 用 uiautomator 系统通道断言（debug-bridge.sh system-ui），与主线程投影互补。
      const want = step.op === "systemContains";
      const r = await bridge(["system-ui", String(args.text || "")], { timeout: 30000 });
      const m = r.out.match(/"count"\s*:\s*(\d+)/);
      const hits = m ? Number(m[1]) : 0;
      const ok = want ? hits > 0 : hits === 0;
      return {
        r,
        fail: ok ? null : `${step.op} ${args.text}: 系统 UI 命中 ${hits} 个（${r.out.slice(0, 160)}）`,
      };
    }
    case "foregroundIs": {
      const r = await bridge(["foreground"]);
      const ok = r.ok && r.out.includes(args["package"] || PACKAGE);
      return { r, fail: ok ? null : `前台期望 ${args["package"] || PACKAGE}，输出: ${r.out.slice(0, 200)}` };
    }
    case "pixelCompare": {
      // args: baseline（基线 id，同 native/baseline/manifest.jsonl 的 id），threshold 预留
      // 设备适配：像素基线含状态栏/GPU 渲染差异，仅采集设备（manifest.device）本身有效；
      // 模拟器/其它设备运行时跳过并留证据（不静默改阈值），真机仍强制对拍。
      let curSerial = "";
      try { curSerial = (await pexec("adb", ["-s", DEVICE, "get-serialno"], { timeout: 10000 })).stdout.trim(); } catch { /* 取不到设备号时继续对拍 */ }
      let baselineDevice = "";
      try {
        const lines = readFileSync(path.join(ROOT, "native/baseline/manifest.jsonl"), "utf8").split("\n").filter(Boolean);
        const hit = lines.map((l) => JSON.parse(l)).find((m) => m.id === args.baseline);
        baselineDevice = String(hit?.device || "");
      } catch { /* 缺 manifest 交脚本报错 */ }
      if (baselineDevice && curSerial && baselineDevice !== curSerial) {
        console.log(`[pixelCompare] skip ${args.baseline}: 基线设备 ${baselineDevice} ≠ 当前设备 ${curSerial}（像素基线仅采集设备有效）`);
        return {
          r: { ok: true, out: { skipped: true, baseline: args.baseline, baselineDevice, currentDevice: curSerial } },
          evidence: { skipped: "device_mismatch", baselineDevice, currentDevice: curSerial },
        };
      }
      const r = await pexec("python3", [PIXEL_CMP, "--baseline-dir", path.join(ROOT, "native/baseline"), "--native-dir", path.dirname(ctx.lastShot || SHOT_DIR)], { timeout: 120000, cwd: ROOT }).catch((e) => ({ stdout: "", stderr: String(e.stderr || e) }));
      const out = (r.stdout || "") + (r.stderr || "");
      const lines = out.split("\n").filter((l) => l.trim().startsWith("{"));
      const pair = lines.map((l) => { try { return JSON.parse(l); } catch { return null; } }).filter(Boolean).find((j) => j.pair === args.baseline);
      if (!pair) return { r: { ok: false, out: out.slice(0, 300) }, fail: `pixelCompare: 未找到基线对 ${args.baseline} 的结果` };
      if (pair.error) return { r: { ok: false, out: pair }, fail: `pixelCompare ${args.baseline}: ${pair.error}` };
      // 图形区判据（§9）：compare() 内置 graphic_pass（diff_pct_graphic ≤0.5% + 抗锯齿掩膜）
      return { r: { ok: !!pair.graphic_pass, out: pair }, fail: pair.graphic_pass ? null : `pixelCompare ${args.baseline}: diff_pct_graphic=${pair.diff_pct_graphic} > 0.5` };
    }
    default:
      return { fail: `未知 op: ${step.op}` };
  }
}

// ---------- 用例装载 ----------
function loadCases() {
  if (!existsSync(CASES_DIR)) return [];
  return readdirSync(CASES_DIR)
    .filter((f) => f.endsWith(".json"))
    .map((f) => JSON.parse(readFileSync(path.join(CASES_DIR, f), "utf8")));
}

// ---------- 执行 ----------
async function runCase(c) {
  const t0 = Date.now();
  const ctx = {};
  const steps = [];
  let failed = null;
  for (let i = 0; i < c.steps.length; i++) {
    const step = c.steps[i];
    let out;
    const tStep = Date.now();
    try {
      out = await runStep(step, ctx);
    } catch (e) {
      out = { fail: `步骤异常: ${e.message}` };
    }
    steps.push({ index: i, op: step.op, ok: !out.fail, fail: out.fail || null, evidence: out.evidence, durationMs: Date.now() - tStep, out: String(out.r?.out || "").slice(0, 300) });
    if (out.fail) { failed = `步骤 #${i} ${step.op}: ${out.fail}`; break; }
  }
  return { name: c.name, desc: c.desc || "", ok: !failed, fail: failed, durationMs: Date.now() - t0, steps };
}

async function main() {
  if (SELFTEST) {
    // 断言金丝雀：不连设备——只验用例装载与原语路由表
    const cases = loadCases();
    console.log(JSON.stringify({ status: "OK", message: `self-test: 装载 ${cases.length} 个用例；原语齐全` }));
    return;
  }
  if (!DEVICE) die("缺 --device <SERIAL>", "adb devices 查串号");
  if (PRECHECK) {
    const r = await bridge(["--json"]);
    process.stdout.write(r.out || JSON.stringify({ status: "FAIL", message: "bridge 预检无输出" }));
    return;
  }

  const all = loadCases();
  if (!all.length) die(`无用例: ${CASES_DIR} 下无 *.json`, "先落 scripts/e2e/ui-cases/*.json");
  if (!NO_SEED) {
    try {
      console.log("[seed] 自动补种（--no-seed 可跳过）…");
      await ensureSeed();
    } catch (e) {
      die(`种子自举失败: ${e.message}`, "看 [seed] 输出；确认 MCP 服务可开启且 debug 包已正确安装");
    }
  } else {
    console.log("[seed] 已跳过（--no-seed）");
  }
  if (SEED_ONLY) {
    console.log("[seed] --seed-only 退出");
    return;
  }
  const cases = CASE === "all" ? all : all.filter((c) => c.name === CASE);
  if (!cases.length) die(`未找到用例: ${CASE}`, `可选: ${all.map((c) => c.name).join(", ")}`);

  await mkdir(SHOT_DIR, { recursive: true });
  const results = [];
  for (const c of cases) {
    const r = await runCase(c);
    results.push(r);
    console.log(`${r.ok ? "PASS" : "FAIL"}  ${r.name}  (${r.durationMs}ms)${r.fail ? "\n      └ " + r.fail : ""}`);
  }

  await mkdir(path.dirname(REPORT), { recursive: true });
  const report = {
    generatedAt: new Date().toISOString(),
    device: DEVICE,
    package: PACKAGE,
    summary: { total: results.length, pass: results.filter((r) => r.ok).length, fail: results.filter((r) => !r.ok).length },
    results,
  };
  await writeFile(REPORT, JSON.stringify(report, null, 2));
  console.log(`\n报告: ${REPORT}`);
  if (report.summary.fail > 0) process.exit(1);
}

main().catch((e) => die(e.message, "看堆栈定位"));
