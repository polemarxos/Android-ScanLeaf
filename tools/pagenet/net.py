import torch, torch.nn as nn, torch.nn.functional as F, numpy as np
class C(nn.Module):
    def __init__(s, i, o, d=1): super().__init__(); s.c = nn.Conv2d(i, o, 3, padding=d, dilation=d)
    def forward(s, x): return F.relu(s.c(x))
def up(a, b): return F.interpolate(a, size=b.shape[2:], mode='bilinear', align_corners=False)
pool = lambda x: F.max_pool2d(x, 2, 2, ceil_mode=True)
class RSU(nn.Module):  # n levels
    def __init__(s, n, i, m, o):
        super().__init__(); s.n = n; s.i = C(i, o); s.e = nn.ModuleList([C(o if k == 0 else m, m) for k in range(n - 1)]); s.b = C(m, m, 2); s.d = nn.ModuleList([C(2 * m, m if k < n - 2 else o) for k in range(n - 1)])
    def forward(s, x):
        a = s.i(x); h = a; L = []
        for k, e in enumerate(s.e): h = e(h if k == 0 else pool(h)); L.append(h)
        h = s.b(h)
        for k, d in enumerate(s.d):
            t = L[-1 - k]; h = d(torch.cat([h if k == 0 else up(h, t), t], 1))
        return h + a
class RF(nn.Module):
    def __init__(s, i, m, o): super().__init__(); s.i = C(i, o); s.a = C(o, m); s.b = C(m, m, 2); s.c = C(m, m, 4); s.z = C(m, m, 8); s.d = C(2 * m, m, 4); s.e = C(2 * m, m, 2); s.f = C(2 * m, o)
    def forward(s, x): i = s.i(x); a = s.a(i); b = s.b(a); c = s.c(b); z = s.z(c); d = s.d(torch.cat([z, c], 1)); e = s.e(torch.cat([d, b], 1)); return s.f(torch.cat([e, a], 1)) + i
class U2P(nn.Module):
    def __init__(s):
        super().__init__(); s.enc = nn.ModuleList([RSU(7, 3, 16, 64), RSU(6, 64, 16, 64), RSU(5, 64, 16, 64), RSU(4, 64, 16, 64), RF(64, 16, 64), RF(64, 16, 64)]); s.dec = nn.ModuleList([RF(128, 16, 64), RSU(4, 128, 16, 64), RSU(5, 128, 16, 64), RSU(6, 128, 16, 64), RSU(7, 128, 16, 64)]); s.side = nn.ModuleList([nn.Conv2d(64, 1, 3, padding=1) for _ in range(6)]); s.out = nn.Conv2d(6, 1, 1)
    def forward(s, x):
        L = []; h = x
        for k, e in enumerate(s.enc): h = e(h if k == 0 else pool(h)); L.append(h)
        D = [L[-1]]
        for k, d in enumerate(s.dec): t = L[-2 - k]; h = d(torch.cat([up(h, t), t], 1)); D.append(h)
        S = [s.side[0](D[-1])] + [up(s.side[k](D[-1 - k]), x) for k in range(1, 6)]; return [s.out(torch.cat(S, 1))] + S if s.training else s.out(torch.cat(S, 1))
def pretrained():
    import onnx; from onnx import numpy_helper as nh; m = onnx.load('u2netp.onnx'); W = {i.name: nh.to_array(i) for i in m.graph.initializer}; n = U2P(); cs = []
    # Convolutions in the order they run.
    hs = [c.register_forward_hook(lambda c, i, o: cs.append(c)) for c in n.modules() if isinstance(c, nn.Conv2d)]; n.eval()(torch.zeros(1, 3, 320, 320)); [h.remove() for h in hs]
    on = [x for x in m.graph.node if x.op_type == 'Conv']; return n, cs, on, W
if __name__ == '__main__':
    n, cs, on, W = pretrained(); print(len(cs), len(on)); bad = [(k, tuple(c.weight.shape), W[o.input[1]].shape) for k, (c, o) in enumerate(zip(cs, on)) if tuple(c.weight.shape) != W[o.input[1]].shape]; print('mismatch', bad[:5])
    if not bad:
        for c, o in zip(cs, on): c.weight.data = torch.tensor(W[o.input[1]].copy()); c.bias.data = torch.tensor(W[o.input[2]].copy())
        import onnxruntime as ort, time; x = np.random.RandomState(0).randn(1, 3, 320, 320).astype(np.float32); a = ort.InferenceSession('u2netp.onnx').run(None, {'input.1': x})[0]; b = torch.sigmoid(n(torch.tensor(x))).detach().numpy(); print('difference', np.abs(a - b).max()); torch.save(n.state_dict(), 'start.pt')
        n.train(); x = torch.randn(4, 3, 320, 320); t = time.time()
        for _ in range(2): sum(o.mean() for o in n(x)).backward()
        print('step of 4:', (time.time() - t) / 2)
