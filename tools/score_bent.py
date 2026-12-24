#!/usr/bin/env python3
"""How far lines still go up and down after straightening, in thousandths of the page height:  score_bent.py <folder>"""
import sys, numpy as np
r = lambda s: np.float32([a.split() for a in s.split("|")]) * 1000
T = {l.split(" ", 1)[0]: r(l.split(" ", 1)[1]) for l in open(sys.argv[1] + "/truth.txt")}; S = {}
wave = lambda c: max(np.ptp((c[0] * (1 - v) + c[1] * v)[1:-1]) for v in (.1, .5, .9))
for l in open("app/build/flat-out/log.txt"):
    n, ms, c = l.strip().split(" ", 2)
    if n not in T: print(n, ms, "ms", "straight" if c == "-" else "size %.1f" % wave(r(c))); continue
    a = wave(T[n]); b = wave(T[n] - (0 if c == "-" else r(c))); S.setdefault(n.split("_")[0], []).append((a, b)); print(f"{n:16s} {ms:>4s} ms  bent {a:5.1f}  left {b:5.1f}{'  untouched' if c == '-' else ''}{'  <<<' if b > max(4, a * .3) else ''}")
for k, v in S.items(): v = np.array(v); print(f"{k:6s} {len(v)} pages  bent {v[:,0].mean():.1f} -> left {v[:,1].mean():.1f}, worst {v[:,1].max():.1f}")
