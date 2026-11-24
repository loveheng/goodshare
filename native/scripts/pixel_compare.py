#!/usr/bin/env python3
"""T4.3b3/T4.17 像素对拍（评估 §9 分区域判据）。

介质口径：
- 基线帧 = Flutter RepaintBoundary 内容面（11-21 采集）：帧=[0,2716)，帧顶=物理 0
  （线上包 uiautomator 三锚实证：搜索 239/tab 2576/口号 379 与基线帧内全重合）
- native 帧 = PixelCopy(app window) 裁 statusBar 现态（141px）：帧=[141,2800)
- 交集对拍 = 基线[141:, :] vs native[:2575, :]（物理 [141,2716)）

判据（评估 §9）：
- 图形区：差异像素占比 ≤0.5%（阈值 th=30 全通道差和）+ 抗锯齿掩膜（边缘梯度带豁免）
- 文字区：禁像素比对——本轮输出参考 diff 值，正式断言=uiautomator 语义树/真机走查
"""
import argparse, json, os, sys
import numpy as np
from PIL import Image

TH = 30  # 每像素差异阈值（全通道绝对差和）

def load(path):
    return np.asarray(Image.open(path).convert("RGB")).astype(np.int16)

def edge_mask(img):
    """抗锯齿掩膜：3x3 梯度和 > 阈值的像素=边缘带（渲染差高发区）豁免。"""
    g = np.abs(np.diff(img.astype(np.int32), axis=0)).sum(axis=2)
    g2 = np.abs(np.diff(img.astype(np.int32), axis=1)).sum(axis=2)
    grad = np.zeros(img.shape[:2], dtype=np.int32)
    grad[:g.shape[0], :g.shape[1]] = g[:grad.shape[0], :grad.shape[1]]
    grad[:, :g2.shape[1]] += g2[:grad.shape[0], :g2.shape[1]]
    return grad > 90

def compare(base_path, native_path, label):
    b = load(base_path); n = load(native_path)
    r = {"pair": label, "base_size": list(b.shape[:2]), "native_size": list(n.shape[:2])}
    if b.shape[1] != n.shape[1]:
        r["error"] = f"宽度不匹配 {b.shape[1]} vs {n.shape[1]}"; return r
    if b.shape == n.shape:
        # 同介质同尺寸（native 基线期，2026-11-23 重采）：两侧均为 PixelCopy 裁 statusBar 帧，直拍
        bb, nn = b, n
        r["offset"] = 0
    else:
        # legacy 口径（Flutter 基线 vs native 帧）：基线帧顶=物理0、帧底=2716；native 帧=[141,2800)
        # 交集=[141,2716)：base 裁顶 141、native 裁底 84
        base_off = 141
        nat_trim = 2800 - 2716
        bb = b[base_off:, :]
        nn = n[:n.shape[0] - nat_trim, :]
        r["offset"] = base_off
    if bb.shape[0] != nn.shape[0] or bb.shape[1] != nn.shape[1]:
        r["error"] = f"交集尺寸不匹配 {bb.shape} vs {nn.shape}"; return r
    diffmap = np.abs(bb - nn).sum(axis=2)
    diffpix = diffmap > TH
    total = diffpix.size
    emask = edge_mask(bb) | edge_mask(nn)
    # 文字带检测（§9：文字区禁像素比对）：双帧行灰度 std 联合判定，文字行带±8px 缓冲剔除
    def text_bands(img):
        g = img.mean(axis=2)
        stds = np.array([g[y, 100:1172].std() for y in range(g.shape[0])])
        return stds > 12
    tb = text_bands(bb) | text_bands(nn)
    tb_d = np.convolve(tb.astype(int), np.ones(17), mode="same") > 0  # ±8px 缓冲
    tmask = np.repeat(tb_d[:, None], bb.shape[1], axis=1)
    # 图形区判定 = 文字带剔除 + 边缘掩膜豁免
    graphic_diff = diffpix & ~emask & ~tmask
    graphic_area = total - int(tmask.sum())
    r["diff_pct_raw"] = float(round(100.0 * diffpix.mean(), 4))
    r["diff_pct_graphic"] = float(round(100.0 * graphic_diff.sum() / max(graphic_area, 1), 4))
    r["text_band_pct"] = float(round(100.0 * tmask.mean(), 4))
    r["edge_band_pct"] = float(round(100.0 * emask.mean(), 4))
    r["graphic_pass"] = bool(r["diff_pct_graphic"] <= 0.5)
    # 行剖面：差异集中行（定位漂移面）
    rowcnt = graphic_diff.sum(axis=1)
    hot = [(int(y), int(c)) for y, c in enumerate(rowcnt) if c > total / b.shape[1] * 0.3]
    r["hot_rows_sample"] = hot[:8]
    return r

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--baseline-dir", default="native/baseline")
    ap.add_argument("--native-dir", required=True)
    ap.add_argument("--out", default=None)
    args = ap.parse_args()
    manifest = [json.loads(l) for l in open(os.path.join(args.baseline_dir, "manifest.jsonl")) if l.strip()]
    results = []
    for m in manifest:
        nid = m["id"]
        npath = os.path.join(args.native_dir, f"{nid}.png")
        bpath = os.path.join(args.baseline_dir, m["frame"])
        if not os.path.exists(npath):
            results.append({"pair": nid, "error": "native 帧缺失"}); continue
        results.append(compare(bpath, npath, nid))
    for r in results:
        print(json.dumps(r, ensure_ascii=False))
    if args.out:
        json.dump(results, open(args.out, "w"), ensure_ascii=False, indent=1)

if __name__ == "__main__":
    main()
