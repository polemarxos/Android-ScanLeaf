"""Scenes for teaching the page finder: a sheet, card, receipt, comic or open book on all kinds of ground. scene(rnd) -> 320 x 320 picture (BGR) and mask of what should be scanned."""
import cv2, numpy as np, glob, os
from PIL import Image, ImageDraw, ImageFont
Z = 320; BG = [cv2.imread(f) for f in sorted(glob.glob(os.environ.get('GROUNDS', 'grounds') + '/*'))]
F = [f for d in ('liberation', 'dejavu', 'freefont') for f in glob.glob(f'/usr/share/fonts/truetype/{d}/*.ttf')] + glob.glob('/usr/share/fonts/truetype/google-fonts/*.ttf')[:40]
WORDS = "the and of report total amount date name κείμενο σελίδα αριθμός πρόγραμμα chapter invoice company sample order price page notes city water light system value result number street data υπόλοιπο ημερομηνία βιβλίο θέμα music school green travel".split()

def smooth(R, s, w=Z, h=Z): return cv2.resize(R.randn(h // s + 3, w // s + 3).astype(np.float32), (w, h), interpolation=cv2.INTER_CUBIC)

def crop(R, w, h):
    b = BG[R.randint(len(BG))]; H, W = b.shape[:2]; k = R.uniform(.25, 1); a = w / h; cw = min(W, H * a) * k; ch = cw / a; x, y = R.randint(0, max(1, int(W - cw))), R.randint(0, max(1, int(H - ch)))
    return cv2.resize(b[y:y + max(4, int(ch)), x:x + max(4, int(cw))], (w, h), interpolation=cv2.INTER_AREA if cw > w else cv2.INTER_LINEAR)

def text(R, im, x0, y0, x1, y1, ink):
    p = Image.fromarray(im); d = ImageDraw.Draw(p); s = R.randint(7, 22); f = ImageFont.truetype(F[R.randint(len(F))], s); y = y0; full = R.rand() < .7
    while y + s < y1:
        if R.rand() < .1: y += s; continue
        t = ''; wmax = (x1 - x0) * (1 if full and R.rand() < .85 else R.uniform(.2, 1))
        for _ in range(30):
            n = t + WORDS[R.randint(len(WORDS))] + ' '
            if f.getlength(n) > wmax: break
            t = n
        d.text((x0, y), t, font=f, fill=tuple(int(v) for v in ink)); y += int(s * R.uniform(1.15, 1.5))
    im[:] = np.array(p)

def page(R):
    k = R.rand(); w, h = 420, int(420 * R.uniform(1.25, 1.5))
    if k < .10: h = int(420 * R.uniform(1.6, 3)); w = 420      # receipt
    elif k < .18: h = int(420 * R.uniform(.55, .7))             # card
    light = R.rand() < .8; c = np.float32([R.uniform(222, 255)] * 3) - [R.uniform(0, 30) * (R.rand() < .4), R.uniform(0, 12) * (R.rand() < .4), 0] if light else R.uniform(5, 120, 3) if R.rand() < .6 else R.uniform(60, 230, 3)
    im = np.full((h, w, 3), np.clip(c, 0, 255), np.uint8); ink = R.uniform(0, 90, 3) if im.mean() > 120 else R.uniform(170, 255, 3); m = int(w * R.uniform(.03, .13)); t = R.rand()
    if t < .30: text(R, im, m, m, w - m, h - m, ink)
    elif t < .55:                                               # blocks as in a magazine
        y = m
        while y < h - m - 30:
            bh = R.randint(30, max(31, h // 2)); bh = min(bh, h - m - y); cols = R.randint(1, 4); cw = (w - 2 * m) // cols
            for q in range(cols):
                x = m + q * cw; r = R.rand()
                if r < .35: im[y:y + bh, x:x + cw - 6] = crop(R, max(8, cw - 6), bh)
                elif r < .42: im[y:y + bh, x:x + cw - 6] = R.uniform(0, 255, 3)
                elif r < .95: text(R, im, x, y, x + cw - 8, y + bh, ink)
            y += bh + R.randint(4, 24)
    elif t < .70:                                               # one picture, with or without margin
        e = 0 if R.rand() < .6 else m; im[e:h - e, e:w - e] = crop(R, w - 2 * e, h - 2 * e)
        if R.rand() < .5: text(R, im, m + e, int(h * R.uniform(.05, .8)), w - m - e, int(h * .95), R.uniform(0, 255, 3))
    elif t < .92:                                               # comic
        im[:] = (R.uniform(0, 25, 3) if R.rand() < .5 else R.uniform(225, 255, 3)); y = m; rows = R.randint(2, 5)
        for r in range(rows):
            bh = (h - 2 * m) // rows; n = R.randint(1, 4); cw = (w - 2 * m) // n
            for q in range(n):
                x = m + q * cw; im[y + 3:y + bh - 3, x + 3:x + cw - 3] = crop(R, cw - 6, bh - 6) if R.rand() < .7 else R.uniform(0, 255, 3)
                if R.rand() < .6: a = (x + R.randint(20, max(21, cw - 20)), y + R.randint(15, max(16, bh - 15))); ax = (R.randint(18, 60), R.randint(10, 28)); cv2.ellipse(im, a, ax, 0, 0, 360, (250, 250, 250), -1, cv2.LINE_AA); cv2.ellipse(im, a, ax, 0, 0, 360, (20, 20, 20), 1, cv2.LINE_AA)
            y += bh
    else:                                                       # form or empty
        for _ in range(R.randint(0, 14)): y = R.randint(m, h - m); cv2.line(im, (m, y), (w - m, y), ink.tolist(), 1)
    if R.rand() < .15:                                          # a coloured band along one side
        b = int(R.uniform(.05, .45) * h); x = R.uniform(0, 255, 3); (im[:b] if R.rand() < .5 else im[-b:])[:] = x
    if R.rand() < .08: b = int(R.uniform(.04, .3) * w); (im[:, :b] if R.rand() < .5 else im[:, -b:])[:] = R.uniform(0, 255, 3)
    if R.rand() < .2: cv2.rectangle(im, (0, 0), (w, h), R.uniform(0, 255, 3).tolist(), R.randint(4, 22))
    return im

def ground(R):
    k = R.rand()
    if k < .42: a = crop(R, Z, Z).astype(np.float32)
    elif k < .80: c = R.uniform(15, 250, 3) if R.rand() < .5 else np.float32([R.uniform(15, 250)] * 3) + R.uniform(-18, 18, 3); a = np.full((Z, Z, 3), c, np.float32) * (1 + R.uniform(0, .10) * smooth(R, 2) + R.uniform(0, .08) * smooth(R, 9))[..., None]
    else:                                                       # stripes, checks, dots, tiles
        c, d = R.uniform(10, 250, 3), R.uniform(10, 250, 3); an = R.uniform(0, 3.14); yy, xx = np.mgrid[0:Z, 0:Z].astype(np.float32); wob = smooth(R, 80) * R.uniform(0, 8); u = xx * np.cos(an) + yy * np.sin(an) + wob; v = -xx * np.sin(an) + yy * np.cos(an) + wob; p = R.uniform(7, 90); t = R.randint(4)
        m = [(u % p < p * R.uniform(.1, .6)), (u % p < p / 2) ^ (v % p < p / 2), ((u % p - p / 2) ** 2 + (v % p - p / 2) ** 2 < (p * .3) ** 2), ((u % p < 3) | (v % (p * 1.5) < 3))][t]; a = np.where(m[..., None], c, d).astype(np.float32) * (1 + .05 * smooth(R, 3))[..., None]
    if R.rand() < .45:                                          # folds
        yy, xx = np.mgrid[0:Z, 0:Z].astype(np.float32); s = np.ones((Z, Z), np.float32)
        for _ in range(R.randint(1, 10)):
            an = R.uniform(0, 3.14); cx, cy = R.uniform(0, Z, 2); d = (xx - cx) * np.cos(an) + (yy - cy) * np.sin(an) + smooth(R, 90) * R.uniform(2, 18); l = -(xx - cx) * np.sin(an) + (yy - cy) * np.cos(an); w = R.uniform(3, 18); s *= 1 + R.uniform(.1, .6) * (-d / w) * np.exp(.5 - (d / w) ** 2 / 2) * np.exp(-(l / R.uniform(50, 250)) ** 2)
        a *= np.clip(s, .2, 1.5)[..., None]
    return a

def under(R):
    a = ground(R)
    for _ in range(R.choice([0, 1, 2], p=[.5, .38, .12])):      # the table ends, another ground begins
        b = ground(R); an = R.uniform(0, 6.28); yy, xx = np.mgrid[0:Z, 0:Z].astype(np.float32); d = (xx - Z / 2) * np.cos(an) + (yy - Z / 2) * np.sin(an) + smooth(R, 100) * R.uniform(0, 7) - R.uniform(20, 170); m = np.clip(d / 1.5 + .5, 0, 1)[..., None]; a = a * (1 - m) + b * (1 - R.uniform(0, .6) * np.exp(-np.clip(d, 0, 99) / R.uniform(3, 25)))[..., None] * m
    return a

def sheet(R, book=False):
    """Picture of a sheet or spread, its coverage, and the bend."""
    if book:
        a = page(R); h = 560; w = int(h / R.uniform(1.25, 1.55)); same = R.rand() < .6; b = page(R)
        if same and a.mean() > 150 and b.mean() < 120: b = a[:, ::-1].copy()
        p = np.hstack([cv2.resize(x, (w, h), interpolation=cv2.INTER_AREA) for x in (a, b)]).astype(np.float32); d = np.abs(np.arange(2 * w) - w) / w; p *= (1 - R.uniform(.05, .65) * np.exp(-d * R.uniform(8, 40)) - R.uniform(0, .2) * np.exp(-d * 5))[None, :, None]
        for side in (0, 1):
            k = R.randint(0, 26) if R.rand() < .5 else 0
            if k: s = np.repeat(R.uniform(60, 250, (1, k, 1)), h, 0) * np.ones(3); p = np.hstack([s, p] if side == 0 else [p, s])
        W = p.shape[1]; d = np.abs(np.arange(W) - W / 2) / (W / 2); bow = R.uniform(-10, 45) * np.exp(-d * R.uniform(3, 10)) * (R.rand() < .8)
    else:
        p = page(R).astype(np.float32); W = p.shape[1]; x = np.linspace(0, 1, W); bow = (R.uniform(-28, 28) * np.sin(x * np.pi) + R.uniform(-14, 14) * np.sin(x * 2 * np.pi)) * (R.rand() < .45)
        if R.rand() < .1: q = R.uniform(.3, .7); p *= (1 - R.uniform(.1, .3) * np.exp(-np.abs(np.arange(p.shape[0]) / p.shape[0] - q) * 60))[:, None, None]
    h, W = p.shape[:2]; e = 50; mx = np.tile(np.arange(W, dtype=np.float32), (h + 2 * e, 1)); my = np.arange(h + 2 * e, dtype=np.float32)[:, None] - bow[None].astype(np.float32)
    q = cv2.remap(cv2.copyMakeBorder(p, e, e, 0, 0, cv2.BORDER_REPLICATE), mx, my, cv2.INTER_LINEAR); m = cv2.remap(cv2.copyMakeBorder(np.ones((h, W), np.float32), e, e, 0, 0, cv2.BORDER_CONSTANT), mx, my, cv2.INTER_LINEAR)
    if not book and R.rand() < .12: q *= (1 + R.uniform(.03, .10) * smooth(R, 40, W, h + 2 * e) + .06 * smooth(R, 14, W, h + 2 * e))[..., None]   # crumpled
    return q, m, e

def lay(R, im, s, c, size, an, shade=True, persp=.16):
    q, m, e = s; h, w = q.shape[0] - 2 * e, q.shape[1]; k = size / np.sqrt(w * h); cw, ch = w * k / 2, h * k / 2
    p = np.float32([[-cw, -ch], [cw, -ch], [cw, ch], [-cw, ch]]) + R.uniform(-persp, persp, (4, 2)).astype(np.float32) * min(cw, ch); p = p @ np.float32([[np.cos(an), np.sin(an)], [-np.sin(an), np.cos(an)]]) + np.float32(c)
    M = cv2.getPerspectiveTransform(np.float32([[0, e], [w, e], [w, e + h], [0, e + h]]), np.float32(p)); f = 1 / max(1, 1 / max(k, .05) / 1.6)
    a = cv2.warpPerspective(cv2.GaussianBlur(q, (0, 0), max(.01, .35 / k)) if k < .7 else q, M, (Z, Z), flags=cv2.INTER_LINEAR); b = cv2.warpPerspective(m, M, (Z, Z), flags=cv2.INTER_LINEAR)
    if shade: d = R.uniform(1, 9); sh = cv2.warpAffine(cv2.GaussianBlur(b, (0, 0), d), np.float32([[1, 0, R.uniform(-d, d)], [0, 1, R.uniform(-d, d)]]), (Z, Z)); im *= (1 - sh * R.uniform(0, .65))[..., None]
    im[:] = im * (1 - b[..., None]) + a * b[..., None]; return b, p

def things(R, im):
    """Pens, cups, legs, cables, keys."""
    for _ in range(R.randint(1, 4)):
        k = R.randint(5); c = R.uniform(0, 255, 3) if R.rand() < .6 else R.uniform(0, 45, 3); m = np.zeros((Z, Z), np.uint8); x, y = R.randint(0, Z, 2); an = R.uniform(0, 6.28)
        if k == 0: l = R.randint(40, 160); cv2.line(m, (x, y), (int(x + l * np.cos(an)), int(y + l * np.sin(an))), 255, R.randint(3, 14), cv2.LINE_AA)
        elif k == 1: cv2.ellipse(m, (int(x), int(y)), (R.randint(12, 70), R.randint(12, 70)), 0, 0, 360, 255, -1, cv2.LINE_AA)
        elif k == 2:
            for t in (x, x + R.randint(60, 120)): cv2.fillPoly(m, [np.int32([[t, Z - R.randint(20, 90)], [t + 38, Z - 60], [t + 60, Z + 5], [t - 30, Z + 5]])], 255)
        elif k == 3: p = np.cumsum(R.uniform(-28, 28, (12, 2)), 0) + [x, y]; cv2.polylines(m, [np.int32(p)], False, 255, R.randint(2, 5), cv2.LINE_AA)
        else: w, h = R.randint(30, 150, 2); cv2.fillPoly(m, [np.int32(cv2.boxPoints(((float(x), float(y)), (float(w), float(h)), np.degrees(an))))], 255, cv2.LINE_AA)
        f = m[..., None] / 255.; im[:] = im * (1 - f) + (np.float32(c) * (1 + .1 * smooth(R, 30))[..., None]) * f

def slab(R):
    """Something with four sides that is no paper: cushion, mat, laptop, box, folder, tray."""
    w, h = 420, int(420 * R.uniform(.5, 1.5)); t = R.rand()
    if t < .45: q = cv2.resize(ground(R), (w, h))
    else: q = np.full((h, w, 3), R.uniform(8, 250, 3) if R.rand() < .6 else np.float32([R.uniform(8, 120)] * 3), np.float32) * (1 + R.uniform(0, .06) * smooth(R, 3, w, h) + R.uniform(0, .1) * smooth(R, 80, w, h))[..., None]
    if t > .75:                                                 # keys
        k = R.randint(18, 34); c = np.float32([R.uniform(5, 60)] * 3) if R.rand() < .7 else np.float32([R.uniform(180, 250)] * 3); top = int(h * R.uniform(.05, .3))
        for y in range(top, int(h * R.uniform(.5, .9)), k):
            for x in range(20 + R.randint(k), w - 20 - k, k): q[y:y + k - 4, x:x + k - 4] = c; q[y + k // 3:y + k // 3 + 3, x + k // 3:x + k // 3 + 3] = 255 - c
    elif R.rand() < .3: q[int(h * .1):int(h * .9), int(w * .1):int(w * .9)] *= R.uniform(.6, 1.2)
    m = np.zeros((h, w), np.float32); r = R.randint(3, 90) if R.rand() < .7 else 2; cv2.rectangle(m, (r, 0), (w - r, h), 1, -1); cv2.rectangle(m, (0, r), (w, h - r), 1, -1)
    for x in (r, w - r):
        for y in (r, h - r): cv2.circle(m, (int(x), int(y)), int(r), 1, -1, cv2.LINE_AA)
    if R.rand() < .4: yy, xx = np.mgrid[0:h, 0:w].astype(np.float32); q *= (1 - R.uniform(.1, .5) * (((xx / w - .5) * 2) ** 4 + ((yy / h - .5) * 2) ** 4))[..., None]   # cushion
    e = 50; return cv2.copyMakeBorder(np.clip(q, 0, 262).astype(np.float32), e, e, 0, 0, cv2.BORDER_REPLICATE), cv2.copyMakeBorder(m, e, e, 0, 0, cv2.BORDER_CONSTANT), e

def hand(R, im, p):
    """Fingers over the edge of the sheet."""
    c = np.float32([(120, 155, 205), (90, 120, 175), (60, 80, 120), (150, 185, 230)][R.randint(4)]); i = R.randint(4); a, b = p[i], p[(i + 1) % 4]; o = a + (b - a) * R.uniform(.15, .85); mid = p.mean(0); v = (mid - o) / max(1, np.linalg.norm(mid - o)); m = np.zeros((Z, Z), np.uint8); n = R.randint(1, 4)
    for j in range(n): q = o + (b - a) / max(1, np.linalg.norm(b - a)) * j * R.uniform(14, 20); e = q + v * R.uniform(8, 34); s = q - v * 90; cv2.line(m, tuple(int(t) for t in s), tuple(int(t) for t in e), 255, R.randint(11, 20), cv2.LINE_AA)
    f = cv2.GaussianBlur(m, (0, 0), .8)[..., None] / 255.; im[:] = im * (1 - f) + c * (1 + .08 * smooth(R, 20))[..., None] * f

def scene(R):
    im = np.ascontiguousarray(under(R).astype(np.float32)); 
    if R.rand() < .35: things(R, im)
    book = R.rand() < .24; other = R.rand(); size = R.uniform(.28, .92) * Z; c = [Z / 2 + R.normal() * 28, Z / 2 + R.normal() * 28]; an = R.normal() * .22 + R.choice([0, 1.5708], p=[.75, .25]) if R.rand() < .8 else R.uniform(0, 6.28)
    s = sheet(R, book)
    if R.rand() < .34:
        for _ in range(R.randint(1, 3)):
            if R.rand() < .4: lay(R, im, slab(R), [c[0] + R.normal() * 25, c[1] + R.normal() * 25], size * R.uniform(1.15, 1.9), an + R.normal() * .3)   # below the sheet
            else: t = R.uniform(0, 6.28); d = size * R.uniform(.6, 1.1); lay(R, im, slab(R), [c[0] + np.cos(t) * d, c[1] + np.sin(t) * d], size * R.uniform(.4, 1.2), R.uniform(0, 6.28))
    if other < .30:                                             # papers below, partly hidden
        for _ in range(R.randint(1, 4)): lay(R, im, sheet(R, R.rand() < .15), [c[0] + R.uniform(-.7, .7) * size, c[1] + R.uniform(-.7, .7) * size], size * R.uniform(.7, 1.3), an + R.normal() * .5)
    elif other < .40:                                           # another paper that comes in at the border
        t = R.uniform(0, 6.28); lay(R, im, sheet(R), [Z / 2 + np.cos(t) * Z * .62, Z / 2 + np.sin(t) * Z * .62], R.uniform(.3, .6) * Z, R.uniform(0, 6.28))
    if R.rand() < .30:                                          # paper and table nearly the same colour
        g = im.mean((0, 1)); q = s[0]; b = np.percentile(q.reshape(-1, 3), 90, 0) if q.mean() > 110 else np.percentile(q.reshape(-1, 3), 15, 0); im = np.ascontiguousarray(np.clip(im * ((b + 4) / (g + 4) * (R.uniform(.82, 1.02) if R.rand() < .6 else R.uniform(.92, 1.0))), 0, 262).astype(np.float32))
    m = np.zeros((Z, Z), np.float32)
    if .40 < other < .48 and not book:                          # two whole sheets side by side: both count
        z = R.uniform(.36, .46) * Z; g = R.uniform(.50, .56) * Z; k = R.uniform(0, 6.28); v = np.float32([np.cos(k), np.sin(k)]); 
        for d in (-1, 1): b, p = lay(R, im, sheet(R) if d > 0 else s, [Z / 2 + d * v[0] * g / 2, Z / 2 + d * v[1] * g / 2], z * .82, k + R.normal() * .05, persp=.05); m = np.maximum(m, b)
    else: m, p = lay(R, im, s, c, size * (1.05 if book else 1), an)
    if R.rand() < .07: hand(R, im, p)
    if R.rand() < .10:                                          # a pen on the sheet
        x, y = c[0] + R.uniform(-50, 50), c[1] + R.uniform(-50, 50); t = R.uniform(0, 6.28); cv2.line(im, (int(x), int(y)), (int(x + 90 * np.cos(t)), int(y + 90 * np.sin(t))), R.uniform(0, 255, 3).tolist(), R.randint(3, 8), cv2.LINE_AA)
    # Light: from one side, shadows of the one who takes the photo, shine.
    yy, xx = np.mgrid[0:Z, 0:Z].astype(np.float32) / Z; t = R.uniform(0, 6.28); im *= (1 - R.uniform(0, .5) * ((xx - .5) * np.cos(t) + (yy - .5) * np.sin(t) + .5))[..., None]
    if R.rand() < .35: d = (xx - R.uniform(.1, .9)) * np.cos(t * 2) + (yy - R.uniform(.1, .9)) * np.sin(t * 2) + smooth(R, 70) * .08; im *= (1 - R.uniform(.15, .6) * np.clip(d / R.uniform(.004, .12) + .5, 0, 1))[..., None]
    if R.rand() < .15: im += (R.uniform(60, 260) * np.exp(-(((xx - R.uniform(.1, .9)) / R.uniform(.03, .2)) ** 2 + ((yy - R.uniform(.1, .9)) / R.uniform(.03, .3)) ** 2)))[..., None]
    im = im * R.uniform(.55, 1.15) * (1 + R.normal(size=3) * .05); im = 255 * np.clip(im / 255, 0, 1) ** R.uniform(.8, 1.25)
    if R.rand() < .6: im = cv2.GaussianBlur(im, (0, 0), R.uniform(.3, 1.1))
    im = np.clip(im + R.randn(Z, Z, 1) * R.uniform(0, 6) + R.randn(Z, Z, 3) * R.uniform(0, 3), 0, 255).astype(np.uint8)
    # Photos are 3:4 or 4:3, the network sees them pressed into a square.
    if R.rand() < .7:
        r = .75; k = int(Z * r); o = (Z - k) // 2
        if R.rand() < .8: im, m = cv2.resize(im[:, o:o + k], (Z, Z)), cv2.resize(m[:, o:o + k], (Z, Z))
        else: im, m = cv2.resize(im[o:o + k], (Z, Z)), cv2.resize(m[o:o + k], (Z, Z))
    return im, m
if __name__ == '__main__':
    import time; R = np.random.RandomState(3); t = time.time(); o = []
    for _ in range(40): i, m = scene(R); c, _ = cv2.findContours((m > .5).astype(np.uint8), 0, 1); cv2.drawContours(i, c, -1, (0, 255, 0), 1); o.append(i)
    print((time.time() - t) / 40, 's each'); cv2.imwrite('scenes.jpg', np.vstack([np.hstack(o[k:k + 8]) for k in range(0, 40, 8)]))
