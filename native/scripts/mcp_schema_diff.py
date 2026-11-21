#!/usr/bin/env python3
"""T3.7 对照法 #10：Dart toolSchemas() ↔ Kotlin toolSchemas() 逐字段机械 diff。
预期漂移两类 = batch_items description（T3.1 裁决「修对齐实然 32 op」）+ `_meta` 键（T3.11 原生增量：
_meta.goodhub.visibility=shared 对齐 goodhub F1.9 海关，Dart face 无此字段，44 工具统一），其余零漂移为过。"""
import json
import sys

DART = json.load(open('/home/zzh/app/goodshare/build/mcp_schema_dump_dart.json'))
KT = json.load(open('/home/zzh/app/goodshare/native/core/build/mcp_schema_dump_kt.json'))

def index(items):
    return {it['name']: it for it in items}

def norm(v):
    """规范化（Dart LinkedHashMap ↔ Kotlin LinkedHashMap 序一致；数值跨形归一）"""
    if isinstance(v, dict):
        return {k: norm(x) for k, x in v.items()}
    if isinstance(v, list):
        return [norm(x) for x in v]
    if isinstance(v, bool):
        return v
    if isinstance(v, (int, float)):
        return float(v)
    return v

dart_i, kt_i = index(DART), index(KT)
drifts = []

# ① 清单对数与名单
names_d, names_k = sorted(dart_i), sorted(kt_i)
if names_d != names_k:
    drifts.append(('清单', '工具名单不一致', set(names_d) ^ set(names_k)))
print(f'对数: Dart={len(DART)} Kotlin={len(KT)}')

# ② 逐工具逐字段
common = sorted(set(names_d) & set(names_k))
for name in common:
    d, k = norm(dart_i[name]), norm(kt_i[name])
    # description
    if d.get('description') != k.get('description'):
        drifts.append((name, 'description', 'Dart≠Kotlin'))
    # inputSchema 深比对
    if d.get('inputSchema') != k.get('inputSchema'):
        dd, kk = d.get('inputSchema', {}), k.get('inputSchema', {})
        # 细化：逐键找差异
        keys = set(dd) | set(kk)
        for key in keys:
            if dd.get(key) != kk.get(key):
                drifts.append((name, f'inputSchema.{key}', f'Dart={json.dumps(dd.get(key), ensure_ascii=False)[:120]} | Kotlin={json.dumps(kk.get(key), ensure_ascii=False)[:120]}'))
    # annotations
    da, ka = d.get('annotations', {}), k.get('annotations', {})
    if da.get('readOnlyHint') != ka.get('readOnlyHint'):
        drifts.append((name, 'annotations.readOnlyHint', f'Dart={da.get("readOnlyHint")} Kotlin={ka.get("readOnlyHint")}'))
    # 其余顶层键
    top = (set(d) | set(k)) - {'description', 'inputSchema', 'annotations', 'name'}
    for key in top:
        if d.get(key) != k.get(key):
            drifts.append((name, key, '顶层键漂移'))

# ③ 漂移分类：预期裁决项 vs 意外漂移
EXPECTED = {('batch_items', 'description')}
# T3.11（2026-11-21）：_meta.goodhub.visibility=shared = 原生增量（goodhub F1.9 海关对齐，
# Dart face 无此字段），全工具预期漂移（语义注记见 ToolSchemas.kt toolSchemas()）。
EXPECTED_FIELDS = {'_meta'}
unexpected = [x for x in drifts
              if x[1].split('.')[0] not in EXPECTED_FIELDS
              and (x[0], x[1].split('.')[0]) not in EXPECTED
              and (x[0], x[1]) not in EXPECTED]
expected_hits = [x for x in drifts if x not in unexpected]

print(f'\n漂移总数={len(drifts)}  预期裁决项命中={len(expected_hits)}  意外漂移={len(unexpected)}')
for n, f_, d_ in expected_hits:
    print(f'  [预期] {n}.{f_}')
for n, f_, d_ in unexpected:
    print(f'  [意外] {n}.{f_}: {d_}')

if unexpected:
    sys.exit(1)
print('\nPASS: 意外漂移=0（预期差异=T3.1 裁决项 batch_items.description + T3.11 原生增量 _meta 键）')
