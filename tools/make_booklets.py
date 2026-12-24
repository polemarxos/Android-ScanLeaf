#!/usr/bin/env python3
"""Open booklets with white pages and a hardly visible fold, on smooth and on busy tables, with the true corners and fold.
  make_booklets.py <work> [seed] [folder with spread pictures s*.png, fold in the middle]
Adds <name>.ppm and lines in truth.txt, for tools/score_comics.py. Without a folder the pages are made-up text."""
import sys, glob, cv2, numpy as np
out = sys.argv[1]; seed = int(sys.argv[2]) if len(sys.argv) > 2 else 1; R = np.random.RandomState(seed)
real = [cv2.imread(f) for f in sorted(glob.glob(sys.argv[3] + "/s*.png"))] if len(sys.argv) > 3 else []

def text(w=1000, h=1400):
    k = R.randint(6); p = np.full((h, w, 3), 252, np.uint8)
    if k == 0: return p                                            # blank page
    m = R.randint(70, 130); y = R.randint(70, 130)
    while y < h - R.randint(90, 160):
        if k in (2, 3) and R.rand() < .05 and y < h - 620:         # picture
            q = np.clip(R.randn(18, 24, 1) * 60 + 110, 0, 255).astype(np.uint8); q = cv2.resize(q, (w - 2 * m, 430), interpolation=cv2.INTER_CUBIC); p[y:y + 430, m:w - m] = q[..., None] if q.ndim == 2 else q; y += 470; continue
        x = m + (40 if R.rand() < .2 else 0); end = w - m if R.rand() > .2 else m + R.randint(100, w - 2 * m)
        while x < end - 20:
            l = min(R.randint(20, 110), end - x)
            for c in range(x, x + l - 6, 13): cv2.line(p, (c, y + R.randint(-5, 2)), (c + R.randint(0, 9), y + R.randint(6, 12)), (40, 40, 40), 3, cv2.LINE_AA)
            x += l + 12
        y += 29 if R.rand() > .1 else 60
    return p

def spread():
    if real and R.rand() < .8: return cv2.resize(real[R.randint(len(real))], (2000, 1400), interpolation=cv2.INTER_AREA)
    return np.hstack([text(), text()])

def table(kind, w, h):
    n = lambda s, a: cv2.resize(R.randn(h // s + 2, w // s + 2, 1).astype(np.float32), (w, h), interpolation=cv2.INTER_CUBIC)[..., None] * a
    if kind == "carpet": t = np.full((h, w, 3), (70, 88, 128), np.float32) + n(3, 24) + n(7, 16) + n(40, 10)
    elif kind == "cloth":
        t = np.full((h, w, 3), (150, 165, 175), np.float32); s = R.randint(60, 130)
        for i in range(0, w, s): t[:, i:i + s // 3] = (90, 60, 150)
        for i in range(0, h, s): t[i:i + s // 3] = t[i:i + s // 3] * .6 + 30
        t += n(2, 7)
    elif kind == "planks":
        t = np.full((h, w, 3), (95, 140, 185), np.float32) + cv2.resize(R.randn(h // 4, w // 90 + 2, 1).astype(np.float32), (w, h), interpolation=cv2.INTER_LINEAR)[..., None] * 13
        for i in range(R.randint(80, 200), h, 330): t[i:i + 5] *= .45
    elif kind == "dark": t = np.full((h, w, 3), (45, 42, 40), np.float32) + n(2, 4)
    elif kind == "grey": t = np.full((h, w, 3), 168, np.float32) + n(2, 3) + n(200, 6)
    else: t = np.full((h, w, 3), 214, np.float32) + n(2, 2) + n(200, 5)
    return np.clip(t, 0, 255)

truth = open(out + "/truth.txt", "a")
for kind in ("carpet", "cloth", "planks", "dark", "grey", "white"):
    for fold in ("line", "soft", "none", "deep"):
        for side in (0, 1):
            pg = spread().astype(np.float32); h, w = pg.shape[:2]; x = np.arange(w, dtype=np.float32); d = (x - w / 2) / w
            # Light on the paper: slopes, a step between the pages, a faint line, a soft dip.
            shade = 1 - R.uniform(0, .10) * np.abs(d) * 2 - (d > 0) * R.uniform(-.05, .06)
            if fold in ("line", "deep"): shade -= R.uniform(.05, .13) * np.exp(-(d / .0016) ** 2) * (2.6 if fold == "deep" else 1)
            if fold in ("soft", "line", "deep"): shade -= R.uniform(.03, .09) * np.exp(-np.abs(d) / R.uniform(.012, .03)) * (3 if fold == "deep" else 1)
            breaks = np.clip(cv2.resize(R.uniform(-.2, 1.6, (9, 1)).astype(np.float32), (1, h)), 0, 1) if fold == "line" else 1
            pg = np.clip(pg, 1, 250) * (1 - (1 - shade)[None, :, None] * (breaks[..., None] if fold == "line" else 1)) * np.float32((R.uniform(.86, 1), R.uniform(.93, 1), 1))
            # The paper bows: both long edges run in a curve on each page and meet lower at the fold.
            u = np.abs(d) * 2; A, B = R.uniform(4, 30), R.uniform(0, 22); pad = 70
            bow = A * np.exp(-u * R.uniform(5, 12)) - B * np.sin(np.pi * u)
            big = cv2.copyMakeBorder(np.clip(pg, 1, 255), pad, pad, 0, 0, cv2.BORDER_CONSTANT, value=(0, 0, 0)); H = h + 2 * pad
            # Seen from above the bow is not the same at the bottom, and one page looks up to 12% wider than the other.
            low = R.uniform(-1, 1); v = (np.arange(H, dtype=np.float32)[:, None] - pad) / h; my = np.arange(H, dtype=np.float32)[:, None] - bow[None, :].astype(np.float32) * (1 - v + low * v)
            at = R.uniform(.47, .53); mx = np.where(x < at * w, x * .5 / at, w / 2 + (x - at * w) * .5 / (1 - at)).astype(np.float32); my = my[:, np.clip(mx, 0, w - 1).astype(int)]
            big = cv2.remap(big, np.tile(mx, (H, 1)), my, cv2.INTER_LINEAR)
            land = R.rand() < .4; PW, PH = (2000, 1500) if land else (1500, 2000)
            s = min(PW * R.uniform(.80, .95) / w, PH * .9 / H); bw, bh = w * s, H * s; ox = (PW - bw) / 2 + R.uniform(-1, 1) * min(.05 * PW, (PW - bw) / 2 * .8); oy = (PH - bh) / 2 + R.uniform(-.08, .08) * PH * (0 if land else 1)
            r = np.deg2rad(R.uniform(-4, 4)); c = np.float32([ox + bw / 2, oy + bh / 2]); q = np.float32([[ox, oy], [ox + bw, oy], [ox + bw, oy + bh], [ox, oy + bh]]) + R.uniform(-.014, .014, (4, 2)).astype(np.float32) * PW
            q = (q - c) @ np.float32([[np.cos(r), np.sin(r)], [-np.sin(r), np.cos(r)]]) + c
            M = cv2.getPerspectiveTransform(np.float32([[0, 0], [w, 0], [w, H], [0, H]]), q.astype(np.float32)); wp = cv2.warpPerspective(big, M, (PW, PH), flags=cv2.INTER_AREA)
            m = cv2.morphologyEx((wp.max(2) > 0).astype(np.uint8) * 255, cv2.MORPH_CLOSE, np.ones((7, 7))); t = table(kind, PW, PH)
            im = np.where(m[..., None] > 127, wp, t * (1 - cv2.GaussianBlur(m, (0, 0), 9)[..., None] / 255. * .35))
            yy, xx = np.mgrid[0:PH, 0:PW].astype(np.float32); a = R.rand() * 6.28; im = im * (1 - .24 * ((xx / PW - .5) * np.cos(a) + (yy / PH - .5) * np.sin(a) + .5))[..., None]
            if R.rand() < .5: im *= (1 - .25 * np.exp(-(((xx - R.rand() * PW) / (PW * .28)) ** 2 + ((yy - PH) / (PH * .4)) ** 2)))[..., None]
            im = cv2.GaussianBlur(np.clip(im * 1.0 + R.randn(PH, PW, 1) * 3, 0, 255).astype(np.uint8), (0, 0), .9)
            ends = bow[[0, -1]]; f = bow[w // 2]
            pts = cv2.perspectiveTransform(np.float32([[[0, pad + ends[0]], [w, pad + ends[1]], [w, pad + h + low * ends[1]], [0, pad + h + low * ends[0]], [at * w, pad + f], [at * w, pad + h + low * f]]]), M)[0] / [PW, PH]
            if side: im = cv2.rotate(im, cv2.ROTATE_90_CLOCKWISE); pts = np.stack([1 - pts[:, 1], pts[:, 0]], 1)
            name = f"book_{kind}-{fold}_{'side' if side else 'up'}_{seed}"; cv2.imwrite(f"{out}/{name}.ppm", im); truth.write(name + " " + " ".join(f"{v:.4f}" for v in pts.ravel()) + "\n")
