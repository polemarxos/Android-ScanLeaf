#!/usr/bin/env python3
"""What is on each page cut out of tools/make_dark.py books:  score_pages.py <work> [sheet.jpg of the worst]
foreign = table and leaves below, other = the facing page, lost = missing part of the page, all in % of the page."""
import sys, cv2, numpy as np
w = sys.argv[1]; rows = []
for l in open("app/build/samples-out/log.txt"):
    p = l.split()
    if p[1] not in (("left", "right") if "--split" in sys.argv else ("pageL", "pageR")): continue
    L = cv2.imread(f"{w}/{p[0]}.png", 0); H, W = L.shape; q = np.float32(p[4:]).reshape(4, 2) * [W, H]
    m = np.zeros((H, W), np.uint8); cv2.fillPoly(m, [np.int32(q)], 1); n = m.sum(); c = [(L[m > 0] == k).sum() / n for k in range(4)]; me = 1 if c[1] > c[2] else 2
    rows.append((p[0], p[1], 100 * c[0], 100 * c[3], 100 * c[3 - me], 100 * (1 - (L[m > 0] == me).sum() / (L == me).sum()), q))
a = np.array([r[2:6] for r in rows]); print(f"{len(rows)} pages   table {a[:,0].mean():.1f}%  leaves {a[:,1].mean():.1f}%  other page {a[:,2].mean():.1f}%  lost {a[:,3].mean():.1f}%"); t = a.sum(1); print("pages more than 5 % wrong:", (t > 5).sum(), "  more than 10 %:", (t > 10).sum(), "  lost more than 4 %:", (a[:,3] > 4).sum())
o = []
for i in np.argsort(-t)[:24]:
    r = rows[i]; im = cv2.imread(f"{w}/{r[0]}.ppm"); cv2.polylines(im, [np.int32(r[6])], True, (0, 0, 255), 10); im = cv2.resize(im, (330, 440) if im.shape[0] > im.shape[1] else (330, 248), interpolation=cv2.INTER_AREA); c = np.zeros((460, 336, 3), np.uint8); c[16:16 + im.shape[0], :330] = im
    cv2.putText(c, f"{r[0][5:]} t{r[2]:.0f} l{r[3]:.0f} o{r[4]:.0f} -{r[5]:.0f}", (2, 12), 0, .38, (255, 255, 255), 1); o.append(c)
if len(sys.argv) > 2: cv2.imwrite(sys.argv[2], np.vstack([np.hstack(o[i:i + 6]) for i in range(0, 24, 6)]))
