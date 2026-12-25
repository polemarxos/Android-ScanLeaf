#!/usr/bin/env python3
"""Compares the outline found by SamplesExport with the true one (tools/make_messy.py):  score_outline.py <work> [sheet.jpg of the worst] [kind of line, default exact]"""
import sys, cv2, numpy as np
w = sys.argv[1]; kind = sys.argv[3] if len(sys.argv) > 3 else "exact"; T = {l.split()[0]: np.float32(l.split()[1:9]).reshape(4, 2) for l in open(w + "/truth.txt")}; rows = []
def mask(q): m = np.zeros((800, 600), np.uint8); cv2.fillPoly(m, [np.int32(q * [600, 800])], 1); return m
for l in open("app/build/samples-out/log.txt"):
    p = l.split()
    if p[1] != ("whole" if kind == "exact" and p[0].startswith("book") and "--book" in sys.argv else kind) or p[0] not in T: continue
    a = mask(T[p[0]]); q = None if p[4] == "-" else np.float32(p[4:12]).reshape(4, 2); b = mask(q) if q is not None else a * 0
    rows.append(((a & b).sum() / (a | b).sum(), p[0], q, (b & ~a).sum() / a.sum(), (a & (1 - b)).sum() / a.sum()))
v = np.array([r[0] for r in rows]); print(f"{len(v)} photos   right (over 94 %): {(v > .94).sum()}   nearly (over 88 %): {(v > .88).sum()}   wrong: {(v <= .88).sum()}")
if len(sys.argv) > 2 and sys.argv[2].endswith("jpg"):
    o = []
    for r in sorted(rows, key=lambda r: r[0])[:24]:
        i = cv2.resize(cv2.imread(f"{w}/{r[1]}.ppm"), (300, 400), interpolation=cv2.INTER_AREA); cv2.polylines(i, [np.int32(T[r[1]] * [300, 400])], True, (0, 255, 0), 1)
        if r[2] is not None: cv2.polylines(i, [np.int32(r[2] * [300, 400])], True, (0, 0, 255), 2)
        cv2.putText(i, f"{r[1].split('_')[0]} {r[1].split('_')[-1]} {r[0]:.2f}", (4, 14), 0, .45, (255, 255, 255), 1); o.append(i)
    while len(o) % 8: o.append(o[0] * 0)
    cv2.imwrite(sys.argv[2], np.vstack([np.hstack(o[i:i + 8]) for i in range(0, len(o), 8)]))
