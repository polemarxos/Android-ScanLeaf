#!/usr/bin/env python3
"""Invented comic pages and open books on tables, with the true corners and fold, to measure page finding.
  make_comics.py <table photos folder> <work> [seed] [offset]     adds <name>.ppm and lines in truth.txt
Names: page_* one page, book_* an open book (spine across the long side; _side = phone turned)."""
import sys, cv2, numpy as np
src, out = sys.argv[1:3]
R = np.random.RandomState(int(sys.argv[3]) if len(sys.argv) > 3 else 5)
OFF = float(sys.argv[4]) if len(sys.argv) > 4 else .03   # how far the fold is from the middle of the photo

def art(w, h, dark=False):
    base = R.randint(0, 45, 3) if dark else R.randint(60, 235, 3)
    im = np.full((h, w, 3), base, np.uint8)
    for _ in range(R.randint(3, 8)):
        c = [int(v) for v in (R.randint(0, 70, 3) if dark else R.randint(20, 255, 3))]
        k = R.randint(3); p = (R.randint(w), R.randint(h))
        if k == 0: cv2.circle(im, p, R.randint(20, max(21, min(w, h) // 2)), c, -1, cv2.LINE_AA); cv2.circle(im, p, R.randint(20, max(21, min(w, h) // 2)), (10, 10, 10), 4, cv2.LINE_AA)
        elif k == 1: cv2.fillPoly(im, [np.int32([[R.randint(w), R.randint(h)] for _ in range(4)])], c, cv2.LINE_AA)
        else: cv2.line(im, p, (R.randint(w), R.randint(h)), (10, 10, 10), R.randint(3, 14), cv2.LINE_AA)
    if R.rand() < .7:
        c = (R.randint(w), R.randint(h)); cv2.ellipse(im, c, (max(40, w // 4), max(26, h // 9)), 0, 0, 360, (250, 250, 250), -1, cv2.LINE_AA); cv2.ellipse(im, c, (max(40, w // 4), max(26, h // 9)), 0, 0, 360, (0, 0, 0), 3, cv2.LINE_AA)
        for i in range(3): cv2.line(im, (c[0] - w // 7, c[1] - 14 + i * 13), (c[0] + w // 7, c[1] - 14 + i * 13), (20, 20, 20), 4)
    return im

def page(kind, w=1100, h=1700):
    paper = {"old": (205, 226, 236)}.get(kind, (238, 243, 245))
    p = np.full((h, w, 3), paper, np.uint8)
    if kind == "text":            # text with one black box
        for y in range(130, h - 130, 34):
            x = 110
            while x < w - 160: l = R.randint(30, 120); cv2.line(p, (x, y), (min(x + l, w - 110), y), (60, 60, 60), 9); x += l + 22
        y = R.randint(250, 900); x = R.randint(110, 350); cv2.rectangle(p, (x, y), (x + R.randint(380, 600), y + R.randint(300, 620)), (18, 18, 18), -1)
        return p
    if kind == "bleed": return np.clip(art(w, h).astype(int), 0, 255).astype(np.uint8)
    if kind == "black": p[:] = (14, 14, 16)
    m, g = 70, 22; y = m
    rows = R.randint(2, 5); hs = np.full(rows, (h - 2 * m - g * (rows - 1)) // rows)
    for r in range(rows):
        n = R.randint(1, 4); x = m; cw = (w - 2 * m - g * (n - 1)) // n
        for c in range(n):
            a = art(cw, hs[r], R.rand() < (.75 if kind in ("dark", "black") else .2)); cv2.rectangle(a, (0, 0), (cw - 1, hs[r] - 1), (8, 8, 8), 9); p[y:y + hs[r], x:x + cw] = a; x += cw + g
        y += hs[r] + g
    return p

def tables():
    T = {}
    for n, f, x, y, w, h in (("wood", "desk", .62, .02, .35, .1), ("dark", "receipt", .02, .02, .9, .2), ("light", "dollar_bill", .02, .02, .9, .25)):
        im = cv2.imread(f"{src}/{f}.ppm"); H, W = im.shape[:2]; T[n] = cv2.resize(im[int(y * H):int((y + h) * H), int(x * W):int((x + w) * W)], (2600, 2600))
    T["white"] = cv2.convertScaleAbs(np.full((2600, 2600, 3), 205, np.uint8) + (R.randn(2600, 2600, 1) * 3).astype(np.int8).astype(np.uint8) * 0)
    return T

def light(im):
    h, w = im.shape[:2]; yy, xx = np.mgrid[0:h, 0:w].astype(np.float32); a = R.rand() * 6.28
    g = 1 - .28 * ((xx / w - .5) * np.cos(a) + (yy / h - .5) * np.sin(a) + .5)
    if R.rand() < .5: g *= 1 - .3 * np.exp(-(((xx - R.rand() * w) / (w * .3)) ** 2 + ((yy - h) / (h * .4)) ** 2))
    o = im * g[..., None] + R.randn(h, w, 1) * 4
    return cv2.GaussianBlur(np.clip(o, 0, 255).astype(np.uint8), (0, 0), 1.1)

def place(bg, pg, d):
    h, w = pg.shape[:2]; H, W = bg.shape[:2]
    M = cv2.getPerspectiveTransform(np.float32([[0, 0], [w, 0], [w, h], [0, h]]), np.float32(d))
    m = cv2.warpPerspective(np.full((h, w), 255, np.uint8), M, (W, H)); sh = cv2.GaussianBlur(m, (0, 0), 14) // 3
    return np.where(m[..., None] > 127, cv2.warpPerspective(pg, M, (W, H), flags=cv2.INTER_AREA), (bg * (1 - sh[..., None] / 255.)).astype(np.uint8)), M

T = tables(); truth = open(out + "/truth.txt", "a"); W, H = 1500, 2000
for t in T:
    for k in ("text", "white", "white", "dark", "old", "bleed", "black"):
        for fill in (.78, .97):
            pg = page(k); s = min(W * fill / 1100, H * fill / 1700); w, h = 1100 * s, 1700 * s; x, y = (W - w) / 2, (H - h) / 2
            j = R.uniform(-.035, .035, (4, 2)) * W * (1 if fill < .9 else .25)
            d = np.float32([[x, y], [x + w, y], [x + w, y + h], [x, y + h]]) + j.astype(np.float32)
            im, _ = place(T[t][:H, :W].copy(), pg, d); n = f"page_{t}_{k}{'' if fill < .9 else '_close'}_{R.randint(100, 999)}"
            cv2.imwrite(f"{out}/{n}.ppm", light(im)); truth.write(n + " " + " ".join(f"{v:.4f}" for v in (d / [W, H]).ravel()) + "\n")
for t in T:
    for k in ("text", "white", "dark", "old", "bleed", "black"):
        for side in (0, 1):
            a, b = page(k), page(k if R.rand() < .6 else "white"); pg = np.hstack([a, b]).astype(np.float32); h, w = pg.shape[:2]
            # Curl: near the spine the paper rises and turns away, so it is lit less and drawn narrower.
            u = np.abs(np.arange(w) - w / 2) / (w / 2); dark = 1 - .62 * np.exp(-u * 26) - .12 * np.exp(-u * 7); pg *= dark[None, :, None]
            lift = 46 * np.exp(-u * 9) * R.uniform(.4, 1.2); mx, my = np.meshgrid(np.arange(w, dtype=np.float32), np.arange(h, dtype=np.float32))
            pad = cv2.copyMakeBorder(np.clip(pg, 1, 255).astype(np.uint8), 60, 60, 0, 0, cv2.BORDER_CONSTANT, value=(0, 0, 0)); my2 = np.arange(h + 120, dtype=np.float32)[:, None] - lift[None, :].astype(np.float32) * 1.0
            pg = cv2.remap(pad, np.tile(np.arange(w, dtype=np.float32), (h + 120, 1)), my2, cv2.INTER_LINEAR)
            BW, BH = (2000, 1500); s = BW * .86 / w; x = (BW - w * s) / 2 + R.uniform(-OFF, OFF) * BW; y = (BH - (h + 120) * s) / 2
            d = np.float32([[x, y], [x + w * s, y], [x + w * s, y + (h + 120) * s], [x, y + (h + 120) * s]]) + R.uniform(-24, 24, (4, 2)).astype(np.float32)
            M = cv2.getPerspectiveTransform(np.float32([[0, 0], [w, 0], [w, h + 120], [0, h + 120]]), d); bg = T[t][:BH, :BW].copy()
            wp = cv2.warpPerspective(pg, M, (BW, BH), flags=cv2.INTER_AREA); m = wp.max(2) > 0; m = cv2.morphologyEx(m.astype(np.uint8) * 255, cv2.MORPH_CLOSE, np.ones((9, 9))); sh = cv2.GaussianBlur(m, (0, 0), 14) // 3
            im = np.where(m[..., None] > 127, wp, (bg * (1 - sh[..., None] / 255.)).astype(np.uint8))
            pts = np.float32([[[0, 60], [w, 60], [w, h + 60], [0, h + 60], [w / 2, 60], [w / 2, h + 60]]]); q = cv2.perspectiveTransform(pts, M)[0] / [BW, BH]
            im = light(im)
            if side: im = cv2.rotate(im, cv2.ROTATE_90_CLOCKWISE); q = np.stack([1 - q[:, 1], q[:, 0]], 1)
            n = f"book_{t}_{k}{'_side' if side else ''}_{R.randint(100, 999)}"; cv2.imwrite(f"{out}/{n}.ppm", im); truth.write(n + " " + " ".join(f"{v:.4f}" for v in q.ravel()) + "\n")
