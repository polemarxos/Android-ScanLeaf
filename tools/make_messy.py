#!/usr/bin/env python3
"""Pages and open books as they are really photographed: small in the picture, on a crumpled blanket that ends over a floor, with trousers, shoes or another paper at the border.
  make_messy.py <out> <number> <seed> <blanket.png> <page pictures...>     adds <name>.ppm and lines "<name> x y x y x y x y" (outline, 0..1) in truth.txt, for tools/score_outline.py
  <blanket.png>: a piece of real cloth, about 500 x 400."""
import sys, cv2, numpy as np
out, count, seed, cloth = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), cv2.imread(sys.argv[4]); R = np.random.RandomState(seed)
arts = [cv2.imread(f) for f in sys.argv[5:]]; W, H = 1200, 1600

def smooth(s, w=W, h=H): return cv2.resize(R.randn(h // s + 3, w // s + 3).astype(np.float32), (w, h), interpolation=cv2.INTER_CUBIC)

def blanket():
    t = cv2.resize(cloth, None, fx=R.uniform(.8, 1.6), fy=R.uniform(.8, 1.6)); t = cv2.rotate(t, R.choice([0, 1, 2])) if R.rand() < .7 else t
    a = np.hstack([t, t[:, ::-1]]); a = np.vstack([a, a[::-1]]); a = np.tile(a, (H // a.shape[0] + 2, W // a.shape[1] + 2, 1)); y, x = R.randint(200), R.randint(200); a = a[y:y + H, x:x + W].astype(np.float32)
    k = R.rand()
    if k < .55:  # other colours, from dark to nearly white
        c = np.float32([(200, 205, 210), (90, 70, 60), (60, 60, 150), (120, 140, 90), (45, 45, 48), (170, 150, 200), (225, 230, 232)][R.randint(7)]); g = a.mean(2, keepdims=True) / a.mean(); a = c * g ** R.uniform(.8, 1.6)
    # Folds: long soft ridges, light on one side and dark on the other.
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32); s = np.ones((H, W), np.float32)
    for _ in range(R.randint(3, 12)):
        an = R.uniform(0, np.pi); cx, cy = R.uniform(0, W), R.uniform(0, H); d = (xx - cx) * np.cos(an) + (yy - cy) * np.sin(an) + smooth(400) * R.uniform(10, 70); l = -(xx - cx) * np.sin(an) + (yy - cy) * np.cos(an)
        w = R.uniform(10, 60); s *= 1 + R.uniform(.15, .55) * (-d / w) * np.exp(.5 - (d / w) ** 2 / 2) * np.exp(-(l / R.uniform(200, 700)) ** 2)
    return a * np.clip(s, .25, 1.4)[..., None] * (1 + .07 * smooth(300))[..., None]

def floor():
    c = np.float32([(190, 215, 230), (150, 165, 175), (70, 95, 130), (60, 60, 65)][R.randint(4)]); a = np.full((H, W, 3), c); a += (smooth(60) * 6 + smooth(6) * 3)[..., None]
    for v in range(R.randint(300), H, R.randint(200, 420)): cv2.line(a, (0, v), (W, v + R.randint(-60, 60)), (c * .75).tolist(), 5, cv2.LINE_AA)
    return a

def blob(im, pts, c, tex=6):
    m = np.zeros((H, W), np.uint8); cv2.fillPoly(m, [np.int32(pts)], 255, cv2.LINE_AA); m = cv2.GaussianBlur(m, (0, 0), 2)[..., None] / 255.; im[:] = im * (1 - m) + (np.float32(c) + (smooth(40) * tex)[..., None]) * m

def art(): a = arts[R.randint(len(arts))]; return a

truth = open(out + "/truth.txt", "a")
for n in range(count):
    im = blanket()
    if R.rand() < .6:  # the blanket ends, floor and legs below
        f = floor(); y0 = R.uniform(.72, .95) * H; edge = y0 + (np.arange(W) - W / 2) * R.uniform(-.12, .12) + smooth(300)[0] * 18; m = 1 / (1 + np.exp(-(np.arange(H, dtype=np.float32)[:, None] - edge[None]) / 3)); sh = 1 - .5 * np.exp(-np.clip(np.arange(H)[:, None] - edge[None], 0, 999) / 60)
        im = im * (1 - m[..., None]) + f * sh[..., None] * m[..., None]
        if R.rand() < .7:
            for x in (R.uniform(.2, .4) * W, R.uniform(.55, .75) * W): t = y0 + R.uniform(10, 120); blob(im, [(x, t), (x + 130, t), (x + 210, H + 9), (x - 90, H + 9)], [(25, 22, 28), (110, 80, 50), (60, 90, 120)][R.randint(3)])
    book = R.rand() < .6; bend = R.rand() < .75
    if book: a, b = art(), art(); h = 1500; pg = np.hstack([cv2.resize(p, (int(h * R.uniform(.64, .72)), h), interpolation=cv2.INTER_AREA) if False else cv2.resize(p, (1000, h), interpolation=cv2.INTER_AREA) for p in (a, b)]).astype(np.float32)
    else: a = art(); pg = cv2.resize(a, (1080, 1500), interpolation=cv2.INTER_AREA).astype(np.float32)
    h, w = pg.shape[:2]
    if book:  # leaves below as stripes, shadow at the fold
        for side in (0, 1):
            k = R.randint(0, 55); x = 0; s = np.zeros((h, k, 3), np.float32)
            while x < k: l = R.randint(2, 9); s[:, x:x + l] = R.randint(20, 235); x += l
            pg = np.hstack([s, pg] if side == 0 else [pg, s])
        w = pg.shape[1]; d = np.abs(np.arange(w) - w / 2) / (w / 2); pg *= (1 - R.uniform(.2, .6) * np.exp(-d * 24) - .12 * np.exp(-d * 6))[None, :, None]
        bow = R.uniform(0, 45) * np.exp(-d * 8)
    else: bow = np.sin(np.arange(w) / w * np.pi) * R.uniform(-18, 18)
    if not bend: bow = bow * 0
    pad = 90; my = np.arange(h + 2 * pad, dtype=np.float32)[:, None] - bow[None].astype(np.float32); mx = np.tile(np.arange(w, dtype=np.float32), (h + 2 * pad, 1))
    big = cv2.remap(cv2.copyMakeBorder(np.clip(pg, 1, 255), pad, pad, 0, 0, cv2.BORDER_CONSTANT), mx, my, cv2.INTER_LINEAR); ma = cv2.remap(cv2.copyMakeBorder(np.full((h, w), 255, np.uint8), pad, pad, 0, 0, cv2.BORDER_CONSTANT), mx, my, cv2.INTER_LINEAR)
    size = R.uniform(.45, .92) * W if book or R.rand() < .8 else R.uniform(.35, .5) * W; an = np.radians(R.uniform(-9, 9) + (90 if not book and R.rand() < .15 else 0)); s = min(size / w, .8 * H / h); cw, ch = w * s / 2, h * s / 2
    ex = abs(cw * np.cos(an)) + abs(ch * np.sin(an)); ey = abs(cw * np.sin(an)) + abs(ch * np.cos(an)); cx = R.uniform(min(ex, W / 2), max(W - ex, W / 2)); cy = R.uniform(min(ey, H / 2), max(H - ey, H / 2)) * .8 + H / 2 * .2
    c = np.float32([[-cw, -ch], [cw, -ch], [cw, ch], [-cw, ch]]) @ np.float32([[np.cos(an), np.sin(an)], [-np.sin(an), np.cos(an)]]) + [cx, cy] + R.uniform(-.045, .045, (4, 2)) * 2 * min(cw, ch)
    M = cv2.getPerspectiveTransform(np.float32([[0, pad], [w, pad], [w, pad + h], [0, pad + h]]), np.float32(c)); wp = cv2.warpPerspective(big, M, (W, H), flags=cv2.INTER_AREA); m = cv2.warpPerspective(ma, M, (W, H), flags=cv2.INTER_AREA)
    if R.rand() < .35:  # another paper that comes in at a corner
        k = R.randint(4); X, Y = (0 if k in (0, 3) else W), (0 if k < 2 else H); sx, sy = (1 if X == 0 else -1), (1 if Y == 0 else -1); u, v = R.uniform(120, 260), R.uniform(150, 320); p = [(X - sx * 50, Y - sy * 50), (X + sx * u, Y - sy * 50), (X + sx * (u - 50), Y + sy * v), (X - sx * 50, Y + sy * (v - 50))]
        blob(im, p, (228, 232, 235), 3); blob(im, [(X - sx * 50, Y - sy * 50), (X + sx * u * .6, Y - sy * 50), (X + sx * u * .5, Y + sy * v * .7), (X - sx * 50, Y + sy * v * .6)], [int(v) for v in R.randint(20, 160, 3)], 25)
    im *= (1 - cv2.GaussianBlur(m, (0, 0), 11)[..., None] / 255. * R.uniform(.2, .6)); a = m[..., None] / 255.; im = im * (1 - a) + wp * a
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32); q = R.rand() * 6.28; im *= (1 - R.uniform(0, .35) * ((xx / W - .5) * np.cos(q) + (yy / H - .5) * np.sin(q) + .5))[..., None]
    im = cv2.GaussianBlur(np.clip(im + R.randn(H, W, 1) * 4, 0, 255).astype(np.uint8), (0, 0), .9)
    e = [bow[0], bow[-1]]; t = cv2.perspectiveTransform(np.float32([[[0, pad + e[0]], [w, pad + e[1]], [w, pad + h + e[1]], [0, pad + h + e[0]]]]), M)[0] / [W, H]
    name = f"{'book' if book else 'page'}_messy_{seed}_{n}"; cv2.imwrite(f"{out}/{name}.ppm", im); truth.write(name + " " + " ".join(f"{v:.4f}" for v in t.ravel()) + "\n")
