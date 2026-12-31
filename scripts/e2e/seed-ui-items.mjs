#!/usr/bin/env node
// toolbox-script-e2e
// format: v1
// name: seed-ui-items
// summary: ui-cases 种子自建（幂等可重入）：文本种子走 MCP add_item；图片种子走 debug 变体 e2e_seed_image
//          动作（生产 CollectCommand 建图片条目，绕开跨进程 file:// 权限与人类条目 AI 不可见门禁）。
// 用法: node scripts/e2e/seed-ui-items.mjs [--device <serial>] [--package com.zzh.goodshare] [--token <mcpToken>]
// 前提: MCP 服务开（ui-e2e 自动开启；手动执行需在 app「MCP 服务」页开启）+ debug 包（含 e2e_seed_image 调试动作）；
//       token 缺省经 adb run-as 读 debug 包 shared_prefs/flutter.mcp_token，不落盘不回显。
// 备注: 设计 SSOT=docs/design/debug-bridge-e2e.md；种子名与 ui-cases/*.json tap_text 锚点
//       硬绑定（媒体面测试图片 / T5.2 seed A / T5.2 升级链种子丙），改名须同步用例。
import { execFile } from "node:child_process";
import { promisify } from "node:util";
import path from "node:path";

const pexec = promisify(execFile);
const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname), "../..");
const BRIDGE_SH = path.join(ROOT, "scripts/agent-tools/debug-bridge.sh");
const MCP_PORT = 8765;
const MCP_URL = `http://127.0.0.1:${MCP_PORT}/mcp`;

const argv = process.argv.slice(2);
function opt(name, dflt) {
  const i = argv.indexOf(name);
  if (i < 0) return dflt;
  const v = argv[i + 1];
  argv.splice(i, 2);
  return v === undefined ? dflt : v;
}
let DEVICE = opt("--device");
const PACKAGE = opt("--package", "com.zzh.goodshare");
let MCP_TOKEN = opt("--token", process.env.DEBUG_BRIDGE_MCP_TOKEN || "");

function die(msg, remedy) {
  console.error(JSON.stringify({ status: "FAIL", severity: "error", message: msg, ...(remedy ? { remedy } : {}) }));
  process.exit(1);
}

function adb(...args) {
  const full = DEVICE ? ["-s", DEVICE, ...args] : args;
  return pexec("adb", full, { timeout: 30000, maxBuffer: 8 * 1024 * 1024 });
}

async function resolveDevice() {
  if (DEVICE) return;
  const { stdout } = await pexec("adb", ["devices"], { timeout: 10000 });
  const line = stdout.split("\n").slice(1).map((l) => l.trim()).find((l) => /\tdevice$/.test(l));
  if (!line) die("未发现在线设备", "adb devices 检查或传 --device <SERIAL>");
  DEVICE = line.split(/\s+/)[0];
}

// ---------- MCP（与 ai-capability-e2e.mjs 同模式：adb forward + JSON-RPC） ----------
let rpcId = 0;
async function rpc(method, params) {
  const headers = { "content-type": "application/json" };
  if (MCP_TOKEN) headers["x-api-key"] = MCP_TOKEN;
  const res = await fetch(MCP_URL, {
    method: "POST",
    headers,
    body: JSON.stringify({ jsonrpc: "2.0", id: ++rpcId, method, params }),
    signal: AbortSignal.timeout(20000),
  });
  const body = await res.json();
  if (!res.ok || body.error) {
    throw new Error(`MCP ${method} 失败：${body.error ? JSON.stringify(body.error) : `HTTP ${res.status}`}`);
  }
  return body.result;
}

async function tool(name, args) {
  const result = await rpc("tools/call", { name, arguments: args });
  if (result?.isError) {
    throw new Error(`工具 ${name} 返回 isError：${JSON.stringify(result.content).slice(0, 300)}`);
  }
  const text = result?.content?.[0]?.text;
  if (typeof text !== "string") throw new Error(`工具 ${name} 缺少 content[0].text`);
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

async function itemExists(query) {
  const r = await tool("list_items", { query, limit: 100 });
  const items = Array.isArray(r?.items) ? r.items : Array.isArray(r) ? r : [];
  return items.some((it) => (it.title ?? "").includes(query) || (it.human_md ?? "").includes(query));
}

/** debug 包 MCP token 读取：run-as 读 FlutterSharedPreferences（失败则需 --token/env）。 */
async function resolveMcpToken() {
  if (MCP_TOKEN) return MCP_TOKEN;
  try {
    const { stdout } = await adb("shell", "run-as", PACKAGE, "cat", "shared_prefs/FlutterSharedPreferences.xml");
    const m = String(stdout).match(/name="flutter\.mcp_token">([0-9a-f]{24})</);
    if (m) return m[1];
  } catch {
    // 非 debuggable 包或 ROM 限制：退回显式 --token / env。
  }
  return "";
}

/** debug 桥动作（图片种子 e2e_seed_image 由 debug 变体装配；release 无此源集）。 */
async function bridgeAction(name, args = {}) {
  const full = ["--device", DEVICE, "--package", PACKAGE, "action", name, JSON.stringify(args)];
  const { stdout } = await pexec("bash", [BRIDGE_SH, ...full], {
    timeout: 30000, cwd: ROOT, maxBuffer: 8 * 1024 * 1024, stdio: ["ignore", "pipe", "pipe"],
  });
  const lines = String(stdout || "").split("\n").map((l) => l.trim()).filter(Boolean);
  for (let i = lines.length - 1; i >= 0; i--) {
    try {
      return JSON.parse(lines[i]);
    } catch {
      // 输出可能混有人类可读行；取最后一个可解析 JSON。
    }
  }
  throw new Error(`${name} 无 JSON 输出：${String(stdout || "").slice(0, 200)}`);
}

// ---------- 种子定义（与 ui-cases tap_text 锚点硬绑定） ----------
const SEED_TEXT_ITEMS = [
  { title: "T5.2 seed A", content: "T5.2 seed A 种子条目（recycle-bin-smoke 删除/恢复锚点）" },
  { title: "T5.2 升级链种子丙", content: "T5.2 升级链种子丙（覆盖装升级链验证锚点）" },
];
const IMAGE_SEED_TITLE = "媒体面测试图片";

async function seedImageItem() {
  let out;
  try {
    out = await bridgeAction("e2e_seed_image");
  } catch (e) {
    die(`图片种子动作失败：${e.message}`, "确认设备在线、debug 包已装配 bridge 且含 e2e_seed_image 调试动作");
  }
  const res = out?.result || {};
  if (!out?.ok || !res.ok) {
    die(`图片种子动作失败：${JSON.stringify(res.error || out).slice(0, 300)}`, "检查 debug 变体 DebugBridgeWiring.e2eSeedImage 与 DB 可写");
  }
  console.log(`[seed] ${res.created ? "ok 图片种子已建" : "skip 已存在"}：${IMAGE_SEED_TITLE}${res.id ? `（${String(res.id).slice(0, 8)}…）` : ""}`);
}

async function seedTextItem({ title, content }) {
  if (await itemExists(title)) {
    console.log(`[seed] skip 已存在：${title}`);
    return;
  }
  await tool("add_item", { content, title, tags: [] });
  console.log(`[seed] ok 文本种子已建：${title}`);
}

async function main() {
  await resolveDevice();
  MCP_TOKEN = await resolveMcpToken();
  // MCP 可达性前置（含 forward 自动建立）
  try {
    await adb("forward", `tcp:${MCP_PORT}`, `tcp:${MCP_PORT}`);
    await rpc("initialize", { protocolVersion: "2024-11-05", capabilities: {}, clientInfo: { name: "seed-ui-items", version: "1" } });
  } catch (e) {
    die(`MCP 不可达：${e.message}`, "确认 app「MCP 服务」页已启用（ui-e2e 会自动开启）；手动调用可加 --token 或设 DEBUG_BRIDGE_MCP_TOKEN");
  }

  for (const s of SEED_TEXT_ITEMS) await seedTextItem(s);
  await seedImageItem();
  console.log("[seed] 全部种子就绪");
  process.exit(0);
}

main().catch((e) => die(e.message));
