#!/usr/bin/env python3
"""Bends straight pages in a known way:  make_bent.py <out> <seed> <page pictures...>
Then FLAT_DIR=<out> ./gradlew testDebugUnitTest --rerun --tests '*FlattenExport' and score_bent.py <out>."""
import sys, os, cv2, numpy as np
out = sys.argv[1]; seed = int(sys.argv[2]); R = np.random.RandomState(seed); f = open(out + "/truth.txt", "a"); K = np.linspace(0, 1, 13)
for i, p in enumerate(sys.argv[3:]):
    im = cv2.imread(p); h, w = im.shape[:2]; s = 1600 / max(h, w); im = cv2.resize(im, None, fx=s, fy=s, interpolation=cv2.INTER_AREA if s < 1 else cv2.INTER_CUBIC); h, w = im.shape[:2]
    kind = ("fold", "wave", "tilt", "none")[(i + seed) % 4]; side = R.choice(["l", "r"]); u = np.linspace(0, 1, w); d = u if side == "l" else 1 - u
    if kind == "fold": A = R.uniform(.015, .05); k = R.uniform(4, 10); top = A * np.exp(-d * k) - R.uniform(0, .012) * np.sin(np.pi * u); bot = -A * R.uniform(-.6, 1) * np.exp(-d * k) + R.uniform(-.01, .01) * np.sin(np.pi * u)
    elif kind == "wave": a, b, q, r = R.uniform(.006, .02, 2).tolist() + R.uniform(0, 6.3, 2).tolist(); top = a * np.sin(u * R.uniform(3, 7) + q); bot = b * np.sin(u * R.uniform(3, 7) + r)
    elif kind == "tilt": a = R.uniform(-.04, .04); top = a * u; bot = (a + R.uniform(-.01, .01)) * u
    else: top = bot = u * 0
    T = (top * h)[None]; B = (bot * h)[None]; Y = np.arange(h)[:, None]; my = ((Y - T) / (1 + (B - T) / h)).astype(np.float32)
    o = cv2.remap(im, np.tile(np.arange(w, dtype=np.float32), (h, 1)), my, cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE)
    shade = 1 - (.25 * np.exp(-d * 9) if kind == "fold" else 0 * d); o = (o * shade[None, :, None]).clip(0, 255).astype(np.uint8)
    n = f"{kind}_{seed}_{i:02d}" + ("-" + side if kind == "fold" else ""); cv2.imwrite(f"{out}/{n}.ppm", o)
    f.write(n + " " + " ".join(f"{np.interp(k, u, top):.5f}" for k in K) + " | " + " ".join(f"{np.interp(k, u, bot):.5f}" for k in K) + "\n")
