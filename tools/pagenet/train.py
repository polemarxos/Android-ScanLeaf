"""Teaches the page finder with made-up scenes:  train.py MINUTES RATE OUT_NAME START.pt SIZES (e.g. 95 3e-4 run1 start.pt 256,256,320)
START.pt = weights of U^2-Net small (u2netp, Apache 2.0) without batch norm. GROUNDS = folder of free pictures for tables and prints.
REAL = folder with images/ and quads/ (four corners 0..1): photos only for measuring, never for teaching."""
import torch, time, os, sys, glob, cv2, numpy as np, multiprocessing as mp
from net import *; import gen
MIN = float(sys.argv[1]); LR = float(sys.argv[2]); tag = sys.argv[3]; init = sys.argv[4]; SZ = [int(v) for v in sys.argv[5].split(',')]; BS = 8
def work(q, seed):
    cv2.setNumThreads(1); os.nice(1); R = np.random.RandomState(seed)
    while True:
        try: q.put(gen.scene(R))
        except Exception as e: print('gen', repr(e)[:200], flush=True)
M, S = np.float32([.485, .456, .406]), np.float32([.229, .224, .225])
def prep(i): return torch.tensor(((i[..., ::-1].astype(np.float32) / 255 - M) / S).transpose(0, 3, 1, 2).copy())
def val(n):
    from score import quad, iou
    n.eval(); v = []
    for f in sorted(glob.glob(os.environ.get('REAL', 'real') + '/quads/*.txt')):
        i = cv2.imread(f.replace('/quads/', '/images/').replace('.txt', '.jpg')); t = np.float32(open(f).read().split()).reshape(-1, 2)
        with torch.no_grad(), torch.autocast('cpu', torch.bfloat16): m = torch.sigmoid(n(prep(cv2.resize(i, (320, 320), interpolation=cv2.INTER_AREA)[None]).to(memory_format=torch.channels_last)).float())[0, 0].numpy()
        v.append(iou(quad(m), t))
    n.train(); v = np.array(v); return len(v), int((v > .94).sum()), int((v > .88).sum()), round(float(v.mean()), 4)
if __name__ == '__main__':
    q = mp.Queue(24); [mp.Process(target=work, args=(q, int(time.time()) % 100000 + k), daemon=True).start() for k in range(1)]
    n = U2P(); n.load_state_dict(torch.load(init)); n = n.to(memory_format=torch.channels_last).train(); ema = {k: v.clone() for k, v in n.state_dict().items()}; e = U2P().to(memory_format=torch.channels_last)
    print('start', val(n), flush=True); pass
    o = torch.optim.AdamW(n.parameters(), lr=LR, weight_decay=1e-4); T = time.time(); step = 0; A = 0.; last = time.time()
    while (p := (time.time() - T) / 60 / MIN) < 1:
        for g in o.param_groups: g['lr'] = LR * min(1, step / 40 + .02) * (.5 + .5 * np.cos(np.pi * p) + .02)
        z = SZ[step % len(SZ)]; b = [q.get() for _ in range(BS if z < 300 else BS // 2)]; k = np.random.randint(8); I = np.stack([cv2.resize(i, (z, z), interpolation=cv2.INTER_AREA) for i, _ in b]); Y = np.stack([cv2.resize(m, (z, z), interpolation=cv2.INTER_AREA) for _, m in b])
        I = np.rot90(I, k % 4, (1, 2)); Y = np.rot90(Y, k % 4, (1, 2)); I, Y = (I[:, :, ::-1], Y[:, :, ::-1]) if k > 3 else (I, Y)
        x = prep(I).to(memory_format=torch.channels_last); y = torch.tensor(Y.copy())[:, None]
        w = 1 + 2 * (F.max_pool2d(y, 9, 1, 4) - (-F.max_pool2d(-y, 9, 1, 4)))   # the rim counts more
        with torch.autocast('cpu', torch.bfloat16): out = n(x)
        l = 0
        for j, r in enumerate(out): r = r.float(); l = l + (1. if j == 0 else .3) * (F.binary_cross_entropy_with_logits(r, y, reduction='none') * w).mean()
        s = torch.sigmoid(out[0].float()); l = l + (1 - (s * y).sum((1, 2, 3)) / (s + y - s * y).sum((1, 2, 3)).clamp(min=1)).mean()
        o.zero_grad(); l.backward(); torch.nn.utils.clip_grad_norm_(n.parameters(), 1.); o.step(); step += 1; A = .98 * A + .02 * float(l.detach()) if step > 1 else float(l.detach()); d = min(.995, step / (step + 20))
        with torch.no_grad():
            for a, v in n.state_dict().items(): ema[a].mul_(d).add_(v, alpha=1 - d)
        if time.time() - last > 420: e.load_state_dict(ema); torch.save(ema, f'{tag}.pt'); print(step, f'{(time.time() - T) / 60:.0f} min', 'loss', round(A, 3), 'real', val(e), flush=True); last = time.time()
    e.load_state_dict(ema); torch.save(ema, f'{tag}.pt'); print('end', step, round(A, 3), val(e), flush=True)
