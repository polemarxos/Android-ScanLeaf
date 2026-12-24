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
bad = {}; sums = {}
for n, t in T.items():
    if n not in L: continue
    if n.startswith("page"):
        s = [q for k, q in L[n] if k.startswith("sheet")]
        e = 1 + len(s) if len(s) > 1 else err(s[0] if s else None, t); ok = e < .035; g = "page " + n.split("_")[2]
    else:
        s = [q for k, q in L[n] if k in ("left", "right")]; f = t[4:6]
        # Fold ends against the side both halves share.
        a, b = s; sh = [p for p in a if min(np.linalg.norm(p - r) for r in b) < 1e-3]
        e = 9 if len(sh) < 2 else min(max(np.linalg.norm(sh[0] - f[0]), np.linalg.norm(sh[1] - f[1])), max(np.linalg.norm(sh[1] - f[0]), np.linalg.norm(sh[0] - f[1]))); ok = e < .04; g = "book " + n.split("_")[2]
    r = sums.setdefault(g, [0, 0]); r[1] += 1; r[0] += ok
    if not ok: bad[n] = (e, s, t)
for g, r in sums.items(): print(f"{g:12s} {r[0]}/{r[1]}")
print("pages", sum(r[0] for g, r in sums.items() if g[0] == "p"), "/", sum(r[1] for g, r in sums.items() if g[0] == "p"), " books", sum(r[0] for g, r in sums.items() if g[0] == "b"), "/", sum(r[1] for g, r in sums.items() if g[0] == "b"))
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
