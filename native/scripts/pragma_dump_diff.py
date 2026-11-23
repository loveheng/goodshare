#!/usr/bin/env python3
"""T5.2 真机 schema 同构对拍：升级库 vs 新装库 PRAGMA 全结构 dump diff。

对齐 E1 GoodshareSchemaTest.structureByTable 口径（集合级、序无关）：
  - 表清单 = sqlite_schema type='table' AND name NOT LIKE 'sqlite_%' AND != 'android_metadata'
    （android_metadata=框架层附带非契约面；sqlite_% 系统内部表排除）
  - 每表 COL name|type|notnull|dflt_value|pk ＋ IDX name|unique|origin|cols ＋ FK table|from|to|on_delete
  - __user_version__ 特殊键

用法:
  pragma_dump_diff.py dump --package com.zzh.goodshare --out upgrade.dump    # 真机库（adb run-as + 设备 sqlite3）
  pragma_dump_diff.py dump --local path/to/goodshare.db --out golden.dump   # 本地库（含 E1 golden fixture 三腿对拍）
  pragma_dump_diff.py diff upgrade.dump fresh.dump                          # 新装≡升级不变量
  pragma_dump_diff.py diff fresh.dump golden.dump                           # 真机新装 ≡ E1 黄金（加验腿）
"""

import argparse
import subprocess
import sqlite3
import sys

DB_REL = "databases/goodshare.db"

TABLES_SQL = (
    "SELECT name FROM sqlite_schema WHERE type='table' AND name NOT LIKE 'sqlite_%' "
    "AND name != 'android_metadata' ORDER BY name"
)


def adb_query(package: str, sql: str) -> list[str]:
    """经 run-as + 设备侧 sqlite3 执行单条查询（输出按行拆分，'|' 分列）。"""
    cmd = f'run-as {package} sqlite3 {DB_REL} "{sql}"'
    proc = subprocess.run(["adb", "shell", cmd], capture_output=True, text=True, timeout=60)
    if proc.returncode != 0:
        sys.exit(f"adb 查询失败: {proc.stderr.strip() or proc.stdout.strip()}")
    return [line for line in proc.stdout.splitlines() if line.strip()]


def local_query(path: str, sql: str) -> list[str]:
    conn = sqlite3.connect(path)
    try:
        rows = conn.execute(sql).fetchall()
        return ["|".join("" if v is None else str(v) for v in row) for row in rows]
    finally:
        conn.close()


def dump_structure(source, query_fn) -> dict[str, set[str]]:
    """structureByTable 的 Python 镜像：表 → 结构行集合。source = package 或本地路径。"""
    tables = [line.split("|")[0] for line in query_fn(source, TABLES_SQL)]
    result: dict[str, set[str]] = {}
    for t in tables:
        lines: set[str] = set()
        # COL name|type|notnull|dflt_value|pk
        for row in query_fn(source, f"PRAGMA table_info({t})"):
            parts = row.split("|")
            if len(parts) >= 6:
                lines.add(f"COL {parts[1]}|{parts[2]}|{parts[3]}|{parts[4]}|{parts[5]}")
        # IDX name|unique|origin|cols（IDXNAME 中间行并入 IDX，同 E1）
        idx_meta: dict[str, str] = {}
        for row in query_fn(source, f"PRAGMA index_list({t})"):
            parts = row.split("|")
            if len(parts) >= 4:
                idx_meta[parts[1]] = f"{parts[2]}|{parts[3]}"
        for name, meta in idx_meta.items():
            cols = [r.split("|")[-1] for r in query_fn(source, f"PRAGMA index_info({name})")]
            lines.add(f"IDX {name}|{meta}|{','.join(cols)}")
        # FK table|from|to|on_delete（列序 id|seq|table|from|to|on_update|on_delete|match）
        for row in query_fn(source, f"PRAGMA foreign_key_list({t})"):
            parts = row.split("|")
            if len(parts) >= 7:
                lines.add(f"FK {parts[2]}|{parts[3]}|{parts[4]}|{parts[6]}")
        result[t] = lines
    uv = query_fn(source, "PRAGMA user_version")
    result["__user_version__"] = {f"USER_VERSION {uv[0].strip()}"}
    return result


def write_dump(struct: dict[str, set[str]], out_path: str) -> None:
    with open(out_path, "w", encoding="utf-8") as f:
        for t in sorted(struct):
            for line in sorted(struct[t]):
                f.write(f"{t}\t{line}\n")


def diff_dumps(a: dict[str, set[str]], b: dict[str, set[str]], label_a: str, label_b: str) -> bool:
    ok = True
    for t in sorted(set(a) | set(b)):
        sa, sb = a.get(t, set()), b.get(t, set())
        if sa == sb:
            continue
        ok = False
        print(f"[DIFF] {t}:")
        for line in sorted(sa - sb):
            print(f"  - {label_a} 独有: {line}")
        for line in sorted(sb - sa):
            print(f"  + {label_b} 独有: {line}")
    if ok:
        tables = len(a) - 1
        lines = sum(len(v) for v in a.values())
        print(f"IDENTICAL: {tables} 表 / {lines} 条结构行全集合等价（含 user_version）")
    return ok


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    sub = ap.add_subparsers(dest="cmd", required=True)

    p_dump = sub.add_parser("dump")
    p_dump.add_argument("--package", help="真机包名（adb run-as 通道）")
    p_dump.add_argument("--local", help="本地 db 文件（golden fixture 对拍腿）")
    p_dump.add_argument("--out", required=True)

    p_diff = sub.add_parser("diff")
    p_diff.add_argument("a")
    p_diff.add_argument("b")

    args = ap.parse_args()
    if args.cmd == "dump":
        if bool(args.package) == bool(args.local):
            sys.exit("--package 与 --local 二选一")
        if args.package:
            struct = dump_structure(args.package, lambda s, q: adb_query(s, q))
        else:
            struct = dump_structure(args.local, lambda s, q: local_query(s, q))
        write_dump(struct, args.out)
        print(f"dump → {args.out}（{len(struct) - 1} 表 / {sum(len(v) for v in struct.values())} 行）")
    else:
        def load(path):
            struct: dict[str, set[str]] = {}
            with open(path, encoding="utf-8") as f:
                for line in f:
                    line = line.rstrip("\n")
                    if not line:
                        continue
                    t, _, rest = line.partition("\t")
                    struct.setdefault(t, set()).add(rest)
            return struct

        ok = diff_dumps(load(args.a), load(args.b), args.a, args.b)
        sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
