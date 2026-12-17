#!/usr/bin/env node
// toolbox-script-e2e
// format: v1
// name: seed-ui-items
// summary: ui-cases 种子自建（幂等可重入）：文本种子走 MCP add_item；图片种子走生产摄入链
//          （am SEND → ShareIntake 分型直存 → owned）+ update_item 改题，重装设备一键补种。
// 用法: node scripts/e2e/seed-ui-items.mjs [--device <serial>] [--package com.zzh.goodshare]
// 前提: MCP 服务开（app「MCP 服务」页）+ adb forward tcp:8765 tcp:8765（脚本自动执行）；
//       真机存储权限已授（图片种子经 /sdcard 文件直读）。
// 备注: 设计 SSOT=docs/design/debug-bridge-e2e.md；种子名与 ui-cases/*.json tap_text 锚点
//       硬绑定（媒体面测试图片 / T5.2 seed A / T5.2 升级链种子丙），改名须同步用例。
import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { writeFileSync } from "node:fs";
import path from "node:path";

const pexec = promisify(execFile);
const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname), "../..");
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
const DEVICE = opt("--device");
const PACKAGE = opt("--package", "com.zzh.goodshare");
const MCP_TOKEN = opt("--token", process.env.DEBUG_BRIDGE_MCP_TOKEN || "");

function die(msg, remedy) {
  console.error(JSON.stringify({ status: "FAIL", severity: "error", message: msg, ...(remedy ? { remedy } : {}) }));
  process.exit(1);
}

function adb(...args) {
  const full = DEVICE ? ["-s", DEVICE, ...args] : args;
  return pexec("adb", full, { timeout: 30000, maxBuffer: 8 * 1024 * 1024 });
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

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// ---------- 种子定义（与 ui-cases tap_text 锚点硬绑定） ----------
const SEED_TEXT_ITEMS = [
  { title: "T5.2 seed A", content: "T5.2 seed A 种子条目（recycle-bin-smoke 删除/恢复锚点）" },
  { title: "T5.2 升级链种子丙", content: "T5.2 升级链种子丙（覆盖装升级链验证锚点）" },
];
const IMAGE_SEED_TITLE = "媒体面测试图片";

/** 最小合法 1x1 黑色 JPEG（base64）——ui-cases 只 tap 卡片标题不校像素。 */
const TINY_JPEG_B64 =
  "/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNCwsLDBkSEw8UHRofHh0a" +
  "HBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIy" +
  "MjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAABAAEDASIA" +
  "AhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQA" +
  "AAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3" +
  "ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWm" +
  "p6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEA" +
  "AwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSEx" +
  "BhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElK" +
  "U1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3" +
  "uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD3+iii" +
  "gD//2Q==";

async function seedImageItem() {
  if (await itemExists(IMAGE_SEED_TITLE)) {
    console.log(`[seed] skip 已存在：${IMAGE_SEED_TITLE}`);
    return;
  }
  // 生产摄入链造图片条目：push → am SEND → ShareIntake 分型直存 → owned。
  // 文件名 ASCII（规避 am STREAM 中文 URI 编码坑），入库后 update_item 改题。
  // ⚠ 推 /sdcard/Pictures：需 READ_MEDIA_IMAGES（debug 变体已声明+grant 授权），
  // 无权限时 MediaProvider 对 file 直读报 EACCES（2026-12-16 模拟器实证）。
  const tmpLocal = path.join("/tmp", "seed_image.jpg");
  writeFileSync(tmpLocal, Buffer.from(TINY_JPEG_B64, "base64"));
  const sdcardPath = "/sdcard/Pictures/seed_image.jpg";
  await adb("push", tmpLocal, sdcardPath);
  await adb("shell", "am", "start", "-a", "android.intent.action.SEND", "-n", `${PACKAGE}/.MainActivity`,
    "-t", "image/jpeg", "--eu", "android.intent.extra.STREAM", `file://${sdcardPath}`);

  // 轮询确认摄入入库（ShareIntake 异步），随后改题为用例锚点名
  for (let i = 0; i < 15; i++) {
    await sleep(1000);
    const r = await tool("list_items", { query: "seed_image", limit: 20 });
    const items = Array.isArray(r?.items) ? r.items : Array.isArray(r) ? r : [];
    const hit = items.find((it) => (it.title ?? "").includes("seed_image") && it.item_type === "image");
    if (hit?.id) {
      await tool("update_item", { id: hit.id, patch: { title: IMAGE_SEED_TITLE } });
      console.log(`[seed] ok 图片种子已建并改题：${IMAGE_SEED_TITLE}（${hit.id.slice(0, 8)}…）`);
      return;
    }
  }
  die("图片种子 15s 未入库", "检查存储权限已授（读 /sdcard）与 app 分享接收是否弹选择面板");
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
  // MCP 可达性前置（含 forward 自动建立）
  try {
    await adb("forward", `tcp:${MCP_PORT}`, `tcp:${MCP_PORT}`);
    await rpc("initialize", { protocolVersion: "2024-11-05", capabilities: {}, clientInfo: { name: "seed-ui-items", version: "1" } });
  } catch (e) {
    die(`MCP 不可达：${e.message}`, "检查 MCP 服务开关与 adb forward tcp:8765 tcp:8765");
  }

  for (const s of SEED_TEXT_ITEMS) await seedTextItem(s);
  await seedImageItem();
  console.log("[seed] 全部种子就绪");
  process.exit(0);
}

main().catch((e) => die(e.message));
