#!/usr/bin/env node
// goodshare MCP stdio bridge
// 桌面端 MCP 客户端（stdio 传输，如 Claude Desktop / ZCode）↔ 手机端「拾贝」MCP 服务桥。
// 双目标并存（改造清单 #7，E5 收敛单目标）：
//   legacy  — 手机「拾贝」内嵌 Streamable HTTP（:8765，X-Api-Key；线上包现行口径，行为不变）
//   gateway — goodhub 网关（:8766，Bearer 配对 Token；原生版 com.zzh.goodshare.native 主途径）
//             网关窄面 = ping / tools/list / tools/call（无 initialize/session/resources/prompts）：
//             initialize 由桥内应答（协议版本回显）、notifications 吞掉、resources/prompts 族
//             本地兜底——m-blob 大附件经网关 resources/read 暂不可用（与 TC9 构造同挂 (候)，E4 后补）。
//             经网关时工具名带服务前缀（如 goodshare__list_items），PC 端直接按前缀名调用。
// 用法：
//   node stdio-bridge.mjs [--target gateway] [--url http://127.0.0.1:8766/mcp] [--token <Bearer>]
//   也可用环境变量 GOODSHARE_URL / GOODSHARE_TOKEN / GOODSHARE_BRIDGE_TARGET（优先级低于命令行参数）。
// USB 场景：legacy = adb reverse tcp:8765 tcp:8765；gateway = adb forward tcp:8766 tcp:8766
import { createInterface } from 'node:readline';
import process from 'node:process';

const VERSION = '1.1.0';
const SUPPORTED_PROTOCOL_VERSIONS = ['2024-11-05', '2025-03-26', '2025-06-18'];

function help() {
  console.log(`goodshare-mcp-bridge ${VERSION} — 桌面 stdio MCP 客户端 ↔ 手机「拾贝」MCP 服务桥

用法: node stdio-bridge.mjs [--target gateway|legacy] [--url <u>] [--token <t>]
  --target  legacy = 手机内嵌 HTTP（:8765，X-Api-Key，线上包现行；默认）
            gateway = goodhub 网关（:8766，Bearer 配对 Token，原生版主途径；
                      桥内应答 initialize，工具名带服务前缀 goodshare__*）
  --url    手机端 MCP 端点，默认按 target：
           legacy → \${GOODSHARE_URL:-http://127.0.0.1:8765/mcp}
           gateway → \${GOODSHARE_URL:-http://127.0.0.1:8766/mcp}
  --token  legacy = X-Api-Key（app「MCP 服务」页）；gateway = goodhub 网关配对 Token
           （goodhub「设置 → PC 远程网关」段查看），默认 \${GOODSHARE_TOKEN:-}

MCP 客户端配置示例（Claude Desktop / ZCode，原生版经网关）:
  {
    "mcpServers": {
      "goodshare": {
        "command": "node",
        "args": ["/path/to/stdio-bridge.mjs", "--target", "gateway", "--token", "<网关配对Token>"]
      }
    }
  }`);
}

const argv = process.argv.slice(2);
const flags = {};
for (let i = 0; i < argv.length; i++) {
  const a = argv[i];
  if (a === '--help' || a === '-h') { help(); process.exit(0); }
  if (a === '--version' || a === '-v') { console.log(`goodshare-mcp-bridge ${VERSION}`); process.exit(0); }
  if (a === '--url') flags.url = argv[++i];
  else if (a === '--token') flags.token = argv[++i];
  else if (a === '--target') flags.target = argv[++i];
  else { process.stderr.write(`未知参数: ${a}（--help 查看用法）\n`); process.exit(2); }
}
const TARGET = flags.target || process.env.GOODSHARE_BRIDGE_TARGET || 'legacy';
if (TARGET !== 'gateway' && TARGET !== 'legacy') {
  process.stderr.write(`--target 仅支持 gateway|legacy，收到: ${TARGET}\n`); process.exit(2);
}
const DEFAULT_URL = TARGET === 'gateway' ? 'http://127.0.0.1:8766/mcp' : 'http://127.0.0.1:8765/mcp';
const ENDPOINT = flags.url || process.env.GOODSHARE_URL || DEFAULT_URL;
const TOKEN = flags.token ?? process.env.GOODSHARE_TOKEN ?? '';

let sessionId = null;

// 上游请求超时（P2-3）：sampling 窗口 90s + 余量；SSE 响应头即时返回不受长任务影响
const FETCH_TIMEOUT_MS = 120_000;

async function postUpstream(text) {
  const headers = { 'content-type': 'application/json', 'accept': 'application/json, text/event-stream' };
  if (TOKEN) {
    if (TARGET === 'gateway') headers['authorization'] = `Bearer ${TOKEN}`;
    else headers['x-api-key'] = TOKEN;
  }
  if (TARGET === 'legacy' && sessionId) headers['mcp-session-id'] = sessionId;
  const res = await fetch(ENDPOINT, { method: 'POST', headers, body: text, signal: AbortSignal.timeout(FETCH_TIMEOUT_MS) });
  const sid = res.headers.get('mcp-session-id');
  if (sid) sessionId = sid;
  return res;
}

function parseSse(body) {
  const out = [];
  for (const block of body.split(/\r?\n\r?\n/)) {
    const data = block.split(/\r?\n/).filter((l) => l.startsWith('data:')).map((l) => l.slice(5).trim()).join('\n');
    if (data) out.push(data);
  }
  return out;
}

function reply(obj) {
  process.stdout.write(JSON.stringify(obj) + '\n');
}

/** gateway 窄面本地应答：返回 true = 已本地处理（不再转发上游）。 */
function handleLocally(msg) {
  const { method, id } = msg;
  if (method === 'initialize') {
    const req = msg.params?.protocolVersion;
    const proto = SUPPORTED_PROTOCOL_VERSIONS.includes(req) ? req : '2025-06-18';
    reply({
      jsonrpc: '2.0', id,
      result: {
        protocolVersion: proto,
        capabilities: { tools: {} },
        serverInfo: { name: 'goodshare', version: `${VERSION} (via goodhub gateway)` },
      },
    });
    return true;
  }
  // 通知（无 id）一律吞掉：stdio 侧无需应答，网关窄面也无对应语义。
  if (id === undefined || id === null) return true;
  if (method === 'resources/list') { reply({ jsonrpc: '2.0', id, result: { resources: [] } }); return true; }
  if (method === 'prompts/list') { reply({ jsonrpc: '2.0', id, result: { prompts: [] } }); return true; }
  if (method === 'resources/read' || method === 'prompts/get') {
    reply({
      jsonrpc: '2.0', id,
      error: { code: -32601, message: 'gateway 窄面未纳入 resources/prompts（m-blob 大附件经网关暂不可用，直连 :8765 legacy 通道可用）' },
    });
    return true;
  }
  return false;
}

async function handle(line) {
  let msg;
  try { msg = JSON.parse(line); } catch {
    reply({ jsonrpc: '2.0', id: null, error: { code: -32700, message: 'Parse error' } });
    return;
  }
  if (TARGET === 'gateway' && handleLocally(msg)) return;
  let res;
  try { res = await postUpstream(line); } catch (e) {
    if (msg.id !== undefined && msg.id !== null) {
      reply({ jsonrpc: '2.0', id: msg.id, error: { code: -32603, message: 'Bridge upstream error', data: String(e?.message || e) } });
    }
    return;
  }
  const body = await res.text();
  if (res.status === 202 || body === '') return; // notification：stdio 侧本就无需应答
  const ctype = res.headers.get('content-type') || '';
  let payloads = [];
  if (ctype.includes('text/event-stream')) {
    payloads = parseSse(body);
  } else {
    payloads = [body];
  }
  for (const p of payloads) {
    try { reply(JSON.parse(p)); } catch {
      reply({ jsonrpc: '2.0', id: msg.id ?? null, error: { code: -32603, message: `Upstream HTTP ${res.status}，响应非 JSON-RPC`, data: p.slice(0, 300) } });
    }
  }
}

const queue = [];
let draining = false;
async function drain() {
  if (draining) return;
  draining = true;
  try { while (queue.length) await handle(queue.shift()); } finally { draining = false; }
}

const rl = createInterface({ input: process.stdin, terminal: false });
rl.on('line', (l) => { const t = l.trim(); if (!t) return; queue.push(t); drain(); });
rl.on('close', () => process.exit(0));
