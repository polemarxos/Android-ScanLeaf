#!/usr/bin/env python3
"""Checks the scanning engine on real photos.
  samples.py prepare <photos> <work>   photos → .ppm for the test
  samples.py sheet <work> <out.jpg>    found edges + every filter, side by side
Between the two: SAMPLES_DIR=<work> ./gradlew testDebugUnitTest --tests '*SamplesExport'
"""
import glob, os, sys
import cv2
import numpy as np

cmd, a, b = sys.argv[1:4]
if cmd == "prepare":
    os.makedirs(b, exist_ok=True)
    for f in sorted(glob.glob(a + "/*")):
        im = cv2.imread(f)
        if im is None: continue
        s = min(1, 3200 / max(im.shape[:2]))
        cv2.imwrite(f"{b}/{os.path.splitext(os.path.basename(f))[0]}.ppm", cv2.resize(im, None, fx=s, fy=s, interpolation=cv2.INTER_AREA))
else:
    out = "app/build/samples-out"
    quads = {}
    for l in open(out + "/log.txt"):
        p = l.split(); print(l.strip())
        if p[4] != "-": quads.setdefault(p[0], {})[p[1]] = np.array(p[4:], float).reshape(4, 2)
    def fit(im, h=420, w=330):
        s = min(h / im.shape[0], w / im.shape[1]); im = cv2.resize(im, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
        c = np.full((h, w, 3), 90, np.uint8); c[:im.shape[0], :im.shape[1]] = im; return c
    rows = []
    for f in sorted(glob.glob(a + "/*.ppm")):
        n = os.path.splitext(os.path.basename(f))[0]
        im = cv2.imread(f); s = 700 / max(im.shape[:2]); im = cv2.resize(im, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
        for k, c in (("quick", (0, 160, 255)), ("exact", (0, 230, 0))):
            if k in quads.get(n, {}): cv2.polylines(im, [np.int32(quads[n][k] * [im.shape[1], im.shape[0]])], True, c, 3, cv2.LINE_AA)
        rows.append(np.hstack([fit(im)] + [fit(cv2.imread(f"{out}/{n}-{i}.ppm")) for i in range(1, 6)]))
    cv2.imwrite(b, np.vstack(rows), [1, 85])
