#!/usr/bin/env python3
"""Open comics with dark or coloured pages on light, fluffy cloth, bent, thick, with the leaves below fanned out at the sides and pages of different height, true corners and fold.
  make_dark.py <work> [seed] [folder with page pictures]      adds <name>.ppm, <name>.png (0 table, 1 left page, 2 right page, 3 leaves below) and lines in truth.txt, for tools/score_pages.py"""
import sys, glob, cv2, numpy as np
out = sys.argv[1]; seed = int(sys.argv[2]) if len(sys.argv) > 2 else 1; R = np.random.RandomState(seed)
real = [cv2.imread(f) for f in sorted(glob.glob(sys.argv[3] + "/*.png"))] if len(sys.argv) > 3 else []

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

def light(im):
    h, w = im.shape[:2]; yy, xx = np.mgrid[0:h, 0:w].astype(np.float32); a = R.rand() * 6.28
    g = 1 - .28 * ((xx / w - .5) * np.cos(a) + (yy / h - .5) * np.sin(a) + .5)
    if R.rand() < .5: g *= 1 - .3 * np.exp(-(((xx - R.rand() * w) / (w * .3)) ** 2 + ((yy - h) / (h * .4)) ** 2))
    o = im * g[..., None] + R.randn(h, w, 1) * 4
    return cv2.GaussianBlur(np.clip(o, 0, 255).astype(np.uint8), (0, 0), 1.1)


def cloth(kind, w, h):
    n = lambda s, a: cv2.resize(R.randn(h // s + 2, w // s + 2, 1).astype(np.float32), (w, h), interpolation=cv2.INTER_CUBIC)[..., None] * a
    t = np.full((h, w, 3), {"fluffy": (175, 196, 214), "beige": (160, 185, 200), "grey": (170, 172, 172), "brown": (70, 100, 140)}[kind], np.float32)
    return np.clip(t + (n(5, 15) + n(12, 14) + n(60, 9) if kind == "fluffy" else n(2, 5) + n(90, 7)), 0, 255)

def leaf(k):
    if k == "real" and real: return cv2.resize(real[R.randint(len(real))], (1100, 1700), interpolation=cv2.INTER_AREA)
    return page("black" if k == "real" else k)

truth = open(out + "/truth.txt", "a")
for t in ("fluffy", "beige", "grey", "brown"):
    for k in ("black", "real", "bleed", "dark", "white"):
        for side in (0, 1):
            pg = np.hstack([leaf(k), leaf(k if R.rand() < .6 else "black")]).astype(np.float32); h, w = pg.shape[:2]; pile = R.randint(0, 60, 2); pile[R.randint(2)] += R.choice([0, 0, 60, 110])
            # The leaves below stick out at both sides as thin stripes.
            def stripes(n):
                a = np.full((h, max(1, n), 3), 30, np.float32); x = 0
                while x < n: l = R.randint(2, 9); a[:, x:x + l] = R.randint(10, 235); x += l
                return a * (.75 + .25 * cv2.resize(R.rand(12, 1).astype(np.float32), (1, h)))[..., None]
            # Leaves that lie further out show a strip of their own picture.
            def fan(n):
                a = stripes(n)
                if n > 60: a[:, 40:] = leaf("bleed")[:, :n - 40]
                return a
            lab = np.hstack([np.full((h, pile[0]), 3, np.uint8), np.full((h, w // 2), 1, np.uint8), np.full((h, w - w // 2), 2, np.uint8), np.full((h, pile[1]), 3, np.uint8)])
            left = fan(pile[0])[:, ::-1]; right = fan(pile[1])
            pg = np.hstack([left[:, :pile[0]], pg, right[:, :pile[1]]]); W0 = pg.shape[1]; mid = pile[0] + w / 2
            d = np.abs(np.arange(W0) - mid) / (w / 2); pg *= (1 - R.uniform(.2, .6) * np.exp(-d * 24) - .12 * np.exp(-d * 6))[None, :, None]
            A, B, C = R.uniform(10, 85), R.uniform(0, 30), R.uniform(-.5, 1); bow = (A * np.exp(-d * 8) - B * np.sin(np.pi * np.clip(d, 0, 1))).astype(np.float32); tilt = R.uniform(-45, 45); bow = bow + (np.where(np.arange(W0) > mid, d, 0) * tilt).astype(np.float32); pad = 170; H0 = h + 2 * pad
            v = (np.arange(H0, dtype=np.float32)[:, None] - pad) / h; my = np.arange(H0, dtype=np.float32)[:, None] - bow[None] * (1 - v + C * v)
            big = cv2.remap(cv2.copyMakeBorder(np.clip(pg, 1, 255), pad, pad, 0, 0, cv2.BORDER_CONSTANT, value=(0, 0, 0)), np.tile(np.arange(W0, dtype=np.float32), (H0, 1)), my, cv2.INTER_LINEAR)
            PW, PH = 2000, 1500; s = min(PW * R.uniform(.84, .98) / W0, PH * .97 / h); x = (PW - W0 * s) / 2 + R.uniform(-.02, .02) * PW; y = (PH - H0 * s) / 2
            c = np.float32([[x, y], [x + W0 * s, y], [x + W0 * s, y + H0 * s], [x, y + H0 * s]]) + R.uniform(-22, 22, (4, 2)).astype(np.float32)
            M = cv2.getPerspectiveTransform(np.float32([[0, 0], [W0, 0], [W0, H0], [0, H0]]), c); wp = cv2.warpPerspective(big, M, (PW, PH), flags=cv2.INTER_AREA); m = cv2.morphologyEx((wp.max(2) > 0).astype(np.uint8) * 255, cv2.MORPH_CLOSE, np.ones((7, 7)))
            im = light(np.where(m[..., None] > 127, wp, cloth(t, PW, PH) * (1 - cv2.GaussianBlur(m, (0, 0), 12)[..., None] / 255. * .4)))
            L = cv2.remap(cv2.copyMakeBorder(lab, pad, pad, 0, 0, cv2.BORDER_CONSTANT, value=0), np.tile(np.arange(W0, dtype=np.float32), (H0, 1)), my, cv2.INTER_NEAREST); L = cv2.warpPerspective(L, M, (PW, PH), flags=cv2.INTER_NEAREST)
            if side: L = cv2.rotate(L, cv2.ROTATE_90_CLOCKWISE)
            e0, e1, f = bow[pile[0]], bow[pile[0] + w - 1], bow[int(mid)]
            q = cv2.perspectiveTransform(np.float32([[[pile[0], pad + e0], [pile[0] + w, pad + e1], [pile[0] + w, pad + h + C * e1], [pile[0], pad + h + C * e0], [mid, pad + f], [mid, pad + h + C * f]]]), M)[0] / [PW, PH]
            if side: im = cv2.rotate(im, cv2.ROTATE_90_CLOCKWISE); q = np.stack([1 - q[:, 1], q[:, 0]], 1)
            n = f"book_{t}-{k}_{'side' if side else 'up'}_{seed}"; cv2.imwrite(f"{out}/{n}.ppm", im); cv2.imwrite(f"{out}/{n}.png", L); truth.write(n + " " + " ".join(f"{v:.4f}" for v in q.ravel()) + "\n")
