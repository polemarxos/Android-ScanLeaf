#!/usr/bin/env python3
"""Compares app/build/samples-out/log.txt with truth.txt:  score_comics.py <work> [sheet.jpg of the failures]"""
import sys, cv2, numpy as np
w = sys.argv[1]; T = {}; L = {}
for l in open(w + "/truth.txt"): p = l.split(); T[p[0]] = np.float32(p[1:]).reshape(-1, 2)
for l in open("app/build/samples-out/log.txt"):
    p = l.split(); q = np.float32(p[4:]).reshape(4, 2) if p[4] != "-" else None
    L.setdefault(p[0], []).append((p[1], q))
def err(q, t):   # largest corner distance, whatever corner comes first
    if q is None: q = np.float32([[0, 0], [1, 0], [1, 1], [0, 1]])
    return min(np.linalg.norm(np.roll(q, k, 0) - t, axis=1).max() for k in range(4))
bad = {}; sums = {}; outline = []
for n, t in T.items():
    if n not in L: continue
    if n.startswith("page"):
        s = [q for k, q in L[n] if k.startswith("sheet")]
        e = 1 + len(s) if len(s) > 1 else err(s[0] if s else None, t); ok = e < .035; g = "page " + n.split("_")[2]
    else:
        s = [q for k, q in L[n] if k in ("left", "right")]; f = t[4:6]
        # Fold ends against the side both halves share.
        a, b = s; sh = [p for p in a if min(np.linalg.norm(p - r) for r in b) < 1e-3]
        # How far the cut is from the fold, across it, as a part of the width of the whole book (0.015 = 3 mm of 20 cm).
        d = f[1] - f[0]; d = d / np.linalg.norm(d); nrm = np.float32([-d[1], d[0]]); width = abs(((t[1] + t[2]) / 2 - (t[0] + t[3]) / 2) @ nrm)
        ends = sorted(sh, key=lambda p: p @ d) if len(sh) == 2 else None
        e = 9 if ends is None else max(abs((ends[0] - f[0]) @ nrm), abs((ends[1] - f[1]) @ nrm)) / width; ok = e < .015; g = "book " + n.split("_")[1 if "-" in n else 2]
        whole = err(dict(L[n]).get("whole"), t[:4]) if "whole" in dict(L[n]) else 0
        if whole > .035: outline.append(f"{n}({whole:.2f})")
    r = sums.setdefault(g, [0, 0]); r[1] += 1; r[0] += ok
    if not ok: bad[n] = (e, s, t)
for g, r in sums.items(): print(f"{g:12s} {r[0]}/{r[1]}")
print("pages", sum(r[0] for g, r in sums.items() if g[0] == "p"), "/", sum(r[1] for g, r in sums.items() if g[0] == "p"), " books", sum(r[0] for g, r in sums.items() if g[0] == "b"), "/", sum(r[1] for g, r in sums.items() if g[0] == "b"))
v = [(err(dict(L[n]).get("snug"), t[:4]), err(dict(L[n]).get("exact"), t[:4]), n) for n, t in T.items() if n.startswith("page") and n in L]
if v: print("refit pages: corner error %.4f -> %.4f, worse than 3.5 %%: %d -> %d" % (np.mean([a[1] for a in v]), np.mean([a[0] for a in v]), sum(a[1] > .035 for a in v), sum(a[0] > .035 for a in v)), sorted(v, reverse=True)[:3])
print("wrong outline:", len(outline), " ".join(outline))
print("failed:", " ".join(f"{n}({e:.2f})" for n, (e, _, _) in bad.items()))
if len(sys.argv) > 2 and bad:
    o = []
    for n, (e, s, t) in list(bad.items())[:24]:
        im = cv2.imread(f"{w}/{n}.ppm"); im = cv2.resize(im, (330, 440) if im.shape[0] > im.shape[1] else (330, 248), interpolation=cv2.INTER_AREA); wh = [im.shape[1], im.shape[0]]
        cv2.polylines(im, [np.int32(t[:4] * wh)], True, (0, 220, 0), 2)
        for i, q in enumerate(s):
            if q is not None: cv2.polylines(im, [np.int32(q * wh)], True, (0, 0, 255) if i % 2 == 0 else (255, 0, 255), 2)
        c = np.zeros((460, 336, 3), np.uint8); c[16:16 + im.shape[0], :330] = im; cv2.putText(c, n[:44], (2, 12), 0, .38, (255, 255, 255), 1); o.append(c)
    while len(o) % 6: o.append(o[0] * 0)
    cv2.imwrite(sys.argv[2], np.vstack([np.hstack(o[i:i + 6]) for i in range(0, len(o), 6)]), [1, 85])
